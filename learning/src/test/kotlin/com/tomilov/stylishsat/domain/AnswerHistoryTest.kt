package com.tomilov.stylishsat.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class AnswerHistoryTest {
    private val zone = ZoneId.of("UTC")
    private fun attempt(id: String, day: Long, answer: String = "7", correct: Boolean? = true, skill: String = "algebra") =
        Attempt(id, "ex-$id", 1, Exam.SAT, skill, answer, correct, day * 86_400_000 + id.hashCode() % 1000, elapsedSeconds = 30, localDateEpochDay = day)

    private val saved = listOf(
        attempt("a", 10), attempt("b", 10, "x = 3", correct = false),
        attempt("c", 11, "", correct = null).copy(errorType = "SKIPPED"),
        attempt("d", 12, "Ещё один вывод", correct = null, skill = "writing"),
        attempt("e", 12, "9", correct = false, skill = "geometry").copy(hintsUsed = 1),
    )
    private fun ids(filter: AnswerFilter = AnswerFilter.ALL, skill: String? = null, text: String = "") =
        AnswerHistory.find(saved, filter, skill, TextQuery(text)) { if (it == "geometry") "Геометрия" else it }.map { it.id }.toSet()

    @Test fun eachFilterKeepsItsOwnKindOfAnswer() {
        assertEquals(setOf("a", "b", "c", "d", "e"), ids())
        // Neither a skipped question nor an essay saved for review counts as wrong.
        assertEquals(setOf("b", "e"), ids(AnswerFilter.WRONG))
        assertEquals(setOf("c"), ids(AnswerFilter.SKIPPED))
        assertEquals(setOf("e"), ids(AnswerFilter.HINTED))
        assertEquals(setOf("b"), ids(AnswerFilter.WRONG, skill = "algebra"))
    }

    @Test fun searchReadsTheAnswerAndTheSkillName() {
        assertEquals(setOf("d"), ids(text = "еще вывод"))
        assertEquals(setOf("e"), ids(text = "геометрия"))
        assertEquals(setOf("b"), ids(text = "X  3"))
        assertEquals(emptySet<String>(), ids(text = "missing"))
        assertEquals(setOf("e"), ids(AnswerFilter.WRONG, text = "9"))
    }

    @Test fun daysFollowTheSavedLocalDateAndNewestComesFirst() {
        // The timestamp falls on day 14 in UTC, but the learner's calendar still showed day 13.
        val travelled = attempt("t", 14).copy(localDateEpochDay = 13)
        val undated = attempt("u", 9).copy(localDateEpochDay = null)
        val groups = AnswerHistory.byDay(AnswerHistory.find(saved + travelled + undated), zone)
        assertEquals(listOf(13L, 12L, 11L, 10L, 9L), groups.map { it.first })
        assertEquals(setOf("a", "b"), groups.first { it.first == 10L }.second.map { it.id }.toSet())
        assertEquals(saved.size + 2, groups.sumOf { it.second.size })
    }

    @Test fun aDayCountsAnswersApartFromSkipsAndOpenWork() {
        assertEquals(AnswerHistory.Day(2, 2, 1, 0), AnswerHistory.day(saved, 10, zone))
        assertEquals(AnswerHistory.Day(0, 0, 0, 1), AnswerHistory.day(saved, 11, zone))
        assertEquals(AnswerHistory.Day(2, 1, 0, 0), AnswerHistory.day(saved, 12, zone))
        assertEquals(AnswerHistory.Day(0, 0, 0, 0), AnswerHistory.day(saved, 40, zone))
    }

    @Test fun theLongestRunMayBeInThePast() {
        assertEquals(0, AnswerHistory.longestRun(emptySet()))
        assertEquals(1, AnswerHistory.longestRun(setOf(5)))
        assertEquals(3, AnswerHistory.longestRun(setOf(1, 2, 3, 7, 8)))
    }
}
