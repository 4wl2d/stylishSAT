package com.tomilov.stylishsat

import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.data.storageJson
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.screens.dayLine
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

class TodayStateTest {
    private val today = 20_000L
    private fun attempt(id: String, day: Long = today, correct: Boolean? = true) = Attempt(id, "ex-$id", 1, Exam.SAT, "skill", "a", correct,
        day * 86_400_000L, elapsedSeconds = 60, localDateEpochDay = day, workId = "work-$id")
    private fun draft(text: String = "", exam: Exam = Exam.SAT, submitted: Boolean = false, note: String = "") =
        StudyDraft(exam, "essay", 1, text, workId = "w", elapsedSeconds = 90, submitted = submitted, note = note, secondsByDay = mapOf(today to 90))
    private fun state(attempts: List<Attempt> = emptyList()) = StudyUiState(today = today, settings = Settings(Exam.SAT), history = StudyHistory(attempts = attempts))
    private fun course(days: Int, start: Long = today - days) = StudyPlan("course-SAT-$start", Exam.SAT, PlanMode.COURSE, start, days * 30, emptyList(),
        days = (1..days).map { PlanDay(it, start + it - 1, 30, emptyList(), emptyList()) })

    @Test fun onlyDraftsWithRealWorkCountForTheDay() {
        fun time(vararg drafts: StudyDraft) = state().copy(drafts = drafts.associateBy { it.key }).secondsByDay(ZoneOffset.UTC)
        assertEquals("an opened question is not study", emptyMap<Long, Int>(), time(draft()))
        assertEquals(mapOf(today to 90), time(draft("Two paragraphs.")))
        assertEquals(mapOf(today to 90), time(draft(note = "x = 4")))
        assertEquals("its attempt already holds the time", emptyMap<Long, Int>(), time(draft("Two paragraphs.", submitted = true)))
        assertEquals("another exam keeps its own days", emptyMap<Long, Int>(), time(draft("Два абзаца", exam = Exam.IELTS)))
    }

    @Test fun aFinishedPlannedDayCountsAsStudied() {
        val progress = CourseProgress(Exam.SAT, "course", listOf(1, 2), studiedOn = listOf(today - 1, today), lastClosedOn = today)
        val s = state().copy(courseProgress = mapOf(Exam.SAT to progress))
        assertEquals(mapOf(today - 1 to 0, today to 0), s.secondsByDay(ZoneOffset.UTC))
        assertEquals(2, s.dayDoneToday)
        assertNull("a day closed without work is not called done", s.copy(courseProgress = mapOf(Exam.SAT to progress.copy(studiedOn = listOf(today - 1)))).dayDoneToday)
        assertNull(s.copy(today = today + 1).dayDoneToday)
    }

    @Test fun mistakesFollowTheNotebookAndTheMode() {
        val s = state(listOf(attempt("right"), attempt("wrong", correct = false), attempt("solved", correct = false), attempt("ielts", correct = false).copy(exam = Exam.IELTS)))
            .copy(notebook = mapOf("solved" to NotebookEntry("solved", Exam.SAT, "ex-solved", 1, resolved = true)))
        assertEquals(1, s.openMistakes)
        assertEquals(1, s.copy(settings = Settings(Exam.IELTS)).openMistakes)
        assertEquals(0, s.copy(settings = Settings(Exam.FREE_ROAM)).openMistakes)
    }

    @Test fun anotherRouteIsOfferedOnlyAfterACompleteOneWithoutAnUpcomingExam() {
        fun s(done: Int, date: Long? = null, plan: StudyPlan = course(28)) = state().copy(plans = mapOf(Exam.SAT to plan),
            courseProgress = mapOf(Exam.SAT to CourseProgress(Exam.SAT, plan.id, (1..done).toList())),
            profiles = mapOf(Exam.SAT to ExamProfile(Exam.SAT, examDateEpochDay = date)))
        assertTrue(s(28).nextRouteReady)
        assertFalse(s(27).nextRouteReady)
        assertTrue(s(28, date = today - 1).nextRouteReady)
        assertFalse(s(28, date = today).nextRouteReady)
        assertFalse(s(28, date = today + 5).nextRouteReady)
        assertFalse("a route made today cannot be followed by the same one", s(28, plan = course(28, start = today)).nextRouteReady)
        assertFalse(s(28, plan = course(28).copy(mode = PlanMode.INTENSIVE)).nextRouteReady)
        val short = course(28).let { plan -> plan.copy(days = plan.days.map { it.copy(contentExhausted = it.dayNumber > 26) }) }
        assertTrue("days without material left cannot be studied", s(26, plan = short).nextRouteReady)
        assertFalse(s(25, plan = short).nextRouteReady)
    }

    @Test fun aTimedCheckTakesEightFreshItemsAndFollowsAnIntensive() {
        val pack = ContentPackCodec.decode(listOf(File("src/main/assets/content/seed-v1.json"), File("app/src/main/assets/content/seed-v1.json")).first { it.isFile }.readText())
        for (exam in LearningMode.exams) {
            val s = StudyUiState(today = today, settings = Settings(exam), history = StudyHistory(exams = pack))
            val items = s.timedCheck()
            assertEquals(8, items.size)
            assertTrue(items.all { it.exam == exam && it.split == ContentSplit.ASSESSMENT })
            val intensive = StudyPlanner.intensive(pack, exam, emptyList(), today, 2)
            assertTrue(s.copy(plans = mapOf(exam to intensive)).timedCheck().all { it.skillId in intensive.prioritySkillIds })
        }
    }

    @Test fun aTimedCheckKeepsQuestionsSeenInAnAbandonedPaperForLast() {
        val pack = ContentPackCodec.decode(listOf(File("src/main/assets/content/seed-v1.json"), File("app/src/main/assets/content/seed-v1.json")).first { it.isFile }.readText())
        val s = StudyUiState(today = today, settings = Settings(Exam.SAT), history = StudyHistory(exams = pack))
        val first = s.timedCheck()
        val run = PaperRun("left", Exam.SAT, PaperKind.SAT, true, listOf(PaperPart("RW1", "RW1", first)),
            answers = first.associate { it.versionKey to "A" }, startedAt = 0).abandon()
        val after = s.copy(papers = mapOf(run.id to run))
        assertTrue(first.all { it in after.exposure })
        val next = after.timedCheck()
        assertEquals(8, next.size)
        assertTrue(next.none { it in after.exposure })
        // With everything else answered, the check is still offered and names no question as new.
        val done = pack.exercises.filter { it.exam == Exam.SAT && it !in after.exposure }.map { attempt("done-${it.id}").copy(exerciseId = it.id, familyId = it.familyId, sourceId = it.sourceId) }
        val rest = after.copy(history = StudyHistory(exams = pack, attempts = done)).timedCheck()
        assertTrue(rest.isNotEmpty() && rest.all { it in after.exposure })
    }

    @Test fun daysToTheExamAreCalendarDaysOfAnExamMode() {
        fun days(date: Long?, exam: Exam = Exam.SAT) = state().copy(settings = Settings(exam), profiles = mapOf(exam to ExamProfile(exam, examDateEpochDay = date))).daysToExam
        assertNull(days(null))
        assertEquals(0, days(today))
        assertEquals(2, days(today + 2))
        assertEquals(-1, days(today - 1))
        assertNull(days(today, Exam.FREE_ROAM))
    }

    @Test fun aDayReadsAsOneShortLine() {
        assertEquals("18 min, 12 answers, 9 of 11 right", dayLine(StudyRhythm.DayTotal(18 * 60, 12, 11, 9), Language.EN))
        assertEquals("18 мин, 12 ответов, верных 9 из 11", dayLine(StudyRhythm.DayTotal(18 * 60, 12, 11, 9), Language.RU))
        assertEquals("an essay is not marked", "40 min, 1 answer", dayLine(StudyRhythm.DayTotal(2_400, 1), Language.EN))
        assertEquals("2 min", dayLine(StudyRhythm.DayTotal(90), Language.EN))
        assertEquals("Planned day finished", dayLine(StudyRhythm.DayTotal(), Language.EN))
        assertEquals("No study on this day", dayLine(null, Language.EN))
    }

    @Test fun recordsSavedBeforeThisVersionStillOpen() {
        val draft = storageJson.decodeFromString<StudyDraft>("""{"exam":"SAT","exerciseId":"a","exerciseVersion":1,"text":"x","elapsedSeconds":30}""")
        assertEquals(emptyMap<Long, Int>(), draft.secondsByDay)
        val progress = storageJson.decodeFromString<CourseProgress>("""{"exam":"SAT","planId":"course-SAT-1","completedDays":[1,2]}""")
        assertEquals(CourseProgress(Exam.SAT, "course-SAT-1", listOf(1, 2)), progress)
        val route = storageJson.decodeFromString<CourseRoute>("""{"days":28,"pace":"OPEN","computedOnEpochDay":5}""")
        assertNull(route.anchorEpochDay)
        val booked = draft.copy(secondsByDay = mapOf(today to 30))
        assertEquals(booked, storageJson.decodeFromString<StudyDraft>(storageJson.encodeToString(booked)))
    }
}
