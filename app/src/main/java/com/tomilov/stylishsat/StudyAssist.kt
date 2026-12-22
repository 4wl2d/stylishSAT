package com.tomilov.stylishsat

import com.tomilov.stylishsat.ai.LocalProblem
import com.tomilov.stylishsat.ai.TutorEngine
import com.tomilov.stylishsat.ai.TutorEvent
import com.tomilov.stylishsat.ai.TutorExcerpt
import com.tomilov.stylishsat.ai.TutorRequestFactory
import com.tomilov.stylishsat.ai.localProblem
import com.tomilov.stylishsat.domain.Exercise
import com.tomilov.stylishsat.domain.Lesson
import com.tomilov.stylishsat.speech.SpeechTranscriber
import com.tomilov.stylishsat.speech.spokenText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

enum class WorkStage { LOADING, WRITING, DONE, STOPPED, FAILED }

/** A local explanation for one step. Its text is whole only at [WorkStage.DONE]. */
data class LocalAnswer(val stepKey: String, val text: String = "", val stage: WorkStage = WorkStage.LOADING, val problem: LocalProblem? = null) {
    val running get() = stage == WorkStage.LOADING || stage == WorkStage.WRITING
}

/** The transcript of one take. [review] waits for the learner because the editor already held text. */
data class TranscriptWork(val stepKey: String, val running: Boolean = true, val review: String? = null, val applied: Boolean = false, val problem: LocalProblem? = null)

/** Optional work by on-device models for the open step. It outlives a rotation and ends with the step. */
class StudyAssist internal constructor(
    private val scope: CoroutineScope,
    private val state: StateFlow<StudyUiState>,
    private val tutor: TutorEngine,
    private val transcriber: SpeechTranscriber,
    private val lessons: suspend (Exercise) -> List<Lesson>,
    private val saveFeedback: (text: String, stepKey: String) -> Unit,
    private val applyTranscript: (text: String, stepKey: String) -> Unit,
) {
    private val mutableAnswer = MutableStateFlow<LocalAnswer?>(null)
    val answer = mutableAnswer.asStateFlow()
    private val mutableTranscript = MutableStateFlow<TranscriptWork?>(null)
    val transcript = mutableTranscript.asStateFlow()
    private var explaining: Job? = null
    private var transcribing: Job? = null

    /** Runs [block] while [stepKey] stays open. Leaving the step ends it, and [forget] clears what it was showing. */
    private fun launchFor(stepKey: String, open: (StudySession) -> Boolean, forget: () -> Unit, block: suspend () -> Unit): Job = scope.launch {
        val work = launch { block() }
        val watch = launch {
            state.first { it.session?.takeIf(open)?.stepKey != stepKey }
            work.cancel()
            forget()
        }
        work.join()
        watch.cancel()
    }

    fun explain() {
        val s = state.value
        val session = s.session?.takeUnless { it.finished } ?: return
        val exercise = session.exercise ?: return
        val key = session.stepKey
        if (mutableAnswer.value?.let { it.stepKey == key && it.running } == true) return
        mutableAnswer.value = LocalAnswer(key)
        fun change(change: LocalAnswer.() -> LocalAnswer) {
            mutableAnswer.value = mutableAnswer.value?.takeIf { it.stepKey == key && it.running }?.change() ?: return
        }
        explaining = launchFor(key, { !it.finished }, { if (mutableAnswer.value?.stepKey == key) mutableAnswer.value = null }) {
            try {
                val request = TutorRequestFactory.create(exercise, session.draft, s.language)
                val extra = lessons(exercise).map { TutorExcerpt(it.id, it.body.text(s.language) + "\n" + it.workedExample.text(s.language)) }
                tutor.explain(request.copy(excerpts = request.excerpts + extra)).collect { event ->
                    when (event) {
                        TutorEvent.Loading -> Unit
                        is TutorEvent.Text -> change { copy(text = text + event.delta, stage = WorkStage.WRITING) }
                        is TutorEvent.Complete -> {
                            change { copy(stage = WorkStage.DONE) }
                            mutableAnswer.value?.takeIf { it.stepKey == key && it.stage == WorkStage.DONE }?.let { saveFeedback(it.text, key) }
                        }
                        is TutorEvent.Failure -> change { copy(stage = WorkStage.FAILED, problem = event.problem) }
                        is TutorEvent.Unavailable -> change { copy(stage = WorkStage.FAILED, problem = event.problem) }
                        is TutorEvent.TooLong -> change { copy(stage = WorkStage.FAILED, problem = LocalProblem.TOO_LONG) }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) { change { copy(stage = WorkStage.FAILED, problem = error.localProblem) } }
        }
    }

    /** Keeps what was written so far on the screen. An unfinished text is never saved. */
    fun stopExplaining() {
        mutableAnswer.value = mutableAnswer.value?.let { if (it.running) it.copy(stage = WorkStage.STOPPED) else it }
        explaining?.cancel()
    }

    fun transcribe(path: String) {
        val session = state.value.session?.takeIf { it.result == null && !it.finished } ?: return
        val key = session.stepKey
        if (mutableTranscript.value?.let { it.stepKey == key && it.running } == true) return
        mutableTranscript.value = TranscriptWork(key)
        transcribing = launchFor(key, { it.result == null && !it.finished }, { if (mutableTranscript.value?.stepKey == key) clearTranscript() }) {
            val finished = try {
                val text = spokenText(transcriber.transcribe(File(path)).text)
                val now = state.value.session?.takeIf { it.stepKey == key }
                when {
                    text == null -> TranscriptWork(key, running = false, problem = LocalProblem.NO_SPEECH)
                    // Text typed before or during the work belongs to the learner. The transcript waits beside it.
                    session.draft.isNotBlank() || now?.draft?.isNotBlank() == true -> TranscriptWork(key, running = false, review = text)
                    else -> TranscriptWork(key, running = false, applied = true).also { applyTranscript(text, key) }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) { TranscriptWork(key, running = false, problem = error.localProblem) }
            mutableTranscript.value = finished
        }
    }

    fun stopTranscribing() {
        transcribing?.cancel()
        clearTranscript()
    }

    /** After the learner used the transcript, or recorded something new. */
    fun clearTranscript() { mutableTranscript.value = null }
}
