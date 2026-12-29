package com.tomilov.stylishsat.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.tomilov.stylishsat.speech.PlaybackSlot
import com.tomilov.stylishsat.speech.RecordingPlayback
import com.tomilov.stylishsat.speech.RecordingStore
import com.tomilov.stylishsat.speech.SpeakingRecorder
import com.tomilov.stylishsat.speech.SystemSoundFocus
import com.tomilov.stylishsat.speech.WhisperSpeechTranscriber
import com.tomilov.stylishsat.update.AppUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** One lock across all facade instances; native ASR and LLM allocations never overlap. */
object RuntimeResourceGate {
    private val mutex = Mutex()
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }
    /** Null when a model is in use. Nobody waits minutes for an answer to finish. */
    suspend fun <T : Any> ifIdle(block: suspend () -> T): T? {
        if (!mutex.tryLock()) return null
        return try { block() } finally { mutex.unlock() }
    }
}

data class RuntimeCapability(
    val supported: Boolean,
    val totalMemoryBytes: Long,
    val availableMemoryBytes: Long,
    val reason: String,
) {
    companion object {
        private const val GIB = 1024L * 1024 * 1024
        // Android reports usable memory after firmware reservations. 7 GiB is the floor
        // for the marketed 8 GB device class; runtime availability is checked separately.
        private const val EIGHT_GB_CLASS_FLOOR = 7L * GIB
        fun inspect(context: Context): RuntimeCapability {
            val manager = context.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            val supported = info.totalMem >= EIGHT_GB_CLASS_FLOOR && Build.SUPPORTED_ABIS.contains("arm64-v8a")
            return RuntimeCapability(supported, info.totalMem, info.availMem, if (supported)
                "Eligible 8 GB+ ARM64 device. Local runtime performance must be checked on this device."
                else "Local AI requires an 8 GB+ ARM64 Android device. Lessons, recording and self-check remain available.")
        }

        fun requireAvailableMemory(context: Context) {
            val manager = context.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            if (info.lowMemory || info.availMem < 3L * GIB) throw LocalRuntimeException(LocalProblem.LOW_MEMORY,
                "Not enough free RAM for local AI. Close other apps, or use the prepared explanation / ChatGPT.")
        }
    }
}

class RuntimeServices private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val downloads = ModelDownloadManager(appContext, scope)
    val capability get() = RuntimeCapability.inspect(appContext)
    val acceleration = LocalAcceleration(appContext, downloads)
    val tutorEngine: TutorEngine = LocalRuntime.tutor(appContext, downloads, acceleration)
    val recordings = RecordingStore(File(appContext.noBackupFilesDir, "recordings"), scope)
    val recorder = SpeakingRecorder(appContext, scope, recordings)
    val speechTranscriber = WhisperSpeechTranscriber(appContext, downloads)
    val playback = RecordingPlayback()
    val updates = AppUpdates.create(appContext, scope)

    init {
        PlaybackSlot.focus = SystemSoundFocus(appContext)
        scope.launch { acceleration.refresh() }
    }

    /** What stops [spec] from running here, or null when it can start. Reads files, so call it off the main thread. */
    fun obstacle(spec: ModelSpec): LocalProblem? = when {
        spec == ModelCatalog.gemma && !LocalRuntime.INCLUDED -> LocalProblem.NOT_INCLUDED
        !capability.supported -> LocalProblem.UNSUPPORTED_DEVICE
        !downloads.isInstalled(spec) -> LocalProblem.MODEL_MISSING
        else -> null
    }

    /** Deletes a model or its partial download with everything prepared from it. False while it is being used or downloaded. */
    suspend fun removeModel(spec: ModelSpec): Boolean = withContext(Dispatchers.IO) {
        RuntimeResourceGate.ifIdle {
            downloads.remove(spec).also { if (it && spec.id == ModelCatalog.gemma.id) acceleration.forget() }
        } ?: false
    }

    companion object {
        @Volatile private var instance: RuntimeServices? = null

        /** One owner for app-private model files, downloads and recording state per process. */
        fun get(context: Context): RuntimeServices = instance ?: synchronized(this) {
            instance ?: RuntimeServices(context.applicationContext).also { instance = it }
        }
    }
}
