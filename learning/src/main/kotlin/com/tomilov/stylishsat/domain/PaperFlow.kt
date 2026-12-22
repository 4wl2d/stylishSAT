package com.tomilov.stylishsat.domain

/*
 * Every change of a running sitting, as pure functions. A call that does not apply returns the same instance,
 * so there is nothing to save. Ids, the clock and storage stay with the caller.
 */

/** Playback of a practice recording between two saved positions. Exam conditions save every report instead. */
const val PRACTICE_AUDIO_SAVE_MS = 5_000L

/** One second in front of the learner. A break follows the wall clock, because the screen is usually off by then. */
fun PaperRun.tick(partId: String, now: Long): PaperRun {
    val part = part?.takeIf { active && it.id == partId } ?: return this
    if (phase == PaperPhase.BREAK) return tickBreak(now)
    if (timeUp(part)) return this
    val next = if (phase == PaperPhase.TRANSFER) copy(transferElapsedSeconds = transferElapsedSeconds + (part.id to transferElapsed(part) + 1))
        else copy(elapsedSeconds = elapsedSeconds + (part.id to elapsed(part) + 1))
    val item = part.exercises.getOrNull(itemIndex) ?: return next
    return when {
        !part.oneAtATime -> next.copy(sourceSeconds = sourceSeconds + (item.sourceId to (sourceSeconds[item.sourceId] ?: 0) + 1))
        reviewing -> next
        else -> next.copy(itemSeconds = itemSeconds + (item.versionKey to (itemSeconds[item.versionKey] ?: 0) + 1))
    }
}

private fun PaperRun.tickBreak(now: Long): PaperRun {
    val limit = parts.getOrNull(partIndex - 1)?.breakAfterSeconds ?: return this
    // A break saved before it kept its start continues from the time already counted.
    val started = breakStartedAt ?: (now - breakElapsedSeconds * 1000L)
    // A device clock set back must not return time that has already passed.
    val elapsed = maxOf(breakElapsedSeconds, ((now - started) / 1000).coerceAtMost(limit.toLong()).toInt())
    return if (elapsed == breakElapsedSeconds && breakStartedAt != null) this else copy(breakElapsedSeconds = elapsed, breakStartedAt = started)
}

/** Ends a break early or after its clock; the next module starts with its own clock. */
fun PaperRun.endBreak(): PaperRun =
    if (active && phase == PaperPhase.BREAK) copy(phase = PaperPhase.WORKING, breakStartedAt = null) else this

/** Keep working after the clock. The extra time is recorded; the answers remain ordinary evidence. */
fun PaperRun.workOvertime(): PaperRun {
    val part = part?.takeIf { active && timeUp(it) } ?: return this
    return copy(overtimeParts = overtimeParts + part.id)
}

/** Brings one passage or recording of a sheet to the front; reopening the sitting returns to it. */
fun PaperRun.openSource(sourceId: String): PaperRun {
    val index = part?.takeIf { active }?.exercises?.indexOfFirst { it.sourceId == sourceId } ?: -1
    return if (index < 0 || index == itemIndex) this else copy(itemIndex = index)
}

/** The learner starts a recording, so its questions come to the front. Finishing one never moves the learner by itself. */
fun PaperRun.startRecording(path: String): PaperRun {
    val item = part?.takeIf { active }?.exercises?.firstOrNull { it.audioAssetPath == path } ?: return this
    val progress = audio[path] ?: AudioProgress()
    if (strict && progress.completed) return this
    return openSource(item.sourceId).let { if (progress.started) it else it.copy(audio = audio + (path to progress.copy(started = true))) }
}

/**
 * One playback position per recording. Under exam conditions a finished recording cannot restart, and the check time begins
 * after the last one. While a practice recording is [playing], only every [PRACTICE_AUDIO_SAVE_MS] or a jump back counts.
 */
fun PaperRun.heard(path: String, positionMs: Long, completed: Boolean, playing: Boolean): PaperRun {
    val part = part?.takeIf { active && path in it.audioPaths } ?: return this
    val previous = audio[path] ?: AudioProgress()
    if (strict && previous.completed) return this
    val progress = AudioProgress(positionMs.coerceAtLeast(0), previous.completed || completed, true)
    if (progress == previous) return this
    if (!strict && playing && !completed && previous.started && progress.positionMs - previous.positionMs in 0 until PRACTICE_AUDIO_SAVE_MS) return this
    val heard = audio + (path to progress)
    val checking = strict && phase == PaperPhase.WORKING && part.transferSeconds > 0 && part.audioPaths.all { heard[it]?.completed == true }
    return copy(audio = heard, phase = if (checking) PaperPhase.TRANSFER else phase)
}

/** The sitting after a submitted part, and one attempt for each of its questions. */
data class PaperSubmission(val run: PaperRun, val attempts: List<Attempt>)

/**
 * Marks the current part and moves on; the last part finishes the sitting. A second tap that names a part already
 * submitted returns null, so it can never submit the next one. A SAT second module is assembled only here, from the first module's raw result.
 */
fun PaperRun.submit(
    partId: String, pack: ContentPack, history: List<Attempt>, exposure: PaperExposure, now: Long, today: Long, newId: () -> String,
): PaperSubmission? {
    val part = part?.takeIf { active && phase != PaperPhase.BREAK && it.id == partId && partId !in submittedParts } ?: return null
    val outcomes = PaperScoring.score(part, answers)
    val attempts = PaperScoring.attempts(this, part, outcomes, pack, history, now, today, exposure, newId)
    val built = ExamPapers.nextModule(pack, history + attempts, plannedStages, exposure, exercises, part, outcomes)
    // The break stays in front of Math even when Reading and Writing ended after its first module.
    val beforeMath = ExamPapers.isReadingAndWriting(part) && built.parts.any { !ExamPapers.isReadingAndWriting(it) }
    val submitted = if (beforeMath) part.copy(breakAfterSeconds = ExamPapers.SAT_BREAK_SECONDS) else part
    val allParts = parts.map { if (it.id == part.id) submitted else it } + built.parts
    val last = partIndex + 1 >= allParts.size
    val resting = !last && submitted.breakAfterSeconds > 0
    return PaperSubmission(copy(
        parts = allParts, plannedStages = built.planned, skippedStages = skippedStages + built.skipped,
        submittedParts = submittedParts + part.id, partIndex = if (last) partIndex else partIndex + 1,
        phase = when { last -> PaperPhase.FINISHED; resting -> PaperPhase.BREAK; else -> PaperPhase.WORKING },
        itemIndex = 0, reviewing = false, breakElapsedSeconds = 0, breakStartedAt = if (resting) now else null,
        finishedAt = if (last) now else null,
    ), attempts)
}

/** Leaves the sitting without marking the current part. Its typed answers stay in the saved record. */
fun PaperRun.abandon(): PaperRun = if (active) copy(abandoned = true) else this
