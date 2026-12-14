package com.tomilov.stylishsat

import android.app.Application
import android.net.Uri
import androidx.room.withTransaction
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** File and database operations are kept off the UI thread, ordered after pending edits. */
class StudyBackups internal constructor(
    private val app: Application,
    private val database: StudyDatabase,
    private val writer: StudyWriter,
    private val now: () -> Long,
    private val state: StateFlow<StudyUiState>,
    private val reload: suspend (Set<String>, StudyUiState) -> Unit,
) {
    private val mutableBackup = MutableStateFlow<BackupStatus>(BackupStatus.Idle)
    val backup = mutableBackup.asStateFlow()
    private val recordingsDirectory get() = File(app.noBackupFilesDir, "recordings")
    fun clearBackupStatus() { if (mutableBackup.value !is BackupStatus.Working) mutableBackup.value = BackupStatus.Idle }

    /** Writes every private record, older content versions and recordings to [uri], encrypted with [passphrase]. Runs after pending saves. */
    fun exportBackup(uri: Uri, passphrase: CharArray) {
        if (mutableBackup.value is BackupStatus.Working) return
        mutableBackup.value = BackupStatus.Working(export = true)
        writer.enqueue {
            mutableBackup.value = try {
                withContext(Dispatchers.IO) {
                    val records = database.dao().records()
                    val packs = database.dao().packs()
                    val recordings = recordingsDirectory.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".wav") }.sortedBy { it.name }
                    val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
                    val manifest = BackupManifest(createdAtEpochMillis = now(), appVersion = version, recordingsDirectory = recordingsDirectory.absolutePath,
                        records = records.size, packs = packs.size, recordings = recordings.size)
                    try {
                        requireNotNull(app.contentResolver.openOutputStream(uri, "wt")) { "The file could not be opened" }.use { file ->
                            // The final authenticated frame is written only after the whole archive, so a failed export never looks complete.
                            val sealed = BackupCrypto.encrypt(file.buffered(), passphrase, manifest.createdAtEpochMillis)
                            BackupArchive.write(sealed, manifest, records, packs, recordings)
                            sealed.close()
                        }
                    } catch (error: Exception) {
                        runCatching { android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri) }
                        throw error
                    }
                    BackupStatus.Exported(records.count { it.kind == "attempt" }, recordings.size)
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) { BackupStatus.Failed(null, error.message.orEmpty())
            } finally { passphrase.fill('\u0000') }
        }
    }

    /**
     * Restores a backup made by this app. Every frame is authenticated and every record decoded before anything is written;
     * then missing work is added, newer local work is kept, and recordings go back into private storage.
     */
    fun restoreBackup(uri: Uri, passphrase: CharArray) {
        if (mutableBackup.value is BackupStatus.Working) return
        mutableBackup.value = BackupStatus.Working(export = false)
        val before = state.value
        writer.enqueue {
            val scratch = File(app.noBackupFilesDir, "restore-${now()}")
            mutableBackup.value = try {
                val result = withContext(Dispatchers.IO) {
                    val contents = requireNotNull(app.contentResolver.openInputStream(uri)) { "The file could not be opened" }.use { file ->
                        BackupCrypto.decrypt(file.buffered(), passphrase).use { BackupArchive.read(it, scratch) }
                    }
                    contents.records.forEach { record ->
                        val decoder = backupKinds[record.kind] ?: throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT)
                        try { decoder(record.payload) } catch (error: IllegalArgumentException) { throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT, error) }
                    }
                    val installed = database.dao().packHeaders()
                    val active = installed.maxByOrNull { it.version }
                    // Older content versions come back so earlier answers reopen exactly; a newer package must be imported on its own.
                    contents.packs.firstOrNull { active == null || it.id != active.id || it.version > active.version }?.let {
                        throw MissingPackage(it.version)
                    }
                    val packs = contents.packs.filter { active != null && it.id == active.id && it.version < active.version }
                    for (archived in packs) {
                        val pack = storageJson.decodeFromString<ContentPack>(archived.payload)
                        require(pack.id == archived.id && pack.version == archived.version)
                    }
                    recordingsDirectory.mkdirs()
                    val merge = BackupMerge.plan(database.dao().records(), contents.records, installed.map { it.id to it.version }.toSet(), packs,
                        contents.manifest.recordingsDirectory, recordingsDirectory.absolutePath)
                    contents.recordings.forEach { (name, file) ->
                        val target = File(recordingsDirectory, name)
                        if (!target.exists() && !file.renameTo(target)) file.copyTo(target)
                    }
                    database.withTransaction {
                        merge.put.forEach { database.dao().put(it) }
                        merge.packs.forEach { database.dao().insertPack(it) }
                    }
                    merge
                }
                reload(result.put.map { it.key }.toSet(), before)
                BackupStatus.Restored(result.added, result.replacedFresh, result.keptLocal)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (missing: MissingPackage) { BackupStatus.NeedsPackage(missing.version)
            } catch (error: BackupException) { BackupStatus.Failed(error.reason, "")
            } catch (error: Exception) { BackupStatus.Failed(null, error.message.orEmpty())
            } finally { passphrase.fill('\u0000'); scratch.deleteRecursively() }
        }
    }

    private class MissingPackage(val version: Int) : Exception()

    /** Every record kind this version writes; a backup with anything else came from a newer app and is refused whole. */
    private val backupKinds: Map<String, (String) -> Any> = mapOf(
        "attempt" to { it: String -> storageJson.decodeFromString<Attempt>(it) },
        "profile" to { it: String -> storageJson.decodeFromString<ExamProfile>(it) },
        "session" to { it: String -> storageJson.decodeFromString<StudySession>(it) },
        "course_plan" to { it: String -> storageJson.decodeFromString<StudyPlan>(it) },
        "plan" to { it: String -> storageJson.decodeFromString<StudyPlan>(it) },
        "course_progress" to { it: String -> storageJson.decodeFromString<CourseProgress>(it) },
        "draft" to { it: String -> storageJson.decodeFromString<StudyDraft>(it) },
        "paper" to { it: String -> storageJson.decodeFromString<PaperRun>(it) },
        "paper_parts" to { it: String -> storageJson.decodeFromString<PaperPartsRecord>(it) },
        "revision" to { it: String -> storageJson.decodeFromString<WritingRevision>(it) },
        "notebook" to { it: String -> storageJson.decodeFromString<NotebookEntry>(it) },
        "mark" to { it: String -> storageJson.decodeFromString<ReviewMark>(it) },
        "feedback" to { it: String -> storageJson.decodeFromString<Feedback>(it) },
    )
}

sealed interface BackupStatus {
    data class NeedsPackage(val version: Int) : BackupStatus
    data object Idle : BackupStatus
    data class Working(val export: Boolean) : BackupStatus
    data class Exported(val answers: Int, val recordings: Int) : BackupStatus
    data class Restored(val added: Int, val replacedFresh: Int, val keptLocal: Int) : BackupStatus
    data class Failed(val reason: BackupException.Reason?, val detail: String) : BackupStatus
}
