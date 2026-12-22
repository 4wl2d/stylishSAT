package com.tomilov.stylishsat.domain

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** What an unfinished paper uses up, and what it does not. */
class PaperExposureTest {
    private val pack: ContentPack by lazy {
        ContentPackCodec.decode(listOf(File("src/main/assets/content/seed-v1.json"), File("app/src/main/assets/content/seed-v1.json")).first { it.isFile }.readText())
    }
    private fun left(kind: PaperKind, parts: List<PaperPart>, change: PaperRun.() -> PaperRun) =
        PaperRun("left", parts.first().exercises.first().exam, kind, true, parts, startedAt = 0).change().abandon()
    private fun PaperRun.spend(seconds: Int): PaperRun = (1..seconds).fold(this) { run, _ -> run.tick(run.part!!.id, 0) }
    private fun List<Exercise>.ids() = map { it.id }
    private val first by lazy { ExamPapers.satModule(pack, emptyList(), "RW1", null) }

    @Test fun answeredOrReadQuestionsComeBackOnlyAfterUnseenOnes() {
        // The first question is skimmed for nine seconds, the second is read, the third gets an answer at once.
        val run = left(PaperKind.SAT, listOf(first)) {
            spend(9).copy(itemIndex = 1).spend(10).copy(itemIndex = 2, answers = mapOf(first.exercises[2].versionKey to "A"))
        }
        val exposure = PaperExposure(listOf(run), Exam.SAT)
        assertEquals(first.exercises.subList(1, 3).ids(), first.exercises.filter { it in exposure }.ids())
        val next = ExamPapers.satModule(pack, emptyList(), "RW1", null, exposure = exposure)
        assertEquals(27, next.exercises.size)
        assertTrue(next.exercises.none { it in exposure })
        assertTrue(first.exercises.first().id in next.exercises.ids())
        assertFalse("Another exam is not affected", first.exercises[1] in PaperExposure(listOf(run), Exam.IELTS))
    }

    @Test fun aPaperLeftWithinSecondsIsOfferedAgainUnchanged() {
        val exposure = PaperExposure(listOf(left(PaperKind.SAT, listOf(first)) { spend(5) }), Exam.SAT)
        assertEquals(first.exercises.ids(), ExamPapers.satModule(pack, emptyList(), "RW1", null, exposure = exposure).exercises.ids())
        // A sitting that is still open or was marked is handled by reservations and by its attempts.
        val open = PaperRun("open", Exam.SAT, PaperKind.SAT, true, listOf(first), startedAt = 0).spend(100)
        assertTrue(first.exercises.none { it in PaperExposure(listOf(open), Exam.SAT) })
        val submitted = open.copy(submittedParts = listOf(first.id), abandoned = true)
        assertTrue(first.exercises.none { it in PaperExposure(listOf(submitted), Exam.SAT) })
    }

    @Test fun papersSavedWithoutQuestionTimesCountTheWholeOpenPart() {
        val run = left(PaperKind.SAT, listOf(first)) { copy(elapsedSeconds = mapOf(first.id to 1_500)) }
        assertTrue(first.exercises.all { it in PaperExposure(listOf(run), Exam.SAT) })
        val brief = run.copy(elapsedSeconds = mapOf(first.id to 59))
        assertTrue(first.exercises.none { it in PaperExposure(listOf(brief), Exam.SAT) })
    }

    @Test fun shownQuestionsFillAGapAndTheirAnswersAreRepeats() {
        val run = left(PaperKind.SAT, listOf(first)) { copy(answers = first.exercises.associate { it.versionKey to "A" }) }
        val exposure = PaperExposure(listOf(run), Exam.SAT)
        val history = pack.exercises.filter { it.skillId.startsWith("sat_") && it.id !in first.exercises.ids() }.map {
            Attempt("seen-${it.id}", it.id, it.version, it.exam, it.skillId, "x", false, 1, familyId = it.familyId, sourceId = it.sourceId)
        }
        val again = ExamPapers.satModule(pack, history, "RW1", null, exposure = exposure)
        assertEquals(first.exercises.ids().toSet(), again.exercises.ids().toSet())
        val sitting = PaperRun("again", Exam.SAT, PaperKind.SAT, true, listOf(again), answers = again.exercises.associate { it.versionKey to it.acceptedAnswers.first() }, startedAt = 0)
        var id = 0
        val attempts = requireNotNull(sitting.submit("RW1", pack, history, exposure, 0, 20) { "a${id++}" }).attempts
        assertTrue(attempts.all { it.isRepeat && !it.independent && it.correct == true })
    }

    @Test fun aReadingPaperUsesUpOnlyThePassagesThatWereOpened() {
        val paper = requireNotNull(ExamPapers.ieltsReading(pack, emptyList()))
        val run = left(PaperKind.IELTS_READING, listOf(paper)) { spend(120).openSource(paper.sourceIds[1]).spend(20) }
        val exposure = PaperExposure(listOf(run), Exam.IELTS)
        assertEquals(listOf(paper.sourceIds[0]), paper.sourceIds.filter { source -> paper.exercises.any { it.sourceId == source && it in exposure } })
        val next = requireNotNull(ExamPapers.ieltsReading(pack, emptyList(), exposure))
        assertEquals(40, next.exercises.size)
        assertFalse(paper.sourceIds[0] in next.sourceIds)
        assertTrue(next.sourceIds.containsAll(paper.sourceIds.drop(1)))
    }

    @Test fun listeningAndWritingAlsoPreferWhatWasNotShown() {
        val listening = requireNotNull(ExamPapers.ieltsListening(pack, emptyList()))
        val heard = left(PaperKind.IELTS_LISTENING, listOf(listening)) { spend(200) }
        val nextListening = requireNotNull(ExamPapers.ieltsListening(pack, emptyList(), PaperExposure(listOf(heard), Exam.IELTS)))
        assertEquals(4, nextListening.sourceIds.size)
        assertFalse(listening.sourceIds.first() in nextListening.sourceIds)
        val writing = ExamPapers.ieltsWriting(pack, emptyList())
        val written = left(PaperKind.IELTS_WRITING, writing) { copy(answers = mapOf(writing[0].exercises.single().versionKey to "The chart shows")) }
        val nextWriting = ExamPapers.ieltsWriting(pack, emptyList(), PaperExposure(listOf(written), Exam.IELTS))
        assertNotEquals(writing[0].exercises.single().id, nextWriting[0].exercises.single().id)
        // Task 2 was never opened.
        assertEquals(writing[1].exercises.single().id, nextWriting[1].exercises.single().id)
    }
}
