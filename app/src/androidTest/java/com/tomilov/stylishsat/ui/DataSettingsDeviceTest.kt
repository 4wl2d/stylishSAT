package com.tomilov.stylishsat.ui

import android.app.Application
import android.database.sqlite.SQLiteFullException
import androidx.compose.ui.test.*
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.tomilov.stylishsat.BackupPrompt
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean

class DataSettingsDeviceTest : StudyUiTest() {
    private val today = LocalDate.of(2027, 3, 10)
    private val clock = Clock.fixed(Instant.parse("2027-03-10T09:00:00Z"), ZoneOffset.UTC)
    private fun ready(exam: Exam = Exam.SAT, language: Language = Language.EN) = Settings(exam, language, onboarded = true, reduceMotion = true)
    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))
    private fun closeSettings() { described("Back").performClick(); compose.waitForIdle() }

    /** For stores and folders that [open] cannot prepare. */
    private fun start(app: Application, store: StudyDatabase, language: Language) {
        settings = MemorySettings(ready(language = language))
        db = store
        compose.runOnUiThread { vm = StudyViewModel(app, db, settings) }
        show()
        compose.waitUntil(90_000) { !state.loading }
    }

    @Test fun theProfileIsSavedAsItIsEditedWithoutAButton() {
        open(ready())
        described("Settings").performClick()
        tap("45")
        assertEquals(45, state.profile.dailyMinutes)
        field("Goal").performScrollTo().performTextInput("1500")
        // Leaving with the field still focused must not lose it.
        closeSettings()
        saved()
        assertEquals("1500", state.profile.target)
        assertEquals("One edit never carries an old value of another", 45, state.profile.dailyMinutes)
        described("Settings").performClick()
        text("1500").assertExists()
        // The profile follows the mode, and the text of one never lands in the other.
        field("Known result (optional)").performScrollTo().performTextInput("1380")
        closeSettings()
        saved()
        assertEquals("1380", state.profiles.getValue(Exam.SAT).knownResult)
        assertEquals("", state.profiles.getValue(Exam.IELTS).knownResult)
    }

    @Test fun theExamDateFollowsTheAppLanguageAndCannotBeInThePast() {
        open(ready(language = Language.RU), clock = clock)
        described("Настройки").performClick()
        tap("Дата экзамена", scroll = true)
        text("Отмена").assertIsDisplayed()
        compose.onNodeWithText("Выбрать").assertIsNotEnabled()
        compose.onAllNodes(hasContentDescription("month", substring = true, ignoreCase = true)).assertCountEquals(0)
        compose.onNode(hasText(", 9 марта 2027", substring = true)).assertIsNotEnabled()
        compose.onNode(hasText(", 20 марта 2027", substring = true)).performScrollTo().performClick()
        compose.onNodeWithText("Выбрать").assertIsEnabled().performClick()
        compose.waitForIdle()
        saved()
        assertEquals(today.plusDays(10).toEpochDay(), state.profile.examDateEpochDay)
        tap("Сбросить", scroll = true)
        saved()
        assertNull(state.profile.examDateEpochDay)
    }

    @Test fun firstRunOffersABackupAndLetsTheExamDateWait() {
        open(Settings(reduceMotion = true))
        tap("English")
        described("Back").performClick()
        text("I have a backup file").performScrollTo().assertIsDisplayed().assertIsEnabled()
        tap("English", scroll = true)
        tap("SAT")
        tap("30 min")
        text("When is your exam?").assertIsDisplayed()
        tap("I don't know yet")
        tap("Look around first", scroll = true)
        saved()
        assertTrue(state.settings.onboarded)
        assertEquals(30, state.profile.dailyMinutes)
        assertNull(state.profile.examDateEpochDay)
    }

    @Test fun thePassphraseDialogExplainsItsButtonAndOutlivesARotation() {
        open(ready())
        compose.runOnUiThread { vm.backups.askExport() }
        text("More characters needed: 10").assertIsDisplayed()
        compose.onNodeWithText("Choose where to save").assertIsNotEnabled()
        field("Passphrase").performTextInput("long enough")
        text("Repeat the passphrase").assertIsDisplayed()
        field("Repeat passphrase").performTextInput("long enougj")
        text("The passphrases do not match").assertIsDisplayed()
        field("Repeat passphrase").performTextReplacement("long enough")
        compose.onNodeWithText("Choose where to save").assertIsEnabled()
        tap("Show")
        text("Hide").assertIsDisplayed()
        show()
        text("Choose where to save").assertIsDisplayed()
        assertEquals(BackupPrompt.NewPassphrase, vm.backups.prompt.value)
        tap("Cancel")
        assertNull(vm.backups.prompt.value)
    }

    @Test fun todayRemindsOfACopyOnceAndQuietly() {
        open(ready(), clock = clock) { store ->
            repeat(20) { index ->
                val attempt = Attempt("a$index", "sat-algebra-p1", 1, Exam.SAT, "sat_algebra", "2", true, Instant.parse("2027-02-01T09:00:00Z").toEpochMilli() + index,
                    localDateEpochDay = LocalDate.of(2027, 2, 1).toEpochDay(), workId = "w$index")
                store.dao().put(StoredRecord("attempt:${attempt.id}", "attempt", "SAT", storageJson.encodeToString(attempt)))
            }
        }
        text("Your progress is only on this device.").performScrollTo().assertIsDisplayed()
        tap("Export a copy", scroll = true)
        text("Encrypt your data").assertIsDisplayed()
        tap("Cancel")
        tap("Not now", scroll = true)
        absent("Your progress is only on this device.")
        saved()
        assertEquals(clock.millis(), settings.flow.value.exportHintClosedAt)
    }

    @Test fun aStoreThatCannotBeOpenedSaysWhyAndCanBeTriedAgain() {
        val app = compose.activity.application
        val full = AtomicBoolean(true)
        val store = Room.inMemoryDatabaseBuilder(app, StudyDatabase::class.java).openHelperFactory { configuration ->
            val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
            object : SupportSQLiteOpenHelper by helper {
                override val writableDatabase get() = if (full.get()) throw SQLiteFullException("database or disk is full") else helper.writableDatabase
                override val readableDatabase get() = if (full.get()) throw SQLiteFullException("database or disk is full") else helper.readableDatabase
            }
        }.build()
        start(app, store, Language.RU)
        text("Данные не открылись").assertIsDisplayed()
        compose.onNodeWithText("На устройстве закончилось место", substring = true).assertIsDisplayed()
        absent("database or disk is full")
        tap("Подробнее", scroll = true)
        text("database or disk is full").assertExists()
        text("Экспорт в зашифрованный файл").assertExists().assertIsEnabled()
        text("Восстановить").assertExists().assertIsEnabled()
        full.set(false)
        tap("Попробовать снова", scroll = true)
        compose.waitUntil(90_000) { !state.loading }
        assertNull(state.loadTrouble)
        assertNotNull(state.pack)
        described("Настройки").assertIsDisplayed()
    }

    @Test fun aReplacedDatabaseIsExplainedOnceWithAWayToRestore() {
        val app = IsolatedApplication(compose.activity.application)
        try {
            val damaged = DamagedDatabase.of(app)
            damaged.keep(File(app.noBackupFilesDir, "stylishsat.db").apply { writeText("not a database") }, now = 1)
            start(app, Room.inMemoryDatabaseBuilder(app, StudyDatabase::class.java).build(), Language.EN)
            text("Your study data was damaged").assertIsDisplayed()
            text("Restore").assertIsEnabled()
            tap("Not now")
            absent("Your study data was damaged")
            compose.waitUntil(30_000) { !damaged.found }
            assertEquals("not a database", app.noBackupFilesDir.walk().single { it.name == "stylishsat.db" }.readText())
        } finally { app.delete() }
    }

    @Test fun aboutLinksAndEveryLicenceAreThereInEveryMode() {
        open(ready(Exam.FREE_ROAM))
        described("Settings").performClick()
        listOf("Latest version ↗", "What's new ↗", "Report a problem ↗").forEach { text(it).performScrollTo().assertIsDisplayed() }
        tap("Licenses & content provenance", scroll = true)
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Libraries in this app", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val shown = compose.onNode(hasText("Libraries in this app", substring = true)).fetchSemanticsNode().config.toString()
        listOf("StylishSAT contributors", "Apache License", "ggml", "StylishSAT original draft content").forEach { assertTrue(it, shown.contains(it)) }
        tap("Close")
    }
}
