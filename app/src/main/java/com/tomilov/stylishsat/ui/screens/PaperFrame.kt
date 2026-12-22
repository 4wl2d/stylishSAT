package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType

/** Room for words beside the controls. Narrow windows and large text keep the controls and drop the words. */
@Composable
@ReadOnlyComposable
internal fun roomy(width: Int): Boolean = studyWindow.width.value / LocalDensity.current.fontScale >= width

/**
 * Header and time-up notice, both outside the scrolling content. [count] opens the question list of a sheet. In a short window a view
 * puts its own bar in place of the title and its main [actions] beside the clock, so nothing else has to be stacked.
 */
@Composable
internal fun PaperTop(page: PaperPage, count: (() -> Unit)? = null, bar: (@Composable RowScope.() -> Unit)? = null, actions: (@Composable RowScope.() -> Unit)? = null) {
    val l = page.l
    val c = Study.colors
    val run = page.run
    val part = page.part
    var menuValue by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = if (studyWindow.short) 48.dp else 56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(Glyph.Close, l.label("Close and keep answers", "Закрыть с сохранением"), page.close)
        when {
            bar != null -> bar()
            roomy(if (count == null) 340 else 380) -> Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(paperTitle(run, l), Modifier.semantics { heading() }, style = StudyType.Strong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Meta(paperStatus(run, part, l), maxLines = 1)
            }
            else -> Spacer(Modifier.weight(1f))
        }
        if (count != null) {
            val answered = run.answered(part)
            val total = part.exercises.size
            Row(Modifier.tapSurface(RoundedCornerShape(50), c.sunken, onClick = count)
                .semantics { contentDescription = l.label("Questions, $answered of $total answered", "Вопросы, отвечено $answered из $total") }
                .heightIn(min = 44.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Text("$answered/$total", style = StudyType.Mono, color = c.ink, maxLines = 1)
                if (roomy(340)) GlyphIcon(Glyph.ChevronDown, tint = c.inkSoft, size = 14.dp)
            }
        }
        if (run.phase != PaperPhase.BREAK) HeaderClock(page)
        actions?.invoke(this)
        Box {
            GlyphButton(Glyph.More, l.label("More", "Ещё"), { menuValue = true })
            DropdownMenu(menuValue, { menuValue = false }, containerColor = c.raised) {
                DropdownMenuItem(text = { Text(l.label("Leave without marking", "Выйти без проверки"), style = StudyType.Body) },
                    onClick = { menuValue = false; page.leave() })
            }
        }
    }
    if (page.timeUp) TimeUpNotice(page)
}

private fun paperStatus(run: PaperRun, part: PaperPart, l: Language): String = when {
    run.phase == PaperPhase.BREAK -> l.label("Break", "Перерыв")
    part.oneAtATime -> paperPartTitle(part, l) + ", " + answeredCount(run, part, l)
    run.kind == PaperKind.IELTS_WRITING -> paperPartTitle(part, l)
    run.strict -> l.label("Exam conditions", "Экзаменационный режим")
    else -> l.label("Section practice", "Практика секции")
}

internal fun answeredCount(run: PaperRun, part: PaperPart, l: Language): String =
    l.label("${run.answered(part)}/${part.exercises.size} answered", "отвечено ${run.answered(part)}/${part.exercises.size}")

/** The digits of the running clock: time left, time over the limit, or time spent on an untimed part. */
@Composable
internal fun PaperClock(run: PaperRun, part: PaperPart) {
    val c = Study.colors
    val remaining = run.remaining(part)
    val (text, color) = when {
        remaining == null -> clock(run.elapsed(part)) to c.inkSoft
        remaining >= 0 -> clock(remaining) to if (remaining <= 60 && run.phase != PaperPhase.BREAK) c.bad else c.ink
        else -> "+" + clock(-remaining) to c.warn
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(Glyph.Clock, tint = color, size = 15.dp)
        Spacer(Modifier.width(4.dp))
        Text(text, style = StudyType.Mono, color = color, maxLines = 1)
    }
}

/** A tap puts the clock away and brings it back. A screen reader hears the time in words when it stops here, never on every tick. */
@Composable
internal fun HeaderClock(page: PaperPage) {
    val l = page.l
    val c = Study.colors
    val remaining = page.run.remaining(page.part)
    val hidden = clockHidden(page.hideClock, remaining)
    val spoken = when {
        hidden -> l.label("Time is hidden", "Время скрыто")
        remaining == null -> l.label("Time spent: ", "Прошло: ") + clockWords(page.run.elapsed(page.part), l)
        remaining >= 0 -> l.label("Time left: ", "Осталось: ") + clockWords(remaining, l)
        else -> l.label("Over the limit: ", "Сверх времени: ") + clockWords(-remaining, l)
    }
    // The last five minutes always show, so there is nothing to switch then.
    val tap = if (clockHidden(true, remaining)) Modifier.tapSurface(RoundedCornerShape(50), c.paper,
        onClickLabel = if (hidden) l.label("Show time", "Показать время") else l.label("Hide time", "Скрыть время")) {
        page.vm.changeSettings { it.copy(hideClock = !it.hideClock) }
    } else Modifier.semantics(mergeDescendants = true) {}
    Box(tap.semantics { contentDescription = spoken }.heightIn(min = 44.dp).widthIn(min = 44.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        if (hidden) GlyphIcon(Glyph.Clock, tint = c.inkSoft, size = 18.dp) else PaperClock(page.run, page.part)
    }
}

/** Stays in sight on every tab and page until the learner submits or goes on, because the answers are locked until then. */
@Composable
private fun TimeUpNotice(page: PaperPage) {
    val l = page.l
    val c = Study.colors
    val window = studyWindow
    val title = @Composable {
        Text(l.label("Time's up. Your answers are saved.", "Время вышло. Ответы сохранены."), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = if (window.short) StudyType.Strong else StudyType.Title, color = c.ink)
    }
    val buttons: @Composable RowScope.(Modifier) -> Unit = { modifier ->
        StudyButton(l.label("Submit", "Сдать"), page.submit, modifier, compact = true)
        StudyButton(l.label("Keep working", "Продолжить"), { page.vm.sittings.paperOvertime(page.run.id) }, modifier, tone = Tone.Line, compact = true)
    }
    val block = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(c.badSoft)
    if (window.short) Row(block.padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { title() }
        buttons(Modifier)
    } else Column(block.heightIn(max = window.height / 2).verticalScroll(rememberScrollState()).padding(14.dp), Arrangement.spacedBy(8.dp)) {
        title()
        Text(l.label("If you keep working, the extra time is recorded and your answers still count as independent evidence.",
            "Если продолжить, дополнительное время запишется, а ответы засчитаются как самостоятельные."), style = StudyType.Small, color = c.ink)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { buttons(Modifier.weight(1f)) }
    }
}

/** The content between the pinned bars. Short messages are drawn over it, so a warning never moves an option from under a finger. */
@Composable
internal fun ColumnScope.PaperBody(page: PaperPage, content: @Composable () -> Unit) {
    val c = Study.colors
    Box(Modifier.weight(1f).fillMaxWidth()) {
        content()
        AnimatedContent(page.strip, Modifier.align(Alignment.TopCenter), transitionSpec = { fadeIn(StudyMotion.fade(160)) togetherWith fadeOut(StudyMotion.fade(160)) },
            contentAlignment = Alignment.TopCenter, label = "strip") { text ->
            if (text != null) Text(text, Modifier.padding(8.dp).clip(RoundedCornerShape(50)).background(c.ink).semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 18.dp, vertical = 10.dp), style = StudyType.Button.copy(fontSize = 14.sp), color = c.paper)
        }
    }
}

/** One scrolling column of readable width. Without a bar below, as in a short window, it also clears the navigation bar. */
@Composable
internal fun PaperPane(scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll).then(if (studyWindow.short) Modifier.navigationBarsPadding() else Modifier)
        .padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 28.dp).contentWidth(), Arrangement.spacedBy(18.dp), content = content)
}

/**
 * The source on the left and what is asked about it on the right, each with its own scroll. Without a [source] the content has the
 * whole width. Saved text is found again by its place in the page, so the content is called from one place in every window: a second
 * place would bring back the older text when the phone is turned.
 */
@Composable
internal fun PaperPanes(source: (@Composable () -> Unit)?, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        if (source != null) {
            Box(Modifier.weight(1f)) { source() }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Study.colors.line))
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
internal fun PaperActions(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Study.colors.paper).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).contentWidth(),
        Arrangement.spacedBy(8.dp), content = content)
}

internal fun submitLabel(run: PaperRun, part: PaperPart, l: Language): String = when {
    run.kind == PaperKind.SECTION && !run.strict -> l.label("Check answers", "Проверить ответы")
    run.kind == PaperKind.SECTION -> l.label("Submit section", "Сдать секцию")
    part.oneAtATime -> l.label("Submit module", "Сдать модуль")
    else -> l.label("Submit ${paperPartTitle(part, l)}", "Сдать: ${paperPartTitle(part, l)}")
}

internal fun shortSubmitLabel(run: PaperRun, l: Language): String = if (run.strict) l.label("Submit", "Сдать") else l.label("Check", "Проверить")

/** The last look before a part closes for good. The clock keeps running behind it. */
@Composable
internal fun SubmitDialog(run: PaperRun, part: PaperPart, l: Language, jump: (Int) -> Unit, submit: () -> Unit, dismiss: () -> Unit) {
    val c = Study.colors
    val work = run.openWork(part)
    val remaining = run.remaining(part)
    val first = (work.blank + work.unreadable).minOrNull()
    val essay = part.exercises.singleOrNull()?.takeIf(StudyPlanner::openResponse)
    val lines = buildList {
        if (essay != null) add(essaySummary(run.answers[essay.versionKey].orEmpty(), essay.minWords, l))
        else if (work.blank.isNotEmpty()) add(l.label("Blank: ${numberRanges(work.blank)}. A blank is recorded as not answered.",
            "Без ответа: ${numberRanges(work.blank)}. Пустой ответ записывается как пропуск."))
        else add(l.label("Every question has an answer.", "Ответы есть на все вопросы."))
        if (work.unreadable.isNotEmpty()) add(l.label("Can't be read as a number: ${numberRanges(work.unreadable)}.", "Не читается как число: ${numberRanges(work.unreadable)}."))
        if (work.flagged.isNotEmpty() && essay == null) add(l.label("Marked for review: ${numberRanges(work.flagged)}.", "Отмечено: ${numberRanges(work.flagged)}."))
        if (remaining != null && remaining > 0) add(l.label("Time left: ${clock(remaining)}.", "Осталось: ${clock(remaining)}."))
        add(if (run.strict) l.label("You cannot return to this part after submitting.", "После сдачи вернуться к этой части нельзя.")
            else l.label("Answers cannot be changed after checking.", "После проверки изменить ответы нельзя."))
    }
    AlertDialog(onDismissRequest = dismiss, containerColor = c.paper,
        title = { Text(submitLabel(run, part, l) + "?", style = StudyType.Title, color = c.ink) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                lines.forEach { Text(it, style = StudyType.Body, color = c.ink) }
                if (first != null && essay == null && !run.timeUp(part)) StudyButton(l.label("Go to question $first", "К вопросу $first"), { jump(first - 1) }, tone = Tone.Quiet, compact = true)
            }
        },
        confirmButton = { TextButton(onClick = submit) { Text(shortSubmitLabel(run, l), style = StudyType.Button, color = c.ink) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l.label("Not yet", "Пока нет"), style = StudyType.Button, color = c.inkSoft) } })
}

/** Length against the task's own minimum. It says nothing about quality. */
internal fun essaySummary(text: String, minWords: Int?, l: Language): String {
    val count = l.words(AnswerChecker.wordCount(text))
    return if (minWords == null) "$count." else l.label("$count, the task asks for at least $minWords.", "$count, по заданию нужно не меньше $minWords.")
}

@Composable
internal fun LeavePaperDialog(run: PaperRun, l: Language, leave: () -> Unit, dismiss: () -> Unit) {
    val c = Study.colors
    AlertDialog(onDismissRequest = dismiss, containerColor = c.paper,
        title = { Text(l.label("Leave without marking?", "Выйти без проверки?"), style = StudyType.Title, color = c.ink) },
        text = {
            Text(listOfNotNull(
                if (run.submittedParts.isEmpty()) null else l.label("Parts you already submitted stay in your history.", "Уже сданные части останутся в истории."),
                l.label("The current part is not marked. What you typed stays on this device, and you can read it again on the Exam tab.",
                    "Текущая часть не проверяется. Введённые ответы останутся на устройстве, их можно перечитать на вкладке «Экзамен»."),
            ).joinToString(" "), style = StudyType.Body, color = c.ink)
        },
        confirmButton = { TextButton(onClick = leave) { Text(l.label("Leave", "Выйти"), style = StudyType.Button, color = c.bad) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l.label("Stay", "Остаться"), style = StudyType.Button, color = c.ink) } })
}

/** Says that a stage was left out, so a shorter paper is not taken for a finished one. */
@Composable
internal fun SkippedStages(run: PaperRun, l: Language) {
    if (run.skippedStages.isEmpty()) return
    val names = run.skippedStages.joinToString("; ") { stageTitle(it, l) }
    Text(l.label("Left out because no unseen questions remained: $names.", "Пропущено, потому что новых вопросов не осталось: $names."), style = StudyType.Small, color = Study.colors.warn)
}

@Composable
internal fun ColumnScope.BreakView(page: PaperPage) {
    val l = page.l
    val c = Study.colors
    val haptic = LocalHapticFeedback.current
    val left = (page.run.remaining(page.part) ?: 0).coerceAtLeast(0)
    val over = left == 0
    var knownValue by rememberSaveable(page.part.id) { mutableStateOf(over) }
    LaunchedEffect(over) {
        if (over && !knownValue) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        knownValue = over
    }
    val next = paperPartTitle(page.part, l)
    PaperTop(page)
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp).contentWidth(), Arrangement.spacedBy(if (studyWindow.short) 8.dp else 16.dp)) {
            Meta(l.label("Break before $next", "Перерыв перед: $next"), color = c.ink)
            Text(if (over) l.label("Break is over", "Перерыв закончился") else clock(left), if (over) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                style = if (over) StudyType.Headline else StudyType.Display, color = c.ink)
            Text(l.label("Stand up, drink some water and rest your eyes. The next module keeps its own clock and starts when you continue.",
                "Встаньте, выпейте воды и дайте отдых глазам. У следующего модуля свой таймер, он начнётся, когда вы продолжите."), style = StudyType.Body, color = c.inkSoft)
            SkippedStages(page.run, l)
        }
    }
    PaperActions { StudyButton(l.label("Continue to $next", "Продолжить: $next"), { page.vm.sittings.endBreak(page.run.id) }, Modifier.fillMaxWidth(), arrow = true) }
}
