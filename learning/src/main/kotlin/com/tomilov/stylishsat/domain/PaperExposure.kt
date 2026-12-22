package com.tomilov.stylishsat.domain

/**
 * Questions from papers and sections the learner left without marking. There is no attempt to show for them, yet a question
 * that was answered, or shown for long enough to be read, is no longer unseen. A sitting left within seconds uses up nothing.
 */
class PaperExposure(runs: Collection<PaperRun>, private val mode: LearningMode) {
    private val shown = runs.filter { it.exam == mode && it.abandoned }.flatMap { run ->
        run.parts.filter { it.id !in run.submittedParts }.flatMap { seen(run, it) }
    }
    private val ids = shown.mapTo(hashSetOf()) { it.id }
    private val families = shown.mapTo(hashSetOf()) { it.familyId }
    private val sources = shown.mapTo(hashSetOf()) { it.sourceId }

    /** Siblings count, as they do for [StudyPlanner.isFamiliar]. */
    operator fun contains(item: Exercise): Boolean =
        item.exam == mode && (item.id in ids || item.familyId in families || item.sourceId in sources)

    companion object {
        const val QUESTION_SECONDS = 10
        const val SHEET_SECONDS = 60
        val NONE = PaperExposure(emptyList(), LearningMode.SAT)

        private fun seen(run: PaperRun, part: PaperPart): List<Exercise> {
            fun seconds(item: Exercise) = if (part.oneAtATime) run.itemSeconds[item.versionKey] else run.sourceSeconds[item.sourceId]
            val enough = if (part.oneAtATime) QUESTION_SECONDS else SHEET_SECONDS
            // Sittings saved before this was measured only know how long the whole part was open.
            val unmeasured = part.exercises.all { seconds(it) == null } && run.elapsed(part) + run.transferElapsed(part) >= SHEET_SECONDS
            return part.exercises.filter { unmeasured || (seconds(it) ?: 0) >= enough || run.answers[it.versionKey].orEmpty().isNotBlank() }
        }
    }
}
