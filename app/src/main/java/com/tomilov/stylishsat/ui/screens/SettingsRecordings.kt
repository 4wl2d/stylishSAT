package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.Recording
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun RecordingsSection(s: StudyUiState, vm: StudyViewModel) {
    val l = s.language
    val c = Study.colors
    var recordingsValue by remember { mutableStateOf<List<Recording>>(emptyList()) }
    LaunchedEffect(s.attempts.size, s.session?.recordingPath) {
        recordingsValue = withContext(Dispatchers.IO) { vm.runtime.recorder.recordings() }
    }
    StopPlaybackOnLeave(vm.runtime.playback)
    if (recordingsValue.isEmpty()) return
    SettingsSection(l.label("Recordings", "Записи")) {
        Column {
            recordingsValue.take(20).forEach { recording ->
                Hairline()
                Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(12.dp), c.paper) { vm.runtime.playback.play(recording.file) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(Glyph.Play, size = 16.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(shortDate(Instant.ofEpochMilli(recording.createdAtMillis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay(), l),
                        Modifier.weight(1f), style = StudyType.Body, color = c.ink)
                    Text("${recording.durationMillis / 1000}s", style = StudyType.Mono, color = c.inkSoft)
                }
            }
            Hairline()
        }
        StudyButton(l.label("Stop playback", "Остановить"), vm.runtime.playback::stop, tone = Tone.Quiet, compact = true, glyph = Glyph.Stop)
    }
}
