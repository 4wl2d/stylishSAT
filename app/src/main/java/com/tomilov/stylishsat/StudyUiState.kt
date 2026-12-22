package com.tomilov.stylishsat

import com.tomilov.stylishsat.curriculum.Curriculum
import com.tomilov.stylishsat.curriculum.RoamPlanner
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.*

/**
 * Derivations depend on content and answer history, not every timer tick and character.
 * A new snapshot invalidates these together, while editing keeps the same journal.
 */
data class StudyHistory(
    val exams: ContentPack? = null,
    val curriculum: Curriculum? = null,
    val attempts: List<Attempt> = emptyList(),
) {
    fun packFor(mode: LearningMode) = if (mode.isExam) exams else curriculum?.book?.pack

    private val journals = LearningMode.entries.associateWith { mode ->
        lazy { packFor(mode)?.let { LearningJournal.from(it, mode, attempts) } }
    }
    fun journal(mode: LearningMode) = journals.getValue(mode).value
    fun plus(saved: List<Attempt>) = copy(attempts = attempts + saved)
}

/**
 * A short message that needs no decision. It leaves by itself; [onAction] offers one way back, such as undo.
 * Problems that stop the learner still use [StudyUiState.error].
 */
class Notice(val text: String, val actionLabel: String? = null, val onAction: (() -> Unit)? = null)

data class StudyUiState(
    val today: Long = java.time.LocalDate.now().toEpochDay(),
    val loading: Boolean = true,
    val error: String? = null,
    val notice: Notice? = null,
    val pendingWrites: Int = 0,
    /** Why the saved data could not be opened; the app shows its recovery page instead of the tabs. */
    val loadTrouble: StorageTrouble? = null,
    /** Saved rows this version cannot read. They stay in the database and go into exports. */
    val unreadable: Int = 0,
    /** The database was found damaged and replaced by an empty one; true until the learner has been told. */
    val databaseLost: Boolean = false,
    val settings: Settings = Settings(),
    val history: StudyHistory = StudyHistory(),
    val profiles: Map<Exam, ExamProfile> = Exam.entries.associateWith { ExamProfile(it) },
    val sessions: Map<Exam, StudySession> = emptyMap(),
    val plans: Map<Exam, StudyPlan> = emptyMap(),
    val dailyPlans: Map<Exam, StudyPlan> = emptyMap(),
    val courseProgress: Map<Exam, CourseProgress> = emptyMap(),
    val feedback: List<Feedback> = emptyList(),
    val drafts: Map<String, StudyDraft> = emptyMap(),
    val papers: Map<String, PaperRun> = emptyMap(),
    val revisions: Map<String, WritingRevision> = emptyMap(),
    val notebook: Map<String, NotebookEntry> = emptyMap(),
    val marks: Map<String, ReviewMark> = emptyMap(),
) {
    val pack get() = history.packFor(exam)
    val reservations by lazy { PaperReservations(papers.values, exam) }
    val exposure by lazy { PaperExposure(papers.values, exam) }
    val availablePack by lazy { pack?.let(reservations::exclude) }
    val attempts get() = history.attempts
    val journal get() = history.journal(exam)
    val exam get() = settings.exam
    val language get() = settings.language
    val profile get() = profiles.getValue(exam)
    val session get() = sessions[exam]
    val plan get() = plans[exam]
    /** Any saved work, in any mode. Nothing here means the app is still at its first run. */
    val studied get() = attempts.isNotEmpty() || sessions.isNotEmpty() || plans.isNotEmpty() || dailyPlans.isNotEmpty()
    val examAttempts get() = attempts.filter { it.exam == exam }
    val skillStates get() = journal?.states?.values?.toList().orEmpty()
    val priorities get() = plan?.takeIf { it.mode == PlanMode.INTENSIVE }?.prioritySkillIds?.toSet()

    fun roam(today: Long): RoamPlanner? {
        if (exam.isExam) return null
        return RoamPlanner(history.curriculum?.book ?: return null, journal ?: return null, today)
    }

    fun shortPractice(today: Long, skillId: String? = null): PracticeRound? {
        return ExamPractice.short(availablePack ?: return null, journal ?: return null, today, priorities, skillId)
    }

    fun freshExample(): Exercise? {
        val current = session ?: return null
        val item = current.exercise ?: return null
        if (current.finished || current.result?.let { it.correct == false || it.errorType == "SKIPPED" } != true || current.mode != ContentSplit.PRACTICE ||
            current.courseDay != null || current.activities.isNotEmpty() || current.extraPractice >= 2) return null
        val content = availablePack ?: return null
        val reserved = current.exercises.map { it.id }.toSet() + Notebook.pending(notebook.values, attempts, exam)
            .mapNotNull { it.queuedExerciseId }
        val past = examAttempts
        return content.exercises.asSequence().filter {
            it.exam == exam && it.skillId == item.skillId && it.split == ContentSplit.PRACTICE &&
                it.id !in reserved && !StudyPlanner.openResponse(it) && !StudyPlanner.isFamiliar(it, content, past)
        }.minWithOrNull(compareBy({ it in exposure }, { it.format != item.format }, { it.type != item.type },
            { kotlin.math.abs(it.difficulty - item.difficulty) }, { it.expectedSeconds }))
    }

    /** At most one unfinished sitting per exam. */
    val paper: PaperRun? get() = papers.values.filter { it.exam == exam && it.active }.maxByOrNull { it.startedAt }
}
