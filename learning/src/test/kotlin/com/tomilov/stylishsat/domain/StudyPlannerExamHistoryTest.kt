package com.tomilov.stylishsat.domain

import org.junit.Assert.*
import org.junit.Test

class StudyPlannerExamHistoryTest {
    private fun pack(exam: Exam, present: Boolean): ContentPack = ContentPack(
        id = "exam-history", version = 2, title = LocalizedText("History", "История"),
        skills = listOf(Skill("shared-id", exam, LocalizedText("Skill", "Навык"), "Section")),
        lessons = emptyList(), exercises = if (present) listOf(Exercise(
            id = "question", version = 2, exam = exam, skillId = "shared-id",
            split = ContentSplit.PRACTICE, familyId = "family", sourceId = "source",
            type = ExerciseType.NUMERIC, prompt = "1 + 1?", acceptedAnswers = listOf("2"), author = "Test",
        )) else emptyList(),
    )

    private fun attempt(exam: Exam, id: String = "old", at: Long = 1) = Attempt(
        id, "question", 1, exam, "shared-id", "2", true, at,
        elapsedSeconds = 15, expectedSeconds = 60, familyId = "family", sourceId = "source",
    )

    @Test fun foreignExamNeverEarnsProgressEvenWhenExerciseWasRemoved() {
        Exam.entries.forEach { current ->
            for (foreign in Exam.entries - current) for (present in listOf(false, true)) {
                assertEquals(listOf(SkillState("shared-id")),
                    StudyPlanner.statesFromAttempts(pack(current, present), listOf(attempt(foreign))))
            }
        }
    }

    @Test fun rejectedForeignHistoryCannotMakeTheFirstValidAttemptARepeat() {
        Exam.entries.forEach { current ->
            for (foreign in Exam.entries - current) for (present in listOf(false, true)) {
                val pack = pack(current, present)
                val valid = attempt(current, "valid", 2)
                val expected = StudyPlanner.statesFromAttempts(pack, listOf(valid))
                assertEquals(1, expected.single().independentCount)
                assertEquals(expected, StudyPlanner.statesFromAttempts(pack, listOf(valid, attempt(foreign))))
                assertEquals(expected, StudyPlanner.statesFromAttempts(pack, listOf(attempt(foreign, valid.id), valid)))
                if (present) assertFalse(StudyPlanner.isFamiliar(pack.exercises.single(), pack, listOf(attempt(foreign))))
            }
        }
    }
}
