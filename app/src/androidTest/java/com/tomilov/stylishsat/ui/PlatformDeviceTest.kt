package com.tomilov.stylishsat.ui

import android.Manifest
import android.app.LocaleManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.platform.*
import com.tomilov.stylishsat.ui.screens.StudyApp
import com.tomilov.stylishsat.ui.theme.StylishSATTheme
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.cancel
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Alarms, launcher shortcuts and the per-app language. Each test puts back the system state it changes. */
class PlatformDeviceTest : StudyUiTest() {
    private val inbox = ShortcutInbox()
    private val app get() = compose.activity.application

    /** The same screens as the launcher activity, with a shortcut inbox the test controls. */
    private fun showWithShortcuts() = compose.runOnUiThread {
        compose.activity.setContent { StylishSATTheme(false) { StudyApp(vm, inbox) } }
    }

    /** The activity opens the installed app first. Once loaded, that app sets its own alarm and clears a reminder it finds. */
    private fun leaveTheInstalledApp() {
        compose.runOnUiThread { compose.activity.setContent {} }
        compose.waitForIdle()
    }

    private fun launch(shortcut: StudyShortcut) {
        compose.runOnUiThread { inbox.receive(shortcutIntent(app, shortcut)) }
        compose.waitForIdle()
    }

    private suspend fun mistake(db: StudyDatabase) {
        val attempt = Attempt("a1", "sat-algebra-p1", 1, Exam.SAT, "sat_algebra", "answer 1", false, 86_400_000L, localDateEpochDay = 1, workId = "w1")
        db.dao().put(StoredRecord("attempt:a1", "attempt", "SAT", storageJson.encodeToString(attempt)))
    }

    @Test fun theNotebookShortcutOpensOnceAndIsNotRepeatedWhenTheWindowIsDrawnAgain() {
        open(seed = { mistake(it) })
        showWithShortcuts()
        launch(StudyShortcut.NOTEBOOK)
        text("You: answer 1").assertIsDisplayed()
        assertNull(inbox.pending)
        described("Back").performClick()
        text("Today").assertIsDisplayed()
        showWithShortcuts()
        compose.waitForIdle()
        absent("You: answer 1")
    }

    @Test fun aShortcutWaitsUntilTheAppHasLoaded() {
        open(seed = { mistake(it) })
        compose.runOnUiThread {
            vm.viewModelScope.cancel()
            vm = StudyViewModel(app, db, settings)
            inbox.receive(shortcutIntent(app, StudyShortcut.NOTEBOOK))
            compose.activity.setContent { StylishSATTheme(false) { StudyApp(vm, inbox) } }
            assertTrue(state.loading)
            assertEquals(StudyShortcut.NOTEBOOK, inbox.pending)
        }
        compose.waitUntil(90_000) { !state.loading }
        text("You: answer 1").assertIsDisplayed()
    }

    @Test fun shortPracticeAsksBeforeItEndsAnOpenRoundAndContinueReturnsToIt() {
        open()
        showWithShortcuts()
        compose.runOnUiThread { vm.startSession(ContentSplit.PRACTICE, "sat_algebra") }
        saved()
        val round = state.session!!.id
        launch(StudyShortcut.SHORT_PRACTICE)
        text("Switch activities?").assertIsDisplayed()
        tap("Continue current session")
        assertEquals(round, state.session!!.id)
        assertFalse(state.session!!.finished)
        described("Close").performClick()
        text("Today").assertIsDisplayed()
        launch(StudyShortcut.CONTINUE)
        described("Close").assertIsDisplayed()
        assertEquals(round, state.session!!.id)
        launch(StudyShortcut.SHORT_PRACTICE)
        tap("Save and switch")
        assertNotEquals(round, state.session!!.id)
        assertFalse(state.session!!.finished)
    }

    @Test fun continueWithNothingOpenOnlyOpensTheApp() {
        open()
        showWithShortcuts()
        launch(StudyShortcut.CONTINUE)
        text("Today").assertIsDisplayed()
        assertNull(inbox.pending)
        assertNull(state.session)
    }

    @Test fun shortcutsStayClosedUntilTheFirstRunIsFinished() {
        open(Settings(Exam.SAT, Language.EN, onboarded = false))
        showWithShortcuts()
        launch(StudyShortcut.SHORT_PRACTICE)
        assertNull(inbox.pending)
        assertNull(state.session)
    }

    @Test fun theActivityAcceptsOnlyKnownShortcutsAndIgnoresAReplayFromRecents() {
        compose.runOnUiThread {
            inbox.receive(Intent().putExtra(StudyShortcut.EXTRA, "DELETE_EVERYTHING"))
            assertNull(inbox.pending)
            inbox.receive(Intent().putExtra(StudyShortcut.EXTRA, 7))
            assertNull(inbox.pending)
            inbox.receive(shortcutIntent(app, StudyShortcut.NOTEBOOK).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
            assertNull(inbox.pending)
        }
        // A running activity receives the shortcut itself instead of a second copy of the app.
        open()
        val running = compose.activity
        val own = ViewModelProvider(running)[ShortcutInbox::class.java]
        app.startActivity(shortcutIntent(app, StudyShortcut.NOTEBOOK))
        compose.waitUntil(30_000) { own.pending == StudyShortcut.NOTEBOOK }
        assertFalse(running.isDestroyed)
        compose.runOnUiThread { own.take() }
    }

    @Test fun launcherShortcutsFollowTheAppLanguage() {
        open()
        val manager = app.getSystemService(ShortcutManager::class.java)
        val before = manager.dynamicShortcuts
        try {
            publishShortcuts(app, Language.RU, StudyShortcut.offered(started = true, open = true))
            assertEquals(listOf("Продолжить", "Короткая практика", "Тетрадь ошибок"), manager.dynamicShortcuts.sortedBy { it.rank }.map { it.shortLabel.toString() })
            publishShortcuts(app, Language.EN, StudyShortcut.offered(started = true, open = false))
            assertEquals(listOf("Short practice", "Mistake notebook"), manager.dynamicShortcuts.sortedBy { it.rank }.map { it.shortLabel.toString() })
        } finally { manager.dynamicShortcuts = before }
    }

    @Test fun theReminderHasOneAlarmAndNoneWhenItIsOff() {
        leaveTheInstalledApp()
        val scheduled = Reminder.isScheduled(app)
        val on = Settings(language = Language.RU, reminderMinute = 1140)
        try {
            Reminder.schedule(app, on)
            assertTrue(Reminder.isScheduled(app))
            val channel = app.getSystemService(NotificationManager::class.java).getNotificationChannel(Reminder.CHANNEL)
            assertEquals("Ежедневное напоминание", channel.name.toString())
            Reminder.schedule(app, on.copy(language = Language.EN))
            assertEquals("Daily reminder", app.getSystemService(NotificationManager::class.java).getNotificationChannel(Reminder.CHANNEL).name.toString())
            Reminder.schedule(app, on.copy(reminderMinute = null))
            assertFalse(Reminder.isScheduled(app))
        } finally { if (scheduled) Reminder.schedule(app, on) }
    }

    @Test fun aStudiedDayPostsNothingAndAnyOtherDayPostsOneNotification() {
        leaveTheInstalledApp()
        val manager = app.getSystemService(NotificationManager::class.java)
        // A new installation has no permission yet, and the test runs in the app's own process, so it only grants and never takes back.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        assumeTrue("Notifications are switched off for the app on this device", manager.areNotificationsEnabled())
        val now = ZonedDateTime.now().withHour(19).withMinute(5)
        val settings = Settings(language = Language.EN, reminderMinute = 1140)
        fun shown() = manager.activeNotifications.filter { it.id == Reminder.NOTIFICATION }
        try {
            Reminder.dismiss(app)
            compose.waitUntil(30_000) { shown().isEmpty() }
            Reminder.remind(app, settings.copy(lastStudyDay = now.toLocalDate().toEpochDay()), now)
            Thread.sleep(500)
            assertTrue(shown().isEmpty())
            Reminder.remind(app, settings.copy(lastStudyDay = LocalDate.now().toEpochDay() - 1), now)
            compose.waitUntil(30_000) { shown().size == 1 }
        } finally { Reminder.dismiss(app) }
    }

    @Test fun theReminderTimeOpensADialogAndSwitchingOffClearsIt() {
        open(Settings(Exam.SAT, Language.RU, onboarded = true, reduceMotion = true, reminderMinute = 1140))
        described("Настройки").performClick()
        tap("Время", scroll = true)
        text("Время напоминания").assertIsDisplayed()
        tap("OK")
        absent("Время напоминания")
        assertEquals(1140, state.settings.reminderMinute)
        tap("Напоминать о практике", scroll = true)
        assertNull(state.settings.reminderMinute)
        saved()
        assertNull(settings.flow.value.reminderMinute)
        absent("Время")
    }

    @Test fun theLanguageFollowsWhicheverSideChangedWithoutRestartingTheScreen() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        open(Settings(Exam.SAT, Language.RU, onboarded = true, reduceMotion = true))
        val manager = app.getSystemService(LocaleManager::class.java)
        val before = manager.applicationLocales
        val activity = compose.activity
        try {
            manager.applicationLocales = LocaleList.getEmptyLocaleList()
            val link = LanguageLink(app)
            fun compare() = compose.runOnUiThread {
                link.compare(state.settings, vm::selectLanguage) { vm.changeSettings { it.copy(languageShared = true) } }
            }
            compare()
            assertEquals("ru", manager.applicationLocales.toLanguageTags())
            assertTrue(state.settings.languageShared)
            compose.runOnUiThread { vm.selectLanguage(Language.EN) }
            compare()
            assertEquals("en", manager.applicationLocales.toLanguageTags())
            manager.applicationLocales = LocaleList.forLanguageTags("ru")
            compare()
            assertEquals(Language.RU, state.language)
            compose.waitUntil(30_000) { activity.resources.configuration.locales[0].language == "ru" }
            assertFalse(activity.isDestroyed)
            text("Сегодня").assertIsDisplayed()
        } finally { manager.applicationLocales = before }
    }
}
