package com.tomilov.stylishsat.domain

import org.junit.Assert.*
import org.junit.Test

class SectionShelfTest {
    private fun section(id: String) = Sections.of((1..2).map { n -> Exercise("$id-$n", exam = Exam.IELTS, skillId = "ielts_reading",
        split = ContentSplit.PRACTICE, familyId = id, sourceId = id, type = ExerciseType.SHORT_ANSWER, prompt = "?", passage = "Text.",
        acceptedAnswers = listOf("a"), author = "Test fixture") }).single()
    private val sections = listOf("one", "two", "three").map(::section)
    private fun run(id: String, source: String, finished: Long?, abandoned: Boolean = false, started: Long = 1) = PaperRun(id, Exam.IELTS, PaperKind.SECTION,
        strict = false, parts = emptyList(), startedAt = started, finishedAt = finished, abandoned = abandoned, sourceSkillId = "ielts_reading", sourceId = source)

    @Test fun untouchedSectionsComeFirstAndKeepTheirOrder() {
        val answer = Attempt("a", "one-2", 1, Exam.IELTS, "ielts_reading", "a", true, 5)
        val shelf = sectionShelf(sections, listOf(answer, answer.copy(id = "b", exerciseId = "three-1", exam = Exam.SAT)), emptyList())
        assertEquals(listOf("two", "three", "one"), shelf.map { it.section.sourceId })
        assertEquals(listOf(0, 0, 1), shelf.map { it.answered })
        assertEquals(listOf(true, true, false), shelf.map { it.fresh })
    }

    @Test fun closedSittingsStayReachableLatestFirst() {
        val runs = listOf(run("old", "two", 10), run("new", "two", 30), run("left", "two", null, abandoned = true, started = 20),
            run("open", "three", null), run("other", "one", 40).copy(sourceSkillId = "ielts_listening"))
        val shelf = sectionShelf(sections, emptyList(), runs).associateBy { it.section.sourceId }
        assertEquals(listOf("new", "left", "old"), shelf.getValue("two").results.map { it.id })
        assertFalse(shelf.getValue("two").fresh)
        // An open sitting is not a result yet, and a sitting of another skill is not this section's.
        assertTrue(shelf.getValue("three").results.isEmpty())
        assertTrue(shelf.getValue("one").results.isEmpty())
    }
}
