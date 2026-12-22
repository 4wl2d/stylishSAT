package com.tomilov.stylishsat.data

import com.tomilov.stylishsat.data.ImportException.Reason
import com.tomilov.stylishsat.domain.*
import java.io.FileNotFoundException
import org.junit.Assert.*
import org.junit.Test

class ContentImportTest {
    private val skill = Skill("math", Exam.SAT, LocalizedText("Skill", "Навык"), "Math")
    private val question = Exercise(id = "q", exam = Exam.SAT, skillId = "math", split = ContentSplit.PRACTICE, familyId = "family",
        type = ExerciseType.NUMERIC, prompt = "1 + 1?", acceptedAnswers = listOf("2"), author = "Test")
    private val pack = ContentPack(id = "exams", version = 1, title = LocalizedText("Test", "Тест"), skills = listOf(skill),
        lessons = emptyList(), exercises = listOf(question))

    private fun refused(block: () -> Unit) = assertThrows(ImportException::class.java, block).reason

    @Test fun aFileThatCannotBeUsedSaysWhatIsWrongWithIt() {
        val raw = ContentPackCodec.encode(pack)
        assertEquals(pack, ImportCheck.decode(raw))
        listOf("", "PK\u0003\u0004", "[]", "\"text\"", "{}", """{"schemaVersion":3}""", """{"name":"another app","exercises":[]}""").forEach {
            assertEquals(it, Reason.NOT_A_PACKAGE, refused { ImportCheck.decode(it) })
        }
        assertEquals(Reason.NEWER_FORMAT, refused { ImportCheck.decode("""{"schemaVersion":99,"exercises":[],"later":true}""") })
        assertEquals(Reason.INVALID_CONTENT, refused { ImportCheck.decode(raw.replace("\"acceptedAnswers\"", "\"answers\"")) })
        assertEquals(Reason.INVALID_CONTENT, refused { ImportCheck.decode(raw.replace("1 + 1?", " ")) })
        assertEquals(Reason.TOO_LARGE, refused { ImportCheck.size(ImportCheck.MAX_BYTES + 1) })
    }

    @Test fun mediaMustAlreadyBeInTheApp() {
        ImportCheck.media("audio/clip.wav") {}
        assertEquals(Reason.MISSING_MEDIA, refused { ImportCheck.media("audio/../clip.wav") {} })
        assertEquals(Reason.MISSING_MEDIA, refused { ImportCheck.media("audio/none.wav") { throw FileNotFoundException("audio/none.wav") } })
    }

    @Test fun anUpdateKeepsPublishedItemsAndEverythingAnsweredBefore() {
        val next = pack.copy(version = 2)
        ImportCheck.compatible(next, listOf(pack))
        ImportCheck.compatible(next.copy(exercises = listOf(question.copy(version = 2, prompt = "2 + 0?"))), listOf(pack))
        assertEquals(Reason.WRONG_PACKAGE, refused { ImportCheck.compatible(next.copy(id = "other"), listOf(pack)) })
        assertEquals(Reason.NOT_NEWER, refused { ImportCheck.compatible(pack, listOf(pack)) })
        assertEquals(Reason.CHANGED_ITEM, refused { ImportCheck.compatible(next.copy(exercises = listOf(question.copy(prompt = "3 + 1?"))), listOf(pack)) })
        assertEquals(Reason.CHANGED_ITEM, refused { ImportCheck.compatible(next.copy(skills = listOf(skill.copy(exam = Exam.IELTS))), listOf(pack)) })
        assertEquals(Reason.CHANGED_ITEM, refused {
            ImportCheck.compatible(next.copy(exercises = listOf(question.copy(version = 2, split = ContentSplit.ASSESSMENT))), listOf(pack))
        })
    }
}
