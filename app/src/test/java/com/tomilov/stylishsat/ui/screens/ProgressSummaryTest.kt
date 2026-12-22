package com.tomilov.stylishsat.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.tomilov.stylishsat.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ProgressSummaryTest {
    private val today = LocalDate.of(2026, 12, 22).toEpochDay()
    private val skills = listOf(Skill("algebra", Exam.SAT, LocalizedText("Algebra", "Алгебра"), "Math"), Skill("words", Exam.SAT, LocalizedText("Words", "Слова"), "Reading"))
    private fun attempt(id: String, day: Long, correct: Boolean?, hints: Int = 0, skill: String = "algebra", exam: Exam = Exam.SAT) = Attempt(id, "ex-$id", 1, exam, skill,
        "Private answer $id", correct, day * 86_400_000, hintsUsed = hints, elapsedSeconds = 90, localDateEpochDay = day)
    private val saved = listOf(attempt("a", today, true), attempt("b", today - 6, false), attempt("c", today - 6, true, hints = 1),
        attempt("d", today - 7, true, skill = "words"), attempt("e", today, null).copy(errorType = "SKIPPED"), attempt("x", today, true, exam = Exam.IELTS))
    private fun summary(l: Language, from: Long?, attempts: List<Attempt> = saved) = progressSummary(l, Exam.SAT, skills, attempts, from, today, ZoneOffset.UTC)

    @Test fun aWeekCountsOnlyItsOwnDaysAndExam() {
        assertEquals("""
            StylishSAT, SAT
            Wed 16 Dec to Tue 22 Dec

            Study days: 2
            Time: 5 min
            Answers: 3
            Skipped: 1
            Correct: 2 of 3
            Correct without hints: 1 of 2

            Algebra: 2 of 3

            Training counts, not an official score.
        """.trimIndent(), summary(Language.EN, today - 6))
    }

    @Test fun anEssayWrittenOverTwoWeeksCountsOnlyItsDaysOfThisWeek() {
        val essay = attempt("essay", today, null).copy(elapsedSeconds = 3_600, secondsByDay = mapOf(today - 9 to 3_000, today to 600))
        val week = summary(Language.EN, today - 6, listOf(essay))
        assertTrue(week, "Study days: 1\nTime: 10 min" in week)
        val all = summary(Language.EN, null, listOf(essay))
        assertTrue(all, "Study days: 2\nTime: 60 min" in all)
    }

    @Test fun allTimeListsEverySkillInRussian() {
        val text = summary(Language.RU, null)
        assertTrue(text, "Верно: 3 из 4" in text)
        assertTrue(text, "Верно без подсказок: 2 из 3" in text)
        assertTrue(text, "Алгебра: 2 из 3\nСлова: 1 из 1" in text)
        assertTrue(text, text.endsWith("Учебные показатели, не официальный балл."))
    }

    @Test fun answersNotesAndBandsNeverLeaveInASummary() {
        for (l in Language.entries) for (from in listOf(null, today - 6)) {
            val text = summary(l, from)
            assertFalse("Private" in text)
            assertFalse("band" in text.lowercase())
            assertFalse(0xB7.toChar() in text)
        }
    }

    @Test fun anEmptyPeriodStaysReadable() {
        val text = summary(Language.EN, null, emptyList())
        assertTrue(text, "Answers: 0" in text)
        assertFalse("Correct" in text)
        assertFalse("\n\n\n" in text)
    }

    @Test fun aTapFindsItsDayAndIgnoresTheFuture() {
        val start = today - 16 * 7 - 1 // The 22nd is a Tuesday, so the grid starts on a Monday.
        val size = Size(170f, 70f)
        fun day(x: Float, y: Float) = heatmapDay(Offset(x, y), size, start, today)
        assertEquals(start, day(0f, 0f))
        assertEquals(start + 6, day(5f, 69f))
        assertEquals(start + 7, day(10f, 0f))
        assertEquals(today, day(165f, 15f))
        assertNull(day(165f, 25f))
        assertNull(day(170f, 0f))
        assertNull(day(-1f, 0f))
    }
}
