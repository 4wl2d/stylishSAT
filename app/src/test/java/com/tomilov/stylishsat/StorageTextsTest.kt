package com.tomilov.stylishsat

import com.tomilov.stylishsat.data.ExportStage
import com.tomilov.stylishsat.data.ImportException
import com.tomilov.stylishsat.domain.Language
import java.io.FileNotFoundException
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class StorageTextsTest {
    private val cyrillic = Regex("[а-яёА-ЯЁ]")

    private fun bothLanguages(name: String, text: (Language) -> String) {
        val en = text(Language.EN); val ru = text(Language.RU)
        assertTrue(name, en.isNotBlank() && !cyrillic.containsMatchIn(en))
        assertTrue(name, cyrillic.containsMatchIn(ru))
        listOf(en, ru).forEach { assertTrue("$name: $it", it.last() in ".%…" && "  " !in it && 0xB7.toChar() !in it) }
    }

    @Test fun everyReasonAndResultIsExplainedInBothLanguages() {
        ImportException.Reason.entries.forEach { bothLanguages(it.name) { l -> it.text(l) } }
        BackupProblem.entries.forEach { bothLanguages(it.name) { l -> it.text(l) } }
        StorageTrouble.Kind.entries.forEach { kind ->
            bothLanguages(kind.name) { StorageTrouble(kind, "raw").opening(it) }
            bothLanguages(kind.name) { StorageTrouble(kind, "raw").saving(it) }
        }
        val statuses = ExportStage.entries.map { BackupStatus.Working(true, it, 40) } + listOf(BackupStatus.Working(false),
            BackupStatus.Exported(12, 3), BackupStatus.Exported(1, 1, 2, true), BackupStatus.Cancelled(), BackupStatus.Cancelled(true),
            BackupStatus.Restored(3, 1, 0), BackupStatus.Restored(3, 1, 2, 4, 1, true), BackupStatus.NeedsPackage(9, "0.8.0"), BackupStatus.NeedsPackage(9, ""),
            BackupStatus.Failed(BackupProblem.EXPORT_STOPPED, "raw", true))
        statuses.forEach { status -> bothLanguages("$status") { status.text(it)!! } }
        listOf(1, 2, 5, 21).forEach { bothLanguages("$it") { l -> unreadableText(it, l) } }
        assertNull(BackupStatus.Idle.text(Language.EN))
    }

    @Test fun rawMessagesStayOutOfTheExplanation() {
        val failed = BackupStatus.Failed(BackupProblem.RESTORE_STOPPED, "Use ignoreUnknownKeys = true")
        assertFalse(failed.text(Language.RU)!!.contains("ignoreUnknownKeys"))
        assertEquals(ImportException.Reason.NOT_NEWER.text(Language.RU), importProblem(ImportException(ImportException.Reason.NOT_NEWER, "Package version must increase"), Language.RU))
        // Authors of a package still need to know what the check found, as a separate line.
        val invalid = importProblem(ImportException(ImportException.Reason.INVALID_CONTENT, "Duplicate skill ids"), Language.EN).split("\n\n")
        assertEquals(listOf(ImportException.Reason.INVALID_CONTENT.text(Language.EN), "Technical detail: Duplicate skill ids"), invalid)
        assertEquals(BackupProblem.CANNOT_OPEN.text(Language.EN), importProblem(FileNotFoundException("content://x"), Language.EN))
    }

    @Test fun aBackupFromANewerAppNamesTheVersionsAndTheUsualWayOut() {
        val en = BackupStatus.NeedsPackage(9, "0.8.0").text(Language.EN)!!
        assertTrue(en, "StylishSAT 0.8.0" in en && "v9" in en && "Update this app" in en)
        assertTrue("0.8.0" in BackupStatus.NeedsPackage(9, "0.8.0").text(Language.RU)!!)
    }

    @Test fun aFullDiskIsToldApartFromDamageAndFromEverythingElse() {
        fun kind(error: Throwable, damaged: Boolean = false) = StorageTrouble.of(error, damaged).kind
        assertEquals(StorageTrouble.Kind.FULL, kind(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(StorageTrouble.Kind.FULL, kind(RuntimeException("wrapped", IOException("No space left on device"))))
        assertEquals(StorageTrouble.Kind.OTHER, kind(IllegalStateException("attempt to re-open an already-closed object")))
        assertEquals(StorageTrouble.Kind.DAMAGED, kind(IllegalStateException("attempt to re-open an already-closed object"), damaged = true))
        assertEquals(StorageTrouble.Kind.OTHER, kind(IOException("permission denied"), damaged = true))
    }
}
