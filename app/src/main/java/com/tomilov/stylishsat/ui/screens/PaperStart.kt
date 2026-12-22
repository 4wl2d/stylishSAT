package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** What starts, how long it takes and what cannot be repeated, before any clock runs or question is used up. */
@Composable
internal fun PaperStartSheet(title: String, parts: List<PaperPart>, l: Language, start: () -> Unit, dismiss: () -> Unit) {
    val c = Study.colors
    val listening = parts.any { it.audioPaths.isNotEmpty() }
    val total = ExamPapers.totalSeconds(parts)
    StudySheet(dismiss) {
        Text(title, Modifier.semantics { heading() }, style = StudyType.Title, color = c.ink)
        parts.forEach { part ->
            Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
                Text(paperPartTitle(part, l), style = StudyType.Strong, color = c.ink)
                if (part.exercises.isNotEmpty()) Text(partPlan(part, l), style = StudyType.Small, color = c.inkSoft)
                partShortfall(part, l)?.let { Text(it, style = StudyType.Small, color = c.warn) }
            }
        }
        if (parts.size > 1) Text(l.label("In total ${longTime(total, l)}", "Всего ${longTime(total, l)}") +
            (if (ExamPapers.breakSeconds(parts) > 0) l.label(", with a 10-minute break before Math.", ", с перерывом 10 минут перед Math.") else "."),
            style = StudyType.Body, color = c.ink)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (parts.any { it.stage?.endsWith("2") == true && it.oneAtATime }) Note(l.label("The second module is harder or easier depending on your first one.", "Второй модуль будет сложнее или легче в зависимости от первого."))
            if (listening) Note(l.label("Each recording plays once, without pausing or rewinding.", "Каждая запись звучит один раз, без паузы и перемотки."))
            Note(l.label("The clock runs only while the paper is open. You can close it and return.", "Время идёт, только пока работа открыта. Её можно закрыть и вернуться."))
            if (parts.none { part -> part.exercises.any(StudyPlanner::openResponse) }) {
                Note(l.label("Tap a chosen answer again to clear it.", "Нажмите выбранный ответ ещё раз, чтобы снять его."))
                Note(l.label("These questions will no longer be new afterwards.", "После этого эти вопросы уже не будут новыми."))
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            StudyButton(l.label("Not now", "Не сейчас"), dismiss, Modifier.weight(1f), tone = Tone.Quiet)
            StudyButton(l.label("Start now", "Начать сейчас"), start, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = StudyType.Small, color = Study.colors.ink)

/** "27 questions, 32 min" or "4 recordings, 40 questions, then 10 min to check". */
internal fun partPlan(part: PaperPart, l: Language): String = listOfNotNull(
    part.audioPaths.size.takeIf { it > 1 }?.let { l.plural(it, "recording", "recordings", "запись", "записи", "записей") },
    part.sourceIds.size.takeIf { it > 1 && part.passage != null && !part.oneAtATime }?.let { l.plural(it, "passage", "passages", "текст", "текста", "текстов") },
    part.exercises.singleOrNull()?.takeIf(StudyPlanner::openResponse)?.minWords?.let { l.label("at least $it words", "не меньше $it слов") }
        ?: l.questions(part.exercises.size),
    part.timeLimitSeconds?.let { minutes(it / 60, l) },
    part.transferSeconds.takeIf { it > 0 }?.let { l.label("then ${minutes(it / 60, l)} to check", "затем ${minutes(it / 60, l)} на проверку") },
).joinToString(", ")

private fun partShortfall(part: PaperPart, l: Language): String? = when {
    part.exercises.isEmpty() -> l.label("No unseen questions remain, so this module will be left out.", "Новых вопросов не осталось, этот модуль будет пропущен.")
    part.shortfall > 0 -> l.label("${l.questions(part.shortfall)} short of the standard length.", "Короче стандартного на ${l.questions(part.shortfall)}.")
    else -> null
}

private fun longTime(seconds: Int, l: Language): String = (seconds / 60).let { total ->
    if (total < 60) minutes(total, l) else l.label("${total / 60} h ${total % 60} min", "${total / 60} ч ${total % 60} мин")
}

/** The same page for one section under exam conditions. Untimed practice starts without it, because nothing there runs out. */
@Composable
internal fun SectionStartSheet(s: StudyUiState, skillId: String, sourceId: String, start: () -> Unit, dismiss: () -> Unit) {
    val section = remember(s.pack, skillId, sourceId) { s.pack?.let { pack -> Sections.of(pack, s.exam, skillId = skillId).firstOrNull { it.sourceId == sourceId } } } ?: return
    PaperStartSheet(l = s.language, title = s.language.label("Exam conditions", "Как на экзамене"), parts = listOf(Sections.part(section, strict = true)), start = start, dismiss = dismiss)
}
