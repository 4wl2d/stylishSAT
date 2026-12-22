package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.Exam

/**
 * The clock changes a session every second, and every save encodes the whole session. A tick is written right after any
 * other change and then once in [every] seconds. The seconds in between wait here until something else saves the session.
 */
internal class ClockWrites(private val every: Int = 5) {
    private class Held(val session: StudySession, val seconds: Int)
    private val held = mutableMapOf<Exam, Held>()

    /** Whether [next] has to be written now. Any other change puts a new instance in place of [current], so its seconds are saved. */
    fun due(current: StudySession, next: StudySession): Boolean {
        val seconds = held[current.exam]?.takeIf { it.session === current }?.let { it.seconds + 1 } ?: every
        val due = seconds >= every
        held[next.exam] = Held(next, if (due) 0 else seconds)
        return due
    }

    /** Hands over the sessions whose last seconds are only on screen. */
    fun unsaved(sessions: Map<Exam, StudySession>): List<StudySession> =
        held.values.filter { it.seconds > 0 && sessions[it.session.exam] === it.session }.map { it.session }.also { held.clear() }
}
