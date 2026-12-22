package com.tomilov.stylishsat.ui.screens

import androidx.compose.ui.input.key.Key
import com.tomilov.stylishsat.StudyDraft
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.data.storageJson
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.Mark
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SessionStepTest {
    private val pack by lazy {
        ContentPackCodec.decode(listOf(File("src/main/assets/content/seed-v1.json"), File("app/src/main/assets/content/seed-v1.json"))
            .first { it.isFile }.readText())
    }
    private fun attempt(work: String, correct: Boolean?, errorType: String? = null, exam: Exam = Exam.SAT) =
        Attempt("a-$work", "e-$work", 1, exam, "s", "", correct, 0, errorType = errorType, workId = work)

    @Test fun theSummaryTitleAgreesWithTheNameOfTheRound() {
        assertEquals(listOf("Диагностика завершена", "Практика завершена", "Проверка на время завершена").toSet(),
            ContentSplit.entries.map { completedLabel(it, Language.RU) }.toSet())
        assertEquals("Practice complete", completedLabel(ContentSplit.PRACTICE, Language.EN))
    }

    @Test fun theTrackAndTheClockAreReadAsWords() {
        val marks = listOf(Mark.Right, Mark.Wrong, Mark.Right, Mark.Now, Mark.Todo, Mark.Todo)
        assertEquals("Step 4 of 6, 2 correct, 1 incorrect", trackLabel(4, 6, marks, Language.EN))
        assertEquals("Шаг 4 из 6, верно: 2, неверно: 1", trackLabel(4, 6, marks, Language.RU))
        assertEquals("Step 1 of 6", trackLabel(1, 6, List(6) { Mark.Todo }, Language.EN))
        assertEquals("1 minute 5 seconds", spokenTime(65, Language.EN))
        assertEquals("2 минуты", spokenTime(120, Language.RU))
        assertEquals("21 минута 1 секунда", spokenTime(1261, Language.RU))
        assertEquals("0 секунд", spokenTime(0, Language.RU))
    }

    @Test fun lettersAndDigitsPointAtTheSameOption() {
        listOf(Key.A, Key.One, Key.NumPad1).forEach { assertEquals(0, optionIndex(it)) }
        listOf(Key.I, Key.Nine, Key.NumPad9).forEach { assertEquals(8, optionIndex(it)) }
        listOf(Key.J, Key.Zero, Key.Enter, Key.Spacebar).forEach { assertNull(optionIndex(it)) }
        assertTrue(pack.exercises.all { it.options.size <= 9 })
    }

    @Test fun fixedLabelsArePickedInsteadOfTyped() {
        val labelled = pack.exercises.filter { it.labelChoices.isNotEmpty() }
        assertEquals(9, labelled.size)
        assertTrue(labelled.all { it.type == ExerciseType.SHORT_ANSWER && it.picksAnswer })
        assertTrue(pack.exercises.filter { it.type == ExerciseType.MULTIPLE_CHOICE }.all { it.picksAnswer })
        assertTrue(pack.exercises.filter { it.type == ExerciseType.WRITING || it.type == ExerciseType.NUMERIC }.none { it.picksAnswer })
    }

    @Test fun theRoundListsItsOwnAnswersInOrderAndFindsTheMissedOnes() {
        val session = StudySession(id = "r", exam = Exam.SAT, mode = ContentSplit.PRACTICE, index = 4, finished = true,
            exercises = List(5) { Exercise(id = "e$it", exam = Exam.SAT, skillId = "s", split = ContentSplit.PRACTICE, familyId = "f", type = ExerciseType.NUMERIC, prompt = "?", author = "Test fixture") })
        val saved = listOf(attempt("r:3", null), attempt("other", false), attempt("r:0", true), attempt("r:2", null, "SKIPPED"), attempt("r:1", false),
            attempt("r:4", false, exam = Exam.IELTS))
        val round = session.roundAttempts(saved)
        assertEquals(listOf("a-r:0", "a-r:1", "a-r:2", "a-r:3"), round.map { it.id })
        assertEquals(listOf("a-r:1", "a-r:2"), round.filter { it.missed }.map { it.id })
        assertEquals(listOf("Верно", "Неверно", "Пропущено", "Сохранено для разбора"), round.map { outcomeLabel(it, Language.RU) })
    }

    @Test fun draftsSavedBeforeTheyCouldBeRemovedStillLoad() {
        val draft = StudyDraft(Exam.IELTS, "essay", 1, "My plan", "w", dismissedAt = 5)
        val json = storageJson.encodeToString(draft)
        assertEquals(draft, storageJson.decodeFromString<StudyDraft>(json))
        val old = JsonObject(storageJson.parseToJsonElement(json).jsonObject - "dismissedAt").toString()
        assertEquals(draft.copy(dismissedAt = null), storageJson.decodeFromString<StudyDraft>(old))
    }
}
