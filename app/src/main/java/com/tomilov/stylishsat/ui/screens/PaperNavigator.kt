package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** "Passage 2" or "Part 2", counted from the order in the paper. */
internal fun sourceLabel(part: PaperPart, index: Int, l: Language): String =
    if (part.audioPaths.isNotEmpty()) l.label("Part ${index + 1}", "Часть ${index + 1}") else l.label("Passage ${index + 1}", "Текст ${index + 1}")

/** Every question of a sheet with its state; a tap goes to the question. */
@Composable
internal fun QuestionNavigator(run: PaperRun, part: PaperPart, l: Language, open: (Int) -> Unit, dismiss: () -> Unit) {
    val c = Study.colors
    StudySheet(dismiss) {
        Text(l.label("Questions", "Вопросы"), Modifier.semantics { heading() }, style = StudyType.Title, color = c.ink)
        OpenWork(run.openWork(part), l)
        val checks = run.sourceChecks(part)
        checks.forEachIndexed { index, check ->
            if (checks.size > 1) Meta(sourceLabel(part, index, l) + (part.exercises.firstNotNullOfOrNull { item -> item.sourceTitle.takeIf { item.sourceId == check.sourceId } }
                ?.let { ": ${it.studyText()}" } ?: ""), Modifier.semantics { heading() }, color = c.ink)
            QuestionCells(check, run.itemIndex.takeIf { part.oneAtATime }, l, open)
        }
        CellLegend(l)
    }
}

/** What still needs a look, by question number. */
@Composable
internal fun OpenWork(work: SourceCheck, l: Language) {
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (work.blank.isEmpty()) l.label("Every question has an answer.", "Ответы есть на все вопросы.")
            else l.label("Unanswered: ${numberRanges(work.blank)}", "Без ответа: ${numberRanges(work.blank)}"), style = StudyType.Small, color = c.inkSoft)
        if (work.flagged.isNotEmpty()) Text(l.label("Marked: ${numberRanges(work.flagged)}", "Отмечено: ${numberRanges(work.flagged)}"), style = StudyType.Small, color = c.inkSoft)
        if (work.unreadable.isNotEmpty()) Text(l.label("Can't be read as a number: ${numberRanges(work.unreadable)}", "Не читается как число: ${numberRanges(work.unreadable)}"),
            style = StudyType.Small, color = c.warn)
    }
}

/** Numbered cells that wrap to the width they have. */
@Composable
internal fun QuestionCells(check: SourceCheck, current: Int?, l: Language, open: (Int) -> Unit) {
    val c = Study.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        check.numbers.forEach { number ->
            val answered = number !in check.blank
            val flagged = number in check.flagged
            val unreadable = number in check.unreadable
            val content = if (answered && !unreadable) c.paper else c.ink
            Box(Modifier.size(48.dp).tapSurface(RoundedCornerShape(12.dp), when { unreadable -> c.badSoft; answered -> c.ink; else -> c.paper },
                border = BorderStroke(if (flagged || unreadable) 2.dp else 1.dp, when { unreadable -> c.bad; flagged -> c.warn; else -> c.line })) { open(number - 1) }
                .semantics { contentDescription = cellDescription(number, answered, flagged, unreadable, number - 1 == current, l) }, contentAlignment = Alignment.Center) {
                Text("$number", style = StudyType.Mono, color = content)
                if (flagged) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(8.dp).clip(CircleShape).background(c.warn))
                if (number - 1 == current) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).size(18.dp, 3.dp).background(content))
            }
        }
    }
}

internal fun cellDescription(number: Int, answered: Boolean, flagged: Boolean, unreadable: Boolean, current: Boolean, l: Language): String = listOfNotNull(
    l.label("Question $number", "Вопрос $number"),
    when {
        unreadable -> l.label("can't be read as a number", "ответ не читается как число")
        answered -> l.label("answered", "отвечен")
        else -> l.label("unanswered", "без ответа")
    },
    if (flagged) l.label("marked", "отмечен") else null,
    if (current) l.label("current", "текущий") else null,
).joinToString(", ")

@Composable
internal fun CellLegend(l: Language) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Meta(l.label("■ answered", "■ отвечено"))
        Meta(l.label("□ unanswered", "□ без ответа"))
        Meta(l.label("● marked", "● отмечено"), color = Study.colors.warn)
    }
}
