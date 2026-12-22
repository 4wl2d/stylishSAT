package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.*
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class StudySession(
    val id: String = UUID.randomUUID().toString(),
    val exam: Exam,
    val mode: ContentSplit,
    val exercises: List<Exercise>,
    val index: Int = 0,
    val draft: String = "",
    val draftRevision: Int = 0,
    val hintsUsed: Int = 0,
    val startedAt: Long = System.currentTimeMillis(),
    val activeSeconds: Int = 0,
    val result: AnswerResult? = null,
    val finished: Boolean = false,
    val lessonSeen: Boolean = false,
    val recordingPath: String? = null,
    val externalFeedback: String = "",
    val courseDay: Int? = null,
    val coursePlanId: String? = null,
    val daySnapshot: PlanDay? = null,
    val activities: List<PlannedActivity> = emptyList(),
    val lessonSnapshots: List<Lesson> = emptyList(),
    val previousWorkSeconds: Int = 0,
    val manualWorkId: String? = null,
    val resumingDraft: Boolean = false,
    val recordingPaths: List<String> = emptyList(),
    val stoppedEarly: Boolean = false,
    val timeLimitSeconds: Int? = null,
    val continuedWithoutTimeLimit: Boolean = false,
    val reviewGuidanceViewed: Boolean = false,
    /** Optional so 0.5.0 session snapshots resume at exactly the same step. */
    val reason: PracticeReason = PracticeReason.PRACTICE,
    val focus: ExamFocus? = null,
    val introduceSkills: Set<String>? = null,
    val completedWorkIds: Map<Int, String> = emptyMap(),
    val extraPractice: Int = 0,
    /** Working tools for the current step; they never reach marking. */
    val eliminated: List<String> = emptyList(),
    val highlights: List<Int> = emptyList(),
    val note: String = "",
) {
    val activity: PlannedActivity? get() = activities.getOrNull(index)
    val stepCount: Int get() = activities.size.takeIf { it > 0 } ?: exercises.size
    val stepKey: String get() = "$id:$index"
    val workId: String get() = activity?.workId ?: manualWorkId ?: stepKey
    val exercise: Exercise? get() = if (activities.isEmpty()) exercises.getOrNull(index) else exercises.firstOrNull { it.id == activity?.exerciseId && (activity?.exerciseVersion == null || it.version == activity?.exerciseVersion) }
    val answerLockedByTimeLimit: Boolean get() = !continuedWithoutTimeLimit &&
        timeLimitSeconds?.let { previousWorkSeconds.toLong() + activeSeconds >= it } == true
}

@Serializable
data class StudyDraft(
    val exam: Exam, val exerciseId: String, val exerciseVersion: Int, val text: String,
    val workId: String? = null, val elapsedSeconds: Int = 0, val hintsUsed: Int = 0,
    val recordingPath: String? = null, val submitted: Boolean = false,
    val updatedAt: Long = 0,
    val recordingPaths: List<String> = emptyList(),
    val supersededByWorkId: String? = null,
    val timeLimitSeconds: Int? = null,
    val continuedWithoutTimeLimit: Boolean = false,
    val reviewGuidanceViewed: Boolean = false,
    val eliminated: List<String> = emptyList(),
    val highlights: List<Int> = emptyList(),
    val note: String = "",
    /** Time by the day it was spent; older drafts have only [elapsedSeconds]. */
    val secondsByDay: Map<Long, Int> = emptyMap(),
    /** Hides the draft from the lists of open work. Its text stays and comes back with the same question. */
    val dismissedAt: Long? = null,
) { val key: String get() = "${exam.name}:$exerciseId:$exerciseVersion:${workId ?: "legacy"}" }

/** A question the learner marked for review; it appears in the mistake notebook until unmarked. */
@Serializable
data class ReviewMark(val workId: String, val exam: Exam, val marked: Boolean = true, val updatedAt: Long = 0)

@Serializable
data class CourseProgress(
    val exam: Exam, val planId: String, val completedDays: List<Int> = emptyList(),
    /** Dates a planned day was worked to its end, on this route or an earlier one. They count as studied even without an answer. */
    val studiedOn: List<Long> = emptyList(),
    /** The date the last completed day was closed; the next one is planned for the day after. */
    val lastClosedOn: Long? = null,
)
