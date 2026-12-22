package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.RecorderState
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay

private enum class StepKind { Finished, Review, Lesson, Exercise }

private fun StudySession.kind(): StepKind = when {
    finished -> StepKind.Finished
    activity?.kind == ActivityKind.REVIEW && activity?.lessonId == null -> StepKind.Review
    !lessonSeen -> StepKind.Lesson
    else -> StepKind.Exercise
}

/** One animated page per step phase; a lesson and its exercise share a step but not a page. */
private fun StudySession.phase(): String = "$id:$index:${kind()}"

@Composable
fun SessionScreen(s: StudyUiState, vm: StudyViewModel, modifier: Modifier, openRevision: (String) -> Unit,
    openAttempt: (String, List<String>) -> Unit, close: () -> Unit, again: () -> Unit) {
    val session = s.session ?: return
    val exercise = session.exercise ?: return
    val l = s.language
    val c = Study.colors
    val answering = session.kind() == StepKind.Exercise
    // Compose owns live editing. Persistence follows the editor, and a new draft revision recreates the editor once.
    // An answer that is picked rather than typed has no editor, so an empty one can never replace the pick.
    val picks = remember(exercise) { exercise.picksAnswer }
    val answerState = key(session.id, session.index, session.draftRevision) { rememberTextFieldState(initialText = session.draft) }
    if (!picks && session.result == null && !session.finished) {
        LaunchedEffect(answerState, session.stepKey, session.draftRevision) {
            snapshotFlow { answerState.text.toString() }.collect { vm.draft(it, session.stepKey, session.draftRevision) }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val running = answering && session.result == null && !session.answerLockedByTimeLimit
    if (running) LaunchedEffect(session.stepKey, answerState, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(1000)
                vm.tick(session.stepKey, answerState.text.toString().takeUnless { picks }, session.draftRevision)
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.saveClock() }
    DisposableEffect(vm) { onDispose { vm.saveClock() } }
    // A limit runs whether or not the screen is touched, so a long passage must not put it to sleep.
    KeepScreenOn(running && session.timeLimitSeconds != null && !session.continuedWithoutTimeLimit)
    val captureValue by vm.runtime.recorder.state.collectAsStateWithLifecycle()
    val recording = captureValue is RecorderState.RecordingAudio
    val modes = rememberSaveable(session.id, saver = ToolModes.Saver) { ToolModes() }
    // The clock ticks every second; step colours only change with attempts or the step itself.
    val marks = remember(s.attempts, session.id, session.index, session.result, session.finished) { sessionMarks(s, session) }

    Column(modifier.background(c.paper).statusBarsPadding().imePadding()) {
        // In landscape the keyboard leaves a few lines. They belong to the question, and Back still closes the keyboard first.
        if (!studyWindow.short || !keyboardOpen()) {
            val saveText = {
                if (!picks && session.result == null && session.lessonSeen && session.activity?.isLesson != true)
                    vm.draft(answerState.text.toString(), session.stepKey, session.draftRevision)
            }
            SessionHeader(session, marks, l, answering, recording, s.settings.hideClock,
                toggleClock = { vm.changeSettings { it.copy(hideClock = !it.hideClock) } }, close = close,
                finish = { saveText(); vm.finishForNow() },
                dismiss = {
                    saveText()
                    if (vm.dismissDraft()) {
                        close()
                        vm.notify("Draft removed from the list. It returns with the same question.", "Черновик убран из списка. Он вернётся вместе с этим заданием.")
                    }
                })
        }
        val reduced = LocalReducedMotion.current
        AnimatedContent(session, Modifier.weight(1f), contentKey = { it.phase() }, transitionSpec = {
            when {
                reduced -> fadeIn(StudyMotion.fade(160)) togetherWith fadeOut(StudyMotion.fade(90))
                // The summary lands like a card being placed; every other step slides on like a page turn.
                targetState.finished -> (fadeIn(StudyMotion.fade(200, 60)) + scaleIn(StudyMotion.settle(), 0.9f)) togetherWith
                    (fadeOut(StudyMotion.fade(120)) + scaleOut(StudyMotion.settle(), 1.04f))
                else -> (slideInHorizontally(StudyMotion.page) { it / 4 } + fadeIn(StudyMotion.fade(180, 30))) togetherWith
                    (slideOutHorizontally(StudyMotion.page) { -it / 6 } + fadeOut(StudyMotion.fade(110)))
            }
        }, label = "step") { target ->
            // An outgoing page renders its own snapshot; only the live page gets the live editor.
            val live = target.phase() == session.phase()
            val current = if (live) session else target
            when (current.kind()) {
                StepKind.Finished -> FinishedStep(s, current, openAttempt, close, again)
                StepKind.Review -> ReviewStep(s, vm, current, live)
                StepKind.Lesson -> LessonStep(s, vm, current, live)
                StepKind.Exercise -> ExerciseStep(s, vm, current, if (live) answerState else null, recording, modes, openRevision)
            }
        }
    }
}

@Composable
private fun LessonStep(s: StudyUiState, vm: StudyViewModel, session: StudySession, live: Boolean) {
    val l = s.language
    val c = Study.colors
    val exercise = session.exercise ?: return
    val pack = s.pack ?: return
    val lesson = session.activity?.lessonId?.let { id -> session.lessonSnapshots.firstOrNull { it.id == id } ?: pack.lessons.firstOrNull { it.id == id } }
        ?: session.lessonSnapshots.firstOrNull { it.skillId == exercise.skillId }
        ?: pack.lessons.firstOrNull { it.skillId == exercise.skillId }
    val skill = pack.skills.find { it.id == exercise.skillId }
    val scene = if (!session.exam.isExam) s.history.curriculum?.book?.bySkill?.get(exercise.skillId) else null
    StepFrame(modifier = Modifier.stepKeys(live) { vm.lessonSeen(session.stepKey) }, actions = {
        if (session.activity?.remainingMinutes?.let { it > 0 } == true)
            StudyButton(l.label("Finish this lesson tomorrow", "Дочитать завтра"), { vm.checkpoint(session.stepKey) }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
        StudyButton(if (session.activity != null) l.label("Got it", "Понятно") else l.label("Start practice", "К практике"),
            { vm.lessonSeen(session.stepKey) }, Modifier.fillMaxWidth(), arrow = true)
    }) {
        if (scene != null) {
            PortPostcard(scene.district, Modifier.fillMaxWidth().aspectRatio(2.57f).clip(RoundedCornerShape(22.dp)))
            Meta(scene.district.title.text(l) + "  /  " + scene.title.text(l))
            MarkedText(scene.phrase, StudyType.Headline, Modifier.rise(1))
            MarginNote(Modifier.rise(2)) {
                Text((lesson ?: scene.lesson).workedExample.text(l), style = StudyType.Reading, color = c.ink)
            }
            Text((lesson ?: scene.lesson).body.text(l), style = StudyType.Body, color = c.inkSoft)
            return@StepFrame
        }
        Meta(listOfNotNull(skill?.title?.text(l), l.label("Lesson", "Урок"), (session.activity?.minutes ?: lesson?.estimatedMinutes)?.let { minutes(it, l) }).joinToString(", "), Modifier.rise(0))
        MarkedText(lesson?.title?.text(l) ?: l.label("Before you start", "Перед практикой"), StudyType.Headline, Modifier.rise(1).semantics { heading() }, delayMillis = 260)
        if (session.activity?.continuation == true) Meta(l.label("Continued from last time", "Продолжение с прошлого раза"), Modifier.rise(1), color = c.ink)
        lesson?.let {
            SelectionContainer(Modifier.rise(2)) { Text(it.body.text(l), style = StudyType.Reading, color = c.ink) }
            MarginNote(Modifier.rise(3)) {
                Meta(l.label("Worked example", "Разобранный пример"))
                SelectionContainer { Text(it.workedExample.text(l), style = StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 27.sp), color = c.ink) }
            }
            TryTheIdea(s, it)
        }
    }
}

@Composable
private fun ReviewStep(s: StudyUiState, vm: StudyViewModel, session: StudySession, live: Boolean) {
    val l = s.language
    val c = Study.colors
    val exercise = session.exercise ?: return
    val attempt = s.attempts.lastOrNull { it.exam == session.exam && it.exerciseId == exercise.id && it.exerciseVersion == exercise.version }
    StepFrame(modifier = Modifier.stepKeys(live) { vm.lessonSeen(session.stepKey) }, actions = {
        StudyButton(l.label("Review done", "Разбор завершён"), { vm.lessonSeen(session.stepKey) }, Modifier.fillMaxWidth(), arrow = true)
    }) {
        Meta(listOfNotNull(s.pack?.skills?.find { it.id == exercise.skillId }?.title?.text(l), l.label("Review", "Разбор")).joinToString(", "), Modifier.rise(0))
        MarkedText(l.label("Look back at your answer.", "Вернитесь к своему ответу."), StudyType.Headline, Modifier.rise(1).semantics { heading() }, delayMillis = 260)
        if (attempt != null) {
            SavedQuestion(exercise, attempt, l)
            exercise.sampleAnswer?.let { SampleAnswer(it, l) }
            exercise.sampleAudioAssetPath?.let { ListeningPlayer(it, l, sample = true) }
            Text(l.label("Say the rule in your own words and pick one correction to practise next. This review isn't graded.",
                "Сформулируйте правило своими словами и выберите одно исправление для практики. Разбор не оценивается."), style = StudyType.Small, color = c.inkSoft)
        } else {
            Text(l.label("No saved answer is available for this review. Revisit the skill lesson in the library first.",
                "Для разбора нет сохранённого ответа. Сначала повторите урок в библиотеке."), style = StudyType.Body, color = c.inkSoft)
        }
    }
}
