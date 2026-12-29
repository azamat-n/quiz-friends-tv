package com.example.tvquiz

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class QuizEngineTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun calculateScore_followsFormula() {
        assertEquals(1000, QuizEngine.calculateScore(20_000L, 20_000L))
        assertEquals(750, QuizEngine.calculateScore(10_000L, 20_000L))
        assertEquals(500, QuizEngine.calculateScore(0L, 20_000L))
        assertEquals(500, QuizEngine.calculateScore(-500L, 20_000L))
        assertEquals(1000, QuizEngine.calculateScore(25_000L, 20_000L))
    }

    @Test
    fun fullScenario_threePlayersDisconnectReconnectAndFinal() {
        var nowMs = 1_000L
        val quiz = QuizFile(
            title = "Тест",
            questions = listOf(
                QuestionItem(text = "Q1", options = listOf("A", "B"), correct = 1, timeSec = 20),
                QuestionItem(text = "Q2", options = listOf("C", "D"), correct = 0, timeSec = 10)
            )
        )

        val engine = QuizEngine(
            quizFile = quiz,
            joinUrl = "http://192.168.1.10:8080/",
            maxPlayers = 12,
            defaultTimeSec = 20,
            shuffleQuestions = false,
            shuffleOptions = false,
            clock = { nowMs }
        )

        val (p1, _) = engine.handleJoin("Аня", null)
        val (p2, _) = engine.handleJoin("Аня", null)
        val (p3, _) = engine.handleJoin("Борис", null)

        val startOut = engine.handleHostCommand("start")
        assertNotNull(startOut.toAllPlayers)
        assertTrue(!startOut.toAllPlayers!!.contains("\"correct\""))

        engine.handleAnswer(p1, 1, 1)
        nowMs += 10_000L
        engine.handleAnswer(p2, 1, 1)
        val revealOut = engine.handleAnswer(p3, 1, 0)

        assertEquals(GamePhase.REVEAL, engine.phase)
        val p1ResLines = revealOut.toSpecificPlayers[p1]!!.split("\n")
        val p1Result = json.parseToJsonElement(p1ResLines[1]).jsonObject
        assertEquals(1000, p1Result["points"]!!.jsonPrimitive.content.toInt())
        assertEquals(1, p1Result["rank"]!!.jsonPrimitive.content.toInt())

        engine.handleHostCommand("next")
        assertEquals(GamePhase.SCOREBOARD, engine.phase)
        engine.handleHostCommand("next")
        assertEquals(GamePhase.QUESTION, engine.phase)

        engine.onPlayerDisconnected(p2)
        engine.handleAnswer(p1, 2, 0)
        val reveal2 = engine.handleAnswer(p3, 2, 0)
        assertEquals(GamePhase.REVEAL, engine.phase)
        assertNotNull(reveal2.toHost)

        val (reconnectedId, rejoinOut) = engine.handleJoin("Аня", p2)
        assertEquals(p2, reconnectedId)
        val rejoinLines = rejoinOut.toSpecificPlayers[p2]!!.split("\n")
        val p2State = json.parseToJsonElement(rejoinLines[1]).jsonObject
        assertEquals("result", p2State["t"]!!.jsonPrimitive.content)
        assertEquals(750, p2State["total"]!!.jsonPrimitive.content.toInt())

        engine.handleHostCommand("next")
        assertEquals(GamePhase.SCOREBOARD, engine.phase)
        val finalOut = engine.handleHostCommand("next")
        assertEquals(GamePhase.FINAL, engine.phase)
        val finalJson = json.parseToJsonElement(finalOut.toHost!!).jsonObject
        val rows = finalJson["rows"]!!.jsonArray
        assertEquals(3, rows.size)
        assertEquals("Аня", rows[0].jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(2000, rows[0].jsonObject["score"]!!.jsonPrimitive.content.toInt())
    }
}
