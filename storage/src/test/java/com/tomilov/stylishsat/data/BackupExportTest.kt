package com.tomilov.stylishsat.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class BackupExportTest {
    private lateinit var dir: File
    private val passphrase = "correct horse battery".toCharArray()
    private val records = listOf(StoredRecord("attempt:1", "attempt", "SAT", "{\"answer\":\"2\"}"))

    @Before fun folder() { dir = Files.createTempDirectory("export").toFile() }
    @After fun clean() { dir.deleteRecursively() }

    /** A document kept in memory. [limit] makes the provider fail after that many bytes. */
    private class Document(var bytes: ByteArray?, val limit: Int = Int.MAX_VALUE, val opens: Boolean = true, val readable: Boolean = true, val flips: Boolean = false) : ExportTarget {
        override fun isEmpty() = bytes!!.isEmpty()
        override fun write(): OutputStream {
            if (!opens) throw FileNotFoundException("provider said no")
            bytes = ByteArray(0)
            return object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (count + len > limit) { bytes = toByteArray(); throw IOException("connection lost") }
                    super.write(b, off, len)
                }
                override fun close() { bytes = toByteArray().also { if (flips) it[it.size / 2] = (it[it.size / 2] + 1).toByte() } }
            }
        }
        override fun read(): InputStream = if (readable) ByteArrayInputStream(bytes!!) else throw FileNotFoundException("later")
        override fun delete() { bytes = null }
    }

    private fun contents(recordings: List<File> = emptyList(), promised: Int = recordings.size) = ExportContents(
        BackupManifest(createdAtEpochMillis = 7, appVersion = "test", recordingsDirectory = "/r", records = 1, packs = 0, recordings = promised), records, emptyList(), recordings)

    private val seen = mutableListOf<Pair<ExportStage, Int>>()
    private fun export(target: ExportTarget, contents: ExportContents = contents(), free: Long = Long.MAX_VALUE, stopAt: ExportStage? = null) =
        BackupExport.run(contents, passphrase, File(dir, "export-1"), target, iterations = 100_000, freeSpace = { free }) { stage, percent ->
            seen += stage to percent
            if (stage == stopAt) throw CancellationException("stop")
        }.also { assertFalse(File(dir, "export-1").exists()) }

    private fun failure(block: () -> Unit): ExportFailure = assertThrows(ExportFailure::class.java, block)
        .also { assertFalse("The private archive must not stay", File(dir, "export-1").exists()) }

    @Test fun aFinishedExportOpensAndEveryStageReportsItsProgress() {
        val recording = File(dir, "speaking-1.wav").apply { writeBytes(ByteArray(300_000) { (it * 31).toByte() }) }
        val target = Document(ByteArray(0))
        assertTrue(export(target, contents(listOf(recording))))
        val restored = BackupCrypto.decrypt(ByteArrayInputStream(target.bytes!!), passphrase).use { BackupArchive.read(it, File(dir, "scratch")) }
        assertEquals(records, restored.records)
        assertArrayEquals(recording.readBytes(), restored.recordings.getValue("speaking-1.wav").readBytes())
        ExportStage.entries.forEach { stage ->
            val steps = seen.filter { it.first == stage }.map { it.second }
            assertEquals(steps.sorted(), steps); assertEquals("$stage", 100, steps.last())
        }
    }

    @Test fun aProviderFailingHalfwayRemovesOnlyADocumentThatWasEmpty() {
        val fresh = Document(ByteArray(0), limit = 40)
        assertTrue(failure { export(fresh) }.fileRemoved)
        assertNull(fresh.bytes)
        val earlier = Document(byteArrayOf(1, 2, 3), limit = 40)
        val failure = failure { export(earlier) }
        assertFalse(failure.fileRemoved); assertTrue(failure.fileTouched)
        assertNotNull(earlier.bytes)
    }

    @Test fun anEarlierBackupStaysIntactWhenNothingCouldBeWritten() {
        val good = byteArrayOf(1, 2, 3)
        val locked = Document(good, opens = false)
        assertFalse(failure { export(locked) }.fileRemoved)
        assertArrayEquals(good, locked.bytes)
        // The archive itself cannot be built: a promised recording is gone, or there is no room for it.
        val untouched = Document(good)
        assertFalse(failure { export(untouched, contents(promised = 1)) }.fileTouched)
        assertArrayEquals(good, untouched.bytes)
        val recording = File(dir, "speaking-1.wav").apply { writeBytes(ByteArray(100)) }
        assertFalse(failure { export(untouched, contents(listOf(recording)), free = 50) }.fileTouched)
        assertArrayEquals(good, untouched.bytes)
    }

    @Test fun aSavedFileThatDiffersIsAFailureAndOneThatCannotBeReadBackIsNotCalledChecked() {
        assertTrue(failure { export(Document(ByteArray(0), flips = true)) }.fileRemoved)
        val silent = Document(ByteArray(0), readable = false).also { it.bytes = ByteArray(0) }
        assertFalse(export(silent))
        assertNotNull(silent.bytes)
    }

    @Test fun stoppingCleansUpLikeAFailure() {
        ExportStage.entries.forEach { stage ->
            val fresh = Document(ByteArray(0))
            assertTrue(failure { export(fresh, stopAt = stage) }.stopped)
            assertNull("$stage", fresh.bytes)
        }
        val earlier = Document(byteArrayOf(1, 2, 3))
        assertFalse(failure { export(earlier, stopAt = ExportStage.CHECK) }.fileTouched)
        assertArrayEquals(byteArrayOf(1, 2, 3), earlier.bytes)
        assertTrue(failure { export(earlier, stopAt = ExportStage.SAVE) }.fileTouched)
    }

    @Test fun aRestoreThatCannotFinishTakesBackOnlyItsOwnRecordings() {
        val live = File(dir, "recordings").apply { mkdirs() }
        val mine = File(live, "speaking-1.wav").apply { writeText("mine") }
        val scratch = File(dir, "restore-1").apply { mkdirs() }
        val incoming = listOf("speaking-1.wav", "speaking-2.wav").associateWith { File(scratch, it).apply { writeText("backup") } }
        val restored = RestoredRecordings(live)
        restored.add(incoming)
        assertEquals("mine", mine.readText()); assertEquals("backup", File(live, "speaking-2.wav").readText())
        restored.undo()
        assertEquals(listOf("speaking-1.wav"), live.list()!!.toList()); assertEquals("mine", mine.readText())
    }
}
