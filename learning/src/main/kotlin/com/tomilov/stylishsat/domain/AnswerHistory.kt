package com.tomilov.stylishsat.domain

import java.time.ZoneId

/** Which saved answers a history list shows. A skipped question is not a wrong answer. */
enum class AnswerFilter { ALL, WRONG, SKIPPED, HINTED }

/** Views of saved answers. Presentation only: never an input to grading, mastery or scheduling. */
object AnswerHistory {
    /** Newest first. [title] names a skill, so a search also finds answers by topic. */
    fun find(
        attempts: List<Attempt>, filter: AnswerFilter = AnswerFilter.ALL, skillId: String? = null,
        query: TextQuery = TextQuery(""), title: (String) -> String = { "" },
    ): List<Attempt> = attempts.filter { attempt ->
        when (filter) {
            AnswerFilter.ALL -> true
            AnswerFilter.WRONG -> attempt.correct == false
            AnswerFilter.SKIPPED -> attempt.errorType == "SKIPPED"
            AnswerFilter.HINTED -> attempt.hintsUsed > 0
        } && (skillId == null || attempt.skillId == skillId) && (query.blank || query.matches(attempt.answer, title(attempt.skillId)))
    }.sortedByDescending { it.timestampEpochMillis }

    /** The same answers under their local day, latest day first. */
    fun byDay(attempts: List<Attempt>, zone: ZoneId): List<Pair<Long, List<Attempt>>> =
        attempts.groupBy { StudyRhythm.day(it, zone) }.toList().sortedByDescending { it.first }

    data class Day(val answers: Int, val checked: Int, val correct: Int, val skipped: Int)

    fun day(attempts: List<Attempt>, epochDay: Long, zone: ZoneId): Day {
        val (skipped, answered) = attempts.filter { StudyRhythm.day(it, zone) == epochDay }.partition { it.errorType == "SKIPPED" }
        return Day(answered.size, answered.count { it.correct != null }, answered.count { it.correct == true }, skipped.size)
    }

    /** The longest run of consecutive studied days, current or past. */
    fun longestRun(studiedDays: Set<Long>): Int = studiedDays.filter { it - 1 !in studiedDays }
        .maxOfOrNull { first -> generateSequence(first) { it + 1 }.takeWhile { it in studiedDays }.count() } ?: 0
}
