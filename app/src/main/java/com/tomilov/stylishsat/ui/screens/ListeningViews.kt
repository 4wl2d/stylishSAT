package com.tomilov.stylishsat.ui.screens

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.PlaybackParams
import androidx.activity.compose.LocalActivity
import androidx.annotation.MainThread
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.PlaybackProblem
import com.tomilov.stylishsat.speech.PlaybackSlot
import com.tomilov.stylishsat.speech.speechAttributes
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Owns one bundled recording. Practice controls add speed and looping to the same playback lifecycle. */
@MainThread
@Stable
class ClipPlayer internal constructor(
    private val context: Context,
    val assetPath: String,
    startMs: Long,
    private var report: (Long, Boolean) -> Unit,
    private val createPlayer: () -> MediaPlayer,
) {
    constructor(context: Context, assetPath: String, startMs: Long = 0, report: (Long, Boolean) -> Unit = { _, _ -> }) :
        this(context, assetPath, startMs, report, ::MediaPlayer)

    var playing by mutableStateOf(false); private set
    var positionMs by mutableLongStateOf(startMs); private set
    var durationMs by mutableLongStateOf(0L); private set
    var speed by mutableFloatStateOf(1f); private set
    var loop by mutableStateOf(false); private set
    var segment by mutableStateOf<TranscriptSegment?>(null); private set
    var problem by mutableStateOf<PlaybackProblem?>(null); private set
    val error: String get() = if (problem == null) "" else "Audio could not play."
    private var player: MediaPlayer? = null
    private val slot = PlaybackSlot(::pause)

    internal fun updateReport(callback: (Long, Boolean) -> Unit) { report = callback }

    private fun prepare(): MediaPlayer {
        val created = createPlayer()
        // Own it before the first fallible operation, including opening a missing or corrupt asset.
        player = created
        created.setAudioAttributes(speechAttributes)
        context.assets.openFd(assetPath).use { created.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        created.setOnCompletionListener { finished ->
            if (player !== finished) return@setOnCompletionListener
            if (loop && playing) {
                operate {
                    positionMs = segment?.startMs ?: 0L
                    it.seekTo(positionMs.toInt())
                    it.start()
                    if (speed != 1f) applySpeed(it)
                }
            } else complete()
        }
        created.setOnErrorListener { failed, _, _ ->
            if (player === failed) fail()
            true
        }
        created.prepare()
        durationMs = created.duration.toLong()
        positionMs = positionMs.coerceIn(0, durationMs)
        if (positionMs in 1 until durationMs) created.seekTo(positionMs.toInt())
        return created
    }

    private inline fun operate(create: Boolean = false, action: (MediaPlayer) -> Unit): Boolean {
        try {
            val target = player ?: if (create) prepare() else return false
            action(target)
            problem = null
            return true
        } catch (failure: Throwable) {
            fail()
            if (failure !is Exception || failure is CancellationException) throw failure
            return false
        }
    }

    private fun discard() {
        slot.clear()
        playing = false
        val previous = player
        player = null
        previous?.release()
    }

    private fun fail() {
        discard()
        problem = PlaybackProblem.FAILED
    }

    private fun complete() {
        discard()
        segment = null
        positionMs = durationMs
        report(positionMs, true)
    }

    /** Changing speed on a paused player can start it on some devices, so speed is applied only when playing. */
    private fun applySpeed(target: MediaPlayer) {
        try { target.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f) }
        catch (_: IllegalArgumentException) { speed = 1f }
    }

    fun play() = start(allowReplay = true)

    internal fun start(allowReplay: Boolean) {
        if (playing) return
        operate(create = true) { target ->
            if (positionMs >= durationMs && durationMs > 0) {
                if (!allowReplay) return complete()
                positionMs = 0
                target.seekTo(0)
            }
            if (!slot.acquire()) return@operate
            target.start()
            if (speed != 1f) applySpeed(target)
            playing = true
        }
        if (!playing && problem == null && player != null) problem = PlaybackProblem.SOUND_BUSY
    }

    fun pause() {
        if (!playing) return
        val paused = operate { target ->
            // isPlaying may lag behind start(). A fast second tap must still stop the stream.
            target.pause()
            positionMs = target.currentPosition.toLong()
        }
        if (!paused) return
        slot.clear()
        playing = false
        report(positionMs, false)
    }

    fun seek(ms: Long) = moveTo { ms }

    fun rewind(seconds: Int = 10) = skip(-seconds)

    /** Forward or back from what is heard now, within the clip. */
    fun skip(seconds: Int) = moveTo { target ->
        val from = if (playing) target.currentPosition.toLong() else positionMs
        from + seconds * 1000L
    }

    private inline fun moveTo(destination: (MediaPlayer) -> Long) {
        val moved = operate(create = true) { target ->
            val next = destination(target).coerceIn(0, durationMs)
            target.seekTo(next.toInt())
            positionMs = next
            leaveSegment()
        }
        if (moved) report(positionMs, false)
    }

    fun changeSpeed(value: Float) { speed = value; if (playing) operate { applySpeed(it) } }

    /** Repeats the line being heard, or the whole clip when no line was chosen or it is already over. */
    fun toggleLoop() { loop = !loop; if (loop) leaveSegment() else segment = null }

    /** A chosen line matters only while it is heard. Elsewhere in the clip it is no longer where play or loop returns. */
    private fun leaveSegment() { if (segment?.let { positionMs in it.startMs until it.endMs } == false) segment = null }

    /** The length shown before the first play. */
    internal fun knowDuration(ms: Long) { if (durationMs == 0L) durationMs = ms }

    /** Play from a transcript segment; while looping, that segment repeats. */
    fun playSegment(selected: TranscriptSegment) {
        segment = selected
        seek(selected.startMs)
        if (player != null) play()
    }

    /** Called once a tick while playing: tracks position, repeats a looped line and lets go of a finished one. */
    fun poll() {
        if (!playing) return
        val updated = operate { target ->
            positionMs = target.currentPosition.toLong()
            val range = segment
            if (range != null && positionMs >= range.endMs) {
                if (loop) {
                    target.seekTo(range.startMs.toInt())
                    positionMs = range.startMs
                } else segment = null
            }
        }
        if (updated) report(positionMs, false)
    }

    fun release() {
        val shouldReport = playing
        try {
            if (shouldReport) operate { positionMs = it.currentPosition.toLong() }
        } finally {
            discard()
        }
        if (shouldReport) report(positionMs, false)
    }
}

/** The practice speed kept in settings, and how to change it. Without a provider every clip starts at 1×. */
internal class PracticeSpeed(val value: Float = 1f, val save: (Float) -> Unit = {})
internal val LocalPracticeSpeed = staticCompositionLocalOf { PracticeSpeed() }

/** A practice clip: it starts at the learner's usual speed and shows its length before the first play. */
@Composable
fun rememberClipPlayer(assetPath: String, startMs: Long = 0, report: (Long, Boolean) -> Unit = { _, _ -> }): ClipPlayer {
    val context = LocalContext.current
    val speed = LocalPracticeSpeed.current.value
    val player = rememberAssetPlayer(assetPath, startMs, pollMillis = 250L, report = report)
    LaunchedEffect(player, speed) { player.changeSpeed(speed) }
    LaunchedEffect(player) { withContext(Dispatchers.IO) { clipLength(context, assetPath) }?.let(player::knowDuration) }
    return player
}

private fun clipLength(context: Context, assetPath: String): Long? = MediaMetadataRetriever().run {
    try {
        context.assets.openFd(assetPath).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
    } catch (_: Exception) { null } finally { release() }
}

/** Where a clip stands, saved with its page, so a turned phone finds it at the same place. */
internal class ClipPlace(val path: String, val positionMs: Long, val playing: Boolean = false) {
    var now: () -> ClipPlace = { this }
}
private val clipPlaceSaver = listSaver<ClipPlace, Any>(
    save = { with(it.now()) { listOf(path, positionMs, playing) } },
    restore = { ClipPlace(it[0] as String, it[1] as Long, it[2] as Boolean) },
)

@Composable
internal fun rememberClipPlace(assetPath: String = "", startMs: Long = 0): ClipPlace = rememberSaveable(saver = clipPlaceSaver) { ClipPlace(assetPath, startMs) }

/** With [strict] the clip can be heard once: it is not paused by a rotation, and goes on from there by itself. */
@Composable
internal fun rememberAssetPlayer(
    assetPath: String,
    startMs: Long = 0,
    pollMillis: Long = 0,
    createPlayer: () -> MediaPlayer = ::MediaPlayer,
    strict: Boolean = false,
    place: ClipPlace = rememberClipPlace(assetPath, startMs),
    report: (Long, Boolean) -> Unit = { _, _ -> },
): ClipPlayer {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    val player = remember(assetPath, owner) {
        // A caller that stores the position itself knows it best.
        val from = if (startMs == 0L && place.path == assetPath) place.positionMs else startMs
        ClipPlayer(context.applicationContext, assetPath, from, report, createPlayer)
    }
    fun carriesOn() = strict && activity?.isChangingConfigurations == true
    SideEffect {
        player.updateReport(report)
        place.now = { ClipPlace(assetPath, player.positionMs, player.playing && carriesOn()) }
    }
    LaunchedEffect(player) { if (strict && place.playing && place.path == assetPath) player.start(allowReplay = false) }
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP && !carriesOn()) player.pause() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); player.release() }
    }
    if (pollMillis > 0 && player.playing) LaunchedEffect(player, pollMillis) {
        while (player.playing) { delay(pollMillis); player.poll() }
    }
    KeepScreenOn(player.playing)
    return player
}

/**
 * Practice controls: play, move, slow down and loop. The synthetic, unreviewed status stays visible.
 * [compact] is the same player on one line, for a place that must stay reachable while questions scroll.
 */
@Composable
fun PracticePlayer(player: ClipPlayer, l: Language, detail: String? = null, compact: Boolean = false) {
    val c = Study.colors
    if (compact) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            PlayButton(player, l, 44.dp)
            SkipButton(player, -5, l)
            PositionSlider(player, l, Modifier.weight(1f))
            Text(clock((player.positionMs / 1000).toInt()), style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
            SkipButton(player, 5, l)
        }
        player.problem?.let { Text(playbackText(it, l), style = StudyType.Small, color = c.bad) }
    } else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayButton(player, l, 52.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Meta(l.label("Listening: synthetic voices, expert review pending", "Аудирование: синтез речи, ждём проверки эксперта"))
                Text(detail ?: l.label("Transcript opens after you answer.", "Транскрипт откроется после ответа."), style = StudyType.Small, color = c.inkSoft)
                player.problem?.let { Text(playbackText(it, l), style = StudyType.Small, color = c.bad) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SkipButton(player, -5, l)
            PositionSlider(player, l, Modifier.weight(1f))
            SkipButton(player, 5, l)
        }
        if (player.durationMs > 0) {
            val left = clock(((player.durationMs - player.positionMs).coerceAtLeast(0) / 1000).toInt())
            Text(clock((player.positionMs / 1000).toInt()) + l.label(", $left left", ", осталось $left"), style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
        }
        val speed = LocalPracticeSpeed.current
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.75f, 1f, 1.25f).forEach { value ->
                PlayerChip(player.speed == value, Role.RadioButton, { player.changeSpeed(value); speed.save(value) }, Modifier.semantics { contentDescription = l.label("Speed $value", "Скорость $value") }) { ink ->
                    Text(if (value == 1f) "1×" else "$value×", style = StudyType.Mono.copy(fontSize = 13.sp), color = ink)
                }
            }
            PlayerChip(player.loop, Role.Switch, player::toggleLoop) { ink ->
                GlyphIcon(Glyph.Loop, tint = ink, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(when {
                    !player.loop -> l.label("Loop", "Повтор")
                    player.segment != null -> l.label("Looping segment", "Повтор фрагмента")
                    else -> l.label("Looping clip", "Повтор записи")
                }, style = StudyType.Button.copy(fontSize = 13.sp), color = ink)
            }
        }
    }
}

@Composable
internal fun PlayButton(player: ClipPlayer, l: Language, size: Dp) {
    GlyphButton(if (player.playing) Glyph.Pause else Glyph.Play, if (player.playing) l.label("Pause audio", "Пауза") else l.label("Play audio", "Слушать"),
        { if (player.playing) player.pause() else player.play() }, tint = Study.colors.paper, background = Study.colors.ink, size = size)
}

@Composable
private fun PlayerChip(on: Boolean, role: Role, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.(Color) -> Unit) {
    val c = Study.colors
    Row(Modifier.heightIn(min = 44.dp).tapSurface(RoundedCornerShape(50), if (on) c.ink else c.paper, border = BorderStroke(1.dp, if (on) c.ink else c.line), role = role, onClick = onClick)
        .semantics { selected = on }.then(modifier).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { content(if (on) c.paper else c.ink) }
}

@Composable
private fun SkipButton(player: ClipPlayer, seconds: Int, l: Language) {
    val c = Study.colors
    Box(Modifier.size(44.dp).tapSurface(CircleShape, c.sunken) { player.skip(seconds) }.semantics {
        contentDescription = if (seconds < 0) l.label("Back 5 seconds", "Назад на 5 секунд") else l.label("Forward 5 seconds", "Вперёд на 5 секунд")
    }, contentAlignment = Alignment.Center) {
        Text(if (seconds < 0) "−5" else "+5", style = StudyType.Mono.copy(fontSize = 13.sp), color = c.ink, maxLines = 1)
    }
}

@Composable
private fun PositionSlider(player: ClipPlayer, l: Language, modifier: Modifier) {
    val c = Study.colors
    val length = player.durationMs.coerceAtLeast(1).toFloat()
    val slider = remember(player, length) { SliderState(trackRange = 0f..length) }
    // The clip moves once the finger lifts, so dragging does not stutter through it.
    var dragging by remember(player) { mutableStateOf(false) }
    if (!dragging) slider.value = player.positionMs.toFloat().coerceIn(0f, length)
    val time = "${clock((slider.value / 1000).toInt())} / ${clock((player.durationMs / 1000).toInt())}"
    Slider(slider, onValueChange = { dragging = true; slider.value = it },
        modifier.semantics { contentDescription = l.label("Position", "Позиция"); stateDescription = time },
        enabled = player.durationMs > 0, onValueChangeFinished = { player.seek(slider.value.toLong()); dragging = false },
        colors = SliderDefaults.colors(thumbColor = c.ink, activeTrackColor = c.ink, inactiveTrackColor = c.sunken, disabledThumbColor = c.inkFaint, disabledInactiveTrackColor = c.sunken))
}

/** Transcript with speaker names and clickable start times; tapping a line plays from there (and loops it when loop is on). */
@Composable
fun TranscriptTimes(player: ClipPlayer?, segments: List<TranscriptSegment>, l: Language) {
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (player != null) Meta(l.label("Tap a time to replay that part.", "Нажмите на время, чтобы переслушать фрагмент."))
        segments.forEach { segment ->
            val current = player != null && player.positionMs in segment.startMs until segment.endMs
            val heard = current && player.playing
            val start = clock((segment.startMs / 1000).toInt())
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).tapSurface(RoundedCornerShape(10.dp), if (current) c.sunken else c.paper, enabled = player != null,
                onClickLabel = if (heard) l.label("Pause", "Пауза") else l.label("Play from $start", "Слушать с $start")) {
                if (heard) player.pause() else player?.playSegment(segment)
            }.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
                Text(start, Modifier.width(48.dp), style = StudyType.Mono.copy(fontSize = 13.sp), color = if (player != null) c.ink else c.inkSoft)
                Column(Modifier.weight(1f)) {
                    segment.speaker?.let { Text(it, style = StudyType.Strong.copy(fontSize = 13.sp), color = c.ink) }
                    Text(segment.text, style = StudyType.Small.copy(fontSize = 15.sp, lineHeight = 22.sp), color = c.ink)
                }
            }
        }
    }
}
