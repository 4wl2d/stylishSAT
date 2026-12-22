package com.tomilov.stylishsat.data

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** How often a running clock reaches Room, and that no second or word is lost on the way. Isolated in-memory store. */
@RunWith(AndroidJUnit4::class)
class SessionClockDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val application get() = instrumentation.targetContext.applicationContext as Application
    private val settings = object : SettingsStore {
        override val flow = MutableStateFlow(Settings(Exam.SAT, Language.EN))
        override suspend fun exam(value: Exam) { flow.value = flow.value.copy(exam = value) }
        override suspend fun language(value: Language) { flow.value = flow.value.copy(language = value) }
    }
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun item(id: String) = Exercise(id = id, exam = Exam.SAT, skillId = "sat_information", split = ContentSplit.PRACTICE, familyId = id,
        type = ExerciseType.SHORT_ANSWER, prompt = "Name the tree.", acceptedAnswers = listOf("birch"), author = "Device test fixture")

    private suspend fun launch(db: StudyDatabase): StudyViewModel {
        lateinit var vm: StudyViewModel
        main { vm = StudyViewModel(application, db, settings) }
        ready(vm)
        return vm
    }
    private suspend fun ready(vm: StudyViewModel) {
        withTimeout(60_000) { vm.state.first { !it.loading && it.pendingWrites == 0 } }
        assertNull(vm.state.value.error)
    }
    private suspend fun stop(vm: StudyViewModel) = withContext(NonCancellable + Dispatchers.Default) {
        withTimeout(15_000) { vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
    }
    private suspend fun stored(db: StudyDatabase): StudySession =
        storageJson.decodeFromString(db.dao().records().single { it.kind == "session" }.payload)

    private fun round(test: suspend (StudyDatabase) -> Unit): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(application, StudyDatabase::class.java).build()
        try {
            val session = StudySession(id = "clock", exam = Exam.SAT, mode = ContentSplit.PRACTICE, exercises = listOf(item("one"), item("two")), lessonSeen = true)
            db.dao().put(StoredRecord("session:SAT", "session", "SAT", storageJson.encodeToString(session)))
            test(db)
        } finally { db.close() }
    }

    @Test fun aRunningClockIsWrittenEveryFiveSecondsAndCompletelyWhenTheAppStops() = round { db ->
        val vm = launch(db)
        val written = mutableListOf<Int>()
        repeat(12) {
            main { vm.tick("clock:0", "") }
            ready(vm)
            written += stored(db).activeSeconds
        }
        assertEquals(12, vm.state.value.session!!.activeSeconds)
        assertEquals(listOf(1, 6, 11), written.distinct())
        main { vm.saveClock() }
        ready(vm)
        assertEquals(12, stored(db).activeSeconds)
        stop(vm)
        val restarted = launch(db)
        assertEquals(12, restarted.state.value.session!!.activeSeconds)
        assertEquals(12, restarted.state.value.drafts.values.single().elapsedSeconds)
        stop(restarted)
    }

    @Test fun textIsWrittenAtOnceAndTheSecondsTravelWithEveryChange() = round { db ->
        val vm = launch(db)
        main { repeat(3) { vm.tick("clock:0", "") }; vm.draft("birch", "clock:0") }
        ready(vm)
        assertEquals("birch" to 3, stored(db).run { draft to activeSeconds })
        main {
            repeat(3) { vm.tick("clock:0", "birch") }
            vm.saveClock()
            vm.draft("birch tree", "clock:0")
            // Nothing is waiting any more, so an old clock cannot come back over the newer text.
            vm.saveClock()
        }
        ready(vm)
        assertEquals("birch tree" to 6, stored(db).run { draft to activeSeconds })
        main { repeat(2) { vm.tick("clock:0", "birch tree") }; vm.draft("birch", "clock:0"); vm.tick("clock:0", "birch"); vm.submit(expectedStep = "clock:0") }
        ready(vm)
        assertEquals(9, vm.state.value.attempts.single().elapsedSeconds)
        main { vm.saveClock(); vm.next(); vm.saveClock() }
        ready(vm)
        assertEquals(1 to 0, stored(db).run { index to activeSeconds })
        stop(vm)
    }

    @Test fun aNoteEditedAfterTheResultChangesOnlyTheNoteOfTheSubmittedDraft() = round { db ->
        val vm = launch(db)
        main { vm.draft("oak", "clock:0"); vm.sessionNote("Before", "clock:0"); vm.submit(expectedStep = "clock:0") }
        ready(vm)
        val submitted = vm.state.value.drafts.values.single()
        val attempt = vm.state.value.attempts.single()
        main { vm.sessionNote("After: it says birch", "clock:0"); vm.next(); vm.sessionNote("Too late", "clock:0") }
        ready(vm)
        stop(vm)
        val restarted = launch(db)
        assertEquals(submitted.copy(note = "After: it says birch"), restarted.state.value.drafts.values.single { it.submitted })
        assertEquals(attempt, restarted.state.value.attempts.single())
        stop(restarted)
    }

    @Test fun aRemovedDraftStaysHiddenAfterARestartUntilItIsOpened() = round { db ->
        val vm = launch(db)
        main { vm.draft("half an answer", "clock:0"); assertTrue(vm.dismissDraft()) }
        ready(vm)
        stop(vm)
        val restarted = launch(db)
        val hidden = restarted.state.value.drafts.values.single()
        assertNotNull(hidden.dismissedAt)
        assertEquals("half an answer", hidden.text)
        assertFalse(hidden.submitted)
        assertTrue(restarted.state.value.attempts.isEmpty())
        main { assertTrue(restarted.resumeDraft(hidden.key)) }
        ready(restarted)
        assertEquals("half an answer", restarted.state.value.session!!.draft)
        assertNull(restarted.state.value.drafts.getValue(hidden.key).dismissedAt)
        stop(restarted)
    }
}
