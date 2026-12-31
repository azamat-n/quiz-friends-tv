package com.example.tvquiz

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
import kotlinx.serialization.json.Json

class MainActivity : AppCompatActivity() {

    private val voice by lazy { QuizVoice(this) }
    private var builtInBank = true
    private var quizServer: QuizServer? = null
    private var webView: WebView? = null
    private var lastBackPress: Long? = null
    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()

        try {
            val quizFile = loadAndValidateQuiz()
            val ip = NetworkUtils.findLocalPrivateIpv4()
                ?: throw IllegalStateException("Не найдена активная сеть Wi-Fi или Ethernet.\nПодключите телевизор к Wi-Fi и перезапустите приложение.")

            val freePort = (8080..8090).firstOrNull { port ->
                runCatching { java.net.ServerSocket(port).use { true } }.getOrDefault(false)
            } ?: throw IllegalStateException("Не удалось занять порт 8080–8090. Перезагрузите приставку.")

            val joinUrl = "http://$ip:$freePort/"
            val qrBytes = QrGenerator.generatePng(joinUrl, 512)
            val hostHtml = assets.open("web/host.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val playerHtml = assets.open("web/player.html").bufferedReader(Charsets.UTF_8).use { it.readText() }

            val prefs = getSharedPreferences("history", MODE_PRIVATE)
            val picker = RoundPicker(quizFile.questions, prefs.getString("seen", "").orEmpty()) {
                prefs.edit().putString("seen", it).apply()
            }
            val engine = QuizEngine(
                roundPicker = picker,
                announce = voice::announce,
                builtInBank = builtInBank,
                quizFile = quizFile,
                joinUrl = joinUrl,
                maxPlayers = 12,
                defaultTimeSec = 20,
                shuffleQuestions = false,
                shuffleOptions = true
            )

            val server = QuizServer(
                engineLogic = engine,
                hostHtml = hostHtml,
                playerHtml = playerHtml,
                winterCss = assets.open("web/winter.css").bufferedReader().use { it.readText() },
                winterImage = assets.open("web/winter.png").use { it.readBytes() },
                qrPngBytes = qrBytes
            )
            val startedPort = server.start(freePort, freePort)
            quizServer = server

            setupWebView("http://127.0.0.1:$startedPort/host")
        } catch (e: Exception) {
            showErrorScreen(e.message ?: "Неизвестная ошибка запуска")
        }
    }

    private fun loadAndValidateQuiz(): QuizFile {
        val externalFile = File(getExternalFilesDir(null), "questions.json")
        val rawJson = if (externalFile.exists() && externalFile.isFile) {
            builtInBank = false
            externalFile.readText(Charsets.UTF_8)
        } else {
            assets.open("questions.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        val parsed = try {
            json.decodeFromString<QuizFile>(rawJson)
        } catch (e: Exception) {
            throw IllegalStateException("Ошибка чтения questions.json:\n${e.message}")
        }

        if (parsed.questions.isEmpty()) {
            throw IllegalStateException("В файле questions.json нет ни одного вопроса.")
        }

        parsed.questions.forEachIndexed { idx, q ->
            val num = idx + 1
            if (q.text.isBlank()) {
                throw IllegalStateException("Вопрос №$num: пустой текст вопроса.")
            }
            if (q.options.size !in 2..6) {
                throw IllegalStateException("Вопрос №$num: должно быть от 2 до 6 вариантов ответа (сейчас ${q.options.size}).")
            }
            if (q.correct !in q.options.indices) {
                throw IllegalStateException("Вопрос №$num: неверный индекс правильного ответа (${q.correct}).")
            }
        }

        return parsed
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(url: String) {
        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0F1221"))
            isFocusable = true
            isFocusableInTouchMode = true
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    updateVoiceHint(view)
                }
            }
            webChromeClient = WebChromeClient()
        }

        setContentView(wv)
        webView = wv
        wv.requestFocus()
        wv.loadUrl(url)
    }

    private fun showErrorScreen(message: String) {
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#141726"))
            setPadding(80, 60, 80, 60)
        }
        val tv = TextView(this).apply {
            text = "Ошибка запуска Квиза\n\n$message"
            setTextColor(Color.WHITE)
            textSize = 24f
            gravity = Gravity.CENTER
        }
        container.addView(
            tv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(container)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val wv = webView
        if (wv != null) {
            if (!wv.hasFocus()) {
                wv.requestFocus()
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && voice.available) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    voice.toggle()
                    updateVoiceHint(wv)
                }
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    val now = SystemClock.elapsedRealtime()
                    val previous = lastBackPress
                    if (previous != null && now - previous < 2500L) {
                        finish()
                    } else {
                        lastBackPress = now
                        wv.evaluateJavascript("window.onTvBack && window.onTvBack();", null)
                    }
                }
                return true
            }
            if (wv.dispatchKeyEvent(event)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
            webView?.requestFocus()
        }
    }

    private fun updateVoiceHint(view: WebView) {
        if (!voice.available) return
        view.evaluateJavascript("window.setVoice && window.setVoice(${voice.enabled})", null)
    }

    override fun onResume() {
        super.onResume()
        voice.resume()
    }

    override fun onPause() {
        voice.pause()
        super.onPause()
    }

    override fun onDestroy() {
        quizServer?.stop()
        webView?.destroy()
        super.onDestroy()
    }
}
