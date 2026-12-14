package com.tomilov.stylishsat.domain

/**
 * A journal is a projection of saved evidence, never another score or a second store.
 * A fresh, unaided success can both repair a mistake and show recall on a later day.
 */
enum class Discovery { FIRST, RECOVERED, RETAINED, EXPRESSED, ADVANCED }

data class LearningEvent(
    val attempt: Attempt,
    val discoveries: Set<Discovery>,
    val nextReview: Long?,
) {
    val day: Long get() = attempt.localDateEpochDay ?: Math.floorDiv(attempt.timestampEpochMillis, 86_400_000L)
    val independentWin get() = attempt.independent && attempt.correct == true
}

class LearningJournal private constructor(
    val mode: LearningMode,
    val states: Map<String, SkillState>,
    val events: List<LearningEvent>,
    val unresolved: Map<String, Attempt>,
) {
    val bySkill = events.groupBy { it.attempt.skillId }
    val byAttempt = events.associateBy { it.attempt.id }
    val independent = events.map { it.attempt }.filter { it.independent }
    val earned = states.filterValues { it.independentCorrectCount >= 2 }.keys
    val explored = bySkill.filterValues { items -> items.any { it.attempt.errorType != "SKIPPED" } }.keys
    val retained = skillsWith(Discovery.RETAINED)
    val recovered = skillsWith(Discovery.RECOVERED)
    val expressed = events.filter { Discovery.EXPRESSED in it.discoveries }

    private fun skillsWith(discovery: Discovery) = events.filter { discovery in it.discoveries }
        .mapTo(linkedSetOf()) { it.attempt.skillId }

    fun due(today: Long): List<String> = states.values
        .filter { state -> state.nextReviewEpochDay?.let { it <= today } == true }
        .sortedWith(compareBy({ it.nextReviewEpochDay }, { it.skillId !in unresolved }, { it.skillId }))
        .map { it.skillId }

    companion object {
        fun from(pack: ContentPack, mode: LearningMode, attempts: List<Attempt>): LearningJournal {
            val events = mutableListOf<LearningEvent>()
            val unresolved = linkedMapOf<String, Attempt>()
            val skills = pack.skills.filter { it.exam == mode }.map { it.id }.toSet()
            val items = pack.exercises.associateBy { it.id }
            val states = StudyPlanner.replay(pack, attempts.filter { it.exam == mode }) { attempt, before, after ->
                val id = attempt.skillId
                val discoveries = buildSet {
                    when {
                        attempt.errorType == "SKIPPED" -> Unit // Kept in the notebook, never evidence of a mistake.
                        attempt.correct == false -> {
                            unresolved.remove(id)
                            unresolved[id] = attempt
                        }
                        attempt.independent && attempt.correct == true -> {
                            if (before.independentCorrectCount == 0) add(Discovery.FIRST)
                            val missed = unresolved[id]
                            if (missed != null && (attempt.runId == null || missed.runId != attempt.runId)) {
                                unresolved.remove(id)
                                add(Discovery.RECOVERED)
                            }
                            if (before.independentCorrectCount > 0 && after.lastReviewEpochDay != before.lastReviewEpochDay)
                                add(Discovery.RETAINED)
                            if (after.difficulty > before.difficulty) add(Discovery.ADVANCED)
                        }
                        attempt.correct == null && items[attempt.exerciseId]?.let(StudyPlanner::openResponse) == true &&
                            (attempt.answer.isNotBlank() || attempt.recordingPath != null) -> add(Discovery.EXPRESSED)
                    }
                }
                events += LearningEvent(attempt, discoveries, after.nextReviewEpochDay)
            }
            return LearningJournal(mode, states.filter { it.skillId in skills }.associateBy { it.skillId },
                events, unresolved)
        }
    }
}
