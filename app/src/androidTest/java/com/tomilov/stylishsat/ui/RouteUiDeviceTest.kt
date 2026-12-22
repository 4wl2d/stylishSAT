package com.tomilov.stylishsat.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.test.espresso.Espresso.pressBack
import com.tomilov.stylishsat.CourseProgress
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class RouteUiDeviceTest : StudyUiTest() {
    private class DayClock(var time: Instant = Instant.parse("2026-09-16T10:00:00Z")) : Clock() {
        val day get() = LocalDate.ofInstant(time, ZoneOffset.UTC).toEpochDay()
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(time, zone)
        override fun instant(): Instant = time
    }
    private val clock = DayClock()

    private suspend inline fun <reified T> StudyDatabase.put(key: String, type: String, value: T) =
        dao().put(StoredRecord("$type:$key", type, "SAT", storageJson.encodeToString(value)))
    private suspend fun StudyDatabase.answer(id: String, day: Long, correct: Boolean = true) = put(id, "attempt",
        Attempt(id, "sat-algebra-p1", 1, Exam.SAT, "sat_algebra", "answer", correct, day * 86_400_000L, elapsedSeconds = 50, localDateEpochDay = day, workId = "work-$id"))
    private suspend fun StudyDatabase.profile(examInDays: Int?, minutes: Int = 30) = put("SAT", "profile",
        ExamProfile(Exam.SAT, examDateEpochDay = examInDays?.let { clock.day + it }, dailyMinutes = minutes))
    private fun ui(action: () -> Unit) { compose.runOnUiThread(action); saved(); compose.waitForIdle() }
    private fun nextDays(count: Long) { clock.time = clock.time.plusSeconds(count * 86_400); ui { vm.refreshDay() } }

    @Test fun theExamDateAndMinutesAreSetFromToday() {
        open(clock = clock, seed = { it.profile(null) })
        ui { vm.makePlan() }
        assertEquals(RoutePace.OPEN, state.plan!!.route!!.pace)
        tap("Set exam date", scroll = true)
        tap("45")
        tap("The route will fit it.")
        compose.onNode(hasText("September 15, 2026", substring = true) and hasClickAction()).assertIsNotEnabled()
        compose.onNode(hasText("September 30, 2026", substring = true) and hasClickAction()).assertIsEnabled().performClick()
        tap("Choose")
        saved()
        assertEquals(clock.day + 14, state.profile.examDateEpochDay)
        assertEquals(45, state.profile.dailyMinutes)
        assertEquals(14, state.plan!!.route!!.days)
        assertTrue(state.plan!!.days.all { it.minutes == 45 })
        tap("Done")
        compose.onNodeWithText("DAYS TO EXAM").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("14 days left", substring = true).performScrollTo().assertIsDisplayed()
        tap("DAYS TO EXAM", scroll = true)
        tap("Remove date")
        saved()
        assertNull(state.profile.examDateEpochDay)
        assertEquals(28, state.plan!!.days.size)
    }

    @Test fun theLastDaysAreCalmAndTheExamDayPlansNothing() {
        open(clock = clock, seed = { it.profile(10); it.answer("a", clock.day - 1, correct = false) })
        ui { vm.makePlan() }
        absent("Exam-day checklist")
        nextDays(9)
        text("Exam tomorrow").performScrollTo().assertIsDisplayed()
        assertEquals(1, state.plan!!.days.size)
        tap("Exam-day checklist", scroll = true)
        compose.onNodeWithText("Check your booking", substring = true).assertIsDisplayed()
        compose.onNodeWithText("College Board: SAT test-day preparation", substring = true).performScrollTo().assertIsDisplayed()
        pressBack()
        nextDays(1)
        text("Your exam is today").performScrollTo().assertIsDisplayed()
        text("Nothing new is planned.").assertIsDisplayed()
        text("EXAM TODAY").performScrollTo().assertIsDisplayed()
        assertTrue(state.plan!!.days.isEmpty())
        compose.onNodeWithText("Your exam date has passed", substring = true).assertDoesNotExist()
        tap("Review mistakes", scroll = true)
        text("Mistake notebook").assertIsDisplayed()
        described("Back").performClick()
        tap("Free Roam")
        absent("Your exam is today")
    }

    @Test fun mistakesOpenFromTodayInTheModeTheyBelongTo() {
        open(clock = clock, seed = { it.answer("wrong", clock.day, correct = false); it.answer("right", clock.day) })
        tap("Mistakes to revisit: 1", scroll = true)
        text("Mistake notebook").assertIsDisplayed()
        described("Back").performClick()
        tap("IELTS")
        compose.onNodeWithText("Mistakes to revisit", substring = true).assertDoesNotExist()
    }

    @Test fun aTimedCheckAsksBeforeItUsesFreshQuestions() {
        open(clock = clock, seed = { it.profile(null) })
        tap("Timed", scroll = true)
        text("8 fresh questions, timed. They will count as seen afterwards.").assertIsDisplayed()
        tap("Not now")
        assertNull(state.session)
        tap("Timed", scroll = true)
        tap("Start")
        saved()
        assertEquals(ContentSplit.ASSESSMENT, state.session!!.mode)
        assertEquals(8, state.session!!.exercises.size)
    }

    @Test fun aReturnAfterThreeWeeksStartsSmallAndTheCardLeavesWithTheFirstAnswer() {
        open(clock = clock, seed = { it.profile(null); it.answer("old", clock.day - 21) })
        text("Welcome back. Start small.").assertIsDisplayed()
        text("1 skill is ready for review.").assertIsDisplayed()
        tap("Short round")
        saved()
        assertFalse(state.session!!.finished)
        ui { vm.lessonSeen(); vm.submit(skip = true); vm.next(); vm.lessonSeen(); vm.draft(state.session!!.exercise!!.acceptedAnswers.first()); vm.submit() }
        ui { vm.finishForNow() }
        described("Close").performClick()
        text("Answer time today".uppercase()).performScrollTo().assertIsDisplayed()
        absent("Welcome back. Start small.")
    }

    @Test fun anEarlierIntensiveOffersTheDailyCourseFirst() {
        open(clock = clock, seed = { it.profile(null) })
        ui { vm.makePlan(); vm.makePlan(6) }
        val course = state.dailyPlans.getValue(Exam.SAT)
        compose.onNode(hasContentDescription("Time left today")).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "360 min"))
        text("Fit the rest into this time").assertIsNotEnabled()
        nextDays(3)
        text("Unfinished intensive").performScrollTo().assertIsDisplayed()
        text("INTENSIVE, WED 16 SEP").assertIsDisplayed()
        absent("Fit the rest into this time")
        tap("Continue the intensive", scroll = true)
        text("Fit the rest into this time").performScrollTo().assertIsDisplayed()
        nextDays(1)
        tap("Back to the daily course", scroll = true)
        saved()
        assertEquals(PlanMode.COURSE, state.plan!!.mode)
        assertEquals(course.id, state.plan!!.id)
        assertEquals("open days move to today", clock.day, state.plan!!.days.first().epochDay)
    }

    @Test fun anOpenSessionResumesFromTheIntensiveInsteadOfAskingToSwitch() {
        open(clock = clock, seed = { it.profile(null) })
        ui { vm.makePlan(4); vm.startSession(ContentSplit.PRACTICE) }
        val session = state.session!!.id
        tap("Resume current session", scroll = true)
        absent("Switch activities?")
        described("Close").assertIsDisplayed()
        assertEquals(session, state.session!!.id)
        assertFalse(state.session!!.finished)
    }

    @Test fun aSkillOutsideTheIntensiveIsExplainedNotCalledExhausted() {
        open(clock = clock, seed = { it.profile(null) })
        ui { vm.makePlan(2) }
        val other = state.pack!!.skills.first { it.exam == Exam.SAT && it.id !in state.plan!!.prioritySkillIds }
        ui { vm.startSession(ContentSplit.PRACTICE, other.id) }
        text("The intensive covers other skills. Return to the daily course to practise this one.").assertIsDisplayed()
        assertNull(state.session)
    }

    @Test fun aFinishedRouteOffersAnotherMonthAndKeepsTheHistory() {
        val start = clock.day - 28
        open(clock = clock, seed = { db ->
            // The last day holds every finished skill check, so nothing is left to plan on this route.
            val pack = ContentPackCodec.decode(compose.activity.assets.open("content/seed-v1.json").bufferedReader().use { it.readText() })
            val checks = pack.skills.filter { it.exam == Exam.SAT }.map { skill ->
                val item = pack.exercises.first { it.skillId == skill.id && it.split == ContentSplit.ASSESSMENT }
                PlannedActivity("check-${skill.id}", "work-${skill.id}", ActivityKind.ASSESSMENT, skill.id, item.id, 3, exerciseVersion = item.version, exerciseSnapshot = item)
            }
            val plan = StudyPlan("course-SAT-$start", Exam.SAT, PlanMode.COURSE, start, 28 * 30, checks.map { it.skillId }, days = (1..28).map { number ->
                PlanDay(number, start + number - 1, 30, listOf("sat_algebra"), emptyList(), activities = if (number == 28) checks else emptyList())
            })
            db.profile(null)
            StudyPlanner.diagnostic(pack, Exam.SAT).forEach { item ->
                db.put("start-${item.id}", "attempt", Attempt("start-${item.id}", item.id, item.version, Exam.SAT, item.skillId, "answer", false, start * 86_400_000L,
                    split = ContentSplit.DIAGNOSTIC, familyId = item.familyId, sourceId = item.sourceId, localDateEpochDay = start))
            }
            db.answer("kept", clock.day - 1)
            db.put("SAT", "plan", plan); db.put("SAT", "course_plan", plan)
            db.put("SAT", "course_progress", CourseProgress(Exam.SAT, plan.id, (1..28).toList(), studiedOn = listOf(clock.day - 1), lastClosedOn = clock.day - 1))
        })
        saved()
        val history = state.attempts
        assertTrue(state.profile.diagnosticCompleted && history.any { it.id == "kept" })
        assertEquals(28, state.plan!!.days.size)
        text("ROUTE COMPLETE").performScrollTo().assertIsDisplayed()
        tap("Plan the next 28 days", scroll = true)
        saved()
        assertEquals("course-SAT-${clock.day}", state.plan!!.id)
        assertEquals(28, state.plan!!.days.size)
        assertEquals(clock.day, state.plan!!.days.first().epochDay)
        assertEquals(CourseProgress(Exam.SAT, state.plan!!.id, studiedOn = listOf(clock.day - 1)), state.courseProgress[Exam.SAT])
        assertEquals(history, state.attempts)
        absent("Plan the next 28 days")
        text("Start day 1").performScrollTo().assertIsDisplayed()
    }

    @Test fun aFinishedPlannedDayMeetsTheGoalAndKeepsTheStreak() {
        open(clock = clock, seed = { it.profile(null, minutes = 15) })
        ui { vm.makePlan(); vm.startPlannedDay(1) }
        var guard = 0
        while (!state.session!!.finished && guard++ < 40) ui {
            val session = state.session!!
            when {
                session.activity!!.isLesson -> vm.lessonSeen(session.stepKey)
                session.activity!!.remainingMinutes > 0 -> vm.checkpoint(session.stepKey)
                else -> { vm.submit(skip = true); vm.next() }
            }
        }
        assertTrue(state.session!!.activities.any { it.isLesson })
        val progress = state.courseProgress.getValue(Exam.SAT)
        assertEquals(listOf(clock.day), progress.studiedOn)
        assertEquals(clock.day, progress.lastClosedOn)
        assertEquals("the next day waits for tomorrow", clock.day + 1, state.plan!!.days[1].epochDay)
        compose.onAllNodesWithText("DAY 1 DONE").onFirst().performScrollTo().assertIsDisplayed()
        described("1-day streak").assertIsDisplayed()
    }

    @Test fun workAcrossMidnightIsSplitBetweenBothDays() {
        clock.time = Instant.parse("2026-09-16T23:59:50Z")
        open(clock = clock, seed = { it.profile(null) })
        val evening = clock.day
        ui { vm.startSession(ContentSplit.PRACTICE, "sat_algebra"); vm.lessonSeen(); vm.draft("a start"); repeat(3) { vm.tick() } }
        val work = state.session!!.workId
        clock.time = Instant.parse("2026-09-17T00:00:10Z")
        ui { repeat(2) { vm.tick() } }
        assertEquals(mapOf(evening to 3, evening + 1 to 2), state.drafts.values.single { it.workId == work }.secondsByDay)
        ui { vm.submit(skip = false); if (state.session!!.result == null) { vm.clearError(); vm.draft(state.session!!.exercise!!.acceptedAnswers.first()); vm.submit() } }
        val attempt = state.attempts.single()
        assertEquals(5, attempt.elapsedSeconds)
        assertEquals(mapOf(evening to 3, evening + 1 to 2), attempt.secondsByDay)
        assertEquals("the shown day moves with the answer", evening + 1, state.today)
        assertEquals(evening + 1, attempt.localDateEpochDay)
        described("2-day streak").assertIsDisplayed()
    }

    @Test fun todayMovesAtMidnightWhileTheAppStaysOpen() {
        clock.time = Instant.parse("2026-09-16T23:59:59.500Z")
        open(clock = clock)
        val evening = clock.day
        assertEquals(evening, state.today)
        clock.time = Instant.parse("2026-09-17T00:00:00Z")
        compose.waitUntil(10_000) { state.today == evening + 1 }
        described("Thu 17 Sep: No study on this day").assertIsDisplayed()
    }

    @Test fun aDayInTheWeekStripOpensWhatWasDone() {
        open(clock = clock, seed = { it.answer("right", clock.day - 1); it.answer("wrong", clock.day - 1, correct = false) })
        described("Tue 15 Sep: 2 min, 2 answers, 1 of 2 right").performClick()
        text("2 min, 2 answers, 1 of 2 right").assertIsDisplayed()
        pressBack()
        described("Mon 14 Sep: No study on this day").performClick()
        text("No study on this day").assertIsDisplayed()
        described("Thu 17 Sep").assertIsNotEnabled()
    }

    @Test fun todayStaysReadableWithLargeText() {
        open(Settings(Exam.SAT, Language.RU, onboarded = true, reduceMotion = true), scale = 2f, clock = clock,
            seed = { it.profile(1); it.answer("wrong", clock.day, correct = false) })
        text("Экзамен завтра").performScrollTo().assertIsDisplayed()
        text("Разобрать ошибки").performScrollTo().assertIsDisplayed()
        text("ДЕНЬ ДО ЭКЗАМЕНА").performScrollTo().assertIsDisplayed()
        tap("ВРЕМЯ ОТВЕТОВ СЕГОДНЯ", scroll = true)
        text("Изменить план").assertIsDisplayed()
        text("Убрать дату").performScrollTo().assertIsDisplayed()
    }
}
