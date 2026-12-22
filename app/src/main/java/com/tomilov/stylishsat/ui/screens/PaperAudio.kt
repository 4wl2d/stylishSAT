package com.tomilov.stylishsat.ui.screens

import android.content.Context
import android.media.AudioManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay

/** The recording that belongs beside the questions: the live one under exam conditions, whichever part is open, or the practice clip. */
@Composable
internal fun SheetRecording(run: PaperRun, part: PaperPart, vm: StudyViewModel, l: Language) {
    val paths = part.audioPaths
    val path = (if (run.strict) paths.firstOrNull { run.audio[it]?.completed != true } else null) ?: paths.last()
    val index = paths.indexOf(path)
    val progress = run.audio[path] ?: AudioProgress()
    key(path) {
        if (run.strict) SectionAudio(path, progress, true, l,
            title = if (paths.size > 1) l.label("Recording ${index + 1} of ${paths.size}", "Запись ${index + 1} из ${paths.size}") else null,
            waiting = if (index > 0) l.label("Recording $index has finished. Complete your answers, then start recording ${index + 1}; its questions will open.",
                "Запись $index закончилась. Допишите ответы и начните запись ${index + 1}, её вопросы откроются.") else null,
            started = { vm.sittings.paperStartRecording(run.id, path) }) { position, completed -> vm.sittings.paperAudio(run.id, path, position, completed) }
        else SectionPlayer(path, progress.positionMs, l) { position, completed, playing -> vm.sittings.paperAudio(run.id, path, position, completed, playing) }
    }
}

/** Practice playback on one line, in reach while the questions scroll. Speed and loop open in a sheet over the same clip. */
@Composable
private fun SectionPlayer(path: String, startMs: Long, l: Language, report: (Long, Boolean, Boolean) -> Unit) {
    val c = Study.colors
    var moreValue by rememberSaveable { mutableStateOf(false) }
    var player: ClipPlayer? = null
    val clip = rememberClipPlayer(path, startMs) { position, completed -> report(position, completed, player?.playing == true) }
    player = clip
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        GlyphButton(if (clip.playing) Glyph.Pause else Glyph.Play, if (clip.playing) l.label("Pause audio", "Пауза") else l.label("Play audio", "Слушать"),
            { if (clip.playing) clip.pause() else clip.play() }, tint = c.paper, background = c.ink, size = 48.dp)
        GlyphButton(Glyph.ArrowLeft, l.label("Back 5 seconds", "Назад на 5 секунд"), { clip.rewind(5) })
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            if (clip.error.isNotEmpty()) Text(l.label("Audio could not play. Try again.", "Не удалось воспроизвести аудио."), style = StudyType.Small, color = c.bad)
            else PlaybackBar(clip)
            Meta(l.label("Synthetic voices, expert review pending", "Синтез речи, ждём проверки эксперта"))
        }
        GlyphButton(Glyph.More, l.label("Speed and loop", "Скорость и повтор"), { moreValue = true })
    }
    if (moreValue) StudySheet({ moreValue = false }) {
        PracticePlayer(clip, l, l.label("Pause, rewind, slow down or loop while you practise.", "Ставьте на паузу, перематывайте, замедляйте или повторяйте во время практики."))
    }
}

@Composable
private fun PlaybackBar(player: ClipPlayer) {
    val c = Study.colors
    Bar(if (player.durationMs > 0) (player.positionMs.toFloat() / player.durationMs).coerceIn(0f, 1f) else 0f, height = 4.dp)
    Text(listOf(player.positionMs, player.durationMs).filterIndexed { index, value -> index == 0 || value > 0 }.joinToString(" / ") { clock((it / 1000).toInt()) },
        style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
}

private fun Context.mediaMuted(): Boolean = getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_MUSIC) == 0

/**
 * One player per recording. Exam conditions play once, resuming only where it paused, so a [muted] device asks before that one time is spent.
 * [waiting] replaces the hint until the recording starts.
 */
@Composable
fun SectionAudio(assetPath: String, progress: AudioProgress, strict: Boolean, l: Language, title: String? = null, waiting: String? = null,
    muted: (Context) -> Boolean = Context::mediaMuted, started: () -> Unit = {}, report: (Long, Boolean) -> Unit) {
    val c = Study.colors
    val context = LocalContext.current
    val activity = LocalActivity.current
    val player = rememberAssetPlayer(assetPath, progress.positionMs, pollMillis = 1000L, report = report)
    val finished = progress.completed
    var silentValue by remember { mutableStateOf(false) }
    val begin = { silentValue = false; started(); player.start(allowReplay = !strict) }
    val play = { if (strict && muted(context)) silentValue = true else if (!strict || !finished) begin() }
    if (silentValue) LaunchedEffect(Unit) { while (muted(context)) delay(500); silentValue = false }
    // Turning the phone or changing the theme rebuilds the screen. A recording heard once then goes on by itself from the same place.
    var carryOnValue by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { carryOnValue = strict && player.playing && activity?.isChangingConfigurations == true }
    LaunchedEffect(player) { if (carryOnValue) { carryOnValue = false; player.start(allowReplay = false) } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                strict && finished -> GlyphIcon(Glyph.Check, tint = c.good, size = 28.dp)
                strict -> GlyphIcon(Glyph.Headphones, tint = c.ink, size = 28.dp)
                else -> GlyphButton(if (player.playing) Glyph.Pause else Glyph.Play, if (player.playing) l.label("Pause audio", "Пауза") else l.label("Play audio", "Слушать"),
                    { if (player.playing) player.pause() else play() }, tint = c.paper, background = c.ink, size = 52.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Meta((title ?: l.label("Listening", "Аудирование")) + l.label(": synthetic audio, expert review pending", ": синтез речи, ждём проверки эксперта"))
                Text(when {
                    strict && finished -> l.label("Recording finished. It plays once.", "Запись закончилась. Она звучит один раз.")
                    strict && player.playing -> l.label("Playing once. Answer as you listen.", "Звучит один раз. Отвечайте по ходу.")
                    strict && progress.started -> l.label("Paused when you left. Resume from the same point.", "Пауза при выходе. Продолжите с того же места.")
                    strict -> waiting ?: l.label("Plays once, without pausing or rewinding.", "Звучит один раз, без паузы и перемотки.")
                    else -> l.label("Pause, rewind and replay as needed.", "Можно ставить на паузу, перематывать и слушать снова.")
                }, style = StudyType.Small, color = c.inkSoft)
                if (silentValue) Text(l.label("Media volume is off and this recording plays once. Turn the sound up, then start.",
                    "Громкость медиа выключена, а запись звучит один раз. Прибавьте звук и начните."), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StudyType.Small, color = c.warn)
                if (player.error.isNotEmpty()) Text(l.label("Audio could not play. Try again.", "Не удалось воспроизвести аудио."), style = StudyType.Small, color = c.bad)
            }
            if (!strict) GlyphButton(Glyph.ArrowLeft, l.label("Back 10 seconds", "Назад на 10 секунд"), { player.rewind() })
        }
        if (strict && !finished && !player.playing) StudyButton(when {
            silentValue -> l.label("Start anyway", "Всё равно начать")
            progress.started -> l.label("Resume recording", "Продолжить запись")
            else -> l.label("Start recording", "Начать запись")
        }, { if (silentValue) begin() else play() }, Modifier.fillMaxWidth(), compact = true, glyph = Glyph.Play)
        if (player.durationMs > 0) PlaybackBar(player)
    }
}
