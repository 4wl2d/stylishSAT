package com.tomilov.stylishsat.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.Notice
import com.tomilov.stylishsat.data.TextSize
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay

/** The window the app is drawn in, which on tablets and in split screen is not the whole display. */
@Immutable
data class StudyWindow(val width: Dp, val height: Dp) {
    /** Phones in landscape and short split-screen panes: stacked bars would leave no room for content. */
    val short get() = height < 480.dp
    /** Enough width for a passage and its question side by side, or a list and its detail. */
    val twoPane get() = width >= 840.dp || short && width >= 640.dp
    /** Tabs move to the side where a bottom bar would cost scarce height or stretch across a wide window. */
    val rail get() = short || width >= 840.dp
}

val studyWindow: StudyWindow
    @Composable @ReadOnlyComposable get() {
        val size = LocalWindowInfo.current.containerSize
        return with(LocalDensity.current) { StudyWindow(size.width.toDp(), size.height.toDp()) }
    }

/** Keeps lines readable on wide windows: full width up to [max], centred beyond it. */
fun Modifier.contentWidth(max: Dp = 680.dp): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max).fillMaxWidth()

/** A lazy page whose rows stay in a readable column on wide windows while the margins still scroll. */
@Composable
fun PageList(state: LazyListState, modifier: Modifier = Modifier, top: Dp = 4.dp, bottom: Dp = 32.dp, spacing: Dp = 0.dp, content: LazyListScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val side = maxOf(20.dp, (maxWidth - 680.dp) / 2)
        LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(side, top, side, bottom), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/** Counts taps on the tab that is already open. */
val LocalTabReselect = compositionLocalOf { 0 }

/** Runs [action] when the learner taps the tab that is already open. */
@Composable
fun OnTabReselect(action: suspend () -> Unit) {
    val count = LocalTabReselect.current
    val current by rememberUpdatedState(action)
    val handled = remember { intArrayOf(count) }
    LaunchedEffect(count) { if (handled[0] != count) { handled[0] = count; current() } }
}

/** The list of a tab page: tapping the open tab again returns it to the top. */
@Composable
fun rememberTabList(): LazyListState = rememberLazyListState().also { state ->
    val reduced = LocalReducedMotion.current
    OnTabReselect { state.toTop(reduced) }
}

suspend fun LazyListState.toTop(reduced: Boolean) = if (reduced) scrollToItem(0) else animateScrollToItem(0)

/** As [rememberTabList], for a tab page that is one scrolling column. */
@Composable
fun rememberTabScroll(): ScrollState = rememberScrollState().also { state ->
    val reduced = LocalReducedMotion.current
    OnTabReselect { if (reduced) state.scrollTo(0) else state.animateScrollTo(0) }
}

/** Lessons, tasks and review pages follow the learner's text size on top of the system font scale. */
@Composable
fun StudyText(size: TextSize, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    if (size == TextSize.STANDARD) content()
    else CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * size.scale), content = content)
}

/** The screen stays on while this is composed. The flag belongs to the window, so nested requests are counted. */
@Composable
fun KeepScreenOn(active: Boolean = true) {
    val activity = LocalContext.current.activity() ?: return
    if (active) DisposableEffect(activity) {
        ScreenHolds.acquire(activity)
        onDispose { ScreenHolds.release(activity) }
    }
}

private object ScreenHolds {
    private val counts = java.util.WeakHashMap<Activity, Int>()
    fun acquire(activity: Activity) {
        counts[activity] = (counts[activity] ?: 0) + 1
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    fun release(activity: Activity) {
        val left = (counts[activity] ?: 1) - 1
        if (left > 0) counts[activity] = left
        else {
            counts.remove(activity)
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Shows one short message at a time and lets it leave without a tap. */
@Composable
fun NoticeBar(notice: Notice?, modifier: Modifier = Modifier, dismiss: (Notice) -> Unit) {
    val c = Study.colors
    val reduced = LocalReducedMotion.current
    val accessibility = LocalAccessibilityManager.current
    val onDismiss by rememberUpdatedState(dismiss)
    LaunchedEffect(notice) {
        val shown = notice ?: return@LaunchedEffect
        val base = if (shown.actionLabel == null) 3_500L else 6_000L
        delay(accessibility?.calculateRecommendedTimeoutMillis(base, containsText = true, containsControls = shown.actionLabel != null) ?: base)
        onDismiss(shown)
    }
    AnimatedContent(notice, modifier, transitionSpec = {
        if (reduced) fadeIn(StudyMotion.fade(160)) togetherWith fadeOut(StudyMotion.fade(120))
        else (slideInVertically(StudyMotion.page) { it } + fadeIn(StudyMotion.fade(140))) togetherWith
            (slideOutVertically(StudyMotion.page) { it } + fadeOut(StudyMotion.fade(120)))
    }, contentAlignment = Alignment.BottomCenter, label = "notice") { shown ->
        if (shown != null) Row(Modifier.contentWidth(560.dp).padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(18.dp)).background(c.ink).semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 52.dp).padding(start = 18.dp, end = if (shown.actionLabel == null) 18.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(shown.text, Modifier.weight(1f).padding(vertical = 12.dp), style = StudyType.Small, color = c.paper)
            shown.actionLabel?.let { label ->
                Text(label, Modifier.tapSurface(RoundedCornerShape(50), c.ink) { onDismiss(shown); shown.onAction?.invoke() }
                    .heightIn(min = 48.dp).wrapContentWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                    style = StudyType.Button, color = if (c.dark) c.paper else c.marker)
            }
        }
    }
}
