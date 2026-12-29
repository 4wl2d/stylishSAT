package com.tomilov.stylishsat.ui.screens

import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.Language
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DataSettingsTest {
    private fun due(today: Long = 1_000, exported: Long? = null, exportedAnswers: Int = 0, answers: Int = 20, first: Long? = 900, closed: Long? = null) =
        shouldSuggestExport(today, exported, exportedAnswers, answers, first, closed)

    @Test fun aCopyIsSuggestedOnlyAfterTwoWeeksAndTwentyNewAnswers() {
        assertTrue(due())
        assertFalse("Too few answers", due(answers = 19))
        assertFalse("Nothing saved", due(answers = 0, first = null))
        assertFalse("Started this week", due(first = 987))
        assertTrue("Two weeks ago", due(first = 986))
        assertFalse("A recent copy", due(exported = 990, exportedAnswers = 0, answers = 400))
        assertFalse("An old copy that still holds nearly everything", due(exported = 950, exportedAnswers = 385, answers = 400))
        assertTrue("An old copy", due(exported = 950, exportedAnswers = 380, answers = 400))
    }

    @Test fun closingTheReminderKeepsItAwayForTwoWeeksEvenIfTheClockMoves() {
        assertFalse(due(closed = 1_000)); assertFalse(due(closed = 987)); assertTrue(due(closed = 986))
        // A clock that was ahead must not silence the reminder until it catches up.
        assertTrue(due(closed = 5_000)); assertTrue(due(exported = 5_000)); assertTrue(due(first = 5_000))
        assertFalse(due(first = 5_000, closed = 1_000))
    }

    @Test fun theLastExportIsNamedWithWhatItMisses() {
        assertEquals("No copy exported yet.", lastExport(Settings(), 40, Language.EN))
        val settings = Settings(lastExportAt = java.time.LocalDate.of(2026, 12, 12).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), lastExportAnswers = 30)
        assertEquals("Last export: Sat 12 Dec 2026. New answers since then: 10.", lastExport(settings, 40, Language.EN))
        assertTrue(lastExport(settings, 40, Language.RU).endsWith("Новых ответов с тех пор: 10."))
        assertTrue("A restored history can be shorter than the export", lastExport(settings, 5, Language.EN).endsWith(": 0."))
    }

    @Test fun thePassphraseDialogSaysWhatIsMissing() {
        assertEquals("More characters needed: 4", passphraseProblem("secret", "", Language.EN))
        assertEquals("Ещё символов: 10", passphraseProblem("", "", Language.RU))
        assertEquals("Repeat the passphrase", passphraseProblem("long enough", "", Language.EN))
        assertEquals("Пароли не совпадают", passphraseProblem("long enough", "long enougj", Language.RU))
        assertNull(passphraseProblem("long enough", "long enough", Language.EN))
        assertNull("Opening a file asks once", passphraseProblem("long enough", null, Language.EN))
    }

    @Test fun everyLicenceOnTheScreenIsInTheApp() {
        val assets = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
        licenceFiles.forEach { assertTrue(it, File(assets, it).readText().isNotBlank()) }
        assertEquals("Every packaged licence is shown", File(assets, "licenses").list()!!.toSet(), licenceFiles.map { it.substringAfter('/') }.toSet())
    }

    @Test fun appDetailsNameTheBuildAndNothingElse() {
        assertEquals("StylishSAT 0.7.0 (700)\nContent: exams v8, Free Roam v3\nAndroid 15 (API 35)\nWindow: 411 × 891 dp, compact",
            appDetails("0.7.0", 700, 8, 3, "15", 35, 411, 891))
        assertTrue(appDetails("0.7.0", 700, null, null, "15", 35, 900, 700).contains("Content: none"))
        assertTrue(appDetails("0.7.0", 700, null, null, "15", 35, 900, 700, fdroid = true).startsWith("StylishSAT 0.7.0 (700), F-Droid\n"))
    }
}
