package com.tomilov.stylishsat.data

import android.app.Application
import android.database.sqlite.SQLiteFullException
import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteStatement
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.StudyDraft
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** Characterization only: real isolated Room transactions, unchanged production write queue. */
@RunWith(AndroidJUnit4::class)
class PersistenceFailureDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val application get() = instrumentation.targetContext.applicationContext as Application
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private class MemorySettings : SettingsStore {
        override val flow = MutableStateFlow(Settings(Exam.IELTS, Language.EN))
        override suspend fun exam(value: Exam) { flow.value = flow.value.copy(exam = value) }
        override suspend fun language(value: Language) { flow.value = flow.value.copy(language = value) }
    }

    /** Throw at the SQLite write boundary without filling a disk or changing app records. */
    private class Faults : SupportSQLiteOpenHelper.Factory {
        @Volatile var failingKind: String? = null
        val failures = AtomicInteger()
        val encodings = AtomicInteger()
        val committedTransactions = AtomicInteger()
        val transactionMicros = Collections.synchronizedList(mutableListOf<Long>())
        val writes = Collections.synchronizedList(mutableListOf<StoredRecord>())
        private class Transaction(var successful: Boolean = false, var wrote: Boolean = false, var childFailed: Boolean = false,
            val startedNanos: Long = System.nanoTime())
        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
            val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
            fun wrap(database: SupportSQLiteDatabase): SupportSQLiteDatabase = object : SupportSQLiteDatabase by database {
                private val transactions = ThreadLocal.withInitial { java.util.ArrayDeque<Transaction>() }
                override fun beginTransaction() { database.beginTransaction(); checkNotNull(transactions.get()).addLast(Transaction()) }
                override fun beginTransactionNonExclusive() { database.beginTransactionNonExclusive(); checkNotNull(transactions.get()).addLast(Transaction()) }
                override fun setTransactionSuccessful() { database.setTransactionSuccessful(); checkNotNull(transactions.get()).last.successful = true }
                override fun endTransaction() {
                    database.endTransaction()
                    val stack = checkNotNull(transactions.get())
                    val finished = stack.removeLast()
                    val committed = finished.successful && !finished.childFailed
                    if (stack.isEmpty()) {
                        if (committed && finished.wrote) {
                            committedTransactions.incrementAndGet()
                            transactionMicros += (System.nanoTime() - finished.startedNanos) / 1_000
                        }
                        transactions.remove()
                    } else {
                        stack.last.wrote = stack.last.wrote || finished.wrote
                        stack.last.childFailed = stack.last.childFailed || !committed
                    }
                }
                override fun compileStatement(sql: String): SupportSQLiteStatement {
                    val statement = database.compileStatement(sql)
                    if (!sql.startsWith("INSERT OR REPLACE INTO `records`")) return statement
                    return object : SupportSQLiteStatement by statement {
                        val fields = mutableMapOf<Int, String>()
                        override fun bindString(index: Int, value: String) {
                            fields[index] = value
                            if (index == 4) encodings.incrementAndGet()
                            statement.bindString(index, value)
                        }
                        private fun before() {
                            if (fields[2] == failingKind) {
                                failures.incrementAndGet()
                                throw SQLiteFullException("injected storage failure")
                            }
                        }
                        private fun after() {
                            checkNotNull(transactions.get()).last.wrote = true
                            writes += StoredRecord(fields.getValue(1), fields.getValue(2), fields.getValue(3), fields.getValue(4))
                        }
                        override fun execute() { before(); statement.execute(); after() }
                        override fun executeInsert(): Long { before(); return statement.executeInsert().also { after() } }
                        override fun executeUpdateDelete(): Int { before(); return statement.executeUpdateDelete().also { after() } }
                    }
                }
            }
            // Room keeps the returned connection; cache wrappers to retain transaction accounting.
            val databases = java.util.IdentityHashMap<SupportSQLiteDatabase, SupportSQLiteDatabase>()
            fun wrapped(database: SupportSQLiteDatabase) = synchronized(databases) { databases.getOrPut(database) { wrap(database) } }
            return object : SupportSQLiteOpenHelper by helper {
                override val writableDatabase get() = wrapped(helper.writableDatabase)
                override val readableDatabase get() = wrapped(helper.readableDatabase)
            }
        }
        fun resetCounts() { failures.set(0); encodings.set(0); committedTransactions.set(0); transactionMicros.clear(); writes.clear() }
    }

    private inner class Fixture(val faults: Faults = Faults()) {
        private val databaseName = "persistence-fault-${java.util.UUID.randomUUID()}.db"
        val db = Room.databaseBuilder(application, StudyDatabase::class.java, databaseName).openHelperFactory(faults).build()
        val settings = MemorySettings()
        lateinit var vm: StudyViewModel
        lateinit var pack: ContentPack
        suspend fun prepare(start: Boolean = true) {
            val info = bundledPackInfo(application)
            val skill = Skill("writing", Exam.IELTS, LocalizedText("Writing", "Письмо"), "Writing")
            pack = ContentPack(id = info.contentId, version = info.contentVersion + 1,
                title = LocalizedText("Fault fixture", "Тест ошибок"), skills = listOf(skill),
                lessons = listOf(Lesson("rule", skill.id, skill.title, skill.title, skill.title)),
                exercises = listOf(Exercise("write", exam = Exam.IELTS, skillId = skill.id,
                    split = ContentSplit.PRACTICE, familyId = "write", type = ExerciseType.WRITING,
                    prompt = "Explain your proposal.", expectedSeconds = 600, author = "Isolated test",
                    criteria = listOf(LocalizedText("Reasons", "Причины")))))
            ContentRepository(application, db).importPack(ContentPackCodec.encode(pack))
            if (start) launch()
        }
        suspend fun launch() { main { vm = StudyViewModel(application, db, settings) }; drained() }
        suspend fun openSession() {
            main { vm.startSession(ContentSplit.PRACTICE, "writing"); vm.lessonSeen(); vm.draft("durable baseline") }
            drained()
            faults.resetCounts()
        }
        suspend fun drained() { withTimeout(15_000) { vm.state.first { !it.loading && it.pendingWrites == 0 } } }
        suspend fun failed() {
            withTimeout(5_000) { vm.state.first { it.error?.contains("injected storage failure") == true } }
            assertTrue(faults.failures.get() > 0)
            assertTrue(vm.state.value.pendingWrites > 0)
        }
        suspend fun stop() {
            if (::vm.isInitialized) withTimeout(15_000) { vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        suspend fun close() { withContext(NonCancellable) { stop(); db.close(); application.deleteDatabase(databaseName) } }
        suspend fun records() = db.dao().records().associateBy { it.key }
    }

    @Test fun diskFailureAccumulatesSnapshotsThenRecoversWithoutOverwritingNewerInput(): Unit = runBlocking {
        val f = Fixture()
        try {
            f.prepare(); f.openSession()
            val saved = f.records()
            val heapBefore = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
            f.faults.failingKind = "session"
            main { f.vm.draft("blocked first edit") }
            f.failed()
            main {
                repeat(100) { f.vm.draft("input $it") }
                repeat(20) { f.vm.tick() }
                f.vm.applyTranscript("latest revision")
                f.vm.attachRecording("/fixture/first.wav")
                f.vm.attachRecording("/fixture/second.wav")
            }
            val latest = f.vm.state.value.session!!
            val pending = f.vm.state.value.pendingWrites
            val heapAfter = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
            assertEquals(124, pending)
            assertEquals("latest revision", latest.draft)
            assertEquals(1, latest.draftRevision)
            assertEquals(saved, f.records())
            val recoveryStarted = SystemClock.elapsedRealtime()
            f.faults.failingKind = null
            f.drained()
            val recoveryMs = SystemClock.elapsedRealtime() - recoveryStarted
            assertEquals(latest, f.vm.state.value.session)
            assertEquals(latest, storageJson.decodeFromString<StudySession>(f.records().getValue("session:IELTS").payload))
            val draft = storageJson.decodeFromString<StudyDraft>(f.records().values.single { it.kind == "draft" }.payload)
            assertEquals(latest.draft, draft.text)
            assertEquals(listOf("/fixture/first.wav", "/fixture/second.wav"), draft.recordingPaths)
            assertEquals(124, f.faults.writes.count { it.kind == "session" })
            assertEquals(124, f.faults.writes.count { it.kind == "draft" })
            assertEquals(124, f.faults.committedTransactions.get())
            val transactionMicros = f.faults.transactionMicros.sorted()
            instrumentation.sendStatus(2, Bundle().apply { putString("stream",
                "\nB5_CHARACTERIZATION pending=$pending sqlitePayloadEncodings=${f.faults.encodings.get()} " +
                    "committedTransactions=${f.faults.committedTransactions.get()} recoveryMs=$recoveryMs " +
                    "transactionP50Micros=${transactionMicros[transactionMicros.size / 2]} " +
                    "transactionP95Micros=${transactionMicros[(transactionMicros.size - 1) * 95 / 100]} " +
                    "heapDeltaBytes=${heapAfter - heapBefore} (single synthetic emulator run; heap includes GC/noise)\n") })
        } finally { f.close() }
    }

    @Test fun submitRollbackKeepsCompletionBehindTheAttemptBarrier(): Unit = runBlocking {
        val f = Fixture()
        try {
            f.prepare(); f.openSession()
            main { f.vm.attachRecording("/fixture/take-1.wav"); f.vm.attachRecording("/fixture/take-2.wav") }
            f.drained(); f.faults.resetCounts()
            val saved = f.records()
            f.faults.failingKind = "draft"
            main { f.vm.submit() }
            f.failed()
            val attempt = f.vm.state.value.attempts.single()
            main { f.vm.next() }
            assertTrue(f.vm.state.value.session!!.finished)
            assertEquals(2, f.vm.state.value.pendingWrites)
            assertEquals(saved, f.records()) // Attempt insertion rolled back with the failed draft.
            f.faults.failingKind = null
            f.drained()
            val records = f.records().values
            assertEquals(attempt, storageJson.decodeFromString<Attempt>(records.single { it.kind == "attempt" }.payload))
            val draft = storageJson.decodeFromString<StudyDraft>(records.single { it.kind == "draft" }.payload)
            assertTrue(draft.submitted)
            assertEquals(listOf("/fixture/take-1.wav", "/fixture/take-2.wav"), draft.recordingPaths)
            val sessions = f.faults.writes.filter { it.kind == "session" }.map { storageJson.decodeFromString<StudySession>(it.payload) }
            assertEquals(listOf(false, true), sessions.map { it.finished })
            assertTrue(sessions.all { it.result != null && it.exercises == listOf(f.pack.exercises.single()) })
            assertTrue(storageJson.decodeFromString<StudySession>(records.single { it.kind == "session" }.payload).finished)
        } finally { f.close() }
    }

    @Test fun completionFailureRollsBackTheSessionAndPlanTogether(): Unit = runBlocking {
        val f = Fixture()
        try {
            f.prepare(); f.openSession()
            val saved = f.records()
            f.faults.failingKind = "profile"
            main { assertTrue(f.vm.finishForNow()) }
            f.failed()
            assertEquals(saved, f.records())
            assertTrue(f.vm.state.value.session!!.finished)
            assertTrue(f.vm.state.value.attempts.isEmpty())
            f.faults.failingKind = null
            f.drained()
            val records = f.records().values
            assertTrue(storageJson.decodeFromString<StudySession>(records.single { it.kind == "session" }.payload).finished)
            assertTrue(records.any { it.kind == "plan" })
            assertTrue(records.any { it.kind == "profile" })
            assertFalse(records.any { it.kind == "attempt" })
        } finally { f.close() }
    }

    @Test fun resumeRetryPreservesLegacyAliasAudioAndExactExerciseVersion(): Unit = runBlocking {
        val f = Fixture()
        try {
            f.prepare(start = false)
            val original = f.pack.exercises.single()
            val legacy = StudyDraft(Exam.IELTS, original.id, original.version, "legacy response",
                recordingPath = "/fixture/legacy.wav", recordingPaths = listOf("/fixture/legacy.wav"))
            val separate = legacy.copy(workId = "separate", text = "separate response", updatedAt = 1)
            listOf(legacy, separate).forEach { f.db.dao().put(StoredRecord("draft:${it.key}", "draft", "IELTS", storageJson.encodeToString(it))) }
            ContentRepository(application, f.db).importPack(ContentPackCodec.encode(f.pack.copy(version = f.pack.version + 1,
                exercises = listOf(original.copy(version = 2, prompt = "Updated prompt")))))
            f.launch()
            val saved = f.records()
            f.faults.failingKind = "session"
            main { assertTrue(f.vm.resumeDraft(legacy.key)) }
            f.failed()
            assertTrue(f.vm.state.value.loading)
            assertNull(f.vm.state.value.session)
            assertEquals(saved, f.records())
            main { f.vm.selectExam(Exam.SAT) }
            assertEquals(Exam.IELTS, f.vm.state.value.exam)
            f.faults.failingKind = null
            f.drained()
            val resumed = f.vm.state.value.session!!
            assertEquals(original, resumed.exercise)
            assertEquals(legacy.text, resumed.draft)
            assertEquals(legacy.recordingPaths, resumed.recordingPaths)
            main { f.vm.draft("edit after durable resume") }
            f.drained()
            val drafts = f.records().values.filter { it.kind == "draft" }.map { storageJson.decodeFromString<StudyDraft>(it.payload) }.associateBy { it.key }
            assertEquals(legacy.copy(supersededByWorkId = resumed.workId), drafts[legacy.key])
            assertEquals(separate, drafts[separate.key])
            assertEquals("edit after durable resume", drafts.values.single { it.workId == resumed.workId }.text)
        } finally { f.close() }
    }

    @Test fun cancellingDuringDiskRetryDoesNotCommitPendingEditsAfterScopeEnds(): Unit = runBlocking {
        val f = Fixture()
        try {
            f.prepare(); f.openSession()
            val saved = f.records()
            f.faults.failingKind = "session"
            main { f.vm.draft("not durable") }
            f.failed()
            main { f.vm.draft("newer pending edit") }
            assertEquals(2, f.vm.state.value.pendingWrites)
            f.stop()
            f.faults.failingKind = null
            delay(1_100) // Beyond the first scheduled retry; cancellation must prevent it.
            assertEquals(saved, f.records())
            f.launch()
            assertEquals("durable baseline", f.vm.state.value.session!!.draft)
        } finally { f.close() }
    }

    @Test fun editorBurstQueuesOnlyItsLatestStateBehindFailureAndNeverCrossesSubmission(): Unit = runBlocking {
        val f = Fixture()
        try {
            f.prepare()
            f.openSession()
            val before = f.records()
            val step = f.vm.state.value.session!!.stepKey
            f.faults.failingKind = "session"
            main { f.vm.draft("in flight", step, 0) }
            f.failed()
            main {
                repeat(200) { f.vm.draft("revision $it", step, 0) }
                repeat(20) { f.vm.tick(step) }
            }
            assertEquals(2, f.vm.state.value.pendingWrites)
            assertEquals(before, f.records())
            main { f.vm.submit(expectedStep = step); f.vm.next() }
            assertEquals(4, f.vm.state.value.pendingWrites)
            f.faults.failingKind = null
            f.drained()
            val records = f.records().values
            val attempt = storageJson.decodeFromString<Attempt>(records.single { it.kind == "attempt" }.payload)
            assertEquals("revision 199", attempt.answer)
            assertEquals(20, attempt.elapsedSeconds)
            assertTrue(storageJson.decodeFromString<StudySession>(records.single { it.kind == "session" }.payload).finished)
            assertNull(f.vm.state.value.error)
        } finally { f.close() }
    }

    @Test fun permanentSerializationFailureBlocksLaterWritesUntilCancellation(): Unit = runBlocking {
        val f = Fixture()
        try {
            f.prepare(); f.openSession()
            val saved = f.records()
            val calls = AtomicInteger()
            // Inject a real deterministic JSON encoding failure at the existing executor boundary.
            val failingWrite: suspend () -> Unit = { calls.incrementAndGet(); storageJson.encodeToString(Double.NaN) }
            main {
                f.vm.writer.enqueue(save = failingWrite)
                f.vm.draft("queued behind permanent error")
                f.vm.submit()
                f.vm.next()
            }
            withTimeout(5_000) { while (calls.get() < 2) delay(25) }
            assertTrue(f.vm.state.value.error.orEmpty().contains("NaN"))
            assertEquals(4, f.vm.state.value.pendingWrites)
            assertEquals("queued behind permanent error", f.vm.state.value.session!!.draft)
            assertTrue(f.vm.state.value.session!!.finished)
            assertEquals(1, f.vm.state.value.attempts.size)
            assertEquals(saved, f.records())
            f.stop()
            val stoppedAt = calls.get()
            delay(1_100)
            assertEquals(stoppedAt, calls.get())
            assertEquals(saved, f.records())
        } finally { f.close() }
    }
}
