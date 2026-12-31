package com.example.tvquiz

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QuestionBankTest {
    @Test
    fun eachCardHasFourDistinctOptionsAndAValidAnswer() {
        val bank = Json.decodeFromString<QuizFile>(File("src/main/assets/questions.json").readText())
        bank.questions.forEachIndexed { index, item ->
            val card = "Card " + (index + 1)
            assertTrue(item.text.isNotBlank() && !item.category.isNullOrBlank(), card)
            assertEquals(4, item.options.size, card)
            assertEquals(4, item.options.map { it.trim().lowercase() }.distinct().size, card)
            assertTrue(item.options.none { it.isBlank() }, card)
            assertTrue(item.correct in item.options.indices, card)
            assertEquals(25, item.timeSec, card)
        }
    }
    @Test
    fun checkTopicAndAvailableQuestionRecordingsInBankOrder() {
        val assets = File("src/main/assets")
        val bank = Json.decodeFromString<QuizFile>(assets.resolve("questions.json").readText())
        val topics = bank.questions.map { it.category }.distinct()
        assertEquals(9, topics.size)
        assertEquals("ИТ", topics.last())
        assertEquals(495, bank.questions.size)
        assertEquals(495, bank.questions.map { it.text }.distinct().size)
        fun checkVoice(id: String) {
            assertTrue(File("src/voiced/assets/voice/$id.m4a").length() > 0, id)
        }
        topics.indices.forEach { checkVoice("topic_" + (it + 1).toString().padStart(2, '0')) }
        bank.questions.forEachIndexed { index, item ->
            val number = (index + 1).toString().padStart(3, '0')
            if (index < 450 || listOf("q", "a").any { File("src/voiced/assets/voice/${it}_$number.m4a").exists() }) {
                checkVoice("q_$number")
                checkVoice("a_$number")
            }
            if (index >= 400) {
                assertEquals("ИТ", item.category)
                assertTrue(!item.explanation.isNullOrBlank())
            }
        }
    }
}
