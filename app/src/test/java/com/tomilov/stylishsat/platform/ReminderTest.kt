package com.tomilov.stylishsat.platform

import com.tomilov.stylishsat.domain.Attempt
import com.tomilov.stylishsat.domain.Exam
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.screens.timeOfDay
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderTest {
    private fun at(text: String) = ZonedDateTime.parse(text)
    private fun day(text: String) = LocalDate.parse(text).toEpochDay()
    private val evening = 19 * 60

    @Test fun theReminderComesTodayWhileItsTimeIsAheadAndOtherwiseTomorrow() {
        assertEquals(at("2026-12-22T19:00+03:00[Europe/Moscow]"), nextReminder(at("2026-12-22T18:59:59+03:00[Europe/Moscow]"), evening))
        // At the moment of delivery the next one is a day away, never the same minute again.
        assertEquals(at("2026-12-23T19:00+03:00[Europe/Moscow]"), nextReminder(at("2026-12-22T19:00+03:00[Europe/Moscow]"), evening))
        assertEquals(at("2027-01-01T00:00+03:00[Europe/Moscow]"), nextReminder(at("2026-12-31T00:00:05+03:00[Europe/Moscow]"), 0))
        assertEquals(at("2026-12-31T23:59+03:00[Europe/Moscow]"), nextReminder(at("2026-12-31T00:00:05+03:00[Europe/Moscow]"), 24 * 60 - 1))
    }

    @Test fun theReminderKeepsItsLocalTimeAcrossClockChanges() {
        // Berlin moves from 02:00 to 03:00 on 29 March 2026 and back from 03:00 to 02:00 on 25 October 2026.
        assertEquals(at("2026-03-29T19:00+02:00[Europe/Berlin]"), nextReminder(at("2026-03-28T19:00+01:00[Europe/Berlin]"), evening))
        assertEquals(at("2026-10-25T19:00+01:00[Europe/Berlin]"), nextReminder(at("2026-10-24T19:00+02:00[Europe/Berlin]"), evening))
        // A time that does not exist that night comes after the gap, once.
        val shifted = nextReminder(at("2026-03-28T03:00+01:00[Europe/Berlin]"), 150)
        assertEquals(at("2026-03-29T03:30+02:00[Europe/Berlin]"), shifted)
        assertEquals(at("2026-03-30T02:30+02:00[Europe/Berlin]"), nextReminder(shifted, 150))
        // A time that happens twice is used the first time only.
        val first = nextReminder(at("2026-10-24T12:00+02:00[Europe/Berlin]"), 150)
        assertEquals(at("2026-10-25T02:30+02:00[Europe/Berlin]"), first)
        assertEquals(at("2026-10-26T02:30+01:00[Europe/Berlin]"), nextReminder(first, 150))
        assertEquals(at("2026-10-26T02:30+01:00[Europe/Berlin]"), nextReminder(at("2026-10-25T02:10+01:00[Europe/Berlin]"), 150))
    }

    @Test fun aDayWithASavedAnswerGetsNoReminder() {
        val now = at("2026-12-22T19:04+03:00[Europe/Moscow]")
        assertTrue(shouldRemind(now, evening, null))
        assertTrue(shouldRemind(now, evening, day("2026-12-21")))
        assertFalse(shouldRemind(now, evening, day("2026-12-22")))
        // A clock that was set back leaves a later day behind. It must not silence every day until then.
        assertTrue(shouldRemind(now, evening, day("2027-06-01")))
    }

    @Test fun aLateEveningReminderDeliveredAfterMidnightStillCountsForThatEvening() {
        val late = 23 * 60 + 50
        val now = at("2026-12-23T00:20+03:00[Europe/Moscow]")
        assertFalse(shouldRemind(now, late, day("2026-12-22")))
        assertFalse(shouldRemind(now, late, day("2026-12-23")))
        assertTrue(shouldRemind(now, late, day("2026-12-21")))
    }

    @Test fun theLastStudyDayFollowsSavedAnswersInEveryMode() {
        fun attempt(id: String, exam: Exam, day: Long?, error: String? = null) = Attempt(id, "x", 1, exam, "skill", "answer", true,
            timestampEpochMillis = LocalDate.parse("2026-12-20").atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), localDateEpochDay = day, errorType = error)
        val today = day("2026-12-22")
        assertNull(lastStudyDay(emptyList(), today, ZoneOffset.UTC))
        assertEquals(day("2026-12-21"), lastStudyDay(listOf(attempt("a", Exam.SAT, day("2026-12-19")),
            attempt("b", Exam.FREE_ROAM, day("2026-12-21"))), today, ZoneOffset.UTC))
        // Older records carry only a timestamp. A skipped task is not an answer, and a restored future day is ignored.
        assertEquals(day("2026-12-20"), lastStudyDay(listOf(attempt("a", Exam.IELTS, null), attempt("b", Exam.SAT, today, "SKIPPED"),
            attempt("c", Exam.SAT, today + 30)), today, ZoneOffset.UTC))
        // An unfinished essay or a finished lesson day counts on Today, so it counts here.
        assertEquals(today, lastStudyDay(listOf(attempt("a", Exam.IELTS, null)), today, ZoneOffset.UTC, setOf(today, today + 1)))
    }

    @Test fun theChosenTimeFollowsTheClockFormatOfTheDevice() {
        assertEquals("19:05", timeOfDay(19 * 60 + 5, true, Language.RU))
        assertEquals("00:00", timeOfDay(0, true, Language.EN))
        assertEquals("7:05 PM", timeOfDay(19 * 60 + 5, false, Language.EN).replace('\u202F', ' '))
    }
}
