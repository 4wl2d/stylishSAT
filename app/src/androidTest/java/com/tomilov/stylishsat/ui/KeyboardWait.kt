package com.tomilov.stylishsat.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule

/** The on-screen keyboard comes up while Compose counts as idle, and carries the buttons above it, so a tap at that moment can miss. */
class KeyboardWait(private val compose: AndroidComposeTestRule<*, *>) {
    /** The height of the keyboard now and the height it is moving to. */
    private var height: () -> Pair<Int, Int> = { 0 to 0 }

    /** Belongs in the content under test, before anything changes its density. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable fun Follow() {
        val now = WindowInsets.ime
        val end = WindowInsets.imeAnimationTarget
        val density = LocalDensity.current
        SideEffect { height = { now.getBottom(density) to end.getBottom(density) } }
    }

    /**
     * While a text field has the focus, waits until the keyboard is up and has stopped. It can start late on a busy machine.
     * A device that shows no keyboard is given up on after a longer wait.
     */
    fun still() {
        if (compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isEmpty()) return
        var last = -1 to -1
        var since = SystemClock.uptimeMillis()
        compose.waitUntil(30_000) {
            val now = compose.runOnUiThread { height() }
            if (now != last) { last = now; since = SystemClock.uptimeMillis() }
            now.first == now.second && SystemClock.uptimeMillis() - since >= if (now.first > 0) 300 else 3_000
        }
    }
}
