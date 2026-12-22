package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** A one-line field, not a choice and not an essay. */
private val Exercise.typed: Boolean get() = type != ExerciseType.MULTIPLE_CHOICE && labelChoices.isEmpty() && !StudyPlanner.openResponse(this)

/**
 * Questions in order; consecutive members of one group share their instruction, list, text or figure. It takes the pieces of the
 * sitting it shows, not the sitting itself, so the clock does not redraw forty questions every second.
 */
@Composable
internal fun QuestionList(items: List<Exercise>, numbers: Map<String, Int>, answers: Map<String, String>, flagged: List<String>, enabled: Boolean, exam: Boolean,
    l: Language, target: String?, scroll: ScrollState, arrived: () -> Unit, flag: (String) -> Unit, answer: (String, String) -> Unit) {
    val blocks = remember(items) { items.fold(mutableListOf<MutableList<Exercise>>()) { acc, item ->
        val previous = acc.lastOrNull()?.lastOrNull()
        val groupId = item.group?.id
        if (groupId != null && previous?.group?.id == groupId) acc.last().add(item) else acc.add(mutableListOf(item))
        acc
    } }
    val lastTyped = remember(items) { items.lastOrNull { it.typed }?.versionKey }
    blocks.forEach { block ->
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            block.first().group?.let { group ->
                block.first().format?.let { Meta(formatLabel(it, l)) }
                GroupContext(group, numbers)
            }
            block.forEach { exercise ->
                key(exercise.versionKey) {
                    PaperQuestion(exercise, numbers.getValue(exercise.id), answers[exercise.versionKey].orEmpty(), exercise.versionKey in flagged, enabled, exam,
                        exercise.versionKey == lastTyped, l, if (exercise.versionKey == target) scroll else null, arrived, flag, answer)
                }
            }
        }
        Hairline()
    }
}

/** [arriving] is the scroll of the page when this question was chosen from the list of questions and has to come to its top. */
@Composable
private fun PaperQuestion(exercise: Exercise, number: Int, saved: String, flagged: Boolean, enabled: Boolean, exam: Boolean, last: Boolean, l: Language,
    arriving: ScrollState?, arrived: () -> Unit, flag: (String) -> Unit, answer: (String, String) -> Unit) {
    val c = Study.colors
    val place = remember { BringIntoViewRequester() }
    if (arriving != null) LaunchedEffect(arriving) {
        // The page may have just opened; it knows its height after the first frame.
        withFrameNanos {}
        place.bringIntoView(Rect(0f, 0f, 1f, arriving.viewportSize.toFloat()))
        arrived()
    }
    Column(Modifier.bringIntoViewRequester(place), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            QuestionNumber(number, if (saved.isNotBlank()) Mark.Done else Mark.Todo)
            Spacer(Modifier.width(10.dp))
            Text(exercise.prompt.studyText(), Modifier.weight(1f).padding(top = 3.dp), style = StudyType.Body.copy(fontSize = 17.sp, lineHeight = 25.sp), color = c.ink)
            GlyphButton(Glyph.Bookmark, l.label("Mark question $number for review", "Отметить вопрос $number"), { flag(exercise.versionKey) },
                Modifier.semantics { stateDescription = if (flagged) l.label("Marked", "Отмечен") else l.label("Not marked", "Не отмечен") },
                tint = if (flagged) c.warn else c.inkSoft, filled = flagged)
        }
        exercise.chart?.let { Chart(it, l) }
        exercise.figure?.let { FigureView(it, mapOf(exercise.id to number)) }
        AnswerInput(exercise, saved, enabled, number, l, last, exam) { answer(exercise.versionKey, it) }
    }
}

/** Choice rows, a key grid for shared lists, a one-line field or an essay editor. The editor owns its text. */
@Composable
internal fun AnswerInput(exercise: Exercise, saved: String, enabled: Boolean, number: Int, l: Language, last: Boolean = true, exam: Boolean = false,
    eliminated: List<String> = emptyList(), eliminating: Boolean = false, eliminate: (String) -> Unit = {}, editor: TextFieldState? = null, answer: (String) -> Unit) {
    val clearLabel = l.label("Clear answer", "Снять ответ")
    when {
        exercise.usesGroupList() -> KeyChips(exercise, saved, enabled, clearLabel = clearLabel, onPick = answer)
        exercise.labelChoices.isNotEmpty() -> KeyChips(exercise, exercise.chosenLabel(saved), enabled, keys = exercise.labelChoices, clearLabel = clearLabel, onPick = answer)
        exercise.type == ExerciseType.MULTIPLE_CHOICE -> ChoiceList(exercise, saved, enabled, l, eliminated, eliminating, eliminate, answer)
        else -> {
            val open = StudyPlanner.openResponse(exercise)
            val state = editor ?: rememberTextFieldState(initialText = saved)
            LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect { answer(it) } }
            val unreadable = AnswerChecker.unreadable(exercise, state.text.toString())
            if (exercise.type == ExerciseType.NUMERIC && enabled) NumberKeys(state, l, Modifier.padding(bottom = 6.dp))
            OutlinedTextField(state = state, enabled = enabled, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = answerKeyboard(exercise, last, exam),
                label = { Text(if (open) l.label("Your response", "Ваш ответ") else l.label("Answer $number", "Ответ $number")) },
                lineLimits = if (open) TextFieldLineLimits.MultiLine(minHeightInLines = 12, maxHeightInLines = 30) else TextFieldLineLimits.SingleLine,
                textStyle = if (open) StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 27.sp) else StudyType.Body.copy(fontSize = 17.sp),
                supportingText = {
                    val text = when {
                        open -> if (exam) l.label("Autocorrect is off, as in the exam.", "Автоисправление выключено, как на экзамене.") else null
                        unreadable -> unreadableNumber(l)
                        else -> answerHelp(exercise, l)
                    }
                    text?.let { Text(it, style = StudyType.Small.copy(fontSize = 13.sp), color = if (unreadable) Study.colors.warn else Color.Unspecified) }
                },
                shape = RoundedCornerShape(14.dp), colors = studyFieldColors())
        }
    }
}
