package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Reflection, writing drafts and the lists of open work never modify the original attempt, answer key or skill state. */
class StudyReview internal constructor(
    private val mutableState: MutableStateFlow<StudyUiState>,
    private val writer: StudyWriter,
    private val now: () -> Long,
) {
    /** Keystrokes in the same [editor] replace each other while they wait for the database; anything else is written on its own. */
    private fun saveRevision(revision: WritingRevision, editor: String? = "revision:${revision.id}".takeUnless { revision.saved }) {
        if (revision.exam != mutableState.value.exam) return
        mutableState.update { it.copy(revisions = it.revisions + (revision.id to revision)) }
        writer.persist("revision:${revision.id}", "revision", revision.exam, revision, editor)
    }

    /** Opens the revision thread of a submitted written answer; its text becomes version 1. Returns the thread's work id. */
    fun beginRevision(attemptId: String): String? {
        val s = mutableState.value
        if (s.loading) return null
        val attempt = s.attempts.firstOrNull { it.exam == s.exam && it.id == attemptId && it.correct == null && it.errorType != "SKIPPED" && it.answer.isNotBlank() } ?: return null
        val item = s.pack?.exercises?.firstOrNull { it.id == attempt.exerciseId && it.version == attempt.exerciseVersion }
        if (item != null && item.type != ExerciseType.WRITING) return null
        val original = Revisions.original(attempt)
        if (Revisions.thread(s.revisions.values, original.workId).isEmpty()) saveRevision(original)
        return original.workId
    }

    /** The learner's own mark against one check of a saved version; null clears it. */
    fun markCheck(workId: String, number: Int, checkId: String, mark: CheckMark?) {
        val revision = mutableState.value.revisions[WritingRevision.revisionId(workId, number)]?.takeIf { it.saved } ?: return
        val checks = if (mark == null) revision.checks - checkId else revision.checks + (checkId to mark)
        if (checks != revision.checks) saveRevision(revision.copy(checks = checks, updatedAt = now()))
    }

    fun revisionPlan(workId: String, number: Int, text: String) {
        val revision = mutableState.value.revisions[WritingRevision.revisionId(workId, number)] ?: return
        if (revision.plan != text) saveRevision(revision.copy(plan = text, updatedAt = now()), editor = "plan:${revision.id}")
    }

    /** Starts the next version from the latest saved text, or keeps the draft already in progress. */
    fun startNextVersion(workId: String) {
        val s = mutableState.value
        if (Revisions.draft(s.revisions.values, workId) != null) return
        val latest = Revisions.saved(s.revisions.values, workId).lastOrNull() ?: return
        saveRevision(latest.copy(number = latest.number + 1, checks = emptyMap(), plan = "", saved = false,
            attemptId = null, createdAt = now(), updatedAt = now(), elapsedSeconds = 0))
    }

    /** Compose owns the editor; this only follows it. */
    fun revisionDraft(workId: String, number: Int, text: String) {
        val draft = Revisions.draft(mutableState.value.revisions.values, workId) ?: return
        if (draft.number == number && draft.text != text) saveRevision(draft.copy(text = text, updatedAt = now()))
    }

    fun revisionTick(workId: String, number: Int) {
        val draft = Revisions.draft(mutableState.value.revisions.values, workId) ?: return
        if (draft.number != number) return
        saveRevision(draft.copy(elapsedSeconds = draft.elapsedSeconds + 1))
    }

    /** Saves the draft as a new version. It is never marked or converted into a band; only the learner's checks attach to it. */
    fun saveVersion(workId: String, number: Int, text: String): Boolean {
        val s = mutableState.value
        val draft = Revisions.draft(s.revisions.values, workId) ?: return false
        val previous = Revisions.saved(s.revisions.values, workId).lastOrNull()
        if (draft.exam != s.exam || draft.number != number || text.isBlank() || text == previous?.text) return false
        saveRevision(draft.copy(text = text, saved = true, updatedAt = now()))
        return true
    }

    private fun notebookEntry(attemptId: String): NotebookEntry? {
        val s = mutableState.value
        s.notebook[attemptId]?.let { return it.takeIf { entry -> entry.exam == s.exam } }
        val attempt = s.attempts.firstOrNull { it.id == attemptId && it.exam == s.exam } ?: return null
        return NotebookEntry(attempt.id, attempt.exam, attempt.exerciseId, attempt.exerciseVersion, updatedAt = now())
    }

    private fun saveNotebook(entry: NotebookEntry) {
        mutableState.update { it.copy(notebook = it.notebook + (entry.attemptId to entry)) }
        writer.persist("notebook:${entry.attemptId}", "notebook", entry.exam, entry, editor = "note:${entry.attemptId}")
    }

    /** The learner's own explanation of a mistake. Compose owns the editor; this follows it. */
    fun notebookNote(attemptId: String, note: String) {
        val entry = notebookEntry(attemptId) ?: return
        if (entry.note != note) saveNotebook(entry.copy(note = note, updatedAt = now()))
    }

    fun notebookCause(attemptId: String, cause: MistakeCause?) {
        val entry = notebookEntry(attemptId) ?: return
        if (entry.cause != cause) saveNotebook(entry.copy(cause = cause, updatedAt = now()))
    }

    fun resolveMistake(attemptId: String, resolved: Boolean) {
        val entry = notebookEntry(attemptId) ?: return
        if (entry.resolved != resolved) saveNotebook(entry.copy(resolved = resolved, updatedAt = now()))
    }

    /** Queues an unanswered question from the same family (or, failing that, a similar fresh one in the skill). */
    fun queueFollowUp(attemptId: String, source: Exercise): Boolean {
        val s = mutableState.value
        if (s.loading) return false
        val pack = s.availablePack ?: return false
        val entry = notebookEntry(attemptId) ?: return false
        if (entry.exam != source.exam || entry.exerciseId != source.id || entry.exerciseVersion != source.version) return false
        val queued = Notebook.pending(s.notebook.values, s.attempts, entry.exam).mapNotNull { it.queuedExerciseId }.toSet()
        val fresh = Notebook.freshItem(pack, source, s.attempts, queued)
        if (fresh == null) {
            mutableState.update { it.copy(error = if (it.language == Language.RU)
                "Похожих новых заданий на этот навык не осталось. Запись в тетради сохранена."
                else "No unanswered question from this family or a similar one in the skill remains. The notebook entry is saved.") }
            return false
        }
        saveQueued(entry, fresh)
        return true
    }

    private fun saveQueued(entry: NotebookEntry, fresh: Notebook.FreshItem) = saveNotebook(entry.copy(
        queuedExerciseId = fresh.exercise.id, queuedExerciseVersion = fresh.exercise.version,
        queuedFromFamily = fresh.fromFamily, queuedAt = now(), updatedAt = now()))

    /** Queues a question of its own for every open mistake in [sources] that still has one and no follow-up yet. Returns the mistakes that got one. */
    fun queueFollowUps(sources: Map<String, Exercise>): Set<String> {
        val s = mutableState.value
        if (s.loading) return emptySet()
        val pack = s.availablePack ?: return emptySet()
        val entries = sources.keys.mapNotNull(::notebookEntry).filter { !it.resolved && it.queuedExerciseId == null }
        val queued = Notebook.pending(s.notebook.values, s.attempts, s.exam).mapNotNull { it.queuedExerciseId }.toSet()
        val fresh = Notebook.freshItems(pack, s.exam, entries.associate { it.attemptId to sources.getValue(it.attemptId) }, s.attempts, queued)
        entries.forEach { entry -> fresh[entry.attemptId]?.let { saveQueued(entry, it) } }
        return fresh.keys
    }

    /** Takes a follow-up out of the queue. The mistake, its note and its cause stay. */
    fun removeFromQueue(attemptId: String) {
        val entry = notebookEntry(attemptId)?.takeIf { it.queuedExerciseId != null } ?: return
        saveNotebook(entry.copy(queuedExerciseId = null, queuedExerciseVersion = null, queuedFromFamily = false, queuedAt = null, updatedAt = now()))
    }

    /** Takes unfinished work off the list or puts it back. Its text, recordings, time and notes stay as they are. */
    fun dismissDraft(key: String, dismissed: Boolean) {
        val draft = mutableState.value.drafts[key]?.takeUnless { it.submitted } ?: return
        val changed = draft.copy(dismissedAt = if (dismissed) now() else null)
        mutableState.update { it.copy(drafts = it.drafts + (key to changed)) }
        writer.persist("draft:$key", "draft", draft.exam, changed)
    }
}
