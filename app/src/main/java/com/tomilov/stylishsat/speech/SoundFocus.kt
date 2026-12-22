package com.tomilov.stylishsat.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat

/** The phone's sound, shared with other apps. One clip, take or recording holds it at a time. */
internal interface SoundFocus {
    /** False when the system refuses, for example during a call. [lost] runs on the main thread. */
    fun request(recording: Boolean, lost: () -> Unit): Boolean
    fun release()
}

internal val speechAttributes: AudioAttributes get() = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

@MainThread
internal class SystemSoundFocus(context: Context) : SoundFocus {
    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(AudioManager::class.java)
    private var held: AudioFocusRequest? = null
    private var unplugged: BroadcastReceiver? = null

    override fun request(recording: Boolean, lost: () -> Unit): Boolean {
        release()
        val next = AudioFocusRequest.Builder(if (recording) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(speechAttributes)
            // A notification sound only asks others to be quieter; it must not stop a recording that plays once.
            .setOnAudioFocusChangeListener({ change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) lost()
            }, Handler(Looper.getMainLooper())).build()
        if (audio.requestAudioFocus(next) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        held = next
        // Without headphones a clip would go on from the loudspeaker. The microphone is not affected.
        if (!recording) unplugged = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { if (unplugged === this) lost() }
        }.also {
            ContextCompat.registerReceiver(appContext, it, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        return true
    }

    override fun release() {
        held?.let(audio::abandonAudioFocusRequest)
        held = null
        unplugged?.let(appContext::unregisterReceiver)
        unplugged = null
    }
}

/** Clips, saved takes and the recorder share one foreground audio stream. All players and callbacks run on the UI thread. */
@MainThread
internal class PlaybackSlot(private val interrupt: () -> Unit, private val recording: Boolean = false) {
    /** Stops whatever held the sound before. False means another app keeps it, so nothing may start. */
    fun acquire(): Boolean {
        if (active === this) return true
        stopActive()
        if (focus?.request(recording, ::stopActive) == false) return false
        active = this
        return true
    }

    fun clear() {
        if (active !== this) return
        active = null
        focus?.release()
    }

    companion object {
        /** Set once per process, before the first player exists. */
        var focus: SoundFocus? = null
        private var active: PlaybackSlot? = null

        fun stopActive() {
            val previous = active ?: return
            active = null
            focus?.release()
            previous.interrupt()
        }
    }
}
