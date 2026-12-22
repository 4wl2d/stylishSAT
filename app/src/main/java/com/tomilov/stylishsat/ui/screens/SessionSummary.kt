package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType

@Composable
internal fun FinishedStep(s: StudyUiState, session: StudySession, openAttempt: (String, List<String>) -> Unit, close: () -> Unit, again: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val rhythm = rememberRhythm(s)
    val attempts = remember(s.attempts, session) { session.roundAttempts(s.attempts) }
    val missed = remember(attempts) { attempts.filter { it.missed }.map { it.id } }
    val checked = attempts.count { it.correct != null }
    val right = attempts.count { it.correct == true }
    val seconds = attempts.sumOf { it.elapsedSeconds }
    val marks = remember(s.attempts, session) { sessionMarks(s, session) }
    // Finishing is worth a moment of celebration, once: not again after rotation or when the summary is reopened.
    var celebratedValue by rememberSaveable(session.id) { mutableStateOf(false) }
    val burst = remember(session.id) { session.id.takeIf { !celebratedValue && !session.stoppedEarly &&
        attempts.any { item -> item.correct == true || item.correct == null && item.errorType != "SKIPPED" } } }
    LaunchedEffect(session.id) { celebratedValue = true }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(burst) { if (burst != null) haptic.performHapticFeedback(HapticFeedbackType.Confirm) }
    Box(Modifier.fillMaxSize()) {
        StepFrame(actions = {
            if (!session.stoppedEarly)
                StudyButton(nextLabel(s, session), again, Modifier.fillMaxWidth().rise(6), tone = Tone.Marker, arrow = true)
            FlowRow(Modifier.fillMaxWidth().rise(7), maxItemsInEachRow = 2, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (missed.isNotEmpty()) StudyButton(l.label("Review missed", "Разобрать ошибки") + ": ${missed.size}", { openAttempt(missed.first(), missed) },
                    Modifier.weight(1.5f), tone = Tone.Quiet)
                StudyButton(l.label("Done", "Готово"), close, Modifier.weight(1f), tone = Tone.Line)
            }
        }) {
            Meta(when {
                session.stoppedEarly -> l.label("Saved for later", "Сохранено на потом")
                session.mode == ContentSplit.DIAGNOSTIC && !s.profile.diagnosticCompleted -> l.label("Diagnostic checkpoint", "Часть диагностики")
                !s.exam.isExam -> l.label("Round complete", "Занятие завершено")
                session.courseDay != null -> l.label("Day ${session.courseDay} complete", "День ${session.courseDay} пройден")
                else -> completedLabel(session.mode, l)
            }, Modifier.rise(0).semantics { heading() }, color = c.ink)
            val scored = !session.stoppedEarly && checked > 0
            val openResponses = attempts.count { it.correct == null && it.errorType != "SKIPPED" }
            val skipped = attempts.count { it.errorType == "SKIPPED" }
            val done = marks.count { it != Mark.Todo && it != Mark.Now }
            Row(Modifier.rise(1).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
                CountUp(if (scored) right else done, StudyType.Display.copy(fontSize = 82.sp, lineHeight = 84.sp))
                Text("/${if (scored) checked else session.stepCount}", Modifier.padding(bottom = 14.dp), style = StudyType.Display.copy(fontSize = 44.sp, lineHeight = 44.sp), color = c.inkFaint)
            }
            MarkedText(if (scored) l.label("correct", "верно") else l.label("steps done", "шагов пройдено"), StudyType.Title, Modifier.rise(2), delayMillis = 380)
            if (scored || openResponses > 0 || skipped > 0) {
                val independent = attempts.count { s.journal?.byAttempt?.get(it.id)?.independentWin == true }
                Text(listOfNotNull(
                    if (scored) l.label("$independent fresh and unaided", "Новых без подсказок: $independent") else null,
                    if (openResponses > 0) l.label("$openResponses for self-review", "На самопроверку: $openResponses") else null,
                    if (skipped > 0) l.label("$skipped skipped", "Пропущено: $skipped") else null,
                ).joinToString(", "), style = StudyType.Small, color = c.inkSoft)
            }
            StepTrack(marks, Modifier.rise(3), reveal = true)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).rise(4)) {
                Stat(if (seconds > 0) clock(seconds) else "—", l.label("answer time", "время ответов"))
                StatCount(rhythm.streak, l.label("day streak", l.form(rhythm.streak, "", "", "день подряд", "дня подряд", "дней подряд")))
            }
            if (!session.stoppedEarly) RoundTakeaway(s, session, attempts, rhythm.today)
            if (attempts.isNotEmpty()) RoundQuestions(s, session, attempts, openAttempt)
            if (session.stoppedEarly) Text(if (session.courseDay != null) l.label("Unfinished work continues in the next days of your route. It stays ungraded until you submit it.", "Незавершённая работа продолжится в следующих днях маршрута и останется без оценки до отправки.")
                else l.label("Unfinished answers stay ungraded. Continue them from Today.", "Незаконченные ответы остаются без оценки. Продолжите их на странице «Сегодня»."), Modifier.rise(5), style = StudyType.Body, color = c.inkSoft)
            Row(Modifier.rise(5), verticalAlignment = Alignment.CenterVertically) {
                val dot by animateColorAsState(if (s.pendingWrites == 0) c.good else c.warn, StudyMotion.fade(240), label = "saved")
                Box(Modifier.size(8.dp).pop(s.pendingWrites == 0).clip(CircleShape).drawBehind { drawRect(dot) })
                Spacer(Modifier.width(8.dp))
                Meta(if (s.pendingWrites == 0) l.label("Saved on this device", "Сохранено на устройстве") else l.label("Saving…", "Сохраняем…"))
            }
        }
        Burst(burst, Modifier.fillMaxSize(), originY = 0.22f)
    }
}

/** Every answered question of the round, each one tap away from its explanation. */
@Composable
private fun RoundQuestions(s: StudyUiState, session: StudySession, attempts: List<Attempt>, openAttempt: (String, List<String>) -> Unit) {
    val l = s.language
    val c = Study.colors
    val all = attempts.map { it.id }
    Column(Modifier.rise(5)) {
        SectionLabel(l.label("Questions", "Задания"), Modifier.padding(bottom = 4.dp), "${attempts.size}")
        attempts.forEachIndexed { index, attempt ->
            val skill = s.pack?.skills?.firstOrNull { it.id == attempt.skillId }?.title?.text(l) ?: attempt.skillId
            val prompt = session.exercises.firstOrNull { it.id == attempt.exerciseId && it.version == attempt.exerciseVersion }?.prompt
            val color = when { attempt.correct == true -> c.good; attempt.correct == false -> c.bad; else -> c.inkSoft }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .tapSurface(RoundedCornerShape(12.dp), c.paper, onClickLabel = l.label("Open the explanation", "Открыть разбор")) { openAttempt(attempt.id, all) }
                .padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text("${index + 1}", Modifier.widthIn(min = 22.dp), style = StudyType.Mono, color = c.inkSoft)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(skill, style = StudyType.Strong, color = c.ink)
                    prompt?.let { Text(it.studyText(), style = StudyType.Small, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(when (attempt.correct) { true -> Glyph.Check; false -> Glyph.Cross; null -> Glyph.Dot }, tint = color, size = 14.dp)
                        Text(outcomeLabel(attempt, l), style = StudyType.Small, color = color)
                    }
                }
                GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
            }
            if (index < attempts.lastIndex) Hairline()
        }
    }
}

internal fun completedLabel(mode: ContentSplit, l: Language): String = modeLabel(mode, l) + " " + l.label("complete", "завершена")

/** Marked wrong or skipped: the answers with something left to find out. */
internal val Attempt.missed: Boolean get() = correct == false || errorType == "SKIPPED"

internal fun outcomeLabel(attempt: Attempt, l: Language): String = when {
    attempt.correct == true -> l.label("Correct", "Верно")
    attempt.correct == false -> l.label("Not correct", "Неверно")
    attempt.errorType == "SKIPPED" -> l.label("Skipped", "Пропущено")
    else -> l.label("Saved for review", "Сохранено для разбора")
}

/** The saved answers of this round in the order they were asked. */
internal fun StudySession.roundAttempts(attempts: List<Attempt>): List<Attempt> {
    val byWork = attempts.filter { it.exam == exam && it.workId != null }.associateBy { it.workId }
    return stepWorkIds().distinct().mapNotNull(byWork::get)
}

/** Work ids of every step, matching the ids its attempts were saved with. */
internal fun StudySession.stepWorkIds(): List<String> = (0 until stepCount).map { index ->
    completedWorkIds[index] ?: activities.getOrNull(index)?.workId ?: if (index == this.index) workId else "$id:$index"
}

/** Segment colours come from saved attempts only; steps without one show as neutral progress. */
internal fun sessionMarks(s: StudyUiState, session: StudySession): List<Mark> {
    val ids = session.stepWorkIds()
    val byWork = s.attempts.asSequence().filter { it.exam == session.exam && it.workId != null && it.workId in ids }.associateBy { it.workId }
    return ids.mapIndexed { index, id ->
        if (!session.finished && index == session.index) return@mapIndexed when (session.result?.correct) {
            null -> if (session.result == null) Mark.Now else Mark.Open
            true -> Mark.Right
            false -> Mark.Wrong
        }
        val attempt = byWork[id]
        when {
            attempt != null -> when (attempt.correct) { true -> Mark.Right; false -> Mark.Wrong; null -> Mark.Open }
            index < session.index -> Mark.Done
            session.finished && !session.stoppedEarly && index == session.index -> Mark.Done
            else -> Mark.Todo
        }
    }
}
