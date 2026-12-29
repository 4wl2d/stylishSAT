package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
internal fun TopBar(s: StudyUiState, updateFound: Boolean, onStreak: () -> Unit, onSettings: () -> Unit, select: (Exam) -> Unit) {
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
            .semantics(mergeDescendants = true) { contentDescription = l.label("${rhythm.streak}-day streak", "Серия: ${l.days(rhythm.streak)}") }
            .padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val ink by animateColorAsState(if (rhythm.studiedToday) c.onMarker else c.ink, StudyMotion.fade(180), label = "streakInk")
            GlyphIcon(Glyph.Flame, size = 18.dp, filled = rhythm.streak > 0, tint = ink)
            Text("${rhythm.streak}", style = StudyType.Mono.copy(fontSize = 15.sp), color = ink)
        }
        Box {
            GlyphButton(Glyph.Settings, if (updateFound) l.label("Settings, update available", "Настройки, есть обновление") else l.label("Settings", "Настройки"), onSettings)
            if (updateFound) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).popIn(300, 0.3f).size(12.dp).clip(CircleShape).background(c.marker).border(1.5.dp, c.ink, CircleShape))
        }
    }
}

private class TabEntry(val tab: Tab, val glyph: Glyph, val title: String)

private fun tabEntries(l: Language, exam: Boolean) = listOf(
    TabEntry(Tab.Today, Glyph.Today, l.label("Today", "Сегодня")),
    TabEntry(Tab.Library, Glyph.Library, if (exam) l.label("Library", "Библиотека") else l.label("Explore", "Город")),
    if (exam) TabEntry(Tab.Exam, Glyph.Sheet, l.label("Exam", "Экзамен")) else TabEntry(Tab.Exam, Glyph.Bookmark, l.label("Phrases", "Фразы")),
    TabEntry(Tab.Progress, Glyph.Progress, l.label("Progress", "Прогресс")),
)

/** The bottom bar gives way to the side rail and to the keyboard. */
@OptIn(ExperimentalLayoutApi::class)
internal val tabBarBelow: Boolean @Composable get() = !studyWindow.rail && !WindowInsets.isImeVisible

/**
 * The tabs around their page: below it on phones, beside it in short and wide windows. The page always ends above the
 * keyboard, and the bottom bar makes room while the learner types.
 */
@Composable
internal fun TabFrame(selected: Tab, l: Language, exam: Boolean, reselected: Int, onSelect: (Tab) -> Unit, page: @Composable ColumnScope.() -> Unit) {
    val rail = studyWindow.rail
    val barBelow = tabBarBelow
    Row(Modifier.fillMaxSize().then(if (rail) Modifier.navigationBarsPadding() else Modifier).imePadding()) {
        if (rail) SideRail(selected, l, exam, onSelect)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.weight(1f)) { CompositionLocalProvider(LocalTabReselect provides reselected) { page() } }
            if (barBelow) BottomBar(selected, l, exam, onSelect)
        }
    }
}

/**
 * The highlighter pill runs to the tapped tab: its leading edge springs ahead and the trailing edge catches up,
 * so it stretches in flight and settles as a pill.
 */
@Composable
private fun BottomBar(selected: Tab, l: Language, exam: Boolean, onSelect: (Tab) -> Unit) {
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
        }.selectableGroup()) {
            tabEntries(l, exam).forEach { entry -> TabItem(entry, entry.tab == selected, Modifier.weight(1f).fillMaxHeight()) { onSelect(entry.tab) } }
        }
    }
}

@Composable
private fun SideRail(selected: Tab, l: Language, exam: Boolean, onSelect: (Tab) -> Unit) {
    val c = Study.colors
    Column(Modifier.width(88.dp).fillMaxHeight().verticalScroll(rememberScrollState()).statusBarsPadding().padding(vertical = 4.dp).selectableGroup()) {
        tabEntries(l, exam).forEach { entry ->
            val on = entry.tab == selected
            val pill by animateColorAsState(if (on) c.marker else c.marker.copy(alpha = 0f), StudyMotion.fade(160), label = "railPill")
            TabItem(entry, on, Modifier.fillMaxWidth().height(68.dp), pill) { onSelect(entry.tab) }
        }
    }
}

@Composable
private fun TabItem(entry: TabEntry, on: Boolean, modifier: Modifier, pill: Color = Color.Transparent, select: () -> Unit) {
    val c = Study.colors
    val scale by animateFloatAsState(if (on) 1.08f else 1f, StudyMotion.bounce(), label = "tabIcon")
    val tint by animateColorAsState(if (on) c.onMarker else c.inkSoft, StudyMotion.fade(160), label = "tabTint")
    val label by animateColorAsState(if (on) c.ink else c.inkSoft, StudyMotion.fade(160), label = "tabLabel")
    // Four labels share the width of a phone, so they stop growing before they would be cut. Screen readers read them in full.
    val size = with(LocalDensity.current) { (11 * fontScale.coerceAtMost(1.2f)).dp.toSp() }
    Column(modifier.selectable(on, role = Role.Tab, interactionSource = null, indication = null, onClick = select)
        .padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp, 32.dp).background(pill, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            GlyphIcon(entry.glyph, Modifier.graphicsLayer { scaleX = scale; scaleY = scale }, tint = tint, filled = on)
        }
        Spacer(Modifier.height(4.dp))
        Text(entry.title, style = StudyType.Meta.copy(fontSize = size, lineHeight = size * 1.35f, letterSpacing = size * 0.03f, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
            color = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
