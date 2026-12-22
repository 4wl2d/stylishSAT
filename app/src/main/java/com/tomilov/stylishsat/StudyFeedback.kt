package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.Attempt
import com.tomilov.stylishsat.domain.Exercise
import com.tomilov.stylishsat.domain.Feedback

/** The source of text written by a model on this device. Any other source came from outside. */
internal const val LOCAL_AI = "LOCAL_AI"

internal const val EXTERNAL_FEEDBACK = "EXTERNAL_CHATGPT"

/** The saved answer that feedback on [exercise] belongs to. */
internal fun StudyUiState.lastAttempt(exercise: Exercise): Attempt? =
    attempts.lastOrNull { it.exerciseId == exercise.id && it.exerciseVersion == exercise.version && it.exam == exam }

/** Feedback on one answer. Before the answer is saved there is no attempt yet, so its exact exercise version is compared. */
private fun Feedback.isAbout(attemptId: String?, exercise: Exercise) =
    this.attemptId == attemptId && exam == exercise.exam && exerciseId == exercise.id && exerciseVersion == exercise.version

internal fun List<Feedback>.hasFeedback(attemptId: String?, exercise: Exercise, source: String, text: String): Boolean =
    any { it.isAbout(attemptId, exercise) && it.source == source && it.text.trim() == text.trim() }

internal fun List<Feedback>.localAnswer(attemptId: String?, exercise: Exercise): String? =
    lastOrNull { it.isAbout(attemptId, exercise) && it.source == LOCAL_AI }?.text

/** Older versions also put local answers into the field for feedback from elsewhere. Those stay out of it. */
internal fun List<Feedback>.externalText(saved: String): String = if (any { it.source == LOCAL_AI && it.text == saved }) "" else saved
