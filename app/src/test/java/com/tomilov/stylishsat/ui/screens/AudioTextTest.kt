package com.tomilov.stylishsat.ui.screens

import com.tomilov.stylishsat.StudyDraft
import com.tomilov.stylishsat.StudyHistory
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.ai.DownloadProblem
import com.tomilov.stylishsat.ai.DownloadState
import com.tomilov.stylishsat.ai.ModelCatalog
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.PlaybackProblem
import com.tomilov.stylishsat.speech.Recording
import com.tomilov.stylishsat.speech.RecordingProblem
import com.tomilov.stylishsat.speech.SpeakingCue
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AudioTextTest {
    private fun bothLanguages(name: String, text: (Language) -> String) {
        assertTrue(name, text(Language.EN).isNotBlank() && !text(Language.EN).contains(Regex("[а-яё]")))
        assertTrue(name, text(Language.RU).contains(Regex("[а-яё]{3,}")))
    }

    @Test fun everyRecordingAndPlaybackMessageHasBothLanguages() {
        val take = Recording(File("take.wav"), 90_000, 1)
        RecordingProblem.entries.forEach { bothLanguages(it.name) { l -> recordingText(it, take, l) } }
        SpeakingCue.entries.forEach { bothLanguages(it.name) { l -> cueText(it, l) } }
        PlaybackProblem.entries.forEach { bothLanguages(it.name) { l -> playbackText(it, l) } }
        assertTrue(recordingText(RecordingProblem.STORAGE, take, Language.EN).endsWith("Saved: 1:30."))
        assertTrue(recordingText(RecordingProblem.MICROPHONE, null, Language.RU).endsWith("Ничего не сохранилось."))
    }

    @Test fun everyDownloadFailureHasBothLanguagesAndNoTechnicalText() {
        DownloadProblem.entries.forEach { problem ->
            val failure = DownloadState.Failed("gemma", "java.net.UnknownHostException: host", problem, 2_844_583_168, 1_100_000_000)
            for (kept in listOf(false, true)) {
                bothLanguages(problem.name) { downloadText(failure, kept, it) }
                assertFalse(downloadText(failure, kept, Language.EN).contains("java."))
            }
        }
        assertEquals("Not enough space: 2.8 GB needed, 1.1 GB free.",
            downloadText(DownloadState.Failed("gemma", "", DownloadProblem.STORAGE, 2_844_583_168, 1_100_000_000), true, Language.EN))
    }

    @Test fun sizesFollowTheLanguage() {
        assertEquals("2.6 GB", sizeText(ModelCatalog.gemma.sizeBytes, Language.EN))
        assertEquals("2,6 ГБ", sizeText(ModelCatalog.gemma.sizeBytes, Language.RU))
        assertEquals("148 МБ", sizeText(ModelCatalog.whisper.sizeBytes, Language.RU))
    }

    @Test fun deletingATakeKnowsWhatStillRefersToIt() {
        val attempt = Attempt("a", "talk", 1, Exam.IELTS, "speaking", "", null, 1, recordingPath = "/r/chosen.wav", recordingPaths = listOf("/r/first.wav", "/r/chosen.wav"))
        fun draft(path: String, submitted: Boolean) = StudyDraft(Exam.IELTS, "talk", 1, "", workId = path, recordingPath = path, submitted = submitted)
        val state = StudyUiState(history = StudyHistory(attempts = listOf(attempt)),
            drafts = listOf(draft("/r/open.wav", false), draft("/r/old.wav", true)).associateBy { it.key })
        assertEquals(TakeUse.SAVED_ANSWER, state.takeUse("/r/chosen.wav"))
        assertEquals(TakeUse.SAVED_ANSWER, state.takeUse("/r/first.wav"))
        assertEquals(TakeUse.UNFINISHED_ANSWER, state.takeUse("/r/open.wav"))
        assertEquals(TakeUse.NONE, state.takeUse("/r/old.wav"))
        assertEquals(TakeUse.NONE, state.takeUse("/r/unknown.wav"))
    }
}
