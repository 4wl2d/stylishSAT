package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/**
 * All questions of one passage or recording on one scroll. The passage has its own tab, or its own pane in a wide window, and every
 * passage and tab keeps the place where it was left.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.SheetView(page: PaperPage) {
    val run = page.run
    val part = page.part
    val vm = page.vm
    // Callbacks hold the id: the sitting itself changes with every second and would redraw all the questions.
    val id = run.id
    val l = page.l
    val window = studyWindow
    val typing = WindowInsets.isImeVisible
    val numbers = remember(part) { Sections.numbers(part.exercises) }
    val sources = remember(part) { part.sourceIds }
    val source = run.openSourceId ?: return
    val items = remember(part, source) { part.exercises.filter { it.sourceId == source } }
    val passage = items.firstNotNullOfOrNull { it.passage }
    val essay = part.exercises.singleOrNull()?.takeIf(StudyPlanner::openResponse)
    // Passages whose questions are in front; a passage not opened yet starts with its text.
    var questionTabs by rememberSaveable(part.id) { mutableStateOf(emptyList<String>()) }
    val answering = passage == null || source in questionTabs
    var navigatorValue by rememberSaveable { mutableStateOf(false) }
    val target = page.target?.let(part.exercises::getOrNull)
    LaunchedEffect(target) { target?.let { if (it.sourceId !in questionTabs) questionTabs = questionTabs + it.sourceId } }

    val sourceTabs: @Composable () -> Unit = { if (sources.size > 1) SourceTabs(part, sources, source, numbers, l) { vm.sittings.paperOpenSource(id, it) } }
    val viewTabs: @Composable (Modifier, Boolean) -> Unit = { modifier, fill ->
        if (passage != null && !window.twoPane) Segmented(listOf(false to l.label("Passage", "Текст"), true to l.label("Questions", "Вопросы")), answering,
            { questionTabs = if (it) (questionTabs + source).distinct() else questionTabs - source }, modifier, fill = fill)
    }
    // The status moves between the top and the bottom with the window; what it opened stays open.
    var taskValue by rememberSaveable { mutableStateOf(false) }
    var planValue by rememberSaveable { mutableStateOf(false) }
    val status: @Composable RowScope.(Exercise) -> Unit = { EssayStatus(run, it, l, { taskValue = true }) { planValue = true } }
    val bar: @Composable RowScope.() -> Unit = {
        if (essay != null) status(essay)
        else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            sourceTabs()
            viewTabs(Modifier, false)
        }
    }
    PaperTop(page, count = if (part.exercises.size > 1) ({ navigatorValue = true }) else null,
        bar = bar.takeIf { window.short && (essay != null || sources.size > 1 || passage != null && !window.twoPane) },
        actions = if (window.short && !page.timeUp) ({ StudyButton(shortSubmitLabel(run, l), page.submit, compact = true) }) else null)
    if (!window.short) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) { sourceTabs() }
        viewTabs(Modifier.fillMaxWidth().padding(horizontal = 16.dp), true)
    }
    // The check time has nothing left to play. Until then the player keeps its place outside the questions, whichever part is open.
    val recording = part.audioPaths.isNotEmpty() && run.phase != PaperPhase.TRANSFER
    val heard = rememberClipPlace()
    if (recording && !window.twoPane) Box(Modifier.heightIn(max = window.height * if (typing) 0.25f else 0.4f).verticalScroll(rememberScrollState())
        .padding(horizontal = 12.dp, vertical = 4.dp).contentWidth()) { SheetRecording(run, part, vm, l, heard) }

    val places = rememberSaveableStateHolder()
    val questions: @Composable () -> Unit = {
        places.SaveableStateProvider("${part.id}:$source:questions") {
            val scroll = rememberPageScroll(beside = essay != null && window.twoPane)
            PaperPane(scroll) {
                if (run.phase == PaperPhase.TRANSFER) Text(l.label("All recordings have finished. Use the check time to complete and review your answers in every part.",
                    "Все записи прозвучали. Используйте время на проверку, чтобы дописать и проверить ответы во всех частях."), style = StudyType.Small, color = Study.colors.inkSoft)
                if (essay != null) {
                    if (!window.twoPane) TaskText(essay, l)
                    AnswerInput(essay, run.answers[essay.versionKey].orEmpty(), !page.timeUp, 1, l, exam = run.strict) { vm.sittings.paperAnswer(id, essay.versionKey, it) }
                } else QuestionList(items, numbers, run.answers, run.flagged, !page.timeUp, run.strict, l, target?.versionKey, scroll, page.arrived,
                    { vm.sittings.paperFlag(id, it) }) { key, value -> vm.sittings.paperAnswer(id, key, value) }
            }
        }
    }
    val reading: @Composable () -> Unit = {
        places.SaveableStateProvider("${part.id}:$source:source") {
            PaperPane {
                when {
                    essay != null -> TaskText(essay, l)
                    passage != null -> PassageText(items, passage, run.highlights["source:$source"].orEmpty(), !page.timeUp, l) { vm.sittings.paperHighlight(id, "source:$source", it) }
                }
            }
        }
    }
    PaperBody(page) {
        val beside: (@Composable () -> Unit)? = when {
            !window.twoPane -> null
            essay != null || passage != null -> reading
            recording -> ({ PaperPane { SheetRecording(run, part, vm, l, heard) } })
            else -> null
        }
        PaperPanes(beside) { if (beside != null || answering) questions() else reading() }
    }
    // While the keyboard is open only the word count stays: a submit button right above the keys is one slip away.
    if (!window.short && (essay != null || !typing)) PaperActions {
        if (essay != null) Row(verticalAlignment = Alignment.CenterVertically) { status(essay) }
        if (!typing) StudyButton(submitLabel(run, part, l), page.submit, Modifier.fillMaxWidth(), arrow = true)
    }
    if (taskValue && essay != null) StudySheet({ taskValue = false }) { TaskText(essay, l) }
    if (planValue && essay != null) NoteSheet(id + essay.versionKey, run.notes[essay.versionKey].orEmpty(), l, { vm.sittings.paperNote(id, essay.versionKey, it) }) { planValue = false }
    if (navigatorValue) QuestionNavigator(run, part, l, { navigatorValue = false; page.jump(it) }) { navigatorValue = false }
}

@Composable
private fun SourceTabs(part: PaperPart, sources: List<String>, source: String, numbers: Map<String, Int>, l: Language, open: (String) -> Unit) {
    val c = Study.colors
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sources.forEachIndexed { index, id ->
            val on = id == source
            val group = part.exercises.filter { it.sourceId == id }
            Box(Modifier.tapSurface(RoundedCornerShape(50), if (on) c.ink else c.sunken, role = Role.Tab) { open(id) }
                .semantics { selected = on }.heightIn(min = 44.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text("${sourceLabel(part, index, l)}: ${numbers.getValue(group.first().id)}–${numbers.getValue(group.last().id)}",
                    style = StudyType.Button.copy(fontSize = 13.sp), color = if (on) c.paper else c.ink, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PassageText(items: List<Exercise>, passage: String, highlights: List<Int>, enabled: Boolean, l: Language, highlight: (Int) -> Unit) {
    val c = Study.colors
    var highlightingValue by rememberSaveable { mutableStateOf(false) }
    items.firstNotNullOfOrNull { it.sourceTitle }?.let { Text(it, Modifier.semantics { heading() }, style = StudyType.Title, color = c.ink) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Meta(remember(passage, l) { l.words(AnswerChecker.wordCount(passage)) }, Modifier.weight(1f))
        Row(Modifier.tapSurface(RoundedCornerShape(50), if (highlightingValue) c.ink else c.sunken, enabled, role = Role.Switch) { highlightingValue = !highlightingValue }
            .semantics { selected = highlightingValue }.heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            GlyphIcon(Glyph.Marker, tint = if (highlightingValue) c.paper else c.ink, size = 16.dp)
            Text(l.label("Highlight", "Выделять"), style = StudyType.Button.copy(fontSize = 13.sp), color = if (highlightingValue) c.paper else c.ink)
        }
    }
    HighlightablePassage(passage, highlights, highlightingValue && enabled, StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 28.sp), highlight)
}

@Composable
private fun TaskText(exercise: Exercise, l: Language) {
    Text(exercise.prompt.studyText(), style = StudyType.Body.copy(fontSize = 17.sp, lineHeight = 25.sp), color = Study.colors.ink)
    exercise.chart?.let { Chart(it, l) }
    exercise.figure?.let { FigureView(it) }
}

/** Length so far, the task and a plan, all above the keyboard, so the text never has to be scrolled away to read a value. */
@Composable
private fun RowScope.EssayStatus(run: PaperRun, exercise: Exercise, l: Language, openTask: () -> Unit, openPlan: () -> Unit) {
    val c = Study.colors
    val count = AnswerChecker.wordCount(run.answers[exercise.versionKey].orEmpty())
    val enough = exercise.minWords?.let { count >= it } ?: true
    Text(exercise.minWords?.let { l.label("$count / $it words", "$count / $it слов") } ?: l.words(count), Modifier.weight(1f).padding(horizontal = 6.dp),
        style = StudyType.Mono, color = if (enough) c.ink else c.inkSoft)
    if (!studyWindow.twoPane) StudyButton(l.label("Show task", "Показать задание"), openTask, tone = Tone.Quiet, compact = true)
    GlyphButton(Glyph.Note, l.label("Plan", "План"), openPlan, filled = run.notes[exercise.versionKey].orEmpty().isNotBlank())
}
