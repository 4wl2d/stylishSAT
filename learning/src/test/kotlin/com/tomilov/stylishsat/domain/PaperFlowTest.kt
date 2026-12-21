package com.tomilov.stylishsat.domain

import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

/** The course of a sitting without a screen, a database or a device clock. */
class PaperFlowTest {
    private val pack: ContentPack by lazy {
        ContentPackCodec.decode(listOf(File("src/main/assets/content/seed-v1.json"), File("app/src/main/assets/content/seed-v1.json")).first { it.isFile }.readText())
    }
    private val rw = ExamPapers.SatSection.RW.blueprint.map { it.first }.toSet()
    private val math = ExamPapers.SatSection.MATH.blueprint.map { it.first }.toSet()

    private fun seen(items: List<Exercise>) = items.map { Attempt("seen-${it.id}", it.id, it.version, it.exam, it.skillId, "x", false, 1, familyId = it.familyId, sourceId = it.sourceId) }

    private fun open(kind: PaperKind, history: List<Attempt> = emptyList(), exposure: PaperExposure = PaperExposure.NONE): PaperRun {
        val built = ExamPapers.open(kind, ExamPapers.SatSection.entries, pack, history, exposure)
        return PaperRun("run", if (kind == PaperKind.SAT) Exam.SAT else Exam.IELTS, kind, true, built.parts, startedAt = 0,
            plannedStages = built.planned, skippedStages = built.skipped)
    }

    private fun PaperRun.answerAll(correct: Boolean) = copy(answers = answers + part!!.exercises.associate {
        it.versionKey to if (correct) it.acceptedAnswers.first() else (it.options.firstOrNull { option -> option !in it.acceptedAnswers } ?: "999999")
    })

    private var ids = 0
    private fun PaperRun.sent(history: List<Attempt> = emptyList(), now: Long = 0, partId: String = part!!.id): PaperSubmission =
        requireNotNull(submit(partId, pack, history, PaperExposure.NONE, now, 20) { "id-${ids++}" })

    private fun sheet(vararg sources: String, audio: Boolean = false, transfer: Int = 0) = PaperPart("sheet", "Sheet", sources.flatMap { source ->
        (1..2).map { Exercise("$source-$it", exam = Exam.IELTS, skillId = "ielts_reading", split = ContentSplit.PRACTICE, familyId = source,
            type = ExerciseType.SHORT_ANSWER, prompt = "Write ONE WORD.", passage = "Text", acceptedAnswers = listOf("noon"), author = "Test fixture",
            audioAssetPath = if (audio) "audio/$source.ogg" else null) }
    }, transferSeconds = transfer)
    private fun sheetRun(part: PaperPart, strict: Boolean = true) = PaperRun("sheet-run", Exam.IELTS, PaperKind.SECTION, strict, listOf(part), startedAt = 0)

    @Test fun theClockRunsForTheOpenPartOnlyAndWaitsAtItsEndUntilTheLearnerKeepsWorking() {
        val run = open(PaperKind.SAT)
        assertSame(run, run.tick("MATH1", 0))
        assertEquals(1, run.tick("RW1", 0).elapsed(run.part!!))
        assertSame("Overtime before the end would lift the clock for good", run, run.workOvertime())
        val over = run.copy(elapsedSeconds = mapOf("RW1" to 32 * 60))
        assertSame(over, over.tick("RW1", 0))
        val longer = over.workOvertime()
        assertEquals(listOf("RW1"), longer.overtimeParts)
        assertEquals(32 * 60 + 1, longer.tick("RW1", 0).elapsed(run.part!!))
        assertSame(longer, longer.workOvertime())
    }

    @Test fun aFullPaperGoesThroughBothSectionsWithTheBreakBeforeMath() {
        var run = open(PaperKind.SAT)
        var history = emptyList<Attempt>()
        val order = mutableListOf<String>()
        while (run.active) {
            order += run.part!!.id
            val sent = run.answerAll(correct = run.part!!.id != "MATH1").sent(history, now = 5_000)
            history = history + sent.attempts
            run = sent.run
            if (run.phase == PaperPhase.BREAK) { order += "BREAK"; run = run.endBreak() }
        }
        assertEquals(listOf("RW1", "RW2", "BREAK", "MATH1", "MATH2"), order)
        assertEquals(PaperPhase.FINISHED, run.phase); assertEquals(5_000L, run.finishedAt)
        // Each second module follows its own section.
        assertEquals(listOf(null, ModuleRoute.HIGHER, null, ModuleRoute.LOWER), run.parts.map { it.route })
        assertEquals(98, history.size); assertEquals(98, history.map { it.exerciseId }.distinct().size)
        assertEquals((0 until 98).toList(), history.map { it.paperPosition })
        assertTrue(run.skippedStages.isEmpty())
    }

    @Test fun mathStillFollowsWhenNoQuestionsRemainForTheSecondReadingAndWritingModule() {
        // Leaves exactly one module of Reading and Writing, as after two papers and a few drills.
        val first = ExamPapers.satModule(pack, emptyList(), "RW1", null).exercises.map { it.id }.toSet()
        val history = seen(pack.exercises.filter { it.skillId in rw && it.id !in first })
        val start = open(PaperKind.SAT, history)
        assertEquals("RW1", start.part!!.id)
        val next = start.answerAll(true).sent(history, now = 1_000).run
        assertEquals("MATH1", next.part!!.id)
        assertEquals(22, next.part!!.exercises.size)
        assertEquals(listOf("RW2"), next.skippedStages); assertEquals(listOf("MATH2"), next.plannedStages)
        assertEquals(listOf("RW1", "MATH1", "MATH2", "RW2"), next.stages)
        assertNull("The result of Reading and Writing says nothing about Math", next.part!!.route)
        // The break moved with it.
        assertEquals(PaperPhase.BREAK, next.phase)
        assertEquals(600, next.remaining(next.part!!))
        val last = next.endBreak().answerAll(true).sent(history).run
        assertEquals("MATH2", last.part!!.id); assertEquals(ModuleRoute.HIGHER, last.part!!.route)
        assertEquals(PaperPhase.WORKING, last.phase)
    }

    @Test fun aPaperWithoutMathQuestionsEndsAfterReadingAndWritingAndSaysWhatIsMissing() {
        val history = seen(pack.exercises.filter { it.skillId in math })
        var run = open(PaperKind.SAT, history)
        repeat(2) { run = run.answerAll(true).sent(history).run }
        assertTrue(run.finished)
        assertEquals(PaperPhase.FINISHED, run.phase)
        assertEquals(listOf("RW1", "RW2"), run.submittedParts)
        assertEquals(listOf("MATH1", "MATH2"), run.skippedStages)
        // The other way round, the paper opens with Math.
        val mathOnly = open(PaperKind.SAT, seen(pack.exercises.filter { it.skillId in rw }))
        assertEquals("MATH1", mathOnly.part!!.id); assertEquals(listOf("RW1", "RW2"), mathOnly.skippedStages)
    }

    @Test fun aLateSecondTapNeverSubmitsTheNextPart() {
        val first = open(PaperKind.SAT).sent().run
        assertEquals("RW2", first.part!!.id)
        assertNull(first.submit("RW1", pack, emptyList(), PaperExposure.NONE, 0, 20) { "x" })
        val resting = first.sent().run
        assertEquals(PaperPhase.BREAK, resting.phase)
        assertNull("The break has to end first", resting.submit("MATH1", pack, emptyList(), PaperExposure.NONE, 0, 20) { "x" })
        val writing = open(PaperKind.IELTS_WRITING).sent().run
        assertEquals("TASK2", writing.part!!.id)
        assertNull(writing.sent().run.submit("TASK2", pack, emptyList(), PaperExposure.NONE, 0, 20) { "x" })
    }

    @Test fun theBreakFollowsTheWallClockWhileTheScreenIsOff() {
        val start = 1_000_000L
        val resting = open(PaperKind.SAT).sent().run.sent(now = start).run
        val part = resting.part!!
        assertEquals("MATH1", part.id); assertEquals(start, resting.breakStartedAt)
        assertEquals(600, resting.remaining(part)); assertEquals(600, resting.limit(part))
        // Nine minutes without a single tick.
        val back = resting.tick(part.id, start + 9 * 60_000)
        assertEquals(60, back.remaining(part))
        assertSame("Nothing to save within the same second", back, back.tick(part.id, start + 9 * 60_000 + 900))
        // Setting the device clock back does not return the time.
        assertEquals(60, back.tick(part.id, start).remaining(part))
        val over = back.tick(part.id, start + 3 * 3_600_000)
        assertEquals(0, over.remaining(part)); assertEquals(PaperPhase.BREAK, over.phase)
        assertFalse(over.timeUp(part))
        val math = over.endBreak()
        assertEquals(PaperPhase.WORKING, math.phase); assertEquals(35 * 60, math.remaining(part))
        assertSame(math, math.endBreak())
    }

    @Test fun aBreakSavedByAnEarlierVersionContinuesFromItsCountedTime() {
        val old = open(PaperKind.SAT).sent().run.sent(now = 7).run.copy(breakStartedAt = null, breakElapsedSeconds = 200)
        val part = old.part!!
        val resumed = old.tick(part.id, 50_000_000)
        assertEquals(400, resumed.remaining(part))
        assertEquals(370, resumed.tick(part.id, 50_030_000).remaining(part))
    }

    @Test fun aModuleRemembersTheTimeSpentOnEachQuestion() {
        var run = open(PaperKind.SAT)
        val part = run.part!!
        fun spend(seconds: Int) = repeat(seconds) { run = run.tick(part.id, 0) }
        spend(5)
        run = run.copy(itemIndex = 3); spend(300)
        run = run.copy(reviewing = true); spend(30)
        assertEquals(mapOf(part.exercises[0].versionKey to 5, part.exercises[3].versionKey to 300), run.itemSeconds)
        assertTrue(run.sourceSeconds.isEmpty())
        val seconds = PaperScoring.seconds(run, part)
        assertEquals(335, seconds.sum())
        // Only the 30 seconds of the review page are shared: 2 for the first three questions and 1 for the others.
        assertEquals(5 + 2, seconds[0]); assertEquals(2, seconds[1]); assertEquals(300 + 1, seconds[3])
        assertEquals(seconds, run.sent().attempts.map { it.elapsedSeconds })
        // A sitting from an earlier version keeps the even split.
        val old = run.copy(itemSeconds = emptyMap())
        assertEquals(PaperScoring.apportion(335, 27), PaperScoring.seconds(old, part))
    }

    @Test fun aSheetReopensAtTheLastPassageAndCountsTheTimeOnEachOne() {
        val part = sheet("one", "two", "three")
        var run = sheetRun(part).tick("sheet", 0)
        assertEquals("one", run.openSourceId)
        run = run.openSource("three")
        assertEquals("three", run.openSourceId)
        assertSame(run, run.openSource("three")); assertSame(run, run.openSource("elsewhere"))
        run = run.tick("sheet", 0).tick("sheet", 0)
        assertEquals(mapOf("one" to 1, "three" to 2), run.sourceSeconds)
        assertTrue(run.itemSeconds.isEmpty())
        // Questions of a sheet still share its clock evenly.
        assertEquals(listOf(1, 1, 1, 0, 0, 0), PaperScoring.seconds(run, part))
    }

    @Test fun anExamRecordingOpensItsQuestionsWhenItStartsAndMovesNobodyWhenItEnds() {
        val part = sheet("one", "two", audio = true, transfer = 120)
        var run = sheetRun(part).startRecording("audio/one.ogg")
        assertTrue(run.audio.getValue("audio/one.ogg").started)
        run = run.heard("audio/one.ogg", 1_000, completed = false, playing = true)
        assertEquals("Exam conditions keep every report", 2_000L, run.heard("audio/one.ogg", 2_000, completed = false, playing = true).audio.getValue("audio/one.ogg").positionMs)
        run = run.heard("audio/one.ogg", 60_000, completed = true, playing = false)
        assertEquals("one", run.openSourceId); assertEquals(PaperPhase.WORKING, run.phase)
        assertSame("It plays once", run, run.startRecording("audio/one.ogg"))
        assertSame(run, run.heard("audio/one.ogg", 10, completed = false, playing = true))
        run = run.startRecording("audio/two.ogg")
        assertEquals("two", run.openSourceId)
        // The learner may go back and finish the last answer while the next recording plays.
        run = run.openSource("one").heard("audio/two.ogg", 1_000, completed = false, playing = true)
        assertEquals("one", run.openSourceId)
        run = run.heard("audio/two.ogg", 60_000, completed = true, playing = false)
        assertEquals(PaperPhase.TRANSFER, run.phase); assertEquals(120, run.limit(part))
        assertEquals(119, run.tick("sheet", 0).remaining(part))
    }

    @Test fun practicePlaybackIsSavedEveryFiveSecondsAndExactlyWhenItStops() {
        val path = "audio/one.ogg"
        var run = sheetRun(sheet("one", audio = true), strict = false)
        var saves = 0
        fun report(position: Long, completed: Boolean = false, playing: Boolean = true) {
            val next = run.heard(path, position, completed, playing)
            if (next !== run) saves++
            run = next
        }
        (250L..10_000L step 250).forEach { report(it) }
        assertEquals(2, saves)
        report(10_100, playing = false)
        assertEquals("A pause keeps the exact position", 10_100L, run.audio.getValue(path).positionMs)
        report(9_000)
        assertEquals("So does a jump back", 9_000L, run.audio.getValue(path).positionMs)
        report(12_000, completed = true, playing = false)
        assertTrue(run.audio.getValue(path).completed)
        assertEquals(PaperPhase.WORKING, run.phase)
    }

    @Test fun leavingKeepsTypedAnswersAndEndsEveryTransition() {
        val run = open(PaperKind.IELTS_WRITING).let { it.copy(answers = mapOf(it.part!!.exercises.single().versionKey to "Two hundred words")) }
        val left = run.abandon()
        assertTrue(left.abandoned); assertFalse(left.active); assertNull(left.finishedAt)
        assertEquals(run.answers, left.answers)
        assertSame(left, left.abandon()); assertSame(left, left.tick("TASK1", 0))
        assertNull(left.submit("TASK1", pack, emptyList(), PaperExposure.NONE, 0, 20) { "x" })
    }

    @Test fun sittingsSavedBeforeTheseFieldsStillOpen() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }
        val run = open(PaperKind.SAT)
        val added = setOf("breakStartedAt", "skippedStages", "itemSeconds", "sourceSeconds")
        val current = json.encodeToJsonElement(PaperRun.serializer(), run).jsonObject
        assertTrue(current.keys.containsAll(added))
        assertEquals(run, json.decodeFromJsonElement(PaperRun.serializer(), JsonObject(current - added)))
        val worked = run.tick("RW1", 0).copy(skippedStages = listOf("RW2"), breakStartedAt = 4)
        assertEquals(worked, json.decodeFromString<PaperRun>(json.encodeToString(worked)))
    }
}
