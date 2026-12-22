package com.tomilov.stylishsat.ai

import com.tomilov.stylishsat.domain.*
import org.junit.Assert.*
import org.junit.Test

class ChatGptHandoffTest {
    private val script = "The museum shop closes at five, but the galleries stay open until six."
    private val listening = Exercise(id = "listen", exam = Exam.IELTS, skillId = "listening", split = ContentSplit.PRACTICE, familyId = "museum",
        type = ExerciseType.SHORT_ANSWER, prompt = "When do the galleries close?", acceptedAnswers = listOf("six"), author = "Test", transcript = script,
        evidence = "the galleries stay open until six")

    @Test fun onlyTheChatPreviewGetsTheWholeListeningScript() {
        val request = TutorRequestFactory.create(listening, "five", Language.EN)
        assertTrue(request.excerpts.none { it.text == script })
        assertFalse(ChatGptHandoff.preview(request).contains(script))
        assertTrue(ChatGptHandoff.preview(request, listening).endsWith("SOURCE museum/transcript:\n$script"))
    }

    @Test fun aScriptAlreadyInTheRequestIsNotRepeated() {
        val roam = listening.copy(exam = Exam.FREE_ROAM)
        val preview = ChatGptHandoff.preview(TutorRequestFactory.create(roam, "five", Language.EN), roam)
        assertEquals(1, preview.windowed(script.length).count { it == script })
        assertEquals(ChatGptHandoff.preview(TutorRequestFactory.create(listening.copy(transcript = null), "five", Language.EN)),
            ChatGptHandoff.preview(TutorRequestFactory.create(listening.copy(transcript = null), "five", Language.EN), listening.copy(transcript = null)))
    }
}
