package com.tomilov.stylishsat.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class StudyRhythmTest {
    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 9, 26).toEpochDay()

    private fun attempt(id: String, day: Long?, seconds: Int, millis: Long = 0) =
        Attempt(id, "ex-$id", 1, Exam.SAT, "skill", "a", true, millis, elapsedSeconds = seconds, localDateEpochDay = day)

    @Test fun streakCountsBackFromToday() {
        assertEquals(3, StudyRhythm.streak(setOf(today, today - 1, today - 2, today - 4), today))
    }

    @Test fun streakStaysAliveUntilTodayIsStudied() {
        assertEquals(2, StudyRhythm.streak(setOf(today - 1, today - 2), today))
    }

    @Test fun missedYesterdayBreaksStreak() {
        assertEquals(0, StudyRhythm.streak(setOf(today - 2, today - 3), today))
        assertEquals(0, StudyRhythm.streak(emptySet(), today))
    }

    @Test fun secondsGroupBySavedLocalDateBeforeTimestamp() {
        val lateEvening = LocalDate.of(2026, 9, 25).atTime(23, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val byDay = StudyRhythm.secondsByDay(listOf(
            attempt("a", today, 50),
            attempt("b", today, 70),
            attempt("c", null, 30, lateEvening),
            attempt("d", today - 3, 0),
        ), utc)
        assertEquals(mapOf(today to 120, today - 1 to 30, today - 3 to 0), byDay)
    }

    @Test fun minutesRoundUpAndIgnoreNegativeTime() {
        assertEquals(0, StudyRhythm.minutes(0))
        assertEquals(1, StudyRhythm.minutes(1))
        assertEquals(2, StudyRhythm.minutes(61))
        assertEquals(0, StudyRhythm.minutes(-5))
    }

    @Test fun skippingEverythingCannotEarnAStreakOrFillTheGoal() {
        val skipped = attempt("empty", today, 240).copy(errorType = "SKIPPED", correct = null)
        assertEquals(emptyMap<Long, Int>(), StudyRhythm.secondsByDay(listOf(skipped), utc))
        val incorrect = attempt("tried", today, 17).copy(correct = false)
        assertEquals(mapOf(today to 17), StudyRhythm.secondsByDay(listOf(skipped, incorrect), utc))
    }

    @Test fun timeCountsOnTheDayItWasSpent() {
        val split = attempt("essay", today, 900).copy(secondsByDay = mapOf(today - 1 to 600, today to 300))
        assertEquals(mapOf(today - 1 to 600, today to 300), StudyRhythm.secondsByDay(listOf(split), utc))
        // A draft begun before per-day time was kept: the unknown part stays with the day it was submitted.
        val older = split.copy(elapsedSeconds = 1_000)
        assertEquals(mapOf(today - 1 to 600, today to 400), StudyRhythm.secondsByDay(listOf(older), utc))
        val open = StudyRhythm.book(StudyRhythm.book(emptyMap(), 40, today - 1), 20, today)
        assertEquals(mapOf(today - 1 to 40, today to 137), StudyRhythm.secondsByDay(listOf(attempt("a", today, 117)), utc, listOf(open)))
        assertEquals(open, StudyRhythm.book(open, 0, today + 1))
    }

    @Test fun aFinishedCourseDayKeepsTheStreakEvenWithoutAnswers() {
        val byDay = StudyRhythm.secondsByDay(listOf(attempt("a", today - 2, 60), attempt("b", today, 60)), utc, courseDays = listOf(today - 1))
        assertEquals(mapOf(today - 2 to 60, today - 1 to 0, today to 60), byDay)
        assertEquals(3, StudyRhythm.streak(byDay.keys, today))
    }

    @Test fun skippingAStartedAnswerKeepsTheEarlierDay() {
        val started = attempt("essay", today, 700).copy(errorType = "SKIPPED", correct = null, secondsByDay = mapOf(today - 1 to 600, today to 100))
        assertEquals(mapOf(today - 1 to 600), StudyRhythm.secondsByDay(listOf(started), utc))
        assertEquals(emptyMap<Long, Int>(), StudyRhythm.secondsByDay(listOf(started.copy(answer = "")), utc))
    }

    @Test fun aPaperWithBlanksKeepsItsWholeTimeButABlankPaperDoesNot() {
        fun question(index: Int, answered: Boolean) = attempt("q$index", today, 60).copy(runId = "run", correct = if (answered) false else null,
            answer = if (answered) "a" else "", errorType = if (answered) null else "SKIPPED")
        val half = (1..60).map { question(it, it <= 30) }
        assertEquals(mapOf(today to 3_600), StudyRhythm.secondsByDay(half, utc))
        assertEquals(emptyMap<Long, Int>(), StudyRhythm.secondsByDay((1..60).map { question(it, false) }, utc))
        val drill = attempt("drill", today, 30).copy(errorType = "SKIPPED", correct = null)
        assertEquals("a skip outside the paper stays out", mapOf(today to 3_600), StudyRhythm.secondsByDay(half + drill, utc))
    }

    @Test fun bestStreakSurvivesALaterBreak() {
        assertEquals(0, StudyRhythm.best(emptySet()))
        assertEquals(1, StudyRhythm.best(setOf(today)))
        assertEquals(4, StudyRhythm.best(((today - 20)..(today - 17)).toSet() + setOf(today - 1, today)))
    }

    @Test fun dayTotalsFollowTheSavedDateAcrossATimeZoneChange() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val evening = LocalDate.of(2026, 9, 25).atTime(20, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val saved = attempt("saved", today - 1, 50, evening)
        val wrong = attempt("wrong", today - 1, 70, evening).copy(correct = false)
        val skipped = attempt("skipped", today - 1, 70, evening).copy(correct = null, errorType = "SKIPPED")
        val legacy = attempt("legacy", null, 30, evening)
        val essay = attempt("essay", today - 1, 0, evening).copy(correct = null)
        val history = listOf(saved, wrong, skipped, legacy, essay)
        assertEquals(mapOf(today - 1 to StudyRhythm.DayTotal(150, 4, 3, 2)), StudyRhythm.totals(history, utc))
        assertEquals(mapOf(today - 1 to StudyRhythm.DayTotal(120, 3, 2, 1), today to StudyRhythm.DayTotal(30, 1, 1, 1)), StudyRhythm.totals(history, tokyo))
    }

    @Test fun daysAwayCountsFromTheLastStudiedDay() {
        assertEquals(null, StudyRhythm.daysAway(emptySet(), today))
        assertEquals(0, StudyRhythm.daysAway(setOf(today - 9, today), today))
        assertEquals(6, StudyRhythm.daysAway(setOf(today - 6), today))
        assertEquals(7, StudyRhythm.daysAway(setOf(today - 7, today - 30), today))
        assertEquals("a clock moved back", 0, StudyRhythm.daysAway(setOf(today + 3), today))
    }
}
