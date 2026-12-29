package com.tomilov.stylishsat.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.BuildConfig
import com.tomilov.stylishsat.ai.ModelDownloadManager
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.Exam
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.update.AppUpdates
import com.tomilov.stylishsat.update.InstallProblem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList

/** The real screens and updater against a GitHub that lives in this file. Nothing reaches the network or Android's installer. */
class UpdatesUiDeviceTest : StudyUiTest() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val asked = CopyOnWriteArrayList<String>()
    private val handed = CopyOnWriteArrayList<String>()
    private val apk = "the new version".toByteArray()
    private val folder by lazy { File(compose.activity.cacheDir, "updates-${System.nanoTime()}") }
    private lateinit var updates: AppUpdates

    private inner class Connection(url: URL, private val body: ByteArray) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() = Unit
        override fun getResponseCode() = 200
        override fun getHeaderField(name: String): String? = null
        override fun getContentLengthLong() = body.size.toLong()
        override fun getInputStream() = ByteArrayInputStream(body)
    }

    @Volatile private var offline = false

    private fun github(url: URL): HttpURLConnection {
        asked += url.path.substringAfterLast('/')
        if (offline) throw IOException("no route")
        val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        val file = """"bytes": ${apk.size}, "sha256": "$sha""""
        return Connection(url, if (!url.path.endsWith("provenance.json")) apk else
            """{"versionName": "9.8.7", "versionCode": 2000000000, "apk": "stylishsat-9.8.7.apk", $file, "fdroid": {"apk": "stylishsat-9.8.7-fdroid.apk", $file}}""".toByteArray())
    }

    private fun start(allowed: Boolean?, language: Language = Language.EN, supported: Boolean = true, dark: Boolean = false, scale: Float = 1f, size: DpSize? = null) {
        updates = AppUpdates(folder, scope, BuildConfig.VERSION_CODE.toLong(), supported, ModelDownloadManager(folder, scope, { Long.MAX_VALUE }, connectionFactory = ::github),
            { file, _ -> handed += file.readText() }, connect = ::github)
        open(Settings(Exam.SAT, language, onboarded = true, reduceMotion = true, checkUpdates = allowed), dark, scale, size, updates = updates)
        // The activity does this whenever the app comes to the front.
        if (allowed == true) updates.checkIfDue()
    }

    @After fun removeFiles() {
        runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }
        folder.deleteRecursively()
    }

    private fun section(): SemanticsNodeInteraction = text("APP UPDATES").performScrollTo()

    @Test fun nothingIsRequestedUntilTheLearnerAllowsIt() {
        start(allowed = null)
        described("Settings").performClick()
        section()
        text("Get updates from GitHub?").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("skip its checks", substring = true)).performScrollTo().assertIsDisplayed()
        // Saying no is as easy as saying yes: the same size, side by side.
        val no = compose.onNodeWithText("No, thanks").performScrollTo().getUnclippedBoundsInRoot()
        val yes = compose.onNodeWithText("Allow").getUnclippedBoundsInRoot()
        assertEquals(no.top, yes.top)
        assertEquals(no.bottom, yes.bottom)
        assertEquals((no.right - no.left).value, (yes.right - yes.left).value, 1f)
        tap("No, thanks")
        assertEquals(false, state.settings.checkUpdates)
        compose.onNode(isToggleable() and hasText("Look for updates on GitHub", substring = true)).performScrollTo().assertIsOff()
        absent("Get updates from GitHub?")
        assertTrue("Nothing was asked of GitHub: $asked", asked.isEmpty())
    }

    @Test fun anAllowedCheckLeadsFromTheBannerToAndroidsInstaller() {
        start(allowed = null)
        described("Settings").performClick()
        section()
        tap("Allow", scroll = true)
        // The page goes to the banner by itself.
        text("9.8.7 is ready to install").assertIsDisplayed()
        assertEquals(listOf("provenance.json"), asked.toList())
        described("Back").performClick()
        described("Settings, update available").assertIsDisplayed().performClick()
        compose.onNode(hasText("Install, ", substring = true)).performScrollTo().performClick()
        // Another connection than an unlimited one asks first.
        if (updates.metered) tap("Download")
        compose.waitUntil(15_000) { handed.isNotEmpty() }
        assertEquals(listOf("the new version"), handed.toList())
        // Android asked, and the learner said no: the file is kept and the button starts over without a download.
        updates.installEnded(null)
        tap("Install", scroll = true)
        compose.waitUntil(15_000) { handed.size == 2 }
        updates.installEnded(InstallProblem.REFUSED)
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Android did not install the update.", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("One check and one download", 2, asked.size)
    }

    @Test fun turningItOffRemovesTheBannerAndTheFiles() {
        start(allowed = true)
        described("Settings, update available").performClick()
        text("9.8.7 is ready to install").assertIsDisplayed()
        compose.onNode(isToggleable() and hasText("Look for updates on GitHub", substring = true)).performScrollTo().assertIsOn().performClick()
        compose.waitUntil(15_000) { !folder.exists() }
        assertEquals(false, state.settings.checkUpdates)
        absent("9.8.7 is ready to install")
        described("Back").performClick()
        described("Settings").assertIsDisplayed()
    }

    @Test fun theRussianQuestionIsNotCutByLargeText() = theQuestionFits(2f)

    @Test fun theRussianQuestionIsNotCutByLargerText() = theQuestionFits(1.5f)

    private fun theQuestionFits(scale: Float) {
        start(allowed = null, language = Language.RU, scale = scale, size = DpSize(320.dp, 640.dp))
        described("Настройки").performClick()
        for (answer in listOf("Нет, спасибо", "Разрешить")) {
            val layouts = mutableListOf<TextLayoutResult>()
            text(answer).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(answer, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse(answer, layouts.single().run { didOverflowHeight || (0 until lineCount).any(::isLineEllipsized) })
        }
    }

    @Test fun theRussianBannerFitsASmallDarkWindowWithLargeText() {
        start(allowed = true, language = Language.RU, dark = true, scale = 2f, size = DpSize(320.dp, 640.dp))
        described("Настройки, есть обновление").performClick()
        text("Версия 9.8.7 готова к установке").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Установить, ", substring = true)).performScrollTo().assertIsDisplayed().assertHasClickAction()
        text("Что нового ↗").performScrollTo().assertIsDisplayed()
    }

    @Test fun turningItOnLaterLeadsToTheBannerAndAFailedCheckStaysInPlace() {
        start(allowed = false)
        described("Settings").performClick()
        compose.onNode(isToggleable() and hasText("Look for updates on GitHub", substring = true)).performScrollTo().performClick()
        compose.waitUntil(15_000) { updates.state.value.release != null }
        text("9.8.7 is ready to install").assertIsDisplayed()
        offline = true
        tap("Check now", scroll = true)
        text("No connection to GitHub. Try again later.").assertIsDisplayed()
        compose.onNodeWithText("9.8.7 is ready to install").assertIsNotDisplayed()
    }

    @Test fun aCopySignedWithAnotherKeyIsNotOfferedUpdates() {
        start(allowed = true, supported = false)
        described("Settings").performClick()
        section()
        compose.onNode(hasText("signed with another key", substring = true)).performScrollTo().assertIsDisplayed()
        absent("Check now")
        assertTrue(asked.isEmpty())
    }
}
