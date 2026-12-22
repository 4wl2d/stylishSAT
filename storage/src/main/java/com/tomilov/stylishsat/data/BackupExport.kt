package com.tomilov.stylishsat.data

import android.annotation.SuppressLint
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException

/** The document the learner chose, behind an interface so that a provider failing halfway can be tested. */
interface ExportTarget {
    /** True when nothing is in it yet, so removing it after a failure loses nothing. */
    fun isEmpty(): Boolean
    /** Replaces whatever the document holds. */
    fun write(): OutputStream
    fun read(): InputStream
    fun delete()
}

class ExportContents(val manifest: BackupManifest, val records: List<StoredRecord>, val packs: List<StoredPack>, val recordings: List<File>,
                     val unreadable: List<StoredRecord> = emptyList())

enum class ExportStage { ENCRYPT, CHECK, SAVE }

/** [fileRemoved] tells an empty document that was taken away again from one that may now hold part of an export ([fileTouched]). */
class ExportFailure(val fileRemoved: Boolean, val fileTouched: Boolean, cause: Throwable) : Exception(cause.message, cause) {
    val stopped get() = cause is CancellationException
}

/**
 * The archive is finished and opened again in private storage before the chosen document is touched, so a failure on the way
 * there cannot spoil an earlier backup. A document that already held something is never deleted.
 */
object BackupExport {
    /**
     * Returns true when the saved document was read back and matches. [progress] gets the percentage of the current stage; it may
     * throw to stop, and everything is cleaned up as after a failure.
     */
    @SuppressLint("UsableSpace") // Also runs in plain JVM tests, and a full disk is reported before anything is written.
    fun run(contents: ExportContents, passphrase: CharArray, scratch: File, target: ExportTarget, iterations: Int = BackupCrypto.ITERATIONS,
            freeSpace: () -> Long = { scratch.absoluteFile.parentFile?.usableSpace ?: Long.MAX_VALUE }, progress: (ExportStage, Int) -> Unit): Boolean {
        val wasEmpty = try { target.isEmpty() } catch (_: Exception) { false }
        var touched = false
        try {
            val audio = contents.recordings.sumOf { it.length() }
            if (freeSpace() < audio) throw IOException("No space left on device")
            val total = audio + contents.records.sumOf { it.payload.length.toLong() } + contents.packs.sumOf { it.payload.length.toLong() }
            scratch.outputStream().buffered().use { file ->
                // The final authenticated frame is written only after the whole archive, so an interrupted file never looks complete.
                BackupCrypto.encrypt(file, passphrase, contents.manifest.createdAtEpochMillis, iterations = iterations).use { sealed ->
                    val counter = Counter(ExportStage.ENCRYPT, total, progress)
                    BackupArchive.write(sealed, contents.manifest, contents.records, contents.packs, contents.recordings, contents.unreadable, counter::add)
                }
            }
            val size = scratch.length()
            val checking = Counter(ExportStage.CHECK, size, progress)
            BackupCrypto.decrypt(Counted(scratch.inputStream().buffered(), checking), passphrase).use(BackupArchive::check)
            touched = true
            val saving = Counter(ExportStage.SAVE, size, progress)
            target.write().use { out -> Counted(scratch.inputStream(), saving).use { it.copyTo(out, BUFFER) } }
            val same = try { target.read().use { matches(scratch, it) { progress(ExportStage.SAVE, 100) } } }
                // Some providers accept a file but do not give it back at once. The archive itself was checked above.
                catch (_: IOException) { null } catch (_: SecurityException) { null }
            if (same == false) throw IOException("The saved file differs from the archive")
            return same == true
        } catch (error: Exception) {
            val removed = wasEmpty && try { target.delete(); true } catch (_: Exception) { false }
            throw ExportFailure(removed, touched && !removed, error)
        } finally { scratch.delete() }
    }

    private fun matches(archive: File, saved: InputStream, step: () -> Unit): Boolean = archive.inputStream().use { file ->
        val expected = DataInputStream(file)
        val buffer = ByteArray(BUFFER)
        var left = archive.length()
        while (true) {
            step()
            val size = saved.read(buffer)
            if (size < 0) break
            if (size > left) return false
            val part = ByteArray(size).also(expected::readFully)
            for (i in 0 until size) if (part[i] != buffer[i]) return false
            left -= size
        }
        left == 0L
    }

    private const val BUFFER = 64 * 1024

    private class Counter(val stage: ExportStage, val total: Long, val progress: (ExportStage, Int) -> Unit) {
        private var done = 0L
        init { progress(stage, 0) }
        fun add(size: Long) { done += size; progress(stage, if (total <= 0) 100 else (done * 100 / total).coerceAtMost(100).toInt()) }
    }

    private class Counted(private val input: InputStream, private val counter: Counter) : InputStream() {
        override fun read(): Int = input.read().also { if (it >= 0) counter.add(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) counter.add(it.toLong()) }
        override fun close() = input.close()
    }
}

/** Recordings put back by one restore. If the records cannot be saved, exactly these files are taken away again. */
class RestoredRecordings(private val directory: File) {
    private val added = mutableListOf<File>()

    fun add(files: Map<String, File>) {
        if (files.isNotEmpty() && !directory.isDirectory && !directory.mkdirs()) throw IOException("No folder for recordings")
        files.forEach { (name, file) ->
            val target = File(directory, name)
            if (target.exists()) return@forEach
            added += target
            if (!file.renameTo(target)) file.copyTo(target)
        }
    }

    fun undo() { added.forEach { it.delete() }; added.clear() }
}
