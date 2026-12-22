package com.tomilov.stylishsat.ui.screens

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.Recording
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** What still refers to a take, which decides what deleting its audio means. */
internal enum class TakeUse { SAVED_ANSWER, UNFINISHED_ANSWER, NONE }

internal fun StudyUiState.takeUse(path: String): TakeUse = when {
    attempts.any { it.recordingPath == path || path in it.recordingPaths } -> TakeUse.SAVED_ANSWER
    sessions.values.any { !it.finished && (it.recordingPath == path || path in it.recordingPaths) } ||
        drafts.values.any { !it.submitted && (it.recordingPath == path || path in it.recordingPaths) } -> TakeUse.UNFINISHED_ANSWER
    else -> TakeUse.NONE
}

private const val PAGE = 20

@Composable
internal fun RecordingsSection(s: StudyUiState, vm: StudyViewModel) {
    val l = s.language
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = vm.runtime.recordings
    var shownValue by rememberSaveable { mutableIntStateOf(PAGE) }
    var removalsValue by remember { mutableIntStateOf(0) }
    var deleteValue by remember { mutableStateOf<Recording?>(null) }
    var copyPathValue by rememberSaveable { mutableStateOf<String?>(null) }
    val recordings by produceState(emptyList<Recording>(), s.attempts.size, s.session?.recordingPath, removalsValue) { value = store.all() }
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { target ->
        val path = copyPathValue
        copyPathValue = null
        if (target != null && path != null) scope.launch {
            if (store.copy(path) { context.contentResolver.openOutputStream(target, "wt") }) vm.notify("Copy saved.", "Копия сохранена.")
            else {
                // An empty or cut file under a good name would look like a copy.
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
                vm.notify("The copy could not be saved.", "Не удалось сохранить копию.")
            }
        }
    }
    if (recordings.isEmpty()) return
    val total = sizeText(recordings.sumOf { it.file.length() }, l)
    SettingsSection(l.label("Recordings: ${recordings.size}, $total", "Записи: ${recordings.size}, $total")) {
        recordings.take(shownValue).forEach { recording -> key(recording.file) {
            val name = Instant.ofEpochMilli(recording.createdAtMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm", l.locale()))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TakePlayer(recording, name, l, Modifier.weight(1f))
                TakeMenu(name, l, copy = {
                    copyPathValue = recording.file.absolutePath
                    saveCopy.launch(copyName(recording))
                }, delete = { deleteValue = recording })
            }
        } }
        if (recordings.size > shownValue) StudyButton(l.label("Show more", "Показать ещё"), { shownValue += PAGE }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
    }
    deleteValue?.let { recording ->
        val path = recording.file.absolutePath
        ConfirmDialog(l.label("Delete this recording?", "Удалить эту запись?"), when (s.takeUse(path)) {
            TakeUse.SAVED_ANSWER -> l.label("It belongs to a saved answer. The answer, its text and your progress stay, but the audio cannot be restored.",
                "Она относится к сохранённому ответу. Ответ, его текст и прогресс останутся, но восстановить звук будет нельзя.")
            TakeUse.UNFINISHED_ANSWER -> l.label("It belongs to an unfinished answer, which will need a new recording or text. The audio cannot be restored.",
                "Она относится к незаконченному ответу: понадобится новая запись или текст. Восстановить звук будет нельзя.")
            TakeUse.NONE -> l.label("No answer uses it. The audio cannot be restored.", "Она не относится ни к одному ответу. Восстановить звук будет нельзя.")
        }, l.label("Delete", "Удалить"), l, { deleteValue = null }) {
            scope.launch {
                if (vm.runtime.playback.file == recording.file) vm.runtime.playback.stop()
                if (!store.delete(path)) vm.notify("The recording could not be deleted.", "Не удалось удалить запись.")
                removalsValue++
            }
        }
    }
}

private fun copyName(recording: Recording) = "speaking-" + Instant.ofEpochMilli(recording.createdAtMillis).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT)) + ".wav"

@Composable
private fun TakeMenu(name: String, l: Language, copy: () -> Unit, delete: () -> Unit) {
    val c = Study.colors
    var openValue by remember { mutableStateOf(false) }
    Box {
        GlyphButton(Glyph.More, "${l.label("More", "Ещё")}: $name", { openValue = true })
        DropdownMenu(openValue, { openValue = false }, containerColor = c.raised) {
            DropdownMenuItem(text = { Text(l.label("Save a copy", "Сохранить копию"), style = StudyType.Body, color = c.ink) }, onClick = { openValue = false; copy() })
            DropdownMenuItem(text = { Text(l.label("Delete", "Удалить"), style = StudyType.Body, color = c.bad) }, onClick = { openValue = false; delete() })
        }
    }
}
