package com.tomilov.stylishsat.data

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Papers through the real view model and an isolated Room store. The rules themselves are covered by the JVM tests of PaperFlow. */
@RunWith(AndroidJUnit4::class)
class PaperSessionsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as Application

    private class StudyClock(var millis: Long = Instant.parse("2026-12-01T12:00:00Z").toEpochMilli()) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = Instant.ofEpochMilli(millis)
    }

    private class Preferences(mode: LearningMode) : SettingsStore {
        override val flow = MutableStateFlow(Settings(mode, Language.EN))
        override suspend fun exam(value: Exam) { flow.value = flow.value.copy(exam = value) }
        override suspend fun language(value: Language) { flow.value = flow.value.copy(language = value) }
    }

    private inner class Device(mode: LearningMode) {
        val preferences = Preferences(mode)
        val clock = StudyClock()
        val db = Room.inMemoryDatabaseBuilder(app, StudyDatabase::class.java).build()
        lateinit var vm: StudyViewModel
        val state get() = vm.state.value
        suspend fun restart() {
            if (::vm.isInitialized) vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
            instrumentation.runOnMainSync { vm = StudyViewModel(app, db, preferences, clock) }
            ready()
        }
        suspend fun ready() {
            withTimeout(30_000) { vm.state.first { !it.loading && it.pendingWrites == 0 } }
            assertNull(state.error)
        }
        suspend fun edit(action: StudyViewModel.() -> Unit) {
            instrumentation.runOnMainSync { vm.action() }
            ready()
        }
        suspend fun answerAndSubmit() = edit {
            val run = state.value.paper!!
            run.part!!.exercises.forEach { sittings.paperAnswer(run.id, it.versionKey, it.acceptedAnswers.first()) }
            sittings.submitPaperPart(run.id, run.part!!.id)
        }
        suspend fun close() = withContext(NonCancellable) {
            if (::vm.isInitialized) vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
        }
    }

    private fun StudyViewModel.plannedChecks() = state.value.dailyPlans.getValue(Exam.SAT).days.flatMap { it.activities }
        .filter { it.kind == ActivityKind.ASSESSMENT }.map { it.exerciseId }.toSet()

    @Test fun aFullPaperKeepsItsClockMarksAndPlaceAcrossRestartsAndRenewsTheCourse(): Unit = runBlocking {
        val f = Device(Exam.SAT)
        try {
            f.restart()
            f.edit { makePlan() }
            f.edit { sittings.startExam(PaperKind.SAT) }
            val id = f.state.paper!!.id
            val flagged = f.state.paper!!.part!!.exercises[1].versionKey
            f.edit {
                sittings.paperGo(id, 1)
                repeat(3) { sittings.paperTick(id, "RW1") }
                sittings.paperFlag(id, flagged)
                sittings.paperTick(id, "MATH1")
            }
            assertEquals(mapOf("RW1" to 3), f.state.paper!!.elapsedSeconds)
            f.answerAndSubmit()
            // The second half of a double tap names a part that is already submitted.
            f.edit { sittings.submitPaperPart(id, "RW1") }
            assertEquals("RW2", f.state.paper!!.part!!.id)
            assertEquals(27, f.state.attempts.size)
            assertEquals(3, f.state.attempts.first { it.exerciseId == flagged.substringBefore('@') }.elapsedSeconds)
            assertTrue(f.state.marks.getValue("$id:$flagged").marked)

            f.answerAndSubmit()
            assertEquals(PaperPhase.BREAK, f.state.paper!!.phase)
            f.clock.millis += 9 * 60_000
            f.restart()
            f.edit { sittings.paperTick(id, "MATH1") }
            assertEquals(60, f.state.paper!!.let { it.remaining(it.part!!) })
            f.edit { sittings.endBreak(id) }

            f.answerAndSubmit()
            val before = f.vm.plannedChecks()
            f.answerAndSubmit()
            val run = f.state.papers.getValue(id)
            assertTrue(run.finished); assertNull(f.state.paper)
            assertEquals(listOf("RW1", "RW2", "MATH1", "MATH2"), run.submittedParts)
            val used = f.state.attempts.map { it.exerciseId }.toSet()
            assertEquals(98, used.size)
            assertTrue(before.any { it in used })
            assertTrue("The route must not wait for questions the paper has used", f.vm.plannedChecks().none { it in used })
            f.restart()
            assertEquals(run, f.state.papers.getValue(id))
            assertTrue(f.vm.plannedChecks().none { it in used })
            assertEquals("R&W 1 27/27, R&W 2 27/27, Math 1 22/22, Math 2 22/22", run.summary(f.state.attempts, Language.EN))
        } finally { f.close() }
    }

    @Test fun anAbandonedEssayStaysReadableAndTheNextPaperOffersAnotherTask(): Unit = runBlocking {
        val f = Device(Exam.IELTS)
        try {
            f.restart()
            f.edit { sittings.startExam(PaperKind.IELTS_WRITING) }
            val left = f.state.paper!!
            val task = left.part!!.exercises.single()
            f.edit { sittings.paperAnswer(left.id, task.versionKey, "The chart shows"); sittings.abandonPaper(left.id) }
            f.restart()
            val saved = f.state.papers.getValue(left.id)
            assertTrue(saved.abandoned)
            assertEquals(listOf("The chart shows"), saved.unmarkedAnswers().values.single().map { it.answer })
            assertTrue(f.state.attempts.isEmpty())
            f.edit { sittings.startExam(PaperKind.IELTS_WRITING) }
            assertNotEquals(task.id, f.state.paper!!.part!!.exercises.single().id)
        } finally { f.close() }
    }

    @Test fun aReadingPaperReopensAtTheLastPassageAfterARestart(): Unit = runBlocking {
        val f = Device(Exam.IELTS)
        try {
            f.restart()
            f.edit { sittings.startExam(PaperKind.IELTS_READING) }
            val run = f.state.paper!!
            val last = run.part!!.sourceIds.last()
            f.edit { sittings.paperOpenSource(run.id, last); sittings.paperTick(run.id, "READING") }
            f.restart()
            assertEquals(last, f.state.paper!!.openSourceId)
            assertEquals(mapOf(last to 1), f.state.paper!!.sourceSeconds)
            assertTrue(f.state.attempts.isEmpty())
        } finally { f.close() }
    }
}
