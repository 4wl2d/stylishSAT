package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.answers
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.Instant
import java.time.ZoneId

private const val QUIET_DAYS = 14L
private const val NEW_ANSWERS = 20

/**
 * Days since the epoch, all in the learner's own calendar. [exported] is the last verified export and [first] the first saved
 * answer. A date in the future means the clock has moved back, so it says nothing about how recent the copy is.
 */
internal fun shouldSuggestExport(today: Long, exported: Long?, exportedAnswers: Int, answers: Int, first: Long?, closed: Long?): Boolean {
    fun recent(day: Long?) = day != null && today - day in 0 until QUIET_DAYS
    val fresh = if (exported == null) answers else answers - exportedAnswers
    return fresh >= NEW_ANSWERS && first != null && !recent(exported ?: first) && !recent(closed)
}

internal fun epochDay(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

internal fun exportHintDue(s: StudyUiState): Boolean = s.attempts.size >= NEW_ANSWERS && shouldSuggestExport(s.today, s.settings.lastExportAt?.let(::epochDay),
    s.settings.lastExportAnswers, s.attempts.size, s.attempts.minOfOrNull { it.timestampEpochMillis }?.let(::epochDay), s.settings.exportHintClosedAt?.let(::epochDay))

/** One quiet reminder on Today that nothing but the learner's own copy survives a lost phone. */
@Composable
internal fun ExportHint(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    if (!exportHintDue(s)) return
    val l = s.language
    val c = Study.colors
    val running = backupRunning(vm)
    Block(modifier) {
        Text(l.label("Your progress is only on this device.", "Прогресс хранится только на этом устройстве."), Modifier.semantics { heading() }, style = StudyType.Strong, color = c.ink)
        val fresh = s.attempts.size - if (s.settings.lastExportAt == null) 0 else s.settings.lastExportAnswers
        Text(if (s.settings.lastExportAt == null) l.label("There is no copy of it yet.", "Копии пока нет.")
            else l.label("${l.answers(fresh)} are newer than your last copy.", "Новых ответов после последней копии: $fresh."), style = StudyType.Small, color = c.inkSoft)
        BackupStatusLine(vm, l)
        if (!running) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyButton(l.label("Export a copy", "Сделать копию"), { vm.backups.askExport(announce = true) }, tone = Tone.Ink, compact = true)
            StudyButton(l.label("Not now", "Не сейчас"), vm::closeExportHint, tone = Tone.Quiet, compact = true)
        }
    }
}
