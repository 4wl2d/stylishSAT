package com.tomilov.stylishsat

import com.tomilov.stylishsat.curriculum.Curriculum
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.data.StoredRecord
import com.tomilov.stylishsat.data.storageJson
import com.tomilov.stylishsat.domain.*
import java.io.File
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class StudyRecordsTest {
    private val assets = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
    private val curriculum by lazy { Curriculum.load { File(assets, it).readBytes() } }
    private val question = Exercise(id = "q", exam = Exam.SAT, skillId = "math", split = ContentSplit.PRACTICE, familyId = "family",
        type = ExerciseType.NUMERIC, prompt = "1 + 1?", acceptedAnswers = listOf("2"), author = "Test")
    private val pack = ContentPack(id = "exams", version = 1, title = LocalizedText("Test", "Тест"),
        skills = listOf(Skill("math", Exam.SAT, LocalizedText("Skill", "Навык"), "Math")), lessons = emptyList(), exercises = listOf(question))

    private fun row(kind: String, id: String, payload: String) = StoredRecord("$kind:$id", kind, "SAT", payload)
    private fun attempt(id: String) = row("attempt", id, storageJson.encodeToString(Attempt(id, "q", 1, Exam.SAT, "math", "2", true, 1)))

    @Test fun oneRowThatCannotBeReadHidesOnlyItself() {
        val broken = listOf(
            row("attempt", "cut", attempt("cut").payload.dropLast(5)),
            row("feedback", "later", """{"id":"f","exerciseId":"q","text":"t","source":"s","timestampEpochMillis":1,"addedLater":true}"""),
            row("session", "SAT", ""),
            row("draft", "x", """{"exam":"GRE","exerciseId":"q","exerciseVersion":1,"text":"another exam"}"""),
            row("hologram", "1", "{}"),
        )
        val progress = row("course_progress", "SAT", storageJson.encodeToString(CourseProgress(Exam.SAT, "plan", listOf(1))))
        val loaded = StudyRecords.decode(pack, curriculum, Settings(), listOf(attempt("a")) + broken + progress + attempt("b"))
        assertEquals(listOf("a", "b"), loaded.state.attempts.map { it.id })
        assertEquals(listOf(1), loaded.state.courseProgress.getValue(Exam.SAT).completedDays)
        assertTrue(loaded.state.sessions.isEmpty() && loaded.state.drafts.isEmpty() && loaded.state.feedback.isEmpty())
        assertEquals(broken.toSet(), loaded.unreadable.toSet())
        assertEquals(broken.size, loaded.unreadable.size)
        assertTrue(broken.none(StudyRecords::readable))
        assertTrue(StudyRecords.readable(progress))
    }

    @Test fun aSittingWithoutItsQuestionsIsSetAsideInsteadOfBeingSavedEmpty() {
        val part = PaperPart("RW1", "First module", listOf(question), oneAtATime = true)
        val run = PaperRun("run", Exam.SAT, PaperKind.SAT, true, emptyList(), startedAt = 10)
        val paper = row("paper", "run", storageJson.encodeToString(run))
        val parts = row("paper_parts", "run", storageJson.encodeToString(PaperPartsRecord("run", listOf(part))))
        val whole = StudyRecords.decode(pack, curriculum, Settings(), listOf(paper, parts))
        assertEquals(listOf(part), whole.state.papers.getValue("run").parts)
        assertTrue(whole.unreadable.isEmpty())
        val cut = parts.copy(payload = parts.payload.drop(1))
        val torn = StudyRecords.decode(pack, curriculum, Settings(), listOf(paper, cut))
        assertTrue(torn.state.papers.isEmpty())
        assertEquals(setOf(paper, cut), torn.unreadable.toSet())
    }
}
