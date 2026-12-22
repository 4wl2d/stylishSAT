package com.tomilov.stylishsat.domain

import com.tomilov.stylishsat.curriculum.Books
import org.junit.Assert.*
import org.junit.Test

/** Lives through a route the way the app does: planned each morning, replanned after the day is finished. */
class LivedRouteTest {
    private val pack get() = Books.exams
    private val start = 20_000L

    private inner class Learner(val exam: Exam, var examDay: Long?, val minutes: Int = 30, var target: String = "", val known: String = "") {
        var today = start
        var finishedOn: Long? = null
        val completed = mutableListOf<PlanDay>()
        val attempts = mutableListOf<Attempt>()
        var states = StudyPlanner.statesFromAttempts(pack, attempts)
        val profile get() = ExamProfile(exam, target = target, knownResult = known, examDateEpochDay = examDay, dailyMinutes = minutes)
        var plan = replan(null)
        val next get() = plan.days.firstOrNull { day -> completed.none { it.dayNumber == day.dayNumber } }

        private fun replan(old: StudyPlan?) = StudyPlanner.course(pack, exam, states, attempts, start, minutes, completed.toList(),
            profile, today, old?.route, finishedOn)
        fun morning() { plan = replan(plan) }
        fun study() {
            val day = requireNotNull(next)
            for (activity in day.activities) {
                if (activity.isLesson || activity.remainingMinutes > 0 || attempts.any { it.workId == activity.workId }) continue
                val item = activity.exerciseSnapshot!!
                attempts += Attempt("a${attempts.size}", item.id, item.version, exam, item.skillId, "answer",
                    if (StudyPlanner.openResponse(item)) null else true, today * 86_400_000L + attempts.size, elapsedSeconds = item.expectedSeconds,
                    difficulty = item.difficulty, split = item.split, familyId = item.familyId, sourceId = item.sourceId,
                    expectedSeconds = item.expectedSeconds, localDateEpochDay = today, workId = activity.workId)
            }
            completed += day
            finishedOn = today
            states = StudyPlanner.statesFromAttempts(pack, attempts)
            plan = replan(plan)
        }
    }

    @Test fun everyPromisedPhaseAndSittingArrivesOnItsDay() {
        for (exam in LearningMode.exams) for (length in listOf(14, 40, 90)) {
            val learner = Learner(exam, start + length)
            val promised = learner.plan.route!!
            val phases = mutableListOf<RoutePhaseKind?>()
            val sittings = mutableListOf<Int>()
            repeat(length) {
                learner.morning()
                val day = learner.next!!
                assertEquals("$exam $length", learner.today, day.epochDay)
                assertEquals("$exam $length", length, learner.plan.days.size)
                phases += learner.plan.route!!.phaseOn(day.dayNumber)
                if (day.dayNumber in learner.plan.route!!.sittingDays) sittings += day.dayNumber
                learner.study()
                learner.today++
            }
            assertEquals("$exam $length", (1..length).map(promised::phaseOn), phases)
            assertEquals("$exam $length", promised.sittingDays, sittings)
            assertTrue("$exam $length", sittings.isNotEmpty())
        }
    }

    @Test fun reviewsFollowTheCalendarAfterABreak() {
        val learner = Learner(Exam.SAT, null)
        repeat(4) { learner.morning(); learner.study(); learner.today++ }
        learner.today += 10
        learner.morning()
        val back = learner.next!!
        assertEquals(5, back.dayNumber)
        assertEquals(learner.today, back.epochDay)
        val due = learner.states.filter { state -> state.nextReviewEpochDay?.let { it <= learner.today } == true }.map { it.skillId }
        assertTrue("$due ${back.skillIds}", due.isNotEmpty() && back.skillIds.all { it in due })
        assertEquals(28, learner.plan.days.size)
        assertEquals(learner.today + 23, learner.plan.days.last().epochDay)
    }

    @Test fun missedDaysMoveOpenDaysForwardButNeverPastTheExam() {
        for (gap in listOf(3, 10, 21)) {
            val learner = Learner(Exam.IELTS, start + 60, target = "7", known = "6")
            val first = learner.plan.route!!
            repeat(5) { learner.morning(); learner.study(); learner.today++ }
            val done = learner.completed.toList()
            learner.today += gap
            learner.morning()
            val route = learner.plan.route!!
            assertEquals("$gap", done, learner.plan.days.take(5))
            assertEquals("$gap", learner.today, learner.next!!.epochDay)
            // One route day for each calendar day left, and the last one is the day before the exam.
            assertEquals("$gap", 60 - gap, learner.plan.days.size)
            assertEquals("$gap", start + 59, learner.plan.days.last().epochDay)
            assertEquals("$gap", first.pace, route.pace)
            // The same calendar day still belongs to the same phase, and the later sittings keep their dates.
            learner.plan.days.drop(5).forEach { day -> assertEquals("$gap ${day.epochDay}", first.phaseOn((day.epochDay - start + 1).toInt()), route.phaseOn(day.dayNumber)) }
            assertEquals("$gap", first.sittingDays.map { start + it - 1 }.filter { it >= learner.today },
                route.sittingDays.map { number -> learner.plan.days.first { it.dayNumber == number }.epochDay })
        }
    }

    @Test fun onlyANewDateGoalOrResultMeasuresTheRouteAgain() {
        val learner = Learner(Exam.SAT, start + 60, target = "1400", known = "1200")
        repeat(10) { learner.morning(); learner.study(); learner.today++ }
        assertEquals(start, learner.plan.route!!.anchorEpochDay)
        learner.target = "about 1400"
        learner.morning()
        assertEquals("the same goal written differently", start, learner.plan.route!!.anchorEpochDay)
        learner.examDay = learner.today + 14
        learner.morning()
        val moved = learner.plan.route!!
        assertEquals(learner.today, moved.anchorEpochDay)
        assertEquals(RoutePace.SPRINT, moved.pace)
        assertEquals(24, learner.plan.days.size)
        assertEquals(listOf(17), moved.sittingDays)
        learner.examDay = null
        learner.morning()
        assertNull(learner.plan.route!!.anchorEpochDay)
        assertEquals(28, learner.plan.days.size)
    }

    @Test fun aRouteSavedWithoutAnAnchorCountsFromItsDoneDays() {
        val learner = Learner(Exam.SAT, start + 40)
        val first = learner.plan.route!!
        repeat(8) { learner.morning(); learner.study(); learner.today++ }
        learner.plan = learner.plan.copy(route = learner.plan.route!!.copy(anchorEpochDay = null))
        learner.morning()
        assertEquals(start, learner.plan.route!!.anchorEpochDay)
        assertEquals(first.sittingDays, learner.plan.route!!.sittingDays)
    }

    @Test fun workingAheadAndCheckingTheDateOnExamDayAreSafe() {
        val learner = Learner(Exam.SAT, start + 14)
        learner.study()
        learner.study()
        assertEquals("two days in one sitting leave tomorrow as the next one", start + 1, learner.next!!.epochDay)
        assertEquals(15, learner.plan.days.size)
        while (learner.today < start + 13) { learner.today++; learner.morning(); if (learner.today % 2 == 0L) learner.study() }
        val before = learner.completed.toList()
        learner.today = start + 14
        learner.morning()
        assertEquals(0, learner.plan.route!!.daysLeft)
        assertFalse("the date has not passed on the day itself", learner.plan.route!!.datePassed)
        assertEquals("nothing new is planned on exam day", before, learner.plan.days)
        assertNull(learner.next)
        learner.today++
        learner.morning()
        assertTrue(learner.plan.route!!.datePassed)
        assertEquals(before, learner.plan.days.take(before.size))
        assertEquals(28, learner.plan.days.size)
    }

    @Test fun aDayClosedWhileTheClockWasAheadDoesNotPushTheRouteAway() {
        val learner = Learner(Exam.SAT, null)
        learner.study()
        learner.finishedOn = start + 400
        learner.today = start + 1
        learner.morning()
        assertEquals(start + 2, learner.next!!.epochDay)
        assertEquals(28, learner.plan.days.size)
    }

    @Test fun anExamTomorrowOrTodayPlansOnlyTheDaysThatExist() {
        for (exam in LearningMode.exams) {
            assertTrue(Learner(exam, start).plan.days.isEmpty())
            for (left in 1..3) for (minutes in listOf(5, 30, 360)) {
                val plan = Learner(exam, start + left, minutes).plan
                assertEquals("$exam $left $minutes", left, plan.days.size)
                assertEquals("$exam $left $minutes", start + left - 1, plan.days.last().epochDay)
            }
        }
    }

    @Test fun anUndatedCourseFinishesItsDaysHoweverLongItTakes() {
        val learner = Learner(Exam.IELTS, null, minutes = 15)
        var guard = 0
        while (learner.next != null && guard++ < 120) {
            learner.morning()
            assertEquals(learner.today, learner.next!!.epochDay)
            learner.study()
            learner.today += if (guard % 4 == 0) 5 else 1
        }
        assertTrue("$guard", guard in 28..119)
        assertEquals(learner.plan.days, learner.completed)
    }

    @Test fun aSteadyMonthKeepsItsLengthAndItsDoneDays() {
        for (exam in LearningMode.exams) {
            val learner = Learner(exam, null, minutes = 15)
            repeat(28) { index ->
                learner.morning()
                assertEquals("$exam day ${index + 1}", 28, learner.plan.days.size)
                assertEquals(learner.completed, learner.plan.days.take(index))
                learner.study()
                assertEquals("$exam day ${index + 1}", 28, learner.plan.days.size)
                learner.today++
            }
            assertNull(learner.next)
        }
    }

    @Test fun anotherMonthAfterAFinishedRouteContinuesFromTheHistory() {
        for (exam in LearningMode.exams) {
            val learner = Learner(exam, null)
            var guard = 0
            while (learner.next != null && guard++ < 60) { learner.morning(); learner.study(); learner.today++ }
            learner.morning()
            assertNull("$exam: a finished route stays finished", learner.next)
            val next = StudyPlanner.course(pack, exam, learner.states, learner.attempts, learner.today, learner.minutes, profile = learner.profile)
            assertNotEquals(learner.plan.id, next.id)
            assertEquals((1..28).toList(), next.days.map { it.dayNumber }.take(28))
            assertEquals(learner.today, next.days.first().epochDay)
            // Reviews carry over, and new practice uses items not answered yet while the skill still has one at its level.
            val due = learner.states.filter { state -> state.nextReviewEpochDay?.let { it <= learner.today } == true }.map { it.skillId }
            if (due.isNotEmpty()) assertTrue("$exam $due", next.days.first().skillIds.any { it in due })
            val answered = learner.attempts.map { it.exerciseId }.toSet()
            val planned = next.days.first().activities.filter { it.kind == ActivityKind.PRACTICE }.map { it.exerciseId }
            assertTrue("$exam", planned.isNotEmpty())
            val fresh = pack.exercises.filter { it.exam == exam && it.split == ContentSplit.PRACTICE && it.id !in answered }.groupBy { it.skillId }
            next.days.first().activities.filter { it.kind == ActivityKind.PRACTICE && it.exerciseId in answered }.forEach { repeated ->
                val level = learner.states.first { it.skillId == repeated.skillId }.difficulty
                assertTrue("$exam ${repeated.exerciseId}", fresh[repeated.skillId].orEmpty().none { it.difficulty == level })
            }
        }
    }

    @Test fun theIntensiveTimeStartsFromWhatIsLeft() {
        fun left(hours: Int, done: Int) = StudyPlanner.intensive(pack, Exam.SAT, emptyList(), start, hours).let { plan ->
            StudyPlanner.intensiveRemainder(plan.copy(blocks = plan.blocks.mapIndexed { index, block -> block.copy(completed = index < done) }))
        }
        assertEquals(360, left(6, 0))
        assertEquals(120, left(2, 0))
        // 240 minutes less the 35-minute diagnostic is 205, which the half-hour steps show as 210.
        assertEquals(210, left(4, 1))
        assertEquals("one short block still fits the slider", 30, left(2, 5))
    }
}
