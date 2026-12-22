package com.tomilov.stylishsat.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tomilov.stylishsat.BackupProblem
import com.tomilov.stylishsat.BackupStatus
import com.tomilov.stylishsat.CourseProgress
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch

/** Export and restore through a document provider that can be slow, full or gone. */
@RunWith(AndroidJUnit4::class)
class BackupDeviceTest {
    private suspend fun IsolatedStudy.saving() = withTimeout(120_000) {
        vm.backups.backup.first { it is BackupStatus.Working && it.stage == ExportStage.SAVE }
    }

    @Test fun answersAreSavedWhileASlowDocumentIsStillBeingWritten(): Unit = runBlocking {
        val study = IsolatedStudy()
        val documents = study.app.documents
        try {
            study.start()
            study.edit { startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true); draft("before the export") }
            documents.hold = CountDownLatch(1)
            study.now { backups.exportBackup(documents.create("slow"), IsolatedStudy.PASSPHRASE.toCharArray()) }
            study.saving()
            study.edit { draft("written meanwhile") }
            assertTrue(study.status is BackupStatus.Working)
            assertTrue(study.db.dao().records().single { it.kind == "session" }.payload.contains("written meanwhile"))
            assertNull("Not until the file is checked", study.state.settings.lastExportAt)
            documents.hold!!.countDown()
            val exported = study.finished() as BackupStatus.Exported
            assertTrue(exported.checked)
            assertEquals(0, exported.answers)
            assertNotNull(study.state.settings.lastExportAt)
            assertTrue(study.app.noBackupFilesDir.list().orEmpty().none { it.startsWith("export-") })
        } finally { study.close() }
    }

    @Test fun cancellingRemovesOnlyADocumentThatWasEmpty(): Unit = runBlocking {
        val study = IsolatedStudy()
        val documents = study.app.documents
        try {
            study.start()
            for (earlier in listOf(ByteArray(0), byteArrayOf(1, 2, 3))) {
                documents.hold = CountDownLatch(1)
                study.now { backups.exportBackup(documents.create("chosen", earlier), IsolatedStudy.PASSPHRASE.toCharArray()) }
                study.saving()
                study.now { backups.cancelExport() }
                documents.hold!!.countDown()
                assertEquals(BackupStatus.Cancelled(fileTouched = earlier.isNotEmpty()), study.finished())
                assertEquals(earlier.isNotEmpty(), documents.file("chosen").exists())
                assertNull(study.state.settings.lastExportAt)
            }
        } finally { study.close() }
    }

    @Test fun anEarlierBackupSurvivesAnExportThatCannotBeSaved(): Unit = runBlocking {
        val study = IsolatedStudy()
        val documents = study.app.documents
        try {
            study.start()
            val earlier = study.copy()
            val before = study.state.settings.lastExportAt
            documents.refuseWriting = true
            val chosen = documents.create("chosen", earlier)
            val failed = study.export(chosen) as BackupStatus.Failed
            assertEquals(BackupProblem.CANNOT_OPEN, failed.problem)
            assertArrayEquals(earlier, documents.file("chosen").readBytes())
            assertEquals(before, study.state.settings.lastExportAt)
        } finally { study.close() }
    }

    @Test fun theDocumentOfALostPassphraseGoesOnlyIfItIsEmpty(): Unit = runBlocking {
        val study = IsolatedStudy()
        val documents = study.app.documents
        try {
            study.start()
            documents.create("other", byteArrayOf(7))
            study.now { backups.documentPicked(documents.uri("other")); backups.documentPicked(documents.create("new")) }
            assertEquals(BackupStatus.Failed(BackupProblem.PASSPHRASE_LOST), study.status)
            withTimeout(10_000) { while (documents.file("new").exists()) kotlinx.coroutines.delay(20) }
            assertArrayEquals(byteArrayOf(7), documents.file("other").readBytes())
            // With the passphrase still held, the same call exports, whichever screen the picker returned to.
            study.now { backups.holdPassphrase(IsolatedStudy.PASSPHRASE.toCharArray()); backups.documentPicked(documents.create("new")) }
            assertTrue(study.finished() is BackupStatus.Exported)
        } finally { study.close() }
    }

    @Test fun workFilesOfAnInterruptedRunAreClearedAtTheNextStart(): Unit = runBlocking {
        val study = IsolatedStudy()
        val folder = study.app.noBackupFilesDir
        try {
            File(folder, "restore-1").mkdirs(); File(folder, "restore-1/take.wav").writeText("copy")
            File(folder, "export-2").writeText("half")
            File(folder, "recordings").mkdirs(); File(folder, "recordings/take.wav").writeText("mine")
            study.start()
            assertFalse(File(folder, "restore-1").exists() || File(folder, "export-2").exists())
            assertEquals("mine", File(folder, "recordings/take.wav").readText())
        } finally { study.close() }
    }

    @Test fun aNewPhoneWithOneOpenedQuestionStillGetsTheCourseDateAndGoal(): Unit = runBlocking {
        val source = IsolatedStudy(); val target = IsolatedStudy(start = "2026-12-02T12:00:00Z")
        try {
            source.start()
            val exam = java.time.LocalDate.of(2027, 5, 8).toEpochDay()
            source.edit { saveProfile(state.value.profile.copy(target = "1500", examDateEpochDay = exam)); makePlan() }
            val plan = source.state.dailyPlans.getValue(Exam.SAT)
            source.db.dao().put(StoredRecord("course_progress:SAT", "course_progress", "SAT", storageJson.encodeToString(CourseProgress(Exam.SAT, plan.id, listOf(1, 2)))))
            source.start()
            target.start()
            target.edit { startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true); draft("typed on the new phone") }
            assertTrue(target.restore(source.copy()) is BackupStatus.Restored)
            assertEquals("1500", target.state.profile.target)
            assertEquals(exam, target.state.profile.examDateEpochDay)
            assertEquals(listOf(1, 2), target.state.courseProgress[Exam.SAT]?.completedDays)
            assertEquals(target.state.courseProgress[Exam.SAT]?.planId, target.state.dailyPlans[Exam.SAT]?.id)
            assertEquals("typed on the new phone", target.state.session?.draft)
        } finally { source.close(); target.close() }
    }

    @Test fun theLaterVersionOfAnEssayWinsWhicheverPhoneItIsOn(): Unit = runBlocking {
        val source = IsolatedStudy(MemorySettings(Settings(Exam.IELTS, Language.EN, onboarded = true)))
        val target = IsolatedStudy(MemorySettings(Settings(Exam.IELTS, Language.EN, onboarded = true)), start = "2026-12-02T12:00:00Z")
        fun IsolatedStudy.essay() = state.drafts.values.single { it.supersededByWorkId == null }
        suspend fun IsolatedStudy.rewrite(text: String) {
            edit { assertTrue(resumeDraft(essay().key)) }
            edit { draft(text); finishForNow() }
        }
        try {
            source.start(); target.start()
            source.edit { startFocus(ExamFocus.ESSAY); lessonSeen(); draft("First version"); finishForNow() }
            target.restore(source.copy())
            assertEquals("First version", target.essay().text)
            source.rewrite("Second version, on the old phone")
            val second = source.copy()
            val updated = target.restore(second) as BackupStatus.Restored
            assertTrue(updated.updated > 0)
            assertEquals("Second version, on the old phone", target.essay().text)
            target.rewrite("Third version, on the new phone")
            val kept = target.restore(second) as BackupStatus.Restored
            assertTrue(kept.keptLocal > 0)
            assertEquals("Third version, on the new phone", target.essay().text)
        } finally { source.close(); target.close() }
    }

    @Test fun restoringOnTheFirstPageOpensTheModePractisedLast(): Unit = runBlocking {
        val source = IsolatedStudy(MemorySettings(Settings(Exam.IELTS, Language.EN, onboarded = true)))
        val target = IsolatedStudy(MemorySettings(Settings(Exam.SAT, Language.RU, onboarded = false)))
        try {
            source.start(); target.start()
            source.edit { startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true); submit(skip = true); finishForNow() }
            assertEquals(1, source.state.attempts.size)
            assertTrue(target.restore(source.copy()) is BackupStatus.Restored)
            assertTrue(target.state.settings.onboarded)
            assertEquals(Exam.IELTS, target.state.exam)
            assertEquals(Language.RU, target.state.language)
            assertEquals(source.state.attempts, target.state.attempts)
            assertTrue(target.state.notice!!.text.startsWith("Добавлено из копии"))
        } finally { source.close(); target.close() }
    }
}
