package com.tomilov.stylishsat.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.ZoneId

private const val SummaryWeek = 7L

/** Plain counts for one mode from [from] on, or for all time. Never holds answers, notes, names, scores or bands. */
internal fun progressSummary(l: Language, exam: Exam, skills: List<Skill>, attempts: List<Attempt>, from: Long?, today: Long, zone: ZoneId): String {
    val saved = attempts.filter { it.exam == exam && (from == null || StudyRhythm.day(it, zone) in from..today) }
    val (skipped, answered) = saved.partition { it.errorType == "SKIPPED" }
    val checked = answered.filter { it.correct != null }
    // An answer finished this week can hold time from earlier weeks.
    val time = StudyRhythm.secondsByDay(saved, zone).filterKeys { from == null || it in from..today }
    fun part(items: List<Attempt>) = l.label("${items.count { it.correct == true }} of ${items.size}", "${items.count { it.correct == true }} из ${items.size}")
    return buildList {
        add("StylishSAT, " + when (exam) { Exam.SAT -> "SAT"; Exam.IELTS -> "IELTS"; Exam.FREE_ROAM -> "Free Roam" })
        add(if (from == null) l.label("All time, up to ", "За всё время, по ") + shortDate(today, l) else shortDate(from, l) + l.label(" to ", " по ") + shortDate(today, l))
        add("")
        add(l.label("Study days: ", "Дней занятий: ") + time.size)
        add(l.label("Time: ", "Время: ") + minutes(StudyRhythm.minutes(time.values.sum()), l))
        add(l.label("Answers: ", "Ответов: ") + answered.size)
        if (skipped.isNotEmpty()) add(l.label("Skipped: ", "Пропущено: ") + skipped.size)
        if (checked.isNotEmpty()) {
            add(l.label("Correct: ", "Верно: ") + part(checked))
            add(l.label("Correct without hints: ", "Верно без подсказок: ") + part(checked.filter { it.hintsUsed == 0 }))
            add("")
            skills.forEach { skill -> checked.filter { it.skillId == skill.id }.takeIf { it.isNotEmpty() }?.let { add("${skill.title.text(l)}: ${part(it)}") } }
        }
        add("")
        add(l.label("Training counts, not an official score.", "Учебные показатели, не официальный балл."))
    }.joinToString("\n")
}

/** Shows exactly what will be shared. Nothing leaves the device before the learner taps a button here. */
@Composable
internal fun ProgressSummarySheet(s: StudyUiState, close: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    var weekValue by rememberSaveable { mutableStateOf(true) }
    val text = remember(s.attempts, s.exam, l, s.today, weekValue) {
        progressSummary(l, s.exam, s.pack?.skills.orEmpty(), s.attempts, if (weekValue) s.today - SummaryWeek + 1 else null, s.today, ZoneId.systemDefault())
    }
    StudySheet(close) {
        Text(l.label("Progress summary", "Сводка прогресса"), Modifier.semantics { heading() }, style = StudyType.Headline, color = c.ink)
        Segmented(listOf(true to l.label("Last 7 days", "7 дней"), false to l.label("All time", "Всё время")), weekValue, { weekValue = it }, Modifier.fillMaxWidth(), fill = true)
        Block(color = c.raised) { SelectionContainer { Text(text, style = StudyType.Body, color = c.ink) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CopyButton(text, l)
            StudyButton(l.label("Share", "Поделиться"), {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, l.label("Share summary", "Поделиться сводкой")))
            }, tone = Tone.Ink, compact = true, arrow = true)
        }
    }
}
