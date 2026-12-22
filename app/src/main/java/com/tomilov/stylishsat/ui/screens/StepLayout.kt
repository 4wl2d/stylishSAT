package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.launch

/**
 * Scrolling body plus an action area that stays above the keyboard and navigation bar. In a short window, such as a
 * phone in landscape, the actions move beside the body so they don't cover the question. A [source], such as a passage,
 * gets a pane of its own with its own scroll, and the actions stay under the question it belongs to.
 */
@Composable
internal fun StepFrame(
    actions: @Composable ColumnScope.() -> Unit, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(),
    source: (@Composable ColumnScope.() -> Unit)? = null, overlay: (@Composable BoxScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val c = Study.colors
    val window = studyWindow
    val actionsBeside = source == null && window.short && window.width >= 560.dp
    // Saved text and open panels are found again by their place in the page, so the content has one place in every window.
    Row(modifier.fillMaxSize()) {
        if (source != null) {
            StepBody(rememberScrollState(), Modifier.weight(1f), bottomBar = true, overlay = null, content = source)
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            StepBody(scroll, Modifier.weight(1f), bottomBar = actionsBeside, overlay, content)
            if (!actionsBeside) BottomActions(window.short, actions)
        }
        if (actionsBeside) Column(Modifier.width(236.dp).fillMaxHeight().background(c.paper).verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom), content = actions)
    }
}

/** In a [short] window the question keeps at least half of the height above the keyboard, and longer notices scroll. */
@Composable
private fun BottomActions(short: Boolean, actions: @Composable ColumnScope.() -> Unit) {
    val half = if (!short) Modifier else Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(maxHeight = constraints.maxHeight / 2))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }.verticalScroll(rememberScrollState())
    Column(Modifier.fillMaxWidth().background(Study.colors.paper).then(half).navigationBarsPadding()
        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).contentWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = actions)
}

/** [bottomBar] leaves room for the navigation bar when nothing below does. The end of the page stays clear of an [overlay]. */
@Composable
private fun StepBody(scroll: ScrollState, modifier: Modifier, bottomBar: Boolean, overlay: (@Composable BoxScope.() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).then(if (bottomBar) Modifier.navigationBarsPadding() else Modifier)
            .padding(horizontal = 22.dp).padding(top = 12.dp, bottom = if (overlay == null) 28.dp else 76.dp).contentWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp), content = content)
        overlay?.invoke(this)
    }
}

/** With its source [beside] it a page holds less, so each layout keeps a place of its own and finds it again when the phone is turned back. */
@Composable
internal fun rememberPageScroll(beside: Boolean): ScrollState {
    val whole = rememberScrollState()
    val part = rememberScrollState()
    return if (beside) part else whole
}

/** Changes only when the keyboard opens or closes, not on every frame in between. */
@Composable
internal fun keyboardOpen(): Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    return remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }.value
}

/** Where the learner left the passage and the question of one step. [questionTop] is where the question starts in the page. */
@Stable
internal class PassagePlaces(passage: Int = 0, question: Int? = null) {
    var passage by mutableIntStateOf(passage)
    var question by mutableStateOf(question)
    var questionTop by mutableIntStateOf(Int.MAX_VALUE)
    companion object {
        val Saver = listSaver<PassagePlaces, Int>({ listOfNotNull(it.passage, it.question) }, { PassagePlaces(it[0], it.getOrNull(1)) })
    }
}

/** Jumps between a long passage and its question and comes back to the exact place left behind. */
@Composable
internal fun BoxScope.PassageJump(scroll: ScrollState, places: PassagePlaces, l: Language) {
    val c = Study.colors
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    val reading by remember(scroll, places) { derivedStateOf { scroll.value + scroll.viewportSize / 2 < places.questionTop } }
    if (scroll.maxValue == 0 || scroll.maxValue == Int.MAX_VALUE) return
    Row(Modifier.align(Alignment.BottomEnd).padding(12.dp).heightIn(min = 48.dp)
        .tapSurface(RoundedCornerShape(50), c.raised, border = BorderStroke(1.dp, c.line)) {
            val target = if (reading) {
                places.passage = scroll.value
                places.question ?: places.questionTop
            } else {
                places.question = scroll.value
                places.passage
            }
            scope.launch { scroll.animateScrollTo(target, if (reduced) snap() else StudyMotion.settle()) }
        }.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(if (reading) l.label("To the question", "К вопросу") else l.label("To the passage", "К тексту"), style = StudyType.Button, color = c.ink)
        GlyphIcon(Glyph.ChevronDown, Modifier.graphicsLayer { rotationZ = if (reading) 0f else 180f }, size = 16.dp)
    }
}

/**
 * Hardware keyboard: a letter or a digit picks an option, Enter checks or continues. A focused text field or button gets
 * its keys first, and [enabled] is false while the learner writes, so typed text never turns into an answer.
 */
@Composable
internal fun Modifier.stepKeys(enabled: Boolean, choose: (Int) -> Unit = {}, enter: () -> Unit): Modifier {
    val requester = remember { FocusRequester() }
    var focusedValue by remember { mutableStateOf(false) }
    // The page itself holds the focus, so the first key works without a tap. It adds nothing to what a screen reader finds.
    LaunchedEffect(enabled, focusedValue) { if (enabled && !focusedValue) requester.requestFocus() }
    return focusRequester(requester).onFocusChanged { focusedValue = it.hasFocus }.onKeyEvent { event ->
        // Holding a key down must not run through several questions.
        if (!enabled || event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount > 0 ||
            event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return@onKeyEvent false
        val option = optionIndex(event.key)
        when {
            option != null -> choose(option)
            event.key == Key.Enter || event.key == Key.NumPadEnter -> enter()
            else -> return@onKeyEvent false
        }
        true
    }.focusTarget()
}

private val optionKeys = listOf(
    listOf(Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I),
    listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine),
    listOf(Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9),
)

/** A and 1 are the first option. Lists in the published material have at most nine. */
internal fun optionIndex(key: Key): Int? = optionKeys.firstNotNullOfOrNull { row -> row.indexOf(key).takeIf { it >= 0 } }
