package com.example.tvquiz

import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class QuizEngine(
    private val quizFile: QuizFile,
    private val joinUrl: String,
    private val maxPlayers: Int = 12,
    private val defaultTimeSec: Int = 20,
    private val shuffleQuestions: Boolean = false,
    private val shuffleOptions: Boolean = true,
    private val random: Random = Random.Default,
    private val roundPicker: RoundPicker? = null,
    private val announce: (List<String>) -> Unit = {},
    private val builtInBank: Boolean = false,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    data class Outgoing(
        val toHost: String? = null,
        val toAllPlayers: String? = null,
        val toSpecificPlayers: Map<String, String> = emptyMap()
    )

    private data class PreparedQuestion(
        val text: String,
        val options: List<String>,
        val correct: Int,
        val timeSec: Int,
        val explanation: String?,
        val category: String?
    )

    private data class PlayerState(
        val id: String,
        val name: String,
        var score: Int = 0,
        var lastDelta: Int = 0,
        var prevRank: Int = 1,
        var online: Boolean = true,
        var currentChoice: Int? = null,
        var answerRemainingMs: Long = 0L
    )

    private val json = Json { encodeDefaults = true }
    private val clipNumbers = if (builtInBank) {
        quizFile.questions.mapIndexed { i, q -> q.text to (i + 1).toString().padStart(3, '0') }.toMap()
    } else emptyMap()
    private val topics = quizFile.questions.mapNotNull { it.category }.distinct()
    private var greeted = false
    private var warned = false
    private var preparedQuestions: List<PreparedQuestion> = emptyList()
    private val players = LinkedHashMap<String, PlayerState>()
    private var idCounter = 1

    var phase: GamePhase = GamePhase.LOBBY
        private set

    private var currentIndex: Int = -1
    private var advanceAt: Long? = null
    private var questionEndTimeMs: Long = 0L
    private var questionTotalMs: Long = 20_000L

    init {
        prepareQuestions()
    }

    private fun prepareQuestions() {
        val base = roundPicker?.pick(preparedQuestions.mapNotNull { it.category }.toSet()) ?: if (shuffleQuestions) {
            quizFile.questions.shuffled(random)
        } else {
            quizFile.questions
        }
        preparedQuestions = base.map { item ->
            val tSec = (item.timeSec ?: defaultTimeSec).coerceIn(5, 300)
            if (shuffleOptions && item.options.size > 1) {
                val indexed = item.options.mapIndexed { idx, text -> idx to text }.shuffled(random)
                val newCorrect = indexed.indexOfFirst { it.first == item.correct }
                PreparedQuestion(
                    text = item.text,
                    options = indexed.map { it.second },
                    correct = newCorrect,
                    timeSec = tSec,
                    explanation = item.explanation,
                    category = item.category
                )
            } else {
                PreparedQuestion(
                    text = item.text,
                    options = item.options,
                    correct = item.correct,
                    timeSec = tSec,
                    explanation = item.explanation,
                    category = item.category
                )
            }
        }
    }

    @Synchronized
    fun onHostConnected(): String {
        if (!greeted && phase == GamePhase.LOBBY) {
            greeted = true
            announce(listOf("welcome", "join", "topics", "rules"))
        }
        return buildStateForHost()
    }

    @Synchronized
    fun onPlayerDisconnected(playerId: String): Outgoing {
        val p = players[playerId] ?: return Outgoing()
        p.online = false
        return if (phase == GamePhase.LOBBY) {
            val lobby = json.encodeToString(buildLobbyMsg())
            Outgoing(toHost = lobby, toAllPlayers = lobby)
        } else if (phase == GamePhase.QUESTION) {
            checkAllAnsweredOrProgress()
        } else {
            Outgoing()
        }
    }

    @Synchronized
    fun handleJoin(rawName: String?, existingPlayerId: String?): Pair<String, Outgoing> {
        if (!existingPlayerId.isNullOrBlank()) {
            val existing = players[existingPlayerId]
            if (existing != null) {
                existing.online = true
                val joined = json.encodeToString(JoinedMsg(playerId = existing.id))
                val stateMsg = buildStateForPlayer(existing)
                val broadcast = if (phase == GamePhase.LOBBY) {
                    json.encodeToString(buildLobbyMsg())
                } else null
                return existing.id to Outgoing(
                    toHost = broadcast,
                    toAllPlayers = broadcast,
                    toSpecificPlayers = mapOf(existing.id to "$joined\n$stateMsg")
                )
            }
        }

        if (players.size >= maxPlayers) {
            val err = json.encodeToString(ErrorMsg(msg = "Достигнут лимит игроков ($maxPlayers)"))
            val tempId = "rejected_${idCounter++}"
            return tempId to Outgoing(toSpecificPlayers = mapOf(tempId to err))
        }

        val cleanName = sanitizeAndMakeUniqueName(rawName)
        val newId = "p_${idCounter++}_${random.nextInt(1000, 9999)}"
        val player = PlayerState(
            id = newId,
            name = cleanName,
            prevRank = players.size + 1,
            online = true
        )
        players[newId] = player
        if (phase == GamePhase.LOBBY && players.size == 1) announce(listOf("ready"))

        val joined = json.encodeToString(JoinedMsg(playerId = newId))
        val stateMsg = buildStateForPlayer(player)
        val lobbyUpdate = if (phase == GamePhase.LOBBY) {
            json.encodeToString(buildLobbyMsg())
        } else null

        return newId to Outgoing(
            toHost = lobbyUpdate,
            toAllPlayers = lobbyUpdate,
            toSpecificPlayers = mapOf(newId to "$joined\n$stateMsg")
        )
    }

    @Synchronized
    fun handleAnswer(playerId: String, questionNum: Int, choice: Int): Outgoing {
        if (phase != GamePhase.QUESTION) return Outgoing()
        if (questionNum != currentIndex + 1) return Outgoing()
        val player = players[playerId] ?: return Outgoing()
        if (player.currentChoice != null) return Outgoing()

        val q = preparedQuestions.getOrNull(currentIndex) ?: return Outgoing()
        if (choice !in q.options.indices) return Outgoing()

        val now = clock()
        val remaining = (questionEndTimeMs - now).coerceAtLeast(0L)
        player.currentChoice = choice
        player.answerRemainingMs = remaining

        return checkAllAnsweredOrProgress()
    }

    @Synchronized
    fun handleHostCommand(cmd: String): Outgoing {
        return when (cmd) {
            "topics" -> {
                if (phase != GamePhase.LOBBY || roundPicker == null) return Outgoing()
                prepareQuestions()
                if (builtInBank) {
                    announce(preparedQuestions.mapNotNull { it.category }.distinct().map {
                        "topic_" + (topics.indexOf(it) + 1).toString().padStart(2, '0')
                    })
                }
                val lobby = json.encodeToString(buildLobbyMsg())
                Outgoing(toHost = lobby, toAllPlayers = lobby)
            }
            "start" -> {
                if (phase == GamePhase.LOBBY && players.isNotEmpty() && preparedQuestions.isNotEmpty()) {
                    startQuestion(0)
                } else {
                    Outgoing()
                }
            }
            "skip" -> {
                if (phase == GamePhase.QUESTION) {
                    revealCurrentQuestion()
                } else {
                    Outgoing()
                }
            }
            "next" -> {
                when (phase) {
                    GamePhase.REVEAL -> showScoreboard()
                    GamePhase.SCOREBOARD -> {
                        if (currentIndex + 1 < preparedQuestions.size) {
                            startQuestion(currentIndex + 1)
                        } else {
                            showFinal()
                        }
                    }
                    else -> Outgoing()
                }
            }
            "restart" -> {
                resetToLobby()
            }
            else -> Outgoing()
        }
    }

    @Synchronized
    fun tick(): Outgoing {
        val now = clock()
        val deadline = advanceAt
        if (deadline != null && now >= deadline) return handleHostCommand("next")
        if (phase == GamePhase.QUESTION && now >= questionEndTimeMs) {
            return revealCurrentQuestion("timeout")
        }
        if (phase == GamePhase.QUESTION && !warned && now >= questionEndTimeMs - 5_000) {
            warned = true
            announce(listOf("seconds"))
        }
        return Outgoing()
    }

    private fun startQuestion(index: Int): Outgoing {
        currentIndex = index
        advanceAt = null
        phase = GamePhase.QUESTION
        val q = preparedQuestions[index]
        warned = false
        val intro = when (index) {
            0 -> "start"
            7 -> "think"
            preparedQuestions.lastIndex -> "last"
            else -> null
        }
        announce(listOfNotNull(intro, clipNumbers[q.text]?.let { "q_$it" }))
        roundPicker?.shown(q.text)
        questionTotalMs = q.timeSec * 1000L
        questionEndTimeMs = clock() + questionTotalMs

        val ranks = computeRanks()
        players.values.forEach { p ->
            p.currentChoice = null
            p.answerRemainingMs = 0L
            p.lastDelta = 0
            p.prevRank = ranks[p.id] ?: 1
        }

        val qMsg = json.encodeToString(
            QuestionMsg(
                q = currentIndex + 1,
                total = preparedQuestions.size,
                text = q.text,
                options = q.options,
                remainingMs = questionTotalMs,
                totalMs = questionTotalMs,
                category = q.category
            )
        )
        val prog = json.encodeToString(buildProgressMsg())
        return Outgoing(
            toHost = "$qMsg\n$prog",
            toAllPlayers = qMsg
        )
    }

    private fun checkAllAnsweredOrProgress(): Outgoing {
        val onlinePlayers = players.values.filter { it.online }
        val answeredCount = players.values.count { it.currentChoice != null }
        val totalEligible = onlinePlayers.size.coerceAtLeast(answeredCount)

        if (onlinePlayers.isNotEmpty() && onlinePlayers.all { it.currentChoice != null }) {
            advanceAt = clock() + 5_000L
            return revealCurrentQuestion()
        }

        val prog = json.encodeToString(ProgressMsg(answered = answeredCount, of = totalEligible))
        return Outgoing(toHost = prog)
    }

    private fun revealCurrentQuestion(prefix: String? = null): Outgoing {
        if (phase != GamePhase.QUESTION) return Outgoing()
        phase = GamePhase.REVEAL
        val q = preparedQuestions[currentIndex]

        val number = clipNumbers[q.text]
        val lead = if (advanceAt == null) prefix ?: "reveal" else null
        announce(listOfNotNull(lead, number?.let { "a_$it" }))
        val counts = IntArray(q.options.size)
        players.values.forEach { p ->
            val c = p.currentChoice
            if (c != null && c in counts.indices) {
                counts[c]++
                if (c == q.correct) {
                    val pts = calculateScore(p.answerRemainingMs, questionTotalMs)
                    p.score += pts
                    p.lastDelta = pts
                } else {
                    p.lastDelta = 0
                }
            } else {
                p.lastDelta = 0
            }
        }

        val ranks = computeRanks()
        val revealPayload = json.encodeToString(
            RevealMsg(
                automatic = advanceAt != null,
                q = currentIndex + 1,
                correct = q.correct,
                counts = counts.toList(),
                explanation = q.explanation
            )
        )

        val perPlayer = mutableMapOf<String, String>()
        players.values.forEach { p ->
            val isCorrect = p.currentChoice == q.correct
            val res = json.encodeToString(
                ResultMsg(
                    correct = isCorrect,
                    points = p.lastDelta,
                    total = p.score,
                    rank = ranks[p.id] ?: 1
                )
            )
            perPlayer[p.id] = "$revealPayload\n$res"
        }

        return Outgoing(
            toHost = revealPayload,
            toSpecificPlayers = perPlayer
        )
    }

    private fun showScoreboard(): Outgoing {
        if (advanceAt != null) advanceAt = clock() + 5_000L
        phase = GamePhase.SCOREBOARD
        val rows = buildScoreRows()
        val isLast = currentIndex + 1 >= preparedQuestions.size
        val cue = when (preparedQuestions.size - currentIndex - 1) {
            0 -> "final"
            5 -> "five_left"
            10 -> "half"
            else -> when (currentIndex % 5) {
                0 -> "score"
                2 -> "next"
                else -> null
            }
        }
        announce(listOfNotNull(cue))
        val msg = json.encodeToString(ScoreboardMsg(automatic = advanceAt != null, rows = rows, isLast = isLast))
        return Outgoing(toHost = msg, toAllPlayers = msg)
    }

    private fun showFinal(): Outgoing {
        advanceAt = null
        phase = GamePhase.FINAL
        val rows = buildScoreRows()
        val tied = rows.count { it.rank == 1 } > 1
        announce(listOf(if (tied) "tie" else "winner", "again"))
        val msg = json.encodeToString(FinalMsg(rows = rows))
        return Outgoing(toHost = msg, toAllPlayers = msg)
    }

    private fun resetToLobby(): Outgoing {
        advanceAt = null
        phase = GamePhase.LOBBY
        announce(listOf("ready"))
        currentIndex = -1
        prepareQuestions()
        players.entries.removeIf { !it.value.online }
        players.values.forEach { p ->
            p.score = 0
            p.lastDelta = 0
            p.prevRank = 1
            p.currentChoice = null
            p.answerRemainingMs = 0L
        }
        val lobby = json.encodeToString(buildLobbyMsg())
        return Outgoing(toHost = lobby, toAllPlayers = lobby)
    }

    private fun buildScoreRows(): List<ScoreRowDto> {
        val sorted = players.values.sortedWith(
            compareByDescending<PlayerState> { it.score }.thenBy { it.name }
        )
        var currentRank = 1
        return sorted.mapIndexed { idx, p ->
            if (idx > 0 && p.score < sorted[idx - 1].score) {
                currentRank = idx + 1
            }
            ScoreRowDto(
                name = p.name,
                score = p.score,
                delta = p.lastDelta,
                rank = currentRank
            )
        }
    }

    private fun computeRanks(): Map<String, Int> {
        val sorted = players.values.sortedWith(
            compareByDescending<PlayerState> { it.score }.thenBy { it.name }
        )
        val result = mutableMapOf<String, Int>()
        var currentRank = 1
        sorted.forEachIndexed { idx, p ->
            if (idx > 0 && p.score < sorted[idx - 1].score) {
                currentRank = idx + 1
            }
            result[p.id] = currentRank
        }
        return result
    }

    private fun buildLobbyMsg(): LobbyMsg {
        return LobbyMsg(
            title = quizFile.title,
            topics = preparedQuestions.mapNotNull { it.category }.distinct(),
            players = players.values.map { PlayerLobbyDto(name = it.name, online = it.online) },
            url = joinUrl,
            max = maxPlayers
        )
    }

    private fun buildProgressMsg(): ProgressMsg {
        val online = players.values.count { it.online }
        val answered = players.values.count { it.currentChoice != null }
        return ProgressMsg(answered = answered, of = online.coerceAtLeast(answered))
    }

    private fun buildStateForHost(): String {
        return when (phase) {
            GamePhase.LOBBY -> json.encodeToString(buildLobbyMsg())
            GamePhase.QUESTION -> {
                val q = preparedQuestions[currentIndex]
                val rem = (questionEndTimeMs - clock()).coerceAtLeast(0L)
                val qMsg = json.encodeToString(
                    QuestionMsg(
                        q = currentIndex + 1,
                        total = preparedQuestions.size,
                        text = q.text,
                        options = q.options,
                        remainingMs = rem,
                        totalMs = questionTotalMs,
                        category = q.category
                    )
                )
                val prog = json.encodeToString(buildProgressMsg())
                "$qMsg\n$prog"
            }
            GamePhase.REVEAL -> {
                val q = preparedQuestions[currentIndex]
                val counts = IntArray(q.options.size)
                players.values.forEach { p ->
                    val c = p.currentChoice
                    if (c != null && c in counts.indices) counts[c]++
                }
                json.encodeToString(
                    RevealMsg(
                automatic = advanceAt != null,
                        q = currentIndex + 1,
                        correct = q.correct,
                        counts = counts.toList(),
                        explanation = q.explanation
                    )
                )
            }
            GamePhase.SCOREBOARD -> {
                val isLast = currentIndex + 1 >= preparedQuestions.size
                json.encodeToString(ScoreboardMsg(automatic = advanceAt != null, rows = buildScoreRows(), isLast = isLast))
            }
            GamePhase.FINAL -> json.encodeToString(FinalMsg(rows = buildScoreRows()))
        }
    }

    private fun buildStateForPlayer(player: PlayerState): String {
        return when (phase) {
            GamePhase.LOBBY -> json.encodeToString(buildLobbyMsg())
            GamePhase.QUESTION -> {
                val q = preparedQuestions[currentIndex]
                val rem = (questionEndTimeMs - clock()).coerceAtLeast(0L)
                json.encodeToString(
                    QuestionMsg(
                        q = currentIndex + 1,
                        total = preparedQuestions.size,
                        text = q.text,
                        options = q.options,
                        remainingMs = rem,
                        totalMs = questionTotalMs,
                        category = q.category
                    )
                )
            }
            GamePhase.REVEAL -> {
                val q = preparedQuestions[currentIndex]
                val ranks = computeRanks()
                json.encodeToString(
                    ResultMsg(
                        correct = player.currentChoice == q.correct,
                        points = player.lastDelta,
                        total = player.score,
                        rank = ranks[player.id] ?: 1
                    )
                )
            }
            GamePhase.SCOREBOARD -> {
                val isLast = currentIndex + 1 >= preparedQuestions.size
                json.encodeToString(ScoreboardMsg(automatic = advanceAt != null, rows = buildScoreRows(), isLast = isLast))
            }
            GamePhase.FINAL -> json.encodeToString(FinalMsg(rows = buildScoreRows()))
        }
    }

    private fun sanitizeAndMakeUniqueName(raw: String?): String {
        val escaped = (raw ?: "")
            .trim()
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
            .ifBlank { "Игрок" }

        val base = escaped.take(16)
        val existingNames = players.values.map { it.name }.toSet()
        if (base !in existingNames) return base

        var suffix = 2
        while (true) {
            val tail = " $suffix"
            val candidate = base.take(16 - tail.length) + tail
            if (candidate !in existingNames) return candidate
            suffix++
        }
    }

    companion object {
        fun calculateScore(remainingMs: Long, totalMs: Long): Int {
            if (totalMs <= 0L) return 500
            val clamped = remainingMs.coerceIn(0L, totalMs)
            val bonus = (500.0 * clamped.toDouble() / totalMs.toDouble()).roundToInt()
            return 500 + bonus
        }
    }
}
