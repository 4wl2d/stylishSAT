package com.tomilov.stylishsat

import com.tomilov.stylishsat.curriculum.Curriculum
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*

/** Decoding and merging are shared by cold start and the additive encrypted-restore path. */
internal object StudyRecords {
    fun decode(pack: ContentPack, curriculum: Curriculum, initialSettings: Settings, records: List<StoredRecord>): StudyUiState {
        val byKind = records.groupBy { it.kind }
        fun <T> decode(kind: String, block: (String) -> T) = byKind[kind].orEmpty().map { block(it.payload) }
        val attempts = decode("attempt") { storageJson.decodeFromString<Attempt>(it) }
        val profiles = decode("profile") { storageJson.decodeFromString<ExamProfile>(it) }
        val sessions = decode("session") { storageJson.decodeFromString<StudySession>(it) }
        val dailyPlans = decode("course_plan") { storageJson.decodeFromString<StudyPlan>(it) }
        val courses = decode("course_progress") { storageJson.decodeFromString<CourseProgress>(it) }
        val drafts = decode("draft") { storageJson.decodeFromString<StudyDraft>(it) }
        val plans = decode("plan") { storageJson.decodeFromString<StudyPlan>(it) }
        val paperParts = decode("paper_parts") { storageJson.decodeFromString<PaperPartsRecord>(it) }.associateBy { it.runId }
        // Early sittings stored their parts inline; later ones keep them in a separate record.
        val papers = decode("paper") { storageJson.decodeFromString<PaperRun>(it) }.map { run -> paperParts[run.id]?.let { run.copy(parts = it.parts) } ?: run }
        val revisions = decode("revision") { storageJson.decodeFromString<WritingRevision>(it) }
        val notebook = decode("notebook") { storageJson.decodeFromString<NotebookEntry>(it) }
        val marks = decode("mark") { storageJson.decodeFromString<ReviewMark>(it) }
        return StudyUiState(
            history = StudyHistory(pack, curriculum, attempts), settings = initialSettings,
            profiles = profiles.associateBy { p -> p.exam },
            sessions = sessions.associateBy { s -> s.exam }, plans = plans.associateBy { p -> p.exam },
            courseProgress = courses.associateBy { c -> c.exam },
            dailyPlans = dailyPlans.associateBy { p -> p.exam },
            drafts = drafts.groupBy { draft -> draft.key }.mapValues { (_, versions) -> versions.maxWith(compareBy<StudyDraft>({ it.updatedAt }, { it.submitted })) },
            feedback = decode("feedback") { storageJson.decodeFromString<Feedback>(it) },
            papers = papers.associateBy { run -> run.id },
            revisions = revisions.associateBy { revision -> revision.id },
            notebook = notebook.associateBy { entry -> entry.attemptId },
            marks = marks.associateBy { mark -> mark.workId },
        )
    }

    /** Settings stay local. A value edited since restore started wins over the incoming record. */
    fun merge(
        current: StudyUiState, loaded: StudyUiState, restored: Set<String>?, before: StudyUiState?,
    ): StudyUiState {
        if (restored == null || before == null) return reconcile(loaded.copy(
            profiles = current.profiles + loaded.profiles, pendingWrites = current.pendingWrites,
            error = current.error, loading = current.loading,
        ))

        fun <K, V> pick(
            stored: Map<K, V>, live: Map<K, V>, initial: Map<K, V>, kind: String,
        ): Map<K, V> = live + stored.filterKeys { key ->
            key !in live || "$kind:$key" in restored && live[key] == initial[key]
        }
        val attemptIds = loaded.attempts.map { it.id }.toSet()
        val feedbackIds = loaded.feedback.map { it.id }.toSet()
        return reconcile(current.copy(
            profiles = pick(loaded.profiles, current.profiles, before.profiles, "profile"),
            sessions = pick(loaded.sessions, current.sessions, before.sessions, "session"),
            plans = pick(loaded.plans, current.plans, before.plans, "plan"),
            courseProgress = pick(loaded.courseProgress, current.courseProgress, before.courseProgress, "course_progress"),
            dailyPlans = pick(loaded.dailyPlans, current.dailyPlans, before.dailyPlans, "course_plan"),
            history = loaded.history.plus(current.attempts.filter { it.id !in attemptIds }),
            drafts = pick(loaded.drafts, current.drafts, before.drafts, "draft"),
            feedback = loaded.feedback + current.feedback.filter { it.id !in feedbackIds },
            papers = pick(loaded.papers, current.papers, before.papers, "paper"),
            revisions = pick(loaded.revisions, current.revisions, before.revisions, "revision"),
            notebook = pick(loaded.notebook, current.notebook, before.notebook, "notebook"),
            marks = pick(loaded.marks, current.marks, before.marks, "mark"),
        ))
    }

    /** Diagnostic completion is derived from the final merged history and installed skill set. */
    fun reconcile(s: StudyUiState): StudyUiState {
        val pack = s.history.exams ?: return s
        return s.copy(profiles = s.profiles.mapValues { (mode, profile) ->
            profile.copy(diagnosticCompleted = StudyPlanner.diagnosticComplete(pack, mode, s.attempts))
        })
    }
}
