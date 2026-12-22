package com.tomilov.stylishsat.domain

import org.junit.Assert.*
import org.junit.Test

class MistakeNotebookTest {
    private fun item(id: String, family: String, skill: String = "sat_algebra", split: ContentSplit = ContentSplit.PRACTICE, difficulty: Int = 2,
        format: QuestionFormat? = null, slip: String? = null) = Exercise(
        id = id, exam = Exam.SAT, skillId = skill, difficulty = difficulty, split = split, familyId = family, sourceId = "$family-$id",
        type = ExerciseType.NUMERIC, prompt = "Solve.", acceptedAnswers = listOf("1"), author = "Test fixture", format = format,
        typicalErrors = listOfNotNull(slip?.let { LocalizedText(it, it) }),
    )

    private fun pack(vararg items: Exercise) = ContentPack(id = "f", version = 1, title = LocalizedText("F", "F"),
        skills = listOf(Skill("sat_algebra", Exam.SAT, LocalizedText("Algebra", "Алгебра"), "Math"), Skill("sat_data", Exam.SAT, LocalizedText("Data", "Данные"), "Math")),
        lessons = emptyList(), exercises = items.toList())

    private fun wrong(exercise: Exercise, id: String = "w-${exercise.id}", at: Long = 1_000, answer: String = "7") =
        Attempt(id, exercise.id, exercise.version, Exam.SAT, exercise.skillId, answer, false, at, familyId = exercise.familyId, sourceId = exercise.sourceId, errorType = "KEY_MISMATCH")

    @Test fun notebookListsWrongAndSkippedAnswersNewestFirstOncePerVersion() {
        val a = item("a", "fa"); val b = item("b", "fb")
        val attempts = listOf(wrong(a, "1", 100), wrong(a, "2", 300), wrong(b, "3", 200).copy(correct = null, errorType = "SKIPPED"),
            wrong(b, "4", 400).copy(correct = true, errorType = null), wrong(a, "5", 500).copy(exam = Exam.IELTS))
        assertEquals(listOf("2", "3"), Notebook.mistakes(attempts, Exam.SAT).map { it.id })
    }

    @Test fun aFreshSiblingFromTheSameFamilyComesFirst() {
        val missed = item("a1", "linear", difficulty = 2)
        val sibling = item("a2", "linear", difficulty = 3)
        val closer = item("a3", "linear", difficulty = 2)
        val other = item("b1", "quadratic", difficulty = 2)
        val pack = pack(missed, sibling, closer, other)
        val attempts = listOf(wrong(missed))
        assertEquals(Notebook.FreshItem(closer, fromFamily = true), Notebook.freshItem(pack, missed, attempts))
        // Already queued or answered siblings are skipped.
        assertEquals(sibling, Notebook.freshItem(pack, missed, attempts, alreadyQueued = setOf("a3"))?.exercise)
        assertEquals(sibling, Notebook.freshItem(pack, missed, attempts + wrong(closer, at = 2_000))?.exercise)
    }

    @Test fun withoutASiblingItFallsBackToAnUnseenPracticeItemWithTheSameSlip() {
        val missed = item("a1", "linear", slip = "Sign error")
        val unrelated = item("b1", "quadratic")
        val sameSlip = item("c1", "rates", slip = "Sign error")
        val otherSkill = item("d1", "tables", skill = "sat_data", slip = "Sign error")
        val assessment = item("e1", "checks", split = ContentSplit.ASSESSMENT, slip = "Sign error")
        val pack = pack(missed, unrelated, sameSlip, otherSkill, assessment)
        val fresh = Notebook.freshItem(pack, missed, listOf(wrong(missed)))
        assertEquals(Notebook.FreshItem(sameSlip, fromFamily = false), fresh)
        assertNull(Notebook.freshItem(pack(missed), missed, listOf(wrong(missed))))
    }

    @Test fun followUpsLeaveTheQueueOnceAnsweredAfterQueueing() {
        val entry = NotebookEntry("w", Exam.SAT, "a1", 1, queuedExerciseId = "a2", queuedExerciseVersion = 1, queuedAt = 1_000)
        val earlier = Attempt("x", "a2", 1, Exam.SAT, "sat_algebra", "1", true, 500)
        assertEquals(listOf(entry), Notebook.pending(listOf(entry), listOf(earlier), Exam.SAT))
        assertEquals(emptyList<NotebookEntry>(), Notebook.pending(listOf(entry), listOf(earlier.copy(id = "y", timestampEpochMillis = 1_500)), Exam.SAT))
        assertEquals(emptyList<NotebookEntry>(), Notebook.pending(listOf(entry), emptyList(), Exam.IELTS))
    }

    @Test fun markedQuestionsJoinTheNotebookEvenWhenCorrect() {
        val a = item("a", "fa")
        val right = wrong(a, "r", 100).copy(correct = true, errorType = null, workId = "run:a@1")
        assertEquals(emptyList<Attempt>(), Notebook.mistakes(listOf(right), Exam.SAT))
        assertEquals(listOf("r"), Notebook.mistakes(listOf(right), Exam.SAT, marked = setOf("run:a@1")).map { it.id })
    }

    @Test fun filtersBySkillCauseAndMissingNoteAddUp() {
        val a = wrong(item("a", "fa"), "a", 400); val b = wrong(item("b", "fb"), "b", 300)
        val c = wrong(item("c", "fc", skill = "sat_data"), "c", 200); val d = wrong(item("d", "fd", skill = "sat_data"), "d", 100)
        val list = listOf(a, b, c, d)
        val entries = listOf(
            NotebookEntry("a", Exam.SAT, "a", 1, note = "Sign", cause = MistakeCause.CALCULATION_OR_SLIP),
            NotebookEntry("b", Exam.SAT, "b", 1, cause = MistakeCause.CALCULATION_OR_SLIP, note = "  "),
            NotebookEntry("c", Exam.SAT, "c", 1, cause = MistakeCause.GUESSED, resolved = true),
        ).associateBy { it.attemptId }
        fun ids(filter: NotebookFilter) = Notebook.filter(list, entries, filter).map { it.id }
        assertEquals(listOf("a", "b", "d"), ids(NotebookFilter()))
        assertEquals(listOf("c"), ids(NotebookFilter(NotebookStatus.RESOLVED)))
        assertEquals(listOf("a", "b", "c", "d"), ids(NotebookFilter(NotebookStatus.ALL)))
        assertEquals(listOf("c", "d"), ids(NotebookFilter(NotebookStatus.ALL, skillId = "sat_data")))
        assertEquals(listOf("a", "b"), ids(NotebookFilter(cause = MistakeCause.CALCULATION_OR_SLIP)))
        assertEquals(listOf("b", "d"), ids(NotebookFilter(withoutNote = true)))
        assertEquals(listOf("b"), ids(NotebookFilter(NotebookStatus.ALL, "sat_algebra", MistakeCause.CALCULATION_OR_SLIP, withoutNote = true)))
        assertEquals(emptyList<String>(), ids(NotebookFilter(skillId = "sat_data", cause = MistakeCause.GUESSED)))
        assertFalse(NotebookFilter(NotebookStatus.ALL).narrowed)
        assertTrue(NotebookFilter(withoutNote = true).narrowed)
    }

    @Test fun queueingManyMistakesNeverReservesOneQuestionTwice() {
        val first = item("a1", "linear"); val second = item("a2", "linear")
        val sibling = item("a3", "linear"); val spare = item("b1", "quadratic")
        val pack = pack(first, second, sibling, spare)
        val attempts = listOf(wrong(first), wrong(second))
        val picked = Notebook.freshItems(pack, Exam.SAT, linkedMapOf("w1" to first, "w2" to second), attempts)
        assertEquals(mapOf("w1" to Notebook.FreshItem(sibling, true), "w2" to Notebook.FreshItem(spare, false)), picked)
        // Nothing is left for the second mistake once the spare question already waits in the queue.
        assertEquals(setOf("w1"), Notebook.freshItems(pack, Exam.SAT, linkedMapOf("w1" to first, "w2" to second), attempts, setOf("b1")).keys)
        // Picking one by one and together agree.
        assertEquals(Notebook.freshItem(pack, first, attempts), picked["w1"])
    }
}
