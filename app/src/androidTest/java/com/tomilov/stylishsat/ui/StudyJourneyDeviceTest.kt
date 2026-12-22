package com.tomilov.stylishsat.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.tomilov.stylishsat.MainActivity
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.screens.StudyApp
import com.tomilov.stylishsat.ui.theme.StylishSATTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Full Compose screen tree with the production VM and isolated Room. No permission grants or user data resets. */
class StudyJourneyDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val keyboard by lazy { KeyboardWait(compose) }
    private lateinit var db: StudyDatabase
    private lateinit var vm: StudyViewModel
    private val state get() = vm.state.value

    private class TestSettings(initial: Settings) : SettingsStore {
        override val flow = MutableStateFlow(initial)
        override suspend fun exam(value: Exam) { flow.value = flow.value.copy(exam = value) }
        override suspend fun language(value: Language) { flow.value = flow.value.copy(language = value) }
        override suspend fun onboarded(value: Boolean) { flow.value = flow.value.copy(onboarded = value) }
        override suspend fun reduceMotion(value: Boolean) { flow.value = flow.value.copy(reduceMotion = value) }
    }

    private fun open(settings: Settings = Settings(), dark: Boolean = false, scale: Float = 1f) {
        compose.runOnUiThread {
            val app = compose.activity.application
            db = Room.inMemoryDatabaseBuilder(app, StudyDatabase::class.java).build()
            vm = StudyViewModel(app, db, TestSettings(settings))
            compose.activity.setContent {
                keyboard.Follow()
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                    StylishSATTheme(dark) { StudyApp(vm) }
                }
            }
        }
        compose.waitUntil(30_000) { !state.loading }
        assertNull(state.error)
    }

    @After fun dispose() {
        if (::vm.isInitialized) {
            compose.runOnUiThread { compose.activity.setContent {} }
            runBlocking { vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        if (::db.isInitialized) db.close()
    }

    private fun text(label: String): SemanticsNodeInteraction {
        compose.waitUntil(30_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodesWithText(label).onFirst()
    }

    private fun tap(label: String, scroll: Boolean = false) {
        val node = text(label)
        keyboard.still()
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    @Test fun startWithoutAnExamRecoverCollectWriteAndKeepExploring() {
        open()
        tap("English")
        tap("Free Roam")
        tap("5 min")
        tap("Meet Mia", scroll = true)
        assertEquals(LearningMode.FREE_ROAM, state.exam)
        assertNull(state.profile.examDateEpochDay)
        assertNull(state.plan)
        tap("Start practice")
        tap("Hi, Jo!")
        tap("Check")
        tap("Try a fresh example", scroll = true)
        assertEquals(5, state.session!!.stepCount)
        tap(state.session!!.exercise!!.acceptedAnswers.first())
        tap("Check")
        text("You answered a fresh question on your own after a mistake.").assertExists()
        tap("Continue")
        compose.onNode(hasSetTextAction()).performTextInput("am")
        tap("Check")
        assertEquals(1, state.journal!!.earned.size)
        tap("Continue")
        tap("Hint")
        tap(state.session!!.exercise!!.acceptedAnswers.first(), scroll = true)
        tap("Check")
        tap("Continue")
        val message = "Hi. I am Jo. This is my dog Pip."
        val writing = requireNotNull(state.session?.exercise)
        assertEquals(ExerciseType.WRITING, writing.type)
        compose.onNode(hasSetTextAction()).performTextInput(message)
        compose.waitUntil(30_000) { state.session?.draft == message }
        text("Save and review").assertIsEnabled()
        tap("Save and review")
        compose.waitUntil(30_000) { state.session?.result != null }
        assertEquals(writing.id, state.examAttempts.last().exerciseId)
        assertEquals(message, state.examAttempts.last().answer)
        assertNull(state.examAttempts.last().correct)
        tap("Finish")
        assertEquals(2, state.journal!!.independent.count { it.correct == true })
        assertEquals(1, state.journal!!.expressed.size)
        val first = state.session!!.exercises.first().skillId
        tap("Keep exploring")
        assertNotEquals(first, state.session!!.exercise!!.skillId)
        compose.onNodeWithContentDescription("Close").performClick()
        tap("Phrases")
        tap("Say it, then reveal", scroll = true)
        text(state.history.curriculum!!.book.scenes.first().phrase).assertExists()
    }

    @Test fun russianLargeTextAndReducedMotionSupportListeningAndGoalsWithoutExamFields() {
        open(Settings(LearningMode.FREE_ROAM, Language.RU, onboarded = true, reduceMotion = true), dark = true, scale = 1.4f)
        compose.onNodeWithContentDescription("Настройки").performClick()
        tap("10")
        assertEquals(10, state.profile.dailyMinutes)
        compose.onNodeWithText("Дата экзамена").assertDoesNotExist()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Аудирование"))
        tap("Аудирование")
        tap("К практике")
        val prompt = state.session!!.exercise!!
        assertNotNull(prompt.audioAssetPath)
        compose.onNodeWithContentDescription("Слушать").performClick()
        compose.onNodeWithContentDescription("Пауза").performClick()
        tap(prompt.acceptedAnswers.first(), scroll = true)
        tap("Проверить")
        assertEquals(true, state.examAttempts.single().correct)
        tap("Транскрипт аудио", scroll = true)
        text(prompt.transcript!!).assertExists()
    }

    @Test fun bothExamLessonChecksRespondToDistractorsAndStayUngraded() {
        open(Settings(Exam.SAT, Language.EN, onboarded = true))
        for (mode in listOf(Exam.SAT, Exam.IELTS)) {
            if (state.exam != mode) tap("IELTS")
            tap("Library")
            val skill = state.pack!!.skills.first { it.exam == mode }
            val lesson = state.pack!!.lessons.first { it.skillId == skill.id }
            val check = state.history.curriculum!!.checkFor(lesson)!!
            tap(skill.title.en)
            tap(lesson.title.en, scroll = true)
            val wrong = check.choices[(check.correct+1)%3]
            tap(wrong.text, scroll = true)
            text(wrong.feedback.en).assertExists()
            tap(check.choices[check.correct].text, scroll = true)
            text(check.choices[check.correct].feedback.en).assertExists()
            assertTrue(state.attempts.isEmpty())
            tap("Today")
        }
    }

    @Test fun shortSatDiagnosticCanBeResumedWithoutRepeatingItemsOrClaimingCompletion() {
        open(Settings(Exam.SAT, Language.EN, onboarded = true, reduceMotion = true))
        tap("Just 4 questions", scroll = true)
        val original = state.session!!.exercises
        assertEquals(4, original.size)
        repeat(original.size) { index ->
            tap("Skip for now")
            tap(if (index == original.lastIndex) "Finish" else "Continue")
        }
        assertFalse(state.profile.diagnosticCompleted)
        tap("Next part")
        val second = state.session!!.exercises
        assertTrue(second.none { it.id in original.map(Exercise::id) })
        assertEquals(4, second.size)
        assertEquals(4, state.examAttempts.size)
    }


    @Test fun focusedWritingKeepsItsPlanAndInlineCheckInTheRevisionThread() {
        open(Settings(Exam.IELTS, Language.EN, onboarded = true))
        tap("Practice", scroll = true)
        tap("Writing: Task 1", scroll = true)
        assertEquals(ExamFocus.VISUAL, state.session!!.focus)
        tap("Plan your answer", scroll = true)
        compose.onNode(hasSetTextAction() and hasText("Working, not an answer")).performTextInput("Compare the two trends.")
        tap("Done")
        compose.waitUntil(30_000) { state.session?.note == "Compare the two trends." }
        val editor = compose.onNode(hasSetTextAction() and hasText("Your answer"))
        editor.performScrollTo().performTextInput("In-person visits fell at first.")
        tap("Save and review")
        text("Check your draft").performScrollTo().assertIsDisplayed()
        tap("Partly", scroll = true)
        tap("Check and revise", scroll = true)
        val first = state.revisions.values.single()
        assertEquals(CheckMark.PARTLY, first.checks.values.single())
        assertFalse(first.text.contains("Compare the two trends."))
        assertEquals("Compare the two trends.", state.drafts.values.single().note)
        assertNull(state.examAttempts.single().correct)
        tap("Write version 2")
        val draft = state.revisions.values.single { !it.saved }
        assertEquals(first.text, draft.text)
    }

    @Test fun choosingAPracticeFocusOffersToPreserveThePausedDiagnostic() {
        open(Settings(Exam.SAT, Language.EN, onboarded = true))
        tap("Just 4 questions", scroll = true)
        val item = state.session!!.exercise!!
        val selected = item.options.first()
        tap(selected, scroll = true)
        compose.onNodeWithContentDescription("Close").performClick()
        tap("Practice", scroll = true)
        tap("Math", scroll = true)
        tap("Continue current session")
        assertEquals(selected, state.session!!.draft)
        compose.onNodeWithContentDescription("Close").performClick()
        tap("Practice", scroll = true)
        tap("Math", scroll = true)
        tap("Save and switch")
        assertEquals(ExamFocus.SAT_MATH, state.session!!.focus)
        assertTrue(state.session!!.exercises.all { it.split == ContentSplit.PRACTICE })
        assertEquals(selected, state.drafts.values.first { it.exerciseId == item.id }.text)
        assertTrue(state.attempts.isEmpty())
    }

    @Test fun typedSpeakingResponseHasNoPlaybackInstructionsAndNoGrade() {
        open(Settings(Exam.FREE_ROAM, Language.EN, onboarded = true))
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Speaking"))
        tap("Speaking")
        tap("Start practice")
        val text = "Hi Jo, I am Kit. This is my friend Sam."
        compose.onNode(hasSetTextAction()).performTextInput(text)
        compose.waitUntil(30_000) { state.session?.draft == text }
        tap("Save and review")
        compose.waitUntil(30_000) { state.session?.result != null }
        compose.onNodeWithText("Listen back once").assertDoesNotExist()
        compose.onNodeWithText("Record one answer").assertDoesNotExist()
        compose.onNodeWithText("Say your reply aloud once").performScrollTo().assertIsDisplayed()
        assertEquals(text, state.examAttempts.single().answer)
        assertNull(state.examAttempts.single().correct)
    }

    @Test fun readingTheFreeRoamTranscriptUsesAHintWithoutChangingTheKey() {
        open(Settings(Exam.FREE_ROAM, Language.EN, onboarded = true))
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Listening"))
        tap("Listening")
        tap("Start practice")
        val item = state.session!!.exercise!!
        compose.onNodeWithText(item.transcript!!).assertDoesNotExist()
        tap("Hint")
        compose.onNodeWithText(item.transcript!!).assertDoesNotExist()
        assertEquals(1, state.session!!.hintsUsed)
        tap("Read transcript as a hint", scroll = true)
        text(item.transcript!!).assertExists()
        tap(item.acceptedAnswers.first(), scroll = true)
        tap("Check")
        assertEquals(true, state.examAttempts.single().correct)
        assertEquals(2, state.examAttempts.single().hintsUsed)
        assertTrue(state.journal!!.independent.isEmpty())
    }
}
