package com.tomilov.stylishsat.ui

import android.media.MediaPlayer
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import com.tomilov.stylishsat.MainActivity
import com.tomilov.stylishsat.domain.AudioProgress
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.domain.TranscriptSegment
import com.tomilov.stylishsat.speech.RecordingPlayback
import com.tomilov.stylishsat.speech.WaveAudio
import com.tomilov.stylishsat.ui.screens.ClipPlayer
import com.tomilov.stylishsat.ui.screens.ListeningPlayer
import com.tomilov.stylishsat.ui.screens.SectionAudio
import com.tomilov.stylishsat.ui.theme.StylishSATTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileDescriptor
import java.io.IOException

/** Real Android MediaPlayers, with faults injected before each preparation step. */
class ListeningPlayerDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val audio = "audio/compact/listening-voices/listening-a-theatre.ogg"

    private class ProbePlayer(private val failure: String? = null) : MediaPlayer() {
        var releases = 0
        var starts = 0
        var pauses = 0
        var errorCallback: OnErrorListener? = null
        var completionCallback: OnCompletionListener? = null
        private fun fail(step: String) { if (failure == step) throw IOException("injected $step") }
        override fun setDataSource(fd: FileDescriptor, offset: Long, length: Long) {
            fail("source"); super.setDataSource(fd, offset, length)
        }
        override fun setOnCompletionListener(listener: OnCompletionListener?) {
            if (listener != null) fail("completion")
            completionCallback = listener
            super.setOnCompletionListener(listener)
        }
        override fun setOnErrorListener(listener: OnErrorListener?) {
            if (listener != null) fail("error-listener")
            errorCallback = listener
            super.setOnErrorListener(listener)
        }
        override fun prepare() { fail("prepare"); super.prepare() }
        override fun start() { fail("start"); super.start(); starts++ }
        override fun pause() { fail("pause"); super.pause(); pauses++ }
        override fun release() { releases++; super.release() }
    }

    private fun show(path: String = audio, create: () -> MediaPlayer) {
        compose.runOnUiThread {
            compose.activity.setContent { StylishSATTheme { ListeningPlayer(path, Language.EN, createPlayer = create) } }
        }
        compose.waitForIdle()
    }

    private fun dispose() {
        compose.runOnUiThread { compose.activity.setContent {} }
        compose.waitForIdle()
    }

    private fun failureThenRetry(step: String) {
        val players = mutableListOf<ProbePlayer>()
        show { ProbePlayer(if (players.isEmpty()) step else null).also(players::add) }
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.runOnIdle { assertEquals(1, players.single().releases); assertEquals(0, players.single().starts) }
        compose.onNodeWithText("Audio could not play. Try again.").assertExists()
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.onNodeWithContentDescription("Pause audio").assertExists()
        compose.onNodeWithText("Audio could not play. Try again.").assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, players.size); assertEquals(0, players.last().releases); assertTrue(players.last().isPlaying) }
        dispose()
        assertEquals(listOf(1, 1), players.map { it.releases })
    }

    @Test fun sourceFailureReleasesAndCanRetry() = failureThenRetry("source")
    @Test fun completionListenerFailureReleasesAndCanRetry() = failureThenRetry("completion")
    @Test fun errorListenerFailureReleasesAndCanRetry() = failureThenRetry("error-listener")
    @Test fun prepareFailureReleasesAndCanRetry() = failureThenRetry("prepare")

    @Test fun startFailureReleasesAndCanRetry() = failureThenRetry("start")

    @Test fun missingAssetReleasesTheUnpublishedPlayer() {
        lateinit var player: ProbePlayer
        show("audio/no-such-fixture.wav") { ProbePlayer().also { player = it } }
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.runOnIdle { assertEquals(1, player.releases) }
        dispose()
        assertEquals(1, player.releases)
        lateinit var valid: ProbePlayer
        show { ProbePlayer().also { valid = it } }
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.runOnIdle { assertTrue(valid.isPlaying) }
        dispose()
        assertEquals(1, valid.releases)
    }

    @Test fun playPauseResumeStopAndDisposeKeepOneOwner() {
        lateinit var player: ProbePlayer
        show { ProbePlayer().also { player = it } }
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.onNodeWithContentDescription("Pause audio").performClick()
        compose.runOnIdle { assertFalse(player.isPlaying); assertEquals(1, player.pauses); assertEquals(0, player.releases) }
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.runOnIdle { assertTrue(player.isPlaying); assertEquals(2, player.starts) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(player.isPlaying)
        assertEquals(2, player.pauses)
        assertEquals(0, player.releases)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.runOnIdle { assertTrue(player.isPlaying); assertEquals(3, player.starts) }
        dispose()
        assertEquals(1, player.releases)
    }

    @Test fun lateCallbacksCannotStopTheReplacementPlayer() {
        val players = mutableListOf<ProbePlayer>()
        show { ProbePlayer().also(players::add) }
        compose.onNodeWithContentDescription("Play audio").performClick()
        val failed = players.single()
        val error = checkNotNull(failed.errorCallback)
        val complete = checkNotNull(failed.completionCallback)
        compose.runOnIdle { error.onError(failed, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0) }
        compose.onNodeWithText("Audio could not play. Try again.").assertExists()
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.runOnIdle {
            error.onError(failed, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
            complete.onCompletion(failed)
            assertEquals(1, failed.releases)
            assertTrue(players.last().isPlaying)
        }
        compose.onNodeWithContentDescription("Pause audio").assertExists()
        compose.onNodeWithText("Audio could not play. Try again.").assertDoesNotExist()
        dispose()
        assertEquals(listOf(1, 1), players.map { it.releases })
    }

    @Test fun failedPauseReleasesInsteadOfCrashingOnStop() {
        val players = mutableListOf<ProbePlayer>()
        show { ProbePlayer(if (players.isEmpty()) "pause" else null).also(players::add) }
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals(1, players.single().releases)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Audio could not play. Try again.").assertExists()
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.onNodeWithContentDescription("Pause audio").assertExists()
        dispose()
        assertEquals(listOf(1, 1), players.map { it.releases })
    }

    @Test fun practiceCanRewindChangeSpeedAndLoopASegmentWithoutStartingOnSeek() {
        compose.runOnUiThread {
            val positions = mutableListOf<Long>()
            val player = ClipPlayer(compose.activity, audio) { ms, _ -> positions.add(ms) }
            try {
                player.seek(15_000)
                player.rewind()
                player.changeSpeed(0.75f)
                assertFalse(player.playing)
                assertEquals(listOf(15_000L, 5_000L), positions)
                assertEquals(0.75f, player.speed, 0f)
                val segment = TranscriptSegment(2_000, 4_000, "Test cue")
                player.toggleLoop()
                player.playSegment(segment)
                assertTrue(player.playing)
                assertTrue(player.loop)
                assertEquals(segment, player.segment)
                assertEquals(2_000L, player.positionMs)
                player.toggleLoop()
                assertFalse(player.loop)
                assertNull(player.segment)
            } finally { player.release() }
            assertFalse(player.playing)
        }
    }

    @Test fun startingAnotherClipInterruptsBothActiveAndPreparingPlayback() {
        val file = File.createTempFile("playback-", ".wav", compose.activity.cacheDir)
        try {
            file.writeBytes(WaveAudio.header(32000) + ByteArray(32000))
            compose.runOnUiThread {
                val first = ClipPlayer(compose.activity, audio)
                val second = ClipPlayer(compose.activity, audio)
                val take = ProbePlayer()
                val playback = RecordingPlayback { take }
                val errors = mutableListOf<String>()
                try {
                    first.play()
                    assertTrue(first.playing)
                    playback.play(file, onError = { errors.add(it) })
                    assertFalse(first.playing)
                    assertEquals(0, take.releases)
                    second.play()
                    assertTrue(second.playing)
                    assertEquals(1, take.releases)
                    assertEquals(0, take.starts)
                    assertTrue(errors.isEmpty())
                    first.play()
                    assertTrue(first.playing)
                    assertFalse(second.playing)
                } finally {
                    first.release()
                    second.release()
                    playback.stop()
                }
                assertEquals(1, take.releases)
            }
        } finally { file.delete() }
    }

    private fun showExam(initial: AudioProgress) = mutableStateOf(initial).also { progress ->
        compose.runOnUiThread {
            compose.activity.setContent {
                StylishSATTheme {
                    SectionAudio(audio, progress.value, strict = true, l = Language.EN) { position, completed ->
                        progress.value = AudioProgress(position, completed, started = true)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun examStopsInBackgroundAndResumesWithoutPracticeControls() {
        val progress = showExam(AudioProgress())
        compose.onNodeWithText("Start recording").performClick()
        compose.onNodeWithContentDescription("Pause audio").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back 10 seconds").assertDoesNotExist()
        compose.waitUntil(timeoutMillis = 10_000) { progress.value.positionMs > 0 }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val paused = progress.value
        assertTrue(paused.started)
        assertFalse(paused.completed)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Resume recording").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { progress.value.positionMs > paused.positionMs }
        dispose()
    }

    @Test fun examAtEndCannotReplayEvenBeforeCompletionWasPersisted() {
        val progress = showExam(AudioProgress(Long.MAX_VALUE, started = true))
        compose.onNodeWithText("Resume recording").performClick()
        compose.onNodeWithText("Recording finished. It plays once.").assertExists()
        compose.onNodeWithContentDescription("Play audio").assertDoesNotExist()
        compose.onNodeWithText("Resume recording").assertDoesNotExist()
        assertTrue(progress.value.completed)
        assertTrue(progress.value.positionMs in 1 until Long.MAX_VALUE)
        dispose()
    }
}
