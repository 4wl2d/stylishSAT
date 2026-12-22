package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.RecordingPlayback
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

private const val HeatmapWeeks = 17
private const val RecentAnswers = 12

@Composable
fun ProgressScreen(s: StudyUiState, vm: StudyViewModel, openRevision: (String) -> Unit, openAttempt: (String, List<String>) -> Unit, openNotebook: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val pack = s.pack ?: return
    val attempts = remember(s.attempts, s.exam) { s.examAttempts }
    val checked = attempts.count { it.correct != null }
    val independent = s.journal?.independent.orEmpty()
    val rhythm = rememberRhythm(s)
    val states = remember(pack, s.attempts) { s.skillStates.associateBy { it.skillId } }
    val skills = remember(pack, s.exam) { pack.skills.filter { it.exam == s.exam } }
    var filterValue by rememberSaveable(s.exam) { mutableStateOf(AnswerFilter.ALL) }
    var skillValue by rememberSaveable(s.exam) { mutableStateOf<String?>(null) }
    var searchValue by rememberSaveable(s.exam) { mutableStateOf("") }
    var allHistoryValue by rememberSaveable(s.exam) { mutableStateOf(false) }
    var summaryValue by rememberSaveable { mutableStateOf(false) }
    val history = remember(attempts, skills, filterValue, skillValue, searchValue) {
        val titles = skills.associate { it.id to "${it.title.en}\n${it.title.ru}" }
        AnswerHistory.find(attempts, filterValue, skillValue, TextQuery(searchValue)) { titles[it].orEmpty() }
    }
    val shownHistory = remember(history, allHistoryValue) { AnswerHistory.byDay(if (allHistoryValue) history else history.take(RecentAnswers), ZoneId.systemDefault()) }
    // Only the first screenful makes an entrance; rows scrolled to later simply appear.
    var entering by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(600); entering = false }
    PageList(rememberTabList()) {
        item { ScreenTitle(l.label("Progress", "Прогресс"), Modifier.rise(0)) }
        item {
            Column(Modifier.padding(top = 8.dp, bottom = 20.dp).rise(1), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
                    val display = StudyType.Display.copy(fontSize = 104.sp, lineHeight = 96.sp)
                    if (independent.isEmpty()) Text("—", style = display, color = c.inkFaint)
                    else CountUp(independent.count { it.correct == true } * 100 / independent.size, display)
                    if (independent.isNotEmpty()) Text("%", Modifier.padding(bottom = 12.dp, start = 4.dp), style = StudyType.Display.copy(fontSize = 40.sp, lineHeight = 40.sp), color = c.inkFaint)
                }
                MarkedText(l.label("independent accuracy", "точность без подсказок"), StudyType.Title, delayMillis = 300)
                Text(if (checked == 0) l.label("Answer a few questions and your accuracy appears here.", "Ответьте на несколько заданий, и здесь появится точность.")
                    else if (!s.exam.isExam) l.label("${independent.size} of $checked checked answers were new and unaided. Writing and speaking are saved for reflection.",
                        "Новых ответов без подсказок: ${independent.size} из $checked. Письмо и устная речь сохраняются для самопроверки.")
                    else l.label("${independent.size} independent of $checked checked answers. A training estimate, not an official SAT score or IELTS band.",
                        "${independent.size} самостоятельных из $checked проверенных ответов. Учебная оценка, не официальный SAT score или IELTS band."),
                    style = StudyType.Small, color = c.inkSoft)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 24.dp).rise(2)) {
                if (checked == 0) Stat("—", l.label("independent", "самостоятельно")) else StatCount(independent.size * 100 / checked, l.label("independent", "самостоятельно")) { "$it%" }
                StatCount(rhythm.streak, l.form(rhythm.streak, "day streak", "day streak", "день подряд", "дня подряд", "дней подряд"))
                val total = StudyRhythm.minutes(rhythm.secondsByDay.values.sum())
                StatCount(total, l.form(total, "minute", "minutes", "минута", "минуты", "минут"))
            }
        }
        item { GrowthCard(s, Modifier.padding(bottom = 20.dp).rise(3)) }
        item { Heatmap(rhythm, attempts, l, Modifier.rise(3)) }
        item { SectionLabel(l.label("Skills", "Навыки"), modifier = Modifier.padding(top = 28.dp, bottom = 4.dp).rise(4, enabled = entering)) }
        val visibleSkills = if (s.exam.isExam) skills else skills.filter { it.id in s.journal?.explored.orEmpty() }
        if (visibleSkills.isEmpty()) item {
            Text(l.label("Visit a scene to see it here.", "Пройдите первую сцену, и она появится здесь."),
                Modifier.padding(vertical = 12.dp), color = c.inkSoft, style = StudyType.Small)
        }
        itemsIndexed(visibleSkills, key = { _, skill -> skill.id }) { index, skill ->
            val state = states[skill.id] ?: SkillState(skill.id)
            Column(Modifier.padding(vertical = 12.dp).rise(index + 5, enabled = entering), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(skill.title.text(l), Modifier.weight(1f), style = StudyType.Strong, color = c.ink)
                    if (state.mastered) Meta(l.label("mastered", "освоено"), color = c.good)
                    else Text("${state.independentCorrectCount}/${state.independentCount}", style = StudyType.Mono, color = c.inkSoft)
                }
                Bar(if (state.independentCount == 0) 0f else state.independentCorrectCount.toFloat() / state.independentCount, color = if (state.mastered) c.good else c.ink, height = 5.dp)
                Meta(listOfNotNull(
                    l.label("level ${state.difficulty}", "уровень ${state.difficulty}"),
                    l.label("${state.attemptsCount} checked", "проверено ${state.attemptsCount}"),
                    if (state.attemptsCount > 0) duration((state.totalElapsedSeconds / state.attemptsCount).toInt(), l) + l.label(" on average", " в среднем") else null,
                    state.nextReviewEpochDay?.let { l.label("review ", "повтор ") + shortDate(it, l) },
                ).joinToString(", "))
            }
            Hairline()
        }
        item {
            val mistakes = remember(s.attempts, s.exam, s.marks) { Notebook.mistakes(s.attempts, s.exam, s.marks.values.filter { it.marked }.map { it.workId }.toSet()) }
            val open = mistakes.count { s.notebook[it.id]?.resolved != true }
            Row(Modifier.fillMaxWidth().padding(top = 28.dp).tapSurface(RoundedCornerShape(18.dp), c.raised, onClick = openNotebook).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.label("Mistake notebook", "Тетрадь ошибок"), style = StudyType.Strong, color = c.ink)
                    Text(l.label("$open open of ${mistakes.size} wrong, skipped or marked", "Открыто $open из ${mistakes.size}: неверные, пропущенные, отмеченные"), style = StudyType.Small, color = c.inkSoft)
                }
                GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
            }
        }
        item(key = "history") {
            Column(Modifier.padding(top = 28.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel(l.label("Recent answers", "Последние ответы"), trailing = "${history.size}")
                if (attempts.size > RecentAnswers || searchValue.isNotEmpty())
                    SearchField(searchValue, { searchValue = it }, l.label("Find in answers", "Найти в ответах"), l)
                val filters = remember(attempts, filterValue) { AnswerFilter.entries.filter { it == AnswerFilter.ALL || it == filterValue || AnswerHistory.find(attempts, it).isNotEmpty() } }
                val answeredSkills = remember(attempts, skills) { attempts.map { it.skillId }.toSet().let { used -> skills.filter { it.id in used } } }
                if (filters.size > 1 || answeredSkills.size > 1) ChipRow {
                    if (filters.size > 1) filters.forEach { filter -> ChoiceChip(filterLabel(filter, l), filter == filterValue) { filterValue = filter } }
                    if (answeredSkills.size > 1) MenuChip(l.label("All skills", "Все навыки"), answeredSkills.map { it.id to it.title.text(l) }, skillValue) { skillValue = it }
                }
            }
        }
        if (history.isEmpty()) item { Text(if (attempts.isEmpty()) l.label("Nothing yet.", "Пока пусто.") else l.label("No answers match.", "Подходящих ответов нет."),
            Modifier.padding(vertical = 12.dp), style = StudyType.Body, color = c.inkSoft) }
        shownHistory.forEach { (day, answers) ->
            item(key = "day:$day") {
                Meta(when (day) { rhythm.today -> l.label("Today", "Сегодня"); rhythm.today - 1 -> l.label("Yesterday", "Вчера"); else -> shortDate(day, l) },
                    Modifier.padding(top = 18.dp, bottom = 4.dp).semantics { heading() }, color = c.ink)
            }
            items(answers, key = { it.id }) { attempt -> HistoryRow(s, attempt, openRevision) { openAttempt(attempt.id, history.map { it.id }) } }
        }
        if (history.size > RecentAnswers) item(key = "more") {
            StudyButton(if (allHistoryValue) l.label("Show recent only", "Только последние") else l.label("Show all ${history.size}", "Показать все: ${history.size}"),
                { allHistoryValue = !allHistoryValue }, Modifier.fillMaxWidth().padding(top = 12.dp), tone = Tone.Quiet, compact = true)
        }
        val removed = s.removedDrafts()
        if (removed.isNotEmpty()) item(key = "removed") {
            StudyButton(l.label("Return removed drafts to Today: ${removed.size}", "Вернуть убранные черновики: ${removed.size}"), {
                removed.forEach { vm.review.dismissDraft(it.key, false) }
                vm.notify("The drafts are back on Today.", "Черновики снова на вкладке «Сегодня».")
            }, Modifier.fillMaxWidth().padding(top = 12.dp), tone = Tone.Quiet, compact = true)
        }
        if (attempts.isNotEmpty()) item(key = "summary") {
            StudyButton(l.label("Share summary", "Поделиться сводкой"), { summaryValue = true }, Modifier.fillMaxWidth().padding(top = 20.dp), tone = Tone.Line, compact = true)
        }
    }
    if (summaryValue) ProgressSummarySheet(s) { summaryValue = false }
}

private fun filterLabel(filter: AnswerFilter, l: Language) = when (filter) {
    AnswerFilter.ALL -> l.label("All", "Все")
    AnswerFilter.WRONG -> l.label("Wrong", "Неверные")
    AnswerFilter.SKIPPED -> l.label("Skipped", "Пропущенные")
    AnswerFilter.HINTED -> l.label("With hint", "С подсказкой")
}

/** The day under a tap on the activity grid of [size], or null outside the days drawn. Columns are weeks, rows are weekdays. */
internal fun heatmapDay(tap: Offset, size: Size, start: Long, today: Long): Long? {
    if (tap.x < 0 || tap.y < 0 || tap.x >= size.width || tap.y >= size.height) return null
    val week = (tap.x / size.width * HeatmapWeeks).toInt()
    val weekday = (tap.y / size.height * 7).toInt()
    return (start + week * 7 + weekday).takeIf { it <= today }
}

/** Seventeen weeks of saved answer time; darker cells mean more minutes that day. A tapped day shows what was done. */
@Composable
private fun Heatmap(rhythm: Rhythm, attempts: List<Attempt>, l: Language, modifier: Modifier = Modifier) {
    val c = Study.colors
    val today = LocalDate.ofEpochDay(rhythm.today)
    val start = today.with(DayOfWeek.MONDAY).minusWeeks((HeatmapWeeks - 1).toLong()).toEpochDay()
    val studied = rhythm.secondsByDay.keys.count { it in start..rhythm.today }
    val longest = remember(rhythm) { AnswerHistory.longestRun(rhythm.secondsByDay.keys) }
    var chosenValue by rememberSaveable(rhythm.today) { mutableLongStateOf(rhythm.today) }
    // Weeks ripple in from the oldest to this week; each cell grows from its centre.
    val wave = rememberGrowth(1f, 900)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(l.label("Activity", "Активность"), trailing = l.days(studied))
        Canvas(Modifier.fillMaxWidth().aspectRatio(HeatmapWeeks / 7f).pointerInput(start, rhythm.today) {
            detectTapGestures { tap -> heatmapDay(tap, size.toSize(), start, rhythm.today)?.let { chosenValue = it } }
        }.semantics {
            contentDescription = l.label("Studied on ${l.days(studied)} in the last $HeatmapWeeks weeks", "За последние $HeatmapWeeks недель: ${l.plural(studied, "", "", "день занятий", "дня занятий", "дней занятий")}")
        }) {
            val gap = 3.dp.toPx()
            val cell = (size.width - gap * (HeatmapWeeks - 1)) / HeatmapWeeks
            val radius = CornerRadius(3.dp.toPx())
            val front = wave.value * (HeatmapWeeks + 7)
            for (week in 0 until HeatmapWeeks) for (weekday in 0 until 7) {
                val day = start + week * 7 + weekday
                if (day > rhythm.today) continue
                val grow = (front - week - weekday * 0.5f).coerceIn(0f, 1f)
                if (grow <= 0f) continue
                val side = cell * (0.4f + 0.6f * grow)
                val offset = Offset(week * (cell + gap) + (cell - side) / 2, weekday * (cell + gap) + (cell - side) / 2)
                val seconds = rhythm.secondsByDay[day]
                val color = when {
                    seconds == null -> c.sunken
                    seconds < 10 * 60 -> c.good.copy(alpha = 0.4f)
                    seconds < 25 * 60 -> c.good.copy(alpha = 0.7f)
                    else -> c.good
                }
                drawRoundRect(color.copy(alpha = color.alpha * grow), offset, Size(side, side), radius)
                if (day == chosenValue) drawRoundRect(c.ink.copy(alpha = grow), offset, Size(side, side), radius, style = Stroke(1.5.dp.toPx()))
            }
        }
        Row {
            Meta(shortDate(start, l))
            Spacer(Modifier.weight(1f))
            Meta(l.label("today", "сегодня"))
        }
        // The cells are small, so the same days can also be walked one by one with full-size buttons.
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.ArrowLeft, l.label("Previous day", "Предыдущий день"), { chosenValue-- }, enabled = chosenValue > start)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
                val day = remember(attempts, chosenValue) { AnswerHistory.day(attempts, chosenValue, ZoneId.systemDefault()) }
                Text(shortDate(chosenValue, l), style = StudyType.Strong, color = c.ink)
                Text(listOfNotNull(
                    rhythm.secondsByDay[chosenValue]?.let { minutes(StudyRhythm.minutes(it), l) },
                    if (day.answers > 0) l.answers(day.answers) else null,
                    if (day.checked > 0) l.label("${day.correct} of ${day.checked} correct", "верно ${day.correct} из ${day.checked}") else null,
                    if (day.skipped > 0) l.label("${day.skipped} skipped", "пропущено: ${day.skipped}") else null,
                ).joinToString(", ").ifEmpty { l.label("No study on this day", "В этот день занятий не было") }, style = StudyType.Small, color = c.inkSoft, textAlign = TextAlign.Center)
            }
            GlyphButton(Glyph.ArrowRight, l.label("Next day", "Следующий день"), { chosenValue++ }, enabled = chosenValue < rhythm.today)
        }
        if (longest > 1) Text(l.label("Longest run: ", "Самая длинная серия: ") + l.days(longest), style = StudyType.Small, color = c.inkSoft)
    }
}

@Composable
private fun HistoryRow(s: StudyUiState, attempt: Attempt, openRevision: (String) -> Unit, openAttempt: () -> Unit) {
    val l = s.language
    val c = Study.colors
    var openValue by rememberSaveable(attempt.id) { mutableStateOf(false) }
    val recordings = attempt.recordingPaths.ifEmpty { listOfNotNull(attempt.recordingPath) }
    val feedback = remember(s.feedback, attempt.id) { s.feedback.filter { it.attemptId == attempt.id } }
    val writing = attempt.correct == null && attempt.answer.isNotBlank() && attempt.errorType != "SKIPPED" &&
        (attempt.skillId == "ielts_writing" || s.pack?.exercises?.any {
            it.id == attempt.exerciseId && it.exam == attempt.exam && it.type == ExerciseType.WRITING
        } == true)
    val versions = remember(s.revisions, attempt.workId) { s.revisions.values.count { it.saved && it.workId == (attempt.workId ?: "attempt:${attempt.id}") } }
    Column {
        val outcome = when (attempt.correct) {
            true -> l.label("Correct", "Верно")
            false -> l.label("Not correct", "Неверно")
            null -> if (attempt.errorType == "SKIPPED") l.label("Skipped", "Пропущено") else l.label("Saved for review", "Сохранено для разбора")
        }
        Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(12.dp), c.paper) { openValue = !openValue }.semantics {
            stateDescription = outcome
            if (openValue) collapse { openValue = false; true } else expand { openValue = true; true }
        }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(when (attempt.correct) { true -> Glyph.Check; false -> Glyph.Cross; null -> Glyph.Dot },
                tint = when (attempt.correct) { true -> c.good; false -> c.bad; null -> c.inkSoft }, size = 20.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(s.pack?.skills?.find { it.id == attempt.skillId }?.title?.text(l) ?: attempt.skillId, style = StudyType.Strong.copy(fontSize = 15.sp), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(attempt.answer.studyText().ifBlank { if (recordings.isNotEmpty()) l.label("Recorded reply", "Аудиоответ") else l.label("Skipped", "Пропущено") }, style = StudyType.Small.copy(fontSize = 13.sp), color = c.inkSoft,
                    maxLines = if (openValue) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(duration(attempt.elapsedSeconds, l), style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
                val flags = listOfNotNull(if (attempt.hintsUsed > 0) l.label("hint", "подск.") else null, if (attempt.isRepeat) l.label("repeat", "повтор") else null)
                if (flags.isNotEmpty()) Meta(flags.joinToString(", "), color = c.inkSoft)
            }
        }
        AnimatedVisibility(openValue, enter = expandVertically(StudyMotion.size) + fadeIn(StudyMotion.fade(180, 40)),
            exit = shrinkVertically(StudyMotion.size) + fadeOut(StudyMotion.fade(100))) { Column(Modifier.padding(start = 34.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyButton(l.label("Open question, key and explanation", "Открыть задание, ключ и объяснение"), openAttempt, tone = Tone.Quiet, compact = true, arrow = true)
            if (writing) StudyButton(if (versions > 1) l.label("Revisions: $versions", "Версий: $versions") else l.label("Check and revise", "Проверить и доработать"),
                { openRevision(attempt.id) }, tone = Tone.Quiet, compact = true, arrow = true)
            if (recordings.isNotEmpty()) {
                val player = remember { RecordingPlayback() }
                StopPlaybackOnLeave(player)
                recordings.forEachIndexed { index, path ->
                    StudyButton(l.label("Recording ${index + 1}", "Запись ${index + 1}"), { player.play(File(path)) }, tone = Tone.Quiet, compact = true, glyph = Glyph.Play)
                }
            }
            feedback.forEach { item ->
                MarginNote(rule = c.inkSoft) {
                    Meta(if (item.source == "LOCAL_AI") l.label("Local AI feedback for practice only", "Отзыв локального ИИ только для тренировки") else l.label("External feedback", "Внешний отзыв"))
                    SelectionContainer { Text(item.text, style = StudyType.Small, color = c.ink) }
                }
            }
        } }
        Hairline()
    }
}
