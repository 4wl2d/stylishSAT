package com.tomilov.stylishsat.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(val modelId: String, val downloadedBytes: Long, val totalBytes: Long) : DownloadState
    data class Verifying(val modelId: String) : DownloadState
    data class Installed(val modelId: String) : DownloadState
    data class Paused(val modelId: String) : DownloadState
    data class Failed(val modelId: String, val message: String, val problem: DownloadProblem = DownloadProblem.SERVER,
        val neededBytes: Long = 0, val freeBytes: Long = 0) : DownloadState
}

/** What the learner can do something about. The technical message stays in [DownloadState.Failed.message]. */
enum class DownloadProblem { NO_CONNECTION, SERVER, STORAGE, DAMAGED }

/** True on mobile data and on Wi-Fi marked as limited. Without any connection there is nothing to warn about. */
private fun meteredNetwork(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val network = connectivity.activeNetwork ?: return false
    return connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
}

/** Android's own name for the client would tell the server the phone's model and system version. */
internal fun openNeutral(url: URL): HttpURLConnection = (url.openConnection() as HttpURLConnection).apply { setRequestProperty("User-Agent", "StylishSAT") }

private class DownloadException(val problem: DownloadProblem, message: String, val neededBytes: Long = 0, val freeBytes: Long = 0) : IOException(message)

/** Files stay private and excluded from backup. A .part file is never usable as a model. */
class ModelDownloadManager internal constructor(
    private val directory: File,
    private val scope: CoroutineScope,
    // Keep the reserve in free app-available bytes. Never count reclaimable caches as already free.
    private val available: (File) -> Long = { StatFs(it.absolutePath).availableBytes },
    /** True when downloading may use up a data plan. */
    val metered: () -> Boolean = { false },
    private val retryDelayMillis: Long = 2_000,
    /** What has to stay free besides the file itself. */
    private val reserve: (ModelSpec) -> Long = { SPACE_RESERVE },
    private val connectionFactory: (URL) -> HttpURLConnection,
) {
    constructor(context: Context, scope: CoroutineScope, directory: File = File(context.noBackupFilesDir, "models"), reserve: (ModelSpec) -> Long = { SPACE_RESERVE }) :
        this(directory, scope, metered = { meteredNetwork(context) }, reserve = reserve, connectionFactory = ::openNeutral)
    private val mutableState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = mutableState.asStateFlow()
    private val installMutex = Mutex()
    private var job: Job? = null
    @Volatile private var activeConnection: HttpURLConnection? = null

    fun modelFile(spec: ModelSpec): File? = File(directory, spec.fileName).takeIf {
        it.isFile && it.length() == spec.sizeBytes &&
            runCatching { receipt(spec).readText() == spec.sha256 }.getOrDefault(false)
    }

    fun isInstalled(spec: ModelSpec): Boolean = modelFile(spec) != null

    /** Bytes kept from an unfinished download; the next start continues after them. */
    fun partialBytes(spec: ModelSpec): Long = partFile(spec).length().coerceAtMost(spec.sizeBytes)

    /** Deletes the model or its partial download and nothing else. Refused while any model is being downloaded or checked. */
    internal fun remove(spec: ModelSpec): Boolean {
        if (!installMutex.tryLock()) return false
        try {
            // The receipt goes first: whatever remains after an interruption is then never taken for an installed model.
            listOf(receipt(spec), receiptPart(spec), partFile(spec), File(directory, spec.fileName)).forEach { it.delete() }
            mutableState.value = DownloadState.Idle
            return true
        } finally { installMutex.unlock() }
    }

    @Synchronized fun start(spec: ModelSpec) {
        val previous = job
        val settled = mutableState.value is DownloadState.Installed || mutableState.value is DownloadState.Failed
        if (previous?.isActive == true && !settled) return
        job = scope.launch(Dispatchers.IO) {
            try {
                // StateFlow can deliver Installed/Paused before the previous coroutine's
                // final stack unwinds. Wait for its cleanup before starting another transfer.
                previous?.join()
                installMutex.withLock { downloadAndInstall(spec) }
                mutableState.value = DownloadState.Installed(spec.id)
            } catch (cancelled: CancellationException) {
                mutableState.value = DownloadState.Paused(spec.id)
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = if (!currentCoroutineContext().isActiveCompat()) DownloadState.Paused(spec.id)
                else failed(spec, error)
            }
        }
    }

    private fun failed(spec: ModelSpec, error: Exception): DownloadState.Failed {
        val message = error.message ?: "Download failed. Resume to retry."
        return when {
            error is DownloadException -> DownloadState.Failed(spec.id, message, error.problem, error.neededBytes, error.freeBytes)
            "ENOSPC" in message -> DownloadState.Failed(spec.id, message, DownloadProblem.STORAGE, spec.sizeBytes - partialBytes(spec) + reserve(spec), available(directory))
            error is IOException -> DownloadState.Failed(spec.id, message, DownloadProblem.NO_CONNECTION)
            else -> DownloadState.Failed(spec.id, message, DownloadProblem.SERVER)
        }
    }

    fun cancel() {
        job?.cancel()
        activeConnection?.disconnect()
    }

    /** For explicitly selected local files and reproducible device QA; always verifies full bytes. */
    suspend fun installLocal(spec: ModelSpec, source: File) = withContext(Dispatchers.IO) {
        installMutex.withLock {
            directory.mkdirs()
            val part = partFile(spec)
            require(source.canonicalFile != part.canonicalFile) { "Choose a source outside the installer staging file" }
            if (available(directory) < spec.sizeBytes + reserve(spec)) throw IOException("Not enough free storage")
            source.inputStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var count = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        if (count > spec.sizeBytes) throw IOException("Model exceeds its expected size")
                        output.write(buffer, 0, n)
                    }
                    output.fd.sync()
                }
            }
            verifyAndPublish(spec, part)
            mutableState.value = DownloadState.Installed(spec.id)
        }
    }

    private suspend fun downloadAndInstall(spec: ModelSpec) {
        if (isInstalled(spec)) return
        directory.mkdirs()
        val installed = File(directory, spec.fileName)
        if (installed.isFile && installed.length() == spec.sizeBytes && !receipt(spec).exists()) {
            // Recover an interrupted atomic install without downloading another multi-GB copy.
            verifyAndPublish(spec, installed)
            return
        }
        val part = partFile(spec)
        if (part.length() > spec.sizeBytes) RandomAccessFile(part, "rw").use { it.setLength(0) }
        // A dropped connection continues by itself a few times. A server that never answered is left to the learner.
        val agreedToMetered = metered()
        var drops = 0
        while (part.length() < spec.sizeBytes) {
            var receiving = drops > 0
            try {
                transfer(spec, part) { receiving = true }
                break
            } catch (dropped: IOException) {
                currentCoroutineContext().ensureActive()
                if (dropped is DownloadException || "ENOSPC" in dropped.message.orEmpty() || !receiving || ++drops > MAX_RETRIES) throw dropped
                delay(retryDelayMillis * drops)
                // Losing Wi-Fi must not quietly move gigabytes to mobile data. The next start asks first.
                if (metered() && !agreedToMetered) throw dropped
            }
        }
        verifyAndPublish(spec, part)
    }

    private suspend fun transfer(spec: ModelSpec, part: File, receiving: () -> Unit) {
        var offset = part.length()
        val needed = spec.sizeBytes - offset + reserve(spec)
        val free = available(directory)
        if (free < needed) throw DownloadException(DownloadProblem.STORAGE, "Not enough free storage for ${spec.name}; free space and resume.", needed, free)
        mutableState.value = DownloadState.Downloading(spec.id, offset, spec.sizeBytes)
        val connection = openConnection(spec.url, offset)
        try {
            val code = connection.responseCode
            if (code == 200) offset = 0 // Server ignored Range: safely replace, never append a full response.
            else if (code == 206) validateRange(connection.getHeaderField("Content-Range"), offset, spec.sizeBytes)
            else throw DownloadException(DownloadProblem.SERVER, "Model server returned HTTP $code. Resume to retry.")
            val responseBytes = connection.contentLengthLong
            if (responseBytes >= 0 && responseBytes != spec.sizeBytes - offset) {
                throw DownloadException(DownloadProblem.SERVER, "Unexpected model response size")
            }
            RandomAccessFile(part, "rw").use { output ->
                if (offset == 0L) output.setLength(0)
                output.seek(offset)
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var lastUpdate = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        receiving()
                        if (offset + read > spec.sizeBytes) throw DownloadException(DownloadProblem.SERVER, "Model download exceeded expected size")
                        output.write(buffer, 0, read)
                        offset += read
                        val now = System.nanoTime()
                        if (now - lastUpdate > 200_000_000L) {
                            mutableState.value = DownloadState.Downloading(spec.id, offset, spec.sizeBytes)
                            lastUpdate = now
                        }
                    }
                    output.fd.sync()
                }
            }
            if (offset < spec.sizeBytes) throw EOFException("The connection closed before the whole model arrived")
        } finally {
            connection.disconnect()
            activeConnection = null
        }
    }

    private suspend fun verifyAndPublish(spec: ModelSpec, part: File) {
        mutableState.value = DownloadState.Verifying(spec.id)
        if (part.length() != spec.sizeBytes) throw IOException("Download interrupted. Resume to finish.")
        val digest = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != spec.sha256) {
            // Only our replaceable download staging file is discarded, never a prior installed model.
            if (part.name == "${spec.fileName}.part") part.delete()
            throw DownloadException(DownloadProblem.DAMAGED, "SHA-256 mismatch. The download was rejected; download again.")
        }
        currentCoroutineContext().ensureActive()
        val target = File(directory, spec.fileName)
        if (part.canonicalFile != target.canonicalFile) {
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
        val receiptPart = receiptPart(spec)
        receiptPart.outputStream().use { it.write(spec.sha256.toByteArray()); it.fd.sync() }
        Files.move(receiptPart.toPath(), receipt(spec).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun partFile(spec: ModelSpec) = File(directory, "${spec.fileName}.part")
    private fun receipt(spec: ModelSpec) = File(directory, "${spec.fileName}.sha256")
    private fun receiptPart(spec: ModelSpec) = File(directory, "${spec.fileName}.sha256.part")

    private suspend fun openConnection(source: String, offset: Long): HttpURLConnection {
        var url = URL(source)
        repeat(6) {
            currentCoroutineContext().ensureActive()
            require(url.protocol == "https") { "Only HTTPS model downloads are allowed" }
            val connection = connectionFactory(url)
            activeConnection = connection
            var transferred = false
            try {
                connection.connectTimeout = 20_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
                currentCoroutineContext().ensureActive()
                val code = connection.responseCode
                if (code !in listOf(301, 302, 303, 307, 308)) {
                    currentCoroutineContext().ensureActive()
                    transferred = true // downloadAndInstall's finally now owns this hop.
                    return connection
                }
                val next = connection.getHeaderField("Location") ?: throw DownloadException(DownloadProblem.SERVER, "Missing redirect location")
                url = URL(url, next)
            } finally {
                if (!transferred) {
                    connection.disconnect()
                    activeConnection = null
                }
            }
        }
        throw DownloadException(DownloadProblem.SERVER, "Too many model server redirects")
    }

    companion object {
        private const val BUFFER_SIZE = 256 * 1024
        internal const val SPACE_RESERVE = 256L * 1024 * 1024
        private const val MAX_RETRIES = 3
        internal fun validateRange(header: String?, offset: Long, expectedSize: Long) {
            val match = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(header.orEmpty())
                ?: throw DownloadException(DownloadProblem.SERVER, "Invalid resume response")
            val (start, end, total) = match.destructured
            if (start.toLong() != offset || total.toLong() != expectedSize || end.toLong() != expectedSize - 1) {
                throw DownloadException(DownloadProblem.SERVER, "Resume range does not match the expected model")
            }
        }
    }
}

private fun kotlin.coroutines.CoroutineContext.isActiveCompat() = this[Job]?.isActive != false
