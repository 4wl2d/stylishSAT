package com.tomilov.stylishsat

import com.tomilov.stylishsat.ai.LocalProblem
import com.tomilov.stylishsat.ai.LocalRuntimeException
import com.tomilov.stylishsat.ai.TutorEngine
import com.tomilov.stylishsat.ai.TutorEvent
import com.tomilov.stylishsat.ai.TutorRequest
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.SpeechTranscriber
import com.tomilov.stylishsat.speech.Transcript
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class StudyAssistTest {
    private val exercise = Exercise("talk", exam = Exam.IELTS, skillId = "speaking", split = ContentSplit.PRACTICE, familyId = "f", type = ExerciseType.SPEAKING,
        prompt = "Describe a place.", author = "Fixture")

    private inner class Desk(scope: CoroutineScope, draft: String = "") {
        val events = Channel<TutorEvent>(Channel.UNLIMITED)
        val speech = CompletableDeferred<String>()
        var cancelled = false
        val saved = mutableListOf<Pair<String, String>>()
        val state = MutableStateFlow(StudyUiState(loading = false, settings = Settings(exam = Exam.IELTS, language = Language.EN),
            sessions = mapOf(Exam.IELTS to StudySession("s", Exam.IELTS, ContentSplit.PRACTICE, listOf(exercise, exercise), draft = draft))))
        private val tutor = object : TutorEngine {
            override fun explain(request: TutorRequest): Flow<TutorEvent> = events.receiveAsFlow()
        }
        private val transcriber = object : SpeechTranscriber {
            override suspend fun transcribe(recording: File) = Transcript(try { speech.await() } catch (stopped: CancellationException) { cancelled = true; throw stopped })
        }
        val assist = StudyAssist(scope, state, tutor, transcriber, { emptyList() }, { text, step -> saved += text to step }, { text, _ -> edit { copy(draft = text, draftRevision = draftRevision + 1) } })
        fun edit(change: StudySession.() -> StudySession) { state.value = state.value.copy(sessions = mapOf(Exam.IELTS to state.value.session!!.change())) }
    }

    /** All work runs on this one thread, like the main thread in the app. */
    private fun desk(draft: String = "", block: suspend Desk.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try { Desk(scope, draft).block() } finally { scope.cancel() }
    }
    private suspend fun settle() = repeat(20) { yield() }

    @Test fun aWholeAnswerIsSavedOnceForItsStep() = desk {
        assist.explain()
        assist.explain()
        listOf(TutorEvent.Loading, TutorEvent.Text("Why "), TutorEvent.Text("it works.")).forEach { events.send(it) }
        settle()
        assertEquals(LocalAnswer("s:0", "Why it works.", WorkStage.WRITING), assist.answer.value)
        assertTrue("An unfinished text is not saved", saved.isEmpty())
        events.send(TutorEvent.Complete(1, 1))
        settle()
        assertEquals(WorkStage.DONE, assist.answer.value!!.stage)
        assertEquals(listOf("Why it works." to "s:0"), saved)
    }

    @Test fun stoppingKeepsTheIncompleteTextAndSavesNothing() = desk {
        assist.explain()
        events.send(TutorEvent.Text("Only the begin"))
        settle()
        assist.stopExplaining()
        events.send(TutorEvent.Text("ning.")); events.send(TutorEvent.Complete(1, 1))
        settle()
        assertEquals(LocalAnswer("s:0", "Only the begin", WorkStage.STOPPED), assist.answer.value)
        assertTrue(saved.isEmpty())
    }

    @Test fun anotherStepEndsTheWork() = desk {
        assist.explain()
        events.send(TutorEvent.Text("Late"))
        settle()
        edit { copy(index = 1) }
        settle()
        assertNull(assist.answer.value)
        events.send(TutorEvent.Complete(1, 1))
        settle()
        assertTrue(saved.isEmpty())
        assist.explain()
        settle()
        assertEquals("s:1", assist.answer.value!!.stepKey)
    }

    @Test fun aFailureKeepsItsReason() = desk {
        assist.explain()
        events.send(TutorEvent.Unavailable("No model", LocalProblem.MODEL_MISSING))
        settle()
        assertEquals(LocalAnswer("s:0", stage = WorkStage.FAILED, problem = LocalProblem.MODEL_MISSING), assist.answer.value)
    }

    @Test fun aTranscriptFillsOnlyAnEmptyEditor() = desk {
        assist.transcribe("take.wav")
        settle()
        assertTrue(assist.transcript.value!!.running)
        speech.complete(" I grew up near the sea. ")
        settle()
        assertEquals("I grew up near the sea.", state.value.session!!.draft)
        assertTrue(assist.transcript.value!!.applied)
    }

    @Test fun textTypedDuringTranscriptionIsKeptAndTheTranscriptWaits() = desk {
        assist.transcribe("take.wav")
        settle()
        edit { copy(draft = "My own notes") }
        speech.complete("I grew up near the sea.")
        settle()
        assertEquals("My own notes", state.value.session!!.draft)
        assertEquals("I grew up near the sea.", assist.transcript.value!!.review)
    }

    @Test fun silenceLeavesTheEditorAlone() = desk {
        assist.transcribe("take.wav")
        speech.complete("[BLANK_AUDIO]")
        settle()
        assertEquals("", state.value.session!!.draft)
        assertEquals(LocalProblem.NO_SPEECH, assist.transcript.value!!.problem)
    }

    @Test fun transcriptionEndsWhenStoppedOrWhenTheAnswerIsSaved() {
        desk {
            assist.transcribe("take.wav"); settle()
            assist.stopTranscribing(); settle()
            assertTrue(cancelled)
            assertNull(assist.transcript.value)
        }
        desk {
            assist.transcribe("take.wav"); settle()
            edit { copy(result = AnswerResult(AnswerStatus.NEEDS_REVIEW, null, LocalizedText("Saved"))) }; settle()
            assertTrue(cancelled)
            assertNull(assist.transcript.value)
        }
    }

    @Test fun aTranscriptionFailureIsNamedWithoutItsTechnicalText() = desk {
        assist.transcribe("take.wav")
        speech.completeExceptionally(LocalRuntimeException(LocalProblem.LOW_MEMORY, "Not enough free RAM"))
        settle()
        assertEquals(LocalProblem.LOW_MEMORY, assist.transcript.value!!.problem)
    }

    @Test fun everyProblemReadsInBothLanguages() {
        LocalProblem.entries.forEach { problem ->
            assertTrue(problem.name, problem.text.en.isNotBlank())
            assertTrue(problem.name, problem.text.ru.contains(Regex("[а-яё]{3,}")))
        }
    }

    @Test fun theSameFeedbackIsRecognisedForTheSameAnswerOnly() {
        fun note(text: String, source: String = EXTERNAL_FEEDBACK, attempt: String? = "a1") =
            Feedback("f", exercise.id, text, source, 1, exerciseVersion = exercise.version, attemptId = attempt, exam = exercise.exam)
        val saved = listOf(note("Good linking."), note("Local text.", LOCAL_AI), note("Newer local text.", LOCAL_AI))
        assertTrue(saved.hasFeedback("a1", exercise, EXTERNAL_FEEDBACK, " Good linking.\n"))
        assertFalse(saved.hasFeedback("a1", exercise, EXTERNAL_FEEDBACK, "Good linking. Watch articles."))
        assertFalse(saved.hasFeedback("a2", exercise, EXTERNAL_FEEDBACK, "Good linking."))
        assertFalse(saved.hasFeedback("a1", exercise, LOCAL_AI, "Good linking."))
        assertEquals("Newer local text.", saved.localAnswer("a1", exercise))
        assertNull(saved.localAnswer("a2", exercise))
        assertEquals("A local answer from an older version leaves the external field", "", saved.externalText("Local text."))
        assertEquals("Good linking.", saved.externalText("Good linking."))
    }
}
