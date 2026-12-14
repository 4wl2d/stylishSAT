package com.tomilov.stylishsat.domain

import kotlinx.serialization.Serializable

/** Why the items were chosen. This travels with a saved round, not with the answer key. */
@Serializable enum class PracticeReason { PRACTICE, NEW, CONTINUE, REPAIR, DUE, STRETCH, FOCUS, MIX, QUICK }

data class PracticeRound(
    val reason: PracticeReason,
    val exercises: List<Exercise>,
    val teach: Set<String> = emptySet(),
    val focus: ExamFocus? = null,
) {
    init {
        require(exercises.isNotEmpty() && exercises.all { it.split == ContentSplit.PRACTICE })
        require(exercises.all { it.exam == exercises.first().exam })
        require(exercises.distinctBy { it.id }.size == exercises.size)
    }
    val expectedSeconds get() = exercises.sumOf { it.expectedSeconds } + 60 * teach.size
}
