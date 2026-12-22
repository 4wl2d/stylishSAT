package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.*
import org.junit.Assert.*
import org.junit.Test

class ClockWritesTest {
    private val writes = ClockWrites()
    private fun session(exam: Exam = Exam.SAT) = StudySession(exam = exam, mode = ContentSplit.PRACTICE, exercises = emptyList())
    private fun StudySession.tick() = copy(activeSeconds = activeSeconds + 1)

    /** Runs the clock and returns the seconds that reached storage. */
    private fun run(start: StudySession, seconds: Int): Pair<StudySession, List<Int>> {
        var current = start
        val saved = mutableListOf<Int>()
        repeat(seconds) {
            val next = current.tick()
            if (writes.due(current, next)) saved += next.activeSeconds
            current = next
        }
        return current to saved
    }

    @Test fun aRunningClockIsWrittenOnceInFiveSecondsAndNothingIsLostOnPause() {
        val (last, saved) = run(session(), 12)
        assertEquals(listOf(1, 6, 11), saved)
        assertEquals(listOf(last), writes.unsaved(mapOf(Exam.SAT to last)))
        assertTrue(writes.unsaved(mapOf(Exam.SAT to last)).isEmpty())
    }

    @Test fun aChangeSavedInBetweenCarriesTheSecondsAlong() {
        val (last, _) = run(session(), 4)
        val edited = last.copy(draft = "saved with the text")
        assertTrue(writes.unsaved(mapOf(Exam.SAT to edited)).isEmpty())
        assertEquals(listOf(5, 10), run(edited, 6).second)
    }

    @Test fun eachModeKeepsItsOwnClock() {
        val (sat, _) = run(session(), 3)
        val (ielts, saved) = run(session(Exam.IELTS), 2)
        assertEquals(listOf(1), saved)
        assertEquals(setOf(sat, ielts), writes.unsaved(mapOf(Exam.SAT to sat, Exam.IELTS to ielts)).toSet())
    }
}
