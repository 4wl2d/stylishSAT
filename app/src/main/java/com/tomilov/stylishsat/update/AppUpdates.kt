package com.tomilov.stylishsat.update

import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.tomilov.stylishsat.ai.DownloadProblem
import com.tomilov.stylishsat.ai.DownloadState
import com.tomilov.stylishsat.ai.ModelDownloadManager
import com.tomilov.stylishsat.ai.openNeutral
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

/** Why Android did not install the update. A learner who changes their mind is not a problem. */
enum class InstallProblem { REFUSED, STORAGE }

data class UpdateState(
    /** The latest release if it is newer than this app and runs on this version of Android. */
    val release: AppRelease? = null,
    /** The name of the latest release if only a later version of Android can run it. */
    val needsLaterAndroid: String? = null,
    /** When GitHub last named the latest release. */
    val checkedAt: Long? = null,
    val checking: Boolean = false,
    val checkProblem: DownloadProblem? = null,
    val download: DownloadState = DownloadState.Idle,
    val partialBytes: Long = 0,
    /** The whole APK is on the device and matches its checksum. */
    val downloaded: Boolean = false,
    val preparing: Boolean = false,
    val installProblem: InstallProblem? = null,
) {
    val downloading get() = download is DownloadState.Downloading || download is DownloadState.Verifying
}

/**
 * Finds the latest release on GitHub, downloads its APK and hands it to Android, which asks the learner and accepts only
 * a file signed like the installed app. The screens call this only after the learner has allowed it in Settings.
 */
class AppUpdates internal constructor(
    private val directory: File,
    private val scope: CoroutineScope,
    private val installedCode: Long,
    /** False for a copy signed with another key: Android would refuse the APK from GitHub, so there is nothing to look for. */
    val supported: Boolean,
    private val downloads: ModelDownloadManager,
    private val installer: (File, AppRelease) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val api: Int = Build.VERSION.SDK_INT,
    private val connect: (URL) -> HttpURLConnection,
    /** Takes back a file that Android holds for an installation. */
    private val withdraw: () -> Unit = {},
) {
    private val latest = File(directory, "latest.json")
    /** Empty. Its date is the time of GitHub's last answer, usable or not. */
    private val answered = File(directory, "answered")
    private val mutableState = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()
    /** True when downloading may use up a data plan. */
    val metered get() = downloads.metered()
    @Volatile private var check: Job? = null
    @Volatile private var triedAt: Long? = null

    init {
        if (supported) scope.launch(Dispatchers.IO) {
            synchronized(this@AppUpdates) { refresh() }
            downloads.state.collect { download ->
                val moving = download is DownloadState.Downloading || download is DownloadState.Verifying
                mutableState.update { if (moving) it.copy(download = download, downloaded = false) else it.copy(download = download).withFiles() }
            }
        }
    }

    /** At most one answer from GitHub a day. Without an answer the next try waits an hour, so reopening the app does not repeat it. */
    fun checkIfDue() {
        val time = now()
        fun recent(moment: Long?, span: Long) = moment != null && time - moment in 0 until span
        if (!recent(answered.lastModified().takeIf { it > 0 }, DAY) && !recent(triedAt, HOUR)) check()
    }

    @Synchronized fun check() {
        if (!supported || state.value.downloading || state.value.preparing) return
        if (mutableState.getAndUpdate { it.copy(checking = true, checkProblem = null) }.checking) return
        triedAt = now()
        check = scope.launch(Dispatchers.IO) {
            // Not only an IOException: a phone that denies the app the network answers with a SecurityException.
            val answer = try { fetch() } catch (_: Exception) { null }
            synchronized(this@AppUpdates) {
                ensureActive()
                val problem = if (answer == null) DownloadProblem.NO_CONNECTION else keep(answer)
                mutableState.update { it.copy(checking = false, checkProblem = problem) }
            }
        }
    }

    /** A check that ended later could replace the release and delete its file, so a download or an installation stops it. */
    private fun stopCheck() {
        check?.cancel()
        mutableState.update { it.copy(checking = false) }
    }

    @Synchronized fun download() {
        val release = state.value.release ?: return
        stopCheck()
        mutableState.update { it.copy(installProblem = null) }
        downloads.start(release.file)
    }

    fun pause() = downloads.cancel()

    @Synchronized fun install() {
        val release = state.value.release ?: return
        if (mutableState.getAndUpdate { it.copy(preparing = true, installProblem = null) }.preparing) return
        stopCheck()
        scope.launch(Dispatchers.IO) {
            val problem = runCatching { installer(checkNotNull(downloads.modelFile(release.file)), release) }.exceptionOrNull()
            // Android has several messages for a full device. All come as an IOException, and its other refusals do not.
            if (problem != null) installEnded(if (problem is IOException) InstallProblem.STORAGE else InstallProblem.REFUSED)
        }
    }

    /** Android has asked the learner or has given up. After a finished installation the old process is already gone. */
    internal fun installEnded(problem: InstallProblem?) {
        mutableState.update { it.copy(preparing = false, installProblem = problem.takeIf { _ -> it.release != null }).withFiles() }
    }

    /** The learner has turned updates off: nothing that was found or downloaded stays. */
    @Synchronized fun forget() {
        stopCheck()
        downloads.cancel()
        triedAt = null
        mutableState.value = UpdateState()
        scope.launch(Dispatchers.IO) {
            downloads.state.first { it !is DownloadState.Downloading && it !is DownloadState.Verifying }
            withdraw()
            directory.deleteRecursively()
        }
    }

    /** Every answer counts for the day. One that names no release leaves the known release in place. */
    private fun keep(answer: String): DownloadProblem? = try {
        directory.mkdirs()
        answered.writeText("")
        answered.setLastModified(now())
        if (AppRelease.parse(answer) == null) DownloadProblem.SERVER else {
            val part = File(directory, "latest.json.part")
            part.writeText(answer)
            part.setLastModified(now())
            Files.move(part.toPath(), latest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            refresh()
            null
        }
    } catch (_: IOException) { DownloadProblem.STORAGE }

    /** Reads what the last check found. Files of any other version, such as the one just installed, are deleted. */
    private fun refresh() {
        val found = runCatching { AppRelease.parse(latest.readText()) }.getOrNull()
        val newer = found?.takeIf { it.versionCode > installedCode }
        val release = newer?.takeIf { it.minSdk <= api }
        val kept = listOf(answered, latest.takeIf { found != null })
        directory.listFiles()?.forEach { if (it !in kept && (release == null || !it.name.startsWith(release.file.fileName))) it.delete() }
        mutableState.update {
            // What went wrong with the previous version says nothing about this one.
            val known = if (it.release == release) it else it.copy(download = DownloadState.Idle, installProblem = null)
            known.copy(release = release, needsLaterAndroid = newer?.versionName.takeIf { release == null },
                checkedAt = latest.lastModified().takeIf { found != null }).withFiles()
        }
    }

    private fun UpdateState.withFiles() = copy(downloaded = release != null && downloads.isInstalled(release.file),
        partialBytes = release?.let { downloads.partialBytes(it.file) } ?: 0)

    /** GitHub sends the address of the file as a redirect; [HttpURLConnection] never follows one from HTTPS to plain HTTP. */
    private fun fetch(): String {
        val connection = connect(URL(AppRelease.LATEST))
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            if (connection.responseCode != 200) return ""
            connection.inputStream.use { input ->
                val buffer = ByteArray(LIMIT)
                var size = 0
                while (size < LIMIT) {
                    val read = input.read(buffer, size, LIMIT - size)
                    if (read < 0) return String(buffer, 0, size)
                    size += read
                }
                return ""
            }
        } finally { connection.disconnect() }
    }

    internal companion object {
        private const val LIMIT = 64 * 1024
        private val HOUR = TimeUnit.HOURS.toMillis(1)
        private val DAY = TimeUnit.DAYS.toMillis(1)

        fun create(context: Context, scope: CoroutineScope): AppUpdates {
            val directory = File(context.noBackupFilesDir, "updates")
            val installer = ApkInstaller(context)
            val app = context.packageManager.getPackageInfo(context.packageName, 0)
            return AppUpdates(directory, scope, PackageInfoCompat.getLongVersionCode(app), installer.official,
                // Android copies the APK before it installs it, and refuses when less than about 500 MB would stay free.
                ModelDownloadManager(context, scope, directory, reserve = { it.sizeBytes + 2 * ModelDownloadManager.SPACE_RESERVE }),
                installer::install, connect = ::openNeutral, withdraw = installer::withdraw)
        }
    }
}
