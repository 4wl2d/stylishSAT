package com.tomilov.stylishsat.domain

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Names, warnings, open work and counts shown around a sitting. */
class PaperReviewTest {
    private val pack: ContentPack by lazy {
        ContentPackCodec.decode(listOf(File("src/main/assets/content/seed-v1.json"), File("app/src/main/assets/content/seed-v1.json")).first { it.isFile }.readText())
    }
    private fun item(id: String, source: String = "a", type: ExerciseType = ExerciseType.SHORT_ANSWER, answers: List<String> = listOf("noon"), exam: Exam = Exam.IELTS,
        skill: String = "ielts_reading", format: QuestionFormat? = null) = Exercise(id, exam = exam, skillId = skill, split = ContentSplit.PRACTICE, familyId = source,
        type = type, prompt = "Write ONE WORD.", passage = "Text", acceptedAnswers = answers, format = format, author = "Test fixture")
    private fun run(vararg parts: PaperPart, exam: Exam = Exam.IELTS, answers: Map<String, String> = emptyMap(), submitted: List<String> = emptyList()) =
        PaperRun("run", exam, PaperKind.SECTION, true, parts.toList(), answers = answers, submittedParts = submitted, startedAt = 0)

    @Test fun stagesHaveReadableNamesInBothLanguages() {
        assertEquals(listOf("R&W 1", "R&W 2", "Math 1", "Math 2", "Reading", "Listening", "Task 1", "Task 2"),
            listOf("RW1", "RW2", "MATH1", "MATH2", "READING", "LISTENING", "TASK1", "TASK2").map(::stageLabel))
        assertEquals("Reading and Writing, Module 2", stageTitle("RW2", Language.EN))
        assertEquals("Reading and Writing, модуль 2", stageTitle("RW2", Language.RU))
        assertEquals("Math, модуль 1", stageTitle("MATH1", Language.RU))
        Language.entries.forEach { l ->
            assertEquals("Academic Reading", stageTitle("READING", l)); assertEquals("Listening", stageTitle("LISTENING", l)); assertEquals("Writing Task 1", stageTitle("TASK1", l))
        }
        // The stored English titles of SAT modules read the same.
        listOf("RW1", "MATH2").forEach { assertEquals(ExamPapers.satModule(pack, emptyList(), it, null).title, stageTitle(it, Language.EN)) }
    }

    @Test fun eachTimeWarningAppearsOnceAndShortPartsSkipTheEarlyOnes() {
        fun warnings(limit: Int, from: Int = limit) = (from downTo 0).zipWithNext().mapNotNull { (before, now) -> timeWarning(before, now, limit)?.let { it to now } }
        assertEquals(listOf(10 to 600, 5 to 300, 1 to 60), warnings(32 * 60))
        assertEquals(listOf(10 to 600, 5 to 300, 1 to 60), warnings(20 * 60))
        assertEquals(listOf(5 to 300, 1 to 60), warnings(15 * 60))
        assertEquals(listOf(1 to 60), warnings(120))
        assertEquals(emptyList<Pair<Int, Int>>(), warnings(90))
        assertEquals("Resuming below a warning does not repeat it", listOf(1 to 60), warnings(32 * 60, from = 280))
        assertEquals("A jump reports the nearest one", 5, timeWarning(700, 200, 32 * 60))
        assertNull(timeWarning(70, 0, 32 * 60)); assertNull(timeWarning(-1, -2, 32 * 60))
    }

    @Test fun timeIsSpokenInWordsThatChangeOnceAMinute() {
        assertEquals(listOf("10 minutes left", "5 minutes left", "1 minute left"), TIME_WARNING_MINUTES.map { timeLeft(it, Language.EN) })
        assertEquals(listOf("Осталось 10 минут", "Осталось 5 минут", "Осталась 1 минута"), TIME_WARNING_MINUTES.map { timeLeft(it, Language.RU) })
        assertEquals(setOf("22 minutes"), (22 * 60..22 * 60 + 59).map { clockWords(it, Language.EN) }.toSet())
        assertEquals("41 секунда", clockWords(41, Language.RU))
    }

    @Test fun aHiddenClockReturnsForTheLastFiveMinutes() {
        assertTrue(clockHidden(true, 301)); assertTrue("An untimed part has no last minutes", clockHidden(true, null))
        assertFalse(clockHidden(true, 300)); assertFalse(clockHidden(true, -40)); assertFalse(clockHidden(false, 900))
    }

    @Test fun questionNumbersAreShortenedToRanges() {
        assertEquals("4, 9–12, 31", numberRanges(listOf(31, 4, 9, 10, 11, 12)))
        assertEquals("Two neighbours are not a range", "1, 2, 5", numberRanges(listOf(1, 2, 5)))
        assertEquals("", numberRanges(emptyList()))
    }

    @Test fun onlyACompletePracticeSectionIsSubmittedWithoutAsking() {
        val number = item("n", type = ExerciseType.NUMERIC, answers = listOf("1/2"))
        val part = PaperPart("p", "P", listOf(item("q1"), number))
        fun asks(strict: Boolean, answer: String, value: String) = run(part, answers = mapOf("q1@1" to answer, "n@1" to value)).copy(strict = strict).asksBeforeSubmitting(part)
        assertFalse(asks(false, "noon", "0.5"))
        assertTrue("A blank", asks(false, " ", "0.5")); assertTrue("Not a number", asks(false, "noon", "half"))
        assertTrue("Exam conditions always ask", asks(true, "noon", "0.5"))
        assertEquals(SourceCheck(null, listOf(1, 2), listOf(1), emptyList(), listOf(2)), run(part, answers = mapOf("n@1" to "half")).openWork(part))
    }

    @Test fun theStartPageCountsThePaperThatWillStart() {
        val both = ExamPapers.SatSection.entries
        val sat = ExamPapers.outline(PaperKind.SAT, both, pack, emptyList())
        assertEquals(listOf("RW1", "RW2", "MATH1", "MATH2"), sat.map { it.stage })
        assertEquals("The first module is the one that opens", ExamPapers.open(PaperKind.SAT, both, pack, emptyList()).parts.single().exercises, sat.first().exercises)
        assertEquals("No question is counted twice", sat.sumOf { it.exercises.size }, sat.flatMap { part -> part.exercises.map { it.id } }.toSet().size)
        assertEquals((2 * 32 + 10 + 2 * 35) * 60, ExamPapers.totalSeconds(sat))
        assertEquals("One section has no break", 2 * 35 * 60, ExamPapers.totalSeconds(ExamPapers.outline(PaperKind.SAT, listOf(ExamPapers.SatSection.MATH), pack, emptyList())))
        val used = sat.last().exercises.map { Attempt("a-${it.id}", it.id, it.version, Exam.SAT, it.skillId, "", null, 1) }
        assertTrue("What is already answered is not offered again", ExamPapers.outline(PaperKind.SAT, both, pack, used).none { part -> part.exercises.any { item -> used.any { it.exerciseId == item.id } } })
        val writing = ExamPapers.outline(PaperKind.IELTS_WRITING, emptyList(), pack, emptyList())
        assertEquals(60 * 60, ExamPapers.totalSeconds(writing))
    }

    @Test fun aSectionIsSummedUpWithoutRepeatingItsTitle() {
        val part = PaperPart("a", "Theatre", listOf(item("q1"), item("q2")))
        val section = run(part, answers = mapOf("q1@1" to "noon"), submitted = listOf("a"))
        assertEquals("1/2", section.summary(emptyList(), Language.EN))
    }

    @Test fun openWorkIsListedByPassageAndAsOneListForAModule() {
        val number = item("n", "b", ExerciseType.NUMERIC, listOf("1/2"))
        val part = PaperPart("p", "P", listOf(item("q1"), item("q2"), number, item("q4", "b")))
        val run = run(part, answers = mapOf("q1@1" to "noon", "q2@1" to "  ", "n@1" to "half")).copy(flagged = listOf("q1@1", "q4@1"))
        assertEquals(listOf(SourceCheck("a", listOf(1, 2), listOf(2), listOf(1), emptyList()), SourceCheck("b", listOf(3, 4), listOf(4), listOf(4), listOf(3))),
            run.sourceChecks(part))
        assertEquals(listOf(SourceCheck(null, listOf(1, 2, 3, 4), listOf(2, 4), listOf(1, 4), listOf(3))), run.sourceChecks(part.copy(oneAtATime = true)))
    }

    @Test fun aFinishedPaperKeepsTheMarksItWasGiven() {
        val part = PaperPart("RW1", "Module", listOf(item("q1", "a", ExerciseType.NUMERIC, listOf("7.5")), item("q2", "b"), item("q3", "c")), stage = "RW1")
        val open = PaperPart("RW2", "Next", listOf(item("q4", "d")), stage = "RW2")
        val run = run(part, open, answers = mapOf("q1@1" to "7,5", "q2@1" to "noon", "q4@1" to "noon"), submitted = listOf("RW1"))
        assertEquals("Today the checker reads a decimal comma", true, PaperScoring.score(part, run.answers).first().correct)
        fun attempt(id: String, exercise: String, answer: String, correct: Boolean?, error: String?, runId: String? = "run") =
            Attempt(id, exercise, 1, Exam.IELTS, "ielts_reading", answer, correct, 1, errorType = error, runId = runId)
        val history = listOf(attempt("a1", "q1", "7,5", false, "NUMERIC_FORMAT"), attempt("a3", "q3", "", null, "SKIPPED"), attempt("later", "q1", "7.5", true, null, runId = null))
        val outcomes = PaperScoring.recorded(run, history).getValue(part)
        assertEquals(listOf(false, true, null), outcomes.map { it.correct })
        assertEquals(listOf("NUMERIC_FORMAT", null, "SKIPPED"), outcomes.map { it.errorType })
        // A question without its own attempt is marked from the saved text.
        assertEquals(listOf("a1", null, "a3"), outcomes.map { it.attempt?.id })
        assertEquals(PaperScoring.Raw(1, 3, 2, 0), PaperScoring.raw(outcomes))
        assertEquals("R&W 1 1/3", run.summary(history, Language.EN))
        assertEquals("Without attempts the saved text is marked", "R&W 1 2/3", run.summary(emptyList(), Language.RU))
        assertEquals(listOf(part), PaperScoring.recorded(run, history).keys.toList())
    }

    @Test fun essaysAreSummedUpInWords() {
        val task = PaperPart("TASK1", "Writing Task 1", listOf(item("w", type = ExerciseType.WRITING, answers = emptyList())), stage = "TASK1")
        val run = run(task, answers = mapOf("w@1" to "one two three"), submitted = listOf("TASK1"))
        assertEquals("Task 1: 3 words", run.summary(emptyList(), Language.EN))
        assertEquals("Task 1: 3 слова", run.summary(emptyList(), Language.RU))
        assertTrue(breakdown(PaperScoring.score(task, run.answers)).isEmpty())
    }

    @Test fun countsAreGroupedBySkillForSatAndByFormatForIeltsInPaperOrder() {
        val sat = listOf(item("s1", exam = Exam.SAT, skill = "sat_craft"), item("s2", exam = Exam.SAT, skill = "sat_information"), item("s3", exam = Exam.SAT, skill = "sat_craft"))
        assertEquals(listOf(Breakdown("sat_craft", null, 1, 1, 2), Breakdown("sat_information", null, 0, 0, 1)),
            breakdown(PaperScoring.score(PaperPart("RW1", "M", sat), mapOf("s1@1" to "noon", "s2@1" to "dawn"))))
        val choice = item("i1", type = ExerciseType.MULTIPLE_CHOICE, answers = listOf("TRUE")).copy(options = listOf("FALSE", "TRUE", "NOT GIVEN"))
        val typed = item("i2", answers = listOf("FALSE")).copy(prompt = "Write TRUE, FALSE, or NOT GIVEN: it rained.")
        val ielts = listOf(choice, item("i3"), typed, item("i4", format = QuestionFormat.TABLE_COMPLETION))
        assertEquals(listOf(Breakdown("ielts_reading", QuestionFormat.TRUE_FALSE_NOT_GIVEN, 2, 0, 2), Breakdown("ielts_reading", QuestionFormat.SHORT_ANSWER, 0, 1, 1),
            Breakdown("ielts_reading", QuestionFormat.TABLE_COMPLETION, 0, 0, 1)),
            breakdown(PaperScoring.score(PaperPart("p", "P", ielts), mapOf("i1@1" to "TRUE", "i2@1" to "FALSE", "i4@1" to "dawn"))))
        assertTrue(pack.exercises.filter { it.exam == Exam.IELTS && !StudyPlanner.openResponse(it) }.all { it.askedFormat != null })
    }

    @Test fun answersOfAnAbandonedPartStayReadableWithoutMarks() {
        val done = PaperPart("one", "One", listOf(item("q1")))
        val open = PaperPart("two", "Two", listOf(item("q2", "b"), item("q3", "b")))
        val run = run(done, open, PaperPart("three", "Three", listOf(item("q4", "c"))), answers = mapOf("q1@1" to "noon", "q3@1" to "my text"), submitted = listOf("one"))
        assertTrue("Nothing is unmarked while the sitting is open", run.unmarkedAnswers().isEmpty())
        assertEquals(mapOf(open to listOf(NumberedAnswer(2, open.exercises[1], "my text"))), run.abandon().unmarkedAnswers())
    }

    @Test fun eachSectionKnowsItsLatestMarkedSitting() {
        fun sitting(id: String, source: String, finishedAt: Long?, kind: PaperKind = PaperKind.SECTION) =
            PaperRun(id, Exam.IELTS, kind, false, emptyList(), startedAt = 0, finishedAt = finishedAt, sourceId = source)
        val runs = listOf(sitting("new", "a", 20), sitting("old", "a", 10), sitting("open", "a", null), sitting("left", "b", null).copy(abandoned = true),
            sitting("paper", "c", 30, PaperKind.IELTS_READING))
        assertEquals(mapOf("a" to "new"), Sections.latest(runs, Exam.IELTS).mapValues { it.value.id })
        assertTrue(Sections.latest(runs, Exam.SAT).isEmpty())
    }

    @Test fun aRouteRebuiltAfterAPaperNoLongerPlansItsQuestions() {
        fun planned(history: List<Attempt>) = StudyPlanner.course(pack, Exam.SAT, StudyPlanner.statesFromAttempts(pack, history), history, 20, 30, todayEpochDay = 20)
            .days.flatMap { it.activities }.filter { it.kind == ActivityKind.ASSESSMENT }.map { it.exerciseId }.toSet()
        var run = ExamPapers.open(PaperKind.SAT, ExamPapers.SatSection.entries, pack, emptyList()).let { PaperRun("run", Exam.SAT, PaperKind.SAT, true, it.parts, startedAt = 0, plannedStages = it.planned) }
        var history = emptyList<Attempt>()
        var id = 0
        while (run.active) {
            val sent = requireNotNull(run.endBreak().submit(run.part!!.id, pack, history, PaperExposure.NONE, 0, 20) { "a${id++}" })
            history = history + sent.attempts; run = sent.run
        }
        val used = history.map { it.exerciseId }.toSet()
        assertTrue("The old route relied on questions of the paper", planned(emptyList()).any { it in used })
        assertTrue(planned(history).none { it in used })
    }
}
