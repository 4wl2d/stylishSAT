package com.tomilov.stylishsat.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.CalculatorController
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.StudyWindow
import com.tomilov.stylishsat.ui.screens.*
import com.tomilov.stylishsat.ui.theme.StylishSATTheme
import org.junit.Assert.*
import org.junit.Test

class ToolsDeviceTest : StudyUiTest() {
    private val heading = hasText("Calculator") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun inCalculator(what: SemanticsMatcher) = compose.onNode(what and hasAnySibling(heading))

    private fun calculate(vararg keys: String) = keys.forEach { described(it).performScrollTo().performClick() }

    /** Opens the first numeric question of the diagnostic. */
    private fun openNumericQuestion(): Exercise {
        open()
        compose.runOnUiThread {
            vm.startSession(ContentSplit.DIAGNOSTIC)
            while (state.session!!.exercise!!.type != ExerciseType.NUMERIC) { vm.submit(skip = true); vm.next() }
        }
        saved()
        return state.session!!.exercise!!
    }

    @Test fun theCalculatorShowsTheQuestionAndAnswersItOnlyOnRequest() {
        val question = openNumericQuestion()
        tap("Continue")
        described("Calculator").assertIsDisplayed().performClick()
        inCalculator(hasText(question.prompt.studyText())).assertIsDisplayed()
        calculate("7", "×", "8", "=")
        text("= 56").assertExists()
        assertEquals("", state.session!!.draft)
        text("Use result").performScrollTo().performClick()
        compose.waitUntil(5_000) { state.session!!.draft == "56" }
        compose.onNode(heading).assertDoesNotExist()
        compose.runOnUiThread { vm.submit() }
        assertEquals("56", state.examAttempts.last().answer)
        // The page has moved on to the explanation, so the tool may be off screen.
        described("Calculator").performSemanticsAction(SemanticsActions.OnClick)
        text("Copy").assertExists()
        absent("Use result")
    }

    @Test fun theOpenCalculatorSurvivesRecreation() {
        openNumericQuestion()
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        compose.runOnUiThread {
            compose.activity.setContent {
                key(registry) { CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { StylishSATTheme(false) { StudyApp(vm) } } }
            }
        }
        tap("Continue")
        described("Calculator").performClick()
        calculate("7", "×", "8")
        compose.runOnUiThread { registry = SaveableStateRegistry(registry.performSave()) { true } }
        compose.waitUntil(5_000) { compose.onAllNodes(heading).fetchSemanticsNodes().isNotEmpty() }
        text("7×8").assertIsDisplayed()
    }

    @Test fun aPaperKeepsItsClockInSightAndOffersResultsOnlyForNumbers() {
        open()
        val id = compose.runOnUiThread { vm.sittings.startExam(PaperKind.SAT, listOf(ExamPapers.SatSection.MATH)) }!!
        val questions = state.papers.getValue(id).part!!.exercises
        fun go(type: ExerciseType): Exercise {
            val index = questions.indexOfFirst { it.type == type }
            compose.runOnUiThread { vm.sittings.paperGo(id, index) }
            compose.waitForIdle()
            return questions[index]
        }
        tap("Continue")
        val number = go(ExerciseType.NUMERIC)
        described("Calculator").assertIsDisplayed().performClick()
        inCalculator(hasText(number.prompt.studyText())).assertIsDisplayed()
        inCalculator(SemanticsMatcher("shows the remaining time") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("\\d+:\\d\\d").matches(it.text) }
        }).assertIsDisplayed()
        calculate("1", "÷", "3", "=")
        text("Use result").performScrollTo().performClick()
        compose.waitUntil(5_000) { state.papers.getValue(id).answers[number.versionKey] == "1/3" }
        go(ExerciseType.MULTIPLE_CHOICE)
        described("Calculator").assertIsDisplayed().performClick()
        text("Copy").assertExists()
        absent("Use result")
    }

    /** Draws one piece as if in a window of [size], scaled to fit the test device. */
    private fun piece(size: DpSize, scale: Float, content: @Composable ColumnScope.() -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent {
                val real = LocalWindowInfo.current.containerSize
                val density = minOf(real.width / size.width.value, real.height / size.height.value)
                CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                    StylishSATTheme(false) { Column(Modifier.requiredSize(size).padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content) }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun everyWindowHasReachableKeysOfFullSize() {
        val question = "A line passes through (2, 5) and (6, 13). What is its slope?"
        for ((size, scale) in listOf(DpSize(360.dp, 640.dp) to 1f, DpSize(800.dp, 360.dp) to 1f, DpSize(1280.dp, 800.dp) to 1f, DpSize(360.dp, 640.dp) to 2f)) {
            val calculator = CalculatorController()
            // The sheet's handle and the status bar take the rest of the height.
            piece(DpSize(size.width, size.height - 60.dp), scale) {
                CalculatorPanel(calculator, StudyWindow(size.width, size.height), Language.EN, question, null, {})
            }
            described("=").performScrollTo().assertHeightIsAtLeast(44.dp).assertWidthIsAtLeast(44.dp)
            if (scale == 1f) text(question).assertIsDisplayed()
            calculate("7", "×", "8", "=")
            text("Use result").performScrollTo().assertIsDisplayed()
            text("= 56").assertExists()
        }
    }

    @Test fun barsSayTheirValueAndTheSameNumbersAreInATable() {
        val chart = ChartData("Fruit sold", "Year", "Share", "%", listOf("2018", "2024"),
            listOf(ChartSeries("Apples", listOf(40.0, 25.0)), ChartSeries("Pears", listOf(10.0, 30.0))))
        piece(DpSize(360.dp, 640.dp), 1f) { Column(Modifier.verticalScroll(rememberScrollState())) { Chart(chart, Language.EN) } }
        described("Pears, 2024: 30%").assertExists()
        text("2. Pears").assertExists()
        compose.onAllNodesWithContentDescription("Apples, 2018: 40%").assertCountEquals(1)
        tap("Values as a table", scroll = true)
        compose.onAllNodesWithContentDescription("Apples, 2018: 40%").assertCountEquals(2)
    }

    @Test fun everyBundledChartAndFigureDrawsInOrdinaryAndLargeText() {
        val pack = ContentPackCodec.decode(compose.activity.assets.open("content/seed-v1.json").use { it.readBytes().decodeToString() })
        val charts = pack.exercises.mapNotNull { it.chart }.distinct()
        val figures = pack.exercises.flatMap { listOfNotNull(it.figure, it.group?.figure) }.distinct()
        for (scale in listOf(1f, 2f)) {
            var shown by mutableStateOf<Any>(charts.first())
            piece(DpSize(360.dp, 640.dp), scale) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    key(shown) { when (val item = shown) { is ChartData -> Chart(item, Language.EN); is Figure -> FigureView(item) } }
                }
            }
            for (item in charts + figures) {
                compose.runOnUiThread { shown = item }
                compose.waitForIdle()
                text(if (item is ChartData) item.title else (item as Figure).title).assertExists()
            }
        }
    }
}
