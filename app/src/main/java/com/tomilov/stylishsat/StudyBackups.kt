package com.tomilov.stylishsat

import android.annotation.SuppressLint
import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.ContentPack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Encrypted export and restore. An export takes its snapshot after pending edits and then works beside the queue, so new answers
 * are saved while it encrypts. A restore stays in the queue from start to finish.
 */
class StudyBackups internal constructor(
    private val app: Application,
    private val database: StudyDatabase,
    private val writer: StudyWriter,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val state: StateFlow<StudyUiState>,
    private val unreadable: UnreadableRecords,
    private val exported: (BackupStatus.Exported, at: Long, announce: Boolean) -> Unit,
    private val restored: (StudyUiState, BackupStatus.Restored) -> Unit,
    private val reload: suspend (Set<String>, StudyUiState) -> Unit,
) {
    private val mutableBackup = MutableStateFlow<BackupStatus>(BackupStatus.Idle)
    val backup = mutableBackup.asStateFlow()
    private val mutablePrompt = MutableStateFlow<BackupPrompt?>(null)
    /** The question the learner is answering now; it outlives a rotation because it is kept here. */
    val prompt = mutablePrompt.asStateFlow()
    private val recordingsDirectory get() = File(app.noBackupFilesDir, "recordings")
    private val busy get() = mutableBackup.value is BackupStatus.Working
    private var exportJob: Job? = null
    private var announce = false
    private var held: CharArray? = null
    private var holding: Job? = null

    init { scope.coroutineContext.job.invokeOnCompletion { forgetPassphrase() } }

    fun clearBackupStatus() { if (!busy) mutableBackup.value = BackupStatus.Idle }

    /** [announce] is for a page that will not be showing the result itself. */
    fun askExport(announce: Boolean = false) {
        if (busy) return
        this.announce = announce
        clearBackupStatus()
        mutablePrompt.value = BackupPrompt.NewPassphrase
    }
    fun askRestore() { if (!busy) { clearBackupStatus(); mutablePrompt.value = BackupPrompt.PickBackup } }
    fun closePrompt() { mutablePrompt.value = null }
    fun noFileApp() { forgetPassphrase(); mutableBackup.value = BackupStatus.Failed(BackupProblem.NO_FILE_APP) }
    fun backupPicked(uri: Uri?) { if (uri != null && !busy) { clearBackupStatus(); mutablePrompt.value = BackupPrompt.Passphrase(uri) } }

    /** Keeps the passphrase in memory while the system picker is open, and no longer than [HOLD_MILLIS]. */
    fun holdPassphrase(passphrase: CharArray) {
        forgetPassphrase()
        closePrompt()
        held = passphrase
        holding = scope.launch { delay(HOLD_MILLIS); forgetPassphrase() }
    }

    private fun forgetPassphrase() {
        holding?.cancel()
        holding = null
        held?.fill('\u0000')
        held = null
    }

    /** The picker creates its document before it returns. Without a passphrase nothing can go into it, so an empty one is removed. */
    fun documentPicked(uri: Uri?) {
        val passphrase = held?.copyOf()
        forgetPassphrase()
        if (uri == null) { passphrase?.fill('\u0000'); return }
        if (passphrase != null) { exportBackup(uri, passphrase); return }
        if (!busy) mutableBackup.value = BackupStatus.Failed(BackupProblem.PASSPHRASE_LOST)
        scope.launch(Dispatchers.IO) { runCatching { Document(uri).run { if (isEmpty()) delete() } } }
    }

    /** Writes every private record, older content versions and recordings to [uri], encrypted with [passphrase]. */
    fun exportBackup(uri: Uri, passphrase: CharArray) {
        if (busy) { passphrase.fill('\u0000'); return }
        mutableBackup.value = BackupStatus.Working(export = true)
        exportJob = scope.launch {
            try {
                val contents = snapshot()
                withContext(Dispatchers.IO) {
                    val job = coroutineContext.job
                    mutableBackup.value = try {
                        val checked = scratch("export") { file ->
                            BackupExport.run(contents, passphrase, file, Document(uri)) { stage, percent ->
                                job.ensureActive()
                                mutableBackup.value = BackupStatus.Working(export = true, stage, percent)
                            }
                        }
                        BackupStatus.Exported(contents.records.count { it.kind == "attempt" }, contents.recordings.size, contents.unreadable.size, checked)
                            .also { withContext(NonCancellable + Dispatchers.Main.immediate) { exported(it, contents.manifest.createdAtEpochMillis, announce) } }
                    } catch (failure: ExportFailure) {
                        if (failure.stopped) BackupStatus.Cancelled(failure.fileTouched)
                        else BackupStatus.Failed(problem(failure, BackupProblem.EXPORT_STOPPED), failure.message.orEmpty(), failure.fileTouched)
                    }
                }
            } catch (cancelled: CancellationException) {
                // Stopped before the first byte: the document the picker made is still empty.
                if (busy) {
                    mutableBackup.value = BackupStatus.Cancelled()
                    withContext(NonCancellable + Dispatchers.IO) { runCatching { Document(uri).run { if (isEmpty()) delete() } } }
                }
                throw cancelled
            } catch (error: Exception) {
                mutableBackup.value = BackupStatus.Failed(problem(error, BackupProblem.EXPORT_STOPPED), error.message.orEmpty())
            } finally { passphrase.fill('\u0000') }
        }
    }

    fun cancelExport() { exportJob?.cancel() }

    /** The only part of an export that needs its place among the learner's edits. */
    private suspend fun snapshot(): ExportContents {
        val result = CompletableDeferred<ExportContents>()
        writer.enqueue {
            if (result.isActive) try { result.complete(withContext(Dispatchers.IO) { contents() }) }
                catch (cancelled: CancellationException) { result.cancel(cancelled); throw cancelled }
                catch (error: Exception) { result.completeExceptionally(error) }
        }
        try { return result.await() } finally { result.cancel() }
    }

    private suspend fun contents(): ExportContents {
        val (records, lost) = database.dao().records().partition(StudyRecords::readable)
        val packs = database.dao().packs()
        val recordings = recordingsDirectory.listFiles().orEmpty().filter { it.name.endsWith(".wav") && BackupArchive.accepts(it) }.sortedBy { it.name }
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
        return ExportContents(BackupManifest(createdAtEpochMillis = now(), appVersion = version, recordingsDirectory = recordingsDirectory.absolutePath,
            records = records.size, packs = packs.size, recordings = recordings.size), records, packs, recordings, (lost + unreadable.all()).distinct())
    }

    /**
     * Restores a backup made by this app. Every frame is authenticated and every record decoded before anything is written;
     * then missing work is added, newer local work is kept, and recordings go back into private storage.
     */
    fun restoreBackup(uri: Uri, passphrase: CharArray) {
        closePrompt()
        if (busy) { passphrase.fill('\u0000'); return }
        mutableBackup.value = BackupStatus.Working(export = false)
        val before = state.value
        writer.enqueue {
            mutableBackup.value = try {
                val (merge, aside) = withContext(Dispatchers.IO) { scratch("restore") { merge(uri, passphrase, it) } }
                // The records are saved by now. If they cannot be shown yet, that is not a failed restore.
                val shown = try { reload(merge.put.map { it.key }.toSet(), before); true }
                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                BackupStatus.Restored(merge.added, merge.replacedFresh, merge.keptLocal, merge.updated, aside, reopen = !shown).also { restored(before, it) }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (missing: MissingPackage) { BackupStatus.NeedsPackage(missing.version, missing.appVersion)
            } catch (error: Exception) { BackupStatus.Failed(problem(error, BackupProblem.RESTORE_STOPPED), error.message.orEmpty())
            } finally { passphrase.fill('\u0000') }
        }
    }

    @SuppressLint("UsableSpace") // Other apps' caches are not worth clearing for a restore that can be repeated.
    private suspend fun merge(uri: Uri, passphrase: CharArray, scratch: File): Pair<BackupMerge.Result, Int> {
        // The archive holds the recordings nearly at full size, so its own length shows whether they will fit.
        val size = runCatching { app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: 0
        if (size > app.noBackupFilesDir.usableSpace) throw IOException("No space left on device")
        val contents = Document(uri).read().use { file ->
            BackupCrypto.decrypt(file.buffered(), passphrase).use { BackupArchive.read(it, scratch) }
        }
        if (!contents.records.all(StudyRecords::readable)) throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT)
        val dao = database.dao()
        val installed = dao.packHeaders()
        val active = installed.maxByOrNull { it.version } ?: throw IllegalStateException("No exam package is installed yet")
        // Older content versions come back so earlier answers reopen exactly; a newer package must be imported on its own.
        contents.packs.firstOrNull { it.id != active.id || it.version > active.version }?.let {
            throw MissingPackage(it.version, contents.manifest.appVersion)
        }
        val packs = contents.packs.filter { it.version < active.version }
        for (archived in packs) {
            val pack = try { storageJson.decodeFromString<ContentPack>(archived.payload) }
                catch (error: IllegalArgumentException) { throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT, error) }
            if (pack.id != archived.id || pack.version != archived.version) throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT)
        }
        val local = dao.records()
        val broken = local.filterNot(StudyRecords::readable)
        unreadable.keep(broken)
        // A later app version may read what the exporting one could not.
        val (readable, stillUnreadable) = contents.unreadable.partition(StudyRecords::readable)
        unreadable.keep(stillUnreadable)
        val merge = BackupMerge.plan(local, contents.records + readable, installed.map { it.id to it.version }.toSet(), packs,
            contents.manifest.recordingsDirectory, recordingsDirectory.absolutePath, broken.map { it.key }.toSet())
        val recordings = RestoredRecordings(recordingsDirectory)
        try {
            recordings.add(contents.recordings)
            database.withTransaction {
                merge.put.forEach { dao.put(it) }
                merge.packs.forEach { dao.insertPack(it) }
            }
        } catch (error: Throwable) { recordings.undo(); throw error }
        return merge to stillUnreadable.size
    }

    /** Removes what an export or restore left behind when the system closed the app in the middle. */
    suspend fun clearLeftovers() = withContext(Dispatchers.IO) {
        app.noBackupFilesDir.listFiles { file -> (file.name.startsWith("restore-") || file.name.startsWith("export-")) && file.name !in running }
            .orEmpty().forEach { it.deleteRecursively() }
    }

    private inline fun <T> scratch(kind: String, block: (File) -> T): T {
        val file = File(app.noBackupFilesDir, "$kind-${now()}")
        running += file.name
        try { return block(file) } finally { file.deleteRecursively(); running -= file.name }
    }

    private fun problem(error: Exception, otherwise: BackupProblem): BackupProblem {
        val cause = if (error is ExportFailure) error.cause else error
        return when {
            StorageTrouble.of(error).kind == StorageTrouble.Kind.FULL -> BackupProblem.STORAGE_FULL
            cause is FileNotFoundException || cause is SecurityException -> BackupProblem.CANNOT_OPEN
            error is BackupException -> when (error.reason) {
                BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED -> BackupProblem.WRONG_PASSPHRASE
                BackupException.Reason.TRUNCATED -> BackupProblem.TRUNCATED
                BackupException.Reason.NOT_A_BACKUP -> BackupProblem.NOT_A_BACKUP
                BackupException.Reason.UNSUPPORTED_FORMAT, BackupException.Reason.UNSAFE_ENTRY -> BackupProblem.UNEXPECTED_DATA
            }
            else -> otherwise
        }
    }

    private inner class Document(private val uri: Uri) : ExportTarget {
        override fun isEmpty() = read().use { it.read() == -1 }
        override fun write() = app.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException("The provider returned no file")
        override fun read() = app.contentResolver.openInputStream(uri) ?: throw FileNotFoundException("The provider returned no file")
        override fun delete() { if (!DocumentsContract.deleteDocument(app.contentResolver, uri)) throw FileNotFoundException("Not deleted") }
    }

    private class MissingPackage(val version: Int, val appVersion: String) : Exception()

    private companion object {
        const val HOLD_MILLIS = 15 * 60_000L
        /** Shared by every view model in the process, so opening the app again never clears work in progress. */
        val running: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}

/** What the learner is asked for before an export or a restore can start. */
sealed interface BackupPrompt {
    data object NewPassphrase : BackupPrompt
    data object PickBackup : BackupPrompt
    data class Passphrase(val file: Uri) : BackupPrompt
}

enum class BackupProblem {
    WRONG_PASSPHRASE, TRUNCATED, NOT_A_BACKUP, UNEXPECTED_DATA, CANNOT_OPEN, NO_FILE_APP, PASSPHRASE_LOST, STORAGE_FULL, EXPORT_STOPPED, RESTORE_STOPPED
}

sealed interface BackupStatus {
    data object Idle : BackupStatus
    data class Working(val export: Boolean, val stage: ExportStage = ExportStage.ENCRYPT, val percent: Int = 0) : BackupStatus
    data class Exported(val answers: Int, val recordings: Int, val unreadable: Int = 0, val checked: Boolean = false) : BackupStatus
    data class Cancelled(val fileTouched: Boolean = false) : BackupStatus
    /** [reopen] is set when the data was saved but this run of the app cannot show it. */
    data class Restored(val added: Int, val replacedFresh: Int, val keptLocal: Int, val updated: Int = 0, val unreadable: Int = 0, val reopen: Boolean = false) : BackupStatus
    /** The backup needs a newer exam package than this app has; [appVersion] made it. */
    data class NeedsPackage(val version: Int, val appVersion: String) : BackupStatus
    data class Failed(val problem: BackupProblem, val detail: String = "", val fileTouched: Boolean = false) : BackupStatus
}
