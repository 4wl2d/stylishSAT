package com.tomilov.stylishsat.speech

import android.media.MediaPlayer
import androidx.annotation.MainThread
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

enum class PlaybackProblem { FAILED, SOUND_BUSY }

/** Plays the learner's own takes, one at a time. A pause keeps the place; another take starts from its beginning. */
@MainThread
@Stable
class RecordingPlayback(private val createPlayer: () -> MediaPlayer = ::MediaPlayer) {
    /** The take that is playing, paused or could not play. */
    var file by mutableStateOf<File?>(null); private set
    var playing by mutableStateOf(false); private set
    var positionMs by mutableLongStateOf(0L); private set
    var problem by mutableStateOf<PlaybackProblem?>(null); private set
    private var player: MediaPlayer? = null
    private var prepared = false
    private val slot = PlaybackSlot(::pause)

    fun toggle(take: File) {
        when {
            file != take || player == null -> play(take)
            playing -> pause()
            prepared -> resume()
            else -> stop()
        }
    }

    fun play(file: File, onComplete: () -> Unit = {}, onError: (String) -> Unit = {}) {
        stop()
        this.file = file
        try {
            val next = createPlayer()
            player = next
            next.setAudioAttributes(speechAttributes)
            next.setDataSource(file.absolutePath)
            next.setOnPreparedListener { ready ->
                if (player === ready) try {
                    ready.start()
                    prepared = true
                    playing = true
                } catch (error: Exception) {
                    fail(PlaybackProblem.FAILED)
                    onError(error.message ?: "Audio playback failed")
                }
            }
            next.setOnCompletionListener { if (player === it) { stop(); onComplete() } }
            next.setOnErrorListener { failed, _, _ ->
                if (player === failed) { fail(PlaybackProblem.FAILED); onError("Audio playback failed") }
                true
            }
            // Reserve before preparing so a second play/record request also cancels pending starts.
            if (slot.acquire()) next.prepareAsync()
            else {
                fail(PlaybackProblem.SOUND_BUSY)
                onError("Another app is using audio")
            }
        } catch (error: Throwable) {
            fail(PlaybackProblem.FAILED)
            if (error !is Exception) throw error
            onError(error.message ?: "Audio playback failed")
        }
    }

    /** A take that is still opening has no place to keep, so it stops. */
    fun pause() {
        val current = player ?: return
        if (!prepared) return stop()
        if (!playing) return
        try {
            current.pause()
            positionMs = current.currentPosition.toLong()
            playing = false
            slot.clear()
        } catch (_: IllegalStateException) { fail(PlaybackProblem.FAILED) }
    }

    private fun resume() {
        val current = player ?: return
        if (!slot.acquire()) { problem = PlaybackProblem.SOUND_BUSY; return }
        try {
            current.start()
            playing = true
            problem = null
        } catch (_: IllegalStateException) { fail(PlaybackProblem.FAILED) }
    }

    /** Called while playing, to move the progress line. */
    fun poll() {
        val current = player?.takeIf { playing } ?: return
        try { positionMs = current.currentPosition.toLong() } catch (_: IllegalStateException) { fail(PlaybackProblem.FAILED) }
    }

    private fun fail(reason: PlaybackProblem) {
        val failed = file
        stop()
        file = failed
        problem = reason
    }

    fun stop() {
        slot.clear()
        val previous = player
        player = null
        file = null
        prepared = false
        playing = false
        positionMs = 0
        problem = null
        previous?.release()
    }
}
