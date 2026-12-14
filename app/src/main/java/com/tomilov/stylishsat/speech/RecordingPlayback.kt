package com.tomilov.stylishsat.speech

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.annotation.MainThread
import java.io.File

/** Clips and saved takes share one foreground audio stream. All players and callbacks run on the UI thread. */
@MainThread
internal class PlaybackSlot(private val interrupt: () -> Unit) {
    fun acquire() {
        if (active === this) return
        stopActive()
        active = this
    }

    fun clear() { if (active === this) active = null }

    companion object {
        private var active: PlaybackSlot? = null

        fun stopActive() {
            val previous = active
            active = null
            previous?.interrupt?.invoke()
        }
    }
}

@MainThread
class RecordingPlayback(private val createPlayer: () -> MediaPlayer = ::MediaPlayer) {
    private var player: MediaPlayer? = null
    private val slot = PlaybackSlot(::stop)

    fun play(file: File, onComplete: () -> Unit = {}, onError: (String) -> Unit = {}) {
        stop()
        try {
            val next = createPlayer()
            player = next
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            next.setDataSource(file.absolutePath)
            next.setOnPreparedListener { prepared ->
                if (player === prepared) try {
                    prepared.start()
                } catch (error: Exception) {
                    stop()
                    onError(error.message ?: "Audio playback failed")
                }
            }
            next.setOnCompletionListener { if (player === it) { stop(); onComplete() } }
            next.setOnErrorListener { failed, _, _ ->
                if (player === failed) { stop(); onError("Audio playback failed") }
                true
            }
            // Reserve before preparing so a second play/record request also cancels pending starts.
            slot.acquire()
            next.prepareAsync()
        } catch (error: Throwable) {
            stop()
            if (error !is Exception) throw error
            onError(error.message ?: "Audio playback failed")
        }
    }

    fun stop() {
        slot.clear()
        val previous = player
        player = null
        previous?.release()
    }
}
