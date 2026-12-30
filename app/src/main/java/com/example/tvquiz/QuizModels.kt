package com.example.tvquiz

import kotlinx.serialization.Serializable

@Serializable
data class QuizFile(
    val title: String = "Квиз",
    val questions: List<QuestionItem> = emptyList()
)

@Serializable
data class QuestionItem(
    val text: String,
    val options: List<String>,
    val correct: Int,
    val timeSec: Int? = null,
    val explanation: String? = null,
    val category: String? = null
)

enum class GamePhase {
    LOBBY,
    QUESTION,
    REVEAL,
    SCOREBOARD,
    FINAL
}

@Serializable
data class ClientMessage(
    val t: String,
    val name: String? = null,
    val playerId: String? = null,
    val q: Int? = null,
    val choice: Int? = null,
    val cmd: String? = null
)

@Serializable
data class PlayerLobbyDto(
    val name: String,
    val online: Boolean
)

@Serializable
data class ScoreRowDto(
    val name: String,
    val score: Int,
    val delta: Int,
    val rank: Int
)

@Serializable
data class JoinedMsg(
    val t: String = "joined",
    val playerId: String
)

@Serializable
data class LobbyMsg(
    val t: String = "lobby",
    val title: String,
    val players: List<PlayerLobbyDto>,
    val url: String,
    val topics: List<String>,
    val max: Int
)

@Serializable
data class QuestionMsg(
    val t: String = "question",
    val q: Int,
    val total: Int,
    val text: String,
    val options: List<String>,
    val remainingMs: Long,
    val totalMs: Long,
    val category: String? = null
)

@Serializable
data class ProgressMsg(
    val t: String = "progress",
    val answered: Int,
    val of: Int
)

@Serializable
data class RevealMsg(
    val automatic: Boolean = false,
    val t: String = "reveal",
    val q: Int,
    val correct: Int,
    val counts: List<Int>,
    val explanation: String? = null
)

@Serializable
data class ResultMsg(
    val t: String = "result",
    val correct: Boolean,
    val points: Int,
    val total: Int,
    val rank: Int
)

@Serializable
data class ScoreboardMsg(
    val automatic: Boolean = false,
    val t: String = "scoreboard",
    val rows: List<ScoreRowDto>,
    val isLast: Boolean
)

@Serializable
data class FinalMsg(
    val t: String = "final",
    val rows: List<ScoreRowDto>
)

@Serializable
data class ErrorMsg(
    val t: String = "error",
    val msg: String
)
