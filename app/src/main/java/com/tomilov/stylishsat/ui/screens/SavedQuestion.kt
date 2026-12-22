package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.CancellationException

/** The exact version a saved response answered. An archived package is read in the background and may no longer hold it. */
sealed interface SavedExercise {
    data object Loading : SavedExercise
    data object Missing : SavedExercise
    data class Found(val exercise: Exercise) : SavedExercise
}

@Composable
fun rememberSavedExercise(s: StudyUiState, vm: StudyViewModel, exam: Exam, id: String, version: Int): SavedExercise {
    val local = s.pack?.exercises?.firstOrNull { it.exam == exam && it.id == id && it.version == version }?.let(SavedExercise::Found)
    val found by produceState(local ?: SavedExercise.Loading, exam, id, version) {
        if (value is SavedExercise.Found) return@produceState
        value = try { vm.findExercise(exam, id, version)?.let(SavedExercise::Found) ?: SavedExercise.Missing }
            catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { SavedExercise.Missing }
    }
    return local ?: found
}

/** Null while an archived package is still being read, and when no package on this device holds the version. */
@Composable
fun rememberExercise(s: StudyUiState, vm: StudyViewModel, exam: Exam, id: String, version: Int): Exercise? =
    (rememberSavedExercise(s, vm, exam, id, version) as? SavedExercise.Found)?.exercise

/** Everything a saved answer needs to be understood again: its source, the question, the options, both answers and the explanation. */
@Composable
fun SavedQuestion(exercise: Exercise, attempt: Attempt, l: Language) {
    val c = Study.colors
    exercise.passage?.let { passage ->
        Disclosure(l.label("Passage", "Текст"), l.words(AnswerChecker.wordCount(passage))) {
            SelectionContainer { Text(passage, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 26.sp), color = c.ink) }
        }
    }
    val clip = exercise.audioAssetPath?.let { rememberClipPlayer(it) }
    clip?.let { PracticePlayer(it, l, l.label("Replay freely; tap a transcript time to jump.", "Слушайте сколько нужно; нажмите на время в транскрипте для перехода.")) }
    exercise.chart?.let { Chart(it, l) }
    exercise.figure?.let { FigureView(it) }
    exercise.group?.let { GroupContext(it, mapOf(exercise.id to 1)) }
    SelectionContainer { Text(exercise.prompt.studyText(), style = StudyType.Question.copy(fontSize = 19.sp, lineHeight = 28.sp), color = c.ink) }
    if (exercise.type == ExerciseType.MULTIPLE_CHOICE) SavedOptions(exercise, attempt.answer, l)
    RecordedReply(attempt, l)
    if (attempt.answer.isNotBlank() || !attempt.hasRecording) AnswerPair(l.label("You", "Вы"), if (attempt.answer.isBlank()) l.label("(blank)", "(пусто)") else optionLabel(exercise, attempt.answer), wrong = attempt.correct?.not())
    // A long answer is the learner's own work; short ones are easier to retype than to copy.
    if (StudyPlanner.openResponse(exercise) && attempt.answer.isNotBlank()) CopyButton(attempt.answer, l)
    if (exercise.acceptedAnswers.isNotEmpty()) AnswerPair(l.label("Key", "Ключ"), exercise.acceptedAnswers.joinToString(" / ") { optionLabel(exercise, it) }, wrong = false)
    Explanation(exercise, l)
    exercise.transcript?.let { transcript ->
        Disclosure(l.label("Audio transcript", "Транскрипт аудио"), null) {
            if (exercise.transcriptSegments.isNotEmpty()) TranscriptTimes(clip, exercise.transcriptSegments, l)
            else SelectionContainer { Text(transcript, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 25.sp), color = c.ink) }
        }
    }
}

@Composable
private fun SavedOptions(exercise: Exercise, answer: String, l: Language) {
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        exercise.options.forEachIndexed { index, option ->
            val key = exercise.acceptedAnswers.any { AnswerChecker.normalize(it) == AnswerChecker.normalize(option) }
            val chosen = option == answer
            val letter = "${'A' + index}"
            val state = when {
                key && chosen -> l.label("your answer, correct", "ваш ответ, верно")
                key -> l.label("correct answer", "верный ответ")
                chosen -> l.label("your answer, not correct", "ваш ответ, неверно")
                else -> null
            }
            Row(Modifier.fillMaxWidth().background(if (key) c.marker else if (chosen) c.badSoft else c.raised, RoundedCornerShape(14.dp))
                .semantics(mergeDescendants = true) { state?.let { contentDescription = "$letter, $it" } }
                .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(letter, Modifier.width(26.dp), style = StudyType.Mono, color = if (key) c.onMarker else c.inkSoft)
                Text(optionLabel(exercise, option), Modifier.weight(1f), style = StudyType.Body, color = if (key) c.onMarker else c.ink)
                when {
                    key -> GlyphIcon(Glyph.Check, tint = c.onMarker, size = 16.dp)
                    chosen -> GlyphIcon(Glyph.Cross, tint = c.bad, size = 16.dp)
                }
            }
        }
    }
}
