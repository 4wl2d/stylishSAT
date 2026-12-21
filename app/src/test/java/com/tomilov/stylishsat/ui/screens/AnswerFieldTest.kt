package com.tomilov.stylishsat.ui.screens

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.tomilov.stylishsat.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerFieldTest {
    private fun item(type: ExerciseType, prompt: String = "?", limit: Int? = null) = Exercise(id = "e", exam = Exam.IELTS, skillId = "s",
        split = ContentSplit.PRACTICE, familyId = "f", type = type, prompt = prompt, acceptedAnswers = listOf("1"), wordLimit = limit, author = "Test fixture")

    @Test fun markedTextIsNeverRewrittenByTheKeyboard() {
        val short = answerKeyboard(item(ExerciseType.SHORT_ANSWER), last = false)
        assertEquals(false, short.autoCorrectEnabled)
        assertEquals(KeyboardCapitalization.None, short.capitalization)
        assertEquals(ImeAction.Next, short.imeAction)
        assertEquals(KeyboardType.Decimal, answerKeyboard(item(ExerciseType.NUMERIC)).keyboardType)
        val essay = answerKeyboard(item(ExerciseType.WRITING))
        assertEquals(KeyboardCapitalization.Sentences, essay.capitalization)
        assertEquals(true, essay.autoCorrectEnabled)
        assertEquals(false, answerKeyboard(item(ExerciseType.WRITING), examConditions = true).autoCorrectEnabled)
    }

    @Test fun helpStatesTheLimitThatMarkingApplies() {
        val words = item(ExerciseType.SHORT_ANSWER, "Write ONE WORD ONLY: _____", 1)
        assertEquals("No more than 1 word.", answerHelp(words, Language.EN))
        assertEquals("Не более 1 слова.", answerHelp(words, Language.RU))
        val both = item(ExerciseType.SHORT_ANSWER, "Write NO MORE THAN TWO WORDS AND/OR A NUMBER: _____", 2)
        assertEquals("No more than 2 words and/or a number.", answerHelp(both, Language.EN))
        assertEquals("Не более 2 слов и/или число.", answerHelp(both, Language.RU))
        assertEquals("A number in figures or words.", answerHelp(item(ExerciseType.SHORT_ANSWER, "Write A NUMBER: _____", 1), Language.EN))
        assertNull(answerHelp(item(ExerciseType.SHORT_ANSWER), Language.EN))
    }
}
