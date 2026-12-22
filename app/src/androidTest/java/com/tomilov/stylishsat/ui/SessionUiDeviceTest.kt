package com.tomilov.stylishsat.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.data.StoredRecord
import com.tomilov.stylishsat.data.storageJson
import com.tomilov.stylishsat.domain.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

/** One round of fixture questions, stored as an open session so that every test starts on a known step. */
class SessionUiDeviceTest : StudyUiTest() {
    private val quote = "The second mill closed in 1931."
    private val longPassage = List(40) { "Sentence number ${it + 1} describes the river and its two mills." }.let { it.take(30) + quote + it.drop(30) }.joinToString(" ")

    private fun choice(id: String, passage: String? = null, evidence: String? = null) = Exercise(id = id, exam = Exam.SAT, skillId = "sat_information",
        split = ContentSplit.PRACTICE, familyId = id, type = ExerciseType.MULTIPLE_CHOICE, prompt = "Which tree does $id name?", passage = passage,
        options = listOf("$id oak", "$id birch", "$id cedar"), acceptedAnswers = listOf("$id birch"), evidence = evidence,
        hints = listOf(LocalizedText("Look at $id again.", "Посмотрите ещё раз."), LocalizedText("It is not the oak.", "Это не дуб.")),
        explanation = LocalizedText("Birch is named in $id.", "В $id названа берёза."), author = "Device test fixture")

    private fun round(vararg items: Exercise, limit: Int? = null, size: DpSize? = null) {
        val exam = items.first().exam
        val session = StudySession(id = "fixture", exam = exam, mode = ContentSplit.PRACTICE, exercises = items.toList(), lessonSeen = true, timeLimitSeconds = limit)
        open(Settings(exam, Language.EN, onboarded = true, reduceMotion = true), size = size,
            seed = { it.dao().put(StoredRecord("session:$exam", "session", exam.name, storageJson.encodeToString(session))) })
        tap("Continue")
    }

    @Test fun anExpiredStepExplainsItselfNextToTheButtonsAndCanGoOn() {
        round(choice("Text"), limit = 2)
        compose.waitUntil(30_000) { state.session!!.answerLockedByTimeLimit }
        text("Time's up.").assertIsDisplayed()
        text("Skip for now").assertIsDisplayed()
        text("Text oak").assertIsNotEnabled()
        tap("Keep going without a limit")
        absent("Time's up.")
        text("Text oak").assertIsEnabled()
    }

    @Test fun aHintScrollsIntoView() {
        round(choice("Text", longPassage))
        tap("Hint 1/2")
        compose.waitUntil(30_000) { state.session!!.hintsUsed == 1 }
        compose.waitUntil(30_000) { runCatching { text("Look at Text again.").assertIsDisplayed() }.isSuccess }
    }

    @Test fun skippedAndWrongAnswersAreReviewedFromTheSummary() {
        round(choice("One"), choice("Two"), choice("Three"))
        val level = state.skillStates.firstOrNull { it.skillId == "sat_information" }
        tap("Skip for now")
        text("Skipped. You can find it in the mistake notebook.").assertExists()
        saved()
        assertEquals(listOf("SKIPPED" to null), state.attempts.map { it.errorType to it.correct })
        assertEquals(level?.difficulty, state.skillStates.firstOrNull { it.skillId == "sat_information" }?.difficulty)
        tap("Continue")
        tap("Two oak", scroll = true)
        absent("Skip for now")
        tap("Check")
        tap("Continue")
        tap("Three birch", scroll = true)
        tap("Check")
        tap("Finish")
        tap("Review missed: 2")
        compose.onNodeWithText("1 of 2", substring = true, ignoreCase = true).assertIsDisplayed()
        described("Next answer").performClick()
        text("Birch is named in Two.").assertExists()
        described("Back").performClick()
        text("Review missed: 2").assertIsDisplayed()
        tap("Which tree does Three name?", scroll = true)
        compose.onNodeWithText("3 of 3", substring = true, ignoreCase = true).assertIsDisplayed()
    }

    @Test fun evidenceIsShownInThePassageOnlyAfterTheAnswer() {
        round(choice("Text", longPassage, quote))
        absent("Show in the passage")
        tap("To the question")
        tap("Text birch")
        absent("Show in the passage")
        tap("Check")
        tap("Show in the passage", scroll = true)
        // The page went up to the passage, and one tap leads back to the explanation.
        tap("To the question")
        text("Show in the passage").assertIsDisplayed()
    }

    @Test fun aLongPassageAndItsQuestionAreOneTapApart() {
        round(choice("Text", longPassage))
        tap("To the question")
        text("Which tree does Text name?").assertIsDisplayed()
        tap("To the passage")
        text("To the question").assertIsDisplayed()
    }

    @Test fun aWideWindowShowsThePassageBesideTheQuestion() {
        round(choice("Text", longPassage), size = DpSize(1280.dp, 800.dp))
        compose.onNodeWithText(quote, substring = true).assertIsDisplayed()
        text("Text cedar").assertIsDisplayed()
        absent("To the question")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun aHardwareKeyboardChoosesChecksAndContinues() {
        round(choice("One"), choice("Two"))
        compose.onRoot().performKeyInput { pressKey(Key.B) }
        compose.waitUntil(30_000) { state.session!!.draft == "One birch" }
        compose.onRoot().performKeyInput { pressKey(Key.Enter) }
        compose.waitUntil(30_000) { state.session!!.result?.correct == true }
        compose.onRoot().performKeyInput { pressKey(Key.A) }
        assertEquals("One birch", state.session!!.draft)
        compose.onRoot().performKeyInput { pressKey(Key.Enter) }
        compose.waitUntil(30_000) { state.session!!.index == 1 && state.session!!.result == null }
    }

    @Test fun fixedLabelsAreCheckedAsChosen() {
        val prompt = "Decide whether the statement is TRUE, FALSE or NOT GIVEN: the mill was sold."
        round(Exercise(id = "label", exam = Exam.IELTS, skillId = "ielts_reading", split = ContentSplit.PRACTICE, familyId = "label",
            type = ExerciseType.SHORT_ANSWER, prompt = prompt, acceptedAnswers = listOf("NOT GIVEN"), author = "Device test fixture"))
        described("NOT GIVEN").performScrollTo().performClick()
        // Longer than a tick, which must not write an empty editor over the choice.
        compose.waitUntil(30_000) { state.session!!.activeSeconds >= 2 }
        assertEquals("NOT GIVEN", state.session!!.draft)
        tap("Check")
        assertEquals(true, state.attempts.single().correct)
    }

    @Test fun anUnreadableNumberStaysInTheField() {
        round(Exercise(id = "number", exam = Exam.SAT, skillId = "sat_algebra", split = ContentSplit.PRACTICE, familyId = "number", type = ExerciseType.NUMERIC,
            prompt = "What is 15 / 2?", acceptedAnswers = listOf("7.5"), author = "Device test fixture"))
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("1,2,3")
        tap("Check")
        text("This can't be read as a number. Write 7.5 or 15/2.").assertExists()
        assertNull(state.session!!.result)
        assertNull(state.error)
        compose.onNode(hasSetTextAction()).performTextReplacement("7,5")
        tap("Check")
        assertEquals(true, state.attempts.single().correct)
    }

    @Test fun theTaskAndTheWordCountStayInReachWhileWriting() {
        round(Exercise(id = "essay", exam = Exam.IELTS, skillId = "ielts_writing", split = ContentSplit.PRACTICE, familyId = "essay", type = ExerciseType.WRITING,
            prompt = "Describe the two mills.", minWords = 150, criteria = listOf(LocalizedText("Compare", "Сравнение")), author = "Device test fixture"))
        val editor = compose.onNode(hasSetTextAction() and hasText("Your answer"))
        editor.performScrollTo().performTextInput("One two three")
        text("3 / 150 words").assertIsDisplayed()
        tap("Show task")
        text("Back to writing").assertExists()
        assertEquals(2, compose.onAllNodesWithText("Describe the two mills.").fetchSemanticsNodes().size)
        tap("Back to writing", scroll = true)
        editor.performTextInput(" four")
        compose.waitUntil(30_000) { state.session!!.draft == "One two three four" }
    }

    @Test fun aDraftKeepsItsLatestTextWhenThePhoneIsTurnedAndTurnedBack() {
        round(Exercise(id = "turn", exam = Exam.IELTS, skillId = "ielts_writing", split = ContentSplit.PRACTICE, familyId = "turn", type = ExerciseType.WRITING,
            prompt = "Describe the two mills.", minWords = 150, author = "Device test fixture"))
        fun editor() = compose.onNode(hasSetTextAction() and !hasText("Working, not an answer"))
        editor().performScrollTo().performTextInput("Upright")
        compose.waitUntil(30_000) { state.session!!.draft == "Upright" }
        turn(DpSize(800.dp, 360.dp))
        editor().assertTextContains("Upright").performTextReplacement("Upright, then sideways")
        compose.waitUntil(30_000) { state.session!!.draft == "Upright, then sideways" }
        turn(DpSize(400.dp, 800.dp))
        editor().assertTextContains("Upright, then sideways")
        // Longer than a tick and the delay before an edit is saved.
        val seconds = state.session!!.activeSeconds
        compose.waitUntil(30_000) { state.session!!.activeSeconds >= seconds + 2 }
        assertEquals("Upright, then sideways", state.session!!.draft)
    }

    @Test fun aRemovedDraftIsHiddenAndComesBackWithItsText() {
        round(Exercise(id = "word", exam = Exam.IELTS, skillId = "ielts_reading", split = ContentSplit.PRACTICE, familyId = "word", type = ExerciseType.SHORT_ANSWER,
            prompt = "Name the tree.", acceptedAnswers = listOf("birch"), author = "Device test fixture"))
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("my draft")
        described("More").performClick()
        tap("Remove draft and end")
        tap("Remove and end")
        saved()
        val draft = state.drafts.values.single()
        assertEquals("my draft", draft.text)
        assertNotNull(draft.dismissedAt)
        assertTrue(state.attempts.isEmpty())
        compose.runOnUiThread { assertTrue(vm.resumeDraft(draft.key)) }
        saved()
        assertEquals("my draft", state.session!!.draft)
        assertNull(state.drafts.getValue(draft.key).dismissedAt)
    }

    @Test fun aNoteWrittenAfterTheResultIsKeptWithTheAnswer() {
        round(choice("One"), choice("Two"))
        tap("One oak", scroll = true)
        tap("Check")
        described("Scratch note").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Working, not an answer")).performTextInput("Read the last line first.")
        tap("Done")
        text("Read the last line first.").assertExists()
        tap("Continue")
        saved()
        val draft = state.drafts.values.single { it.submitted }
        assertEquals("One oak" to "Read the last line first.", draft.text to draft.note)
        assertEquals("One oak", state.attempts.single().answer)
    }

    @Test fun theClockCanBePutAwayAndTheExplanationReadInRussian() {
        round(choice("One"), choice("Two"))
        described("Step 1 of 2").assertExists()
        compose.onNode(hasContentDescription("Time spent", substring = true)).performClick()
        described("Time is hidden").assertExists()
        assertTrue(settings.flow.value.hideClock)
        tap("One oak", scroll = true)
        tap("Check")
        described("Step 1 of 2, 1 incorrect").assertExists()
        tap("Show in Russian", scroll = true)
        text("В One названа берёза.").assertExists()
        assertEquals(Language.EN, state.language)
        tap("Show in English", scroll = true)
        text("Birch is named in One.").assertExists()
    }
}
