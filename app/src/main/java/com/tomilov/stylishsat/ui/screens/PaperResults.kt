package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** Raw counts, time and every answer of a finished sitting, and whatever was typed but never marked. */
@Composable
internal fun ColumnScope.PaperResults(s: StudyUiState, run: PaperRun, openRevision: (String) -> Unit, openAttempt: (String, List<String>) -> Unit, close: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val window = studyWindow
    val outcomes = remember(run, s.attempts) { PaperScoring.recorded(run, s.attempts) }
    val all = remember(outcomes) { outcomes.values.flatten() }
    val raw = remember(all) { PaperScoring.raw(all) }
    val unmarked = remember(run) { run.unmarkedAnswers() }
    val missed = raw.closed - raw.correct
    var missedOnlyValue by rememberSaveable(run.id) { mutableStateOf(true) }
    val missedOnly = missedOnlyValue && missed > 0
    val shown = remember(outcomes, missedOnly) {
        outcomes.mapValues { (_, items) -> items.filter { !StudyPlanner.openResponse(it.exercise) && (!missedOnly || it.correct != true) } }
    }
    // A question opens inside the list it was chosen from, so the next answer there is the next one here.
    val order = remember(shown) { shown.values.flatten().mapNotNull { it.attempt?.id } }
    // Players outlive the rows of a lazy list, so a recording goes on while its transcript is scrolled away.
    val players = outcomes.keys.flatMap { it.audioPaths }.associateWith { path -> key(path) { rememberClipPlayer(path) } }
    Row(Modifier.fillMaxWidth().heightIn(min = if (window.short) 48.dp else 56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(Glyph.Close, l.label("Close", "Закрыть"), close)
        Text(paperTitle(run, l), Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() }, style = StudyType.Strong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().then(if (window.short) Modifier.navigationBarsPadding() else Modifier), contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        block("summary") {
            ResultSummary(run, outcomes, raw, l)
            if (outcomes.isEmpty() && unmarked.isEmpty()) Text(l.label("No answers were entered.", "Ответы не вводились."), style = StudyType.Body, color = c.ink)
        }
        outcomes.forEach { (part, items) ->
            block("part:${part.id}") { PartSummary(s, run, part, items, openRevision) }
            val breakdown = breakdown(items)
            if (breakdown.isNotEmpty()) block("skills:${part.id}") { SkillCounts(s, breakdown) }
        }
        if (raw.closed > 0) block("filter") {
            SectionLabel(l.label("Questions and keys", "Вопросы и ключи"), Modifier.padding(top = 8.dp))
            if (missed > 0) Segmented(listOf(true to l.label("Only mistakes: $missed", "Только ошибки: $missed"), false to l.label("All: ${raw.closed}", "Все: ${raw.closed}")),
                missedOnly, { missedOnlyValue = it }, Modifier.fillMaxWidth(), fill = true)
        }
        shown.filterValues { it.isNotEmpty() }.forEach { (part, items) ->
            val numbers = Sections.numbers(part.exercises)
            if (outcomes.size > 1) block("questions:${part.id}") { Meta(paperPartTitle(part, l), Modifier.semantics { heading() }, color = c.ink) }
            items(items, key = { "answer:${part.id}:${it.exercise.versionKey}" }) { outcome ->
                Box(Modifier.contentWidth()) {
                    ResultRow(outcome, numbers.getValue(outcome.exercise.id), run.itemSeconds[outcome.exercise.versionKey], part.oneAtATime, l,
                        outcome.attempt?.id?.let { id -> { openAttempt(id, order) } })
                }
            }
        }
        // After marking, each recording can be replayed with speed, loop and clickable transcript times.
        outcomes.keys.forEach { part ->
            part.audioPaths.forEachIndexed { index, path ->
                block("recording:$path") { Replay(players.getValue(path), part, path, index, l) }
            }
        }
        unmarked.forEach { (part, answers) -> block("unmarked:${part.id}") { UnmarkedAnswers(part, answers, l) } }
    }
    if (!window.short) PaperActions { StudyButton(l.label("Done", "Готово"), close, Modifier.fillMaxWidth(), arrow = true) }
}

private fun LazyListScope.block(key: String, content: @Composable ColumnScope.() -> Unit) =
    item(key = key) { Column(Modifier.contentWidth(), Arrangement.spacedBy(12.dp), content = content) }

@Composable
private fun ResultSummary(run: PaperRun, outcomes: Map<PaperPart, List<PaperScoring.Outcome>>, raw: PaperScoring.Raw, l: Language) {
    val c = Study.colors
    val seconds = outcomes.keys.sumOf { run.elapsed(it) + run.transferElapsed(it) }
    Meta(when {
        run.abandoned -> l.label("Left without marking", "Завершено без проверки")
        run.kind == PaperKind.SECTION -> (if (run.strict) l.label("Exam conditions", "Экзаменационный режим") else l.label("Section practice", "Практика секции")) + ": " + l.label("marked", "проверено")
        else -> l.label("Exam mode (uncalibrated)", "Экзаменационный режим (без калибровки)")
    }, color = c.ink)
    if (raw.closed > 0) {
        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
            Text("${raw.correct}", style = StudyType.Display.copy(fontSize = 96.sp, lineHeight = 90.sp), color = c.ink)
            Text("/${raw.closed}", Modifier.padding(bottom = 12.dp), style = StudyType.Display.copy(fontSize = 40.sp, lineHeight = 40.sp), color = c.inkFaint)
        }
        MarkedText(l.label("raw correct", "верных ответов"), StudyType.Title)
    }
    if (outcomes.isNotEmpty()) {
        Row(Modifier.fillMaxWidth()) {
            Stat(clock(seconds), l.label("working time", "время работы"))
            Stat("${raw.answered}/${outcomes.values.sumOf { it.size }}", l.label("answered", "отвечено"))
        }
        Text(if (run.kind == PaperKind.SECTION) l.label("A raw count of this section only. It is not an IELTS band.", "Только число верных ответов в этой секции. Это не IELTS band.")
            else l.label("Raw counts and time only. No scaled SAT score or IELTS band is calculated, and the independent accuracy in Progress stays a training indicator.",
                "Только число верных ответов и время. Шкальный балл SAT или IELTS band не рассчитываются, а точность без подсказок в «Прогрессе» остаётся учебным показателем."),
            style = StudyType.Small, color = c.inkSoft)
    }
    if (run.overtimeParts.isNotEmpty()) Text(l.label("You kept working past a clock. The extra time is included; those answers count as usual.",
        "Вы продолжили после окончания времени. Дополнительное время учтено; эти ответы засчитаны как обычно."), style = StudyType.Small, color = c.inkSoft)
    SkippedStages(run, l)
    if (run.abandoned && run.plannedStages.isNotEmpty()) Text(l.label("Not started: ${run.plannedStages.joinToString("; ") { stageTitle(it, l) }}.",
        "Не начато: ${run.plannedStages.joinToString("; ") { stageTitle(it, l) }}."), style = StudyType.Small, color = c.inkSoft)
}

@Composable
private fun PartSummary(s: StudyUiState, run: PaperRun, part: PaperPart, items: List<PaperScoring.Outcome>, openRevision: (String) -> Unit) {
    val l = s.language
    val c = Study.colors
    val raw = PaperScoring.raw(items)
    Hairline()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(paperPartTitle(part, l), Modifier.weight(1f).semantics { heading() }, style = StudyType.Title.copy(fontSize = 18.sp), color = c.ink)
        if (raw.closed > 0) Text("${raw.correct}/${raw.closed}", style = StudyType.Numeral.copy(fontSize = 24.sp, lineHeight = 26.sp), color = c.ink)
    }
    val sources = part.sourceIds
    Meta(listOfNotNull(
        part.timeLimitSeconds?.let { l.label("${clock(run.elapsed(part))} of ${clock(it)}", "${clock(run.elapsed(part))} из ${clock(it)}") } ?: clock(run.elapsed(part)),
        if (part.transferSeconds > 0) l.label("check time ${clock(run.transferElapsed(part))}", "проверка ${clock(run.transferElapsed(part))}") else null,
        if (part.id in run.overtimeParts) l.label("overtime", "сверх времени") else null,
        when (part.route) {
            ModuleRoute.HIGHER -> l.label("harder second module", "более сложный второй модуль")
            ModuleRoute.LOWER -> l.label("easier second module", "более лёгкий второй модуль")
            null -> null
        },
        if (part.shortfall > 0) l.label("${part.shortfall} short of standard length", "короче стандарта на ${part.shortfall}") else null,
    ).joinToString(", "), maxLines = 4)
    if (sources.size > 1 && sources.any { it in run.sourceSeconds }) Meta(sources.mapIndexedNotNull { index, id ->
        run.sourceSeconds[id]?.let { "${sourceLabel(part, index, l)}: ${clock(it)}" } }.joinToString(", "), maxLines = 4)
    if (part.route != null) Text(l.label("Routed by a practice rule (${(ExamPapers.HIGHER_ROUTE_SHARE * 100).toInt()}% correct in module 1), not the official adaptive design.",
        "Маршрут выбран учебным правилом (${(ExamPapers.HIGHER_ROUTE_SHARE * 100).toInt()}% верных в модуле 1), а не официальной адаптивной схемой."), style = StudyType.Small, color = c.inkSoft)
    items.filter { StudyPlanner.openResponse(it.exercise) }.forEach { outcome ->
        Text(essaySummary(outcome.answer, outcome.exercise.minWords, l), style = StudyType.Body, color = c.ink)
        val attempt = outcome.attempt
        if (attempt != null && outcome.answer.isNotBlank()) StudyButton(l.label("Check against the task and revise", "Сверить с заданием и доработать"),
            { openRevision(attempt.id) }, Modifier.fillMaxWidth(), tone = Tone.Ink, compact = true, arrow = true)
    }
}

/** Raw counts by SAT skill or by the kind of IELTS question. A blank is not a wrong answer, so it is named apart. */
@Composable
private fun SkillCounts(s: StudyUiState, counts: List<Breakdown>) {
    val l = s.language
    val c = Study.colors
    Block(padding = 16.dp, spacing = 8.dp) {
        Meta(if (counts.any { it.format != null }) l.label("By question type", "По типам заданий") else l.label("By skill", "По навыкам"), Modifier.semantics { heading() }, color = c.ink)
        counts.forEach { count ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
                Text(count.format?.let { formatLabel(it, l) } ?: s.pack?.skills?.firstOrNull { it.id == count.skillId }?.title?.text(l) ?: count.skillId,
                    Modifier.weight(1f), style = StudyType.Small, color = c.ink)
                if (count.skipped > 0) Text(l.label("blank: ${count.skipped}", "без ответа: ${count.skipped}"), style = StudyType.Small, color = c.inkSoft)
                Text("${count.correct}/${count.total}", style = StudyType.Mono, color = c.ink)
            }
        }
    }
}

/** One marked question. Module questions share a few prompts, so a line of the passage tells them apart. */
@Composable
private fun ResultRow(outcome: PaperScoring.Outcome, number: Int, seconds: Int?, module: Boolean, l: Language, open: (() -> Unit)?) {
    val c = Study.colors
    val exercise = outcome.exercise
    val surface = if (open == null) Modifier else Modifier.tapSurface(RoundedCornerShape(16.dp), c.paper, onClickLabel = l.label("Open the question", "Открыть вопрос"), onClick = open)
    Row(Modifier.fillMaxWidth().then(surface).padding(vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
        QuestionNumber(number, when (outcome.correct) { true -> Mark.Right; false -> Mark.Wrong; null -> Mark.Todo })
        Column(Modifier.weight(1f).padding(top = 3.dp), Arrangement.spacedBy(6.dp)) {
            Text(exercise.prompt.studyText(), style = StudyType.Small.copy(fontSize = 15.sp, lineHeight = 21.sp), color = c.ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (module) exercise.passage?.let { Text(it, style = StudyType.Reading.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            AnswerPair(l.label("You", "Вы"), if (outcome.answer.isBlank()) l.label("(blank)", "(пусто)") else optionLabel(exercise, outcome.answer), wrong = outcome.correct?.not())
            if (exercise.acceptedAnswers.isNotEmpty()) AnswerPair(l.label("Key", "Ключ"), exercise.acceptedAnswers.joinToString(" / ") { optionLabel(exercise, it) }, wrong = false)
            Text(exercise.explanation.text(l).studyText(), style = StudyType.Small, color = c.inkSoft)
            seconds?.let { Meta(l.label("time: ${duration(it, l)}", "время: ${duration(it, l)}")) }
        }
        if (open != null) GlyphIcon(Glyph.ChevronRight, Modifier.padding(top = 5.dp), tint = c.inkSoft, size = 18.dp)
    }
}

@Composable
private fun Replay(clip: ClipPlayer, part: PaperPart, path: String, index: Int, l: Language) {
    val item = part.exercises.first { it.audioAssetPath == path }
    Disclosure(if (part.audioPaths.size > 1) l.label("Replay and transcript: part ${index + 1}", "Повтор и транскрипт: часть ${index + 1}") else l.label("Replay and transcript", "Повтор и транскрипт"), null) {
        PracticePlayer(clip, l, l.label("Tap a time to replay that part.", "Нажмите на время, чтобы переслушать фрагмент."))
        if (item.transcriptSegments.isNotEmpty()) TranscriptTimes(clip, item.transcriptSegments, l)
        else item.transcript?.let { SelectionContainer { Text(it, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 25.sp), color = Study.colors.ink) } }
    }
}

/** What was typed in a part that was never submitted. It has no marks, and an essay can be copied out. */
@Composable
private fun UnmarkedAnswers(part: PaperPart, answers: List<NumberedAnswer>, l: Language) {
    val c = Study.colors
    Hairline()
    Text(paperPartTitle(part, l), Modifier.semantics { heading() }, style = StudyType.Title.copy(fontSize = 18.sp), color = c.ink)
    Meta(l.label("Saved, not marked", "Сохранено без проверки"), color = c.warn)
    answers.forEach { (number, exercise, answer) ->
        if (StudyPlanner.openResponse(exercise)) {
            Text(exercise.prompt.studyText(), style = StudyType.Small, color = c.inkSoft)
            SelectionContainer { Text(answer, style = StudyType.Reading.copy(fontSize = 16.sp, lineHeight = 25.sp), color = c.ink) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(l.words(AnswerChecker.wordCount(answer)), style = StudyType.Mono, color = c.inkSoft)
                CopyButton(answer, l)
            }
        } else Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(10.dp)) {
            QuestionNumber(number)
            Column(Modifier.weight(1f).padding(top = 3.dp)) {
                Text(exercise.prompt.studyText(), style = StudyType.Small, color = c.inkSoft, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(optionLabel(exercise, answer), style = StudyType.Strong, color = c.ink)
            }
        }
    }
}
