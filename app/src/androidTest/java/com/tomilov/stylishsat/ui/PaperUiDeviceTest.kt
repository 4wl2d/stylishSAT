package com.tomilov.stylishsat.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.screens.SectionAudio
import com.tomilov.stylishsat.ui.theme.StylishSATTheme
import org.junit.Assert.*
import org.junit.Test

/** Papers and full sections on the real screens: starting, moving around, the clock, submitting and results. */
class PaperUiDeviceTest : StudyUiTest() {
    private val ielts = Settings(Exam.IELTS, Language.EN, onboarded = true, reduceMotion = true)
    private val sat = ielts.copy(exam = Exam.SAT)
    private val run get() = state.papers.values.maxBy { it.startedAt }
    private val exercises get() = run.part!!.exercises
    private val vertical = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun ui(action: () -> Unit) { compose.runOnUiThread(action); compose.waitForIdle() }

    /** Starts a sitting through the view model and opens it from Today, as after a break in the work. */
    private fun sitting(start: () -> String?) {
        var id: String? = null
        ui { id = start() }
        assertNotNull(state.error, id)
        tap("Continue", scroll = true)
        described("Close and keep answers").assertIsDisplayed()
    }
    private fun exam(kind: PaperKind, vararg sections: ExamPapers.SatSection) = sitting { vm.sittings.startExam(kind, sections.toList()) }
    private fun section(skill: String, strict: Boolean) = sitting {
        vm.sittings.startSection(skill, Sections.of(state.pack!!, Exam.IELTS, skillId = skill).first { it.exercises.size == 10 }.sourceId, strict)
    }
    private fun answer(index: Int, value: String) = ui { vm.sittings.paperAnswer(run.id, exercises[index].versionKey, value) }
    /** The page itself: the notice above it scrolls too when its text is large. */
    private fun place() = compose.onAllNodes(vertical).onLast().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
    private fun scrollBy(pixels: Float) {
        compose.onAllNodes(vertical).onLast().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
        compose.waitForIdle()
    }
    private fun passage(number: Int) = compose.onNode(hasText("Passage $number: ", substring = true) and hasClickAction())
    private fun list() = compose.onAllNodes(hasScrollToNodeAction()).onFirst()

    @Test fun aPaperStartsOnlyAfterItsPageIsConfirmed() {
        open(ielts)
        tap("Exam")
        list().performScrollToNode(hasText("Start"))
        tap("Start")
        text("Academic Reading").assertExists()
        tap("Not now", scroll = true)
        assertTrue(state.papers.isEmpty())
        tap("Start")
        tap("Start now", scroll = true)
        compose.waitUntil(30_000) { state.paper != null }
        assertEquals(1, state.papers.size)
        described("Close and keep answers").performClick()
        list().performScrollToNode(hasText("left, paused", substring = true))
        // An open paper goes on without the start page.
        tap("Continue")
        described("Close and keep answers").assertIsDisplayed()
    }

    @Test fun submittingNamesTheBlanksAndLeadsToThem() {
        open(ielts)
        exam(PaperKind.IELTS_READING)
        answer(0, "TRUE")
        val last = exercises.size
        tap("Submit Academic Reading")
        text("Submit Academic Reading?").assertIsDisplayed()
        compose.onNodeWithText("Blank: 2–$last", substring = true).assertExists()
        tap("Go to question 2", scroll = true)
        absent("Submit Academic Reading?")
        described("Mark question 2 for review").assertIsDisplayed()
        assertTrue(run.active)
        tap("Submit Academic Reading")
        tap("Not yet")
        assertTrue(run.active)
        tap("Submit Academic Reading")
        tap("Submit")
        assertTrue(run.finished)
    }

    @Test fun eachPassageAndTabKeepsItsPlaceAndThePaperReopensWhereItWasLeft() {
        open(ielts)
        exam(PaperKind.IELTS_READING)
        scrollBy(900f)
        val first = place()
        assertTrue(first > 0f)
        passage(2).performClick()
        compose.waitForIdle()
        assertEquals("A new passage starts at its top", 0f, place())
        tap("Questions")
        scrollBy(500f)
        val questions = place()
        tap("Passage")
        assertEquals(0f, place())
        passage(1).performClick()
        compose.waitForIdle()
        assertEquals("A passage read before returns to its place", first, place())
        passage(2).performClick()
        tap("Questions")
        assertEquals(questions, place())
        described("Close and keep answers").performClick()
        compose.waitForIdle()
        tap("Continue")
        passage(2).assertIsSelected()
        passage(1).assertIsNotSelected()
    }

    @Test fun theQuestionListLeadsToAnyQuestion() {
        open(ielts)
        exam(PaperKind.IELTS_READING)
        val target = 30
        ui { vm.sittings.paperFlag(run.id, exercises[target - 1].versionKey) }
        described("Questions, 0 of ${exercises.size} answered").performClick()
        described("Question $target, unanswered, marked").performScrollTo().performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription("Mark question $target for review").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        described("Mark question $target for review").assertIsDisplayed().performClick()
        assertTrue(run.flagged.isEmpty())
        assertEquals(exercises[target - 1].sourceId, run.openSourceId)
    }

    @Test fun theTimeUpNoticeStaysOnBothTabs() {
        open(ielts)
        section("ielts_reading", strict = true)
        val part = run.part!!
        ui { repeat(part.timeLimitSeconds!!) { vm.sittings.paperTick(run.id, part.id) } }
        text("Time's up. Your answers are saved.").assertIsDisplayed()
        scrollBy(2_000f)
        text("Keep working").assertIsDisplayed()
        tap("Questions")
        scrollBy(2_000f)
        text("Time's up. Your answers are saved.").assertIsDisplayed()
        tap("Keep working")
        absent("Time's up. Your answers are saved.")
        assertEquals(listOf(part.id), run.overtimeParts)
    }

    @Test fun aWideWindowShowsThePassageBesideItsQuestions() {
        open(ielts, size = DpSize(1000.dp, 700.dp))
        exam(PaperKind.IELTS_READING)
        text("Highlight").assertIsDisplayed()
        described("Mark question 1 for review").performScrollTo().assertIsDisplayed()
        text("Highlight").assertIsDisplayed()
        absent("Questions")
        assertEquals("The passage and the questions scroll apart", 2, compose.onAllNodes(vertical).fetchSemanticsNodes().size)
    }

    @Test fun aLowWindowLeavesHalfOfItToTheQuestion() {
        open(sat, size = DpSize(800.dp, 360.dp))
        exam(PaperKind.SAT, ExamPapers.SatSection.MATH)
        // The question fills the width, which is 800 dp in this window whatever the device.
        val body = compose.onAllNodes(vertical).onLast().fetchSemanticsNode().size
        val height = body.height * 800f / body.width
        assertTrue("$height dp of 360", height >= 180f)
        described("Next question").performClick()
        compose.waitUntil(30_000) { run.itemIndex == 1 }
    }

    @Test fun aResultOpensItsQuestionAndReturns() {
        open(ielts)
        section("ielts_reading", strict = false)
        val part = run.part!!
        answer(0, part.exercises[0].acceptedAnswers.first())
        ui { vm.sittings.submitPaperPart(run.id, part.id) }
        list().performScrollToNode(hasText("Only mistakes: 9"))
        list().performScrollToNode(hasText("(blank)"))
        compose.onAllNodes(hasText("(blank)") and hasClickAction()).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 of 9", substring = true, ignoreCase = true).assertIsDisplayed()
        described("Back").performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasText("(blank)") and hasClickAction()).onFirst().assertExists()
        list().performScrollToNode(hasText("All: 10"))
        tap("All: 10")
        list().performScrollToNode(hasText(part.exercises[0].prompt) and hasClickAction())
        tap("Done")
        // The finished section can be opened again from the Exam tab.
        tap("Exam")
        list().performScrollToNode(hasText(part.title))
        tap(part.title)
        list().performScrollToNode(hasText("Only mistakes: 9"))
    }

    @Test fun anEssayShowsItsLengthAsksBeforeItIsSubmittedAndSurvivesLeaving() {
        open(ielts)
        exam(PaperKind.IELTS_WRITING)
        val essay = "The chart shows three towns."
        answer(0, essay)
        text("5 / 150 words").assertIsDisplayed()
        tap("Show task")
        compose.onAllNodesWithText(exercises[0].prompt).assertCountEquals(2)
        Espresso.pressBack()
        compose.waitForIdle()
        tap("Submit Writing Task 1")
        compose.onNodeWithText("5 words, the task asks for at least 150.").assertExists()
        tap("Not yet")
        described("More").performClick()
        tap("Leave without marking")
        tap("Leave")
        assertTrue(run.abandoned)
        list().performScrollToNode(hasText("Past papers", ignoreCase = true))
        list().performScrollToNode(hasText("IELTS Academic Writing") and hasText("left unmarked", substring = true, ignoreCase = true))
        compose.onNode(hasText("IELTS Academic Writing") and hasText("left unmarked", substring = true, ignoreCase = true)).performClick()
        list().performScrollToNode(hasText(essay))
        list().performScrollToNode(hasText("Copy"))
    }

    @Test fun anEssayKeepsItsLatestTextWhenThePhoneIsTurnedAndTurnedBack() {
        val upright = DpSize(400.dp, 800.dp)
        open(ielts, size = upright)
        exam(PaperKind.IELTS_WRITING)
        fun editor() = compose.onNode(hasSetTextAction())
        fun expect(text: String) {
            editor().assertTextContains(text)
            compose.waitUntil(30_000) { run.answers[exercises[0].versionKey] == text }
        }
        editor().performTextInput("Upright")
        expect("Upright")
        turn(DpSize(800.dp, 360.dp))
        expect("Upright")
        editor().performTextReplacement("Upright, then sideways")
        expect("Upright, then sideways")
        turn(upright)
        expect("Upright, then sideways")
        // Leaving the paper in one position and opening it in the other must not bring older text back either.
        editor().performTextReplacement("Third version")
        expect("Third version")
        described("Close and keep answers").performClick()
        compose.waitForIdle()
        turn(DpSize(800.dp, 360.dp))
        tap("Continue", scroll = true)
        expect("Third version")
    }

    @Test fun aQuestionOpensAtItsTopWhenThePhoneIsTurnedAndFindsItsPlaceAgain() {
        val upright = DpSize(360.dp, 480.dp)
        open(sat, size = upright)
        exam(PaperKind.SAT, ExamPapers.SatSection.RW)
        scrollBy(10_000f)
        val left = place()
        assertTrue(left > 0f)
        turn(DpSize(800.dp, 360.dp))
        assertEquals(0f, place())
        turn(upright)
        assertEquals(left, place())
    }

    @Test fun aModuleFollowsTheKeyboardAndAChoiceCanBeCleared() {
        open(sat)
        exam(PaperKind.SAT, ExamPapers.SatSection.RW)
        val question = exercises[0]
        compose.onRoot().performKeyInput { pressKey(Key.B) }
        compose.waitUntil(30_000) { run.answers[question.versionKey] == question.options[1] }
        text(question.options[1]).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("", run.answers[question.versionKey])
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitUntil(30_000) { run.itemIndex == 1 }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitUntil(30_000) { run.itemIndex == 0 }
    }

    @Test fun backOnTheReviewPageReturnsToTheQuestion() {
        open(sat, size = DpSize(320.dp, 640.dp))
        exam(PaperKind.SAT, ExamPapers.SatSection.MATH)
        ui { vm.sittings.paperGo(run.id, 5); vm.sittings.paperReview(run.id, true) }
        described("Question 6, unanswered, current").assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
        described("Question 1, unanswered").assertWidthIsAtLeast(44.dp)
        ui { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertFalse(run.reviewing)
        assertEquals(5, run.itemIndex)
        described("Close and keep answers").assertIsDisplayed()
    }

    @Test fun theClockCanBePutAwayAndReturnsForTheLastMinutes() {
        open(ielts)
        section("ielts_reading", strict = true)
        val part = run.part!!
        compose.onNode(hasContentDescription("Time left: ", substring = true)).performClick()
        compose.waitUntil(30_000) { settings.flow.value.hideClock }
        described("Time is hidden").assertIsDisplayed()
        ui { repeat(part.timeLimitSeconds!! - 290) { vm.sittings.paperTick(run.id, part.id) } }
        compose.onNode(hasContentDescription("Time left: ", substring = true)).assertIsDisplayed()
        text("5 minutes left").assertIsDisplayed()
    }

    @Test fun aSilentDeviceDoesNotSpendARecordingThatPlaysOnce() {
        var mutedValue by mutableStateOf(true)
        var progress by mutableStateOf(AudioProgress())
        compose.runOnUiThread { compose.activity.setContent { StylishSATTheme(false) {
            SectionAudio("audio/listening-a-theatre.wav", progress, strict = true, l = Language.EN, muted = { mutedValue }) { position, completed -> progress = AudioProgress(position, completed, true) }
        } } }
        compose.onNodeWithText("Start recording").performClick()
        compose.onNodeWithText("Start anyway").assertIsDisplayed()
        assertEquals(AudioProgress(), progress)
        mutedValue = false
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Start recording").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(AudioProgress(), progress)
    }
}
