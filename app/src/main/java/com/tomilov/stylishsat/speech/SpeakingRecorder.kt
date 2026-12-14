package com.tomilov.stylishsat.speech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

data class Recording(val file: File, val durationMillis: Long, val createdAtMillis: Long)
sealed interface RecorderState {
    data object Idle : RecorderState
    data class RecordingAudio(val file: File, val elapsedMillis: Long) : RecorderState
    data class Saved(val recording: Recording) : RecorderState
    data class Failed(val message: String, val preservedFile: File?) : RecorderState
}

class SpeakingRecorder(private val context: Context, private val scope: CoroutineScope) {
    private val directory = File(context.noBackupFilesDir, "recordings").apply { mkdirs() }
    private val mutableState = MutableStateFlow<RecorderState>(RecorderState.Idle)
    val state = mutableState.asStateFlow()
    @Volatile private var capturing = false
    private var recorder: AudioRecord? = null
    private var job: Job? = null
    private var currentFile: File? = null

    init {
        synchronized(recordingFileLock) { WaveAudio.recoverRecordings(directory, activeRecordingFiles) }
    }

    @OptIn(DelicateCoroutinesApi::class)
    @Synchronized fun start(): File {
        scope.coroutineContext.ensureActive()
        check(!capturing && job?.isCompleted != false) { "A recording is already running" }
        check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is required. You can still type or edit a transcript."
        }
        val minimum = AudioRecord.getMinBufferSize(WaveAudio.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "The microphone does not support the required audio format" }
        val file = File(directory, "speaking-${System.currentTimeMillis()}-${UUID.randomUUID()}.wav")
        val audio = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(WaveAudio.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minimum * 2, 8192)).build()
        try {
            check(audio.state == AudioRecord.STATE_INITIALIZED) { "The microphone could not be initialized. Type a transcript instead." }
            synchronized(recordingFileLock) { activeRecordingFiles.add(file) }
            file.writeBytes(WaveAudio.header(0))
            audio.startRecording()
            check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone recording did not start" }
        } catch (error: Throwable) {
            synchronized(recordingFileLock) { activeRecordingFiles.remove(file) }
            audio.release(); throw error
        }
        recorder = audio
        currentFile = file
        capturing = true
        mutableState.value = RecorderState.RecordingAudio(file, 0)
        // The mic is already open. Even cancellation before dispatch must enter the cleanup block.
        job = scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
            var failure: String? = null
            try {
                RandomAccessFile(file, "rw").use { output ->
                    output.seek(WaveAudio.HEADER_BYTES.toLong())
                    val bytes = ByteArray(8192)
                    var totalBytes = 0
                    val limit = WaveAudio.SAMPLE_RATE * WaveAudio.MAX_SECONDS * 2
                    while (capturing && isActive && totalBytes < limit) {
                        val count = audio.read(bytes, 0, minOf(bytes.size, limit - totalBytes), AudioRecord.READ_BLOCKING)
                        if (count < 0) { if (capturing) error("Microphone read failed ($count)"); break }
                        if (count == 0) continue
                        output.write(bytes, 0, count)
                        totalBytes += count
                        mutableState.value = RecorderState.RecordingAudio(file, totalBytes * 1000L / (WaveAudio.SAMPLE_RATE * 2))
                    }
                    output.fd.sync()
                }
            } catch (error: Exception) {
                failure = error.message ?: "Recording stopped unexpectedly"
            } finally {
                synchronized(this@SpeakingRecorder) {
                    requestStop()
                    recorder = null
                }
                try { audio.release() }
                catch (error: Exception) { failure = error.message ?: "Microphone release failed" }
                synchronized(recordingFileLock) {
                    try {
                        WaveAudio.repairHeader(file)
                        if (!WaveAudio.isFinalized(file)) failure = "No complete audio samples were recorded."
                    } catch (error: Exception) {
                        failure = "Recorded samples are preserved, but the audio header could not be finalized: ${error.message}"
                    } finally {
                        activeRecordingFiles.remove(file)
                    }
                }
                mutableState.value = failure?.let { RecorderState.Failed(it, file) } ?: RecorderState.Saved(metadata(file))
            }
        }
        return file
    }

    /** Stop the microphone immediately. Finalization stays on the recorder's IO job even if the UI disappears. */
    @Synchronized fun requestStop() {
        if (!capturing) return
        capturing = false
        runCatching { recorder?.stop() }
    }

    suspend fun stop(): Recording? {
        val (pending, file) = synchronized(this) {
            requestStop()
            job to currentFile
        }
        pending?.join()
        return file?.takeIf { it.length() > WaveAudio.HEADER_BYTES }?.let(::metadata)
    }

    suspend fun canSubmit(path: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(path)
        if (file.parentFile != directory || !file.name.startsWith("speaking-") || file.extension != "wav" ||
            (state.value as? RecorderState.Failed)?.preservedFile == file) return@withContext false
        synchronized(recordingFileLock) {
            file !in activeRecordingFiles && !java.nio.file.Files.isSymbolicLink(file.toPath()) && WaveAudio.isFinalized(file)
        }
    }

    fun recordings(): List<Recording> = directory.listFiles().orEmpty().mapNotNull { file ->
        if (file.extension != "wav" || file.length() <= WaveAudio.HEADER_BYTES) return@mapNotNull null
        synchronized(recordingFileLock) {
            if (file in activeRecordingFiles) return@mapNotNull null
            WaveAudio.repairHeader(file)
        }
        metadata(file)
    }.sortedByDescending { it.createdAtMillis }

    private fun metadata(file: File) = Recording(file,
        (file.length() - WaveAudio.HEADER_BYTES).coerceAtLeast(0) * 1000L / (WaveAudio.SAMPLE_RATE * 2),
        file.name.split('-').getOrNull(1)?.toLongOrNull() ?: file.lastModified())

    companion object {
        private val recordingFileLock = Any()
        private val activeRecordingFiles = mutableSetOf<File>()
    }
}
