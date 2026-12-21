package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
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
fun SessionScreen(s: StudyUiState, vm: StudyViewModel, modifier: Modifier, openRevision: (String) -> Unit, close: () -> Unit, again: () -> Unit) {
    val session = s.session ?: return
    val exercise = session.exercise ?: return
    val l = s.language
    val c = Study.colors
    // Compose owns live editing. Persistence follows the editor, and a new draft revision recreates the editor once.
    val answerState = key(session.id, session.index, session.draftRevision) { rememberTextFieldState(initialText = session.draft) }
    if (exercise.type != ExerciseType.MULTIPLE_CHOICE && session.result == null && !session.finished) {
        LaunchedEffect(answerState, session.stepKey, session.draftRevision) {
            snapshotFlow { answerState.text.toString() }.collect { vm.draft(it, session.stepKey, session.draftRevision) }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    if (session.kind() == StepKind.Exercise && session.result == null && !session.answerLockedByTimeLimit) {
        LaunchedEffect(session.stepKey, answerState, lifecycleOwner) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(1000)
                    vm.tick(session.stepKey, answerState.text.toString().takeIf { exercise.type != ExerciseType.MULTIPLE_CHOICE }, session.draftRevision)
                }
            }
        }
    }
    val captureValue by vm.runtime.recorder.state.collectAsStateWithLifecycle()
    val recording = captureValue is RecorderState.RecordingAudio
    var menuValue by remember { mutableStateOf(false) }
    // The clock ticks every second; step colours only change with attempts or the step itself.
    val marks = remember(s.attempts, session.id, session.index, session.result, session.finished) { sessionMarks(s, session) }

    Column(modifier.background(c.paper).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.Close, l.label("Close", "Закрыть"), close)
            StepTrack(marks, Modifier.weight(1f).padding(horizontal = 8.dp))
            if (session.kind() == StepKind.Exercise && s.exam.isExam) SessionClock(session, exercise)
            else if (!s.exam.isExam && !session.finished) Meta("${session.index + 1}/${session.stepCount}")
            if (!session.finished) Box {
                GlyphButton(Glyph.More, l.label("More", "Ещё"), { menuValue = true })
                DropdownMenu(menuValue, { menuValue = false }, containerColor = c.raised) {
                    DropdownMenuItem(text = { Text(l.label("Save and end for today", "Сохранить и закончить на сегодня"), style = StudyType.Body) }, enabled = !recording, onClick = {
                        menuValue = false
                        if (exercise.type != ExerciseType.MULTIPLE_CHOICE && session.result == null && session.lessonSeen && session.activity?.isLesson != true)
                            vm.draft(answerState.text.toString(), session.stepKey, session.draftRevision)
                        vm.finishForNow()
                    })
                }
            }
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
                StepKind.Finished -> FinishedStep(s, current, close, again)
                StepKind.Review -> ReviewStep(s, vm, current)
                StepKind.Lesson -> LessonStep(s, vm, current)
                StepKind.Exercise -> ExerciseStep(s, vm, current, if (live) answerState else null, recording, openRevision)
            }
        }
    }
}

@Composable
private fun SessionClock(session: StudySession, exercise: Exercise) {
    val c = Study.colors
    val elapsed = session.previousWorkSeconds + session.activeSeconds
    val limit = session.timeLimitSeconds
    val remaining = limit?.takeIf { session.result == null && !session.continuedWithoutTimeLimit }?.let { (it - elapsed).coerceAtLeast(0) }
    val (text, target) = if (remaining != null) clock(remaining) to if (remaining <= 10) c.bad else c.ink
        else clock(elapsed) to if (exercise.expectedSeconds in 1 until elapsed) c.warn else c.inkSoft
    val color by animateColorAsState(target, StudyMotion.fade(300), label = "clock")
    // The last ten seconds tick visibly; otherwise the clock stays still so it doesn't pull focus.
    Row(Modifier.padding(end = 2.dp).pop(remaining?.takeIf { it in 1..10 }, from = 1.18f), verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(Glyph.Clock, tint = color, size = 15.dp)
        Spacer(Modifier.width(4.dp))
        Text(text, style = StudyType.Mono, color = color)
    }
}

/**
 * Scrolling body plus an action area that stays above the keyboard and navigation bar. In a short window, such as a
 * phone in landscape, the actions move beside the body so they don't cover the question.
 */
@Composable
internal fun StepFrame(scroll: ScrollState = rememberScrollState(), actions: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Study.colors
    val window = studyWindow
    if (window.short && window.width >= 560.dp) Row(Modifier.fillMaxSize()) {
        StepBody(scroll, Modifier.weight(1f), content)
        Column(Modifier.width(236.dp).fillMaxHeight().background(c.paper).verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom), content = actions)
    } else Column(Modifier.fillMaxSize()) {
        StepBody(scroll, Modifier.weight(1f), content)
        Column(Modifier.fillMaxWidth().background(c.paper).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).contentWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

@Composable
private fun StepBody(scroll: ScrollState, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 22.dp).padding(top = 12.dp, bottom = 28.dp).contentWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp), content = content)
}

@Composable
private fun LessonStep(s: StudyUiState, vm: StudyViewModel, session: StudySession) {
    val l = s.language
    val c = Study.colors
    val exercise = session.exercise ?: return
    val pack = s.pack ?: return
    val lesson = session.activity?.lessonId?.let { id -> session.lessonSnapshots.firstOrNull { it.id == id } ?: pack.lessons.firstOrNull { it.id == id } }
        ?: session.lessonSnapshots.firstOrNull { it.skillId == exercise.skillId }
        ?: pack.lessons.firstOrNull { it.skillId == exercise.skillId }
    val skill = pack.skills.find { it.id == exercise.skillId }
    val scene = if (!session.exam.isExam) s.history.curriculum?.book?.bySkill?.get(exercise.skillId) else null
    StepFrame(actions = {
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
        MarkedText(lesson?.title?.text(l) ?: l.label("Before you start", "Перед практикой"), StudyType.Headline, Modifier.rise(1), delayMillis = 260)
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
private fun ReviewStep(s: StudyUiState, vm: StudyViewModel, session: StudySession) {
    val l = s.language
    val c = Study.colors
    val exercise = session.exercise ?: return
    val attempt = s.attempts.lastOrNull { it.exam == session.exam && it.exerciseId == exercise.id && it.exerciseVersion == exercise.version }
    StepFrame(actions = {
        StudyButton(l.label("Review done", "Разбор завершён"), { vm.lessonSeen(session.stepKey) }, Modifier.fillMaxWidth(), arrow = true)
    }) {
        Meta(listOfNotNull(s.pack?.skills?.find { it.id == exercise.skillId }?.title?.text(l), l.label("Review", "Разбор")).joinToString(", "), Modifier.rise(0))
        MarkedText(l.label("Look back at your answer.", "Вернитесь к своему ответу."), StudyType.Headline, Modifier.rise(1), delayMillis = 260)
        if (attempt != null) {
            Text(exercise.prompt.studyText(), Modifier.rise(2), style = StudyType.Question.copy(fontSize = 18.sp, lineHeight = 27.sp), color = c.ink)
            SelectionContainer { AnswerPair(l.label("You", "Вы"), optionLabel(exercise, attempt.answer), wrong = attempt.correct?.not()) }
            if (exercise.acceptedAnswers.isNotEmpty()) AnswerPair(l.label("Key", "Ключ"), exercise.acceptedAnswers.joinToString(" / ") { optionLabel(exercise, it) }, wrong = false)
            Explanation(exercise, l)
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
