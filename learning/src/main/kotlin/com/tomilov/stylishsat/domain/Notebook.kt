package com.tomilov.stylishsat.domain

import kotlinx.serialization.Serializable
import kotlin.math.abs

/** The learner's own reading of why an answer went wrong. A label for reflection, never an input to marking. */
@Serializable enum class MistakeCause { MISREAD_QUESTION, MISSED_EVIDENCE, RULE_OR_CONCEPT, CALCULATION_OR_SLIP, ANSWER_FORM, TIME_PRESSURE, GUESSED }

/** Notes and a follow-up for one wrong or skipped attempt. The attempt itself is never changed. */
@Serializable
data class NotebookEntry(
    val attemptId: String,
    val exam: Exam,
    val exerciseId: String,
    val exerciseVersion: Int,
    val note: String = "",
    val cause: MistakeCause? = null,
    val resolved: Boolean = false,
    val queuedExerciseId: String? = null,
    val queuedExerciseVersion: Int? = null,
    val queuedFromFamily: Boolean = false,
    val queuedAt: Long? = null,
    val updatedAt: Long = 0,
)

enum class NotebookStatus { OPEN, RESOLVED, ALL }

/** What the notebook list shows. The conditions add up, and none of them changes a result. */
data class NotebookFilter(
    val status: NotebookStatus = NotebookStatus.OPEN,
    val skillId: String? = null,
    val cause: MistakeCause? = null,
    val withoutNote: Boolean = false,
) { val narrowed: Boolean get() = skillId != null || cause != null || withoutNote }

object Notebook {
    /** Wrong, skipped and marked-for-review answers for one exam, newest first, one row per answered exercise version. */
    fun mistakes(attempts: List<Attempt>, exam: Exam, marked: Set<String> = emptySet()): List<Attempt> = attempts.asSequence()
        .filter { it.exam == exam && (it.correct == false || it.errorType == "SKIPPED" || it.workId?.let { work -> work in marked } == true) }
        .sortedWith(compareByDescending<Attempt> { it.timestampEpochMillis }.thenBy { it.id })
        .distinctBy { it.exerciseId to it.exerciseVersion }.toList()

    fun filter(mistakes: List<Attempt>, entries: Map<String, NotebookEntry>, filter: NotebookFilter): List<Attempt> = mistakes.filter { attempt ->
        val entry = entries[attempt.id]
        when (filter.status) {
            NotebookStatus.OPEN -> entry?.resolved != true
            NotebookStatus.RESOLVED -> entry?.resolved == true
            NotebookStatus.ALL -> true
        } && (filter.skillId == null || attempt.skillId == filter.skillId) && (filter.cause == null || entry?.cause == filter.cause) &&
            (!filter.withoutNote || entry?.note.isNullOrBlank())
    }

    data class FreshItem(val exercise: Exercise, val fromFamily: Boolean)

    /**
     * A question the learner has not answered, preferably from the same problem family (the same passage, recording
     * or item template). Otherwise a fresh practice question in the same skill with the same format or listed slip.
     * Reserved full-length assessment passages are never used.
     */
    fun freshItem(pack: ContentPack, source: Exercise, attempts: List<Attempt>, alreadyQueued: Set<String> = emptySet()): FreshItem? =
        Unanswered(pack, source.exam, attempts).pick(source, alreadyQueued)

    /** One question for each source that still has one, never the same question twice. Keys follow [sources]. */
    fun freshItems(pack: ContentPack, exam: Exam, sources: Map<String, Exercise>, attempts: List<Attempt>, alreadyQueued: Set<String> = emptySet()): Map<String, FreshItem> {
        val unanswered = Unanswered(pack, exam, attempts)
        val taken = alreadyQueued.toMutableSet()
        val picked = linkedMapOf<String, FreshItem>()
        sources.forEach { (key, source) -> unanswered.pick(source, taken)?.let { picked[key] = it; taken += it.exercise.id } }
        return picked
    }

    /** The answer history is read once, however many questions are picked. */
    private class Unanswered(pack: ContentPack, exam: Exam, attempts: List<Attempt>) {
        private val answered = attempts.asSequence().filter { it.exam == exam }.map { it.exerciseId }.toSet()
        private val open = pack.exercises.filter { it.exam == exam && it.id !in answered &&
            it.split == ContentSplit.PRACTICE && !StudyPlanner.openResponse(it) }
        private val unfamiliar by lazy { open.filterNot { StudyPlanner.isFamiliar(it, pack, attempts) }.groupBy { it.skillId } }

        fun pick(source: Exercise, queued: Set<String>): FreshItem? {
            fun free(items: List<Exercise>) = items.filter { it.id != source.id && it.id !in queued }
            val closeness = compareBy<Exercise>({ abs(it.difficulty - source.difficulty) }, { it.id })
            free(open.filter { it.familyId == source.familyId }).minWithOrNull(closeness)?.let { return FreshItem(it, fromFamily = true) }
            fun likeness(candidate: Exercise): Int = when {
                source.format != null && candidate.format == source.format -> 0
                source.typicalErrors.any { it in candidate.typicalErrors } -> 1
                candidate.type == source.type -> 2
                else -> 3
            }
            return free(unfamiliar[source.skillId].orEmpty())
                .minWithOrNull(compareBy<Exercise>(::likeness).then(closeness))?.let { FreshItem(it, fromFamily = false) }
        }
    }

    /** Queued follow-ups not yet answered since they were queued. */
    fun pending(entries: Collection<NotebookEntry>, attempts: List<Attempt>, exam: Exam): List<NotebookEntry> = entries.filter { entry ->
        entry.exam == exam && entry.queuedExerciseId != null && attempts.none { attempt ->
            attempt.exam == exam && attempt.exerciseId == entry.queuedExerciseId &&
                (entry.queuedExerciseVersion == null || entry.queuedExerciseVersion == attempt.exerciseVersion) &&
                attempt.timestampEpochMillis >= (entry.queuedAt ?: 0)
        }
    }.sortedBy { it.queuedAt }
}
