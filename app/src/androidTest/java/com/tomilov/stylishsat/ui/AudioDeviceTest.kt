package com.tomilov.stylishsat.ui

import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.tomilov.stylishsat.ai.RuntimeServices
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.PlaybackSlot
import com.tomilov.stylishsat.speech.RecorderState
import com.tomilov.stylishsat.speech.SoundFocus
import com.tomilov.stylishsat.speech.WaveAudio
import com.tomilov.stylishsat.ui.screens.*
import com.tomilov.stylishsat.ui.theme.StylishSATTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

/** Clips, saved takes and local help on the real MediaPlayer and view model. The microphone is never opened. */
class AudioDeviceTest : StudyUiTest() {
    private val audio = "audio/compact/listening-voices/listening-a-theatre.ogg"
    private val line = TranscriptSegment(2_000, 3_000, "Test line")
    private val files = mutableListOf<File>()
    private val awake get() = compose.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0

    @After fun deleteFixtures() = files.forEach { it.delete() }

    private fun draw(content: @Composable () -> Unit) {
        compose.runOnUiThread { compose.activity.setContent { StylishSATTheme { Column(Modifier.verticalScroll(rememberScrollState())) { content() } } } }
        compose.waitForIdle()
    }

    /** A silent take in the app's own folder, removed again after the test. */
    private fun take(seconds: Int = 30): String {
        val directory = File(compose.activity.noBackupFilesDir, "recordings").apply { mkdirs() }
        val bytes = seconds * WaveAudio.BYTES_PER_SECOND
        return File(directory, "speaking-${System.currentTimeMillis()}-test-${UUID.randomUUID()}.wav").also {
            files += it
            it.writeBytes(WaveAudio.header(bytes) + ByteArray(bytes))
        }.absolutePath
    }

    @Test fun aTappedLineIsForgottenOnceItIsOver() {
        lateinit var player: ClipPlayer
        draw { player = rememberClipPlayer(audio); PracticePlayer(player, Language.EN); TranscriptTimes(player, listOf(line), Language.EN) }
        compose.onNodeWithText("Test line").performScrollTo().performClick()
        compose.waitUntil(30_000) { player.positionMs > line.endMs }
        compose.runOnUiThread {
            assertNull(player.segment)
            player.toggleLoop()
            assertNull("Loop now means the whole clip", player.segment)
            player.playSegment(line)
            assertEquals("A line tapped while looping repeats", line, player.segment)
            player.skip(20)
            assertNull("Moving away lets go of it", player.segment)
            player.pause()
        }
    }

    @Test fun tappingTheLineBeingPlayedPausesIt() {
        lateinit var player: ClipPlayer
        draw { player = rememberClipPlayer(audio); TranscriptTimes(player, listOf(TranscriptSegment(0, 20_000, "Test line")), Language.EN) }
        compose.onNodeWithText("Test line").performClick()
        compose.runOnIdle { assertTrue(player.playing) }
        compose.onNodeWithText("Test line").performClick()
        compose.runOnIdle { assertFalse(player.playing) }
    }

    @Test fun theSliderMovesThePracticeClipAndTheScreenStaysOnOnlyWhilePlaying() {
        lateinit var player: ClipPlayer
        draw { player = rememberClipPlayer(audio); PracticePlayer(player, Language.EN) }
        compose.waitUntil(30_000) { player.durationMs > 0 }
        compose.onNodeWithContentDescription("Position").performSemanticsAction(SemanticsActions.SetProgress) { it(10_000f) }
        compose.runOnIdle { assertEquals(10_000L, player.positionMs); assertFalse("Seeking does not start the clip", player.playing) }
        compose.onNodeWithContentDescription("Forward 5 seconds").performClick()
        compose.onNodeWithContentDescription("Back 5 seconds").performClick()
        compose.runOnIdle { assertEquals(10_000L, player.positionMs); assertFalse(awake) }
        compose.onNodeWithContentDescription("Play audio").performClick()
        compose.runOnIdle { assertTrue(awake) }
        compose.onNodeWithContentDescription("Pause audio").performClick()
        compose.runOnIdle { assertFalse(awake) }
    }

    @Test fun aRecordingThatPlaysOnceHasNoWayToMoveInIt() {
        draw { SectionAudio(audio, AudioProgress(), strict = true, l = Language.EN) { _, _ -> } }
        listOf("Position", "Back 5 seconds", "Forward 5 seconds", "Speed 0.75").forEach { compose.onNodeWithContentDescription(it).assertDoesNotExist() }
    }

    @Test fun positionAndSpeedAreKeptWhenThePageComesBack() {
        lateinit var player: ClipPlayer
        var shown by mutableStateOf(true)
        var speed by mutableFloatStateOf(1f)
        draw {
            val pages = rememberSaveableStateHolder()
            CompositionLocalProvider(LocalPracticeSpeed provides PracticeSpeed(speed) { speed = it }) {
                if (shown) pages.SaveableStateProvider("clip") { player = rememberClipPlayer(audio); PracticePlayer(player, Language.EN) }
            }
        }
        compose.onNodeWithContentDescription("Speed 0.75").performClick()
        compose.runOnIdle { player.seek(15_000); shown = false }
        compose.waitForIdle()
        val before = player
        compose.runOnIdle { shown = true }
        compose.runOnIdle {
            assertNotSame(before, player)
            assertEquals(15_000L, player.positionMs)
            assertFalse(player.playing)
            assertEquals(0.75f, player.speed, 0f)
        }
    }

    @Test fun losingTheSoundPausesTheClipAtItsPlace() {
        val system = PlaybackSlot.focus
        val focus = object : SoundFocus {
            var takeAway = {}
            var granted = true
            var releases = 0
            override fun request(recording: Boolean, lost: () -> Unit): Boolean { takeAway = lost; return granted }
            override fun release() { releases++ }
        }
        lateinit var player: ClipPlayer
        draw { player = rememberClipPlayer(audio); PracticePlayer(player, Language.EN) }
        try {
            compose.runOnUiThread { PlaybackSlot.focus = focus }
            compose.onNodeWithContentDescription("Play audio").performClick()
            compose.waitUntil(30_000) { player.positionMs > 500 }
            compose.runOnUiThread { focus.takeAway() }
            val paused = player.positionMs
            compose.runOnIdle { assertFalse(player.playing); assertEquals(paused, player.positionMs); assertEquals(1, focus.releases); focus.granted = false }
            compose.onNodeWithContentDescription("Play audio").performClick()
            compose.onNodeWithText("Another app is using audio.").assertExists()
            compose.runOnIdle { assertFalse(player.playing) }
        } finally { compose.runOnUiThread { player.release(); PlaybackSlot.focus = system } }
    }

    @Test fun takesPauseSwitchAndSayWhenTheyAreGone() {
        val first = take()
        val second = take()
        val deleted = take()
        val store = RuntimeServices.get(compose.activity).recordings
        val playback = RuntimeServices.get(compose.activity).playback
        runBlocking { assertTrue(store.delete(deleted)) }
        files += File(deleted.removeSuffix(".wav") + ".deleted")
        draw { TakeList(listOf(first, second, deleted, "/elsewhere/speaking-1-a.wav"), Language.EN) }
        described("Play: Take 1, 0:30").performClick()
        compose.waitUntil(30_000) { playback.positionMs > 400 }
        described("Pause: Take 1, 0:30").performClick()
        compose.runOnIdle { assertFalse(playback.playing); assertTrue(playback.positionMs > 400) }
        described("Play: Take 2, 0:30").performClick()
        compose.waitUntil(30_000) { playback.playing }
        compose.runOnIdle { assertEquals(File(second), playback.file) }
        compose.onNodeWithText("Take 3 deleted.").assertExists()
        compose.onNodeWithText("Take 4 is not on this device.").assertExists()
        draw {}
        compose.runOnIdle { assertNull("Leaving the screen closes the take", playback.file) }
    }

    private fun openSpeaking() {
        open(Settings(Exam.IELTS, Language.EN, onboarded = true, reduceMotion = true))
        compose.runOnUiThread { vm.startSession(ContentSplit.PRACTICE, "ielts_speaking") }
        compose.waitUntil(30_000) { state.session?.exercise?.type == ExerciseType.SPEAKING }
        if (!state.session!!.lessonSeen) compose.runOnUiThread { vm.lessonSeen(state.session!!.stepKey) }
        compose.waitUntil(30_000) { state.session!!.lessonSeen }
    }

    @Test fun aSpokenAnswerNeverReadsAsBlank() {
        openSpeaking()
        val exercise = state.session!!.exercise!!
        val path = take()
        val attempt = Attempt("spoken", exercise.id, exercise.version, Exam.IELTS, exercise.skillId, "", null, 1, recordingPath = path)
        draw { SavedQuestion(exercise, attempt, Language.EN) }
        described("Play: Recording, 0:30").assertExists()
        absent("(blank)")
        draw { SavedQuestion(exercise, attempt.copy(recordingPath = null), Language.EN) }
        text("(blank)").assertExists()
    }

    @Test fun thePreparationMinuteNeverOpensTheMicrophone() {
        openSpeaking()
        draw { val s by vm.state.collectAsState(); SpeakingPanel(s, vm) }
        tap("Prepare 1:00")
        text("Preparation").assertExists()
        text("Start now").assertExists()
        compose.runOnIdle { assertFalse(vm.runtime.recorder.state.value is RecorderState.RecordingAudio); assertTrue(awake) }
        assertTrue(state.session!!.recordingPaths.isEmpty())
    }

    @Test fun feedbackIsSavedOnceAndLocalTextStaysOutOfTheExternalField() {
        openSpeaking()
        val key = state.session!!.stepKey
        compose.runOnUiThread {
            vm.draft("I would like to talk about my old bicycle.", key)
            vm.submit(expectedStep = key)
        }
        compose.waitUntil(30_000) { state.session!!.result != null }
        saved()
        val attempts = state.attempts
        draw { val s by vm.state.collectAsState(); FeedbackPanel(s, vm) }
        tap("More help")
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Clear order of ideas.")
        tap("Save as external feedback", scroll = true)
        text("Saved").performScrollTo().assertIsNotEnabled()
        compose.runOnUiThread { vm.saveFeedback("Clear order of ideas.", expectedStep = key); vm.saveFeedback("Text from the model.", "LOCAL_AI", key) }
        saved()
        assertEquals(listOf("EXTERNAL_CHATGPT", "LOCAL_AI"), state.feedback.map { it.source })
        assertEquals("Clear order of ideas.", state.session!!.externalFeedback)
        assertEquals("Feedback never changes an answer or its result", attempts, state.attempts)
        text("Text from the model.").assertExists()
        assertEquals(2, runBlocking { db.dao().records() }.count { it.kind == "feedback" })
    }
}
