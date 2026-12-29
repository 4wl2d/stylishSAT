package com.tomilov.stylishsat.platform

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.openTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// One at a time, so an older set of shortcuts can never replace a newer one.
private val shortcutPublisher = Dispatchers.Default.limitedParallelism(1)

/** Keeps what Android shows outside the app's window in step with saved study data: reminder, shortcuts and language. */
@Composable
internal fun AndroidIntegration(s: StudyUiState, vm: StudyViewModel) {
    // Before the first load the state holds defaults, not the learner's choices.
    if (s.pack == null) return
    val context = LocalContext.current.applicationContext
    val settings = s.settings
    val open = s.session?.finished == false || s.paper != null
    val started = settings.onboarded || s.attempts.isNotEmpty() || s.sessions.isNotEmpty()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val link = remember { LanguageLink(context) }
        LaunchedEffect(settings.language, LocalConfiguration.current.locales) {
            link.compare(vm.state.value.settings, vm::selectLanguage) { vm.changeSettings { it.copy(languageShared = true) } }
        }
    }
    LaunchedEffect(settings.reminderMinute, settings.language) { Reminder.schedule(context, settings) }
    LifecycleResumeEffect(Unit) { Reminder.dismiss(context); onPauseOrDispose {} }
    LifecycleResumeEffect(settings.checkUpdates) { if (settings.checkUpdates == true) vm.updates.checkIfDue(); onPauseOrDispose {} }
    // Drafts change with every pause in typing. Only a day that was not known yet is worth another look.
    val workDays = remember(s.drafts) { s.drafts.values.openTime().flatMapTo(hashSetOf()) { it.keys } }
    val courseDays = remember(s.courseProgress) { s.courseProgress.values.flatMapTo(hashSetOf()) { it.studiedOn } }
    LaunchedEffect(s.attempts, workDays, courseDays, s.today) {
        val day = lastStudyDay(s.attempts, s.today, ZoneId.systemDefault(), workDays + courseDays)
        // A reminder that came while the learner was at work has nothing left to say.
        if (day == s.today) Reminder.dismiss(context)
        if (day != null && day != settings.lastStudyDay) vm.changeSettings { it.copy(lastStudyDay = day) }
    }
    LaunchedEffect(settings.language, started, open) {
        withContext(shortcutPublisher) { publishShortcuts(context, settings.language, StudyShortcut.offered(started, open)) }
    }
}
