package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.tapSurface
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/**
 * Short answers are marked letter by letter, so the keyboard must not rewrite them. Longer responses keep sentence
 * capitals; [examConditions] also turns their correction off, as on the real test.
 */
fun answerKeyboard(exercise: Exercise, last: Boolean = true, examConditions: Boolean = false): KeyboardOptions = when (exercise.type) {
    ExerciseType.WRITING, ExerciseType.SPEAKING -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences,
        autoCorrectEnabled = !examConditions)
    ExerciseType.NUMERIC -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Decimal,
        imeAction = if (last) ImeAction.Done else ImeAction.Next)
    else -> KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
        imeAction = if (last) ImeAction.Done else ImeAction.Next)
}

/** What a short answer may look like. It never comments on whether the answer is right. */
fun answerHelp(exercise: Exercise, l: Language): String? = when {
    exercise.wordLimit != null && exercise.allowsNumber && "WORD" !in exercise.prompt && "WORD" !in exercise.group?.instruction.orEmpty() ->
        l.label("A number in figures or words.", "Число цифрами или словами.")
    exercise.wordLimit != null && exercise.allowsNumber -> if (l == Language.RU)
        "Не более ${exercise.wordLimit} ${l.form(exercise.wordLimit!!, "", "", "слова", "слов", "слов")} и/или число."
    else "No more than ${l.words(exercise.wordLimit!!)} and/or a number."
    exercise.wordLimit != null -> l.wordLimit(exercise.wordLimit!!)
    exercise.type == ExerciseType.NUMERIC -> if (exercise.prompt.contains("exact fraction", ignoreCase = true))
        l.label("Enter the exact fraction requested, without decimal rounding.", "Введите точную дробь, без десятичного округления.")
    else l.label("A number, decimal or fraction such as 0.5 or 1/2.", "Число, десятичная или обычная дробь: 0.5 или 1/2.")
    else -> null
}

/** Shown instead of the help line while the text is not a number at all. */
fun unreadableNumber(l: Language): String = l.label("This can't be read as a number. Write 7.5 or 15/2.", "Это не читается как число. Запишите 7.5 или 15/2.")

/** Number pads often leave out the minus and the slash. */
@Composable
fun NumberKeys(state: TextFieldState, l: Language, modifier: Modifier = Modifier) {
    val c = Study.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("-" to l.label("Insert minus", "Вставить минус"), "/" to l.label("Insert fraction slash", "Вставить дробную черту"),
            "." to l.label("Insert decimal point", "Вставить десятичную точку")).forEach { (sign, description) ->
            Box(Modifier.size(width = 52.dp, height = 44.dp)
                .tapSurface(RoundedCornerShape(12.dp), c.raised, border = BorderStroke(1.dp, c.line)) {
                    state.edit {
                        val start = selection.min
                        replace(start, selection.max, sign)
                        selection = TextRange(start + sign.length)
                    }
                }
                .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
                Text(if (sign == "-") "\u2212" else sign, style = StudyType.Mono, color = c.ink)
            }
        }
    }
}
