package com.tomilov.stylishsat.ui.screens

import androidx.compose.ui.input.key.Key
import com.tomilov.stylishsat.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaperViewsTest {
    private fun item(id: String, source: String = id, type: ExerciseType = ExerciseType.MULTIPLE_CHOICE, passage: String? = null, audio: String? = null, minWords: Int? = null) =
        Exercise(id = id, exam = Exam.IELTS, skillId = "s", split = ContentSplit.PRACTICE, familyId = source, sourceId = source, type = type, prompt = "?",
            passage = passage, audioAssetPath = audio, minWords = minWords, author = "Test fixture")

    @Test fun lettersAndDigitsNameTheSameChoices() {
        assertEquals(listOf(0, 1, 3), listOf(Key.A, Key.B, Key.D).map(::choiceIndex))
        assertEquals(listOf(0, 1, 3), listOf(Key.One, Key.NumPad2, Key.Four).map(::choiceIndex))
        assertNull(choiceIndex(Key.Z)); assertNull(choiceIndex(Key.Enter)); assertNull(choiceIndex(Key.DirectionLeft))
    }

    @Test fun aCellSaysWhatItsColoursShow() {
        assertEquals("Question 6, answered, marked", cellDescription(6, answered = true, flagged = true, unreadable = false, current = false, l = Language.EN))
        assertEquals("Вопрос 6, без ответа, текущий", cellDescription(6, answered = false, flagged = false, unreadable = false, current = true, l = Language.RU))
        assertEquals("Question 6, can't be read as a number", cellDescription(6, answered = true, flagged = false, unreadable = true, current = false, l = Language.EN))
    }

    @Test fun theStartPageDescribesEachPartInOneLine() {
        val module = PaperPart("RW1", "Module", List(27) { item("q$it", passage = "Text") }, timeLimitSeconds = 32 * 60, oneAtATime = true, stage = "RW1")
        assertEquals("27 questions, 32 min", partPlan(module, Language.EN))
        val listening = PaperPart("LISTENING", "Listening", List(40) { item("q$it", "rec${it / 10}", audio = "audio/${it / 10}.ogg") }, transferSeconds = 600, stage = "LISTENING")
        assertEquals("4 recordings, 40 questions, then 10 min to check", partPlan(listening, Language.EN))
        assertEquals("4 записи, 40 вопросов, затем 10 мин на проверку", partPlan(listening, Language.RU))
        val reading = PaperPart("READING", "Reading", List(39) { item("q$it", "text${it / 13}", passage = "Text") }, timeLimitSeconds = 3600, stage = "READING")
        assertEquals("3 текста, 39 вопросов, 60 мин", partPlan(reading, Language.RU))
        val task = PaperPart("TASK1", "Task", listOf(item("t", type = ExerciseType.WRITING, minWords = 150)), timeLimitSeconds = 1200, stage = "TASK1")
        assertEquals("at least 150 words, 20 min", partPlan(task, Language.EN))
    }

    @Test fun anEssayIsMeasuredAgainstItsOwnMinimum() {
        assertEquals("2 words, the task asks for at least 250.", essaySummary("Two words", 250, Language.EN))
        assertEquals("1 слово, по заданию нужно не меньше 250.", essaySummary("Слово", 250, Language.RU))
        assertEquals("0 words.", essaySummary("", null, Language.EN))
    }
}
