package com.tomilov.stylishsat.ui.screens

import com.tomilov.stylishsat.StudyDraft
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.Exam
import org.junit.Assert.assertEquals
import org.junit.Test

class SavedWorkTest {
    private fun draft(work: String, text: String = "", seconds: Int = 0, updated: Long = 0) =
        StudyDraft(Exam.IELTS, "item-$work", 1, text, work, seconds, updatedAt = updated)
    private fun listed(vararg drafts: StudyDraft, open: String? = null) = unfinishedDrafts(drafts.toList(), Exam.IELTS, open).map { it.workId }

    @Test fun aGlanceIsNotUnfinishedWork() {
        assertEquals(listOf("worked"), listed(draft("glance", seconds = 4), draft("worked", seconds = 5)))
    }

    @Test fun anyTraceOfWorkIsEnough() {
        val traces = listOf(draft("text", "a"), draft("take").copy(recordingPath = "a.wav"), draft("takes").copy(recordingPaths = listOf("b.wav")),
            draft("note").copy(note = "n"), draft("hint").copy(hintsUsed = 1), draft("guide").copy(reviewGuidanceViewed = true),
            draft("strike").copy(eliminated = listOf("A")), draft("mark").copy(highlights = listOf(2)))
        assertEquals(traces.map { it.workId }.toSet(), listed(*traces.toTypedArray()).toSet())
    }

    @Test fun hiddenSentReplacedForeignAndOpenWorkIsNotListed() {
        val base = draft("base", "text")
        assertEquals(emptyList<String?>(), listed(base.copy(dismissedAt = 9), base.copy(submitted = true), base.copy(supersededByWorkId = "new"),
            base.copy(exam = Exam.SAT), base.copy(workId = "open"), open = "open"))
        // A draft from before work ids stays listed while something else is open.
        assertEquals(listOf(null), listed(base.copy(workId = null), open = "open"))
        assertEquals(listOf(null), listed(base.copy(workId = null)))
    }

    @Test fun removedWorkCanBeFoundAgain() {
        val state = StudyUiState(settings = Settings(exam = Exam.IELTS), drafts = listOf(draft("kept", "text"), draft("removed", "text").copy(dismissedAt = 9),
            draft("sent", "text").copy(dismissedAt = 9, submitted = true)).associateBy { it.key })
        assertEquals(listOf("kept"), state.unfinishedDrafts().map { it.workId })
        assertEquals(listOf("removed"), state.removedDrafts().map { it.workId })
    }

    @Test fun writtenAndRecordedAnswersComeBeforeTimeAndHints() {
        assertEquals(listOf("essay", "take", "new", "old"), listed(draft("old", seconds = 60, updated = 1), draft("new", seconds = 60, updated = 9),
            draft("take", updated = 2).copy(recordingPath = "a.wav"), draft("essay", "text", updated = 3)))
    }
}
