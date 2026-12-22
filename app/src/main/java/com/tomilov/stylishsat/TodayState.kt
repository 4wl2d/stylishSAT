package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.*
import java.time.ZoneId

/* What Today shows is derived from saved records here; nothing in this file is stored. */

/** An opened question is not work yet. Words, a recording or a note are. */
internal val StudyDraft.hasWork: Boolean
    get() = text.isNotBlank() || recordingPath != null || recordingPaths.isNotEmpty() || note.isNotBlank()

/** Booked time of the current mode's answers that were started and not submitted. */
internal val StudyUiState.openWorkTime: List<Map<Long, Int>> get() = drafts.values.filter { it.exam == exam }.openTime()

internal fun Collection<StudyDraft>.openTime(): List<Map<Long, Int>> =
    filter { !it.submitted && it.supersededByWorkId == null && it.hasWork }.map { it.secondsByDay }

/** Studied days of the current mode: answers, unfinished work and finished course days. */
internal fun StudyUiState.secondsByDay(zone: ZoneId, open: List<Map<Long, Int>> = openWorkTime): Map<Long, Int> =
    StudyRhythm.secondsByDay(examAttempts, zone, open, courseProgress[exam]?.studiedOn.orEmpty())

/** Notebook entries of the current mode that are not resolved yet. */
internal val StudyUiState.openMistakes: Int
    get() = Notebook.mistakes(attempts, exam, marks.values.filter { it.marked }.mapTo(hashSetOf()) { it.workId })
        .count { notebook[it.id]?.resolved != true }

/** The items a timed check would use now. Today names their number before the clock starts. Questions shown in a paper left unmarked only fill gaps. */
internal fun StudyUiState.timedCheck(): List<Exercise> = availablePack?.let { pack ->
    val (shown, unseen) = pack.exercises.partition { it in exposure }
    listOf(unseen, shown).flatMap { StudyPlanner.assessment(pack.copy(exercises = it), exam, examAttempts, limit = 64) }
        .filter { item -> priorities?.contains(item.skillId) != false }.take(8)
}.orEmpty()

/** The course day finished today, for a calm note beside the goal. */
internal val StudyUiState.dayDoneToday: Int?
    get() = courseProgress[exam]?.takeIf { it.lastClosedOn == today && today in it.studiedOn }?.completedDays?.maxOrNull()

/** Calendar days to the exam: 0 on the day itself, negative after it, null without a date or outside the exam modes. */
internal val StudyUiState.daysToExam: Int?
    get() = profile.examDateEpochDay?.takeIf { exam.isExam }?.let { (it - today).toInt() }

/** A finished course, or one with no material left for its open days, can be followed by another 28 days unless an exam date still sets the length of the route. */
internal val StudyUiState.nextRouteReady: Boolean
    get() {
        val course = plan?.takeIf { it.mode == PlanMode.COURSE } ?: return false
        val done = courseProgress[exam]?.takeIf { it.planId == course.id }?.completedDays.orEmpty()
        return course.createdEpochDay < today && done.isNotEmpty() && course.days.all { it.dayNumber in done || it.contentExhausted } &&
            daysToExam?.let { it >= 0 } != true
    }
