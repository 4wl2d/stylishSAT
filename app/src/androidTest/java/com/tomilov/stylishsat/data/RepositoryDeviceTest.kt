package com.tomilov.stylishsat.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyDraft
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoryDeviceTest {
    private fun identityPack(): ContentPack {
        val skills = listOf(
            Skill("published", Exam.SAT, LocalizedText("Skill", "Навык"), "Math"),
            Skill("sat-other", Exam.SAT, LocalizedText("Other", "Другой"), "Math"),
            Skill("ielts", Exam.IELTS, LocalizedText("Reading", "Чтение"), "Reading"),
        )
        return ContentPack(id = "identity", version = 1, title = LocalizedText("Test", "Тест"),
            skills = skills, lessons = skills.map { Lesson("lesson-${it.id}", it.id,
                it.title, LocalizedText("Preserved rule", "Правило"), LocalizedText("Example", "Пример")) },
            exercises = skills.map { Exercise(id = "question-${it.id}", exam = it.exam, skillId = it.id,
                split = ContentSplit.PRACTICE, familyId = "family-${it.id}", type = ExerciseType.NUMERIC,
                prompt = "1 + 1?", acceptedAnswers = listOf("2"), author = "Test") })
    }

    @Test fun publishedSkillAndExerciseOwnershipCannotMoveAndRejectionPreservesAllRecords(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, StudyDatabase::class.java).build()
        val audio = java.io.File.createTempFile("import-preserved-", ".wav", context.cacheDir)
        try {
            audio.writeBytes(byteArrayOf(1, 2, 3, 4))
            val repository = ContentRepository(context, database)
            val pack = repository.importPack(ContentPackCodec.encode(identityPack()))
            val question = pack.exercises.first()
            val attempt = Attempt("saved", question.id, 1, Exam.SAT, question.skillId, "2", true, 1)
            val draft = StudyDraft(Exam.SAT, question.id, 1, "preserved", workId = "work",
                recordingPath = audio.path, recordingPaths = listOf(audio.path))
            val session = StudySession(exam = Exam.SAT, mode = ContentSplit.PRACTICE,
                exercises = listOf(question), draft = draft.text, recordingPath = audio.path,
                recordingPaths = listOf(audio.path))
            val plan = StudyPlanner.intensive(pack, Exam.SAT, emptyList(), 20_000, 2)
            listOf(
                StoredRecord("attempt:saved", "attempt", "SAT", storageJson.encodeToString(attempt)),
                StoredRecord("draft:${draft.key}", "draft", "SAT", storageJson.encodeToString(draft)),
                StoredRecord("session:SAT", "session", "SAT", storageJson.encodeToString(session)),
                StoredRecord("plan:SAT", "plan", "SAT", storageJson.encodeToString(plan)),
            ).forEach { database.dao().put(it) }
            val saved = database.dao().records().toSet()
            val packs = database.dao().packs()
            val search = repository.contextFor(question.skillId, "Preserved rule")
            val shiftedSkill = pack.copy(version = 2,
                skills = pack.skills.map { if (it.id == question.skillId) it.copy(exam = Exam.IELTS) else it },
                exercises = pack.exercises.map { if (it.id == question.id) it.copy(id = "new-ielts-question", exam = Exam.IELTS) else it })
            val shiftedExam = pack.copy(version = 2, exercises = pack.exercises.map {
                if (it.id == question.id) it.copy(version = 2, exam = Exam.IELTS, skillId = "ielts") else it })
            val shiftedExerciseSkill = pack.copy(version = 2, exercises = pack.exercises.map {
                if (it.id == question.id) it.copy(version = 2, skillId = "sat-other") else it })
            listOf(shiftedSkill to "Skill exam", shiftedExam to "Exercise exam", shiftedExerciseSkill to "Exercise exam").forEach { (candidate, message) ->
                // Validate first: rejection must come from historical identity, not malformed content.
                val raw = ContentPackCodec.encode(candidate)
                val error = runCatching { repository.importPack(raw) }.exceptionOrNull()
                assertTrue(error is IllegalArgumentException)
                assertTrue(error!!.message.orEmpty().startsWith(message))
                assertEquals(pack, repository.activePack())
                assertEquals(packs, database.dao().packs())
                assertEquals(saved, database.dao().records().toSet())
                assertEquals(search, repository.contextFor(question.skillId, "Preserved rule"))
                assertArrayEquals(byteArrayOf(1, 2, 3, 4), audio.readBytes())
            }
            // A normal item revision remains legal and preserves the very same raw records.
            val revised = pack.copy(version = 2, exercises = pack.exercises.map {
                if (it.id == question.id) it.copy(version = 2, prompt = "What is 1 + 1?") else it })
            assertEquals(revised, repository.importPack(ContentPackCodec.encode(revised)))
            assertEquals(saved, database.dao().records().toSet())
            assertTrue(repository.allExercises().contains(question))
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), audio.readBytes())
        } finally { database.close(); audio.delete() }
    }

    @Test fun ownershipChecksIncludeRetiredIdsAndEverySavedPackage(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, StudyDatabase::class.java).build()
        try {
            val repository = ContentRepository(context, database)
            val original = identityPack()
            repository.importPack(ContentPackCodec.encode(original))
            val retired = original.copy(version = 2, skills = original.skills.drop(1),
                lessons = original.lessons.drop(1), exercises = original.exercises.drop(1))
            repository.importPack(ContentPackCodec.encode(retired))
            val reassigned = original.copy(version = 3,
                skills = original.skills.map { if (it.id == "published") it.copy(exam = Exam.IELTS) else it },
                exercises = original.exercises.map { if (it.skillId == "published") it.copy(exam = Exam.IELTS, version = 2) else it })
            val raw = ContentPackCodec.encode(reassigned)
            assertTrue(runCatching { repository.importPack(raw) }.exceptionOrNull() is IllegalArgumentException)
            val movedExercise = retired.copy(version = 3, exercises = retired.exercises +
                original.exercises.first().copy(version = 2, skillId = "sat-other"))
            assertTrue(runCatching { repository.importPack(ContentPackCodec.encode(movedExercise)) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(retired, repository.activePack())
            // Simulate an already-imported bad package without rewriting either archived payload.
            database.dao().insertPack(StoredPack(reassigned.id, reassigned.version, storageJson.encodeToString(reassigned)))
            val before = database.dao().packs()
            assertTrue(runCatching { repository.importPack(ContentPackCodec.encode(reassigned.copy(version = 4))) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(before, database.dao().packs())
            assertEquals(reassigned, repository.activePack())
        } finally { database.close() }
    }

    @Test fun keywordMatchWithinTheSkillOutranksEarlierGenericLessons(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, StudyDatabase::class.java).build()
        try {
            val skill = Skill("lookup", Exam.SAT, LocalizedText("Lookup", "Поиск"), "Math")
            val pack = ContentPack(id = "lookup-test", version = 1, title = LocalizedText("Lookup", "Поиск"),
                skills = listOf(skill), lessons = (1..6).map { index ->
                    Lesson("lesson-$index", skill.id, LocalizedText("Lesson $index", "Урок $index"),
                        LocalizedText(if (index == 5) "Use arcsine for this angle." else "A generic rule.",
                            if (index == 5) "АРКСИНУС помогает найти угол." else "Общее правило."),
                        LocalizedText("Example", "Пример"))
                }, exercises = listOf(Exercise(id = "question", exam = Exam.SAT, skillId = skill.id,
                    split = ContentSplit.PRACTICE, familyId = "question", type = ExerciseType.NUMERIC,
                    prompt = "What is 1+1?", acceptedAnswers = listOf("2"), author = "test")))
            val repository = ContentRepository(context, database)
            repository.importPack(ContentPackCodec.encode(pack))
            assertEquals("lesson-5", repository.contextFor(skill.id, "Explain how arcsine works").first().id)
            assertEquals("lesson-5", repository.contextFor(skill.id, "арксинус").first().id)
            assertEquals(3, repository.contextFor(skill.id, "").size)
        } finally { database.close() }
    }
    @Test fun updatePreservesAttemptsSnapshotsAndSafeRetrieval(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, StudyDatabase::class.java).build()
        try {
            val repository = ContentRepository(context, database)
            val pack = repository.initialize()
            val question = pack.exercises.first { it.split == ContentSplit.PRACTICE }
            val session = StudySession(exam = question.exam, mode = question.split, exercises = listOf(question), draft = "preserved draft", activeSeconds = 17)
            val attempt = Attempt("test-attempt", question.id, question.version, question.exam, question.skillId, question.acceptedAnswers.firstOrNull() ?: "draft", true, 1, hintsUsed = 1)
            database.dao().put(StoredRecord("session", "session", question.exam.name, storageJson.encodeToString(session)))
            database.dao().put(StoredRecord("attempt", "attempt", question.exam.name, storageJson.encodeToString(attempt)))
            val changed = question.copy(version = question.version + 1, prompt = question.prompt + " Updated wording.")
            repository.importPack(ContentPackCodec.encode(pack.copy(version = pack.version + 1, exercises = pack.exercises.map { if (it.id == question.id) changed else it })))
            val restored = database.dao().records()
            assertEquals(attempt, storageJson.decodeFromString<Attempt>(restored.first { it.kind == "attempt" }.payload))
            assertEquals(session, storageJson.decodeFromString<StudySession>(restored.first { it.kind == "session" }.payload))
            assertTrue(repository.allExercises().contains(question))
            assertTrue(repository.allExercises().contains(changed))
            val excerpts = repository.contextFor(question.skillId, "rule правило")
            assertTrue(excerpts.isNotEmpty())
            assertTrue(excerpts.all { candidate -> pack.lessons.any { it.id == candidate.id } })
            assertEquals(pack.version + 1, repository.activePack().version)
        } finally { database.close() }
    }
    @Test fun invalidUpdateIsAtomicAndDoesNotReplaceInstalledContent(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, StudyDatabase::class.java).build()
        try {
            val repository = ContentRepository(context, database)
            val pack = repository.initialize()
            val changedWithoutVersion = pack.copy(version = pack.version + 1, exercises = pack.exercises.mapIndexed { index, exercise -> if (index == 0) exercise.copy(prompt = "Changed without item version") else exercise })
            assertTrue(runCatching { repository.importPack(ContentPackCodec.encode(changedWithoutVersion)) }.isFailure)
            assertEquals(pack, repository.activePack())
            assertEquals(1, database.dao().packs().size)
            val shifted = pack.copy(version = pack.version + 1, exercises = pack.exercises.map { exercise -> exercise.copy(version = exercise.version + 1, split = ContentSplit.PRACTICE) })
            assertTrue(runCatching { repository.importPack(ContentPackCodec.encode(shifted)) }.isFailure)
            assertEquals(pack, repository.activePack())
        } finally { database.close() }
    }

    @Test fun lessonRetrievalUsesTheActualModeEvenWithMatchingSkillNames(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, StudyDatabase::class.java).build()
        try {
            val repository = ContentRepository(context, database)
            val scene = repository.curriculum().book.scenes.first()
            val original = identityPack()
            val first = original.skills.first()
            val pack = original.copy(
                skills = original.skills.map { if (it == first) it.copy(id = scene.skillId) else it },
                lessons = original.lessons.map { if (it.skillId == first.id) it.copy(skillId = scene.skillId) else it },
                exercises = original.exercises.map { if (it.skillId == first.id) it.copy(skillId = scene.skillId) else it },
            )
            repository.importPack(ContentPackCodec.encode(pack))
            assertEquals(listOf(scene.lesson), repository.contextFor(scene.skillId, "Preserved rule", Exam.FREE_ROAM))
            val matches = repository.contextFor(scene.skillId, "Preserved rule", Exam.SAT)
            assertEquals(pack.lessons.first(), matches.first())
            assertTrue(matches.none { it == scene.lesson || it.skillId == "ielts" })
        } finally { database.close() }
    }
}
