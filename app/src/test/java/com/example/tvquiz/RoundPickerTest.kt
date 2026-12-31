package com.example.tvquiz

import java.io.File
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import org.junit.Test

class RoundPickerTest {
    @Test
    fun repeatsOnlyAfterExhaustingTopicAndSurvivesRecreation() {
        val bank = Json.decodeFromString<QuizFile>(File("src/main/assets/questions.json").readText()).questions
        assertEquals(495, bank.map { it.text }.distinct().size)
        val topicSizes = bank.groupingBy { it.category }.eachCount()
        assertEquals(9, topicSizes.size)
        topicSizes.forEach { (topic, count) -> assertEquals(if (topic == "ИТ") 95 else 50, count) }
        var history = ""
        val seen = mutableMapOf<String?, MutableSet<String>>()
        val sizes = mutableSetOf<Int>()
        repeat(100) { seed ->
            val picker = RoundPicker(bank, history, Random(seed)) { history = it }
            val round = picker.pick(emptySet())
            val counts = round.groupingBy { it.category }.eachCount()
            sizes.add(counts.size)
            assertEquals(20, round.distinct().size)
            assertTrue(counts.values.sorted() in listOf(listOf(10,10), listOf(6,7,7)))
            round.groupBy { it.category }.forEach { (topic, questions) ->
                val prior = seen.getOrPut(topic) { mutableSetOf() }
                assertEquals(minOf(topicSizes.getValue(topic) - prior.size, questions.size), questions.count { it.text !in prior })
                prior.addAll(questions.map { it.text })
            }
            round.forEach { picker.shown(it.text) }
        }
        assertEquals(setOf(2,3), sizes)
        assertEquals(495, seen.values.sumOf { it.size })
    }
}
