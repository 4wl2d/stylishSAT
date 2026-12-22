package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Longer passages get a jump control, because the question starts more than a screen below. */
private const val LONG_PASSAGE_WORDS = 150

/** The answer is picked from a list or from fixed labels, so the text editor takes no part in it. */
internal val Exercise.picksAnswer: Boolean get() = type == ExerciseType.MULTIPLE_CHOICE || labelChoices.isNotEmpty()

/** Crossing out and highlighting stay on from question to question until the learner turns them off. */
@Stable
internal class ToolModes(eliminating: Boolean = false, highlighting: Boolean = false) {
    var eliminating by mutableStateOf(eliminating)
    var highlighting by mutableStateOf(highlighting)
    companion object {
        val Saver = listSaver<ToolModes, Boolean>({ listOf(it.eliminating, it.highlighting) }, { ToolModes(it[0], it[1]) })
    }
}

private class StepAction(val text: String, val enabled: Boolean, val run: () -> Unit)

@Composable
internal fun ExerciseStep(s: StudyUiState, vm: StudyViewModel, session: StudySession, answerState: TextFieldState?, recording: Boolean, modes: ToolModes, openRevision: (String) -> Unit) {
    val l = s.language
    val c = Study.colors
    val exercise = session.exercise ?: return
    val pack = s.pack ?: return
    val result = session.result
    val locked = result == null && session.answerLockedByTimeLimit
    val answerEnabled = answerState != null && result == null && !locked
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val resultAnchor = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    var announcedValue by remember(session.stepKey) { mutableStateOf(result != null) }
    // Celebration and head-shakes belong to the moment of checking, not to a result shown again later.
    var liveValue by remember(session.stepKey) { mutableStateOf(false) }
    LaunchedEffect(result) {
        if (result != null && !announcedValue) {
            announcedValue = true
            liveValue = true
            haptic.performHapticFeedback(if (result.correct == false) HapticFeedbackType.Reject else HapticFeedbackType.Confirm)
            delay(60)
            resultAnchor.bringIntoView(Rect(0f, 0f, 1f, with(density) { 220.dp.toPx() }))
        }
    }
    var lockedValue by remember(session.stepKey) { mutableStateOf(locked) }
    LaunchedEffect(locked) {
        if (locked && !lockedValue) haptic.performHapticFeedback(HapticFeedbackType.Reject)
        lockedValue = locked
    }
    // A hint opens below the answer, so the one just asked for scrolls into view, clear of the jump control.
    val hintAnchor = remember { BringIntoViewRequester() }
    var hintSize by remember { mutableStateOf(IntSize.Zero) }
    var hintsValue by remember(session.stepKey) { mutableIntStateOf(session.hintsUsed) }
    LaunchedEffect(session.hintsUsed) {
        if (session.hintsUsed > hintsValue) {
            delay(60)
            hintAnchor.bringIntoView(hintSize.toSize().toRect().run { copy(bottom = bottom + with(density) { 72.dp.toPx() }) })
        }
        hintsValue = session.hintsUsed
    }

    val picks = remember(exercise) { exercise.picksAnswer }
    val open = exercise.type == ExerciseType.WRITING || exercise.type == ExerciseType.SPEAKING
    // Text that names no label is not shown, so it cannot be checked either.
    val typed = if (exercise.labelChoices.isNotEmpty()) exercise.chosenLabel(session.draft) else if (picks) session.draft else answerState?.text?.toString() ?: session.draft
    val saveTyped = { if (answerState != null && !picks) vm.draft(answerState.text.toString(), session.stepKey, session.draftRevision) }
    val take = session.recordingPath?.takeIf { exercise.type == ExerciseType.SPEAKING && !recording }
    val usableTakeValue by produceState<Boolean?>(null, take, session.stepKey) {
        value = take?.let { vm.runtime.recorder.canSubmit(it) }
    }
    val spoken = take != null && usableTakeValue == true
    val ready = (spoken || typed.isNotBlank()) && !recording && answerState != null
    val keyboard = LocalSoftwareKeyboardController.current
    val typing = keyboardOpen()
    var writingValue by remember(session.stepKey) { mutableStateOf(false) }
    var refusedValue by remember(session.stepKey) { mutableStateOf<String?>(null) }
    val send = {
        saveTyped()
        if (AnswerChecker.unreadable(exercise, typed)) {
            // The field says what to change; the keyboard and the cursor stay where they are.
            refusedValue = typed
            haptic.performHapticFeedback(HapticFeedbackType.Reject)
        } else {
            keyboard?.hide()
            vm.submit(expectedStep = session.stepKey)
        }
    }
    val pick: (String) -> Unit = { option ->
        if (session.draft != option) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        if (option in session.eliminated) vm.sessionEliminate(option, session.stepKey)
        vm.draft(option, session.stepKey)
    }
    val wrongNow = if (liveValue && result?.correct == false) session.stepKey else null
    val rightNow = if (liveValue && result?.correct == true) session.stepKey else null

    var toolValue by rememberSaveable(session.stepKey) { mutableStateOf<WorkTool?>(null) }
    var taskValue by rememberSaveable(session.stepKey) { mutableStateOf(false) }
    // Speed, loop and transcript times are practice aids: timed checks and the diagnostic keep the plain player until marked.
    val practiceAudio = session.mode == ContentSplit.PRACTICE || result != null
    val clip = exercise.audioAssetPath?.takeIf { practiceAudio }?.let { rememberClipPlayer(it) }
    val evidence = remember(exercise, result != null) { if (result == null) emptyList() else exercise.evidenceInPassage() }
    val said = remember(exercise, result != null) { if (result == null) null else exercise.evidenceSegment() }
    val evidenceAnchor = remember { BringIntoViewRequester() }
    var evidenceBounds by remember { mutableStateOf(Rect.Zero) }
    val places = rememberSaveable(session.stepKey, saver = PassagePlaces.Saver) { PassagePlaces() }

    val window = studyWindow
    val beside = window.twoPane && (exercise.passage != null || exercise.audioAssetPath != null || exercise.chart != null || exercise.figure != null)
    val sideActions = window.short && !beside
    val longPassage = remember(exercise) { AnswerChecker.wordCount(exercise.passage.orEmpty()) > LONG_PASSAGE_WORDS }
    val source: @Composable ColumnScope.() -> Unit = {
        exercise.passage?.let { passage ->
            val style = StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 28.sp)
            Block(padding = 20.dp) {
                if (evidence.isNotEmpty()) MarkedPassage(passage, session.highlights, evidence, style, Modifier.bringIntoViewRequester(evidenceAnchor)) { evidenceBounds = it }
                else HighlightablePassage(passage, session.highlights, modes.highlighting && result == null, style) {
                    vm.sessionHighlight(it, session.stepKey)
                }
            }
        }
        clip?.let {
            val detail = when {
                result != null || session.reviewGuidanceViewed && !session.exam.isExam ->
                    l.label("Tap a time in the transcript below to replay that part.", "Нажмите на время в транскрипте ниже, чтобы переслушать фрагмент.")
                !session.exam.isExam -> l.label("Listen for the clue or read with a hint.", "Найдите подсказку на слух или откройте текст.")
                else -> null
            }
            PracticePlayer(it, l, detail)
        }
        if (!session.exam.isExam && clip != null && result == null) {
            if (!session.reviewGuidanceViewed) {
                StudyButton(l.label("Read transcript as a hint", "Прочитать текст как подсказку"),
                    { vm.reviewGuidance(session.stepKey) }, tone = Tone.Line, compact = true)
            } else TranscriptTimes(clip, exercise.transcriptSegments, l)
        }
        if (!practiceAudio) exercise.audioAssetPath?.let { ListeningPlayer(it, l) }
        if (beside && result != null) Transcript(exercise, clip, l)
        exercise.chart?.let { Chart(it, l) }
        exercise.figure?.let { FigureView(it) }
    }

    StepFrame(scroll = scroll, modifier = Modifier.stepKeys(answerState != null && !writingValue,
        choose = { index -> if (answerEnabled) (exercise.options.ifEmpty { exercise.labelChoices }).getOrNull(index)?.let(pick) },
        // An essay or a recording is sent with its button only, never by a stray Enter.
        enter = { if (result != null) vm.next() else if (ready && !open) send() }), source = if (beside) source else null,
        overlay = if (longPassage && !beside) { { PassageJump(scroll, places, l) } } else null, actions = {
        if (result == null) {
            if (locked) TimeUpNotice(answered = ready, l) { vm.continueWithoutTimeLimit(session.stepKey) }
            if (open && answerEnabled && (writingValue || typing)) WritingBar(typed, exercise.minWords, l) { taskValue = true }
            val secondary = buildList {
                if (session.mode == ContentSplit.PRACTICE && session.hintsUsed < exercise.hints.size && !locked)
                    add(StepAction(if (exercise.hints.size == 1) l.label("Hint", "Подсказка")
                        else l.label("Hint ${session.hintsUsed + 1}/${exercise.hints.size}", "Подсказка ${session.hintsUsed + 1}/${exercise.hints.size}"), true) { vm.hint() })
                if (session.activity?.remainingMinutes?.let { it > 0 } == true)
                    add(StepAction(l.label("Save draft for next day", "Черновик на завтра"), !recording) { saveTyped(); vm.checkpoint(session.stepKey) })
                // Nothing to guess with is a fair answer: a skip keeps the level as it is and shows the explanation.
                if (session.mode == ContentSplit.DIAGNOSTIC || if (open) !session.exam.isExam && !ready && !typing else typed.isBlank())
                    add(StepAction(l.label("Skip for now", "Пропустить"), !recording) {
                        saveTyped(); keyboard?.hide(); vm.submit(skip = true, expectedStep = session.stepKey)
                    })
            }
            val primary = if (open) l.label("Save and review", "Сохранить и разобрать") else l.label("Check", "Проверить")
            val tight = typing || window.short && !sideActions
            if (tight && !sideActions && secondary.size == 1) {
                val action = secondary.single()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StudyButton(action.text, action.run, Modifier.weight(1f), tone = Tone.Quiet, compact = true, enabled = action.enabled)
                    StudyButton(primary, send, Modifier.weight(1.25f), compact = true, enabled = ready)
                }
            } else {
                // Buttons share a row while their words fit and wrap instead of cutting them.
                if (secondary.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 2, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    secondary.forEach { StudyButton(it.text, it.run, Modifier.weight(1f), tone = Tone.Quiet, compact = true, enabled = it.enabled) }
                }
                StudyButton(primary, send, Modifier.fillMaxWidth(), enabled = ready, compact = tight)
            }
        } else ResultBar(result, exercise, session, l, wrongNow, rightNow, inline = window.short && !sideActions, vm::next)
    }) {
        val skill = pack.skills.find { it.id == exercise.skillId }
        if (!session.exam.isExam) {
            val kind = s.history.curriculum?.book?.kinds?.get(exercise.id)
            Meta(listOfNotNull(kind?.label?.text(l), skill?.title?.text(l)).joinToString("  /  "), Modifier.rise(0))
        } else Meta(listOfNotNull(skill?.title?.text(l), modeLabel(session.mode, l), if (session.mode == ContentSplit.PRACTICE) l.label("level ${exercise.difficulty}", "уровень ${exercise.difficulty}") else null).joinToString(", "), Modifier.rise(0))
        val chips = buildList {
            if (session.activity?.continuation == true || session.resumingDraft) add(l.label("Draft restored", "Черновик восстановлен"))
            if (session.timeLimitSeconds != null && result == null) add(if (session.continuedWithoutTimeLimit) l.label("No limit now", "Без лимита") else l.label("Timer pauses when you leave", "При выходе таймер остановится"))
            if (session.activity?.let { !it.isLesson && it.remainingMinutes > 0 } == true) add(l.label("Spans several days", "На несколько дней"))
        }
        if (chips.isNotEmpty()) FlowRow(Modifier.rise(0), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { Meta(it, Modifier.clip(RoundedCornerShape(50)).background(c.sunken).padding(horizontal = 10.dp, vertical = 5.dp), color = c.ink) }
        }
        if (session.index == 0 && result == null) session.focus?.let { focus ->
            MarginNote {
                Meta(focus.title.text(l))
                Text(focus.tactic.text(l), style = StudyType.Body, color = c.ink)
            }
        }
        if (session.exam.isExam && session.mode == ContentSplit.PRACTICE && result == null) {
            val checks = remember(s.pack, s.attempts, exercise) { StudyPlanner.practiceChecks(pack, exercise, s.attempts) }
            if (checks.isNotEmpty()) {
                if (session.reviewGuidanceViewed) MarginNote(Modifier.rise(), rule = c.inkSoft) {
                    Meta(l.label("Checking before you answer counts as a hint", "Проверка до ответа считается подсказкой"))
                    checks.forEach { Text("• ${it.text(l).studyText()}", style = StudyType.Small, color = c.ink) }
                } else Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(16.dp), c.sunken, enabled = !locked) { vm.reviewGuidance(session.stepKey) }
                    .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(Glyph.Bulb, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(l.label("You missed this before. Show a checklist? Counts as a hint.", "Здесь уже была ошибка. Показать список проверки? Считается подсказкой."),
                        Modifier.weight(1f), style = StudyType.Small, color = c.ink)
                }
            }
        }
        // Crossing out and highlighting help to decide, so they leave with the decision.
        if (session.exam.isExam && !open) ToolBar(exercise,
            ToolState(modes.eliminating, modes.highlighting, session.note.isNotBlank(), s.marks[session.workId]?.marked == true), l,
            open = { toolValue = it }, eliminate = { modes.eliminating = !modes.eliminating }.takeIf { result == null },
            highlight = { modes.highlighting = !modes.highlighting }.takeIf { result == null },
            mark = { vm.toggleMark(session.workId) })
        val time: (@Composable () -> Unit)? = if (result == null && session.timeLimitSeconds != null) ({
            SessionClock(session, exercise, l, s.settings.hideClock) { vm.changeSettings { it.copy(hideClock = !it.hideClock) } }
        }) else null
        when (toolValue) {
            WorkTool.Calculator -> CalculatorSheet(vm, l, exercise.prompt.studyText(), time,
                useResult = if (exercise.type == ExerciseType.NUMERIC && answerEnabled) { value -> answerState.setTextAndPlaceCursorAtEnd(value); toolValue = null } else null) { toolValue = null }
            WorkTool.Reference -> ReferenceSheet(l, exercise.prompt.studyText(), time) { toolValue = null }
            WorkTool.Note -> NoteSheet(session.stepKey, session.note, l, { vm.sessionNote(it, session.stepKey) }) { toolValue = null }
            null -> Unit
        }
        if (taskValue) TaskSheet(exercise, session.note, l) { taskValue = false }
        if (!beside) source()
        Column(Modifier.onPlaced { places.questionTop = it.positionInParent().y.toInt() }, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            exercise.group?.let { group ->
                exercise.format?.let { Meta(formatLabel(it, l)) }
                GroupContext(group, mapOf(exercise.id to 1))
            }
            SelectionContainer { Text(exercise.prompt.studyText(), Modifier.semantics { heading() }, style = StudyType.Question, color = c.ink) }
        }
        if (open && session.exam == Exam.IELTS && session.mode == ContentSplit.PRACTICE && result == null) {
            StudyButton(if (session.note.isBlank()) l.label("Plan your answer", "Набросать план") else l.label("Edit plan", "Изменить план"),
                { toolValue = WorkTool.Note }, tone = Tone.Quiet, glyph = Glyph.Note, compact = true)
            if (session.note.isNotBlank()) MarginNote { Text(session.note, style = StudyType.Body, color = c.ink) }
        }
        if (exercise.type == ExerciseType.SPEAKING) {
            if (result == null) SpeakingPanel(s, vm)
            if (take != null && usableTakeValue == false && result == null) {
                Text(l.label("This take is empty or unavailable. Record again or type your response.",
                    "Запись пуста или недоступна. Запишите ответ ещё раз или введите текст."),
                    color = c.bad, style = StudyType.Body)
            }
        }
        when {
            exercise.type == ExerciseType.MULTIPLE_CHOICE -> Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                exercise.options.forEachIndexed { index, option ->
                    val selected = session.draft == option
                    val isKey = result != null && exercise.acceptedAnswers.any { AnswerChecker.normalize(it) == AnswerChecker.normalize(option) }
                    val struck = option in session.eliminated
                    val state = when {
                        result == null -> if (selected) OptionState.Selected else if (locked) OptionState.Dimmed else OptionState.Idle
                        isKey -> OptionState.Key
                        selected -> OptionState.Wrong
                        else -> OptionState.Dimmed
                    }
                    OptionRow(('A'.code + index).toChar(), optionLabel(exercise, option), state, l, selected,
                        answerEnabled, struck && result == null, modes.eliminating && answerEnabled && !exercise.usesGroupList(),
                        if (struck) l.label("Restore choice ${'A' + index}", "Вернуть вариант ${'A' + index}") else l.label("Eliminate choice ${'A' + index}", "Вычеркнуть вариант ${'A' + index}"),
                        { vm.sessionEliminate(option, session.stepKey) },
                        Modifier.rise(index + 1, 10.dp).shake(wrongNow.takeIf { state == OptionState.Wrong })) { pick(option) }
                }
            }
            picks -> KeyChips(exercise, typed, answerEnabled, Modifier.shake(wrongNow).alpha(if (locked) 0.5f else 1f), exercise.labelChoices, onPick = pick)
            answerState != null -> {
                if (exercise.type == ExerciseType.NUMERIC && answerEnabled) NumberKeys(answerState, l)
                val refused = refusedValue == typed
                // A sign that still waits for its digits is not a mistake yet.
                val unreadable = AnswerChecker.unreadable(exercise, typed) && (refused || typed.trimEnd().last() !in "+-\u2212/.,")
                OutlinedTextField(state = answerState, enabled = answerEnabled, isError = refused,
                    label = { Text(if (exercise.type == ExerciseType.SPEAKING) l.label("Review or type your transcript", "Проверьте или введите текст записи") else l.label("Your answer", "Ваш ответ")) },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { writingValue = it.hasFocus }.shake(wrongNow ?: refusedValue),
                    // A short answer can be checked straight from the keyboard.
                    keyboardOptions = answerKeyboard(exercise),
                    onKeyboardAction = if (open) null else KeyboardActionHandler { hideKeyboard ->
                        if (ready && answerEnabled) send() else hideKeyboard()
                    },
                    textStyle = if (open) StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 27.sp) else StudyType.Body.copy(fontSize = 18.sp),
                    lineLimits = if (open) TextFieldLineLimits.MultiLine(minHeightInLines = if (session.exam.isExam) 7 else 3, maxHeightInLines = 14) else TextFieldLineLimits.SingleLine,
                    supportingText = { Text(when {
                        unreadable -> unreadableNumber(l)
                        exercise.wordLimit != null || exercise.type == ExerciseType.NUMERIC -> answerHelp(exercise, l).orEmpty()
                        !session.exam.isExam && exercise.type == ExerciseType.WRITING -> l.label("Write in your own words. A short answer is enough.",
                            "Напишите своими словами. Короткого ответа достаточно.")
                        exercise.type == ExerciseType.SPEAKING -> l.label("A recording or typed transcript is enough.", "Достаточно записи или текста.")
                        exercise.type == ExerciseType.WRITING -> listOfNotNull(l.words(AnswerChecker.wordCount(typed)),
                            exercise.minWords?.let { l.label("target $it+", "ориентир $it+") }).joinToString(", ")
                        else -> l.label("Saved on this device as you type.", "Сохраняется на устройстве при вводе.")
                    }, if (refused) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                        style = StudyType.Small.copy(fontSize = 13.sp), color = if (unreadable) c.warn else Color.Unspecified) },
                    shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
            }
            else -> Block { Text(session.draft.ifBlank { "—" }, style = StudyType.Body, color = c.ink) }
        }
        if (exercise.criteria.isNotEmpty() && result == null) Disclosure(l.label("Review criteria", "Критерии разбора"), "${exercise.criteria.size}") {
            exercise.criteria.forEach { Text("• ${it.text(l).studyText()}", style = StudyType.Small, color = c.ink) }
        }
        if (session.mode == ContentSplit.PRACTICE && result == null) exercise.hints.take(session.hintsUsed).forEachIndexed { index, hint ->
            val newest = index == session.hintsUsed - 1
            MarginNote((if (newest) Modifier.bringIntoViewRequester(hintAnchor).onSizeChanged { hintSize = it }.semantics { liveRegion = LiveRegionMode.Polite } else Modifier).rise()) {
                Meta(l.label("Hint ${index + 1}", "Подсказка ${index + 1}"))
                Text(hint.text(l), style = StudyType.Body, color = c.ink)
            }
        }
        if (result != null) Column(Modifier.bringIntoViewRequester(resultAnchor).rise(1), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Hairline()
            EvidenceLine(s, session.workId)
            // The bar already says right or wrong; show the checker's message only when it adds a reason.
            if (result.status == AnswerStatus.NEEDS_REVIEW || result.status == AnswerStatus.INCORRECT && result.errorType != "KEY_MISMATCH")
                Text(result.message.text(l), style = StudyType.Strong, color = c.ink)
            if (exercise.type != ExerciseType.MULTIPLE_CHOICE && exercise.acceptedAnswers.isNotEmpty()) {
                if (session.draft.isNotBlank()) AnswerPair(l.label("You", "Вы"), session.draft, wrong = result.correct?.not())
                AnswerPair(l.label("Key", "Ключ"), exercise.acceptedAnswers.joinToString(" / "), wrong = false)
            }
            if (!session.exam.isExam && open) exercise.sampleAnswer?.let { sample ->
                MarginNote {
                    Meta(l.label("One possible answer", "Один из вариантов"))
                    SelectionContainer { Text(sample, style = StudyType.Reading, color = c.ink) }
                    CopyButton(sample, l)
                }
            }
            val explain: @Composable () -> Unit = {
                Explanation(exercise, l,
                    showEvidence = if (evidence.isEmpty()) null else { {
                        places.question = scroll.value
                        scope.launch { evidenceAnchor.bringIntoView(evidenceBounds.inflate(with(density) { 48.dp.toPx() })) }
                    } },
                    playEvidence = if (clip == null || said == null) null else { { clip.playSegment(said) } })
            }
            val annotatedSample = session.exam.isExam && open && !exercise.sampleAnswer.isNullOrBlank()
            if (!annotatedSample) explain()
            ScratchNote(session.note, l)
            if ((result.correct == false || result.errorType == "SKIPPED") && remember(s.history, session.stepKey, result) { s.freshExample() } != null) {
                StudyButton(l.label("Try a fresh example", "Другой пример"), { vm.tryFresh(session.stepKey) },
                    Modifier.fillMaxWidth(), tone = Tone.Line, glyph = Glyph.Loop, compact = true)
            }
            if (session.continuedWithoutTimeLimit) Text(l.label("You continued past the limit. The full working time is saved.", "Вы продолжили после лимита. Полное время работы сохранено."), style = StudyType.Small, color = c.inkSoft)
            if (!beside && exercise.transcript != null) Disclosure(l.label("Audio transcript", "Транскрипт аудио"), null) { Transcript(exercise, clip, l) }
            if (exercise.type == ExerciseType.SPEAKING && result.errorType != "SKIPPED")
                ResponseReflection(exercise, session.stepKey, l, recorded = spoken)
            if (exercise.type == ExerciseType.WRITING && result.errorType != "SKIPPED") {
                val attempt = s.attempts.lastOrNull { it.exam == session.exam && it.workId == session.workId && it.exerciseId == exercise.id }
                if (attempt != null) WritingReflection(s, vm, session, exercise, attempt, openRevision)
            }
            if (annotatedSample) Disclosure(l.label("Sample answer and notes", "Пример с разбором"), null) {
                SelectionContainer { Text(exercise.sampleAnswer.orEmpty(), style = StudyType.Reading, color = c.ink) }
                CopyButton(exercise.sampleAnswer.orEmpty(), l)
                explain()
            }
            if (exercise.type == ExerciseType.SPEAKING) SpokenAnswer(session, exercise, l)
            if (result.errorType != "SKIPPED" && (!spoken || session.draft.isNotBlank())) FeedbackPanel(s, vm)
        }
        if (session.exam.isExam) Text("v${exercise.version}, ${exercise.author}", style = StudyType.Small.copy(fontSize = 11.sp, lineHeight = 15.sp), color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The recording in words, with times to jump to when it has them. */
@Composable
private fun Transcript(exercise: Exercise, clip: ClipPlayer?, l: Language) {
    val transcript = exercise.transcript ?: return
    if (exercise.transcriptSegments.isNotEmpty()) TranscriptTimes(clip, exercise.transcriptSegments, l)
    else SelectionContainer { Text(transcript, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 25.sp), color = Study.colors.ink) }
    CopyButton(transcript, l)
}

/** Stays above the buttons, so the reason the answer is closed is never scrolled away. */
@Composable
private fun TimeUpNotice(answered: Boolean, l: Language, proceed: () -> Unit) {
    val c = Study.colors
    Block(Modifier.popIn(from = 0.92f), color = c.badSoft, padding = 14.dp, spacing = 8.dp) {
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (answered) l.label("Time's up. Your answer is saved.", "Время вышло. Ответ сохранён.") else l.label("Time's up.", "Время вышло."),
                style = StudyType.Strong, color = c.ink)
            Text(if (answered) l.label("Check it or keep going. Nothing is marked by itself.", "Проверьте его или продолжите. Автоматически ничего не оценивается.")
                else l.label("Skip the question or keep going. Nothing is marked by itself.", "Пропустите задание или продолжите. Автоматически ничего не оценивается."), style = StudyType.Small, color = c.ink)
        }
        StudyButton(l.label("Keep going without a limit", "Продолжить без лимита"), proceed, Modifier.fillMaxWidth(), tone = Tone.Line, compact = true)
    }
}

/** While the keyboard covers the task, its text and the length so far stay one tap away. The count is not a score. */
@Composable
private fun WritingBar(text: String, target: Int?, l: Language, showTask: () -> Unit) {
    val count = AnswerChecker.wordCount(text)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(if (target == null) l.words(count) else l.label("$count / $target words", "$count / $target слов"), Modifier.weight(1f).padding(start = 6.dp),
            style = StudyType.Strong, color = Study.colors.ink)
        StudyButton(l.label("Show task", "Показать задание"), showTask, tone = Tone.Quiet, compact = true, glyph = Glyph.Sheet)
    }
}

/** The task over the editor, which keeps its text, cursor and undo history underneath. */
@Composable
private fun TaskSheet(exercise: Exercise, plan: String, l: Language, dismiss: () -> Unit) {
    val c = Study.colors
    StudySheet(dismiss) {
        Text(l.label("Task", "Задание"), Modifier.semantics { heading() }, style = StudyType.Title, color = c.ink)
        SelectionContainer { Text(exercise.prompt.studyText(), style = StudyType.Question.copy(fontSize = 19.sp, lineHeight = 28.sp), color = c.ink) }
        exercise.chart?.let { Chart(it, l) }
        exercise.figure?.let { FigureView(it) }
        if (plan.isNotBlank()) MarginNote {
            Meta(l.label("Your plan", "Ваш план"))
            Text(plan, style = StudyType.Body, color = c.ink)
        }
        StudyButton(l.label("Back to writing", "Вернуться к ответу"), dismiss, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
    }
}
