package com.tomilov.stylishsat

import androidx.room.withTransaction
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

/** Route maintenance is exam-only. A saved session, its carried work and plan are committed together. */
internal class StudyPlans(
    private val mutableState: MutableStateFlow<StudyUiState>,
    private val database: StudyDatabase,
    private val writer: StudyWriter,
    private val today: () -> Long,
    private val finishForNow: () -> Boolean,
) {
    /** Refresh future days only; a running day's snapshots remain its recovery contract. */
    fun refreshStoredCourse(exam: Exam, force: Boolean = false) {
        val s = mutableState.value
        if (!exam.isExam) return
        val pack = s.history.exams ?: return
        val selectedPlan = s.plans[exam]
        val old = selectedPlan?.takeIf { it.mode == PlanMode.COURSE } ?: s.dailyPlans[exam] ?: return
        // Open days are dated from today, so every course is planned again once per calendar day.
        val current = old.route?.computedOnEpochDay == today()
        if (!force && current && old.contentVersion == pack.version && old.plannerVersion == StudyPlanner.CURRENT_PLANNER_VERSION) return
        if (s.sessions[exam]?.let { !it.finished && it.courseDay != null } == true) return
        val refreshed = course(s, exam, pack, old)
        val updateSelected = selectedPlan?.mode == PlanMode.COURSE
        mutableState.update { it.copy(dailyPlans = it.dailyPlans + (exam to refreshed),
            plans = if (updateSelected) it.plans + (exam to refreshed) else it.plans) }
        writer.enqueue {
            database.withTransaction {
                database.dao().put(StoredRecord("course_plan:$exam", "course_plan", exam.name, storageJson.encodeToString(refreshed)))
                if (updateSelected) database.dao().put(StoredRecord("plan:$exam", "plan", exam.name, storageJson.encodeToString(refreshed)))
            }
        }
    }
    /** Completed days go in exactly as saved; the route keeps its anchor and continues after the day last closed. */
    private fun course(s: StudyUiState, exam: Exam, pack: ContentPack, old: StudyPlan?, progress: CourseProgress? = s.courseProgress[exam]): StudyPlan {
        val profile = s.profiles.getValue(exam)
        val own = progress?.takeIf { it.planId == old?.id }
        return StudyPlanner.course(pack, exam, s.history.journal(exam)?.states?.values.orEmpty().toList(), s.attempts, old?.createdEpochDay ?: today(),
            profile.dailyMinutes, old?.days?.filter { it.dayNumber in own?.completedDays.orEmpty() }.orEmpty(), profile, today(), old?.route, own?.lastClosedOn)
    }
    /** A planned day counts as studied when it was not stopped early and holds a lesson, an answer or a saved start. */
    private fun worked(session: StudySession, s: StudyUiState): Boolean {
        val work = session.completedWorkIds.values + session.activities.map { it.workId }
        return !session.stoppedEarly && (session.activities.any { it.isLesson } ||
            s.attempts.any { it.workId in work && it.errorType != "SKIPPED" } || s.drafts.values.any { it.workId in work && !it.submitted && it.hasWork })
    }
    fun completeSession(finished: StudySession, savedDrafts: List<StudyDraft> = emptyList()) {
        val s = mutableState.value
        if (!finished.exam.isExam) {
            // Free Roam has no timed course or exam profile to synthesize.
            mutableState.update { it.copy(
                sessions = it.sessions + (finished.exam to finished),
                drafts = it.drafts + savedDrafts.associateBy { draft -> draft.key },
            ) }
            writer.enqueue {
                database.withTransaction {
                    database.dao().put(StoredRecord("session:${finished.exam}", "session", finished.exam.name, storageJson.encodeToString(finished)))
                    for (draft in savedDrafts) {
                        database.dao().put(StoredRecord("draft:${draft.key}", "draft", draft.exam.name, storageJson.encodeToString(draft)))
                    }
                }
            }
            return
        }
        val session = finished
        val profile = if (session.mode == ContentSplit.DIAGNOSTIC) s.profile.copy(diagnosticCompleted = StudyPlanner.diagnosticComplete(s.pack!!, s.exam, s.attempts)) else s.profile
        val currentCourse = s.plan?.takeIf { it.mode == PlanMode.COURSE } ?: s.dailyPlans[s.exam]
        val oldCourse = session.daySnapshot?.let { completedDay ->
            currentCourse?.takeIf { session.coursePlanId == null || it.id == session.coursePlanId }
                ?.copy(days = currentCourse.days.map { if (it.dayNumber == completedDay.dayNumber) completedDay else it })
        } ?: currentCourse
        val progress = session.courseDay?.let { day ->
            oldCourse?.let { course ->
                val saved = s.courseProgress[s.exam]
                val previous = saved?.takeIf { it.planId == course.id } ?: CourseProgress(s.exam, course.id, studiedOn = saved?.studiedOn.orEmpty())
                previous.copy(completedDays = (previous.completedDays + day).distinct(), lastClosedOn = today(),
                    studiedOn = if (worked(session, s)) (previous.studiedOn + today()).distinct() else previous.studiedOn)
            }
        } ?: s.courseProgress[s.exam]
        val plan = if (s.plan?.mode == PlanMode.INTENSIVE) {
            val intensive = s.plan!!
            if (session.mode == ContentSplit.DIAGNOSTIC) {
                val priorities = StudyPlanner.intensive(s.pack!!, s.exam, s.skillStates, today(), 4).prioritySkillIds
                intensive.copy(prioritySkillIds = priorities, blocks = intensive.blocks.map { block -> block.copy(
                    skillIds = if (block.type == PlanBlockType.BREAK) emptyList() else priorities,
                    completed = block.completed || block.type == PlanBlockType.DIAGNOSTIC && profile.diagnosticCompleted,
                ) })
            } else intensive
        } else {
            val fresh = course(s, s.exam, s.pack!!, oldCourse, progress)
            fresh.copy(days = fresh.days.map { day ->
                if (progress?.planId == fresh.id && day.dayNumber in progress.completedDays) oldCourse?.days?.find { it.dayNumber == day.dayNumber } ?: day else day
            })
        }
        val savedCourse = if (plan.mode == PlanMode.COURSE) plan else oldCourse
        mutableState.update { it.copy(
            sessions = it.sessions + (s.exam to finished), profiles = it.profiles + (s.exam to profile), plans = it.plans + (s.exam to plan),
            drafts = it.drafts + savedDrafts.associateBy { draft -> draft.key },
            courseProgress = if (progress == null) it.courseProgress else it.courseProgress + (s.exam to progress),
            dailyPlans = if (savedCourse != null) it.dailyPlans + (s.exam to savedCourse) else it.dailyPlans,
        ) }
        writer.enqueue {
            val records = withContext(Dispatchers.Default) {
                val planJson = storageJson.encodeToString(plan)
                mutableListOf(
                    StoredRecord("session:${s.exam}", "session", s.exam.name, storageJson.encodeToString(finished)),
                    StoredRecord("profile:${s.exam}", "profile", s.exam.name, storageJson.encodeToString(profile)),
                    StoredRecord("plan:${s.exam}", "plan", s.exam.name, planJson),
                ).apply {
                    savedDrafts.forEach { add(StoredRecord("draft:${it.key}", "draft", s.exam.name, storageJson.encodeToString(it))) }
                    progress?.let { add(StoredRecord("course_progress:${s.exam}", "course_progress", s.exam.name, storageJson.encodeToString(it))) }
                    savedCourse?.let { add(StoredRecord("course_plan:${s.exam}", "course_plan", s.exam.name,
                        if (it === plan) planJson else storageJson.encodeToString(it))) }
                }
            }
            database.withTransaction { records.forEach { database.dao().put(it) } }
        }
    }
    fun makePlan(hours: Int? = null) {
        var s = mutableState.value
        if (s.loading || !s.exam.isExam) return
        val pack = s.pack ?: return
        if (hours == null && s.session?.let { !it.finished && it.courseDay != null } == true && s.plan?.mode == PlanMode.COURSE) return
        val requestedMode = if (hours == null) PlanMode.COURSE else PlanMode.INTENSIVE
        if (s.session?.let { !it.finished } == true && (hours != null || s.plan?.mode != requestedMode)) {
            if (!finishForNow()) return
            s = mutableState.value
        }
        val oldCourse = s.plan?.takeIf { it.mode == PlanMode.COURSE } ?: s.dailyPlans[s.exam]
        val plan = if (hours == null) course(s, s.exam, pack, oldCourse)
        else StudyPlanner.intensive(pack, s.exam, s.skillStates, today(), hours).let { intensive ->
            if (!s.profile.diagnosticCompleted) intensive
            else {
                // Placement is already complete. Spend the full time budget on the remaining blocks.
                val ready = intensive.copy(blocks = intensive.blocks.map { block ->
                    if (block.type == PlanBlockType.DIAGNOSTIC) block.copy(completed = true, minutes = 0) else block
                })
                StudyPlanner.recalculateIntensive(ready, hours * 60)
            }
        }
        mutableState.update { it.copy(
            dailyPlans = if (plan.mode == PlanMode.COURSE) it.dailyPlans + (s.exam to plan) else it.dailyPlans,
            plans = it.plans + (s.exam to plan),
        ) }
        writer.enqueue {
            val json = withContext(Dispatchers.Default) { storageJson.encodeToString(plan) }
            database.withTransaction {
                if (plan.mode == PlanMode.COURSE) database.dao().put(StoredRecord("course_plan:${s.exam}", "course_plan", s.exam.name, json))
                database.dao().put(StoredRecord("plan:${s.exam}", "plan", s.exam.name, json))
            }
        }
    }
    /** Another 28 days after a finished route. Answers, drafts and levels carry over; only the day count starts again. */
    fun nextRoute() {
        val s = mutableState.value
        if (s.loading || !s.nextRouteReady) return
        val plan = course(s, s.exam, s.pack ?: return, old = null)
        val progress = CourseProgress(s.exam, plan.id, studiedOn = s.courseProgress[s.exam]?.studiedOn.orEmpty())
        mutableState.update { it.copy(dailyPlans = it.dailyPlans + (s.exam to plan), plans = it.plans + (s.exam to plan),
            courseProgress = it.courseProgress + (s.exam to progress)) }
        writer.enqueue {
            val json = withContext(Dispatchers.Default) { storageJson.encodeToString(plan) }
            database.withTransaction {
                database.dao().put(StoredRecord("course_plan:${s.exam}", "course_plan", s.exam.name, json))
                database.dao().put(StoredRecord("plan:${s.exam}", "plan", s.exam.name, json))
                database.dao().put(StoredRecord("course_progress:${s.exam}", "course_progress", s.exam.name, storageJson.encodeToString(progress)))
            }
        }
    }
    fun recalculate(minutes: Int) {
        val s = mutableState.value
        if (s.loading) return
        val plan = s.plan ?: return
        if (plan.mode != PlanMode.INTENSIVE || plan.blocks.all { it.completed }) return
        val updated = StudyPlanner.recalculateIntensive(plan, minutes.coerceAtLeast(0))
        mutableState.update { it.copy(plans = it.plans + (s.exam to updated)) }
        writer.persist("plan:${s.exam}", "plan", s.exam, updated)
    }
    fun completeBlock(id: String) {
        var s = mutableState.value
        if (s.loading) return
        var plan = s.plan ?: return
        val block = plan.blocks.firstOrNull { it.id == id } ?: return
        val session = s.session?.takeUnless { it.finished }
        val matchingMode = when (block.type) {
            PlanBlockType.DIAGNOSTIC -> ContentSplit.DIAGNOSTIC
            PlanBlockType.LESSON_PRACTICE, PlanBlockType.REVIEW -> ContentSplit.PRACTICE
            PlanBlockType.TIMED_CHECK -> ContentSplit.ASSESSMENT
            else -> null
        }
        if (plan.mode == PlanMode.INTENSIVE && !block.completed && session?.mode == matchingMode &&
            session != null && (matchingMode == ContentSplit.DIAGNOSTIC || session.exercise?.skillId in block.skillIds)) {
            if (!finishForNow()) return
            s = mutableState.value
            plan = s.plan ?: return
        }
        val updated = plan.copy(blocks = plan.blocks.map { if (it.id == id) it.copy(completed = !block.completed) else it })
        mutableState.update { it.copy(plans = it.plans + (s.exam to updated)) }
        writer.persist("plan:${s.exam}", "plan", s.exam, updated)
    }
}
