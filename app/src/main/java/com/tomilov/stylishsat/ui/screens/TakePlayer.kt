package com.tomilov.stylishsat.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tomilov.stylishsat.ai.RuntimeServices
import com.tomilov.stylishsat.domain.Attempt
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.speech.PlaybackProblem
import com.tomilov.stylishsat.speech.Recording
import com.tomilov.stylishsat.speech.TakeFile
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay
import java.io.File

/** The takes of one answer. A take that is gone says so in its place. [chosen] is null when none can be chosen. */
@Composable
internal fun TakeList(paths: List<String>, l: Language, chosen: String? = null, onPlay: ((String) -> Unit)? = null) {
    val runtime = RuntimeServices.get(LocalContext.current)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        paths.forEachIndexed { index, path -> key(path) {
            val name = if (paths.size == 1) l.label("Recording", "Запись") else l.label("Take ${index + 1}", "Запись ${index + 1}")
            val take by produceState<TakeFile?>(null, path) { value = runtime.recordings.inspect(path) }
            when (val found = take) {
                null -> Unit
                is TakeFile.Ready -> TakePlayer(found.recording, name, l, selected = onPlay?.let { chosen == path }) { onPlay?.invoke(path) }
                else -> Text(missingTake(found, name, l), style = StudyType.Small, color = Study.colors.inkSoft)
            }
        } }
    }
}

private fun missingTake(take: TakeFile, name: String, l: Language) = when (take) {
    TakeFile.Deleted -> l.label("$name deleted.", "$name удалена.")
    TakeFile.Empty -> l.label("$name has no sound.", "$name без звука.")
    else -> l.label("$name is not on this device.", "$name отсутствует на этом устройстве.")
}

private val Attempt.takes get() = recordingPaths.ifEmpty { listOfNotNull(recordingPath) }
internal val Attempt.hasRecording get() = takes.isNotEmpty()

/** The recordings behind a saved spoken answer. */
@Composable
internal fun RecordedReply(attempt: Attempt, l: Language) {
    val paths = attempt.takes
    if (paths.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Meta(l.label("Recorded reply", "Аудиоответ"))
        TakeList(paths, l)
    }
}

/** One take: play or pause, how far it is and how long it lasts. Every screen that can play a take uses this row. */
@Composable
internal fun TakePlayer(recording: Recording, name: String, l: Language, modifier: Modifier = Modifier, selected: Boolean? = null, onPlay: () -> Unit = {}) {
    val c = Study.colors
    val playback = RuntimeServices.get(LocalContext.current).playback
    val file = recording.file
    val open = playback.file == file
    val playing = open && playback.playing
    val seconds = (recording.durationMillis / 1000).toInt()
    LeaveTake(file)
    KeepScreenOn(playing)
    if (playing) LaunchedEffect(file) { while (true) { delay(200); playback.poll() } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .tapSurface(RoundedCornerShape(16.dp), c.sunken, border = BorderStroke(1.5.dp, c.ink).takeIf { selected == true }) {
                if (!playing) onPlay()
                playback.toggle(file)
            }.semantics {
                contentDescription = "${if (playing) l.label("Pause", "Пауза") else l.label("Play", "Слушать")}: $name, ${clock(seconds)}"
                if (selected != null) this.selected = selected
            }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(c.ink, CircleShape), contentAlignment = Alignment.Center) {
                GlyphIcon(if (playing) Glyph.Pause else Glyph.Play, tint = c.paper, size = 16.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$name, ${clock(seconds)}", style = StudyType.Strong, color = c.ink)
                if (open) {
                    Bar(playback.positionMs.toFloat() / recording.durationMillis.coerceAtLeast(1), track = c.line, height = 4.dp, live = true)
                    Text(clock((playback.positionMs / 1000).toInt()), style = StudyType.Mono, color = c.inkSoft)
                }
            }
        }
        if (open) playback.problem?.let { Text(playbackText(it, l), style = StudyType.Small, color = c.bad) }
    }
}

/** Leaving the app pauses this take and leaving the screen closes it. A rotation does neither. */
@Composable
private fun LeaveTake(file: File) {
    val playback = RuntimeServices.get(LocalContext.current).playback
    val owner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    DisposableEffect(owner, file) {
        fun mine() = playback.file == file && activity?.isChangingConfigurations != true
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP && mine()) playback.pause() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); if (mine()) playback.stop() }
    }
}

internal fun playbackText(problem: PlaybackProblem, l: Language) = when (problem) {
    PlaybackProblem.FAILED -> l.label("Audio could not play. Try again.", "Не удалось воспроизвести аудио.")
    PlaybackProblem.SOUND_BUSY -> l.label("Another app is using audio.", "Звук занят другим приложением.")
}
