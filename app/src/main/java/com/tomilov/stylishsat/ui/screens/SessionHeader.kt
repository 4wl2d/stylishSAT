package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType

/** Place in the round, the clock and the ways out. [finish] and [dismiss] end the round without marking the open answer. */
@Composable
internal fun SessionHeader(
    session: StudySession, marks: List<Mark>, l: Language, answering: Boolean, recording: Boolean,
    hideClock: Boolean, toggleClock: () -> Unit, close: () -> Unit, finish: () -> Unit, dismiss: () -> Unit,
) {
    val c = Study.colors
    var menuValue by remember { mutableStateOf(false) }
    var dismissingValue by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(Glyph.Close, l.label("Close", "Закрыть"), close)
        val place = trackLabel(session.index + 1, session.stepCount, marks, l)
        StepTrack(marks, Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = place })
        // The track above already says it aloud.
        if (!session.finished) Meta("${session.index + 1}/${session.stepCount}", Modifier.padding(end = 6.dp).semantics { hideFromAccessibility() })
        val exercise = session.exercise
        if (answering && session.exam.isExam && exercise != null) SessionClock(session, exercise, l, hideClock, toggleClock)
        if (!session.finished) Box {
            GlyphButton(Glyph.More, l.label("More", "Ещё"), { menuValue = true })
            DropdownMenu(menuValue, { menuValue = false }, containerColor = c.raised) {
                DropdownMenuItem(text = { Text(l.label("Save and end for today", "Сохранить и закончить на сегодня"), style = StudyType.Body) },
                    enabled = !recording, onClick = { menuValue = false; finish() })
                // A course day always carries its work on, so there is nothing to take off the list.
                if (answering && session.result == null && session.courseDay == null)
                    DropdownMenuItem(text = { Text(l.label("Remove draft and end", "Убрать черновик и закончить"), style = StudyType.Body) },
                        enabled = !recording, onClick = { menuValue = false; dismissingValue = true })
            }
        }
    }
    if (dismissingValue) AlertDialog(onDismissRequest = { dismissingValue = false }, containerColor = c.paper,
        title = { Text(l.label("Remove this draft?", "Убрать черновик?"), style = StudyType.Title, color = c.ink) },
        text = { Text(l.label("The round ends and this answer leaves the Unfinished list. Its text and recordings stay on this device and come back with the same question.",
            "Занятие завершится, а этот ответ исчезнет из списка «Незавершённое». Текст и записи останутся на устройстве и вернутся вместе с этим заданием."), color = c.ink) },
        confirmButton = { TextButton(onClick = { dismissingValue = false; dismiss() }) { Text(l.label("Remove and end", "Убрать и закончить"), color = c.ink) } },
        dismissButton = { TextButton(onClick = { dismissingValue = false }) { Text(l.label("Keep working", "Продолжить"), color = c.ink) } })
}

/** Time left while a limit runs, otherwise time spent. A tap puts it away; the last minute of a limit always shows. */
@Composable
internal fun SessionClock(session: StudySession, exercise: Exercise, l: Language, hidden: Boolean, toggle: () -> Unit) {
    val c = Study.colors
    val elapsed = session.previousWorkSeconds + session.activeSeconds
    val remaining = session.timeLimitSeconds?.takeIf { session.result == null && !session.continuedWithoutTimeLimit }
        ?.let { (it - elapsed).coerceAtLeast(0) }
    val lastMinute = remaining != null && remaining <= 60
    val shown = !hidden || lastMinute
    val target = when {
        !shown -> c.inkSoft
        remaining != null -> if (remaining <= 10) c.bad else c.ink
        else -> if (exercise.expectedSeconds in 1 until elapsed) c.warn else c.inkSoft
    }
    val color by animateColorAsState(target, StudyMotion.fade(300), label = "clock")
    val spoken = when {
        !shown -> l.label("Time is hidden", "Время скрыто")
        remaining != null -> l.label("Time left", "Осталось") + ": " + spokenTime(remaining, l)
        else -> l.label("Time spent", "Прошло") + ": " + spokenTime(elapsed, l)
    }
    // The last ten seconds tick visibly; otherwise the clock stays still so it doesn't pull focus.
    Row(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
        .tapSurface(RoundedCornerShape(14.dp), c.paper, enabled = !lastMinute,
            onClickLabel = if (shown) l.label("Hide time", "Скрыть время") else l.label("Show time", "Показать время"), onClick = toggle)
        .semantics { contentDescription = spoken }.padding(horizontal = 4.dp)
        .pop(remaining?.takeIf { it in 1..10 }, from = 1.18f), Arrangement.Center, Alignment.CenterVertically) {
        GlyphIcon(Glyph.Clock, tint = color, size = 15.dp)
        if (shown) {
            Spacer(Modifier.width(4.dp))
            Text(clock(remaining ?: elapsed), Modifier.clearAndSetSemantics {}, style = StudyType.Mono, color = color, maxLines = 1)
        }
    }
}

/** What the coloured track shows, in words: the place in the round and the outcomes so far. */
internal fun trackLabel(step: Int, count: Int, marks: List<Mark>, l: Language): String {
    val right = marks.count { it == Mark.Right }
    val wrong = marks.count { it == Mark.Wrong }
    return listOfNotNull(l.label("Step $step of $count", "Шаг $step из $count"),
        if (right > 0) l.label("$right correct", "верно: $right") else null,
        if (wrong > 0) l.label("$wrong incorrect", "неверно: $wrong") else null).joinToString(", ")
}

/** A clock reading for a screen reader, which would spell "1:05" as "one oh five". */
internal fun spokenTime(seconds: Int, l: Language): String = listOfNotNull(
    if (seconds >= 60) l.plural(seconds / 60, "minute", "minutes", "минута", "минуты", "минут") else null,
    if (seconds % 60 > 0 || seconds < 60) l.plural(seconds % 60, "second", "seconds", "секунда", "секунды", "секунд") else null,
).joinToString(" ")
