package com.tomilov.stylishsat.update

import com.tomilov.stylishsat.BuildConfig
import com.tomilov.stylishsat.ai.DownloadProblem
import com.tomilov.stylishsat.ai.DownloadState
import com.tomilov.stylishsat.ai.ModelDownloadManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AppUpdatesTest {
    @get:Rule val temp = TemporaryFolder()
    private val apk = "the new version".toByteArray()
    private val noon = 1_800_000_000_000L

    /** Each edition reads its own entry, so the same tests run in both. */
    private val suffix = if (BuildConfig.EDITION == "fdroid") "-fdroid" else ""

    private fun provenance(name: String = "0.8.0", code: Long = 16, file: String = "stylishsat-$name.apk", bytes: Int = apk.size,
        sha: String = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }, more: String = "") =
        """{"versionName": "$name", "versionCode": $code, "commit": "c", "apk": "$file", "bytes": $bytes, "sha256": "$sha"$more, "signature": "Verifies\n",
            "fdroid": {"apk": "stylishsat-$name-fdroid.apk", "bytes": $bytes, "sha256": "$sha", "signature": "Verifies\n"}}"""

    private fun parse(text: String) = AppRelease.parse(text, "github")

    private class Connection(url: URL, private val code: Int, private val body: ByteArray) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() = Unit
        override fun getResponseCode() = code
        override fun getHeaderField(name: String): String? = null
        override fun getContentLengthLong() = body.size.toLong()
        override fun getInputStream() = ByteArrayInputStream(body)
    }

    /** GitHub as the updater sees it: what "latest" answers and one APK. */
    private inner class GitHub(var latest: String = provenance(), var code: Int = 200) {
        val asked = CopyOnWriteArrayList<String>()
        var failure: Exception? = null
        /** Set to hold back the next answer. */
        @Volatile var hold: CountDownLatch? = null
        fun connect(url: URL): HttpURLConnection {
            asked += url.toString()
            failure?.let { throw it }
            if (url.path.endsWith("provenance.json")) hold?.await(5, TimeUnit.SECONDS)
            return if (url.path.endsWith("provenance.json")) Connection(url, code, latest.toByteArray()) else Connection(url, 200, apk)
        }
        val checks get() = asked.count { it.endsWith("provenance.json") }
    }

    private class App(val updates: AppUpdates, val handed: List<Pair<String, String>>, val directory: File, val clock: LongArray, val withdrawn: AtomicInteger) {
        suspend fun until(condition: (UpdateState) -> Boolean) = withTimeout(5_000) { updates.state.first(condition) }
        suspend fun check() { updates.check(); until { !it.checking && (it.checkedAt != null || it.checkProblem != null) } }
    }

    private fun CoroutineScope.app(github: GitHub, directory: File = temp.newFolder(), installed: Long = 15, supported: Boolean = true, api: Int = 36,
        installer: (File) -> Unit = {}): App {
        val handed = CopyOnWriteArrayList<Pair<String, String>>()
        val clock = longArrayOf(noon)
        val withdrawn = AtomicInteger()
        return App(AppUpdates(directory, this, installed, supported, ModelDownloadManager(directory, this, { Long.MAX_VALUE }, connectionFactory = github::connect),
            { file, release -> installer(file); handed += release.versionName to file.readText() }, { clock[0] }, api, github::connect, withdrawn::incrementAndGet),
            handed, directory, clock, withdrawn)
    }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try { scope.block() } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun onlyAReleaseOfThisProjectIsAccepted() {
        val release = parse(provenance())!!
        assertEquals("https://github.com/4wl2d/stylishSAT/releases/download/v0.8.0/stylishsat-0.8.0.apk", release.file.url)
        assertEquals(apk.size.toLong(), release.file.sizeBytes)
        assertEquals(0, release.minSdk)
        assertEquals(31, parse(provenance(more = """, "minSdk": 31"""))!!.minSdk)
        assertNotNull(parse(provenance("0.8.0-rc.1")))
        listOf("", "[]", "{}", "Not Found", provenance("../0.8.0"), provenance("0.8"), provenance("0.8.0/../../other"), provenance(code = 0),
            provenance(file = "other.apk"), provenance(file = "stylishsat-0.9.0.apk"), provenance(bytes = 0), provenance(bytes = Int.MAX_VALUE),
            provenance(sha = "ab"), provenance(sha = "A".repeat(64))).forEach { assertNull(it, parse(it)) }
    }

    @Test fun eachEditionTakesOnlyItsOwnApk() {
        val sha = "cd".repeat(32)
        val both = """{"versionName": "0.8.0", "versionCode": 16, "apk": "stylishsat-0.8.0.apk", "bytes": 9, "sha256": "$sha",
            "fdroid": {"apk": "stylishsat-0.8.0-fdroid.apk", "bytes": 7, "sha256": "$sha", "signature": "Verifies"}}"""
        assertEquals("stylishsat-0.8.0.apk", parse(both)!!.file.fileName)
        val file = AppRelease.parse(both, "fdroid")!!.file
        assertEquals("https://github.com/4wl2d/stylishSAT/releases/download/v0.8.0/stylishsat-0.8.0-fdroid.apk", file.url)
        assertEquals(7L to sha, file.sizeBytes to file.sha256)
        assertNull("A release without an F-Droid APK", AppRelease.parse(both.substringBefore(",\n") + "}", "fdroid"))
        assertNull("The APK with the local tutor", AppRelease.parse(both.replace("-fdroid.apk", ".apk"), "fdroid"))
    }

    @Test fun aNewReleaseIsFoundDownloadedAndHandedToAndroid() = test {
        val github = GitHub()
        val app = app(github)
        assertTrue("Nothing is requested before the first check", github.asked.isEmpty())
        app.check()
        assertEquals("0.8.0", app.updates.state.value.release?.versionName)
        assertEquals("Finding a version downloads nothing", 1, github.asked.size)
        app.updates.download()
        app.until { it.downloaded }
        app.updates.install()
        withTimeout(5_000) { while (app.handed.isEmpty()) delay(5) }
        assertEquals(listOf("0.8.0" to "the new version"), app.handed)
        assertEquals(listOf(AppRelease.LATEST, "https://github.com/4wl2d/stylishSAT/releases/download/v0.8.0/stylishsat-0.8.0$suffix.apk"), github.asked)
    }

    @Test fun theSameOlderOrUnsuitableVersionIsNotOffered() = test {
        for (latest in listOf(provenance("0.7.0", 15), provenance("0.6.0", 14), provenance(more = """, "minSdk": 37"""))) {
            val app = app(GitHub(latest))
            app.check()
            assertNull(app.updates.state.value.release)
            assertEquals(noon, app.updates.state.value.checkedAt)
            assertNull(app.updates.state.value.checkProblem)
            assertEquals("A learner on an older Android is not told that this is the latest version", if ("minSdk" in latest) "0.8.0" else null, app.updates.state.value.needsLaterAndroid)
        }
    }

    @Test fun oneAnswerADayAndOneFailedTryAnHour() = test {
        val github = GitHub()
        val app = app(github)
        suspend fun reopened(after: Long): Int {
            app.clock[0] += after
            app.updates.checkIfDue()
            delay(50)
            app.until { !it.checking }
            return github.checks
        }
        github.failure = IOException("no route")
        assertEquals(1, reopened(0))
        assertEquals(DownloadProblem.NO_CONNECTION, app.updates.state.value.checkProblem)
        assertEquals(1, reopened(TimeUnit.MINUTES.toMillis(59)))
        github.failure = null
        assertEquals(2, reopened(TimeUnit.MINUTES.toMillis(1)))
        assertEquals(2, reopened(TimeUnit.HOURS.toMillis(23)))
        assertEquals(3, reopened(TimeUnit.HOURS.toMillis(1)))
        assertEquals("A clock set back does not stop the checks", 4, reopened(-TimeUnit.DAYS.toMillis(30)))
    }

    /** Android answers this way when the system denies the app the network. Uncaught, it would close the app at every start. */
    @Test fun aDeniedNetworkIsAFailedCheck() = test {
        val app = app(GitHub().apply { failure = SecurityException("Permission denied (missing INTERNET permission?)") })
        app.check()
        assertEquals(DownloadProblem.NO_CONNECTION, app.updates.state.value.checkProblem)
    }

    @Test fun anAnswerThatNamesNoReleaseCountsForTheDayAlsoAfterARestart() = test {
        val github = GitHub("Not Found", 404)
        val folder = temp.newFolder()
        app(github, folder).check()
        val again = app(github, folder)
        again.clock[0] += TimeUnit.HOURS.toMillis(23)
        again.updates.checkIfDue()
        delay(50)
        assertEquals(1, github.checks)
        again.clock[0] += TimeUnit.HOURS.toMillis(1)
        again.updates.checkIfDue()
        again.until { it.checkProblem == DownloadProblem.SERVER }
        assertEquals(2, github.checks)
    }

    @Test fun aDamagedAnswerOnTheDeviceIsNotAFinishedCheck() = test {
        val folder = temp.newFolder()
        File(folder, "latest.json").writeText(provenance().take(40))
        val app = app(GitHub(), folder)
        withTimeout(5_000) { while (folder.list()!!.isNotEmpty()) delay(5) }
        assertEquals(UpdateState(), app.updates.state.value)
        app.updates.checkIfDue()
        app.until { it.release?.versionName == "0.8.0" }
    }

    @Test fun aDownloadIsNotLostToACheckThatEndsLater() = test {
        val github = GitHub()
        val app = app(github)
        app.check()
        github.latest = provenance("0.9.0", 17)
        val hold = CountDownLatch(1).also { github.hold = it }
        app.updates.check()
        withTimeout(5_000) { while (github.checks < 2) delay(5) }
        app.updates.download()
        assertFalse(app.updates.state.value.checking)
        hold.countDown()
        app.until { it.downloaded }
        delay(50)
        assertEquals("0.8.0", app.updates.state.value.release?.versionName)
        assertTrue(app.updates.state.value.downloaded)
        // The next check finds the newer version.
        github.hold = null
        app.updates.check()
        app.until { it.release?.versionName == "0.9.0" }
    }

    @Test fun anAnswerThatNamesNoReleaseIsAProblemAndKeepsTheKnownOne() = test {
        val github = GitHub()
        val app = app(github)
        app.check()
        github.latest = "x".repeat(70_000)
        app.updates.check()
        app.until { it.checkProblem == DownloadProblem.SERVER }
        github.code = 404
        app.updates.check()
        app.until { !it.checking }
        assertEquals(DownloadProblem.SERVER, app.updates.state.value.checkProblem)
        assertEquals("0.8.0", app.updates.state.value.release?.versionName)
    }

    @Test fun aDownloadedUpdateOutlivesTheProcessAndIsDeletedOnceInstalled() = test {
        val folder = temp.newFolder()
        val first = app(GitHub(), folder)
        first.check()
        first.updates.download()
        first.until { it.downloaded }
        val offline = GitHub().apply { failure = IOException("no route") }
        app(offline, folder).until { it.downloaded && it.release?.versionName == "0.8.0" && it.checkedAt == noon }
        val updated = app(offline, folder, installed = 16)
        updated.until { it.checkedAt != null }
        assertNull(updated.updates.state.value.release)
        withTimeout(5_000) { while (folder.list()!!.toSet() != setOf("latest.json", "answered")) delay(5) }
        assertTrue(offline.asked.isEmpty())
    }

    @Test fun aNewerReleaseReplacesTheDownloadedOne() = test {
        val github = GitHub()
        val app = app(github)
        app.check()
        app.updates.download()
        app.until { it.downloaded }
        github.latest = provenance("0.9.0", 17)
        app.updates.check()
        app.until { it.release?.versionName == "0.9.0" }
        assertFalse(app.updates.state.value.downloaded)
        assertFalse(File(app.directory, "stylishsat-0.8.0$suffix.apk").exists())
    }

    @Test fun aDamagedFileIsNeverHandedOver() = test {
        val github = GitHub(provenance(sha = "ab".repeat(32)))
        val app = app(github)
        app.check()
        app.updates.download()
        app.until { (it.download as? DownloadState.Failed)?.problem == DownloadProblem.DAMAGED }
        assertFalse(app.updates.state.value.downloaded)
        app.updates.install()
        app.until { it.installProblem == InstallProblem.REFUSED && !it.preparing }
        assertTrue(app.handed.isEmpty())
        // The next version starts without the old one's troubles.
        github.latest = provenance("0.9.0", 17)
        app.updates.check()
        val next = app.until { it.release?.versionName == "0.9.0" }
        assertNull(next.installProblem)
        assertEquals(DownloadState.Idle, next.download)
    }

    @Test fun turningUpdatesOffDeletesWhatWasFound() = test {
        val github = GitHub()
        val app = app(github)
        app.check()
        app.updates.download()
        app.until { it.downloaded }
        app.updates.forget()
        app.until { it.release == null && it.checkedAt == null }
        withTimeout(5_000) { while (app.directory.exists()) delay(5) }
        assertEquals("Android gives back its copy of the file", 1, app.withdrawn.get())
        // Whatever Android says about it now concerns nobody.
        app.updates.installEnded(InstallProblem.REFUSED)
        assertNull(app.updates.state.value.installProblem)
        // Allowed again: the next check starts from nothing.
        app.check()
        assertEquals("0.8.0", app.updates.state.value.release?.versionName)
        assertFalse(app.updates.state.value.downloaded)
    }

    @Test fun aCopySignedWithAnotherKeyNeverAsksGitHub() = test {
        val github = GitHub()
        val app = app(github, supported = false)
        app.updates.checkIfDue()
        app.updates.check()
        delay(50)
        assertTrue(github.asked.isEmpty())
        assertEquals(UpdateState(), app.updates.state.value)
    }

    @Test fun androidsRefusalIsToldAndCanBeTriedAgain() = test {
        val answers = ArrayDeque(listOf(IOException("Requested internal only, but not enough space"), IOException("write failed: ENOSPC (No space left on device)"),
            IllegalStateException("The APK is not 0.8.0 of this app"), SecurityException("User restriction prevents installing")))
        val app = app(GitHub(), installer = { throw answers.removeFirst() })
        app.check()
        app.updates.download()
        app.until { it.downloaded }
        for (expected in listOf(InstallProblem.STORAGE, InstallProblem.STORAGE, InstallProblem.REFUSED, InstallProblem.REFUSED)) {
            app.updates.install()
            app.until { !it.preparing && it.installProblem != null }
            assertEquals(expected, app.updates.state.value.installProblem)
        }
        app.updates.installEnded(null)
        assertNull(app.updates.state.value.installProblem)
        assertTrue("The file stays for another try", app.updates.state.value.downloaded)
    }
}
