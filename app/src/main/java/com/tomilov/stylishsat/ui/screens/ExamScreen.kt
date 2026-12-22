package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ExamOption(val kind: PaperKind, val sections: List<ExamPapers.SatSection>, val title: String, val detail: String, val availability: String, val ready: Boolean)

/** Timed papers under exam conditions, kept apart from Today's route. Raw counts and time only. */
@Composable
fun ExamScreen(s: StudyUiState, vm: StudyViewModel, openPaper: (String) -> Unit,
    launchPaper: (() -> String?) -> Unit) {
    val l = s.language
    val c = Study.colors
    val pack = s.pack ?: return
    val active = s.paper
    val options = remember(pack, s.attempts, s.papers, s.exam, l) { examOptions(pack, s.attempts, s.exposure, s.exam, l) }
    // A section left without any answer has nothing to come back to; a paper still shows that it was started.
    val (sections, past) = remember(s.papers, s.exam) { s.papers.values.filter { it.exam == s.exam && !it.active }.sortedByDescending { it.finishedAt ?: it.startedAt }
        .partition { it.kind == PaperKind.SECTION }.let { (sections, papers) -> sections.filter { it.finished || it.unmarkedAnswers().isNotEmpty() } to papers } }
    var startValue by rememberSaveable { mutableStateOf<String?>(null) }
    var leaveValue by rememberSaveable { mutableStateOf(false) }
    var allSectionsValue by rememberSaveable { mutableStateOf(false) }
    val asked = options.firstOrNull { it.title == startValue }?.takeIf { active == null && it.ready }
    // Counting a whole paper takes a moment on a slow phone, so it does not hold up the tap.
    val outline by produceState<List<PaperPart>?>(null, asked) {
        value = null
        if (asked != null) value = withContext(Dispatchers.Default) { ExamPapers.outline(asked.kind, asked.sections, pack, s.attempts, s.exposure) }
    }
    if (asked != null) outline?.let { parts ->
        PaperStartSheet(asked.title, parts, l, { startValue = null; launchPaper { vm.sittings.startExam(asked.kind, asked.sections) } }) { startValue = null }
    }
    if (leaveValue && active != null) LeavePaperDialog(active, l, { leaveValue = false; vm.sittings.abandonPaper(active.id) }) { leaveValue = false }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenTitle(l.label("Exam mode", "Экзамен")) }
        item {
            Text(l.label("Full papers under exam timing, apart from your daily route. Answers count as ordinary evidence, overtime included. You get raw counts and time — no scaled SAT score and no IELTS band, because nothing here is calibrated.",
                "Полные части с экзаменационным временем, отдельно от ежедневного маршрута. Ответы учитываются как обычные, в том числе сверх времени. Вы получаете число верных ответов и время — без шкального балла SAT и IELTS band: здесь ничего не откалибровано."),
                style = StudyType.Small, color = c.inkSoft)
        }
        if (active != null) item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.hero).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Meta(l.label("In progress", "В процессе"), color = c.onHeroSoft)
                Text(paperTitle(active, l), style = StudyType.Title, color = c.onHero)
                active.part?.let {
                    Text(paperPartTitle(it, l) + ", " + answeredCount(active, it, l), style = StudyType.Small, color = c.onHeroSoft)
                    pausedClock(active, it, l)?.let { time -> Text(time, style = StudyType.Small, color = c.onHero) }
                }
                StudyButton(l.label("Continue", "Продолжить"), { openPaper(active.id) }, Modifier.fillMaxWidth(), tone = Tone.Marker, arrow = true)
                Text(l.label("Leave without marking", "Выйти без проверки"), Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(50), c.hero) { leaveValue = true }
                    .heightIn(min = 44.dp).wrapContentSize(), style = StudyType.Button.copy(fontSize = 14.sp), color = c.onHeroSoft)
            }
        }
        items(options, key = { it.title }) { option ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(option.title, style = StudyType.Title.copy(fontSize = 18.sp), color = c.ink)
                Text(option.detail, style = StudyType.Small, color = c.ink)
                Meta(option.availability, color = if (option.ready) c.inkSoft else c.warn)
                StudyButton(l.label("Start", "Начать"), { startValue = option.title }, Modifier.fillMaxWidth(),
                    tone = Tone.Ink, compact = true, enabled = active == null && option.ready)
            }
        }
        if (active != null) item {
            Text(l.label("Finish or leave the paper in progress before starting another.", "Завершите или покиньте текущую часть, прежде чем начинать другую."), style = StudyType.Small, color = c.inkSoft)
        }
        item { SectionLabel(l.label("Past papers", "Прошлые попытки"), Modifier.padding(top = 16.dp), past.size.takeIf { it > 0 }?.toString()) }
        if (past.isEmpty()) item { Text(l.label("None yet.", "Пока нет."), style = StudyType.Body, color = c.inkSoft) }
        items(past, key = { it.id }) { run -> PastPaperRow(run, s.attempts, l) { openPaper(run.id) } }
        if (sections.isNotEmpty()) item { SectionLabel(l.label("Full sections", "Целые секции"), Modifier.padding(top = 16.dp), "${sections.size}") }
        items(if (allSectionsValue) sections else sections.take(SECTIONS_SHOWN), key = { it.id }) { run -> PastPaperRow(run, s.attempts, l) { openPaper(run.id) } }
        if (!allSectionsValue && sections.size > SECTIONS_SHOWN) item {
            StudyButton(l.label("Show all ${sections.size}", "Показать все: ${sections.size}"), { allSectionsValue = true }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
        }
    }
}

private const val SECTIONS_SHOWN = 5

/** The clock of a closed paper stands still, except in a break, which goes on. */
private fun pausedClock(run: PaperRun, part: PaperPart, l: Language): String? {
    val remaining = run.remaining(part) ?: return null
    return when {
        run.phase == PaperPhase.BREAK -> l.label("Break", "Перерыв")
        remaining > 0 -> l.label("${clock(remaining)} left, paused", "Осталось ${clock(remaining)}, пауза")
        run.timeUp(part) -> l.label("Time's up", "Время вышло")
        else -> l.label("Working past the clock", "Работа сверх времени")
    }
}

/** A finished or left sitting with its recorded marks. It opens the results again. */
@Composable
internal fun PastPaperRow(run: PaperRun, history: List<Attempt>, l: Language, open: () -> Unit) {
    val c = Study.colors
    val day = Instant.ofEpochMilli(run.finishedAt ?: run.startedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    val summary = remember(run, history, l) { run.summary(history, l) }
    Column {
        Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(16.dp), c.paper, onClick = open).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(paperTitle(run, l), style = StudyType.Strong, color = c.ink)
                Meta(shortDate(day, l) + if (run.abandoned) l.label(", left unmarked", ", без проверки") else "")
                if (summary.isNotBlank()) Text(summary, style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
            }
            GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
        }
        Hairline()
    }
}

private fun examOptions(pack: ContentPack, attempts: List<Attempt>, exposure: PaperExposure, exam: Exam, l: Language): List<ExamOption> {
    fun unanswered(skills: List<String>) = pack.exercises.filter { item -> item.skillId in skills && item.split != ContentSplit.DIAGNOSTIC &&
        !StudyPlanner.openResponse(item) && !StudyPlanner.isFamiliar(item, pack, attempts) }
    /** A passage or recording shown in a paper left unmarked can still fill a part, but it is not new. */
    fun fresh(part: PaperPart): String = part.exercises.filter { it !in exposure }.distinctBy { it.sourceId }.size.let { new ->
        if (new == part.sourceIds.size) "" else l.label(", $new of them new", ", из них новых: $new") }
    return if (exam == Exam.SAT) {
        // Questions shown in a paper left unmarked can still fill a module, but they are not counted as new.
        val rwLeft = unanswered(ExamPapers.SatSection.RW.blueprint.map { it.first }); val rw = rwLeft.count { it !in exposure }
        val mathLeft = unanswered(ExamPapers.SatSection.MATH.blueprint.map { it.first }); val math = mathLeft.count { it !in exposure }
        val rwNeed = ExamPapers.SatSection.RW.questions * 2; val mathNeed = ExamPapers.SatSection.MATH.questions * 2
        listOf(
            ExamOption(PaperKind.SAT, ExamPapers.SatSection.entries, l.label("Digital SAT: full paper", "Digital SAT: полный вариант"),
                l.label("Reading and Writing: 2 modules × 27 questions × 32 min. 10-minute break. Math: 2 modules × 22 questions × 35 min, calculator allowed throughout. The second module of each section is harder or easier depending on your first module.",
                    "Reading and Writing: 2 модуля × 27 вопросов × 32 мин. Перерыв 10 мин. Math: 2 модуля × 22 вопроса × 35 мин, калькулятор разрешён всё время. Второй модуль каждого раздела сложнее или легче в зависимости от первого."),
                l.label("New questions: R&W $rw of $rwNeed needed, Math $math of $mathNeed", "Новых вопросов: R&W $rw из $rwNeed, Math $math из $mathNeed"), rwLeft.isNotEmpty() && mathLeft.isNotEmpty()),
            ExamOption(PaperKind.SAT, listOf(ExamPapers.SatSection.RW), l.label("SAT: Reading and Writing", "SAT: Reading and Writing"),
                l.label("2 modules × 27 questions × 32 min, second module chosen from the first.", "2 модуля × 27 вопросов × 32 мин, второй модуль выбирается по первому."),
                l.label("New questions: $rw of $rwNeed", "Новых вопросов: $rw из $rwNeed"), rwLeft.isNotEmpty()),
            ExamOption(PaperKind.SAT, listOf(ExamPapers.SatSection.MATH), l.label("SAT: Math", "SAT: Math"),
                l.label("2 modules × 22 questions × 35 min, calculator allowed, second module chosen from the first.", "2 модуля × 22 вопроса × 35 мин, калькулятор разрешён, второй модуль выбирается по первому."),
                l.label("New questions: $math of $mathNeed", "Новых вопросов: $math из $mathNeed"), mathLeft.isNotEmpty()),
        )
    } else {
        val reading = ExamPapers.ieltsReading(pack, attempts, exposure)
        val listening = ExamPapers.ieltsListening(pack, attempts, exposure)
        val writing = ExamPapers.ieltsWriting(pack, attempts, exposure)
        listOf(
            ExamOption(PaperKind.IELTS_READING, emptyList(), "IELTS Academic Reading",
                l.label("60 minutes for 40 questions across the passages. Move freely between passages; no extra transfer time.", "60 минут на 40 вопросов по текстам. Между текстами можно переходить; дополнительного времени на перенос нет."),
                reading?.let { part -> l.plural(part.sourceIds.size, "passage", "passages", "текст", "текста", "текстов") + fresh(part) + ", " + l.questions(part.exercises.size) }
                    ?: l.label("No new passages remain", "Новых текстов не осталось"), reading != null),
            ExamOption(PaperKind.IELTS_LISTENING, emptyList(), "IELTS Listening",
                l.label("Four recordings, each played once without pausing, then 10 minutes to transfer and check answers.", "Четыре записи, каждая звучит один раз без паузы, затем 10 минут на перенос и проверку ответов."),
                listening?.let { part -> l.plural(part.audioPaths.size, "recording", "recordings", "запись", "записи", "записей") + fresh(part) + ", " + l.questions(part.exercises.size) }
                    ?: l.label("No new recordings remain", "Новых записей не осталось"), listening != null),
            ExamOption(PaperKind.IELTS_WRITING, emptyList(), "IELTS Academic Writing",
                l.label("Task 1 in 20 minutes, then Task 2 in 40 minutes. Saved for your own checklist review; no band is given.", "Task 1 за 20 минут, затем Task 2 за 40 минут. Сохраняется для проверки по вашему списку; band не выставляется."),
                if (writing.size == 2) l.label("Two tasks ready", "Готовы два задания") else l.label("No complete set of tasks", "Нет полного набора заданий"), writing.size == 2),
        )
    }
}
