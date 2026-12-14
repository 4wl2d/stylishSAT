package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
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
internal fun FinishedStep(s: StudyUiState, session: StudySession, close: () -> Unit, again: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val rhythm = rememberRhythm(s)
    val ids = remember(session) { session.stepWorkIds().toSet() }
    val attempts = remember(s.attempts, ids) { s.attempts.filter { it.exam == session.exam && it.workId in ids } }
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
            StudyButton(l.label("Done", "Готово"), close, Modifier.fillMaxWidth().rise(7), tone = Tone.Line)
        }) {
            Meta(when {
                session.stoppedEarly -> l.label("Saved for later", "Сохранено на потом")
                session.mode == ContentSplit.DIAGNOSTIC && !s.profile.diagnosticCompleted -> l.label("Diagnostic checkpoint", "Часть диагностики")
                !s.exam.isExam -> l.label("Round complete", "Раунд завершён")
                session.courseDay != null -> l.label("Day ${session.courseDay} complete", "День ${session.courseDay} пройден")
                else -> modeLabel(session.mode, l) + " · " + l.label("complete", "завершено")
            }, Modifier.rise(0), color = c.ink)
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
                ).joinToString(" · "), style = StudyType.Small, color = c.inkSoft)
            }
            StepTrack(marks, Modifier.rise(3), reveal = true)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).rise(4)) {
                Stat(if (seconds > 0) clock(seconds) else "—", l.label("answer time", "время ответов"))
                StatCount(rhythm.streak, l.label("day streak", "дней подряд"))
            }
            if (!session.stoppedEarly) RoundTakeaway(s, session, attempts, rhythm.today)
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
