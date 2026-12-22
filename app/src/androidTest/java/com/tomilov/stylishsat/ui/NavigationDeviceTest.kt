package com.tomilov.stylishsat.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.data.StoredRecord
import com.tomilov.stylishsat.data.StudyDatabase
import com.tomilov.stylishsat.data.storageJson
import com.tomilov.stylishsat.domain.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class NavigationDeviceTest : StudyUiTest() {
    private suspend fun mistakes(db: StudyDatabase, count: Int) = (1..count).forEach { index ->
        val attempt = Attempt("a$index", "sat-algebra-p$index", 1, Exam.SAT, "sat_algebra", "answer $index", false, index * 86_400_000L,
            localDateEpochDay = index.toLong(), workId = "w$index")
        db.dao().put(StoredRecord("attempt:${attempt.id}", "attempt", "SAT", storageJson.encodeToString(attempt)))
    }

    @Test fun theNotebookKeepsItsFilterWhileMistakesAreOpenedOneByOne() {
        open(seed = { mistakes(it, 3) })
        tap("Progress")
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Mistake notebook"))
        tap("Mistake notebook")
        tap("All")
        tap("You: answer 3")
        compose.onNodeWithText("1 of 3", substring = true, ignoreCase = true).assertIsDisplayed()
        described("Next answer").performClick()
        compose.onNodeWithText("2 of 3", substring = true, ignoreCase = true).assertIsDisplayed()
        tap("Resolved, next")
        assertEquals(setOf("a2"), state.notebook.values.filter { it.resolved }.map { it.attemptId }.toSet())
        compose.onNodeWithText("3 of 3", substring = true, ignoreCase = true).assertIsDisplayed()
        described("Back").performClick()
        text("You: answer 2").assertIsDisplayed()
        // Closing the notebook starts it afresh.
        described("Back").performClick()
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Mistake notebook"))
        tap("Mistake notebook")
        text("You: answer 3").assertIsDisplayed()
        absent("You: answer 2")
    }

    @Test fun aNoteThatChangedWhileItsPageWasClosedIsNotReplacedByTheOldText() {
        open(seed = { mistakes(it, 1) })
        fun openMistake() { reachNotebook(); tap("You: answer 1") }
        fun note() = compose.onNode(hasSetTextAction())
        openMistake()
        note().performScrollTo().performTextInput("Old text")
        compose.waitUntil(30_000) { state.notebook["a1"]?.note == "Old text" }
        repeat(2) { described("Back").performClick(); compose.waitForIdle() }
        // A restored backup changes the entry in the same way.
        compose.runOnUiThread { vm.review.notebookNote("a1", "Newer text") }
        openMistake()
        note().performScrollTo().assertTextContains("Newer text")
        saved()
        assertEquals("Newer text", state.notebook.getValue("a1").note)
    }

    private fun reachNotebook() {
        tap("Progress")
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Mistake notebook"))
        tap("Mistake notebook")
    }

    @Test fun aPaperAsksBeforeItEndsTheOpenRound() {
        open()
        compose.runOnUiThread { vm.startSession(ContentSplit.PRACTICE, "sat_algebra") }
        saved()
        val round = state.session!!.id
        tap("Exam")
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Start"))
        tap("Start")
        tap("Start now", scroll = true)
        text("Switch activities?").assertIsDisplayed()
        assertNull(state.paper)
        tap("Continue current session")
        assertEquals(round, state.session!!.id)
        assertFalse(state.session!!.finished)
    }

    @Test fun wideWindowsKeepEveryTabReachable() {
        open(size = DpSize(1280.dp, 800.dp))
        listOf("Library", "Exam", "Progress", "Today").forEach { tap(it) }
    }
}
