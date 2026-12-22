package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** One SAT question per screen, with mark-for-review, skipping by moving on, and a review page before submitting. */
@Composable
internal fun ColumnScope.ModuleView(page: PaperPage) {
    val places = rememberSaveableStateHolder()
    if (page.run.reviewing) ModuleReview(page)
    else page.part.exercises.getOrNull(page.run.itemIndex)?.let { exercise -> ModuleQuestion(page, exercise) { name, content -> places.SaveableStateProvider("${exercise.versionKey}:$name", content) } }
}

/** [place] keeps the scroll position of a question and of its passage while the learner looks at other questions. */
@Composable
private fun ColumnScope.ModuleQuestion(page: PaperPage, exercise: Exercise, place: @Composable (String, @Composable () -> Unit) -> Unit) {
    val run = page.run
    val part = page.part
    val vm = page.vm
    // Callbacks hold the id: the sitting itself changes with every second and would redraw the passage.
    val id = run.id
    val l = page.l
    val c = Study.colors
    val window = studyWindow
    val total = part.exercises.size
    val index = run.itemIndex
    val timeUp = page.timeUp
    val saved = run.answers[exercise.versionKey].orEmpty()
    var toolValue by rememberSaveable(exercise.versionKey) { mutableStateOf<WorkTool?>(null) }
    var eliminatingValue by rememberSaveable(run.id) { mutableStateOf(false) }
    var highlightingValue by rememberSaveable(run.id) { mutableStateOf(false) }
    // Shared with the calculator, which can put its result into the field.
    val editor = key(run.id, exercise.versionKey) { rememberTextFieldState(initialText = saved) }
    when (toolValue) {
        WorkTool.Calculator -> CalculatorSheet(vm, l, exercise.prompt.studyText(), { HeaderClock(page) },
            if (exercise.type == ExerciseType.NUMERIC && !timeUp) { value -> editor.setTextAndPlaceCursorAtEnd(value); toolValue = null } else null) { toolValue = null }
        WorkTool.Reference -> ReferenceSheet(l, exercise.prompt.studyText(), { HeaderClock(page) }) { toolValue = null }
        WorkTool.Note -> NoteSheet(run.id + exercise.versionKey, run.notes[exercise.versionKey].orEmpty(), l, { vm.sittings.paperNote(run.id, exercise.versionKey, it) }) { toolValue = null }
        null -> Unit
    }
    val back = { vm.sittings.paperGo(run.id, index - 1) }
    val next = { if (index + 1 == total) vm.sittings.paperReview(run.id, true) else vm.sittings.paperGo(run.id, index + 1) }
    val tools: @Composable RowScope.() -> Unit = {
        Box(Modifier.weight(1f)) {
            ToolBar(exercise, ToolState(eliminatingValue, highlightingValue, run.notes[exercise.versionKey].orEmpty().isNotBlank()), l,
                open = { toolValue = it }, eliminate = { eliminatingValue = !eliminatingValue }, highlight = { highlightingValue = !highlightingValue }, mark = null)
        }
    }
    val pill: @Composable (Boolean) -> Unit = { words -> QuestionPill(index, total, words, l) { vm.sittings.paperReview(run.id, true) } }
    val mark: @Composable (Boolean) -> Unit = { words -> MarkButton(exercise.versionKey in run.flagged, words, l) { vm.sittings.paperFlag(run.id, exercise.versionKey) } }

    PaperTop(page, bar = if (window.short) ({ pill(false); mark(false); tools() }) else null, actions = if (window.short) ({
        GlyphButton(Glyph.ArrowLeft, l.label("Previous question", "Предыдущий вопрос"), back, enabled = index > 0)
        GlyphButton(Glyph.ArrowRight, if (index + 1 == total) l.label("Review", "К проверке") else l.label("Next question", "Следующий вопрос"), next)
    }) else null)
    val wide = window.width >= 600.dp
    if (!window.short) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        pill(true)
        if (wide) tools() else Spacer(Modifier.weight(1f))
        mark(roomy(340))
    }
    if (!window.short && !wide) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) { tools() }

    val passage: @Composable () -> Unit = {
        exercise.passage?.let { text ->
            Block(padding = 18.dp) {
                HighlightablePassage(text, run.highlights[exercise.versionKey].orEmpty(), highlightingValue && !timeUp, StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 28.sp)) {
                    vm.sittings.paperHighlight(id, exercise.versionKey, it)
                }
            }
        }
    }
    val question: @Composable () -> Unit = {
        exercise.chart?.let { Chart(it, l) }
        exercise.figure?.let { FigureView(it) }
        Text(exercise.prompt.studyText(), style = StudyType.Question.copy(fontSize = 19.sp, lineHeight = 28.sp), color = c.ink)
        AnswerInput(exercise, saved, !timeUp, index + 1, l, eliminated = run.eliminated[exercise.versionKey].orEmpty(), eliminating = eliminatingValue,
            eliminate = { vm.sittings.paperEliminate(id, exercise.versionKey, it) }, editor = editor) { vm.sittings.paperAnswer(id, exercise.versionKey, it) }
    }
    Column(Modifier.weight(1f).questionKeys(exercise.versionKey, textField = exercise.options.isEmpty(),
        choose = { choice ->
            exercise.options.getOrNull(choice)?.takeIf { !timeUp && it != saved }?.let { option ->
                if (option in run.eliminated[exercise.versionKey].orEmpty()) vm.sittings.paperEliminate(run.id, exercise.versionKey, option)
                vm.sittings.paperAnswer(run.id, exercise.versionKey, option)
            }
        }, move = { step -> if (step > 0) next() else if (index > 0) back() })) {
        PaperBody(page) {
            val beside = window.twoPane && exercise.passage != null
            PaperPanes(if (beside) ({ place("passage") { PaperPane { passage() } } }) else null) {
                place("question") { PaperPane(rememberPageScroll(beside)) { if (!beside) passage(); question() } }
            }
        }
        if (!window.short) PaperActions {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudyButton(l.label("Back", "Назад"), back, Modifier.weight(1f), tone = Tone.Quiet, enabled = index > 0)
                StudyButton(if (index + 1 == total) l.label("Review", "К проверке") else l.label("Next", "Далее"), next, Modifier.weight(1f), arrow = true)
            }
        }
    }
}

/** Opens the review page with every question of the module. */
@Composable
private fun QuestionPill(index: Int, total: Int, words: Boolean, l: Language, open: () -> Unit) {
    val c = Study.colors
    val name = l.label("Question ${index + 1} of $total", "Вопрос ${index + 1} из $total")
    Row(Modifier.tapSurface(RoundedCornerShape(50), c.sunken, onClickLabel = l.label("All questions", "Все вопросы"), onClick = open)
        .semantics { if (!words) contentDescription = name }.heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(if (words) name else "${index + 1}/$total", style = StudyType.Button.copy(fontSize = 14.sp), color = c.ink, maxLines = 1)
        GlyphIcon(Glyph.ChevronDown, tint = c.inkSoft, size = 16.dp)
    }
}

@Composable
private fun MarkButton(flagged: Boolean, words: Boolean, l: Language, toggle: () -> Unit) {
    val c = Study.colors
    val name = l.label("Mark for review", "Отметить")
    Row(Modifier.tapSurface(RoundedCornerShape(50), if (flagged) c.marker else c.paper, border = BorderStroke(1.dp, if (flagged) c.marker else c.line), role = Role.Checkbox, onClick = toggle)
        .semantics { toggleableState = ToggleableState(flagged); if (!words) contentDescription = name }
        .heightIn(min = 44.dp).widthIn(min = 44.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        GlyphIcon(Glyph.Bookmark, tint = if (flagged) c.onMarker else c.ink, size = 16.dp, filled = flagged)
        if (words) Text(name, style = StudyType.Button.copy(fontSize = 13.sp), color = if (flagged) c.onMarker else c.ink, maxLines = 1)
    }
}

/**
 * Hardware keyboard: a letter or a digit chooses an option and the arrows move between questions. The page itself holds the focus, so
 * the first key works without a tap; it adds nothing to what a screen reader finds. On a question with a [textField] the keys count
 * only while the page has the focus, so typing and moving the cursor stay with the field.
 */
@Composable
private fun Modifier.questionKeys(question: String, textField: Boolean, choose: (Int) -> Unit, move: (Int) -> Unit): Modifier {
    val requester = remember { FocusRequester() }
    var ownValue by remember { mutableStateOf(false) }
    LaunchedEffect(question) { requester.requestFocus() }
    return focusRequester(requester).onFocusChanged { ownValue = it.isFocused }.onKeyEvent { event ->
        // Holding a key down must not run through several questions.
        if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount > 0 || textField && !ownValue ||
            event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return@onKeyEvent false
        val choice = choiceIndex(event.key)
        when {
            event.key == Key.DirectionRight -> move(1)
            event.key == Key.DirectionLeft -> move(-1)
            choice != null -> choose(choice)
            else -> return@onKeyEvent false
        }
        true
    }.focusTarget()
}

private val choiceKeys = listOf(
    listOf(Key.A, Key.B, Key.C, Key.D, Key.E, Key.F),
    listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six),
    listOf(Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6),
)

/** A and 1 are the first option. */
internal fun choiceIndex(key: Key): Int? = choiceKeys.firstNotNullOfOrNull { row -> row.indexOf(key).takeIf { it >= 0 } }

@Composable
private fun ColumnScope.ModuleReview(page: PaperPage) {
    val run = page.run
    val part = page.part
    val l = page.l
    val c = Study.colors
    val window = studyWindow
    val work = run.openWork(part)
    PaperTop(page, actions = if (window.short && !page.timeUp) ({ StudyButton(l.label("Submit", "Сдать"), page.submit, compact = true) }) else null)
    PaperBody(page) {
        PaperPane {
            Text(l.label("Check your work", "Проверьте работу"), Modifier.semantics { heading() }, style = StudyType.Headline.copy(fontSize = 26.sp, lineHeight = 30.sp), color = c.ink)
            OpenWork(work, l)
            Text(l.label("Tap a number to go back to that question.", "Нажмите номер, чтобы вернуться к вопросу."), style = StudyType.Small, color = c.inkSoft)
            if (part.shortfall > 0) Text(l.label("This module is ${l.questions(part.shortfall)} short of the standard length because no other unseen questions remain.",
                "Модуль короче стандартного на ${l.questions(part.shortfall)}: других новых вопросов не осталось."), style = StudyType.Small, color = c.warn)
            QuestionCells(work, run.itemIndex, l, page.jump)
            CellLegend(l)
            StudyButton(l.label("Back to question ${run.itemIndex + 1}", "Вернуться к вопросу ${run.itemIndex + 1}"), { page.vm.sittings.paperReview(run.id, false) }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
        }
    }
    if (!window.short) PaperActions { StudyButton(submitLabel(run, part, l), page.submit, Modifier.fillMaxWidth(), arrow = true) }
}
