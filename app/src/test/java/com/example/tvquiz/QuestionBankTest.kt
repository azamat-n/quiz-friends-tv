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
}
