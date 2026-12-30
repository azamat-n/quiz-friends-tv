package com.example.tvquiz

import io.ktor.http.ContentType
import io.ktor.http.withCharset
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import java.net.ServerSocket
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class QuizServer(
    private val engineLogic: QuizEngine,
    private val hostHtml: String,
    private val playerHtml: String,
    private val winterCss: String,
    private val winterImage: ByteArray,
    private val qrPngBytes: ByteArray
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: ApplicationEngine? = null
    private var tickerJob: Job? = null

    private val hostSession = AtomicReference<DefaultWebSocketServerSession?>(null)
    private val playerSessions = ConcurrentHashMap<String, DefaultWebSocketServerSession>()

    var activePort: Int = -1
        private set

    fun start(startPort: Int = 8080, endPort: Int = 8090): Int {
        val chosenPort = (startPort..endPort).firstOrNull { isPortAvailable(it) }
            ?: throw IllegalStateException("Все порты $startPort–$endPort заняты")

        val embedded = embeddedServer(CIO, port = chosenPort, host = "0.0.0.0") {
            install(WebSockets) {
                pingPeriod = Duration.ofSeconds(10)
                timeout = Duration.ofSeconds(20)
                maxFrameSize = Long.MAX_VALUE
                masking = false
            }

            routing {
                get("/") {
                    call.respondText(playerHtml, ContentType.Text.Html.withCharset(Charsets.UTF_8))
                }
                get("/host") {
                    call.respondText(hostHtml, ContentType.Text.Html.withCharset(Charsets.UTF_8))
                }
                get("/winter.css") {
                    call.respondText(winterCss, ContentType.Text.CSS.withCharset(Charsets.UTF_8))
                }
                get("/winter.png") {
                    call.respondBytes(winterImage, ContentType.Image.PNG)
                }
                get("/qr.png") {
                    call.respondBytes(qrPngBytes, ContentType.Image.PNG)
                }
                webSocket("/ws") {
                    val role = call.request.queryParameters["role"]
                    val remoteAddress = call.request.origin.remoteAddress

                    if (role == "host") {
                        handleHostSocket(remoteAddress)
                    } else if (role == "player") {
                        handlePlayerSocket()
                    } else {
                        send(json.encodeToString(ErrorMsg(msg = "Неверная роль")))
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Invalid role"))
                    }
                }
            }
        }

        embedded.start(wait = false)
        server = embedded
        activePort = chosenPort

        tickerJob = scope.launch {
            while (isActive) {
                delay(200L)
                val out = engineLogic.tick()
                dispatchOutgoing(out)
            }
        }

        return chosenPort
    }

    private suspend fun DefaultWebSocketServerSession.handleHostSocket(remoteAddress: String) {
        val isLocal = remoteAddress == "127.0.0.1" || remoteAddress == "::1" || remoteAddress == "0:0:0:0:0:0:0:1"
        if (!isLocal) {
            send(json.encodeToString(ErrorMsg(msg = "Доступ host разрешён только с ТВ")))
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Host restricted"))
            return
        }

        if (!hostSession.compareAndSet(null, this)) {
            send(json.encodeToString(ErrorMsg(msg = "Экран ведущего уже подключён")))
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Host already connected"))
            return
        }

        try {
            sendMultiLine(this, engineLogic.onHostConnected())
            for (frame in incoming) {
                if (frame is Frame.Text) {
                    val msg = runCatching { json.decodeFromString<ClientMessage>(frame.readText()) }.getOrNull()
                    if (msg?.t == "cmd" && msg.cmd != null) {
                        val out = engineLogic.handleHostCommand(msg.cmd)
                        dispatchOutgoing(out)
                    }
                }
            }
        } finally {
            hostSession.compareAndSet(this, null)
        }
    }

    private suspend fun DefaultWebSocketServerSession.handlePlayerSocket() {
        var boundPlayerId: String? = null
        try {
            for (frame in incoming) {
                if (frame is Frame.Text) {
                    val msg = runCatching { json.decodeFromString<ClientMessage>(frame.readText()) }.getOrNull() ?: continue
                    when (msg.t) {
                        "join" -> {
                            val (pid, out) = engineLogic.handleJoin(msg.name, msg.playerId)
                            if (pid.startsWith("rejected_")) {
                                out.toSpecificPlayers[pid]?.let { sendMultiLine(this, it) }
                                close(CloseReason(CloseReason.Codes.NORMAL, "Room full"))
                                return
                            }
                            boundPlayerId = pid
                            playerSessions[pid] = this
                            dispatchOutgoing(out)
                        }
                        "answer" -> {
                            val pid = boundPlayerId ?: continue
                            val q = msg.q ?: continue
                            val choice = msg.choice ?: continue
                            val out = engineLogic.handleAnswer(pid, q, choice)
                            dispatchOutgoing(out)
                        }
                    }
                }
            }
        } finally {
            val pid = boundPlayerId
            if (pid != null && playerSessions.remove(pid, this)) {
                val out = engineLogic.onPlayerDisconnected(pid)
                dispatchOutgoing(out)
            }
        }
    }

    private suspend fun dispatchOutgoing(out: QuizEngine.Outgoing) {
        out.toHost?.let { payload ->
            hostSession.get()?.let { session ->
                runCatching { sendMultiLine(session, payload) }
            }
        }
        out.toAllPlayers?.let { payload ->
            playerSessions.values.forEach { session ->
                runCatching { sendMultiLine(session, payload) }
            }
        }
        out.toSpecificPlayers.forEach { (pid, payload) ->
            playerSessions[pid]?.let { session ->
                runCatching { sendMultiLine(session, payload) }
            }
        }
    }

    private suspend fun sendMultiLine(session: DefaultWebSocketServerSession, raw: String) {
        raw.split("\n").filter { it.isNotBlank() }.forEach { line ->
            session.send(line)
        }
    }

    fun stop() {
        tickerJob?.cancel()
        runCatching { server?.stop(300, 1000) }
        scope.cancel()
    }

    private fun isPortAvailable(port: Int): Boolean {
        return try {
            ServerSocket(port).use { true }
        } catch (_: Exception) {
            false
        }
    }
}
