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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Why a take ended, or never started, without the learner asking for it. */
enum class RecordingProblem { STORAGE, MICROPHONE, NOTHING_RECORDED, LIMIT_REACHED, SOUND_BUSY }

sealed interface RecorderState {
    data object Idle : RecorderState
    /** [level] is the loudest recent sample, 0 to 1; [quietMillis] is how long the microphone has delivered almost nothing. */
    data class RecordingAudio(val file: File, val elapsedMillis: Long, val level: Float = 0f, val quietMillis: Long = 0) : RecorderState
    /** [recording] is null when no sound reached the file. [problem] is null after an ordinary stop. */
    data class Stopped(val file: File, val recording: Recording?, val problem: RecordingProblem?) : RecorderState
}

class SoundBusyException : IllegalStateException("Another app is using audio")

internal fun recordingProblem(error: Throwable): RecordingProblem = when (error) {
    is SoundBusyException -> RecordingProblem.SOUND_BUSY
    is IOException -> RecordingProblem.STORAGE
    else -> RecordingProblem.MICROPHONE
}

class SpeakingRecorder(private val context: Context, private val scope: CoroutineScope, private val store: RecordingStore) {
    private val mutableState = MutableStateFlow<RecorderState>(RecorderState.Idle)
    val state = mutableState.asStateFlow()
    @Volatile private var capturing = false
    @Volatile private var interrupted = false
    private var recorder: AudioRecord? = null
    private var job: Job? = null
    // Other sound stops while the microphone is open. A call or another recorder ends the take and keeps its audio.
    private val slot = PlaybackSlot({ interrupted = capturing; requestStop() }, recording = true)

    /** Call on the main thread, from the learner's own tap. */
    @OptIn(DelicateCoroutinesApi::class)
    @Synchronized fun start(): File {
        scope.coroutineContext.ensureActive()
        check(!capturing && job?.isCompleted != false) { "A recording is already running" }
        check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is required. You can still type or edit a transcript."
        }
        val minimum = AudioRecord.getMinBufferSize(WaveAudio.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "The microphone does not support the required audio format" }
        if (!slot.acquire()) throw SoundBusyException()
        var created: File? = null
        var opened: AudioRecord? = null
        val (file, audio) = try {
            val microphone = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(WaveAudio.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minimum * 2, BUFFER_BYTES)).build().also { opened = it }
            check(microphone.state == AudioRecord.STATE_INITIALIZED) { "The microphone could not be initialized. Type a transcript instead." }
            val take = store.begin().also { created = it }
            microphone.startRecording()
            check(microphone.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone recording did not start" }
            take to microphone
        } catch (error: Throwable) {
            // Nothing was captured yet, so only an empty header goes.
            created?.let { store.finish(it) ?: it.delete() }
            opened?.release()
            slot.clear()
            throw error
        }
        recorder = audio
        interrupted = false
        capturing = true
        mutableState.value = RecorderState.RecordingAudio(file, 0)
        // The mic is already open. Even cancellation before dispatch must enter the cleanup block.
        job = scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
            var problem: RecordingProblem? = null
            try {
                RandomAccessFile(file, "rw").use { output ->
                    output.seek(WaveAudio.HEADER_BYTES.toLong())
                    val bytes = ByteArray(BUFFER_BYTES)
                    var totalBytes = 0
                    var quietMillis = 0L
                    val limit = WaveAudio.BYTES_PER_SECOND * WaveAudio.MAX_SECONDS
                    while (capturing && isActive && totalBytes < limit) {
                        val count = audio.read(bytes, 0, minOf(bytes.size, limit - totalBytes), AudioRecord.READ_BLOCKING)
                        if (count < 0) { if (capturing) error("Microphone read failed ($count)"); break }
                        if (count == 0) continue
                        output.write(bytes, 0, count)
                        totalBytes += count
                        val level = WaveAudio.peak(bytes, count)
                        quietMillis = quietAfter(quietMillis, level, WaveAudio.durationMillis(count.toLong()))
                        mutableState.value = RecorderState.RecordingAudio(file, WaveAudio.durationMillis(totalBytes.toLong()), level, quietMillis)
                    }
                    if (totalBytes >= limit) problem = RecordingProblem.LIMIT_REACHED
                    output.fd.sync()
                }
            } catch (error: Exception) {
                problem = recordingProblem(error)
            } finally {
                requestStop()
                synchronized(this@SpeakingRecorder) { recorder = null }
                runCatching { audio.release() }
                val recording = store.finish(file)
                withContext(NonCancellable + Dispatchers.Main.immediate) { slot.clear() }
                mutableState.value = RecorderState.Stopped(file, recording, problem
                    ?: if (recording == null) RecordingProblem.NOTHING_RECORDED else RecordingProblem.SOUND_BUSY.takeIf { interrupted })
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

    suspend fun canSubmit(path: String): Boolean = store.canSubmit(path)

    private companion object { const val BUFFER_BYTES = 8192 }
}
