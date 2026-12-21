package com.tomilov.stylishsat.platform

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel

/** Keeps what Android knows about the app in step with its own settings. */
@Composable
internal fun AndroidIntegration(s: StudyUiState, vm: StudyViewModel) {
    // Before the first load the state holds defaults, not the learner's choices.
    if (s.pack == null) return
    val context = LocalContext.current.applicationContext
    val settings = s.settings
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val link = remember { LanguageLink(context) }
        LaunchedEffect(settings.language, LocalConfiguration.current.locales) {
            link.compare(vm.state.value.settings, vm::selectLanguage) { vm.changeSettings { it.copy(languageShared = true) } }
        }
    }
}
