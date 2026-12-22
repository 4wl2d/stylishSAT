package com.tomilov.stylishsat.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class TypedAnswersTest {
    private val pack = ContentPackCodec.decode(Files.readString(Path.of("app/src/main/assets/content/seed-v1.json")))
    private fun bank(id: String) = pack.exercises.single { it.id == id }
    private fun numeric(vararg keys: String) = Exercise(id = "n", exam = Exam.SAT, skillId = "s", split = ContentSplit.PRACTICE, familyId = "f", type = ExerciseType.NUMERIC, prompt = "?",
        acceptedAnswers = keys.toList(), author = "Test fixture")
    private fun short(prompt: String, limit: Int?, vararg keys: String) = Exercise(id = "s", exam = Exam.IELTS, skillId = "s",
        split = ContentSplit.PRACTICE, familyId = "f", type = ExerciseType.SHORT_ANSWER, prompt = prompt, acceptedAnswers = keys.toList(), wordLimit = limit, author = "Test fixture")
    private fun status(exercise: Exercise, answer: String) = AnswerChecker.check(exercise, answer).status

    @Test fun ordinaryWaysToWriteTheSameNumberAreRead() {
        listOf("7.5", "7,5", "15/2", "$7.5", "7.5 $", "+7,50", "15\u20442").forEach { assertEquals(it, AnswerStatus.CORRECT, status(numeric("7.5"), it)) }
        listOf("-5", "\u22125", "\u20135", "\u2010 5", "- 5", "-$5", "-5.").forEach { assertEquals(it, AnswerStatus.CORRECT, status(numeric("-5"), it)) }
        listOf("\u00BE", " \u00BE ", ",75", "0,75", "3/4").forEach { assertEquals(it, AnswerStatus.CORRECT, status(numeric("3/4"), it)) }
        listOf("3360", "3,360", "$3,360", "3,360.0").forEach { assertEquals(it, AnswerStatus.CORRECT, status(numeric("3360"), it)) }
        assertEquals(AnswerStatus.CORRECT, status(numeric("1.125"), "1,125"))
        assertEquals(AnswerStatus.CORRECT, status(numeric("1234567"), "1,234,567"))
    }

    @Test fun notationNeverTurnsAnotherValueIntoTheKey() {
        listOf("7,05", "75", "0,75", "7.05").forEach { assertEquals(it, AnswerStatus.INCORRECT, status(numeric("7.5"), it)) }
        assertEquals(AnswerStatus.INCORRECT, status(numeric("3360"), "3,36"))
        assertEquals(AnswerStatus.INCORRECT, status(numeric("500"), "0,500"))
        assertEquals(AnswerStatus.INCORRECT, status(numeric("5"), "\u22125"))
    }

    @Test fun textThatIsNotOneNumberAsksForAnother() {
        listOf("1,2,3", "1,23,456", "1.234,5", "0.5m", "1e-1", "2+2", "1/2/3", "half", "40%", "x=3", ",", "$", "1/2\u00BD").forEach {
            assertEquals(it, AnswerStatus.INVALID, status(numeric("3"), it))
            assertTrue(it, AnswerChecker.unreadable(numeric("3"), it))
        }
        listOf("7 1/2", "7\u00BD", "7 \u00BD", "-7 1/2").forEach {
            val result = AnswerChecker.check(numeric("7.5"), it)
            assertEquals(it, AnswerStatus.INVALID, result.status)
            assertTrue(it, "15/2" in result.message.ru)
        }
        assertFalse(AnswerChecker.unreadable(numeric("3"), " "))
        assertFalse(AnswerChecker.unreadable(numeric("3"), "4"))
        assertFalse(AnswerChecker.unreadable(short("Word?", 1, "noon"), "x=3"))
    }

    @Test fun keyboardPunctuationIsNotPartOfAShortAnswer() {
        listOf("noon", "noon. ", "Noon,", "noon!").forEach { assertEquals(it, AnswerStatus.CORRECT, status(short("Word?", 1, "noon"), it)) }
        listOf("I'm", "I\u2019m", "I`m", "I\u00B4m", "I\u02BCm", "I\u2032m").forEach { assertEquals(it, AnswerStatus.CORRECT, status(short("Word?", 1, "I'm"), it)) }
        assertEquals(AnswerStatus.CORRECT, status(short("Word?", 1, "well-known"), "well\u2011known"))
        listOf("Im", "a noon", "noons", "...").forEach { assertEquals(it, AnswerStatus.INCORRECT, status(short("Word?", 2, "noon", "I'm"), it)) }
    }

    @Test fun aNumberIsAllowedBesideTheWords() {
        val hire = bank("listening-v3-boathouse-hire-q03")
        listOf("28", "twenty-eight", "twenty eight", "Twenty Eight.").forEach { assertEquals(it, AnswerStatus.CORRECT, status(hire, it)) }
        assertEquals("KEY_MISMATCH", AnswerChecker.check(hire, "28 euros").errorType)
        assertEquals("WORD_LIMIT", AnswerChecker.check(hire, "about 28 euros").errorType)
        assertEquals(AnswerStatus.CORRECT, status(bank("ielts-listen-a2"), "eighteen"))
        assertEquals(AnswerStatus.INCORRECT, status(bank("ielts-listen-a2"), "eighty"))
        assertEquals(AnswerStatus.CORRECT, status(bank("ielts-listen-p2"), "forty"))
        assertEquals(AnswerStatus.CORRECT, status(bank("listening-v3-boathouse-hire-q02"), "4 people"))
        assertEquals(AnswerStatus.INCORRECT, status(bank("listening-v3-boathouse-hire-q02"), "4 boats"))
        assertEquals(AnswerStatus.CORRECT, status(bank("listening-v3-recycling-induction-q03"), "09:30"))
        assertEquals("WORD_LIMIT", AnswerChecker.check(short("Write NO MORE THAN TWO WORDS: _____", 2, "city centre"), "the city centre").errorType)
        // The passage spells the number out and the instruction does not allow a figure.
        assertEquals(AnswerStatus.INCORRECT, status(bank("ielts-read-v3-selwick-gauge-02"), "15 minutes"))
    }

    @Test fun fixedLabelsAreRecognisedOnlyWhereTheQuestionAsksForThem() {
        assertEquals(setOf("ielts-read-d2", "ielts-read-d3", "ielts-read-d5", "ielts-read-p1", "ielts-read-p3", "ielts-read-p4",
            "ielts-read-a2", "ielts-read-a3", "ielts-read-a5"), pack.exercises.filter { it.labelChoices.isNotEmpty() }.map { it.id }.toSet())
        val item = bank("ielts-read-d3")
        assertEquals(listOf("TRUE", "FALSE", "NOT GIVEN"), item.labelChoices)
        listOf("NOT GIVEN", "not given.", "NG").forEach { assertEquals(it, AnswerStatus.CORRECT, status(item, it)) }
        listOf("F", "T", "given", "N").forEach { assertEquals(it, AnswerStatus.INCORRECT, status(item, it)) }
    }

    @Test fun textTypedBeforeTheseItemsHadButtonsShowsAsTheChosenLabel() {
        val item = bank("ielts-read-d3")
        assertEquals(listOf("TRUE", "FALSE", "NOT GIVEN", "NOT GIVEN", "TRUE"), listOf("true", "f", "ng", "Not given.", "TRUE").map(item::chosenLabel))
        listOf("", " ", "maybe", "yes", "n").forEach { assertEquals(it, item.chosenLabel(it)) }
        val open = pack.exercises.first { it.type == ExerciseType.SHORT_ANSWER && it.labelChoices.isEmpty() }
        assertEquals("t", open.chosenLabel("t"))
    }

    @Test fun everyPublishedKeyIsAcceptedAndNoOtherKeyOfItsSkillIs() {
        val typed = pack.exercises.filter { it.type == ExerciseType.SHORT_ANSWER || it.type == ExerciseType.NUMERIC }
        typed.forEach { item -> item.acceptedAnswers.forEach { assertEquals(item.id, true, AnswerChecker.check(item, it).correct) } }
        typed.filter { it.type == ExerciseType.SHORT_ANSWER }.groupBy { it.skillId }.values.forEach { items ->
            val keys = items.flatMap { it.acceptedAnswers }.distinct()
            items.forEach { item ->
                val own = item.acceptedAnswers.map(AnswerChecker::normalize).toSet()
                keys.filter { AnswerChecker.normalize(it) !in own && AnswerChecker.check(item, it).correct == true }.forEach { extra ->
                    assertTrue("${item.id} accepts '$extra'", item.allowsNumber && extra.any(Char::isDigit) != own.first().any(Char::isDigit))
                }
            }
        }
    }
}
