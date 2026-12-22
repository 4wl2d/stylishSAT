package com.tomilov.stylishsat

import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.data.StoredRecord
import com.tomilov.stylishsat.data.StudyDao
import com.tomilov.stylishsat.data.StudyDatabase
import com.tomilov.stylishsat.data.storageJson
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

/** Runs the real review commands and the real write queue against a database that only remembers what was written. */
class StudyReviewTest {
    private val written = mutableListOf<StoredRecord>()
    private val dao = Proxy.newProxyInstance(StudyDao::class.java.classLoader, arrayOf(StudyDao::class.java)) { _, method, args ->
        check(method.name == "put") { "Unexpected database call: ${method.name}" }
        written += args.first() as StoredRecord
        Unit
    } as StudyDao
    private val database = object : StudyDatabase() {
        override fun dao() = dao
        override fun createInvalidationTracker() = error("Not observed in this test")
        override fun clearAllTables() = error("Never cleared in this test")
    }

    private fun review(initial: StudyUiState, block: suspend StudyReview.(MutableStateFlow<StudyUiState>) -> Unit) = runBlocking {
        val state = MutableStateFlow(initial.copy(loading = false))
        val writing = CoroutineScope(coroutineContext + Job())
        var clock = 1_000L
        StudyReview(state, StudyWriter(writing, database, state)) { clock++ }.block(state)
        state.first { it.pendingWrites == 0 }
        writing.cancel()
    }

    private fun item(id: String, family: String = id, skill: String = "sat_algebra") = Exercise(id, exam = Exam.SAT, skillId = skill, split = ContentSplit.PRACTICE,
        familyId = family, sourceId = id, type = ExerciseType.SHORT_ANSWER, prompt = id, acceptedAnswers = listOf("1"), author = "Test fixture")
    private fun wrong(source: Exercise, time: Long) = Attempt("miss-${source.id}", source.id, 1, Exam.SAT, source.skillId, "2", false, time, workId = "work-${source.id}", familyId = source.familyId, sourceId = source.sourceId)
    private fun state(items: List<Exercise>, attempts: List<Attempt>) = StudyUiState(settings = Settings(exam = Exam.SAT),
        history = StudyHistory(ContentPack(id = "test", version = 1, title = LocalizedText(), skills = emptyList(), lessons = emptyList(), exercises = items), attempts = attempts))

    @Test fun typingAPlanWritesOnlyTheNewestText() {
        val essay = WritingRevision(Exam.SAT, "essay", 1, "work", 1, "Long essay.", createdAt = 1)
        review(StudyUiState(settings = Settings(exam = Exam.SAT), revisions = mapOf(essay.id to essay))) { state ->
            val plan = "Compare the two figures first."
            plan.indices.forEach { revisionPlan("work", 1, plan.take(it + 1)) }
            assertEquals(1, state.value.pendingWrites)
            state.first { it.pendingWrites == 0 }
            assertEquals(plan, storageJson.decodeFromString<WritingRevision>(written.single().payload).plan)
            // A mark is a decision of its own: it is written after the plan and keeps it.
            revisionPlan("work", 1, "Shorter plan.")
            markCheck("work", 1, "view", CheckMark.YES)
            assertEquals(2, state.value.pendingWrites)
            state.first { it.pendingWrites == 0 }
            val last = storageJson.decodeFromString<WritingRevision>(written.last().payload)
            assertEquals("Shorter plan.", last.plan)
            assertEquals(CheckMark.YES, last.checks["view"])
        }
    }

    @Test fun queueingAllShownGivesEachOpenMistakeItsOwnQuestionAndCanBeUndone() {
        val first = item("a1", "linear"); val second = item("a2", "linear"); val done = item("a3", "linear")
        val spare = listOf(item("b1"), item("b2"))
        val missed = listOf(first, second, done)
        val initial = state(missed + spare, missed.mapIndexed { index, source -> wrong(source, 100L + index) })
        review(initial) { state ->
            notebookNote("miss-a1", "Sign error")
            resolveMistake("miss-a3", true)
            val sources = missed.associateBy { "miss-${it.id}" }
            assertEquals(setOf("miss-a1", "miss-a2"), queueFollowUps(sources))
            fun queue() = Notebook.pending(state.value.notebook.values, state.value.attempts, Exam.SAT)
            assertEquals(setOf("b1", "b2"), queue().map { it.queuedExerciseId }.toSet())
            // Nothing is left to queue, and asking again changes nothing.
            assertEquals(emptySet<String>(), queueFollowUps(sources))
            removeFromQueue("miss-a1")
            assertEquals(listOf("miss-a2"), queue().map { it.attemptId })
            assertEquals("Sign error", state.value.notebook.getValue("miss-a1").note)
            assertEquals(initial.attempts, state.value.attempts)
        }
    }

    @Test fun takingADraftOffTheListChangesNothingElse() {
        val draft = StudyDraft(Exam.SAT, "a1", 1, "Half an answer", "work", 40, 1, "take.wav", updatedAt = 7, recordingPaths = listOf("take.wav"), note = "x = 2")
        val submitted = draft.copy(workId = "sent", submitted = true)
        review(StudyUiState(drafts = listOf(draft, submitted).associateBy { it.key })) { state ->
            dismissDraft(draft.key, true)
            val hidden = state.value.drafts.getValue(draft.key)
            assertNotNull(hidden.dismissedAt)
            assertEquals(draft, hidden.copy(dismissedAt = null))
            state.first { it.pendingWrites == 0 }
            assertEquals(hidden, storageJson.decodeFromString<StudyDraft>(written.single().payload))
            dismissDraft(draft.key, false)
            assertEquals(draft, state.value.drafts.getValue(draft.key))
            dismissDraft(submitted.key, true)
            assertNull(state.value.drafts.getValue(submitted.key).dismissedAt)
        }
        // A draft saved before this field existed still opens.
        val old = storageJson.encodeToString(StudyDraft.serializer(), draft).replace(",\"dismissedAt\":null", "")
        assertFalse("dismissedAt" in old)
        assertEquals(draft, storageJson.decodeFromString<StudyDraft>(old))
    }
}
