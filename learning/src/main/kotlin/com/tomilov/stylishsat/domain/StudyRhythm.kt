package com.tomilov.stylishsat.domain

import java.time.Instant
import java.time.ZoneId

/** Calendar views of saved attempts. Presentation only: never an input to grading, mastery or scheduling. */
object StudyRhythm {
    fun day(attempt: Attempt, zone: ZoneId): Long = attempt.localDateEpochDay
        ?: Instant.ofEpochMilli(attempt.timestampEpochMillis).atZone(zone).toLocalDate().toEpochDay()

    /** Adds time to the day it was spent, so an answer finished tomorrow leaves today's part here. */
    fun book(byDay: Map<Long, Int>, seconds: Int, day: Long): Map<Long, Int> =
        if (seconds <= 0) byDay else byDay + (day to (byDay[day] ?: 0) + seconds)

    /**
     * Time and streaks come from actual work. Explicit skips remain in history, even on an empty day.
     * [open] is the booked time of answers not submitted yet; [courseDays] are the dates a planned day was worked to its end,
     * which count as studied even when that day held only a lesson.
     */
    fun secondsByDay(attempts: List<Attempt>, zone: ZoneId, open: List<Map<Long, Int>> = emptyList(),
        courseDays: Collection<Long> = emptyList()): Map<Long, Int> {
        val total = mutableMapOf<Long, Int>()
        fun add(day: Long, seconds: Int) { total[day] = (total[day] ?: 0) + seconds.coerceAtLeast(0) }
        // A paper shares its time between all its questions, blanks included, once at least one of them was answered.
        val answeredRuns = attempts.filter { it.runId != null && it.errorType != "SKIPPED" }.mapTo(hashSetOf()) { it.runId to day(it, zone) }
        for (attempt in attempts) {
            val day = day(attempt, zone)
            val counted = attempt.errorType != "SKIPPED" || attempt.runId?.let { (it to day) in answeredRuns } == true
            if (counted) {
                attempt.secondsByDay.forEach(::add)
                add(day, attempt.elapsedSeconds - attempt.secondsByDay.values.sum())
            } else if (attempt.answer.isNotBlank() || attempt.recordingPath != null) {
                // Skipping an answer today does not take back the work of an earlier day.
                attempt.secondsByDay.filterKeys { it < day }.forEach(::add)
            }
        }
        open.forEach { it.forEach(::add) }
        courseDays.forEach { add(it, 0) }
        return total
    }

    /**
     * One studied day. Answers belong to the day they were submitted, [seconds] to the day they were worked on.
     * Only [checked] answers have a key; writing and speaking are never counted as right or wrong.
     */
    data class DayTotal(val seconds: Int = 0, val answers: Int = 0, val checked: Int = 0, val correct: Int = 0)

    fun totals(attempts: List<Attempt>, zone: ZoneId, seconds: Map<Long, Int> = secondsByDay(attempts, zone)): Map<Long, DayTotal> {
        val answered = attempts.filter { it.errorType != "SKIPPED" }.groupBy { day(it, zone) }
        return (seconds.keys + answered.keys).associateWith { day ->
            val items = answered[day].orEmpty()
            DayTotal(seconds[day] ?: 0, items.size, items.count { it.correct != null }, items.count { it.correct == true })
        }
    }

    /** Consecutive studied days ending today, or ending yesterday while today is still open. */
    fun streak(studiedDays: Set<Long>, today: Long): Int {
        var cursor = if (today in studiedDays) today else today - 1
        var count = 0
        while (cursor in studiedDays) { count++; cursor-- }
        return count
    }

    /** The longest run of consecutive studied days so far. */
    fun best(studiedDays: Set<Long>): Int = studiedDays.filter { it - 1 !in studiedDays }.maxOfOrNull { first ->
        generateSequence(first) { it + 1 }.takeWhile { it in studiedDays }.count()
    } ?: 0

    /** Days since the last studied one; null without history. A clock moved back reads as today. */
    fun daysAway(studiedDays: Set<Long>, today: Long): Int? = studiedDays.maxOrNull()?.let { (today - it).coerceAtLeast(0).toInt() }

    /** Rounded up so any saved work shows as at least one minute. */
    fun minutes(seconds: Int): Int = (seconds.coerceAtLeast(0) + 59) / 60
}
