package com.tomilov.stylishsat.speech

import kotlin.math.log10

/** Below this peak a room is quieter than any microphone's own noise: it is blocked, muted or the wrong one. */
private const val NEAR_SILENCE = 0.003f
private const val SILENCE_HINT_MILLIS = 5_000L

internal fun quietAfter(quietMillis: Long, level: Float, bufferMillis: Long): Long = if (level < NEAR_SILENCE) quietMillis + bufferMillis else 0

fun soundsBlocked(state: RecorderState.RecordingAudio): Boolean = state.quietMillis >= SILENCE_HINT_MILLIS

/** A level bar on a decibel scale: normal speech fills about half of it, and -60 dB and below is empty. */
fun levelFraction(peak: Float): Float = if (peak <= 0f) 0f else (1f + log10(peak) / 3f).coerceIn(0f, 1f)

/** Points in a take worth telling the learner about. They guide timing only; nothing here is graded. */
enum class SpeakingCue { ONE_MINUTE, TWO_MINUTES, LIMIT_NEAR }

fun speakingCue(elapsedMillis: Long, longTurn: Boolean): SpeakingCue? = when {
    elapsedMillis >= (WaveAudio.MAX_SECONDS - 30) * 1000L -> SpeakingCue.LIMIT_NEAR
    !longTurn -> null
    elapsedMillis >= 120_000 -> SpeakingCue.TWO_MINUTES
    elapsedMillis >= 60_000 -> SpeakingCue.ONE_MINUTE
    else -> null
}

/** Tasks that give one minute to prepare a long answer, as IELTS Speaking Part 2 does. */
fun preparesOneMinute(prompt: String): Boolean = prompt.contains(Regex("prepare for (1|one) minute", RegexOption.IGNORE_CASE))

/** Recognised words, or null when the engine heard nothing: an empty result or only a tag such as [BLANK_AUDIO]. */
fun spokenText(raw: String): String? = raw.trim().takeIf { text ->
    text.replace(Regex("\\[[^\\]]*]|\\([^)]*\\)"), "").any { it.isLetterOrDigit() }
}
