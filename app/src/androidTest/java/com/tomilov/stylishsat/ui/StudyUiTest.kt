package com.tomilov.stylishsat.ui

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.tomilov.stylishsat.MainActivity
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.screens.StudyApp
import com.tomilov.stylishsat.ui.theme.StylishSATTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Rule
import java.time.Clock

/** Runs the real screens and view model against an isolated in-memory store. No permission grants or user data resets. */
abstract class StudyUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    protected lateinit var db: StudyDatabase
    protected lateinit var vm: StudyViewModel
    protected val state get() = vm.state.value
    private var registry = SaveableStateRegistry(null) { true }
    /** The height of the keyboard now and the height it is moving to. */
    private var keyboard: () -> Pair<Int, Int> = { 0 to 0 }

    protected class MemorySettings(initial: Settings) : SettingsStore {
        override val flow = MutableStateFlow(initial)
        override suspend fun exam(value: Exam) { flow.value = flow.value.copy(exam = value) }
        override suspend fun language(value: Language) { flow.value = flow.value.copy(language = value) }
        override suspend fun onboarded(value: Boolean) { flow.value = flow.value.copy(onboarded = value) }
        override suspend fun reduceMotion(value: Boolean) { flow.value = flow.value.copy(reduceMotion = value) }
        override suspend fun update(change: (Settings) -> Settings) { flow.value = change(flow.value) }
    }
    protected lateinit var settings: MemorySettings

    /** [size] draws the app as if in a window of that size, scaled to fit the test device. [seed] fills the store before the first load. */
    protected fun open(initial: Settings = Settings(Exam.SAT, Language.EN, onboarded = true, reduceMotion = true), dark: Boolean = false, scale: Float = 1f,
        size: DpSize? = null, clock: Clock? = null, seed: suspend (StudyDatabase) -> Unit = {}) {
        settings = MemorySettings(initial)
        val app = compose.activity.application
        db = Room.inMemoryDatabaseBuilder(app, StudyDatabase::class.java).build()
        runBlocking { seed(db) }
        compose.runOnUiThread { vm = StudyViewModel(app, db, settings, clock) }
        show(dark, scale, size)
        compose.waitUntil(90_000) { !state.loading }
        assertNull(state.error)
    }

    /** Draws the same view model again, as after a rotation or a change of window. */
    @OptIn(ExperimentalLayoutApi::class)
    protected fun show(dark: Boolean = false, scale: Float = 1f, size: DpSize? = null) = compose.runOnUiThread {
        compose.activity.setContent {
            val real = LocalWindowInfo.current
            val ime = WindowInsets.ime to WindowInsets.imeAnimationTarget
            val pixels = LocalDensity.current
            SideEffect { keyboard = { ime.first.getBottom(pixels) to ime.second.getBottom(pixels) } }
            val density = if (size == null) LocalDensity.current.density
                else minOf(real.containerSize.width / size.width.value, real.containerSize.height / size.height.value)
            val window = if (size == null) real else object : WindowInfo by real {
                override val containerSize = IntSize((size.width.value * density).toInt(), (size.height.value * density).toInt())
            }
            CompositionLocalProvider(LocalDensity provides Density(density, scale), LocalWindowInfo provides window, LocalSaveableStateRegistry provides registry) {
                StylishSATTheme(dark) { Box(if (size == null) Modifier else Modifier.requiredSize(size)) { StudyApp(vm) } }
            }
        }
    }

    /** Turns the device: the screen is built anew from its saved state in a window of [size], and the view model lives on. */
    protected fun turn(size: DpSize? = null) {
        compose.runOnUiThread {
            registry = SaveableStateRegistry(registry.performSave()) { true }
            compose.activity.setContent {}
        }
        compose.waitForIdle()
        show(size = size)
        compose.waitForIdle()
    }

    @After fun dispose() {
        if (::vm.isInitialized) {
            compose.runOnUiThread { compose.activity.setContent {} }
            runBlocking { vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        if (::db.isInitialized) db.close()
    }

    /** Waits until every queued write has reached Room. */
    protected fun saved() = runBlocking { withTimeout(15_000) { vm.state.first { !it.loading && it.pendingWrites == 0 } } }

    protected fun text(label: String): SemanticsNodeInteraction {
        compose.waitUntil(30_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodesWithText(label).onFirst()
    }

    /**
     * The keyboard comes up while Compose counts as idle, and carries the buttons above it. A tap waits for it to stop, or it can miss.
     * It can start late on a busy machine. A device that shows no keyboard is given up on after a longer wait.
     */
    private fun keyboardStill() {
        if (compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isEmpty()) return
        var last = -1 to -1
        var since = SystemClock.uptimeMillis()
        compose.waitUntil(30_000) {
            val now = compose.runOnUiThread { keyboard() }
            if (now != last) { last = now; since = SystemClock.uptimeMillis() }
            now.first == now.second && SystemClock.uptimeMillis() - since >= if (now.first > 0) 300 else 3_000
        }
    }

    protected fun described(label: String): SemanticsNodeInteraction {
        compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
        keyboardStill()
        return compose.onAllNodesWithContentDescription(label).onFirst()
    }

    protected fun tap(label: String, scroll: Boolean = false) {
        val node = text(label)
        keyboardStill()
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    protected fun absent(label: String) = compose.onNodeWithText(label).assertDoesNotExist()
}
