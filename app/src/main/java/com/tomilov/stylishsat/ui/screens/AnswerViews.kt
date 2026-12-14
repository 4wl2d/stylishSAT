package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType

internal enum class OptionState { Idle, Selected, Key, Wrong, Dimmed }

@Composable
internal fun OptionRow(letter: Char, text: String, state: OptionState, l: Language, chosen: Boolean,
    enabled: Boolean, struck: Boolean, eliminating: Boolean,
    eliminateLabel: String, eliminate: () -> Unit, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Study.colors
    val reduced = LocalReducedMotion.current
    // The key is marked the way the app marks everything important: a highlighter stroke drawn across it.
    val sweep by animateFloatAsState(if (state == OptionState.Key) 1f else 0f,
        if (reduced) snap() else tween(440, 40, StudyMotion.Emphasized), label = "keySweep")
    val base = when (state) {
        OptionState.Wrong -> c.badSoft
        OptionState.Dimmed -> c.paper
        else -> c.raised
    }
    val edgeWidth by animateDpAsState(if (state == OptionState.Idle || state == OptionState.Dimmed) 1.dp else 2.dp, StudyMotion.settle(), label = "optionEdgeWidth")
    val edge by animateColorAsState(when (state) {
        OptionState.Selected -> c.ink
        OptionState.Wrong -> c.bad
        OptionState.Key -> c.marker
        else -> c.line
    }, StudyMotion.fade(), label = "optionEdge")
    val faded by animateColorAsState(if (state == OptionState.Dimmed) c.inkSoft else c.ink, StudyMotion.fade(), label = "optionInk")
    val content = if (state == OptionState.Key) lerp(c.ink, c.onMarker, sweep) else faded
    val marker = c.marker
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp)
        .tapSurface(RoundedCornerShape(18.dp), base, enabled, BorderStroke(edgeWidth, edge), role = Role.RadioButton, onClick = onClick)
        .drawBehind { if (sweep > 0f) drawRect(marker, size = Size(size.width * sweep, size.height)) }
        .semantics {
            selected = chosen
            when {
                state == OptionState.Key -> stateDescription = l.label("Correct answer", "Правильный ответ")
                state == OptionState.Wrong -> stateDescription = l.label("Your answer, incorrect", "Ваш ответ, неверно")
                struck -> stateDescription = l.label("Eliminated", "Вычеркнуто")
            }
        }
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val (badgeTarget, badgeContent) = when (state) {
            OptionState.Idle -> c.sunken to c.ink
            OptionState.Selected -> c.ink to c.paper
            OptionState.Key -> c.onMarker to c.marker
            OptionState.Wrong -> c.bad to c.paper
            OptionState.Dimmed -> c.paper to c.inkFaint
        }
        val badge by animateColorAsState(badgeTarget, StudyMotion.fade(140), label = "badge")
        Box(Modifier.pop(state.takeIf { it != OptionState.Idle && it != OptionState.Dimmed }).size(32.dp).clip(CircleShape).drawBehind { drawRect(badge) }
            .then(if (state == OptionState.Dimmed) Modifier.border(1.dp, c.line, CircleShape) else Modifier),
            contentAlignment = Alignment.Center) {
            when (state) {
                OptionState.Key -> GlyphIcon(Glyph.Check, tint = badgeContent, size = 16.dp)
                OptionState.Wrong -> GlyphIcon(Glyph.Cross, tint = badgeContent, size = 16.dp)
                else -> Text("$letter", style = StudyType.Mono.copy(fontSize = 14.sp), color = badgeContent)
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(text, Modifier.weight(1f), style = if (struck) StudyType.Body.copy(textDecoration = TextDecoration.LineThrough) else StudyType.Body,
            color = if (struck) c.inkFaint else content)
        if (eliminating) GlyphButton(Glyph.Strike, eliminateLabel, eliminate, tint = if (struck) c.ink else c.inkSoft, size = 40.dp)
    }
}

@Composable
internal fun ResultBar(result: AnswerResult, exercise: Exercise, session: StudySession, l: Language, wrongNow: Any?, rightNow: Any?, next: () -> Unit) {
    val c = Study.colors
    val (background, glyph, title) = when {
        result.errorType == "SKIPPED" -> Triple(c.sunken, Glyph.Dot, l.label("Skipped", "Пропущено"))
        result.correct == true -> Triple(c.marker, Glyph.Check, l.label("Correct", "Верно"))
        result.correct == false -> Triple(c.badSoft, Glyph.Cross, l.label("Not quite", "Пока неверно"))
        exercise.type == ExerciseType.WRITING || exercise.type == ExerciseType.SPEAKING -> Triple(c.sunken, Glyph.Dot, l.label("Saved for review", "Сохранено для разбора"))
        else -> Triple(c.sunken, Glyph.Dot, l.label("Skipped", "Пропущено"))
    }
    val content = if (result.correct == true) c.onMarker else c.ink
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val enter = if (LocalReducedMotion.current) fadeIn(StudyMotion.fade(140))
        else slideInVertically(spring(dampingRatio = 0.7f, stiffness = 700f, visibilityThreshold = IntOffset.VisibilityThreshold)) { it / 2 } +
            fadeIn(StudyMotion.fade(140)) + scaleIn(StudyMotion.settle(), 0.94f)
    AnimatedVisibility(shown, enter = enter) {
        Box {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(background).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.padding(start = 6.dp, top = 2.dp).shake(wrongNow), verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(glyph, Modifier.popIn(90, 0.2f), tint = if (result.correct == false) c.bad else content, size = 22.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StudyType.Title, color = content)
                }
                StudyButton(if (session.index + 1 == session.stepCount) l.label("Finish", "Завершить") else l.label("Continue", "Дальше"), next,
                    Modifier.fillMaxWidth(), tone = if (result.correct == true) Tone.Night else Tone.Ink, arrow = true)
            }
            // A small spark from the tick; the full celebration waits for the end of the session.
            Burst(rightNow, Modifier.matchParentSize(), count = 18, spread = 0.9f, power = 0.5f, originX = 0.09f, originY = 0.2f, lifetime = 0.8f)
        }
    }
}

@Composable
internal fun Explanation(exercise: Exercise, l: Language) {
    val c = Study.colors
    SelectionContainer { Text(exercise.explanation.text(l).studyText(), style = StudyType.Body, color = c.ink) }
    exercise.evidence?.let { MarginNote(rule = c.inkSoft) { Meta(l.label("Evidence", "Подтверждение")); Text(it, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 25.sp), color = c.ink) } }
    if (exercise.typicalErrors.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Meta(l.label("Common slips", "Типичные ошибки"))
        exercise.typicalErrors.forEach { Text("• ${it.text(l).studyText()}", style = StudyType.Small, color = c.ink) }
    }
}

@Composable
internal fun SampleAnswer(text: String, l: Language) {
    val c = Study.colors
    Disclosure(l.label("Sample answer", "Пример ответа"), null) {
        SelectionContainer { Text(text, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 25.sp), color = c.ink) }
        Text(l.label("Pilot sample, not yet expert-annotated.", "Пилотный образец, ещё без экспертной аннотации."), style = StudyType.Small, color = c.inkSoft)
    }
}

@Composable
fun Disclosure(title: String, badge: String?, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Study.colors
    var openValue by remember(title) { mutableStateOf(initiallyOpen) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.raised)) {
        Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(18.dp), c.raised) { openValue = !openValue }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = StudyType.Strong, color = c.ink)
            badge?.let { Meta(it); Spacer(Modifier.width(8.dp)) }
            val turn by animateFloatAsState(if (openValue) 180f else 0f, StudyMotion.bounce(), label = "chevron")
            GlyphIcon(Glyph.ChevronDown, Modifier.graphicsLayer { rotationZ = turn }, tint = c.inkSoft, size = 18.dp)
        }
        AnimatedVisibility(openValue, enter = expandVertically(StudyMotion.size) + fadeIn(StudyMotion.fade(180, 40)),
            exit = shrinkVertically(StudyMotion.size) + fadeOut(StudyMotion.fade(100))) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}
