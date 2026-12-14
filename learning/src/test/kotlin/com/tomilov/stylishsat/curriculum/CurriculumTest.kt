package com.tomilov.stylishsat.curriculum

import com.tomilov.stylishsat.domain.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

internal object Books {
    private val assets = File("app/src/main/assets")
    fun bytes(path: String) = File(assets, path).readBytes()
    val curriculum by lazy { Curriculum.load(::bytes) }
    val roam get() = curriculum.book
    val exams by lazy { ContentPackCodec.decode(bytes("content/seed-v1.json").decodeToString()) }
}

internal fun Exercise.attempt(
    index: Int, day: Long = 100, correct: Boolean? = if (StudyPlanner.openResponse(this)) null else true,
    hints: Int = 0, skip: Boolean = false,
) = Attempt(
    "try-$index", id, version, exam, skillId,
    if (skip) "" else acceptedAnswers.firstOrNull() ?: "I can say it in my own words.",
    if (skip) null else correct, day * 86_400_000 + index, localDateEpochDay = day, difficulty = difficulty,
    hintsUsed = hints, split = split, familyId = familyId, sourceId = sourceId, workId = "session:$index",
    errorType = if (skip) "SKIPPED" else if (correct == false) "KEY_MISMATCH" else null,
)

class CurriculumTest {
    @Test fun everySceneIsBilingualAndEveryKeyWorksWithTheActualChecker() {
        val book = Books.roam
        val pack = book.pack
        assertEquals(36, book.scenes.size)
        assertEquals(360, pack.exercises.size)
        assertEquals(36, pack.lessons.size)
        assertEquals(36, pack.exercises.count { it.audioAssetPath != null })
        assertEquals(72, pack.exercises.count(StudyPlanner::openResponse))
        assertTrue(pack.exercises.all { it.exam == LearningMode.FREE_ROAM && it.split == ContentSplit.PRACTICE })
        assertTrue(pack.exercises.none { it.id in Books.exams.exercises.map(Exercise::id) })
        assertEquals(360, pack.exercises.map { it.sourceId }.distinct().size)
        for (scene in book.scenes) {
            assertEquals(RoamKind.entries.toSet(), scene.tasks.keys)
            val texts = listOf(scene.title, scene.goal, scene.lesson.body, scene.lesson.workedExample)
            assertTrue(texts.all { it.en.isNotBlank() && it.ru.isNotBlank() && it.en != it.ru })
            for ((kind, item) in scene.tasks) {
                assertEquals(scene.skillId, item.skillId)
                assertTrue((item.hints + item.explanation + item.criteria).all { it.en.isNotBlank() && it.ru.isNotBlank() })
                assertEquals(AnswerStatus.INVALID, AnswerChecker.check(item, "  ").status)
                if (kind.open) {
                    assertEquals(2, item.criteria.size)
                    assertTrue(item.acceptedAnswers.isEmpty())
                    assertNotNull(item.sampleAnswer)
                    assertNull(AnswerChecker.check(item, item.sampleAnswer!!).correct)
                    if (kind == RoamKind.WRITE) assertEquals(2, item.taskChecklist.size)
                } else {
                    assertTrue(item.acceptedAnswers.isNotEmpty())
                    for (key in item.acceptedAnswers) assertEquals(item.id, true, AnswerChecker.check(item, "  ${key.uppercase()}  ").correct)
                    for (option in item.options - item.acceptedAnswers.toSet()) assertEquals(item.id, false, AnswerChecker.check(item, option).correct)
                    assertEquals(item.id, false, AnswerChecker.check(item, "unrelated guess").correct)
                }
                if (kind == RoamKind.LISTEN) {
                    assertEquals(item.transcript, item.transcriptSegments.single().text)
                    assertNull(item.passage)
                    assertTrue(item.audioAssetPath!!.endsWith("/${scene.id}.ogg"))
                }
            }
        }
        assertEquals(pack, ContentPackCodec.decode(ContentPackCodec.encode(pack)))
    }

    @Test fun allLessonChecksAreBoundToExactLessonsAndOutsideTheGradedBank() {
        val supplement = Books.curriculum
        val exams = Books.exams
        val checks = exams.lessons.map { lesson ->
            assertNull(supplement.checkFor(lesson.copy(body = LocalizedText("Replaced", "Другой текст"))))
            requireNotNull(supplement.checkFor(lesson))
        }
        assertEquals(48, checks.size)
        checks.forEach { check ->
            assertTrue(check.correct in check.choices.indices)
            assertEquals(3, check.choices.map { it.feedback }.distinct().size)
            assertTrue(check.choices.all { it.feedback.en.isNotBlank() && it.feedback.ru.isNotBlank() })
            assertFalse(exams.exercises.any { it.prompt == check.prompt })
        }
    }

    @Test fun changingACheckStoryOrVoiceNoteBreaksTheMatchingHash() {
        for (path in listOf("lesson_checks/sat-v1.json", "roam/v1/market.json", "audio/roam/v1/harbour-say-hello.ogg")) {
            assertThrows(IllegalArgumentException::class.java) {
                Curriculum.load { requested -> Books.bytes(requested).let { if (requested == path) it + 0.toByte() else it } }
            }
        }
    }

    @Test fun freeRoamCannotOfferAPaperOrExamDatePlan() {
        val mode = LearningMode.FREE_ROAM
        val book = Books.roam.pack
        assertEquals(5, ExamProfile(mode).dailyMinutes)
        assertFalse(StudyPlanner.diagnosticComplete(book, mode, emptyList()))
        assertTrue(StudyPlanner.diagnostic(book, mode).isEmpty())
        assertTrue(StudyPlanner.assessment(book, mode, emptyList()).isEmpty())
        assertNull(CourseRoutes.result(mode, "1350"))
        assertThrows(IllegalArgumentException::class.java) { StudyPlanner.course(book, mode, emptyList(), emptyList(), 10) }
        assertThrows(IllegalArgumentException::class.java) { StudyPlanner.intensive(book, mode, emptyList(), 10, 4) }
        assertNull(ExamPractice.short(book, LearningJournal.from(book, mode, emptyList()), 10))
    }
}
