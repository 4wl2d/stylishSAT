package com.tomilov.stylishsat.speech

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID

data class Recording(val file: File, val durationMillis: Long, val createdAtMillis: Long)

/** What is left of a take that an answer or a draft refers to. */
sealed interface TakeFile {
    data class Ready(val recording: Recording) : TakeFile
    data object Empty : TakeFile
    data object Deleted : TakeFile
    /** Never on this device, for example after restoring answers without their audio. */
    data object Missing : TakeFile
}

/** The learner's takes on disk. Takes cut off by a crash are repaired in the background, and every reader waits for that. */
class RecordingStore internal constructor(private val directory: File, scope: CoroutineScope, private val repair: (File) -> Unit) {
    constructor(directory: File, scope: CoroutineScope) : this(directory, scope, WaveAudio::repairHeader)

    private val recovery = scope.launch(Dispatchers.IO) {
        directory.mkdirs()
        // One file at a time, so a new recording never waits for the whole folder.
        WaveAudio.recoverRecordings(directory) { file -> synchronized(fileLock) { if (file !in activeFiles) repair(file) } }
    }

    private suspend fun <T> read(block: () -> T): T {
        recovery.join()
        return withContext(Dispatchers.IO) { block() }
    }

    /** Newest first. */
    suspend fun all(): List<Recording> = read {
        directory.listFiles().orEmpty().mapNotNull { (look(it) as? TakeFile.Ready)?.recording }.sortedByDescending { it.createdAtMillis }
    }

    suspend fun inspect(path: String): TakeFile = read { look(File(path)) }

    suspend fun canSubmit(path: String): Boolean = inspect(path) is TakeFile.Ready

    /** Removes the audio only. The mark left behind lets an answer say that its take was deleted, not lost. */
    suspend fun delete(path: String): Boolean = read {
        val file = File(path)
        synchronized(fileLock) {
            if (!owns(file) || file in activeFiles || !file.isFile) return@read false
            val mark = markOf(file)
            runCatching { mark.createNewFile() }
            file.delete().also { if (!it) mark.delete() }
        }
    }

    /** Copies one take to a place the learner chose. */
    suspend fun copy(path: String, open: () -> OutputStream?): Boolean = read {
        val take = (look(File(path)) as? TakeFile.Ready)?.recording?.file ?: return@read false
        try { open()?.use { output -> take.inputStream().use { it.copyTo(output) } } != null } catch (_: Exception) { false }
    }

    /** A new file that only the recorder may touch until [finish]. */
    internal fun begin(): File {
        val file = File(directory, "speaking-${System.currentTimeMillis()}-${UUID.randomUUID()}.wav")
        synchronized(fileLock) { activeFiles.add(file) }
        try {
            directory.mkdirs()
            file.writeBytes(WaveAudio.header(0))
        } catch (error: IOException) {
            finish(file)
            file.delete()
            throw error
        }
        return file
    }

    /** Ends the capture of [file]: its length is written into the header and the take becomes readable. */
    internal fun finish(file: File): Recording? = synchronized(fileLock) {
        try { WaveAudio.repairHeader(file) } catch (_: IOException) { } finally { activeFiles.remove(file) }
        (look(file) as? TakeFile.Ready)?.recording
    }

    private fun owns(file: File) = file.parentFile == directory && file.name.startsWith("speaking-") && file.extension == "wav"
    private fun markOf(file: File) = File(directory, "${file.nameWithoutExtension}.deleted")

    private fun look(file: File): TakeFile = synchronized(fileLock) {
        when {
            !owns(file) || file in activeFiles || Files.isSymbolicLink(file.toPath()) -> TakeFile.Missing
            !file.isFile -> if (markOf(file).exists()) TakeFile.Deleted else TakeFile.Missing
            !WaveAudio.isFinalized(file) -> TakeFile.Empty
            else -> TakeFile.Ready(Recording(file, WaveAudio.durationMillis(file.length() - WaveAudio.HEADER_BYTES),
                file.name.split('-').getOrNull(1)?.toLongOrNull() ?: file.lastModified()))
        }
    }

    private companion object {
        val fileLock = Any()
        val activeFiles = mutableSetOf<File>()
    }
}
