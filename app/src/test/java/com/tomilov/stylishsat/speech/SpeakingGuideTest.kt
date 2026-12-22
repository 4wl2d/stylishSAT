package com.tomilov.stylishsat.speech

import com.tomilov.stylishsat.domain.ContentPackCodec
import com.tomilov.stylishsat.domain.Exam
import com.tomilov.stylishsat.domain.ExerciseType
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

class SpeakingGuideTest {
    @Test fun everyIeltsSpeakingTaskOffersThePreparationMinute() {
        val bank = ContentPackCodec.decode(File("src/main/assets/content/seed-v1.json").readText())
        val speaking = bank.exercises.filter { it.exam == Exam.IELTS && it.type == ExerciseType.SPEAKING }
        assertEquals(18, speaking.size)
        assertEquals(emptyList<String>(), speaking.filterNot { preparesOneMinute(it.prompt) }.map { it.id })
        assertFalse(preparesOneMinute("Order a coffee and ask about the price."))
    }

    @Test fun marksComeAtOneAndTwoMinutesAndTheLimitIsAnnouncedAhead() {
        fun cue(seconds: Int, longTurn: Boolean = true) = speakingCue(seconds * 1000L, longTurn)
        assertNull(cue(59))
        assertEquals(SpeakingCue.ONE_MINUTE, cue(60))
        assertEquals(SpeakingCue.ONE_MINUTE, cue(119))
        assertEquals(SpeakingCue.TWO_MINUTES, cue(120))
        assertEquals(SpeakingCue.TWO_MINUTES, cue(569))
        assertEquals(SpeakingCue.LIMIT_NEAR, cue(570))
        assertNull("Only a long turn has a target length", cue(120, longTurn = false))
        assertEquals(SpeakingCue.LIMIT_NEAR, cue(570, longTurn = false))
    }

    @Test fun fiveSecondsOfNearSilenceAskToCheckTheMicrophone() {
        val file = File("take.wav")
        var quiet = 0L
        repeat(19) { quiet = quietAfter(quiet, 0.001f, 256) }
        assertFalse(soundsBlocked(RecorderState.RecordingAudio(file, 5_000, 0.001f, quiet)))
        quiet = quietAfter(quiet, 0f, 256)
        assertTrue(soundsBlocked(RecorderState.RecordingAudio(file, 5_120, 0f, quiet)))
        assertEquals("Any voice clears the hint", 0L, quietAfter(quiet, 0.05f, 256))
    }

    @Test fun theLevelBarFollowsDecibels() {
        assertEquals(0f, levelFraction(0f), 0f)
        assertEquals(0f, levelFraction(0.0005f), 0f)
        assertEquals(1f / 3, levelFraction(0.01f), 0.001f)
        assertEquals(1f, levelFraction(1f), 0f)
    }

    @Test fun peakIsTheLoudestWholeSample() {
        val bytes = byteArrayOf(0, 0, 0, 64, 0, -128, -1, 127)
        assertEquals(0.5f, WaveAudio.peak(bytes, 4), 0f)
        assertEquals(1f, WaveAudio.peak(bytes, 8), 0f)
        assertEquals(0f, WaveAudio.peak(bytes, 1), 0f)
    }

    @Test fun silenceTagsAreNotAnAnswer() {
        listOf("", "  ", "[BLANK_AUDIO]", "[ Silence ]", "(wind blowing)", "[BLANK_AUDIO] [BLANK_AUDIO]", "...").forEach { assertNull(it, spokenText(it)) }
        assertEquals("I grew up here.", spokenText(" I grew up here.\n"))
        assertEquals("We met (twice) in [redacted] town.", spokenText("We met (twice) in [redacted] town."))
    }

    @Test fun eachFailureOfARecordingIsNamed() {
        assertEquals(RecordingProblem.STORAGE, recordingProblem(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(RecordingProblem.SOUND_BUSY, recordingProblem(SoundBusyException()))
        assertEquals(RecordingProblem.MICROPHONE, recordingProblem(IllegalStateException("Microphone read failed (-3)")))
    }
}
