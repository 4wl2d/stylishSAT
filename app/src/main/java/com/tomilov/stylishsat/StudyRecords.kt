package com.tomilov.stylishsat

import com.tomilov.stylishsat.curriculum.Curriculum
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import kotlinx.serialization.KSerializer

/** Decoding and merging are shared by cold start and the additive encrypted-restore path. */
internal object StudyRecords {
    /** Every record kind this version writes. */
    private val kinds: Map<String, KSerializer<*>> = mapOf(
        "attempt" to Attempt.serializer(), "profile" to ExamProfile.serializer(), "session" to StudySession.serializer(),
        "course_plan" to StudyPlan.serializer(), "plan" to StudyPlan.serializer(), "course_progress" to CourseProgress.serializer(),
        "draft" to StudyDraft.serializer(), "paper" to PaperRun.serializer(), "paper_parts" to PaperPartsRecord.serializer(),
        "revision" to WritingRevision.serializer(), "notebook" to NotebookEntry.serializer(), "mark" to ReviewMark.serializer(),
        "feedback" to Feedback.serializer(),
    )

    fun readable(record: StoredRecord): Boolean = try { kinds[record.kind]?.let { storageJson.decodeFromString(it, record.payload) } != null }
        catch (_: IllegalArgumentException) { false }

    /** [unreadable] rows are missing from [state]; they stay in the database as they are. */
    class Loaded(val state: StudyUiState, val unreadable: List<StoredRecord>)

    /** Each row stands alone: one that cannot be read never hides the others. */
    fun decode(pack: ContentPack, curriculum: Curriculum, initialSettings: Settings, records: List<StoredRecord>): Loaded {
        val byKind = records.groupBy { it.kind }
        val unreadable = records.filterTo(mutableListOf()) { it.kind !in kinds }
        fun <T : Any> decode(kind: String, serializer: KSerializer<T>): List<T> = byKind[kind].orEmpty().mapNotNull { row ->
            try { storageJson.decodeFromString(serializer, row.payload) } catch (_: IllegalArgumentException) { unreadable += row; null }
        }
        val attempts = decode("attempt", Attempt.serializer())
        val profiles = decode("profile", ExamProfile.serializer())
        val sessions = decode("session", StudySession.serializer())
        val dailyPlans = decode("course_plan", StudyPlan.serializer())
        val courses = decode("course_progress", CourseProgress.serializer())
        val drafts = decode("draft", StudyDraft.serializer())
        val plans = decode("plan", StudyPlan.serializer())
        val paperParts = decode("paper_parts", PaperPartsRecord.serializer()).associateBy { it.runId }
        // Early sittings stored their parts inline; later ones keep them in a separate record.
        val papers = decode("paper", PaperRun.serializer()).map { run -> paperParts[run.id]?.let { run.copy(parts = it.parts) } ?: run }
            // Without its questions a sitting cannot be shown, and saving it again would leave it without them for good.
            .filter { run -> run.parts.isNotEmpty().also { whole -> if (!whole) unreadable += records.filter { it.key == "paper:${run.id}" } } }
        val revisions = decode("revision", WritingRevision.serializer())
        val notebook = decode("notebook", NotebookEntry.serializer())
        val marks = decode("mark", ReviewMark.serializer())
        return Loaded(StudyUiState(
            history = StudyHistory(pack, curriculum, attempts), settings = initialSettings,
            profiles = profiles.associateBy { p -> p.exam },
            sessions = sessions.associateBy { s -> s.exam }, plans = plans.associateBy { p -> p.exam },
            courseProgress = courses.associateBy { c -> c.exam },
            dailyPlans = dailyPlans.associateBy { p -> p.exam },
            drafts = drafts.groupBy { draft -> draft.key }.mapValues { (_, versions) -> versions.maxWith(compareBy<StudyDraft>({ it.updatedAt }, { it.submitted })) },
            feedback = decode("feedback", Feedback.serializer()),
            papers = papers.associateBy { run -> run.id },
            revisions = revisions.associateBy { revision -> revision.id },
            notebook = notebook.associateBy { entry -> entry.attemptId },
            marks = marks.associateBy { mark -> mark.workId },
        ), unreadable)
    }

    /** Settings stay local. A value edited since restore started wins over the incoming record. */
    fun merge(
        current: StudyUiState, loaded: StudyUiState, restored: Set<String>?, before: StudyUiState?,
    ): StudyUiState {
        if (restored == null || before == null) return reconcile(loaded.copy(
            profiles = current.profiles + loaded.profiles, pendingWrites = current.pendingWrites,
            error = current.error, loading = current.loading, notice = current.notice,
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
