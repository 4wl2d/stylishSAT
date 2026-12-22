package com.tomilov.stylishsat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.KeepScreenOn
import com.tomilov.stylishsat.ui.theme.Study
import kotlinx.coroutines.delay

/** A section or an exam paper: one clock per part, one playback position per recording. */
@Composable
fun PaperScreen(s: StudyUiState, vm: StudyViewModel, runId: String, openRevision: (String) -> Unit,
    openAttempt: (String, List<String>) -> Unit, close: () -> Unit) {
    val run = s.papers[runId]
    if (run == null) { LaunchedEffect(runId) { close() }; return }
    val title = paperTitle(run, s.language)
    Column(Modifier.fillMaxSize().background(Study.colors.paper).semantics { paneTitle = title }.statusBarsPadding().imePadding()) {
        if (run.active && run.phase != PaperPhase.FINISHED) PaperWorking(s, vm, run, close)
        else PaperResults(s, run, openRevision, openAttempt, close)
    }
}

fun paperTitle(run: PaperRun, l: Language): String = when (run.kind) {
    PaperKind.SECTION -> run.parts.firstOrNull()?.title.orEmpty().studyText()
    PaperKind.SAT -> when {
        run.stages.all { it.startsWith("RW") } -> l.label("SAT: Reading and Writing", "SAT: Reading and Writing")
        run.stages.all { it.startsWith("MATH") } -> l.label("SAT: Math", "SAT: Math")
        else -> l.label("Digital SAT: full paper", "Digital SAT: полный вариант")
    }
    PaperKind.IELTS_READING -> "IELTS Academic Reading"
    PaperKind.IELTS_LISTENING -> "IELTS Listening"
    PaperKind.IELTS_WRITING -> "IELTS Academic Writing"
}

fun paperPartTitle(part: PaperPart, l: Language): String = part.stage?.let { stageTitle(it, l) } ?: part.title.studyText()

/** What every view of a running part shares: the sitting, the messages pinned to the page and the ways out of it. */
internal class PaperPage(
    val vm: StudyViewModel,
    val run: PaperRun,
    val part: PaperPart,
    val l: Language,
    val hideClock: Boolean,
    /** A message that leaves by itself, such as "5 minutes left". */
    val strip: String?,
    /** Index of a question that a sheet should bring into view; [arrived] clears it. */
    val target: Int?,
    val arrived: () -> Unit,
    val jump: (Int) -> Unit,
    val submit: () -> Unit,
    val leave: () -> Unit,
    val close: () -> Unit,
) {
    val timeUp = run.timeUp(part)
}

@Composable
private fun ColumnScope.PaperWorking(s: StudyUiState, vm: StudyViewModel, run: PaperRun, close: () -> Unit) {
    val part = run.part ?: return
    val l = s.language
    val lifecycle = LocalLifecycleOwner.current
    val timeUp = run.timeUp(part)
    if (!timeUp) LaunchedEffect(run.id, part.id, run.phase, lifecycle) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { delay(1000); vm.sittings.paperTick(run.id, part.id) }
        }
    }
    KeepScreenOn(run.phase != PaperPhase.BREAK && !timeUp)
    TimeUpHaptic(run, part, timeUp)
    var targetValue by remember(run.id, part.id) { mutableStateOf<Int?>(null) }
    var confirmValue by rememberSaveable(run.id, part.id) { mutableStateOf(false) }
    var leaveValue by rememberSaveable(run.id) { mutableStateOf(false) }
    val submitNow = { vm.sittings.submitPaperPart(run.id, part.id) }
    val jump = { index: Int ->
        if (part.oneAtATime) vm.sittings.paperGo(run.id, index)
        else {
            vm.sittings.paperOpenSource(run.id, part.exercises[index].sourceId)
            targetValue = index
        }
    }
    val page = PaperPage(vm, run, part, l, s.settings.hideClock, rememberPaperStrip(run, part, l), targetValue, { targetValue = null }, jump,
        submit = { if (run.asksBeforeSubmitting(part)) confirmValue = true else submitNow() }, leave = { leaveValue = true }, close = close)
    BackHandler(run.reviewing) { vm.sittings.paperReview(run.id, false) }
    when {
        run.phase == PaperPhase.BREAK -> BreakView(page)
        part.oneAtATime -> ModuleView(page)
        else -> SheetView(page)
    }
    if (confirmValue) SubmitDialog(run, part, l, { confirmValue = false; jump(it) }, { confirmValue = false; submitNow() }) { confirmValue = false }
    if (leaveValue) LeavePaperDialog(run, l, { leaveValue = false; vm.sittings.abandonPaper(run.id); close() }) { leaveValue = false }
}

/** One pulse when the clock runs out in front of the learner, not when a finished clock is opened again. */
@Composable
private fun TimeUpHaptic(run: PaperRun, part: PaperPart, timeUp: Boolean) {
    val haptic = LocalHapticFeedback.current
    var knownValue by rememberSaveable(run.id, part.id, run.phase) { mutableStateOf(timeUp) }
    LaunchedEffect(timeUp) {
        if (timeUp && !knownValue) haptic.performHapticFeedback(HapticFeedbackType.Reject)
        knownValue = timeUp
    }
}

/** Time warnings and the start of the check time, each once. Coming back below a warning does not repeat it. */
@Composable
private fun rememberPaperStrip(run: PaperRun, part: PaperPart, l: Language): String? {
    val haptic = LocalHapticFeedback.current
    val accessibility = LocalAccessibilityManager.current
    val remaining = run.remaining(part)
    var shownValue by remember(run.id, part.id) { mutableStateOf<String?>(null) }
    var phaseValue by remember(run.id, part.id) { mutableStateOf(run.phase) }
    var previousValue by remember(run.id, part.id, run.phase) { mutableStateOf(remaining) }
    LaunchedEffect(run.phase, remaining) {
        val before = previousValue
        val limit = run.limit(part)
        val message = when {
            run.phase == PaperPhase.BREAK || before == null || remaining == null || limit == null -> null
            run.phase == PaperPhase.TRANSFER && phaseValue == PaperPhase.WORKING ->
                l.label("Recordings are over. Time to check: ${clock(remaining)}", "Записи закончились. Время на проверку: ${clock(remaining)}")
            else -> timeWarning(before, remaining, limit)?.let { timeLeft(it, l) }
        }
        phaseValue = run.phase
        previousValue = remaining
        if (message != null) {
            shownValue = message
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    LaunchedEffect(shownValue) {
        if (shownValue == null) return@LaunchedEffect
        delay(accessibility?.calculateRecommendedTimeoutMillis(STRIP_MILLIS, containsText = true) ?: STRIP_MILLIS)
        shownValue = null
    }
    return shownValue
}

private const val STRIP_MILLIS = 5_000L
