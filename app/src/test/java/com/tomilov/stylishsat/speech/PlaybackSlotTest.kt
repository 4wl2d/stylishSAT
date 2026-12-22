package com.tomilov.stylishsat.speech

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PlaybackSlotTest {
    private class FakeFocus(var granted: Boolean = true) : SoundFocus {
        val log = mutableListOf<String>()
        var lost: () -> Unit = {}
        override fun request(recording: Boolean, lost: () -> Unit): Boolean {
            log += if (recording) "record" else "play"
            this.lost = lost
            return granted
        }
        override fun release() { log += "release" }
    }
    private val focus = FakeFocus()

    @Before fun use() { PlaybackSlot.focus = focus }
    @After fun forget() { PlaybackSlot.stopActive(); PlaybackSlot.focus = null }

    @Test fun losingTheSoundInterruptsTheHolderOnceAndGivesItUp() {
        var interruptions = 0
        val slot = PlaybackSlot({ interruptions++ })
        assertTrue(slot.acquire())
        focus.lost()
        focus.lost()
        assertEquals(1, interruptions)
        assertEquals(listOf("play", "release"), focus.log)
        slot.clear()
        assertEquals("Nothing is held any more, so nothing is released twice", listOf("play", "release"), focus.log)
    }

    @Test fun pauseAndCompletionReleaseTheSound() {
        val slot = PlaybackSlot({ fail("A pause by the learner is not an interruption") })
        slot.acquire()
        assertTrue("Holding it already is enough", slot.acquire())
        slot.clear()
        assertEquals(listOf("play", "release"), focus.log)
    }

    @Test fun aRefusalStartsNothing() {
        focus.granted = false
        val slot = PlaybackSlot({ fail("It never held the sound") })
        assertFalse(slot.acquire())
        slot.clear()
        assertEquals(listOf("play"), focus.log)
    }

    @Test fun theMicrophoneAsksForSilenceAndStopsWhatWasPlaying() {
        val stopped = mutableListOf<String>()
        val clip = PlaybackSlot({ stopped += "clip" })
        val microphone = PlaybackSlot({ stopped += "microphone" }, recording = true)
        clip.acquire()
        microphone.acquire()
        assertEquals(listOf("clip"), stopped)
        clip.acquire()
        assertEquals(listOf("clip", "microphone"), stopped)
        assertEquals(listOf("play", "release", "record", "release", "play"), focus.log)
    }
}
