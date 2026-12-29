package com.example.tvquiz

import kotlin.random.Random

class RoundPicker(
    questions: List<QuestionItem>,
    history: String,
    private val random: Random = Random.Default,
    private val save: (String) -> Unit
) {
    private val byTopic = questions.groupBy { it.category.orEmpty() }
    private val index = questions.mapIndexed { i, q -> q.text to i }.toMap()
    private val recent = history.split(",").mapNotNull { it.toIntOrNull() }.toMutableList()

    fun shown(text: String) {
        val id = index.getValue(text)
        recent.remove(id)
        recent.add(id)
        save(recent.joinToString(","))
    }

    fun pick(previous: Set<String>): List<QuestionItem> {
        val topics = byTopic.keys.shuffled(random)
        if (topics.size < 2 || byTopic.values.any { it.size < 10 }) {
            return byTopic.values.flatten().shuffled(random).take(20)
        }
        val count = if (topics.size >= 3 && random.nextBoolean()) 3 else 2
        val order = recent.withIndex().associate { it.value to it.index }
        fun ageRank(q: QuestionItem) = order[index.getValue(q.text)] ?: -1
        // Prefer themes that can fill their quota without recently seen questions.
        val ranked = topics.sortedBy { topic ->
            byTopic.getValue(topic).map(::ageRank).sorted()[20 / count - 1]
        }
        val selected = ranked.take(count).toMutableList()
        if (selected.toSet() == previous && ranked.size > count) {
            selected[count - 1] = ranked[count]
        }
        return selected.flatMapIndexed { i, topic ->
            val quota = 20 / count + if (i < 20 % count) 1 else 0
            byTopic.getValue(topic).shuffled(random).sortedBy(::ageRank).take(quota)
        }.shuffled(random)
    }
}
