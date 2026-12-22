package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.LocalDate

/** Daily minutes and, for an exam, its date. Every choice is saved at once and the open days follow it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanSheet(s: StudyUiState, vm: StudyViewModel, dismiss: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val profile = s.profile
    val date = profile.examDateEpochDay
    var pickerValue by rememberSaveable { mutableStateOf(false) }
    StudySheet(dismiss) {
        Text(l.label("Change plan", "Изменить план"), Modifier.semantics { heading() }, style = StudyType.Headline, color = c.ink)
        Text(l.label("Minutes a day", "Минут в день"), style = StudyType.Strong, color = c.ink)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val offered = if (s.exam.isExam) listOf(15, 30, 45, 60, 75, 90, 105, 120) else listOf(5, 10, 15, 20)
            (offered + profile.dailyMinutes).distinct().sorted().forEach { value ->
                val on = value == profile.dailyMinutes
                Box(Modifier.defaultMinSize(56.dp, 48.dp).tapSurface(RoundedCornerShape(50), if (on) c.ink else c.sunken, role = Role.RadioButton) {
                    if (!on) vm.saveProfile(profile.copy(dailyMinutes = value))
                }.semantics { selected = on }, contentAlignment = Alignment.Center) {
                    Text("$value", Modifier.padding(horizontal = 14.dp), style = StudyType.Mono.copy(fontSize = 15.sp), color = if (on) c.paper else c.ink)
                }
            }
        }
        if (s.exam.isExam) {
            Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(16.dp), c.raised) { pickerValue = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.Calendar, size = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (date == null) l.label("Add exam date", "Указать дату экзамена") else l.label("Exam date", "Дата экзамена"), style = StudyType.Strong, color = c.ink)
                    Text(date?.let { shortDate(it, l) + " " + LocalDate.ofEpochDay(it).year } ?: l.label("The route will fit it.", "Маршрут подстроится под неё."),
                        style = StudyType.Small, color = c.inkSoft)
                }
                GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
            }
            if (date != null) StudyButton(l.label("Remove date", "Убрать дату"), { vm.saveProfile(profile.copy(examDateEpochDay = null)) }, tone = Tone.Quiet, compact = true)
            Text(if (s.session?.let { !it.finished && it.courseDay != null } == true)
                l.label("The open day stays as it is. The change starts with the next one.", "Начатый день не изменится. Новый план начнётся со следующего.")
                else l.label("Finished days, answers and drafts stay as they are.", "Пройденные дни, ответы и черновики не изменятся."), style = StudyType.Small, color = c.inkSoft)
        }
        StudyButton(l.label("Done", "Готово"), dismiss, Modifier.fillMaxWidth())
    }
    if (pickerValue) ExamDateDialog(l, date, s.today, { pickerValue = false }) { vm.saveProfile(s.profile.copy(examDateEpochDay = it)); pickerValue = false }
}

/** The last days are for looking back and packing, so the card asks for nothing new and promises nothing. */
@Composable
internal fun ExamSoon(s: StudyUiState, days: Int, mistakes: Int, openNotebook: () -> Unit, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    var checklistValue by rememberSaveable { mutableStateOf(false) }
    Block(modifier) {
        Text(when (days) {
            0 -> l.label("Your exam is today", "Экзамен сегодня")
            1 -> l.label("Exam tomorrow", "Экзамен завтра")
            else -> l.label("Exam in $days days", "Экзамен через ${l.days(days)}")
        }, Modifier.semantics { heading() }, style = StudyType.Title, color = c.ink)
        Text(when (days) {
            0 -> l.label("Nothing new is planned.", "Новых заданий в плане нет.")
            1 -> l.label("Look back at your mistakes, check what to bring and finish early.", "Вернитесь к ошибкам, проверьте вещи по списку и закончите пораньше.")
            else -> l.label("Look back at your mistakes and check what to bring.", "Вернитесь к ошибкам и проверьте вещи по списку.")
        }, style = StudyType.Body, color = c.inkSoft)
        if (mistakes > 0) StudyButton(l.label("Review mistakes", "Разобрать ошибки"), openNotebook, Modifier.fillMaxWidth(), arrow = true)
        StudyButton(l.label("Exam-day checklist", "Чек-лист к экзамену"), { checklistValue = true }, Modifier.fillMaxWidth(), tone = Tone.Line)
    }
    if (checklistValue) StudySheet({ checklistValue = false }) {
        Text(l.label("Exam-day checklist", "Чек-лист к экзамену"), Modifier.semantics { heading() }, style = StudyType.Headline, color = c.ink)
        ExamDayChecklist(s.exam, l)
    }
}

/** Shown after a week or more away, until the first answer. No streak talk: one short round is enough to be back. */
@Composable
internal fun WelcomeBack(s: StudyUiState, start: () -> Unit, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val due = s.journal?.due(s.today)?.size ?: 0
    Block(modifier) {
        Text(l.label("Welcome back. Start small.", "С возвращением. Начните с малого."), Modifier.semantics { heading() }, style = StudyType.Title, color = c.ink)
        if (due > 0) {
            val what = if (s.exam.isExam) l.plural(due, "skill is", "skills are", "тему", "темы", "тем") else l.plural(due, "phrase is", "phrases are", "фразу", "фразы", "фраз")
            Text(l.label("$what ready for review.", "Можно повторить $what."), style = StudyType.Body, color = c.inkSoft)
        }
        StudyButton(l.label("Short round", "Короткий раунд"), start, Modifier.fillMaxWidth(), arrow = true)
    }
}

@Composable
internal fun MistakesRow(count: Int, l: Language, open: () -> Unit, modifier: Modifier = Modifier) {
    val c = Study.colors
    Row(modifier.fillMaxWidth().tapSurface(RoundedCornerShape(20.dp), c.raised, onClick = open).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(Glyph.Bookmark, size = 22.dp)
        Spacer(Modifier.width(12.dp))
        Text(l.label("Mistakes to revisit: $count", "Ошибок для разбора: $count"), Modifier.weight(1f), style = StudyType.Strong, color = c.ink)
        GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
    }
}

/** Names what a timed check uses up before its clock starts. */
@Composable
internal fun TimedCheckSheet(s: StudyUiState, items: List<Exercise>, start: () -> Unit, dismiss: () -> Unit) {
    val l = s.language
    val c = Study.colors
    StudySheet(dismiss) {
        Text(modeLabel(ContentSplit.ASSESSMENT, l), Modifier.semantics { heading() }, style = StudyType.Headline, color = c.ink)
        val unseen = items.count { it !in s.exposure }
        val fresh = l.plural(unseen, "fresh question", "fresh questions", "новое задание", "новых задания", "новых заданий")
        Text(if (unseen == 0) l.label("No fresh questions are left for this check.", "Новых заданий для этой проверки не осталось.")
            else l.label("$fresh, timed. They will count as seen afterwards.", "$fresh на время. После этого они не будут новыми."), style = StudyType.Body, color = c.ink)
        val shown = items.count { it in s.exposure }
        if (shown > 0) Text(l.label("Already seen in a paper you left without marking: $shown. These count as repeats.",
            "Уже встречались в пробном экзамене, оставленном без проверки: $shown. Они считаются повторением."), style = StudyType.Small, color = c.inkSoft)
        Meta("≈ " + minutes((items.sumOf { it.expectedSeconds } + 59) / 60, l))
        StudyButton(l.label("Start", "Начать"), { dismiss(); start() }, Modifier.fillMaxWidth(), arrow = true)
        StudyButton(l.label("Not now", "Не сейчас"), dismiss, Modifier.fillMaxWidth(), tone = Tone.Quiet)
    }
}

/** A studied day in one line, the same in the strip's description and in its sheet. */
internal fun dayLine(total: StudyRhythm.DayTotal?, l: Language): String = when {
    total == null -> l.label("No study on this day", "В этот день занятий не было")
    total.answers == 0 && total.seconds == 0 -> l.label("Planned day finished", "Пройден день маршрута")
    else -> listOfNotNull(minutes(StudyRhythm.minutes(total.seconds), l), l.answers(total.answers).takeIf { total.answers > 0 },
        l.label("${total.correct} of ${total.checked} right", "верных ${total.correct} из ${total.checked}").takeIf { total.checked > 0 }).joinToString(", ")
}

@Composable
internal fun StudiedDaySheet(day: Long, total: StudyRhythm.DayTotal?, l: Language, dismiss: () -> Unit) {
    val c = Study.colors
    StudySheet(dismiss) {
        Text(shortDate(day, l), Modifier.semantics { heading() }, style = StudyType.Headline, color = c.ink)
        Text(dayLine(total, l), style = StudyType.Body, color = c.ink)
    }
}
