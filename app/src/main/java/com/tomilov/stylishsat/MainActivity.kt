package com.tomilov.stylishsat

import android.app.UiModeManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomilov.stylishsat.data.ThemeChoice
import com.tomilov.stylishsat.platform.AndroidIntegration
import com.tomilov.stylishsat.platform.ShortcutInbox
import com.tomilov.stylishsat.ui.screens.StudyApp
import com.tomilov.stylishsat.ui.theme.StylishSATTheme

class MainActivity : ComponentActivity() {
    private val shortcuts by viewModels<ShortcutInbox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated activity still holds the intent it was started with, and that shortcut has been opened already.
        if (savedInstanceState == null) shortcuts.receive(intent)
        drawBehindBars(null)
        setContent {
            val vm = viewModel<StudyViewModel>()
            val state by vm.state.collectAsStateWithLifecycle()
            val dark = when (state.settings.theme) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            LaunchedEffect(dark) { drawBehindBars(dark) }
            if (state.pack != null) LaunchedEffect(state.settings.theme) { rememberForNextLaunch(state.settings.theme) }
            AndroidIntegration(state, vm)
            StylishSATTheme(dark) { StudyApp(vm, shortcuts) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shortcuts.receive(intent)
    }

    /** Status and navigation icons follow the app's own theme, which can differ from the system. */
    private fun drawBehindBars(dark: Boolean?) {
        val style = if (dark == null) SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
            else SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    /** From Android 12 the system keeps this choice, so the launch window opens in the right colour. */
    private fun rememberForNextLaunch(theme: ThemeChoice) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        getSystemService(UiModeManager::class.java)?.setApplicationNightMode(when (theme) {
            ThemeChoice.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeChoice.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeChoice.DARK -> UiModeManager.MODE_NIGHT_YES
        })
    }
}
