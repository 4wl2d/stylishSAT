package com.tomilov.stylishsat.domain

/*
 * What the screens show about a sitting: names, warnings, open work and raw counts. Nothing here changes an answer or a mark.
 */

/** Short name of an exam stage for lists of results: "R&W 1", "Math 2", "Task 1". Exam terms stay English in both languages. */
fun stageLabel(stage: String): String = when (stage) {
    "READING" -> "Reading"
    "LISTENING" -> "Listening"
    else -> stage.replace(Regex("^RW(?=\\d)"), "R&W ").replace(Regex("^MATH(?=\\d)"), "Math ").replace(Regex("^TASK(?=\\d)"), "Task ")
}

/** Full name of an exam stage, for headings and sentences. */
fun stageTitle(stage: String, l: Language): String = when {
    stage == "READING" -> "Academic Reading"
    stage.startsWith("TASK") -> "Writing ${stageLabel(stage)}"
    stage.startsWith("RW") || stage.startsWith("MATH") -> LocalizedText("Module", "модуль").text(l).let { module ->
        "${if (stage.startsWith("RW")) "Reading and Writing" else "Math"}, $module ${stage.last()}"
    }
    else -> stageLabel(stage)
}

/** Minutes left that are worth a short notice. */
val TIME_WARNING_MINUTES = listOf(10, 5, 1)

/**
 * The warning passed between two readings of a clock, in minutes, or null. Each fires once, and not after resuming below it.
 * A clock shorter than twice the warning skips it: "10 minutes left" says nothing at the start of a 15-minute part.
 */
fun timeWarning(previousSeconds: Int, remainingSeconds: Int, limitSeconds: Int): Int? = TIME_WARNING_MINUTES.lastOrNull { minutes ->
    limitSeconds >= minutes * 120 && previousSeconds > minutes * 60 && remainingSeconds in 1..minutes * 60
}

/**
 * Question numbers that need another look before a part is submitted, for one passage or recording.
 * A module has no shared sources, so it is a single group and [sourceId] is null. A number minus one is the question's index in its part.
 */
data class SourceCheck(val sourceId: String?, val numbers: List<Int>, val blank: List<Int>, val flagged: List<Int>, val unreadable: List<Int>)

fun PaperRun.sourceChecks(part: PaperPart): List<SourceCheck> = part.exercises.withIndex()
    .groupBy { (_, item) -> item.sourceId.takeUnless { part.oneAtATime } }
    .map { (sourceId, items) ->
        fun numbers(test: (Exercise) -> Boolean) = items.filter { test(it.value) }.map { it.index + 1 }
        SourceCheck(sourceId, numbers { true }, numbers { answers[it.versionKey].isNullOrBlank() }, numbers { it.versionKey in flagged },
            numbers { AnswerChecker.unreadable(it, answers[it.versionKey].orEmpty()) })
    }

/** A typed answer with its question's number. */
data class NumberedAnswer(val number: Int, val exercise: Exercise, val answer: String)

/** Answers typed in parts that were never submitted, so an abandoned essay can still be read and copied. They have no marks. */
fun PaperRun.unmarkedAnswers(): Map<PaperPart, List<NumberedAnswer>> = if (!abandoned) emptyMap() else
    parts.filter { it.id !in submittedParts }.associateWith { part ->
        part.exercises.mapIndexed { index, item -> NumberedAnswer(index + 1, item, answers[item.versionKey].orEmpty()) }.filter { it.answer.isNotBlank() }
    }.filterValues { it.isNotEmpty() }

/** Format of a closed question. Early items carry none, so it is read from the way they are answered. */
val Exercise.askedFormat: QuestionFormat?
    get() {
        if (format != null || StudyPlanner.openResponse(this)) return format
        val labels = options.ifEmpty { labelChoices }.map { it.uppercase() }.toSet()
        return when {
            labels == setOf("TRUE", "FALSE", "NOT GIVEN") -> QuestionFormat.TRUE_FALSE_NOT_GIVEN
            labels == setOf("YES", "NO", "NOT GIVEN") -> QuestionFormat.YES_NO_NOT_GIVEN
            type == ExerciseType.MULTIPLE_CHOICE -> QuestionFormat.MULTIPLE_CHOICE
            else -> QuestionFormat.SHORT_ANSWER
        }
    }

/** Raw counts for one SAT skill, or for one question format of an IELTS skill. [skipped] questions are part of [total] and are not wrong answers. */
data class Breakdown(val skillId: String, val format: QuestionFormat?, val correct: Int, val skipped: Int, val total: Int)

/** Closed questions grouped in the order the paper asked them. No score or band is derived. */
fun breakdown(outcomes: List<PaperScoring.Outcome>): List<Breakdown> = outcomes.filterNot { StudyPlanner.openResponse(it.exercise) }
    .groupBy { it.exercise.skillId to if (it.exercise.exam == Exam.IELTS) it.exercise.askedFormat else null }
    .map { (key, items) -> Breakdown(key.first, key.second, items.count { it.correct == true }, items.count { it.correct == null }, items.size) }

/** Submitted parts in one line, as recorded: "R&W 1 20/27, Math 1 15/22" or "Task 1: 250 words". */
fun PaperRun.summary(history: List<Attempt>, l: Language): String = PaperScoring.recorded(this, history).entries.joinToString(", ") { (part, outcomes) ->
    val raw = PaperScoring.raw(outcomes)
    val name = part.stage?.let(::stageLabel) ?: part.title
    if (raw.closed > 0) "$name ${raw.correct}/${raw.closed}" else "$name: ${l.words(outcomes.sumOf { AnswerChecker.wordCount(it.answer) })}"
}
