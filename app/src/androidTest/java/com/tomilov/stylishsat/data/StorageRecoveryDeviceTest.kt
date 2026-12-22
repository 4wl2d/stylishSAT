package com.tomilov.stylishsat.data

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.BackupStatus
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.settingNotSaved
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

/** Damaged files, rows from another version and a full disk must never cost the learner what is still there. */
@RunWith(AndroidJUnit4::class)
class StorageRecoveryDeviceTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun attempt(id: String) = StoredRecord("attempt:$id", "attempt", "SAT",
        storageJson.encodeToString(Attempt(id, "sat-algebra-p1", 1, Exam.SAT, "sat_algebra", "2", true, 1)))

    @Test fun aDamagedDatabaseIsKeptBeforeAnEmptyOneTakesItsPlace(): Unit = runBlocking {
        val name = "damaged-${UUID.randomUUID()}.db"
        val folder = File(context.cacheDir, "kept-${UUID.randomUUID()}").apply { mkdirs() }
        val damaged = DamagedDatabase(folder)
        fun open() = Room.databaseBuilder(context, StudyDatabase::class.java, name).openHelperFactory(DamagedDatabase.keeping(context, damaged)).build()
        var db = open()
        try {
            db.dao().put(attempt("before"))
            assertFalse(damaged.found)
            db.close()
            val file = context.getDatabasePath(name)
            val broken = file.readBytes().also { it.fill(0x5A, 0, 4096) }
            file.writeBytes(broken)
            db = open()
            assertTrue(db.dao().records().isEmpty())
            db.dao().put(attempt("after"))
            assertTrue(damaged.found)
            val copies = folder.walk().filter { it.isFile && it.name == name }.toList()
            assertArrayEquals(broken, copies.single().readBytes())
            damaged.told()
            db.close()
            db = open()
            assertEquals(listOf(attempt("after")), db.dao().records())
            assertFalse("Told once", damaged.found)
        } finally { db.close(); context.deleteDatabase(name); folder.deleteRecursively() }
    }

    @Test fun rowsThatCannotBeReadStayAreCountedOnceAndTravelWithTheBackup(): Unit = runBlocking {
        val source = IsolatedStudy(); val target = IsolatedStudy()
        val broken = listOf(StoredRecord("session:SAT", "session", "SAT", """{"exam":"SAT","fromLater":1}"""), StoredRecord("attempt:x", "attempt", "SAT", "{"))
        try {
            (broken + attempt("good")).forEach { source.db.dao().put(it) }
            source.start()
            assertEquals(listOf("good"), source.state.attempts.map { it.id })
            assertNull(source.state.session)
            assertEquals(2, source.state.unreadable)
            assertTrue(source.state.notice!!.text.contains("2 items could not be read"))
            assertTrue(source.db.dao().records().containsAll(broken))
            // Starting a session writes under the key of an unreadable one, whose copy must already exist.
            source.edit { startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true); draft("new work") }
            assertEquals(broken.toSet(), UnreadableRecords(File(source.app.noBackupFilesDir, "unreadable")).all().toSet())
            source.start()
            assertNull("Told once", source.state.notice)
            assertEquals("new work", source.state.session?.draft)

            val file = source.app.documents.create("copy")
            val exported = source.export(file) as BackupStatus.Exported
            assertEquals(1, exported.answers); assertEquals(2, exported.unreadable)
            target.start()
            val restored = target.restore(source.app.documents.file("copy").readBytes()) as BackupStatus.Restored
            assertEquals(2, restored.unreadable)
            assertEquals("new work", target.state.session?.draft)
            assertEquals(broken.toSet(), UnreadableRecords(File(target.app.noBackupFilesDir, "unreadable")).all().toSet())
        } finally { source.close(); target.close() }
    }

    @Test fun settingsThatCannotBeWrittenDoNotHoldAnswersBack(): Unit = runBlocking {
        val stuck = object : SettingsStore {
            override val flow = kotlinx.coroutines.flow.MutableStateFlow(Settings(Exam.IELTS, Language.EN, onboarded = true))
            override suspend fun exam(value: Exam) = throw IOException("Settings file cannot be replaced")
            override suspend fun language(value: Language) = throw IOException("Settings file cannot be replaced")
        }
        val study = IsolatedStudy(stuck)
        try {
            study.start()
            study.edit { selectExam(Exam.SAT); startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true); draft("kept") }
            assertEquals("The choice lasts until the app closes", Exam.SAT, study.state.exam)
            assertEquals(settingNotSaved(Language.EN), study.state.notice?.text)
            assertNull("Nothing is wrong with the answers", study.state.error)
            val saved = study.db.dao().records().single { it.kind == "session" }
            assertEquals("kept", storageJson.decodeFromString<StudySession>(saved.payload).draft)
        } finally { study.close() }
    }

    @Test fun aLongPackageOfWideCharactersIsReadWhole(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, StudyDatabase::class.java).build()
        try {
            // Four bytes and two UTF-16 units each: the widest slice SQLite can hand to Android at once.
            val wide = String(Character.toChars(0x1D465)).repeat(400_000)
            val pack = StoredPack("wide", 1, "start" + wide + "middle" + wide + "end")
            db.dao().insertPack(pack)
            assertEquals(pack, db.dao().pack("wide", 1))
            assertEquals(listOf(pack), db.dao().packs())
        } finally { db.close() }
    }
}
