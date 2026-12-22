package com.tomilov.stylishsat.curriculum

import com.tomilov.stylishsat.domain.*
import org.junit.Assert.*
import org.junit.Test

class JourneyTest {
    private val book get() = Books.roam
    private val mode = LearningMode.FREE_ROAM
    private val scene get() = book.scenes.first()
    private val tasks get() = scene.tasks
    private fun journal(attempts: List<Attempt>) = LearningJournal.from(book.pack, mode, attempts)
    private fun planner(attempts: List<Attempt>, day: Long = 100) = RoamPlanner(book, journal(attempts), day)

    @Test fun firstVisitTeachesBeforePracticeThenOffersTheNextStory() {
        val round = planner(emptyList()).next()
        assertEquals(PracticeReason.NEW, round.reason)
        assertEquals(setOf(scene.skillId), round.teach)
        assertEquals(listOf(RoamKind.CHOOSE, RoamKind.GAP, RoamKind.READ, RoamKind.WRITE),
            round.exercises.map { book.kinds[it.id] })
        val attempts = round.exercises.mapIndexed { index, item -> item.attempt(index) }
        val journal = journal(attempts)
        assertEquals(setOf(scene.skillId), journal.earned)
        assertEquals(3, journal.independent.size)
        assertEquals(1, journal.expressed.size)
        assertEquals(book.scenes[1].skillId, planner(attempts).next().exercises.first().skillId)
    }

    @Test fun firstMistakeLeadsToScaffoldingAndFreshCorrectionRatherThanInflatingRepeats() {
        val missed = tasks.getValue(RoamKind.CHOOSE)
        val history = listOf(missed.attempt(1, correct = false))
        val retry = planner(history).next()
        assertEquals(PracticeReason.REPAIR, retry.reason)
        assertTrue(scene.skillId in retry.teach)
        assertTrue(retry.exercises.none { it.id == missed.id })
        val assisted = history + missed.attempt(2) + retry.exercises.first().attempt(3, hints = 1)
        val state = journal(assisted)
        assertTrue(state.earned.isEmpty())
        assertTrue(state.recovered.isEmpty())
        assertEquals(1, state.independent.size)
        val repaired = journal(assisted + retry.exercises[1].attempt(4))
        assertEquals(setOf(scene.skillId), repaired.recovered)
        assertTrue(repaired.unresolved.isEmpty())
        assertFalse(scene.skillId in repaired.earned)
    }

    @Test fun openSkippedAndForeignWorkCannotFillACollectionOrTriggerReview() {
        val spoken = tasks.getValue(RoamKind.SPEAK)
        val written = tasks.getValue(RoamKind.WRITE)
        val exercise = tasks.getValue(RoamKind.GAP)
        val attempts = listOf(spoken.attempt(1), written.attempt(2, skip = true), exercise.attempt(3, skip = true),
            exercise.attempt(4).copy(exam = Exam.SAT), spoken.attempt(5).copy(exam = Exam.IELTS))
        val record = journal(attempts)
        assertEquals(1, record.expressed.size)
        assertTrue(record.independent.isEmpty())
        assertTrue(record.earned.isEmpty())
        assertTrue(record.due(1000).isEmpty())
        assertEquals(0, record.states.getValue(scene.skillId).attemptsCount)
        assertEquals(3, record.events.size)
    }

    @Test fun delayedRecallUsesNewContextsAndSpacedIntervalsEvenAfterReplayAndReordering() {
        val first = planner(emptyList()).next().exercises.mapIndexed { i, item -> item.attempt(i) }
        val next = planner(first, day = 101).next()
        assertEquals(PracticeReason.DUE, next.reason)
        assertTrue(next.teach.isEmpty())
        assertEquals(listOf(RoamKind.RECALL, RoamKind.TRANSFER), next.exercises.map { book.kinds[it.id] })
        assertTrue(next.exercises.none { it.id in first.map(Attempt::exerciseId) })
        val recalled = first + next.exercises.mapIndexed { i, item -> item.attempt(i+10, day = 101) }
        val proof = journal(recalled)
        assertEquals(setOf(scene.skillId), proof.retained)
        assertEquals(1, proof.events.count { Discovery.RETAINED in it.discoveries })
        assertEquals(104L, proof.states.getValue(scene.skillId).nextReviewEpochDay)
        assertEquals(proof.events, journal((recalled + recalled).reversed()).events)
        val repeated = journal(first + tasks.getValue(RoamKind.GAP).attempt(9, day = 101))
        assertTrue(repeated.retained.isEmpty())
        assertEquals(0, repeated.states.getValue(scene.skillId).reviewStep)
    }

    @Test fun strongEvidenceRaisesTheNextPracticeWhileDifficultRunsRemainFinite() {
        val confident = book.scenes.take(2).flatMap { it.tasks.values.take(3) }.mapIndexed { i, item -> item.attempt(i) }
        val hard = planner(confident).next()
        assertTrue(hard.exercises.none { book.kinds[it.id] == RoamKind.CHOOSE })
        assertTrue(hard.exercises.any { book.kinds[it.id] == RoamKind.REPAIR })
        val struggling = mutableListOf<Attempt>()
        repeat(4) {
            val next = planner(struggling).next()
            for (item in next.exercises) struggling.add(item.attempt(struggling.size, correct = if (StudyPlanner.openResponse(item)) null else false))
        }
        assertTrue(struggling.map { it.skillId }.distinct().size >= 2)
        assertTrue(journal(struggling).earned.isEmpty())
    }

    @Test fun everyDistrictAndModalityCanBeVisitedInAnyOrderWithoutAnExamOrPrerequisite() {
        val plan = planner(emptyList())
        for (area in District.entries) {
            for (focus in RoamFocus.entries) {
                val round = plan.focus(focus, area)
                assertTrue(round.exercises.all { it.exam == mode && book.bySkill.getValue(it.skillId).district == area })
                assertTrue(round.exercises.all { book.kinds[it.id] in focus.kinds })
                assertEquals(if (focus.kinds.first().open) 1 else 3, round.exercises.size)
            }
        }
        assertEquals(book.scenes.last().skillId, plan.visit(book.scenes.last()).exercises.first().skillId)
    }

    @Test fun longDailyRunReachesEveryStoryAndStillOffersRetrievalAfterExhaustion() {
        val history = mutableListOf<Attempt>()
        val reached = mutableSetOf<String>()
        repeat(90) { day ->
            // Two rounds a day leave room for a new story after older reviews.
            repeat(2) {
                val round = planner(history, 100L+day).next()
                assertTrue(round.exercises.size in 2..4)
                for (item in round.exercises) {
                    reached += item.skillId
                    history += item.attempt(history.size, 100L+day)
                }
            }
        }
        assertEquals(book.bySkill.keys, reached)
        assertEquals(reached, journal(history).earned)
        assertTrue(journal(history).retained.isNotEmpty())
        val exhausted = book.pack.exercises.mapIndexed { index, item -> item.attempt(index) }
        val repeat = planner(exhausted, 300).next()
        assertTrue(repeat.exercises.all { item -> StudyPlanner.isFamiliar(item, book.pack, exhausted) })
    }

    @Test fun evenOneRoundOnEachVisitAlternatesNewWorkWithAReviewBacklog() {
        val attempts = mutableListOf<Attempt>()
        val reasons = mutableListOf<PracticeReason>()
        repeat(76) { index ->
            val today = 100L + index * 2
            val round = planner(attempts, today).next()
            reasons += round.reason
            round.exercises.forEach { attempts.add(it.attempt(attempts.size, today)) }
        }
        assertEquals(book.bySkill.keys, journal(attempts).earned)
        assertTrue(PracticeReason.DUE in reasons)
        assertFalse(reasons.zipWithNext().any { it.first == PracticeReason.DUE && it.second == PracticeReason.DUE })
    }

    @Test fun skippingAnOpenOrClosedTaskDoesNotCreateAPhantomMistake() {
        val next = tasks.getValue(RoamKind.RECALL).attempt(3, day = 101)
        for (kind in listOf(RoamKind.SPEAK, RoamKind.WRITE, RoamKind.CHOOSE)) {
            val skip = tasks.getValue(kind).attempt(2, skip = true)
            val history = journal(listOf(skip, next))
            assertTrue(history.recovered.isEmpty())
            assertTrue(history.expressed.isEmpty())
            val miss = tasks.getValue(RoamKind.REPAIR).attempt(1, correct = false)
            val after = journal(listOf(miss, skip, next))
            assertEquals(setOf(scene.skillId), after.recovered)
        }
    }

    @Test fun aFullySeenUnearnedSceneCannotTrapTheRestOfTheBook() {
        val exhausted = book.scenes.last()
        val history = mutableListOf<Attempt>()
        book.scenes.forEach { current ->
            val items = if (current === exhausted) current.tasks.values else current.tasks.values.take(3)
            items.forEach { history += it.attempt(history.size, hints = if (current === exhausted) 1 else 0) }
        }
        repeat(3) {
            val next = planner(history).next()
            assertNotEquals(exhausted.skillId, next.exercises.first().skillId)
            assertTrue(next.exercises.any { item -> history.none { it.exerciseId == item.id } })
            next.exercises.forEach { item -> history += item.attempt(history.size) }
        }
    }

    @Test fun aSkippedSceneWaitsUntilEveryOtherSceneWasOffered() {
        val history = mutableListOf<Attempt>()
        val offered = mutableListOf<String>()
        fun skipRound() {
            val round = planner(history).next()
            offered += round.exercises.first().skillId
            round.exercises.forEach { history += it.attempt(history.size, skip = true) }
        }
        repeat(book.scenes.size) { skipRound() }
        assertEquals("every scene is offered once before any returns", book.bySkill.keys, offered.toSet())
        val again = planner(history).next()
        assertEquals("then the one skipped longest ago", offered.first(), again.exercises.first().skillId)
        assertEquals("it is still introduced as new", setOf(offered.first()), again.teach)
        assertTrue(journal(history).explored.isEmpty())
        assertTrue(journal(history).unresolved.isEmpty())
    }
}
