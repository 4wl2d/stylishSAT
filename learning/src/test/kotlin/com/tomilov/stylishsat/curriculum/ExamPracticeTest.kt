package com.tomilov.stylishsat.curriculum

import com.tomilov.stylishsat.domain.*
import org.junit.Assert.*
import org.junit.Test

class ExamPracticeTest {
    private val pack get() = Books.exams
    private val skills get() = pack.skills.associateBy { it.id }

    @Test fun partialDiagnosticsCoverExactlyTheOriginalSetWithoutEarlierAnswers() {
        for (mode in LearningMode.exams) {
            val original = StudyPlanner.diagnostic(pack, mode)
            val history = mutableListOf<Attempt>()
            repeat(4) {
                assertFalse(StudyPlanner.diagnosticComplete(pack, mode, history))
                val next = ExamPractice.diagnosticSlice(pack, mode, history)
                assertEquals(if (mode == Exam.SAT) 4 else 1, next.size)
                assertTrue(next.all { it.exam == mode && it.split == ContentSplit.DIAGNOSTIC })
                for (item in next) history += item.attempt(history.size, skip = history.size % 2 == 0)
            }
            assertEquals(original.map { it.id }, history.map { it.exerciseId })
            assertTrue(StudyPlanner.diagnosticComplete(pack, mode, history))
            assertTrue(ExamPractice.diagnosticSlice(pack, mode, history).isEmpty())
        }
    }

    @Test fun warmUpsAlternateSectionsRespectIntensivesAndDoNotLeakHeldOutSources() {
        for (mode in LearningMode.exams) {
            val history = mutableListOf<Attempt>()
            val sections = if (mode == Exam.SAT) setOf("Math", "Reading and Writing") else setOf("Academic Reading", "Listening")
            val touched = mutableSetOf<String>()
            repeat(8) { round ->
                val journal = LearningJournal.from(pack, mode, history)
                val quick = requireNotNull(ExamPractice.short(pack, journal, today = 100))
                assertEquals(if (mode == Exam.SAT) 3 else 2, quick.exercises.size)
                assertEquals(sections, quick.exercises.map { skills.getValue(it.skillId).section }.toSet())
                assertEquals(quick.exercises.size, quick.exercises.distinctBy { it.sourceId }.size)
                for (item in quick.exercises) {
                    assertEquals(ContentSplit.PRACTICE, item.split)
                    assertFalse(StudyPlanner.openResponse(item))
                    assertFalse(item.sourceId in StudyPlanner.paperSources(pack))
                    if (round < 3) assertFalse(item.id, history.any { it.exerciseId == item.id })
                    history += item.attempt(history.size)
                    touched += item.skillId
                }
            }
            assertEquals(if (mode == Exam.SAT) 8 else 2, touched.size)
            val journal = LearningJournal.from(pack, mode, history)
            val priorities = setOf(touched.first())
            val focused = requireNotNull(ExamPractice.short(pack, journal, 101, priorities))
            assertTrue(focused.exercises.all { it.skillId in priorities })
            assertEquals(PracticeReason.DUE, focused.reason)
        }
    }

    @Test fun eachNamedPracticeHasAnExplicitContractAndHonoursActivePriorities() {
        val all = ExamFocus.entries.associateWith { focus ->
            val journal = LearningJournal.from(pack, focus.mode, emptyList())
            assertNull(focus.round(pack, journal, 100, emptySet()))
            assertNull(focus.round(pack, LearningJournal.from(pack, LearningMode.FREE_ROAM, emptyList()), 100, null))
            val set = requireNotNull(focus.round(pack, journal, 100, null))
            assertEquals(focus, set.focus)
            assertTrue(set.exercises.all { focus.matches(it, skills[it.skillId]) && it.split == ContentSplit.PRACTICE })
            set.exercises
        }
        assertTrue(all.getValue(ExamFocus.SAT_MATH).all { skills[it.skillId]?.section == "Math" })
        assertTrue(all.getValue(ExamFocus.SAT_TEXT).all { skills[it.skillId]?.section == "Reading and Writing" })
        assertTrue(all.getValue(ExamFocus.LISTENING).all { it.audioAssetPath != null })
        assertTrue(all.getValue(ExamFocus.READING).all { !it.passage.isNullOrBlank() })
        assertEquals(150, all.getValue(ExamFocus.VISUAL).single().minWords)
        assertEquals(250, all.getValue(ExamFocus.ESSAY).single().minWords)
        assertEquals(ExerciseType.SPEAKING, all.getValue(ExamFocus.SPEAKING).single().type)
        val process = pack.exercises.first { it.figure != null && it.type == ExerciseType.WRITING }
        assertTrue(ExamFocus.VISUAL.matches(process, skills[process.skillId]))
        assertFalse(ExamFocus.ESSAY.matches(process, skills[process.skillId]))
    }

    @Test fun ieltsMixedSetsDoNotSurpriseLearnersWithEssaysAndOpenWorkStaysAvailable() {
        val journal = LearningJournal.from(pack, Exam.IELTS, emptyList())
        val set = ExamPractice.adaptive(pack, journal, 100, null, null)
        assertTrue(set.isNotEmpty())
        assertTrue(set.none(StudyPlanner::openResponse))
        for (skill in listOf("ielts_writing", "ielts_speaking")) {
            assertEquals(1, ExamPractice.adaptive(pack, journal, 100, skill, null).size)
            assertEquals(2, ExamPractice.adaptive(pack, journal, 100, skill, setOf(skill)).size)
        }
    }

    @Test fun aMissTargetsAnotherSituationInTheSameSkillWithoutConsumingItsAssessment() {
        val journal = LearningJournal.from(pack, Exam.SAT, emptyList())
        val first = ExamPractice.short(pack, journal, 100)!!.exercises.last()
        val history = listOf(first.attempt(1, correct = false))
        val retry = ExamPractice.short(pack, LearningJournal.from(pack, Exam.SAT, history), 100)!!
        assertEquals(PracticeReason.REPAIR, retry.reason)
        val second = retry.exercises.first()
        assertEquals(first.skillId, second.skillId)
        assertNotEquals(first.sourceId, second.sourceId)
        assertNotEquals(first.familyId, second.familyId)
        val assessment = first.copy(id = "reserved", split = ContentSplit.ASSESSMENT)
        val sibling = assessment.copy(id = "reserved-other")
        val source = pack.copy(exercises = listOf(assessment, sibling))
        assertNull(Notebook.freshItem(source, assessment, listOf(assessment.attempt(2, correct = false))))
    }

    @Test fun rawPaperSubmissionOrderIsIndependentOfRandomIdentifiersAndNeverRecoversFromItself() {
        val items = pack.exercises.filter { it.skillId == "ielts_reading" && it.split == ContentSplit.PRACTICE }.take(2)
        val part = PaperPart("part", "Reading", items)
        val run = PaperRun("run", Exam.IELTS, PaperKind.SECTION, true, listOf(part), startedAt = 100)
        val answers = mapOf(items.first().versionKey to "unrelated guess", items.last().versionKey to items.last().acceptedAnswers.first())
        val scored = PaperScoring.score(part, answers)
        fun result(rowIds: List<String>): LearningJournal {
            val ids = rowIds.iterator()
            val attempts = PaperScoring.attempts(run, part, scored, pack, emptyList(), 110, 100) { ids.next() }
            return LearningJournal.from(pack, run.exam, attempts.reversed())
        }
        val first = result(listOf("z", "a"))
        val second = result(listOf("a", "z"))
        assertEquals(first.states, second.states)
        assertEquals(listOf(false, true), first.events.map { it.attempt.correct })
        assertTrue(first.recovered.isEmpty())
        assertTrue(second.recovered.isEmpty())
        assertTrue(items.first().skillId in second.unresolved)
    }

    @Test fun revisedSourceMetadataCannotChangeTheEvidenceFromTheAnsweredVersion() {
        val items = pack.exercises.filter { it.skillId == "sat_algebra" && it.split == ContentSplit.PRACTICE }
            .distinctBy { it.familyId }.distinctBy { it.sourceId }.take(2)
        val attempts = items.mapIndexed { i, exercise -> exercise.attempt(i) }
        val changed = items.last().copy(version = items.last().version + 1,
            sourceId = items.first().sourceId, familyId = items.first().familyId)
        val updated = pack.copy(version = pack.version + 1, exercises = pack.exercises.map { if (it.id == changed.id) changed else it })
        val before = LearningJournal.from(pack, Exam.SAT, attempts)
        val after = LearningJournal.from(updated, Exam.SAT, attempts)
        assertEquals(setOf("sat_algebra"), before.earned)
        assertEquals(before.states, after.states)
        assertEquals(before.earned, after.earned)
    }

    @Test fun reservingAPaperClosesEverySiblingWithoutBlockingOtherPractice() {
        val question = pack.exercises.first { it.exam == Exam.IELTS && it.passage != null }
        val paper = PaperRun("active", Exam.IELTS, PaperKind.SECTION, true,
            listOf(PaperPart("part", "Reading", listOf(question))), startedAt = 10)
        val locked = PaperReservations(listOf(paper), Exam.IELTS)
        val renamed = question.copy(id = "other", version = 5, familyId = "other", sourceId = "other")
        assertTrue(question in locked)
        assertTrue(renamed in locked)
        assertTrue(renamed.copy(passage = "other text", familyId = question.familyId) in locked)
        assertTrue(renamed.copy(passage = "other text", sourceId = question.sourceId) in locked)
        assertFalse(renamed.copy(passage = "other text") in locked)
        assertTrue(locked.exclude(pack).exercises.none { it.sourceId == question.sourceId })
        assertSame(pack, PaperReservations(listOf(paper), Exam.SAT).exclude(pack))
        assertSame(pack, PaperReservations(listOf(paper.copy(finishedAt = 15)), Exam.IELTS).exclude(pack))
    }
}
