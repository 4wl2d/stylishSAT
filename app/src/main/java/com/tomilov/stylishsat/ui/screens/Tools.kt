package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

private val satMathSkills = setOf("sat_algebra", "sat_advanced", "sat_data", "sat_geometry")

/** Digital SAT Math allows a calculator and the reference sheet on every question. */
fun Exercise.satMath(): Boolean = exam == Exam.SAT && skillId in satMathSkills

enum class WorkTool { Calculator, Reference, Note }

/** Which working tools a question offers, and their current state. */
data class ToolState(
    val eliminating: Boolean = false,
    val highlighting: Boolean = false,
    val hasNote: Boolean = false,
    val marked: Boolean? = null,
)

/** Calculator, reference sheet, option elimination, highlighter, scratch note and mark for review. */
@Composable
fun ToolBar(exercise: Exercise, state: ToolState, l: Language, open: (WorkTool) -> Unit, eliminate: (() -> Unit)?, highlight: (() -> Unit)?, mark: (() -> Unit)?) {
    val c = Study.colors
    @Composable fun Tool(glyph: Glyph, label: String, on: Boolean, role: Role, action: () -> Unit) {
        Box(Modifier.size(44.dp).tapSurface(RoundedCornerShape(12.dp), if (on) c.ink else c.paper, border = BorderStroke(1.dp, if (on) c.ink else c.line), role = role, onClick = action)
            .semantics { contentDescription = label; if (role != Role.Button) selected = on }, contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, tint = if (on) c.paper else c.ink, size = 20.dp, filled = on && glyph == Glyph.Bookmark)
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (exercise.satMath()) {
            Tool(Glyph.Calculator, l.label("Calculator", "Калькулятор"), false, Role.Button) { open(WorkTool.Calculator) }
            Tool(Glyph.Sigma, l.label("Reference sheet", "Справочные формулы"), false, Role.Button) { open(WorkTool.Reference) }
        }
        if (eliminate != null && exercise.type == ExerciseType.MULTIPLE_CHOICE && !exercise.usesGroupList()) Tool(Glyph.Strike, l.label("Eliminate answer choices", "Вычёркивать варианты"), state.eliminating, Role.Switch, eliminate)
        if (highlight != null && exercise.passage != null) Tool(Glyph.Marker, l.label("Highlight sentences", "Выделять предложения"), state.highlighting, Role.Switch, highlight)
        Tool(Glyph.Note, l.label("Scratch note", "Заметка"), state.hasNote, Role.Button) { open(WorkTool.Note) }
        if (mark != null && state.marked != null) Tool(Glyph.Bookmark, l.label("Mark for review", "Отметить для повторения"), state.marked, Role.Checkbox, mark)
    }
}

/** Tap sentences to highlight them while highlight mode is on; otherwise the text stays selectable. */
@Composable
fun HighlightablePassage(text: String, highlights: List<Int>, highlighting: Boolean, style: TextStyle, toggle: (Int) -> Unit) {
    val c = Study.colors
    if (!highlighting && highlights.isEmpty()) {
        SelectionContainer { Text(text, style = style, color = c.ink) }
        return
    }
    val sentences = remember(text) { Passages.sentences(text) }
    val annotated = remember(text, highlights, highlighting, c) {
        buildAnnotatedString {
            sentences.forEachIndexed { index, range ->
                val piece = text.substring(range)
                val marked = index in highlights
                val body = { if (marked) withStyle(SpanStyle(background = c.marker, color = c.onMarker)) { append(piece) } else append(piece) }
                if (highlighting) withLink(LinkAnnotation.Clickable("sentence-$index", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.None))) { toggle(index) }) { body() }
                else body()
            }
        }
    }
    if (highlighting) Text(annotated, style = style, color = c.ink) else SelectionContainer { Text(annotated, style = style, color = c.ink) }
}

/** A sheet covers the page behind it, so a working tool repeats its title line with the clock when one is running. */
@Composable
internal fun ToolHeader(title: String, clock: (@Composable () -> Unit)?, detail: String? = null) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.semantics { heading() }, style = StudyType.Title, color = Study.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            detail?.let { Meta(it, color = Study.colors.ink) }
            clock?.invoke()
        }
    }
}

/** Tall enough for full-size keys under three lines of the question. */
internal val StudyWindow.roomy get() = height >= 720.dp

/** The question a tool is used for: a few lines, and all of it on a tap. */
@Composable
internal fun ToolQuestion(question: String, window: StudyWindow, l: Language) {
    val c = Study.colors
    var openValue by rememberSaveable(question) { mutableStateOf(false) }
    var longValue by remember(question) { mutableStateOf(false) }
    val toggle = if (longValue || openValue) Modifier.tapSurface(RoundedCornerShape(12.dp), c.paper,
        onClickLabel = if (openValue) l.label("Show less", "Свернуть") else l.label("Show the whole question", "Показать вопрос целиком")) { openValue = !openValue } else Modifier
    Row(Modifier.fillMaxWidth().then(toggle).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).then(if (openValue) Modifier.heightIn(max = window.height * 0.3f).verticalScroll(rememberScrollState()) else Modifier)) {
            Text(question, style = StudyType.Small.copy(fontSize = 15.sp), color = c.ink, overflow = TextOverflow.Ellipsis,
                maxLines = if (openValue) Int.MAX_VALUE else if (window.roomy) 3 else 2,
                onTextLayout = { if (!openValue) longValue = it.hasVisualOverflow })
        }
        if (longValue || openValue) {
            Spacer(Modifier.width(8.dp))
            GlyphIcon(Glyph.ChevronDown, Modifier.rotate(if (openValue) 180f else 0f), tint = c.inkSoft, size = 18.dp)
        }
    }
}

/** The formulas and facts printed on the Digital SAT Math reference sheet. */
@Composable
fun ReferenceSheet(l: Language, question: String? = null, clock: (@Composable () -> Unit)? = null, dismiss: () -> Unit) {
    val c = Study.colors
    val window = studyWindow
    StudySheet(dismiss, scroll = false) {
        ToolHeader(l.label("Reference sheet", "Справочные формулы"), clock)
        question?.let { ToolQuestion(it, window, l) }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(
                l.label("Circle", "Окружность") to "A = πr²   C = 2πr",
                l.label("Rectangle", "Прямоугольник") to "A = ℓw",
                l.label("Triangle", "Треугольник") to "A = ½bh",
                l.label("Right triangle", "Прямоугольный треугольник") to "c² = a² + b²",
                l.label("Special right triangles", "Особые прямоугольные треугольники") to "30°–60°–90°: x, x√3, 2x\n45°–45°–90°: s, s, s√2",
                l.label("Rectangular prism", "Прямоугольный параллелепипед") to "V = ℓwh",
                l.label("Cylinder", "Цилиндр") to "V = πr²h",
                l.label("Sphere", "Шар") to "V = ⁴⁄₃πr³",
                l.label("Cone", "Конус") to "V = ⅓πr²h",
                l.label("Pyramid", "Пирамида") to "V = ⅓ℓwh",
            ).forEach { (name, formula) ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(name, Modifier.weight(1f), style = StudyType.Small, color = c.inkSoft)
                    Text(formula, Modifier.weight(1.2f), style = StudyType.Mono.copy(fontSize = 15.sp, lineHeight = 21.sp), color = c.ink)
                }
                Hairline()
            }
            Text(l.label("The number of degrees of arc in a circle is 360. The number of radians of arc in a circle is 2π. The sum of the measures in degrees of the angles of a triangle is 180.",
                "Дуга полной окружности — 360 градусов, или 2π радиан. Сумма углов треугольника — 180 градусов."), style = StudyType.Small, color = c.ink)
        }
    }
}

/** A scratch note for one question. The editor owns its text; saving follows it. */
@Composable
fun NoteSheet(noteKey: String, initial: String, l: Language, save: (String) -> Unit, dismiss: () -> Unit) {
    val c = Study.colors
    StudySheet(dismiss) {
        Text(l.label("Scratch note", "Заметка"), style = StudyType.Title, color = c.ink)
        key(noteKey) {
            val state = rememberTextFieldState(initial)
            LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect(save) }
            OutlinedTextField(state = state, modifier = Modifier.fillMaxWidth(), label = { Text(l.label("Working, not an answer", "Черновик, не ответ")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 12), shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
        }
        Text(l.label("Saved with this question on this device. It is never marked.", "Сохраняется с этим вопросом на устройстве и не проверяется."), style = StudyType.Small, color = c.inkSoft)
        StudyButton(l.label("Done", "Готово"), dismiss, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
    }
}
