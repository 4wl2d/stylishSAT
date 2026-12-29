package com.tomilov.stylishsat.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import com.tomilov.stylishsat.BuildConfig
import com.tomilov.stylishsat.ai.RuntimeServices
import java.io.File

internal class ApkInstaller(private val context: Context) {
    /** Whether this copy carries the signature of the APKs on GitHub. */
    val official: Boolean get() = context.packageManager.hasSigningCertificate(context.packageName,
        BuildConfig.RELEASE_CERTIFICATE.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), PackageManager.CERT_INPUT_SHA256)

    /** Copies the APK into an installation session. Android then asks the learner and compares the signatures itself. */
    fun install(apk: File, release: AppRelease) {
        val found = context.packageManager.getPackageArchiveInfo(apk.path, 0)
        check(found?.packageName == context.packageName && PackageInfoCompat.getLongVersionCode(found) == release.versionCode) { "The APK is not ${release.versionName} of this app" }
        withdraw()
        val installer = context.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
        })
        UpdateReceiver.session = id
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output, 256 * 1024) }
                session.fsync(output)
            }
            // Android adds the result to this intent, so it has to be mutable. It names the receiver, so it cannot go elsewhere.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender)
        }
    }

    /** A session left by an earlier try holds another copy of the APK. The news that it is gone says nothing about the next try. */
    fun withdraw() {
        val installer = context.packageManager.packageInstaller
        UpdateReceiver.session = PackageInstaller.SessionInfo.INVALID_ID
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
    }
}

/** Hears from Android how the installation goes and opens the system's question to the learner. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (session.let { it != null && it != intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, it) }) return
        val problem = when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                // The installer's task can still hold the settings page of an earlier update. Android would show that page instead of the question.
                question?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                if (runCatching { context.startActivity(question!!) }.isSuccess) null else InstallProblem.REFUSED
            }
            PackageInstaller.STATUS_SUCCESS -> null
            // Android reports a developer it could not verify in the same way as a learner who changed their mind.
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallProblem.REFUSED.takeIf { intent.hasExtra("android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON") }
            PackageInstaller.STATUS_FAILURE_STORAGE -> InstallProblem.STORAGE
            else -> InstallProblem.REFUSED
        }
        RuntimeServices.get(context).updates.installEnded(problem)
    }

    internal companion object {
        /** The session of the latest try. Null in a new process, which can only hear about a session it still has to finish. */
        @Volatile var session: Int? = null
    }
}
