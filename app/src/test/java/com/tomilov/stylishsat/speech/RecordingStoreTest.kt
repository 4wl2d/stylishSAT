package com.tomilov.stylishsat.speech

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class RecordingStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Default)
    @After fun stop() = scope.cancel()

    private fun take(directory: File, time: Long, seconds: Int = 1, header: Int? = null): File {
        val bytes = seconds * WaveAudio.BYTES_PER_SECOND
        return File(directory, "speaking-$time-take.wav").apply { writeBytes(WaveAudio.header(header ?: bytes) + ByteArray(bytes)) }
    }

    @Test fun aTakeCutOffByACrashIsRepairedInTheBackgroundAndReadersWaitForIt() = runBlocking {
        val directory = temp.newFolder()
        val cut = take(directory, 1, seconds = 3, header = 0)
        val gate = CompletableDeferred<Unit>()
        val store = RecordingStore(directory, scope) { runBlocking { gate.await() }; WaveAudio.repairHeader(it) }
        assertFalse("Creating the store does not wait for the repair", WaveAudio.isFinalized(cut))
        val usable = async { store.canSubmit(cut.path) }
        assertFalse(usable.isCompleted)
        gate.complete(Unit)
        assertTrue(usable.await())
        assertEquals(3_000L, store.all().single().durationMillis)
    }

    @Test fun takesAreListedNewestFirstWithTheirLength() = runBlocking {
        val directory = temp.newFolder()
        take(directory, 100, seconds = 1); take(directory, 300, seconds = 2); take(directory, 200, seconds = 3)
        File(directory, "speaking-400-empty.wav").writeBytes(WaveAudio.header(0))
        File(directory, "notes.wav").writeBytes(WaveAudio.header(2) + ByteArray(2))
        val found = RecordingStore(directory, scope).all()
        assertEquals(listOf(300L, 200L, 100L), found.map { it.createdAtMillis })
        assertEquals(listOf(2_000L, 3_000L, 1_000L), found.map { it.durationMillis })
    }

    @Test fun deletingOneTakeKeepsTheOthersAndIsRemembered() = runBlocking {
        val directory = temp.newFolder()
        val first = take(directory, 1)
        val second = take(directory, 2)
        val store = RecordingStore(directory, scope)
        assertTrue(store.delete(first.path))
        assertEquals(TakeFile.Deleted, store.inspect(first.path))
        assertEquals(listOf(second), store.all().map { it.file })
        assertEquals("A take that never was here is not called deleted", TakeFile.Missing, store.inspect(File(directory, "speaking-9-other.wav").path))
        assertFalse(store.delete(first.path))
    }

    @Test fun onlyOwnFinishedTakesCanBeDeleted() = runBlocking {
        val directory = temp.newFolder()
        val store = RecordingStore(directory, scope)
        val outside = take(temp.newFolder(), 1)
        assertFalse(store.delete(outside.path))
        val recording = store.begin()
        assertFalse(store.delete(recording.path))
        assertEquals(TakeFile.Missing, store.inspect(recording.path))
        assertNull(store.finish(recording))
        assertEquals(TakeFile.Empty, store.inspect(recording.path))
        assertTrue(outside.exists() && recording.exists())
    }

    @Test fun aTakeStoppedByAFullDiskKeepsItsWholeSamplesAndCanBeSubmitted() = runBlocking {
        val store = RecordingStore(temp.newFolder(), scope)
        val file = store.begin()
        file.appendBytes(ByteArray(WaveAudio.BYTES_PER_SECOND + 1))
        assertEquals(1_000L, checkNotNull(store.finish(file)).durationMillis)
        assertTrue(store.canSubmit(file.path))
    }

    @Test fun aCopyHasTheSameBytesAndAFailureIsReported() = runBlocking {
        val directory = temp.newFolder()
        val file = take(directory, 1)
        val store = RecordingStore(directory, scope)
        val copy = ByteArrayOutputStream()
        assertTrue(store.copy(file.path) { copy })
        assertArrayEquals(file.readBytes(), copy.toByteArray())
        assertFalse(store.copy(file.path) { throw IOException("no access") })
        assertFalse(store.copy(file.path) { null })
        assertTrue(file.exists())
    }
}
