package com.tomilov.stylishsat.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.ModelCatalog
import com.tomilov.stylishsat.domain.Exercise
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.speech.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay

/** Record, replay and optionally transcribe an answer. Times and marks only guide; nothing here is graded. */
@Composable
fun SpeakingPanel(s: StudyUiState, vm: StudyViewModel) {
    val session = s.session ?: return
    val exercise = session.exercise ?: return
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val stepKey = session.stepKey
    val recorder = vm.runtime.recorder
    val recorderValue by recorder.state.collectAsStateWithLifecycle()
    val workValue by vm.assist.transcript.collectAsStateWithLifecycle()
    val work = workValue?.takeIf { it.stepKey == stepKey }
    var messageValue by rememberSaveable(stepKey) { mutableStateOf("") }
    var deniedValue by rememberSaveable(stepKey) { mutableStateOf(false) }
    var blockedValue by rememberSaveable(stepKey) { mutableStateOf(false) }
    var permissionStepValue by rememberSaveable(stepKey) { mutableStateOf<String?>(null) }
    var startedValue by rememberSaveable(stepKey) { mutableStateOf<String?>(null) }
    var prepareEndValue by rememberSaveable(stepKey) { mutableLongStateOf(0L) }
    fun granted() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val beginRecording = {
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            vm.state.value.session?.let { it.stepKey == stepKey && it.result == null && !it.finished } == true) {
            prepareEndValue = 0
            if (vm.assist.transcript.value?.review == null) vm.assist.clearTranscript()
            messageValue = try {
                val file = recorder.start()
                startedValue = file.absolutePath
                vm.attachRecording(file.absolutePath, stepKey)
                ""
            } catch (_: SoundBusyException) { playbackText(PlaybackProblem.SOUND_BUSY, l)
            } catch (_: Exception) {
                l.label("Recording could not start. Try again or type a transcript.", "Не удалось начать запись. Попробуйте ещё раз или введите ответ вручную.")
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val requested = permissionStepValue
        permissionStepValue = null
        if (requested == null || requested != stepKey) return@rememberLauncherForActivityResult
        deniedValue = !allowed
        // Android stops showing its dialog after repeated refusals. From then on only its settings can change this.
        blockedValue = !allowed && activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false
        if (allowed) beginRecording()
    }
    val record = {
        if (granted()) beginRecording()
        else {
            permissionStepValue = stepKey
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (granted()) { deniedValue = false; blockedValue = false } }
    DisposableEffect(owner, vm, stepKey) {
        // Turning the phone keeps the take going. Leaving the app or the step ends it.
        fun leave() { if (activity?.isChangingConfigurations != true) recorder.requestStop() }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) leave() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); leave() }
    }
    val active = recorderValue as? RecorderState.RecordingAudio
    val stopped = (recorderValue as? RecorderState.Stopped)?.takeIf { it.file.absolutePath == startedValue }
    LaunchedEffect(stopped) { if (stopped != null && stopped.recording == null) vm.detachRecording(stopped.file.absolutePath, stepKey) }
    val takes = session.takes
    val longTurn = remember(exercise) { preparesOneMinute(exercise.prompt) }
    val prepareLeft = rememberCountdown(prepareEndValue) {
        prepareEndValue = 0
        messageValue = l.label("The minute is over. Tap Record when you are ready.", "Минута прошла. Нажмите «Записать», когда будете готовы.")
    }
    KeepScreenOn(active != null || prepareLeft > 0 || work?.running == true)
    Block {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(if (active != null) Glyph.Stop else Glyph.Mic, if (active != null) l.label("Stop recording", "Остановить запись") else l.label("Record", "Записать"),
                { if (active != null) recorder.requestStop() else record() }, Modifier.pulseRing(active != null, c.bad),
                tint = if (active != null) Color.White else c.paper, background = if (active != null) c.bad else c.ink, size = 60.dp, enabled = work?.running != true, filled = true)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(when {
                    active != null -> l.label("Recording", "Идёт запись")
                    prepareLeft > 0 -> l.label("Preparation", "Подготовка")
                    takes.isEmpty() -> l.label("Record one answer", "Запишите один ответ")
                    else -> l.label("Takes saved: ${takes.size}", "Сохранено записей: ${takes.size}")
                }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StudyType.Strong, color = if (active != null) c.bad else c.ink)
                // The running time stays readable on demand, but it is not announced every second.
                if (active != null) {
                    Text(clock((active.elapsedMillis / 1000).toInt()), style = StudyType.Numeral, color = c.ink)
                    LevelBar(active.level)
                } else if (prepareLeft > 0) Text(clock(prepareLeft), style = StudyType.Numeral, color = c.ink)
                else Text(l.label("Every take is kept. The outlined one is your answer.", "Все записи сохраняются. Ответом считается та, что в рамке."), style = StudyType.Small, color = c.inkSoft)
            }
        }
        if (active != null && longTurn) LongTurnLine(active.elapsedMillis)
        if (longTurn && active == null) {
            if (prepareLeft > 0) StudyButton(l.label("Start now", "Начать сейчас"), record, Modifier.fillMaxWidth(), compact = true, glyph = Glyph.Mic, enabled = work?.running != true)
            else StudyButton(l.label("Prepare 1:00", "Подготовка 1:00"), { messageValue = ""; prepareEndValue = SystemClock.elapsedRealtime() + 60_000 },
                Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = Glyph.Clock, enabled = work?.running != true)
        }
        val cue = active?.let { speakingCue(it.elapsedMillis, longTurn) }
        CueHaptic(cue, stepKey)
        // One place for news: each message replaces the one before it and is read aloud.
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val news = when {
                active != null && soundsBlocked(active) -> l.label("No sound detected. Check the microphone.", "Звук не слышен. Проверьте микрофон.")
                cue != null -> cueText(cue, l)
                active != null -> null
                deniedValue -> l.label("Microphone access was denied. You can type a transcript and keep practising.", "Микрофон недоступен. Можно ввести транскрипт и продолжить практику.")
                messageValue.isNotBlank() -> messageValue
                work?.running == true -> l.label("Transcribing…", "Распознавание…")
                work?.problem != null -> work.problem.text.text(l)
                work?.applied == true -> l.label("Review and correct the transcript before submitting.", "Проверьте и исправьте транскрипт перед отправкой.")
                work?.review != null -> l.label("Your existing text is preserved. Review this take before adding it.", "Текущий текст сохранён. Проверьте расшифровку этой записи перед добавлением.")
                else -> stopped?.problem?.let { recordingText(it, stopped.recording, l) }
            }
            news?.let { Text(it, style = StudyType.Small, color = c.ink) }
        }
        if (blockedValue) StudyButton(l.label("Open app settings", "Открыть настройки приложения"), {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }, tone = Tone.Quiet, compact = true)
        if (takes.isNotEmpty() && active == null) {
            TakeList(takes, l, chosen = session.recordingPath) { if (work?.running != true) vm.attachRecording(it, stepKey) }
            session.recordingPath?.let { TranscribeButton(work?.running == true, vm, l) { messageValue = ""; vm.assist.transcribe(it) } }
        }
        work?.review?.let { transcript ->
            MarginNote { SelectionContainer { Text(transcript, style = StudyType.Body, color = c.ink) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyButton(l.label("Add to answer", "Добавить к ответу"), {
                    val current = vm.state.value.session?.takeIf { it.stepKey == stepKey }?.draft.orEmpty()
                    vm.applyTranscript(listOf(current.trimEnd(), transcript).filter { it.isNotBlank() }.joinToString("\n\n"), stepKey)
                    vm.assist.clearTranscript()
                }, Modifier.weight(1f), compact = true)
                StudyButton(l.label("Replace", "Заменить"), { vm.applyTranscript(transcript, stepKey); vm.assist.clearTranscript() }, Modifier.weight(1f), tone = Tone.Line, compact = true)
            }
        }
        if (takes.isEmpty()) Text(l.label("You can also say your answer aloud and type what you said.", "Можно также произнести ответ вслух и записать его текстом."), style = StudyType.Small, color = c.inkSoft)
        else ListenBack(l)
    }
}

/** After the answer is saved: the learner's own takes right above the sample, so the two can be compared. */
@Composable
internal fun SpokenAnswer(session: StudySession, exercise: Exercise, l: Language) {
    if (session.takes.isNotEmpty()) Block {
        Meta(if (exercise.sampleAudioAssetPath != null) l.label("Your answer and the sample", "Ваш ответ и образец") else l.label("Your answer", "Ваш ответ"))
        TakeList(session.takes, l)
        ListenBack(l)
    }
    exercise.sampleAudioAssetPath?.let { ListeningPlayer(it, l, sample = true) }
}

private val StudySession.takes get() = recordingPaths.ifEmpty { listOfNotNull(recordingPath) }

@Composable
private fun ListenBack(l: Language) {
    Text(l.label("Replay your take for clarity, stress and rhythm. A transcript can't measure pronunciation.", "Прослушайте запись и проверьте ясность речи, ударения и ритм. По тексту нельзя оценить произношение."),
        style = StudyType.Small, color = Study.colors.inkSoft)
}

@Composable
private fun TranscribeButton(running: Boolean, vm: StudyViewModel, l: Language, start: () -> Unit) {
    if (running) return StudyButton(l.label("Stop", "Остановить"), vm.assist::stopTranscribing, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = Glyph.Stop)
    when (val obstacle = rememberObstacle(vm.runtime, ModelCatalog.whisper)) {
        null -> StudyButton(l.label("Transcribe selected take offline", "Распознать выбранную запись офлайн"), start, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
        else -> ModelObstacle(obstacle, l.label("Get Whisper in Settings", "Скачать Whisper в настройках"), l)
    }
}

/** Whole seconds left until [end] on the device clock, 0 when nothing is counted. [finished] runs once at the end. */
@Composable
private fun rememberCountdown(end: Long, finished: () -> Unit): Int {
    val done by rememberUpdatedState(finished)
    val haptic = LocalHapticFeedback.current
    var left by remember(end) { mutableIntStateOf(secondsUntil(end)) }
    // A countdown that ran out while the page was closed has nothing left to say.
    if (left > 0) LaunchedEffect(end) {
        while (left > 0) { delay(200); left = secondsUntil(end) }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        done()
    }
    return left
}

private fun secondsUntil(end: Long) = ((end - SystemClock.elapsedRealtime() + 999) / 1000).coerceIn(0, 60).toInt()

/** One tick when a new mark is reached. A rotation does not repeat it. */
@Composable
private fun CueHaptic(cue: SpeakingCue?, stepKey: String) {
    val haptic = LocalHapticFeedback.current
    var feltValue by rememberSaveable(stepKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(cue) {
        if (cue != null && cue.name != feltValue) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        feltValue = cue?.name
    }
}

@Composable
private fun LevelBar(level: Float) {
    val c = Study.colors
    val shown by animateFloatAsState(levelFraction(level), tween(180), label = "level")
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(c.sunken, cornerRadius = radius)
        if (shown > 0f) drawRoundRect(c.ink, size = Size(size.width * shown, size.height), cornerRadius = radius)
    }
}

/** Two minutes on a line with marks at 1:00 and 2:00. The recording simply goes on past the end. */
@Composable
private fun LongTurnLine(elapsedMillis: Long) {
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val y = size.height / 2
            fun line(end: Float, color: Color) = drawLine(color, Offset(0f, y), Offset(size.width * end, y), 4.dp.toPx())
            line(1f, c.sunken)
            line((elapsedMillis / 120_000f).coerceAtMost(1f), c.ink)
            listOf(0.5f, 1f).forEach { mark ->
                val x = (size.width * mark).coerceAtMost(size.width - 1.dp.toPx())
                drawLine(c.ink, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text("1:00", Modifier.weight(1f).wrapContentWidth(Alignment.End), style = StudyType.Mono, color = c.inkSoft)
            Text("2:00", Modifier.weight(1f).wrapContentWidth(Alignment.End), style = StudyType.Mono, color = c.inkSoft)
        }
    }
}

internal fun cueText(cue: SpeakingCue, l: Language) = when (cue) {
    SpeakingCue.ONE_MINUTE -> l.label("1 minute. You can speak for up to 2.", "1 минута. Можно говорить до двух.")
    SpeakingCue.TWO_MINUTES -> l.label("2 minutes. In the exam your long turn ends about here.", "2 минуты. На экзамене монолог заканчивается примерно здесь.")
    SpeakingCue.LIMIT_NEAR -> l.label("This take ends at 10:00. You can record another one.", "Запись остановится на 10:00. Можно записать следующую.")
}

internal fun recordingText(problem: RecordingProblem, saved: Recording?, l: Language): String {
    val reason = when (problem) {
        RecordingProblem.STORAGE -> l.label("Recording stopped: the file could not be saved. Check free space.", "Запись остановлена: файл не удалось сохранить. Проверьте свободное место.")
        RecordingProblem.MICROPHONE -> l.label("Recording stopped: the microphone stopped responding.", "Запись остановлена: микрофон перестал отвечать.")
        RecordingProblem.SOUND_BUSY -> l.label("Recording stopped: another app is using audio.", "Запись остановлена: звук занят другим приложением.")
        RecordingProblem.LIMIT_REACHED -> l.label("The take reached 10:00. You can record another one.", "Запись дошла до 10:00. Можно записать следующую.")
        RecordingProblem.NOTHING_RECORDED -> return l.label("No sound was recorded. Try again.", "Звук не записался. Попробуйте ещё раз.")
    }
    val length = saved?.let { clock((it.durationMillis / 1000).toInt()) } ?: return "$reason ${l.label("Nothing was saved.", "Ничего не сохранилось.")}"
    return "$reason ${l.label("Saved: $length.", "Сохранено: $length.")}"
}
