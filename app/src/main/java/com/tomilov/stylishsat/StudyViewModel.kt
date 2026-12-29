package com.tomilov.stylishsat

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.update.AppUpdates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.tomilov.stylishsat.curriculum.District
import com.tomilov.stylishsat.curriculum.RoamFocus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.time.Clock
import java.util.UUID

class StudyViewModel @JvmOverloads constructor(application: Application, databaseOverride: StudyDatabase? = null, settingsOverride: SettingsStore? = null, private val clockOverride: Clock? = null, updatesOverride: AppUpdates? = null) : AndroidViewModel(application) {
    val runtime = com.tomilov.stylishsat.ai.RuntimeServices.get(application)
    val updates = updatesOverride ?: runtime.updates
    val database = databaseOverride ?: StudyDatabase.get(application)
    val contentRepository = ContentRepository(application, database)
    private val settings: SettingsStore = settingsOverride ?: UserSettings(application)
    /** Read again each time, so a flight to another time zone moves the day at once. */
    private val clock get() = clockOverride ?: Clock.systemDefaultZone()
    private fun today(): Long = LocalDate.now(clock).toEpochDay()
    private fun now(): Long = clock.millis()
    private val mutableState = MutableStateFlow(StudyUiState(today = today()))
    val state = mutableState.asStateFlow()
    private val damaged = DamagedDatabase.of(application)
    internal val writer = StudyWriter(viewModelScope, database, mutableState) { damaged.found }
    private val plans = StudyPlans(mutableState, database, writer, ::today, ::finishForNow)
    val sittings = PaperSessions(mutableState, database, writer, ::now, ::today, ::finishForNow) { plans.refreshStoredCourse(it, force = true) }
    val calculator = CalculatorController()
    val review = StudyReview(mutableState, writer, ::now)
    private val unreadableRecords = UnreadableRecords(java.io.File(application.noBackupFilesDir, "unreadable"))
    val backups = StudyBackups(application, database, writer, viewModelScope, ::now, state, unreadableRecords, ::exported, ::restored) { restored, before ->
        if (before.history.exams == null) loadAll() else loadAll(restored, before)
        // A restored exam date or course changes the days ahead.
        LearningMode.exams.forEach { plans.refreshStoredCourse(it, force = "profile:$it" in restored || "course_progress:$it" in restored) }
    }
    val assist = StudyAssist(viewModelScope, state, runtime.tutorEngine, runtime.speechTranscriber,
        lessons = { contentRepository.contextFor(it.skillId, it.prompt, it.exam) },
        saveFeedback = { text, step -> saveFeedback(text, LOCAL_AI, step) }, applyTranscript = ::applyTranscript)
    private var resumingDraftKey: String? = null
    private val clockWrites = ClockWrites()

    init { retryLoad() }

    /** Also called when an answer or a session ends, so work after midnight and the shown day agree. */
    fun refreshDay() {
        val current = today()
        if (state.value.loading || state.value.today == current) return
        mutableState.update { it.copy(today = current) }
        LearningMode.exams.forEach { plans.refreshStoredCourse(it) }
    }

    /** Milliseconds left of the current day where the learner is. */
    internal fun untilTomorrow(): Long = clock.let { LocalDate.now(it).plusDays(1).atStartOfDay(it.zone).toInstant().toEpochMilli() - it.millis() }

    fun retryLoad() {
        if (state.value.history.exams != null) return
        mutableState.update { it.copy(loading = true, loadTrouble = null) }
        viewModelScope.launch {
            try {
                backups.clearLeftovers()
                loadAll()
                LearningMode.exams.forEach { plans.refreshStoredCourse(it) }
                mutableState.update { it.copy(loading = false) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) {
                val trouble = StorageTrouble.of(e, withContext(Dispatchers.IO) { damaged.found })
                mutableState.update { it.copy(loading = false, loadTrouble = trouble) }
            }
        }
    }

    private suspend fun loadAll(restored: Set<String>? = null, before: StudyUiState? = null) {
        val stored = settings.flow.first()
        val first = !stored.languageChosen && !stored.onboarded
        // If the rest cannot be opened, the page that says so already uses the learner's language and theme.
        if (state.value.history.exams == null) mutableState.update { it.copy(settings = if (first) stored.copy(language = deviceLanguage()) else stored) }
        val (pack, curriculum, records) = coroutineScope {
            val pack = async { contentRepository.initialize() }
            val curriculum = async { contentRepository.curriculum() }
            val records = async { database.dao().records() }
            Triple(pack.await(), curriculum.await(), records.await())
        }
        // A first launch follows the device. Anyone who already studied keeps the language they were using.
        val settings = if (first && records.isEmpty()) stored.copy(language = deviceLanguage()) else stored
        val loaded = withContext(Dispatchers.Default) {
            StudyRecords.decode(pack, curriculum, settings, records).also { it.state.journal }
        }
        // From here on the app may write under any key, so rows it could not read need their copy first.
        val (found, lost) = withContext(Dispatchers.IO) { unreadableRecords.keep(loaded.unreadable) to damaged.found }
        mutableState.update { StudyRecords.merge(it, loaded.state, restored, before).copy(today = today(), unreadable = loaded.unreadable.size,
            databaseLost = lost, loadTrouble = null) }
        if (found > 0) notify(unreadableText(found, Language.EN), unreadableText(found, Language.RU))
    }

    /** The learner has read that the database was replaced; the copy itself stays. */
    fun databaseLossSeen() {
        mutableState.update { it.copy(databaseLost = false) }
        viewModelScope.launch(Dispatchers.IO) { damaged.told() }
    }

    fun stopRecording() { runtime.recorder.requestStop() }
    fun clearError() { mutableState.update { it.copy(error = null) } }
    fun notify(en: String, ru: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        mutableState.update { it.copy(notice = Notice(if (it.language == Language.RU) ru else en, actionLabel, onAction)) }
    }
    /** Only the notice that was shown is dismissed; a newer one stays. */
    fun dismissNotice(shown: Notice) { mutableState.update { if (it.notice === shown) it.copy(notice = null) else it } }
    fun selectExam(exam: Exam) {
        if (resumingDraftKey != null) return
        mutableState.update { it.copy(settings = it.settings.copy(exam = exam)) }
        writer.setting { settings.exam(exam) }
    }
    fun prepareLocalAcceleration() {
        viewModelScope.launch { runtime.acceleration.prepare() }
    }

    fun selectLanguage(language: Language) {
        mutableState.update { it.copy(settings = it.settings.copy(language = language)) }
        writer.setting { settings.language(language) }
    }
    fun setReduceMotion(value: Boolean) {
        mutableState.update { it.copy(settings = it.settings.copy(reduceMotion = value)) }
        writer.setting { settings.reduceMotion(value) }
    }
    /** Presentation preferences other than mode and language. */
    fun changeSettings(change: (Settings) -> Settings) {
        mutableState.update { it.copy(settings = change(it.settings)) }
        writer.setting { settings.update(change) }
    }
    /** The learner's own choice. Off also deletes what was found and downloaded. */
    fun allowUpdates(allowed: Boolean) {
        changeSettings { it.copy(checkUpdates = allowed) }
        if (allowed) updates.check() else updates.forget()
    }
    private fun exported(status: BackupStatus.Exported, at: Long, announce: Boolean) {
        changeSettings { it.copy(lastExportAt = at, lastExportAnswers = status.answers) }
        if (announce) notify("Copy saved: ${Language.EN.answers(status.answers)}.", "Копия сохранена: ${Language.RU.answers(status.answers)}.")
    }
    fun closeExportHint() { val closed = now(); changeSettings { it.copy(exportHintClosedAt = closed) } }
    private fun restored(before: StudyUiState, status: BackupStatus.Restored) {
        // The learner has just used a copy, so the reminder to make one can wait.
        closeExportHint()
        if (before.history.exams == null || before.settings.onboarded || before.studied) return
        // Restored from the first page: open the mode that was practised last instead of asking for one.
        state.value.attempts.maxByOrNull { it.timestampEpochMillis }?.let { selectExam(it.exam) }
        finishOnboarding()
        status.text(Language.EN)?.let { notify(it, status.text(Language.RU).orEmpty()) }
    }
    /** Ends first-run setup. Exam and language were applied live; minutes and the exam date go through the normal profile save. */
    fun finishOnboarding(dailyMinutes: Int? = null, examDate: Long? = null) {
        val s = state.value
        if (s.loading) return
        val profile = s.profile.copy(dailyMinutes = dailyMinutes ?: s.profile.dailyMinutes, examDateEpochDay = examDate ?: s.profile.examDateEpochDay)
        if (profile != s.profile) saveProfile(profile)
        mutableState.update { it.copy(settings = it.settings.copy(onboarded = true)) }
        writer.setting { settings.language(s.language); settings.onboarded(true) }
    }
    fun saveProfile(profile: ExamProfile) {
        mutableState.update { it.copy(profiles = it.profiles + (profile.exam to profile)) }
        writer.persist("profile:${profile.exam}", "profile", profile.exam, profile)
        plans.refreshStoredCourse(profile.exam, force = true)
    }
    fun makePlan(hours: Int? = null) = plans.makePlan(hours)
    fun nextRoute() = plans.nextRoute()
    fun recalculate(minutes: Int) = plans.recalculate(minutes)
    fun completeBlock(id: String) = plans.completeBlock(id)

    /** Seconds added since this response was last saved belong to today; earlier days keep their share. */
    private fun bookedTime(session: StudySession): Map<Long, Int> {
        val exercise = session.exercise ?: return emptyMap()
        val saved = state.value.drafts[StudyDraft(session.exam, exercise.id, exercise.version, "", session.workId).key]
        return StudyRhythm.book(saved?.secondsByDay.orEmpty(),
            session.previousWorkSeconds + session.activeSeconds - (saved?.elapsedSeconds ?: session.previousWorkSeconds), today())
    }
    private fun snapshotDraft(session: StudySession): StudyDraft? {
        val exercise = session.exercise
        return if (exercise != null && session.result == null && session.activity?.isLesson != true) StudyDraft(
            session.exam, exercise.id, exercise.version, session.draft, session.workId,
            session.previousWorkSeconds + session.activeSeconds, session.hintsUsed, session.recordingPath, updatedAt = now(),
            recordingPaths = (session.recordingPaths + listOfNotNull(session.recordingPath)).distinct(),
            timeLimitSeconds = session.timeLimitSeconds, continuedWithoutTimeLimit = session.continuedWithoutTimeLimit,
            reviewGuidanceViewed = session.reviewGuidanceViewed,
            eliminated = session.eliminated, highlights = session.highlights, note = session.note, secondsByDay = bookedTime(session),
        ) else null
    }
    /** [submitted] is the closed draft of this step when only its scratch note changed. */
    private fun saveSession(session: StudySession, editorStep: String? = null, submitted: StudyDraft? = null) {
        val draft = submitted ?: if (session.lessonSeen && !session.finished) snapshotDraft(session) else null
        val drafts = draftUpdates(session, draft)
        mutableState.update { it.copy(sessions = it.sessions + (session.exam to session), drafts = it.drafts + drafts.associateBy { item -> item.key }) }
        writer.enqueue(editorStep?.let { "editor:$it" }.takeIf { drafts.size <= 1 }) {
            database.withTransaction {
                database.dao().put(StoredRecord("session:${session.exam}", "session", session.exam.name, storageJson.encodeToString(session)))
                drafts.forEach { database.dao().put(StoredRecord("draft:${it.key}", "draft", session.exam.name, storageJson.encodeToString(it))) }
            }
        }
    }
    private fun draftUpdates(session: StudySession, draft: StudyDraft?): List<StudyDraft> {
        // Ordinary practice can also discover a pre-work-ID draft. Keep its payload
        // as an explicit alias; subsequent edits belong only to the new work record.
        val previous = state.value.sessions[session.exam]
        val legacySession = previous?.let { it.id == session.id && it.activities.isEmpty() && it.manualWorkId == null && !it.finished && it.result == null } == true
        val legacy = draft?.takeIf { (session.resumingDraft || legacySession) && it.key !in state.value.drafts }?.let {
            state.value.drafts.values.singleOrNull { old -> old.exam == it.exam && old.exerciseId == it.exerciseId &&
                old.exerciseVersion == it.exerciseVersion && old.workId == null && old.supersededByWorkId == null && !old.submitted }
                ?.copy(supersededByWorkId = it.workId)
        }
        return listOfNotNull(legacy, draft)
    }
    private fun restoreStep(session: StudySession): StudySession {
        val exercise = session.exercise ?: return session
        val matching = state.value.drafts.values.filter { it.exam == session.exam && it.exerciseId == exercise.id && it.exerciseVersion == exercise.version && !it.submitted && it.supersededByWorkId == null }
        val existing = if (session.activity != null) matching.firstOrNull { it.workId == session.activity!!.workId }
            else matching.maxByOrNull { it.updatedAt }
        val confident = StudyPlanner.confidentForIndependentPractice(state.value.skillStates.firstOrNull { it.skillId == exercise.skillId })
        val closed = exercise.type !in setOf(ExerciseType.WRITING, ExerciseType.SPEAKING)
        val introduced = session.exercises.take(session.index).any { it.skillId == exercise.skillId }
        val skipLesson = session.introduceSkills?.let { exercise.skillId !in it } ?: confident
        val timed = session.exam.isExam && closed && session.activity?.isLesson != true &&
            (exercise.split == ContentSplit.ASSESSMENT || exercise.split == ContentSplit.PRACTICE && confident)
        return session.copy(
            draft = existing?.text.orEmpty(), hintsUsed = existing?.hintsUsed ?: 0, recordingPath = existing?.recordingPath,
            recordingPaths = existing?.recordingPaths?.ifEmpty { listOfNotNull(existing.recordingPath) }.orEmpty(),
            previousWorkSeconds = existing?.elapsedSeconds ?: 0, activeSeconds = 0, result = null, externalFeedback = "",
            manualWorkId = if (session.activity == null && existing != null) existing.workId ?: "draft-${UUID.randomUUID()}" else null, resumingDraft = existing != null,
            lessonSeen = session.activity?.let { !it.isLesson } ?: (existing != null || session.mode != ContentSplit.PRACTICE || introduced || skipLesson),
            mode = exercise.split,
            // A recovered work item keeps its original contract, including legacy untimed drafts.
            timeLimitSeconds = if (existing != null) existing.timeLimitSeconds else exercise.expectedSeconds.takeIf { timed && it > 0 },
            continuedWithoutTimeLimit = existing?.continuedWithoutTimeLimit ?: false,
            reviewGuidanceViewed = existing?.reviewGuidanceViewed ?: false,
            eliminated = existing?.eliminated.orEmpty(), highlights = existing?.highlights.orEmpty(), note = existing?.note.orEmpty(),
        )
    }
    private fun recordingBlocksStop(): Boolean {
        if (runtime.recorder.state.value !is com.tomilov.stylishsat.speech.RecorderState.RecordingAudio) return false
        mutableState.update { it.copy(error = if (it.language == Language.RU)
            "Остановите запись перед завершением занятия. Запись и черновик сохранятся."
            else "Stop recording before finishing for now. Your recording and draft will be preserved.") }
        return true
    }

    /** Stops a batch without grading its current response. Course work is carried by
     * the same remaining-minutes/snapshot contract as an ordinary checkpoint. */
    fun finishForNow(): Boolean = stopRound(dismiss = false)

    /** Also takes the unsubmitted answer off the lists of open work. Nothing is deleted: the same question brings it back.
     * Course work is always carried to the next day, so it cannot be dismissed. */
    fun dismissDraft(): Boolean = state.value.session?.courseDay == null && stopRound(dismiss = true)

    private fun stopRound(dismiss: Boolean): Boolean {
        refreshDay()
        val s = state.value
        val session = s.session ?: return false
        if (s.loading || session.finished || recordingBlocksStop()) return false
        val draft = snapshotDraft(session)?.let { if (dismiss) it.copy(dismissedAt = now()) else it }
        val activities = if (session.courseDay != null && session.activities.isEmpty()) {
            // Older saved days listed exercises without activity records. Give their
            // already stable step/work IDs the same explicit carry representation.
            session.exercises.take(session.index + 1).mapIndexed { index, exercise ->
                val lesson = if (index == session.index && !session.lessonSeen && exercise.split == ContentSplit.PRACTICE)
                    (session.lessonSnapshots + s.pack?.lessons.orEmpty()).firstOrNull { it.skillId == exercise.skillId } else null
                PlannedActivity("${session.id}:$index", if (index == session.index) session.workId else "${session.id}:$index",
                    if (lesson != null) ActivityKind.LESSON else if (exercise.split == ContentSplit.ASSESSMENT) ActivityKind.ASSESSMENT else ActivityKind.PRACTICE,
                    exercise.skillId, exercise.id, lesson?.estimatedMinutes ?: ((exercise.expectedSeconds + 59) / 60).coerceAtLeast(1) + 2,
                    lessonId = lesson?.id, exerciseVersion = exercise.version, exerciseSnapshot = exercise)
            }
        } else session.activities
        val retained = activities.take(session.index + 1).mapIndexed { index, activity ->
            if (index == session.index && session.result == null) activity.copy(
                remainingMinutes = activity.minutes + activity.remainingMinutes,
                exerciseVersion = session.exercise?.version ?: activity.exerciseVersion,
                exerciseSnapshot = session.exercise ?: activity.exerciseSnapshot,
            ) else activity
        }
        val daySnapshot = session.daySnapshot ?: (s.plan?.takeIf { it.mode == PlanMode.COURSE } ?: s.dailyPlans[s.exam])
            ?.days?.firstOrNull { it.dayNumber == session.courseDay }
        val stopped = session.copy(finished = true, stoppedEarly = true,
            activities = retained,
            daySnapshot = daySnapshot?.let { day ->
                day.copy(activities = retained, exerciseIds = retained.map { it.exerciseId }.distinct(),
                    skillIds = retained.map { it.skillId }.distinct(), isReview = retained.any { it.kind == ActivityKind.REVIEW })
            })
        plans.completeSession(stopped, draftUpdates(session, draft))
        return true
    }

    private fun resolveDraft(key: String, drafts: Map<String, StudyDraft>): StudyDraft? {
        var current = drafts[key] ?: return null
        val visited = mutableSetOf<String>()
        while (current.supersededByWorkId != null) {
            if (!visited.add(current.key)) return null
            current = drafts[current.copy(workId = current.supersededByWorkId).key] ?: return null
        }
        return current.takeUnless { it.submitted }
    }

    private suspend fun exerciseForDraft(draft: StudyDraft): Exercise? = findExercise(draft.exam, draft.exerciseId, draft.exerciseVersion)

    /** The exact exercise version a saved response answered: current pack, open work, plan snapshots, then archived packs. */
    suspend fun findExercise(exam: Exam, exerciseId: String, exerciseVersion: Int): Exercise? {
        fun Exercise.matches() = this.exam == exam && id == exerciseId && version == exerciseVersion
        val s = state.value
        s.papers.values.asSequence().flatMap { it.exercises.asSequence() }.firstOrNull { it.matches() }?.let { return it }
        s.history.packFor(exam)?.exercises?.firstOrNull { it.matches() }?.let { return it }
        s.sessions.values.asSequence().flatMap { it.exercises.asSequence() }.firstOrNull { it.matches() }?.let { return it }
        (s.plans.values + s.dailyPlans.values).asSequence().flatMap { it.days.asSequence() }
            .flatMap { it.activities.asSequence() }.mapNotNull { it.exerciseSnapshot }.firstOrNull { it.matches() }?.let { return it }
        if (!exam.isExam) return null
        // Read one bounded pack at a time; a newer prompt must never replace the
        // version that the saved response actually answered.
        for (header in database.dao().packHeaders().sortedByDescending { it.version }) {
            val archived = database.dao().pack(header.id, header.version) ?: continue
            val exercise = withContext(Dispatchers.Default) {
                storageJson.decodeFromString<ContentPack>(archived.payload).exercises.firstOrNull { it.matches() }
            }
            if (exercise != null) return exercise
        }
        return null
    }

    /** True means the request was queued. Loading stays visible until its exact
     * exercise version, migrated alias and restored session are durably ready. */
    fun resumeDraft(key: String): Boolean {
        val initial = state.value
        if (initial.loading || initial.session?.let { !it.finished } == true || resumingDraftKey != null || recordingBlocksStop()) return false
        val requested = resolveDraft(key, initial.drafts)?.takeIf { it.exam == initial.exam } ?: return false
        val exam = initial.exam
        resumingDraftKey = key
        mutableState.update { it.copy(loading = true, error = null) }
        writer.enqueue {
            val s = state.value
            val draft = resolveDraft(key, s.drafts)
            val exercise = draft?.let { exerciseForDraft(it) }
            val allowed = exercise != null && exercise !in s.reservations && (s.plan?.mode != PlanMode.INTENSIVE ||
                exercise.split == ContentSplit.DIAGNOSTIC || exercise.skillId in s.plan!!.prioritySkillIds.take(3))
            if (resumingDraftKey != key || s.exam != exam || s.session?.let { !it.finished } == true ||
                draft == null || draft.key != requested.key || !allowed) {
                resumingDraftKey = null
                mutableState.update { it.copy(loading = false, error = if (it.language == Language.RU)
                    "Не удалось открыть этот черновик. Проверьте раздел, активное занятие и приоритеты интенсива. Исходные данные сохранены."
                    else "This draft could not be opened. Check the exam, active session and intensive priorities. The saved work is preserved.") }
                return@enqueue
            }
            requireNotNull(draft); requireNotNull(exercise)
            val workId = draft.workId ?: "draft-${UUID.randomUUID()}"
            val restored = StudySession(exam = exam, mode = exercise.split, exercises = listOf(exercise),
                draft = draft.text, hintsUsed = draft.hintsUsed, lessonSeen = true,
                recordingPath = draft.recordingPath, recordingPaths = (draft.recordingPaths + listOfNotNull(draft.recordingPath)).distinct(),
                previousWorkSeconds = draft.elapsedSeconds, manualWorkId = workId, resumingDraft = true, startedAt = now(),
                timeLimitSeconds = draft.timeLimitSeconds, continuedWithoutTimeLimit = draft.continuedWithoutTimeLimit,
                reviewGuidanceViewed = draft.reviewGuidanceViewed, eliminated = draft.eliminated, highlights = draft.highlights, note = draft.note)
            val migrated = draft.copy(workId = workId, dismissedAt = null)
            val updates = listOfNotNull(draft.takeIf { it.workId == null }?.copy(supersededByWorkId = workId), migrated)
            database.withTransaction {
                updates.forEach { database.dao().put(StoredRecord("draft:${it.key}", "draft", exam.name, storageJson.encodeToString(it))) }
                database.dao().put(StoredRecord("session:$exam", "session", exam.name, storageJson.encodeToString(restored)))
            }
            resumingDraftKey = null
            mutableState.update { it.copy(loading = false, sessions = it.sessions + (exam to restored),
                drafts = it.drafts + updates.associateBy { item -> item.key }) }
        }
        return true
    }

    /** An explicit scene or topic is always available, without a diagnostic or a course. */
    fun startRoam(skillId: String? = null, focus: RoamFocus? = null, district: District? = null, mix: Boolean = false) {
        val s = state.value
        if (s.loading || s.exam.isExam || s.session?.finished == false) return
        val planner = s.roam(today()) ?: return
        val round = when {
            focus != null -> planner.focus(focus, district)
            mix -> planner.mix()
            skillId != null -> planner.visit(s.history.curriculum?.book?.bySkill?.get(skillId) ?: return)
            else -> planner.next()
        }
        startRound(round)
    }

    fun startShortPractice(skillId: String? = null) {
        val s = state.value
        if (s.loading || !s.exam.isExam || s.session?.finished == false) return
        s.shortPractice(today(), skillId)?.let(::startRound)
            ?: startSession(ContentSplit.PRACTICE, skillId)
    }

    fun startFocus(focus: ExamFocus) {
        val s = state.value
        if (s.loading || s.session?.finished == false || s.exam != focus.mode) return
        focus.round(s.availablePack ?: return, s.journal ?: return, today(), s.priorities)?.let(::startRound)
    }

    private fun startRound(round: PracticeRound) {
        val s = state.value
        val pack = s.pack ?: return
        val lessons = round.teach.mapNotNull { skillId -> pack.lessons.firstOrNull { it.skillId == skillId } }
        saveSession(restoreStep(StudySession(exam = s.exam, mode = ContentSplit.PRACTICE,
            exercises = round.exercises, reason = round.reason, introduceSkills = round.teach, focus = round.focus,
            lessonSnapshots = lessons, startedAt = now())))
    }

    fun startSession(mode: ContentSplit, skillId: String? = null, shortDiagnostic: Boolean = false) {
        val s = state.value
        if (s.loading || s.session?.finished == false) return
        if (!s.exam.isExam) {
            if (mode == ContentSplit.PRACTICE) startRoam(skillId)
            return
        }
        val pack = s.availablePack ?: return
        val priorities = s.priorities
        if (mode == ContentSplit.PRACTICE && skillId != null && priorities?.contains(skillId) == false) {
            mutableState.update { it.copy(error = if (it.language == Language.RU)
                "В интенсиве другие темы. Вернитесь к ежедневному курсу, чтобы отработать эту."
            else "The intensive covers other skills. Return to the daily course to practise this one.") }
            return
        }
        val exercises = when (mode) {
            ContentSplit.DIAGNOSTIC -> if (shortDiagnostic) ExamPractice.diagnosticSlice(pack, s.exam, s.examAttempts)
                else StudyPlanner.remainingDiagnostic(pack, s.exam, s.examAttempts).take(16)
            ContentSplit.PRACTICE -> ExamPractice.adaptive(pack, s.journal ?: return, today(), skillId, priorities)
            ContentSplit.ASSESSMENT -> s.timedCheck()
        }
        if (exercises.isEmpty()) {
            if (s.paper != null) return reservedMessage()
            mutableState.update { it.copy(error = if (s.language == Language.RU)
                "Новых заданий в этом разделе больше нет. Можно повторить практику или выбрать другую тему."
            else "No fresh items remain here. You can revisit practice or choose another topic.") }
            return
        }
        val lessons = if (mode == ContentSplit.PRACTICE) exercises.distinctBy { it.skillId }.mapNotNull { item ->
            ExamPractice.lessonFor(pack.lessons, item, ExamPractice.visits(s.journal?.bySkill?.get(item.skillId).orEmpty()))
        } else emptyList()
        saveSession(restoreStep(StudySession(exam = s.exam, mode = mode, exercises = exercises,
            lessonSnapshots = lessons, lessonSeen = mode != ContentSplit.PRACTICE, startedAt = now())))
    }

    private fun reservedMessage() {
        mutableState.update { it.copy(error = if (it.language == Language.RU)
            "Этот материал входит в открытый пробный экзамен или раздел. Сначала завершите его."
            else "This material belongs to an open paper or section. Finish that sitting first.") }
    }

    fun startPlannedDay(dayNumber: Int) {
        val s = state.value
        if (s.loading || !s.exam.isExam) return
        if (s.session?.let { !it.finished } == true) return
        val plan = s.plan?.takeIf { it.mode == PlanMode.COURSE } ?: return
        val completed = s.courseProgress[s.exam]?.takeIf { it.planId == plan.id }?.completedDays.orEmpty()
        val nextDay = plan.days.firstOrNull { it.dayNumber !in completed }?.dayNumber ?: return
        if (dayNumber != nextDay) {
            mutableState.update { it.copy(error = if (s.language == Language.RU) "Сначала завершите день $nextDay. Отдельные темы доступны в библиотеке." else "Finish day $nextDay first. Individual topics remain available in the library.") }
            return
        }
        val day = plan.days.firstOrNull { it.dayNumber == dayNumber } ?: return
        val referenced = if (day.activities.isEmpty()) day.exerciseIds.mapNotNull { id -> s.pack?.exercises?.find { it.id == id } }
            else day.activities.mapNotNull { it.exerciseSnapshot ?: s.pack?.exercises?.find { exercise -> exercise.id == it.exerciseId && (it.exerciseVersion == null || exercise.version == it.exerciseVersion) } }
        if (referenced.any { it in s.reservations }) return reservedMessage()
        val continuing = day.activities.filter { it.continuation || it.kind == ActivityKind.REVIEW }.map { it.exerciseId to it.exerciseVersion }.toSet()
        val exercises = referenced.distinctBy { it.id to it.version }.filter {
            it.split != ContentSplit.ASSESSMENT || (it.id to it.version) in continuing || !StudyPlanner.isFamiliar(it, s.pack!!, s.attempts)
        }
        val eligible = exercises.map { it.id to it.version }.toSet()
        val activities = day.activities.filter { activity -> eligible.any { (id, version) -> id == activity.exerciseId && (activity.exerciseVersion == null || version == activity.exerciseVersion) } }
        if (exercises.isEmpty()) { mutableState.update { it.copy(error = if (s.language == Language.RU) "Для этого дня нет подходящих новых материалов. Обновите пакет или выберите практику в библиотеке." else "No suitable fresh material remains for this day. Update the package or use the library.") }; return }
        val mode = exercises.first().split
        saveSession(restoreStep(StudySession(exam = s.exam, mode = mode, exercises = exercises,
            courseDay = dayNumber, coursePlanId = plan.id, daySnapshot = day, activities = activities,
            lessonSnapshots = s.pack!!.lessons.filter { lesson -> activities.any { it.lessonId == lesson.id } },
        )))
    }
    fun draft(text: String, expectedStep: String? = null, expectedRevision: Int? = null) {
        val session = state.value.session ?: return
        if (expectedStep != null && expectedStep != session.stepKey) return
        if (expectedRevision != null && expectedRevision != session.draftRevision) return
        if (session.result == null && !session.finished && !session.answerLockedByTimeLimit && session.draft != text)
            saveSession(session.copy(draft = text), editorStep = expectedStep)
    }
    fun applyTranscript(text: String, expectedStep: String? = null) {
        val session = state.value.session ?: return
        if (expectedStep != null && session.stepKey != expectedStep) return
        if (session.result == null && !session.finished && !session.answerLockedByTimeLimit) saveSession(session.copy(draft = text, draftRevision = session.draftRevision + 1))
    }
    fun tick(expectedStep: String? = null, currentAnswer: String? = null, expectedDraftRevision: Int? = null) {
        val session = state.value.session ?: return
        if (expectedStep != null && session.stepKey != expectedStep) return
        if (state.value.loading || !session.lessonSeen || session.result != null || session.finished || session.answerLockedByTimeLimit) return
        val next = session.copy(activeSeconds = session.activeSeconds + 1)
        // The screen's own ticks reach Room every few seconds. Nothing but the clock can wait here.
        if (expectedStep != null && !next.answerLockedByTimeLimit && !clockWrites.due(session, next)) {
            mutableState.update { it.copy(sessions = it.sessions + (next.exam to next)) }
            return
        }
        // Freeze the latest editor text at expiry and recreate its local text state once.
        // A callback from before an applied transcript must never overwrite that revision.
        saveSession(if (next.answerLockedByTimeLimit) next.copy(
            draft = currentAnswer?.takeIf { expectedDraftRevision == session.draftRevision } ?: session.draft,
            draftRevision = next.draftRevision + 1,
        ) else next, editorStep = expectedStep?.takeUnless { next.answerLockedByTimeLimit })
    }
    /** Writes the seconds that are only on screen: when the app stops and when the learner leaves the session. */
    fun saveClock() = clockWrites.unsaved(state.value.sessions).forEach { saveSession(it, editorStep = it.stepKey) }
    fun continueWithoutTimeLimit(expectedStep: String) {
        val session = state.value.session ?: return
        if (state.value.loading || session.finished || session.result != null || session.stepKey != expectedStep || !session.answerLockedByTimeLimit) return
        saveSession(session.copy(continuedWithoutTimeLimit = true))
    }
    fun hint() {
        val session = state.value.session ?: return
        val exercise = session.exercise ?: return
        if (!state.value.loading && !session.finished && !session.answerLockedByTimeLimit && session.mode == ContentSplit.PRACTICE && session.result == null) saveSession(session.copy(hintsUsed = (session.hintsUsed + 1).coerceAtMost(exercise.hints.size)))
    }
    fun reviewGuidance(expectedStep: String) {
        val s = state.value
        val session = s.session ?: return
        val exercise = session.exercise ?: return
        val pack = s.pack ?: return
        if (s.loading || session.finished || !session.lessonSeen || session.activity?.isLesson == true || session.result != null || session.mode != ContentSplit.PRACTICE ||
            session.stepKey != expectedStep || session.answerLockedByTimeLimit || session.reviewGuidanceViewed) return
        if (s.exam == LearningMode.FREE_ROAM) {
            if (exercise.audioAssetPath == null || exercise.transcript.isNullOrBlank()) return
        } else if (StudyPlanner.practiceChecks(pack, exercise, s.attempts).isEmpty()) return
        saveSession(session.copy(reviewGuidanceViewed = true))
    }
    fun lessonSeen(expectedStep: String? = null) {
        val session = state.value.session ?: return
        if (state.value.loading || session.finished) return
        if (expectedStep != null && expectedStep != session.stepKey) return
        if (session.activity?.isLesson == true) {
            val activity = session.activity!!
            if (activity.remainingMinutes > 0) {
                val done = activity.copy(remainingMinutes = 0)
                saveSession(session.copy(activities = session.activities.map { if (it.id == activity.id) done else it },
                    daySnapshot = session.daySnapshot?.let { day -> day.copy(activities = day.activities.map { if (it.id == activity.id) done else it }) }))
            }
            advanceSession()
        } else saveSession(session.copy(lessonSeen = true, startedAt = now()))
    }
    fun checkpoint(expectedStep: String) {
        val session = state.value.session ?: return
        if (state.value.loading || session.finished) return
        if (session.stepKey != expectedStep || session.result != null || session.activity?.remainingMinutes?.let { it > 0 } != true) return
        advanceSession()
    }
    fun attachRecording(path: String, expectedStep: String? = null) {
        val session = state.value.session ?: return
        if (session.finished || session.result != null || expectedStep != null && expectedStep != session.stepKey) return
        saveSession(session.copy(recordingPath = path, recordingPaths = (session.recordingPaths + listOfNotNull(session.recordingPath) + path).distinct()))
    }
    /** A take without any sound is not kept as an answer. The latest earlier take is selected again. */
    fun detachRecording(path: String, expectedStep: String) {
        val session = state.value.session ?: return
        if (session.finished || session.result != null || session.stepKey != expectedStep) return
        val left = session.recordingPaths - path
        saveSession(session.copy(recordingPaths = left, recordingPath = if (session.recordingPath == path) left.lastOrNull() else session.recordingPath))
    }
    fun submit(skip: Boolean = false, expectedStep: String? = null) {
        submitChecked(skip, expectedStep, verifiedTake = null)
    }

    private fun submitChecked(skip: Boolean, expectedStep: String?, verifiedTake: String?) {
        refreshDay()
        val s = state.value
        val session = s.session ?: return
        val exercise = session.exercise ?: return
        if (s.loading || session.result != null || session.finished || exercise.exam != s.exam ||
            expectedStep != null && expectedStep != session.stepKey) return
        if (runtime.recorder.state.value is com.tomilov.stylishsat.speech.RecorderState.RecordingAudio) {
            mutableState.update { it.copy(error = if (s.language == Language.RU) "Остановите запись перед отправкой ответа." else "Stop recording before submitting the answer.") }
            return
        }
        val take = session.recordingPath
        if (!skip && exercise.type == ExerciseType.SPEAKING && session.draft.isBlank() && take != null && take != verifiedTake) {
            writer.enqueue {
                val usable = runtime.recorder.canSubmit(take)
                val latest = state.value.session
                if (latest?.stepKey != session.stepKey || latest.finished || latest.result != null ||
                    latest.recordingPath != take || latest.draftRevision != session.draftRevision || latest.draft.isNotBlank()) return@enqueue
                if (usable) submitChecked(false, latest.stepKey, take)
                else mutableState.update { it.copy(error = if (it.language == Language.RU)
                    "Запись пуста или недоступна. Запишите ответ ещё раз или введите текст."
                else "This take is empty or unavailable. Record again or type your response.") }
            }
            return
        }
        val result = when {
            skip -> AnswerResult(AnswerStatus.NEEDS_REVIEW, null,
                LocalizedText("Skipped. You can find it in the mistake notebook.", "Пропущено. Задание есть в тетради ошибок."), "SKIPPED")
            exercise.type == ExerciseType.SPEAKING && session.recordingPath != null && session.draft.isBlank() ->
                AnswerResult(AnswerStatus.NEEDS_REVIEW, null, LocalizedText(
                    "Take saved. Listen once for meaning and once for rhythm.", "Запись сохранена. Сначала проверьте смысл, затем ритм."))
            else -> AnswerChecker.check(exercise, session.draft)
        }
        if (result.status == AnswerStatus.INVALID) {
            mutableState.update { it.copy(error = result.message.text(s.language)) }; return
        }
        val now = now()
        val booked = bookedTime(session)
        val attempt = Attempt(
            id = UUID.randomUUID().toString(), exerciseId = exercise.id, exerciseVersion = exercise.version,
            exam = exercise.exam, skillId = exercise.skillId, answer = session.draft, correct = result.correct,
            timestampEpochMillis = now, elapsedSeconds = session.previousWorkSeconds + session.activeSeconds,
            hintsUsed = session.hintsUsed + if (session.reviewGuidanceViewed) 1 else 0,
            isRepeat = StudyPlanner.isFamiliar(exercise, s.pack!!, s.attempts) || exercise in s.exposure,
            errorType = if (skip) "SKIPPED" else result.errorType,
            difficulty = exercise.difficulty, split = exercise.split, expectedSeconds = exercise.expectedSeconds, familyId = exercise.familyId, sourceId = exercise.sourceId, recordingPath = session.recordingPath, localDateEpochDay = today(), workId = session.workId,
            recordingPaths = session.recordingPaths.ifEmpty { listOfNotNull(session.recordingPath) },
            timeLimitSeconds = session.timeLimitSeconds, continuedWithoutTimeLimit = session.continuedWithoutTimeLimit, secondsByDay = booked,
        )
        val completedActivity = session.activity?.copy(remainingMinutes = 0)
        val savedSession = session.copy(result = result,
            completedWorkIds = session.completedWorkIds + (session.index to session.workId),
            activities = session.activities.map { if (it.id == completedActivity?.id) completedActivity else it },
            daySnapshot = session.daySnapshot?.let { day -> day.copy(activities = day.activities.map { if (it.id == completedActivity?.id) completedActivity else it }) },
        )
        val draft = StudyDraft(s.exam, exercise.id, exercise.version, session.draft, session.workId,
            session.previousWorkSeconds + session.activeSeconds, session.hintsUsed, session.recordingPath, submitted = true, updatedAt = now(), recordingPaths = session.recordingPaths.ifEmpty { listOfNotNull(session.recordingPath) },
            timeLimitSeconds = session.timeLimitSeconds, continuedWithoutTimeLimit = session.continuedWithoutTimeLimit,
            reviewGuidanceViewed = session.reviewGuidanceViewed, eliminated = session.eliminated, highlights = session.highlights, note = session.note, secondsByDay = booked)
        mutableState.update { it.copy(history = it.history.plus(listOf(attempt)), sessions = it.sessions + (s.exam to savedSession), drafts = it.drafts + (draft.key to draft)) }
        writer.enqueue {
            database.withTransaction {
                database.dao().put(StoredRecord("attempt:${attempt.id}", "attempt", s.exam.name, storageJson.encodeToString(attempt)))
                database.dao().put(StoredRecord("draft:${draft.key}", "draft", s.exam.name, storageJson.encodeToString(draft)))
                database.dao().put(StoredRecord("session:${s.exam}", "session", s.exam.name, storageJson.encodeToString(savedSession)))
            }
        }
    }
    fun next() {
        if (state.value.session?.result == null) return
        advanceSession()
    }
    /** The original answer stays in history. The extra try is a new, independent practice item. */
    fun tryFresh(expectedStep: String) {
        val s = state.value
        val current = s.session ?: return
        if (s.loading || current.stepKey != expectedStep) return
        val fresh = s.freshExample() ?: return
        advanceSession(fresh)
    }

    private fun advanceSession(insert: Exercise? = null) {
        refreshDay()
        val s = state.value
        val current = s.session ?: return
        if (current.finished) return
        val session = if (insert == null) current else current.copy(
            exercises = current.exercises.toMutableList().apply { add(current.index + 1, insert) },
            extraPractice = current.extraPractice + 1,
        )
        if (session.index + 1 < session.stepCount) {
            saveSession(restoreStep(session.copy(index = session.index + 1, draft = "", hintsUsed = 0, activeSeconds = 0, previousWorkSeconds = 0, manualWorkId = null, resumingDraft = false,
                startedAt = now(), result = null, lessonSeen = session.mode != ContentSplit.PRACTICE, recordingPath = null, recordingPaths = emptyList(), externalFeedback = "")))
            return
        }
        plans.completeSession(session.copy(finished = true))
    }
    fun saveFeedback(text: String, source: String = EXTERNAL_FEEDBACK, expectedStep: String? = null) {
        val s = state.value
        if (s.loading) return
        val session = s.session ?: return
        if (expectedStep != null && session.stepKey != expectedStep) return
        val exercise = session.exercise ?: return
        if (text.isBlank()) return
        val attempt = s.lastAttempt(exercise)
        if (!s.feedback.hasFeedback(attempt?.id, exercise, source, text)) {
            val feedback = Feedback(UUID.randomUUID().toString(), exercise.id, text, source, now(), exerciseVersion = exercise.version, attemptId = attempt?.id, exam = s.exam)
            mutableState.update { it.copy(feedback = it.feedback + feedback) }
            writer.persist("feedback:${feedback.id}", "feedback", s.exam, feedback)
        }
        // The field for feedback from elsewhere comes back as the learner left it. A local answer never goes there.
        if (source != LOCAL_AI) saveSession(session.copy(externalFeedback = text))
    }

    /** A new exam package may have revised or retired a follow-up. Never substitute a different key. */
    suspend fun startFollowUps(): Boolean {
        val s = state.value
        if (s.loading || s.session?.finished == false) return false
        val pack = s.availablePack ?: return false
        val pending = Notebook.pending(s.notebook.values, s.attempts, s.exam)
        val exercises = try {
            pending.mapNotNull { entry ->
                val id = entry.queuedExerciseId ?: return@mapNotNull null
                val version = entry.queuedExerciseVersion
                val item = if (version == null) pack.exercises.firstOrNull { it.id == id }
                    else findExercise(s.exam, id, version)
                item?.takeIf { it.exam == s.exam && it.split == ContentSplit.PRACTICE &&
                    it !in s.reservations && s.priorities?.contains(it.skillId) != false }
            }.distinctBy { it.versionKey }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        val live = state.value
        if (live.loading || live.exam != s.exam || live.session?.finished == false || live.history !== s.history ||
            live.notebook !== s.notebook || live.papers !== s.papers || live.priorities != s.priorities) return false
        if (exercises.isEmpty()) {
            mutableState.update { it.copy(error = if (it.language == Language.RU)
                "Исходные версии недоступны в этом режиме. Проверьте пакет, открытый экзамен и приоритеты. Очередь сохранена."
            else "No queued version is available here. Check the package, open paper or intensive priorities. Your queue is saved.") }
            return false
        }
        saveSession(restoreStep(StudySession(exam = s.exam, mode = ContentSplit.PRACTICE,
            exercises = exercises, reason = PracticeReason.REPAIR, startedAt = now())))
        return true
    }

    private fun liveStep(expectedStep: String): StudySession? = state.value.session?.takeIf {
        !state.value.loading && !it.finished && it.result == null && it.stepKey == expectedStep && it.activity?.isLesson != true
    }

    /** Strike out an option while thinking. Choosing a struck option restores it. */
    fun sessionEliminate(option: String, expectedStep: String) {
        val session = liveStep(expectedStep) ?: return
        saveSession(session.copy(eliminated = if (option in session.eliminated) session.eliminated - option else session.eliminated + option))
    }

    fun sessionHighlight(sentence: Int, expectedStep: String) {
        val session = liveStep(expectedStep) ?: return
        saveSession(session.copy(highlights = if (sentence in session.highlights) session.highlights - sentence else session.highlights + sentence))
    }

    /** Scratch notes follow the editor; they are kept with the draft, not with the answer. Once the answer is checked,
     * its submitted draft takes the new note and nothing else. */
    fun sessionNote(text: String, expectedStep: String) {
        val s = state.value
        val session = s.session?.takeIf { !it.finished && it.stepKey == expectedStep } ?: return
        if (session.note == text) return
        val submitted = if (session.result == null) null else s.drafts.values.firstOrNull {
            it.submitted && it.exam == session.exam && it.workId == session.workId && it.exerciseId == session.exercise?.id }
        saveSession(session.copy(note = text), editorStep = expectedStep, submitted = submitted?.copy(note = text))
    }

    /** Marks a question for later review in the notebook, whatever its result. */
    fun toggleMark(workId: String) {
        val s = state.value
        val current = s.marks[workId]
        val mark = ReviewMark(workId, s.exam, marked = current?.marked != true, updatedAt = now())
        mutableState.update { it.copy(marks = it.marks + (workId to mark)) }
        writer.persist("mark:$workId", "mark", s.exam, mark)
    }

    fun importContent(uri: Uri) {
        writer.enqueue {
            try {
                val raw = withContext(Dispatchers.IO) {
                    (getApplication<Application>().contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException()).use { stream ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val size = stream.read(buffer)
                            if (size < 0) break
                            ImportCheck.size(output.size() + size)
                            output.write(buffer, 0, size)
                        }
                        output.toString("UTF-8")
                    }
                }
                val pack = contentRepository.importPack(raw)
                mutableState.update { current ->
                    StudyRecords.reconcile(current.copy(history = current.history.copy(exams = pack)))
                }
                notify("Package updated. History preserved.", "Пакет обновлён. История сохранена.")
                LearningMode.exams.forEach { plans.refreshStoredCourse(it, force = true) }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (e: Exception) { mutableState.update { it.copy(error = importProblem(e, it.language)) } }
        }
    }
}

private fun deviceLanguage(): Language =
    if (java.util.Locale.getDefault().language == "ru") Language.RU else Language.EN
