package com.tomilov.stylishsat.data

import android.app.Application
import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.BackupStatus
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.curriculum.RoamFocus
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicLong

/** Isolated Room stores and a deterministic clock. Nothing is cleared from the installed app. */
@RunWith(AndroidJUnit4::class)
class FreeRoamDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as Application
    private val roam = LearningMode.FREE_ROAM

    private class StudyClock : Clock() {
        private val counter = AtomicLong(Instant.parse("2026-12-01T12:00:00Z").toEpochMilli())
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
        override fun instant(): Instant = Instant.ofEpochMilli(counter.incrementAndGet())
    }

    private class Preferences : SettingsStore {
        override val flow = MutableStateFlow(Settings(LearningMode.FREE_ROAM, Language.EN))
        override suspend fun exam(value: Exam) { flow.value = flow.value.copy(exam = value) }
        override suspend fun language(value: Language) { flow.value = flow.value.copy(language = value) }
        override suspend fun onboarded(value: Boolean) { flow.value = flow.value.copy(onboarded = value) }
    }

    private inner class Device {
        val preferences = Preferences()
        val clock = StudyClock()
        val db = Room.inMemoryDatabaseBuilder(app, StudyDatabase::class.java).build()
        lateinit var vm: StudyViewModel
        val state get() = vm.state.value
        val session get() = requireNotNull(state.session)
        suspend fun restart(day: Int = 0) {
            if (::vm.isInitialized) vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
            val now = Clock.offset(clock, java.time.Duration.ofDays(day.toLong()))
            instrumentation.runOnMainSync { vm = StudyViewModel(app, db, preferences, now) }
            ready()
        }
        suspend fun ready() {
            // An export leaves the write queue after its snapshot, so its own status tells when it ends.
            withTimeout(60_000) { vm.backups.backup.first { it !is BackupStatus.Working } }
            withTimeout(30_000) { vm.state.first { !it.loading && it.pendingWrites == 0 } }
            assertNull(state.error)
        }
        suspend fun edit(action: StudyViewModel.() -> Unit) {
            instrumentation.runOnMainSync { vm.action() }
            ready()
        }
        suspend fun close() = withContext(NonCancellable) {
            if (::vm.isInitialized) vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
            db.close()
        }
    }

    @Test fun onboardingAndAllThreeUnfinishedSessionsSurviveRestartWithIndependentProfiles(): Unit = runBlocking {
        val f = Device()
        try {
            f.restart()
            f.edit {
                finishOnboarding(10)
                startRoam()
                makePlan(2)
                assertNull(sittings.startExam(PaperKind.SAT))
                assertNull(sittings.startSection("ielts_reading", "source", false))
            }
            assertTrue(f.state.settings.onboarded)
            assertEquals(10, f.state.profile.dailyMinutes)
            assertNull(f.state.plan)
            assertFalse(f.session.lessonSeen)
            assertTrue(f.session.exercises.all { it.exam == roam })
            val first = f.session.exercise!!
            f.edit {
                lessonSeen()
                draft(first.options.first { it !in first.acceptedAnswers })
                submit()
                tryFresh(f.session.stepKey)
            }
            assertEquals(5, f.session.stepCount)
            assertNotEquals(first.id, f.session.exercise!!.id)
            assertTrue(f.session.lessonSeen)
            f.edit {
                draft(f.session.exercise!!.acceptedAnswers.first())
                submit()
                next()
                draft("before rotation")
                tick()
                selectExam(Exam.SAT)
                startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true)
                draft("SAT draft")
                selectExam(Exam.IELTS)
                startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true)
                draft("IELTS draft")
            }
            val saved = f.state.sessions
            assertEquals(3, saved.size)
            assertEquals(4, saved.getValue(Exam.SAT).stepCount)
            assertEquals(1, saved.getValue(Exam.IELTS).stepCount)
            assertEquals("before rotation", saved.getValue(roam).draft)
            f.restart()
            assertEquals(saved, f.state.sessions)
            for (mode in LearningMode.exams) {
                f.edit { selectExam(mode) }
                assertEquals("$mode draft", f.session.draft)
                assertFalse(f.state.profile.diagnosticCompleted)
                assertTrue(f.state.examAttempts.isEmpty())
                assertTrue(f.state.journal!!.explored.isEmpty())
                assertTrue(f.state.skillStates.all { it.attemptsCount == 0 })
            }
            f.edit { selectExam(roam) }
            assertTrue(f.state.journal!!.recovered.contains(first.skillId))
            assertEquals(10, f.state.profile.dailyMinutes)
            assertEquals(2, f.state.examAttempts.size)
            assertNull(f.session.timeLimitSeconds)
            assertEquals("before rotation", f.session.draft)
            assertEquals(1, f.session.activeSeconds)
            val step = f.session.stepKey
            f.edit {
                applyTranscript("newer input", step)
                draft("late old callback", step, expectedRevision = 0)
            }
            assertEquals("newer input", f.session.draft)
            f.edit {
                draft(f.session.exercise!!.acceptedAnswers.first())
                submit()
                finishForNow()
                saveFeedback("Human comment", "TEST")
            }
            assertEquals(setOf(first.skillId), f.state.journal!!.earned)
            assertTrue(f.state.plans.isEmpty())
            f.restart(day = 1)
            f.edit { startRoam() }
            assertEquals(PracticeReason.DUE, f.session.reason)
            assertTrue(f.session.lessonSeen)
            assertTrue(f.session.exercises.none { ex -> f.state.examAttempts.any { it.exerciseId == ex.id } })
            f.edit { draft(f.session.exercise!!.acceptedAnswers.first()); submit() }
            assertTrue(f.state.journal!!.retained.contains(first.skillId))
            assertEquals(saved[Exam.SAT], f.state.sessions[Exam.SAT])
            assertEquals(saved[Exam.IELTS], f.state.sessions[Exam.IELTS])
        } finally { f.close() }
    }

    @Test fun spokenOrTypedWorkNeverChangesTheAnswerKeyOrSchedulesAScore(): Unit = runBlocking {
        val f = Device()
        val folder = File(app.noBackupFilesDir, "recordings").apply { mkdirs() }
        val fixture = File.createTempFile("speaking-fixture-", ".wav", folder)
        try {
            f.restart()
            f.edit { startRoam(focus = RoamFocus.SPEAKING); lessonSeen() }
            val item = f.session.exercise!!
            assertEquals(ExerciseType.SPEAKING, item.type)
            val pcm = ByteArray(32_000) { (it % 32).toByte() }
            fixture.writeBytes(com.tomilov.stylishsat.speech.WaveAudio.header(pcm.size) + pcm)
            val take = fixture.absolutePath
            f.edit { attachRecording(take); submit() }
            f.edit { next() }
            val spoken = f.state.examAttempts.single()
            assertEquals(take, spoken.recordingPath)
            assertNull(spoken.correct)
            assertEquals(1, f.state.journal!!.expressed.size)
            f.edit { startRoam(focus = RoamFocus.WRITING); lessonSeen(); draft("A short original reply."); submit() }
            val answer = f.state.examAttempts.last()
            f.edit {
                saveFeedback("Pretend this is perfect.")
                val thread = requireNotNull(review.beginRevision(answer.id))
                review.startNextVersion(thread)
                review.revisionDraft(thread, 2, "A revised, shorter")
                assertTrue(review.saveVersion(thread, 2, "A revised, shorter reply."))
                review.revisionDraft(thread, 2, "stale autosave")
            }
            f.restart()
            assertTrue(f.state.examAttempts.all { it.correct == null })
            assertEquals(2, f.state.revisions.size)
            assertEquals("A revised, shorter reply.", f.state.revisions.values.single { it.number == 2 }.text)
            assertEquals(2, f.state.journal!!.expressed.size)
            assertTrue(f.state.skillStates.all { it.independentCount == 0 && it.nextReviewEpochDay == null })
            assertTrue(f.state.feedback.single().trainingOnly)
            val reopened = f.vm.findExercise(roam, item.id, item.version)
            assertEquals(item, reopened)
            assertTrue(reopened!!.acceptedAnswers.isEmpty())
        } finally { fixture.delete(); f.close() }
    }

    @Test fun encryptedBackupKeepsExactRoamWorkRejectsDamageAndIsIdempotent(): Unit = runBlocking {
        val original = Device()
        val target = Device()
        val file = File.createTempFile("roam-export-", ".stylishsat", app.cacheDir)
        val uri = Uri.fromFile(file)
        val secret = "test-only passphrase".toCharArray()
        try {
            original.restart()
            original.edit {
                finishOnboarding(5)
                startRoam()
                lessonSeen()
                draft(original.session.exercise!!.acceptedAnswers.first())
                submit()
                next()
                draft("local-only response")
                backups.exportBackup(uri, secret.copyOf())
            }
            assertTrue(original.vm.backups.backup.value is BackupStatus.Exported)
            assertFalse(file.readBytes().decodeToString().contains("local-only response"))
            val contents = file.readBytes()
            target.restart()
            target.edit { selectExam(Exam.SAT); startSession(ContentSplit.DIAGNOSTIC); draft("untouched") }
            val local = target.db.dao().records()
            target.edit { backups.restoreBackup(uri, "wrong secret".toCharArray()) }
            assertTrue(target.vm.backups.backup.value is BackupStatus.Failed)
            assertEquals(local, target.db.dao().records())
            file.writeBytes(contents.copyOf(contents.size - 1))
            target.edit { backups.restoreBackup(uri, secret.copyOf()) }
            assertTrue(target.vm.backups.backup.value is BackupStatus.Failed)
            assertEquals(local, target.db.dao().records())
            file.writeBytes(contents)
            target.edit { backups.restoreBackup(uri, secret.copyOf()) }
            assertTrue(target.vm.backups.backup.value is BackupStatus.Restored)
            assertEquals("untouched", target.session.draft)
            target.edit { selectExam(roam) }
            assertEquals(original.session, target.session)
            assertEquals(original.state.examAttempts, target.state.examAttempts)
            target.edit { draft("new work"); backups.restoreBackup(uri, secret.copyOf()) }
            target.restart()
            assertEquals("new work", target.session.draft)
            assertEquals(1, target.state.examAttempts.size)
            assertEquals("untouched", target.state.sessions[Exam.SAT]?.draft)
            assertNull(target.state.plan)
        } finally {
            secret.fill('\u0000')
            file.delete()
            original.close()
            target.close()
        }
    }

    @Test fun importCannotReplaceIndependentBookAndItsPastAttempts(): Unit = runBlocking {
        val f = Device()
        try {
            f.restart()
            f.edit { startRoam(); lessonSeen(); draft("an answer"); submit() }
            val pack = f.state.pack!!
            val exams = f.vm.contentRepository.activePack()
            val candidate = pack.copy(id = exams.id, version = exams.version + 1)
            val before = f.db.dao().records()
            val failure = runCatching { f.vm.contentRepository.importPack(ContentPackCodec.encode(candidate)) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertEquals(before, f.db.dao().records())
            assertEquals(exams, f.vm.contentRepository.activePack())
            f.restart()
            assertEquals(pack, f.state.pack)
            assertEquals(1, f.state.examAttempts.size)
        } finally { f.close() }
    }

    @Test fun shortIeltsRoundsReachAllSkillsAndAnIntensiveHonoursCompletedPlacement(): Unit = runBlocking {
        val f = Device()
        try {
            f.restart()
            f.edit { selectExam(Exam.IELTS) }
            val expected = StudyPlanner.diagnostic(f.state.pack!!, Exam.IELTS)
            assertEquals(4, expected.size)
            for (item in expected) {
                f.edit { startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true) }
                assertEquals(item, f.session.exercises.single())
                f.edit { draft(item.acceptedAnswers.firstOrNull() ?: "My own original response."); submit(); next() }
                f.restart()
            }
            assertTrue(f.state.profile.diagnosticCompleted)
            assertEquals(4, f.state.examAttempts.size)
            f.edit { makePlan(2) }
            val blocks = f.state.plan!!.blocks
            assertEquals(120, blocks.sumOf { it.minutes })
            assertTrue(blocks.first { it.type == PlanBlockType.DIAGNOSTIC }.completed)
            assertEquals(PlanBlockType.LESSON_PRACTICE, blocks.first { !it.completed }.type)
            f.edit { startShortPractice() }
            assertTrue(f.session.exercises.all { it.skillId in f.state.priorities.orEmpty() })
        } finally { f.close() }
    }

    @Test fun aQueuedFollowUpKeepsItsOriginalVersionAcrossImportAndRestart(): Unit = runBlocking {
        val f = Device()
        try {
            f.restart()
            f.edit { selectExam(Exam.SAT); startShortPractice() }
            val source = f.session.exercise!!
            f.edit {
                draft("not the key")
                if (source.type == ExerciseType.NUMERIC) draft("-900001")
                submit()
                val missed = f.state.examAttempts.single()
                assertEquals(false, missed.correct)
                assertTrue(review.queueFollowUp(missed.id, source))
                assertTrue(finishForNow())
            }
            val queued = f.state.notebook.values.single()
            val old = f.state.pack!!
            val item = old.exercises.single { it.id == queued.queuedExerciseId }
            val replacement = item.copy(version = item.version + 1, prompt = "Different question")
            val updated = old.copy(version = old.version + 1, exercises = old.exercises.map { if (it == item) replacement else it })
            f.vm.contentRepository.importPack(ContentPackCodec.encode(updated))
            f.restart()
            assertEquals(replacement, f.state.pack!!.exercises.single { it.id == item.id })
            assertTrue(withContext(Dispatchers.Main) { f.vm.startFollowUps() })
            f.ready()
            assertEquals(item, f.session.exercise)
            assertEquals(ContentSplit.PRACTICE, f.session.mode)
        } finally { f.close() }
    }

    @Test fun firstEditOfAnInlinePaperDoesNotLoseItsQuestionSnapshotsOnRestart(): Unit = runBlocking {
        val f = Device()
        try {
            f.restart()
            f.edit { selectExam(Exam.SAT) }
            val question = f.state.pack!!.exercises.first { it.exam == Exam.SAT }
            val part = PaperPart("RW1", "First module", listOf(question), oneAtATime = true)
            val old = PaperRun("early-paper", Exam.SAT, PaperKind.SAT, true, listOf(part), startedAt = 10L)
            f.db.dao().put(StoredRecord("paper:${old.id}", "paper", "SAT", storageJson.encodeToString(old)))
            f.restart()
            assertEquals(old, f.state.paper)
            f.edit { sittings.paperAnswer(old.id, question.versionKey, "saved response") }
            f.restart()
            assertEquals(listOf(part), f.state.paper!!.parts)
            assertEquals("saved response", f.state.paper!!.answers[question.versionKey])
        } finally { f.close() }
    }

    @Test fun anUnsubmittedPaperCannotBePractisedWithFeedbackElsewhereInTheSameMode(): Unit = runBlocking {
        val f = Device()
        try {
            f.restart()
            f.edit { selectExam(Exam.IELTS); sittings.startExam(PaperKind.IELTS_WRITING) }
            val paper = requireNotNull(f.state.paper)
            val reserved = paper.exercises
            f.edit { startSession(ContentSplit.ASSESSMENT) }
            val timed = f.state.session?.exercises.orEmpty()
            assertTrue(timed.none { item -> reserved.any {
                it.id == item.id || it.sourceId == item.sourceId || it.familyId == item.familyId
            } })
            f.edit { selectExam(roam); startRoam() }
            assertTrue(f.session.exam == roam)
            assertEquals(paper, f.state.papers[paper.id])
        } finally { f.close() }
    }

    @Test fun emptyRecordingMustNotCountAsProduction(): Unit = runBlocking {
        val f = Device()
        val folder = File(app.noBackupFilesDir, "recordings").apply { mkdirs() }
        val empty = File.createTempFile("speaking-empty-", ".wav", folder)
        try {
            empty.writeBytes(com.tomilov.stylishsat.speech.WaveAudio.header(0))
            f.restart()
            f.edit { startRoam(focus = RoamFocus.SPEAKING); lessonSeen(); attachRecording(empty.absolutePath) }
            instrumentation.runOnMainSync { f.vm.submit() }
            withTimeout(10_000) { f.vm.state.first { it.pendingWrites == 0 } }
            assertTrue(f.state.examAttempts.isEmpty())
            assertTrue(f.state.journal!!.expressed.isEmpty())
            assertNotNull(f.state.error)
            empty.delete()
            instrumentation.runOnMainSync { f.vm.clearError(); f.vm.submit() }
            withTimeout(10_000) { f.vm.state.first { it.pendingWrites == 0 } }
            assertNotNull(f.state.error)
            assertTrue(f.state.examAttempts.isEmpty())
            f.edit { clearError(); draft("Typed fallback."); submit() }
            assertEquals("Typed fallback.", f.state.examAttempts.single().answer)
        } finally { empty.delete(); f.close() }
    }

    @Test fun restoringCompletedPlacementKeepsLocalGoalAndImmediatelyChangesTheNextPlan(): Unit = runBlocking {
        val source = Device()
        val target = Device()
        val file = File.createTempFile("placement", ".stylishsat", app.cacheDir)
        val uri = Uri.fromFile(file)
        val secret = "synthetic-passphrase".toCharArray()
        try {
            source.restart()
            source.edit {
                selectExam(Exam.IELTS)
                startSession(ContentSplit.DIAGNOSTIC)
                repeat(4) { submit(skip = true); next() }
                backups.exportBackup(uri, secret.copyOf())
            }
            assertTrue(source.state.profile.diagnosticCompleted)
            assertTrue(source.vm.backups.backup.value is BackupStatus.Exported)
            target.restart()
            target.edit {
                selectExam(Exam.IELTS)
                saveProfile(target.state.profile.copy(dailyMinutes = 45))
                startFocus(ExamFocus.ESSAY)
                draft("Keep the first draft")
                finishForNow()
                backups.restoreBackup(uri, secret.copyOf())
            }
            assertTrue(target.vm.backups.backup.value is BackupStatus.Restored)
            assertEquals(45, target.state.profile.dailyMinutes)
            assertTrue(target.state.profile.diagnosticCompleted)
            assertTrue(target.state.drafts.values.any { it.text == "Keep the first draft" })
            target.edit { makePlan(2) }
            assertTrue(target.state.plan!!.blocks.first { it.type == PlanBlockType.DIAGNOSTIC }.completed)
        } finally {
            file.delete()
            secret.fill('\u0000')
            source.close()
            target.close()
        }
    }

    @Test fun backupWithNewerContentCannotSilentlyLoseItsRequiredQuestionVersion(): Unit = runBlocking {
        val source = Device()
        val target = Device()
        val file = File.createTempFile("package", ".stylishsat", app.cacheDir)
        val uri = Uri.fromFile(file)
        val secret = "synthetic-passphrase".toCharArray()
        try {
            source.restart()
            val current = source.vm.contentRepository.activePack()
            val newer = current.copy(version = current.version + 1, exercises = current.exercises.map {
                if (it.id == "sat-info-d1") it.copy(version = it.version + 1, prompt = "An updated prompt.") else it
            })
            source.vm.contentRepository.importPack(ContentPackCodec.encode(newer))
            source.restart()
            source.edit {
                selectExam(Exam.SAT)
                startSession(ContentSplit.DIAGNOSTIC)
                draft("answer")
                submit()
                finishForNow()
                startShortPractice()
                backups.exportBackup(uri, secret.copyOf())
            }
            assertTrue(source.vm.backups.backup.value is BackupStatus.Exported)
            target.restart()
            val before = target.db.dao().records()
            target.edit { backups.restoreBackup(uri, secret.copyOf()) }
            assertFalse(target.vm.backups.backup.value is BackupStatus.Restored)
            assertEquals(before, target.db.dao().records())
            assertEquals(current, target.vm.contentRepository.activePack())
            target.vm.contentRepository.importPack(ContentPackCodec.encode(newer))
            target.edit { backups.restoreBackup(uri, secret.copyOf()); selectExam(Exam.SAT) }
            assertTrue(target.vm.backups.backup.value is BackupStatus.Restored)
            val attempt = target.state.examAttempts.single()
            val item = target.vm.findExercise(attempt.exam, attempt.exerciseId, attempt.exerciseVersion)
            assertEquals("An updated prompt.", item?.prompt)
        } finally {
            file.delete()
            secret.fill('\u0000')
            source.close()
            target.close()
        }
    }

    @Test fun transcriptAloneIsOnePersistentHintAndCannotBeOpenedInADiagnostic(): Unit = runBlocking {
        val f = Device()
        try {
            f.restart()
            f.edit {
                startRoam(focus = RoamFocus.LISTENING)
                lessonSeen()
                reviewGuidance(f.session.stepKey)
                reviewGuidance(f.session.stepKey)
            }
            f.restart()
            assertTrue(f.session.reviewGuidanceViewed)
            assertEquals(0, f.session.hintsUsed)
            f.edit { draft(f.session.exercise!!.acceptedAnswers.single()); submit() }
            assertEquals(1, f.state.examAttempts.single().hintsUsed)
            assertFalse(f.state.examAttempts.single().independent)
            f.edit {
                selectExam(Exam.IELTS)
                startSession(ContentSplit.DIAGNOSTIC)
                submit(skip = true)
                next()
                reviewGuidance(f.session.stepKey)
            }
            assertNotNull(f.session.exercise!!.audioAssetPath)
            assertFalse(f.session.reviewGuidanceViewed)
        } finally { f.close() }
    }
}
