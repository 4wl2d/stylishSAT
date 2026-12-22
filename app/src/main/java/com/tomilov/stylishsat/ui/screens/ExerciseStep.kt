package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay

@Composable
internal fun ExerciseStep(s: StudyUiState, vm: StudyViewModel, session: StudySession, answerState: TextFieldState?, recording: Boolean, openRevision: (String) -> Unit) {
    val l = s.language
    val c = Study.colors
    val exercise = session.exercise ?: return
    val pack = s.pack ?: return
    val result = session.result
    val answerEnabled = answerState != null && result == null && !session.answerLockedByTimeLimit
    val haptic = LocalHapticFeedback.current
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
    val typed = answerState?.text?.toString() ?: session.draft
    val saveTyped = { if (answerState != null && exercise.type != ExerciseType.MULTIPLE_CHOICE) vm.draft(answerState.text.toString(), session.stepKey, session.draftRevision) }
    val open = exercise.type == ExerciseType.WRITING || exercise.type == ExerciseType.SPEAKING
    val take = session.recordingPath?.takeIf { exercise.type == ExerciseType.SPEAKING && !recording }
    val usableTakeValue by produceState<Boolean?>(null, take, session.stepKey) {
        value = take?.let { vm.runtime.recorder.canSubmit(it) }
    }
    val spoken = take != null && usableTakeValue == true
    val ready = (if (exercise.type == ExerciseType.MULTIPLE_CHOICE) session.draft.isNotBlank() else spoken || typed.isNotBlank()) &&
        !recording && answerState != null
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val send = {
        saveTyped()
        keyboard?.hide()
        vm.submit(expectedStep = session.stepKey)
    }
    val wrongNow = if (liveValue && result?.correct == false) session.stepKey else null
    val rightNow = if (liveValue && result?.correct == true) session.stepKey else null

    StepFrame(scroll, actions = {
        if (result == null) {
            val secondary = mutableListOf<Triple<String, Boolean, () -> Unit>>()
            if (session.mode == ContentSplit.PRACTICE && exercise.hints.isNotEmpty() && session.hintsUsed < exercise.hints.size)
                secondary += Triple(if (exercise.hints.size == 1) l.label("Hint", "Подсказка")
                    else l.label("Hint ${session.hintsUsed + 1}/${exercise.hints.size}", "Подсказка ${session.hintsUsed + 1}/${exercise.hints.size}"), !session.answerLockedByTimeLimit) { vm.hint() }
            if (session.activity?.remainingMinutes?.let { it > 0 } == true)
                secondary += Triple(l.label("Save draft for next day", "Черновик на завтра"), !recording) { saveTyped(); vm.checkpoint(session.stepKey) }
            if (session.mode == ContentSplit.DIAGNOSTIC || !session.exam.isExam && open && !ready && WindowInsets.ime.getBottom(density) == 0)
                secondary += Triple(if (session.exam.isExam) l.label("Skip this question", "Пропустить вопрос")
                    else l.label("Skip for now", "Пропустить"), !recording) {
                    saveTyped(); keyboard?.hide(); vm.submit(skip = true, expectedStep = session.stepKey)
                }
            val primary = if (open) l.label("Save and review", "Сохранить и разобрать") else l.label("Check", "Проверить")
            val typing = WindowInsets.ime.getBottom(density) > 0
            if (typing && secondary.size == 1) {
                val (text, enabled, action) = secondary.single()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    StudyButton(text, action, Modifier.weight(1f), tone = Tone.Quiet, compact = true, enabled = enabled)
                    StudyButton(primary, send, Modifier.weight(1.25f), compact = true, enabled = ready)
                }
            } else {
                if (secondary.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    secondary.forEach { (text, enabled, action) ->
                        StudyButton(text, action, Modifier.weight(1f), tone = Tone.Quiet, compact = true, enabled = enabled)
                    }
                }
                StudyButton(primary, send, Modifier.fillMaxWidth(), enabled = ready, compact = typing)
            }
        } else ResultBar(result, exercise, session, l, wrongNow, rightNow, vm::next)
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
        if (chips.isNotEmpty()) Row(Modifier.rise(0), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { Meta(it, Modifier.clip(RoundedCornerShape(50)).background(c.sunken).padding(horizontal = 10.dp, vertical = 5.dp), color = c.ink, maxLines = 1) }
        }
        if (session.index == 0 && result == null) session.focus?.let { focus ->
            MarginNote {
                Meta(focus.title.text(l))
                Text(focus.tactic.text(l), style = StudyType.Body, color = c.ink)
            }
        }
        if (session.answerLockedByTimeLimit && result == null) Block(Modifier.popIn(from = 0.92f), color = c.badSoft) {
            Text(l.label("Time's up. Your answer is saved.", "Время вышло. Ответ сохранён."), style = StudyType.Title, color = c.ink)
            Text(l.label("Check it now, keep going without the limit, or save it for later. Nothing is graded automatically.",
                "Проверьте его, продолжите без лимита или сохраните на потом. Автоматически ничего не оценивается."), style = StudyType.Small, color = c.ink)
            StudyButton(l.label("Keep going without limit", "Продолжить без лимита"), { vm.continueWithoutTimeLimit(session.stepKey) }, tone = Tone.Ink, compact = true)
        }
        if (session.exam.isExam && session.mode == ContentSplit.PRACTICE && result == null) {
            val checks = remember(s.pack, s.attempts, exercise) { StudyPlanner.practiceChecks(pack, exercise, s.attempts) }
            if (checks.isNotEmpty()) {
                if (session.reviewGuidanceViewed) MarginNote(Modifier.rise(), rule = c.inkSoft) {
                    Meta(l.label("Checking before you answer counts as a hint", "Проверка до ответа считается подсказкой"))
                    checks.forEach { Text("• ${it.text(l).studyText()}", style = StudyType.Small, color = c.ink) }
                } else Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(16.dp), c.sunken, enabled = !session.answerLockedByTimeLimit) { vm.reviewGuidance(session.stepKey) }
                    .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(Glyph.Bulb, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(l.label("You missed this before. Show a checklist? Counts as a hint.", "Здесь уже была ошибка. Показать список проверки? Считается подсказкой."),
                        Modifier.weight(1f), style = StudyType.Small, color = c.ink)
                }
            }
        }
        var toolValue by rememberSaveable(session.stepKey) { mutableStateOf<WorkTool?>(null) }
        var eliminatingValue by remember(session.stepKey) { mutableStateOf(false) }
        var highlightingValue by remember(session.stepKey) { mutableStateOf(false) }
        if (session.exam.isExam && !open) ToolBar(exercise,
            ToolState(eliminatingValue, highlightingValue, session.note.isNotBlank(), s.marks[session.workId]?.marked == true), l,
            open = { toolValue = it }, eliminate = { eliminatingValue = !eliminatingValue }, highlight = { highlightingValue = !highlightingValue },
            mark = { vm.toggleMark(session.workId) })
        when (toolValue) {
            WorkTool.Calculator -> CalculatorSheet(vm, l, exercise.prompt.studyText(),
                useResult = if (exercise.type == ExerciseType.NUMERIC && answerEnabled) { result -> answerState.setTextAndPlaceCursorAtEnd(result); toolValue = null } else null) { toolValue = null }
            WorkTool.Reference -> ReferenceSheet(l, exercise.prompt.studyText()) { toolValue = null }
            WorkTool.Note -> NoteSheet(session.stepKey, session.note, l, { vm.sessionNote(it, session.stepKey) }) { toolValue = null }
            null -> Unit
        }
        exercise.passage?.let { passage ->
            Block(padding = 20.dp) {
                HighlightablePassage(passage, session.highlights, highlightingValue && result == null, StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 28.sp)) {
                    vm.sessionHighlight(it, session.stepKey)
                }
            }
        }
        // Speed, loop and transcript times are practice aids: timed checks and the diagnostic keep the plain player until marked.
        val practiceAudio = session.mode == ContentSplit.PRACTICE || result != null
        val clip = exercise.audioAssetPath?.takeIf { practiceAudio }?.let { rememberClipPlayer(it) }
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
        exercise.chart?.let { Chart(it, l) }
        exercise.figure?.let { FigureView(it) }
        exercise.group?.let { group ->
            exercise.format?.let { Meta(formatLabel(it, l)) }
            GroupContext(group, mapOf(exercise.id to 1))
        }
        Text(exercise.prompt.studyText(), style = StudyType.Question, color = c.ink)
        if (open && session.exam == Exam.IELTS && session.mode == ContentSplit.PRACTICE && result == null) {
            StudyButton(if (session.note.isBlank()) l.label("Plan your answer", "Набросать план") else l.label("Edit plan", "Изменить план"),
                { toolValue = WorkTool.Note }, tone = Tone.Quiet, glyph = Glyph.Note, compact = true)
            if (session.note.isNotBlank()) MarginNote { Text(session.note, style = StudyType.Body, color = c.ink) }
        }
        if (exercise.type == ExerciseType.SPEAKING) {
            if (result == null || take != null) SpeakingPanel(s, vm)
            if (take != null && usableTakeValue == false && result == null) {
                Text(l.label("This take is empty or unavailable. Record again or type your response.",
                    "Запись пуста или недоступна. Запишите ответ ещё раз или введите текст."),
                    color = c.bad, style = StudyType.Body)
            }
        }
        if (exercise.type == ExerciseType.MULTIPLE_CHOICE) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                exercise.options.forEachIndexed { index, option ->
                    val selected = session.draft == option
                    val isKey = result != null && exercise.acceptedAnswers.any { AnswerChecker.normalize(it) == AnswerChecker.normalize(option) }
                    val struck = option in session.eliminated
                    val state = when {
                        result == null -> if (selected) OptionState.Selected else OptionState.Idle
                        isKey -> OptionState.Key
                        selected -> OptionState.Wrong
                        else -> OptionState.Dimmed
                    }
                    OptionRow(('A'.code + index).toChar(), optionLabel(exercise, option), state, l, selected,
                        answerEnabled, struck && result == null, eliminatingValue && answerEnabled,
                        if (struck) l.label("Restore choice ${'A' + index}", "Вернуть вариант ${'A' + index}") else l.label("Eliminate choice ${'A' + index}", "Вычеркнуть вариант ${'A' + index}"),
                        { vm.sessionEliminate(option, session.stepKey) },
                        Modifier.rise(index + 1, 10.dp).shake(wrongNow.takeIf { state == OptionState.Wrong })) {
                        if (!selected) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (struck) vm.sessionEliminate(option, session.stepKey)
                        vm.draft(option, session.stepKey)
                    }
                }
            }
        } else if (exercise.labelChoices.isNotEmpty()) {
            KeyChips(exercise, session.draft, answerEnabled, Modifier.shake(wrongNow), exercise.labelChoices) { label ->
                if (session.draft != label) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                vm.draft(label, session.stepKey)
            }
        } else if (answerState != null) {
            val unreadable = AnswerChecker.unreadable(exercise, answerState.text.toString())
            if (exercise.type == ExerciseType.NUMERIC && answerEnabled) NumberKeys(answerState, l)
            OutlinedTextField(state = answerState, enabled = answerEnabled,
                label = { Text(if (exercise.type == ExerciseType.SPEAKING) l.label("Review or type your transcript", "Проверьте или введите текст записи") else l.label("Your answer", "Ваш ответ")) },
                modifier = Modifier.fillMaxWidth().shake(wrongNow),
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
                    exercise.type == ExerciseType.WRITING -> "${Regex("\\S+").findAll(answerState.text.toString().trim()).count()} ${l.label("words", "слов")}, ${l.label("target", "ориентир")} ${exercise.minWords ?: 150}+"
                    else -> l.label("Saved on this device as you type.", "Сохраняется на устройстве при вводе.")
                }, style = StudyType.Small.copy(fontSize = 13.sp), color = if (unreadable) c.warn else Color.Unspecified) },
                shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
        } else Block { Text(session.draft.ifBlank { "—" }, style = StudyType.Body, color = c.ink) }
        if (exercise.criteria.isNotEmpty() && result == null) Disclosure(l.label("Review criteria", "Критерии разбора"), "${exercise.criteria.size}") {
            exercise.criteria.forEach { Text("• ${it.text(l).studyText()}", style = StudyType.Small, color = c.ink) }
        }
        if (session.mode == ContentSplit.PRACTICE && result == null) exercise.hints.take(session.hintsUsed).forEachIndexed { index, hint ->
            MarginNote(Modifier.rise()) {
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
                AnswerPair(l.label("You", "Вы"), session.draft, wrong = result.correct?.not())
                AnswerPair(l.label("Key", "Ключ"), exercise.acceptedAnswers.joinToString(" / "), wrong = false)
            }
            if (!session.exam.isExam && open) exercise.sampleAnswer?.let { sample ->
                MarginNote {
                    Meta(l.label("One possible answer", "Один из вариантов"))
                    SelectionContainer { Text(sample, style = StudyType.Reading, color = c.ink) }
                }
            }
            val annotatedSample = session.exam.isExam && open && !exercise.sampleAnswer.isNullOrBlank()
            if (!annotatedSample) Explanation(exercise, l)
            if (result.correct == false && remember(s.history, session.stepKey, result) { s.freshExample() } != null) {
                StudyButton(l.label("Try a fresh example", "Другой пример"), { vm.tryFresh(session.stepKey) },
                    Modifier.fillMaxWidth(), tone = Tone.Line, glyph = Glyph.Loop, compact = true)
            }
            if (session.continuedWithoutTimeLimit) Text(l.label("You continued past the limit. The full working time is saved.", "Вы продолжили после лимита. Полное время работы сохранено."), style = StudyType.Small, color = c.inkSoft)
            exercise.transcript?.let { transcript ->
                Disclosure(l.label("Audio transcript", "Транскрипт аудио"), null) {
                    if (exercise.transcriptSegments.isNotEmpty()) TranscriptTimes(clip, exercise.transcriptSegments, l)
                    else SelectionContainer { Text(transcript, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 25.sp), color = c.ink) }
                }
            }
            if (exercise.type == ExerciseType.SPEAKING && result.errorType != "SKIPPED")
                ResponseReflection(exercise, session.stepKey, l, recorded = spoken)
            if (exercise.type == ExerciseType.WRITING && result.errorType != "SKIPPED") {
                val attempt = s.attempts.lastOrNull { it.exam == session.exam && it.workId == session.workId && it.exerciseId == exercise.id }
                if (attempt != null) WritingReflection(s, vm, session, exercise, attempt, openRevision)
            }
            if (annotatedSample) Disclosure(l.label("Sample answer and notes", "Пример с разбором"), null) {
                SelectionContainer { Text(exercise.sampleAnswer.orEmpty(), style = StudyType.Reading, color = c.ink) }
                Explanation(exercise, l)
            }
            exercise.sampleAudioAssetPath?.let { ListeningPlayer(it, l, sample = true) }
            if (result.errorType != "SKIPPED" && (!spoken || session.draft.isNotBlank())) FeedbackPanel(s, vm)
        }
        if (session.exam.isExam) Text("v${exercise.version}, ${exercise.author}", style = StudyType.Small.copy(fontSize = 11.sp, lineHeight = 15.sp), color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
