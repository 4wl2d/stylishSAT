package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun TopBar(s: StudyUiState, onStreak: () -> Unit, onSettings: () -> Unit, select: (Exam) -> Unit) {
    val l = s.language
    val c = Study.colors
    val rhythm = rememberRhythm(s)
    val haptic = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val modes = listOf(Exam.FREE_ROAM to "Free Roam", Exam.SAT to "SAT", Exam.IELTS to "IELTS")
        val change: (Exam) -> Unit = { mode ->
            if (mode != s.exam) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            select(mode)
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth >= 230.dp * LocalDensity.current.fontScale) Segmented(modes, s.exam, change)
            else {
                var menuValue by remember { mutableStateOf(false) }
                Row(Modifier.heightIn(min = 48.dp).tapSurface(RoundedCornerShape(24.dp), c.sunken) { menuValue = true }
                    .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(modes.first { it.first == s.exam }.second, Modifier.weight(1f, fill = false), style = StudyType.Strong, color = c.ink)
                    GlyphIcon(Glyph.ChevronDown, Modifier.padding(start = 6.dp), size = 16.dp)
                }
                DropdownMenu(menuValue, { menuValue = false }, containerColor = c.raised) {
                    modes.forEach { (mode, name) ->
                        DropdownMenuItem(text = { Text(name, color = c.ink) }, onClick = { menuValue = false; change(mode) })
                    }
                }
            }
        }
        Row(Modifier.pop(rhythm.streak to rhythm.studiedToday).tapSurface(RoundedCornerShape(50), if (rhythm.studiedToday) c.marker else c.sunken, onClick = onStreak)
            .semantics(mergeDescendants = true) { contentDescription = l.label("${rhythm.streak}-day streak", "Серия: ${rhythm.streak} дн.") }
            .padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val ink by animateColorAsState(if (rhythm.studiedToday) c.onMarker else c.ink, StudyMotion.fade(180), label = "streakInk")
            GlyphIcon(Glyph.Flame, size = 18.dp, filled = rhythm.streak > 0, tint = ink)
            Text("${rhythm.streak}", style = StudyType.Mono.copy(fontSize = 15.sp), color = ink)
        }
        GlyphButton(Glyph.Settings, l.label("Settings", "Настройки"), onSettings)
    }
}

/**
 * The highlighter pill runs to the tapped tab: its leading edge springs ahead and the trailing edge catches up,
 * so it stretches in flight and settles as a pill.
 */
@Composable
internal fun BottomBar(selected: Tab, l: Language, exam: Boolean, onSelect: (Tab) -> Unit) {
    val c = Study.colors
    val reduced = LocalReducedMotion.current
    val target = selected.ordinal.toFloat()
    val lead = remember { Animatable(target) }
    val trail = remember { Animatable(target) }
    LaunchedEffect(target, reduced) {
        if (reduced) { lead.snapTo(target); trail.snapTo(target); return@LaunchedEffect }
        coroutineScope {
            launch { lead.animateTo(target, spring(dampingRatio = 0.72f, stiffness = 900f)) }
            launch { trail.animateTo(target, spring(dampingRatio = 0.9f, stiffness = 320f)) }
        }
    }
    val pill = c.marker
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().background(c.paper)) {
        Hairline()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(68.dp).drawBehind {
            val slot = size.width / Tab.entries.size
            val half = 32.dp.toPx()
            val from = minOf(lead.value, trail.value)
            val to = maxOf(lead.value, trail.value)
            val left = (from + 0.5f) * slot - half
            val right = (to + 0.5f) * slot + half
            val top = 8.dp.toPx()
            val x = if (rtl) size.width - right else left
            drawRoundRect(pill, Offset(x, top), Size(right - left, 32.dp.toPx()), CornerRadius(16.dp.toPx()))
        }) {
            listOf(
                Triple(Tab.Today, Glyph.Today, l.label("Today", "Сегодня")),
                Triple(Tab.Library, Glyph.Library, if (exam) l.label("Library", "Библиотека") else l.label("Explore", "Город")),
                if (exam) Triple(Tab.Exam, Glyph.Sheet, l.label("Exam", "Экзамен"))
                else Triple(Tab.Exam, Glyph.Bookmark, l.label("Phrases", "Фразы")),
                Triple(Tab.Progress, Glyph.Progress, l.label("Progress", "Прогресс")),
            ).forEach { (tab, glyph, title) ->
                val on = tab == selected
                val scale by animateFloatAsState(if (on) 1.08f else 1f, StudyMotion.bounce(), label = "tabIcon")
                val tint by animateColorAsState(if (on) c.onMarker else c.inkSoft, StudyMotion.fade(160), label = "tabTint")
                val label by animateColorAsState(if (on) c.ink else c.inkSoft, StudyMotion.fade(160), label = "tabLabel")
                Column(Modifier.weight(1f).fillMaxHeight().selectable(on, role = Role.Tab, interactionSource = null, indication = null) { onSelect(tab) }
                    .padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(64.dp, 32.dp), contentAlignment = Alignment.Center) {
                        GlyphIcon(glyph, Modifier.graphicsLayer { scaleX = scale; scaleY = scale }, tint = tint, filled = on)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(title, style = StudyType.Meta.copy(fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium), color = label, maxLines = 1)
                }
            }
        }
    }
}
