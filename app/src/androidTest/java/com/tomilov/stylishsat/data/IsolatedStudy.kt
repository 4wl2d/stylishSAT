package com.tomilov.stylishsat.data

import android.app.Application
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.BackupStatus
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.Exam
import com.tomilov.stylishsat.domain.Language
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileNotFoundException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** The installed code and assets over a private folder and documents of their own, so no installed data is read or changed. */
class IsolatedApplication(base: Context) : Application() {
    private val folder = File(base.cacheDir, "isolated-${UUID.randomUUID()}")
    private val privateFiles = File(folder, "no-backup").apply { mkdirs() }
    val documents = TestDocuments(File(folder, "documents").apply { mkdirs() })
    private val resolver = ContentResolver.wrap(documents)

    init { attachBaseContext(base) }
    override fun getNoBackupFilesDir(): File = privateFiles
    override fun getContentResolver(): ContentResolver = resolver
    fun delete() { documents.settle(); folder.deleteRecursively() }
}

/** Documents that can be slow or refuse to be written, as a full or distant drive would. */
class TestDocuments(private val folder: File) : ContentProvider() {
    @Volatile var refuseWriting = false
    /** While set, nothing that is written leaves the pipe, so a writer stops as soon as it is full. */
    @Volatile var hold: CountDownLatch? = null
    @Volatile private var receiving: Thread? = null

    fun uri(name: String): Uri = Uri.parse("content://isolated/$name")
    fun file(name: String) = File(folder, name)
    /** What the system picker leaves for a new name. */
    fun create(name: String, content: ByteArray = ByteArray(0)): Uri { file(name).writeBytes(content); return uri(name) }

    /** Lets the last document take in what was sent to it. Its folder must outlive that thread. */
    fun settle() { receiving?.join() }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = file(uri.lastPathSegment!!)
        if (!file.isFile) throw FileNotFoundException(uri.toString())
        receiving?.join()
        if ('w' !in mode) return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        if (refuseWriting) throw FileNotFoundException("Read only")
        val (read, write) = ParcelFileDescriptor.createPipe()
        receiving = thread {
            hold?.await()
            ParcelFileDescriptor.AutoCloseInputStream(read).use { input -> file.outputStream().use(input::copyTo) }
        }
        return write
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "android:deleteDocument") return null
        @Suppress("DEPRECATION") val uri = extras!!.getParcelable<Uri>("uri")!!
        receiving?.join()
        if (!file(uri.lastPathSegment!!).delete()) throw FileNotFoundException(uri.toString())
        return Bundle()
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/octet-stream"
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, arguments: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, arguments: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, arguments: Array<String>?) = 0
}

class MemorySettings(initial: Settings) : SettingsStore {
    override val flow = MutableStateFlow(initial)
    override suspend fun exam(value: Exam) { flow.value = flow.value.copy(exam = value) }
    override suspend fun language(value: Language) { flow.value = flow.value.copy(language = value) }
    override suspend fun onboarded(value: Boolean) { flow.value = flow.value.copy(onboarded = value) }
    override suspend fun update(change: (Settings) -> Settings) { flow.value = change(flow.value) }
}

/** Starts on one day and moves a millisecond with every look, so what is saved later is always newer. */
private class TickingClock(start: String) : Clock() {
    private val now = AtomicLong(Instant.parse(start).toEpochMilli())
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(instant(), zone)
    override fun instant(): Instant = Instant.ofEpochMilli(now.incrementAndGet())
}

/** The production view model on a phone of its own. */
class IsolatedStudy(val settings: SettingsStore = MemorySettings(Settings(Exam.SAT, Language.EN, onboarded = true)), start: String = "2026-12-01T12:00:00Z") {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val clock = TickingClock(start)
    val app = IsolatedApplication(instrumentation.targetContext.applicationContext)
    val db = Room.inMemoryDatabaseBuilder(app, StudyDatabase::class.java).build()
    lateinit var vm: StudyViewModel
    val state get() = vm.state.value
    val status get() = vm.backups.backup.value

    suspend fun start() {
        stop()
        instrumentation.runOnMainSync { vm = StudyViewModel(app, db, settings, clock) }
        ready()
    }
    suspend fun ready() { withTimeout(60_000) { vm.state.first { !it.loading && it.pendingWrites == 0 } } }
    suspend fun edit(action: StudyViewModel.() -> Unit) { now(action); ready() }
    fun now(action: StudyViewModel.() -> Unit) = instrumentation.runOnMainSync { vm.action() }
    /** Waits for an export or a restore to end. */
    suspend fun finished(): BackupStatus = withTimeout(120_000) { vm.backups.backup.first { it !is BackupStatus.Working && it != BackupStatus.Idle } }.also { ready() }
    suspend fun export(uri: Uri, passphrase: String = PASSPHRASE): BackupStatus { now { backups.exportBackup(uri, passphrase.toCharArray()) }; return finished() }
    suspend fun restore(content: ByteArray): BackupStatus {
        val uri = app.documents.create("restore-${UUID.randomUUID()}", content)
        now { backups.restoreBackup(uri, PASSPHRASE.toCharArray()) }
        return finished()
    }
    /** Exports to a new document and returns what is in it. */
    suspend fun copy(): ByteArray {
        val name = "copy-${UUID.randomUUID()}"
        val status = export(app.documents.create(name))
        check(status is BackupStatus.Exported) { "$status" }
        return app.documents.file(name).readBytes()
    }

    private suspend fun stop() { if (::vm.isInitialized) vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
    suspend fun close() = withContext(NonCancellable) { app.documents.hold?.countDown(); stop(); db.close(); app.delete() }

    companion object { const val PASSPHRASE = "test-only passphrase" }
}
