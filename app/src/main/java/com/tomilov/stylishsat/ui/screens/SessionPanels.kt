package com.tomilov.stylishsat.ui.screens

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomilov.stylishsat.*
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ListeningPlayer(assetPath: String, l: Language, sample: Boolean = false, createPlayer: () -> MediaPlayer = ::MediaPlayer) {
    val c = Study.colors
    val player = rememberAssetPlayer(assetPath, createPlayer = createPlayer)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayButton(player, l, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Meta(if (sample) l.label("Speaking: synthetic sample", "Устная речь: пример с синтезом речи") else l.label("Listening: synthetic voices, expert review pending", "Аудирование: синтез речи, ждём проверки эксперта"))
            Text(if (sample) l.label("Unreviewed sample, not a band exemplar.", "Образец без экспертной проверки, не эталон band.")
                else l.label("Transcript opens after you answer.", "Транскрипт откроется после ответа."), style = StudyType.Small, color = c.inkSoft)
            player.problem?.let { Text(playbackText(it, l), style = StudyType.Small, color = c.bad) }
        }
        if (player.playing) Waves(true, color = c.ink) else GlyphIcon(Glyph.Headphones, tint = c.inkFaint, size = 20.dp)
    }
}

private fun tutorRequest(s: StudyUiState): TutorRequest {
    val exercise = s.session!!.exercise!!
    return TutorRequestFactory.create(exercise, s.session!!.draft, s.language)
}

/** Opens Settings above the current page, which stays as it was. Null where there is no page to open them over. */
internal val LocalOpenSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Why [spec] cannot run on this device now, or null when it can or while that is still being checked. */
@Composable
internal fun rememberObstacle(runtime: RuntimeServices, spec: ModelSpec): LocalProblem? {
    val download by runtime.downloads.state.collectAsStateWithLifecycle()
    val obstacle by produceState<LocalProblem?>(null, spec.id, download is DownloadState.Installed) {
        value = withContext(Dispatchers.IO) { runtime.obstacle(spec) }
    }
    return obstacle
}

/** Takes the place of a button that could only fail: a way to the download, or one line on an unsupported device. */
@Composable
internal fun ModelObstacle(problem: LocalProblem, getIt: String, l: Language) {
    val settings = LocalOpenSettings.current
    if (problem == LocalProblem.MODEL_MISSING && settings != null)
        StudyButton(getIt, settings, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = Glyph.Download)
    else Text(problem.text.text(l), style = StudyType.Small, color = Study.colors.inkSoft)
}

@Composable
fun FeedbackPanel(s: StudyUiState, vm: StudyViewModel) {
    val session = s.session!!
    val exercise = session.exercise!!
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    val accelerationValue by vm.runtime.acceleration.state.collectAsStateWithLifecycle()
    val answerValue by vm.assist.answer.collectAsStateWithLifecycle()
    val answer = answerValue?.takeIf { it.stepKey == session.stepKey }
    val attemptId = remember(s.attempts, exercise) { s.lastAttempt(exercise)?.id }
    val saved = remember(s.feedback, attemptId, exercise) { s.feedback.localAnswer(attemptId, exercise) }
    var previewValue by remember { mutableStateOf(false) }
    var externalValue by rememberSaveable(session.stepKey) { mutableStateOf(s.feedback.externalText(session.externalFeedback)) }
    val request = tutorRequest(s)
    val handoff = if (previewValue) ChatGptHandoff.preview(request, exercise) else ""
    KeepScreenOn(answer?.running == true)
    Disclosure(l.label("More help", "Дополнительная помощь"), null, initiallyOpen = answer != null) {
        Text(l.label("AI can be wrong. Compare it with the key and explanation. It never changes your result or level.",
            "ИИ может ошибаться: сверяйте с ключом и разбором. Он не меняет результат или уровень."), style = StudyType.Small, color = c.inkSoft)
        val obstacle = rememberObstacle(vm.runtime, ModelCatalog.gemma)
        when {
            answer?.running == true -> StudyButton(l.label("Stop", "Остановить"), vm.assist::stopExplaining, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = Glyph.Stop)
            obstacle != null -> ModelObstacle(obstacle, l.label("Get Gemma in Settings", "Скачать Gemma в настройках"), l)
            accelerationValue is LocalAccelerationState.Preparing -> Text(l.label("Local setup is in progress. The prepared explanation above is available now.", "Идёт локальная подготовка. Готовый разбор выше уже доступен."), style = StudyType.Small, color = c.inkSoft)
            else -> StudyButton(if (answer == null && saved == null) l.label("Explain with local AI", "Разобрать с локальным ИИ") else l.label("Explain again", "Разобрать ещё раз"),
                vm.assist::explain, Modifier.fillMaxWidth(), tone = Tone.Ink, compact = true, glyph = Glyph.Spark)
        }
        val written = answer?.text?.takeIf { it.isNotBlank() }
        (written ?: saved)?.let { text -> MarginNote(rule = c.inkSoft) {
            Meta(l.label("Local AI feedback for practice only", "Отзыв локального ИИ только для тренировки"))
            SelectionContainer { Text(remember(text) { formatAnswer(text.studyText()) }, style = StudyType.Body, color = c.ink) }
        } }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            when (answer?.stage) {
                WorkStage.LOADING -> l.label("Loading the local model…", "Загрузка локальной модели…")
                WorkStage.WRITING -> l.label("Writing on this device…", "Ответ составляется на устройстве…")
                WorkStage.STOPPED -> if (written == null) l.label("Stopped.", "Остановлено.") else l.label("Stopped. This answer is incomplete.", "Остановлено. Ответ неполный.")
                WorkStage.FAILED -> listOfNotNull(l.label("This answer is incomplete.", "Ответ неполный.").takeIf { written != null }, answer.problem?.text?.text(l)).joinToString(" ")
                WorkStage.DONE, null -> null
            }?.let { Text(it, style = StudyType.Small, color = if (answer?.stage == WorkStage.FAILED) c.bad else c.inkSoft) }
        }
        StudyButton(l.label("Ask ChatGPT yourself ↗", "Спросить ChatGPT самостоятельно ↗"), { previewValue = true }, Modifier.fillMaxWidth(), tone = Tone.Line, compact = true)
        OutlinedTextField(externalValue, { externalValue = it }, label = { Text(l.label("Paste feedback you received (optional)", "Вставьте полученный отзыв (необязательно)")) },
            minLines = 3, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
        if (externalValue.isNotBlank()) {
            val kept = s.feedback.hasFeedback(attemptId, exercise, EXTERNAL_FEEDBACK, externalValue)
            StudyButton(if (kept) l.label("Saved", "Сохранено") else l.label("Save as external feedback", "Сохранить как внешний отзыв"),
                { vm.saveFeedback(externalValue, expectedStep = session.stepKey) }, tone = Tone.Quiet, compact = true, enabled = !kept, glyph = Glyph.Check.takeIf { kept })
        }
    }
    if (previewValue) AlertDialog(onDismissRequest = { previewValue = false }, containerColor = c.paper,
        title = { Text(l.label("Review before sharing", "Текст перед передачей"), style = StudyType.Title, color = c.ink) }, text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(l.label("Use your own ChatGPT account. Copy or share it; you send the request yourself.", "Используйте свой аккаунт ChatGPT. Скопируйте или поделитесь; запрос отправляете вы сами."), style = StudyType.Small, color = c.inkSoft)
                SelectionContainer { Text(handoff, style = StudyType.Mono.copy(fontSize = 12.sp, lineHeight = 17.sp), color = c.ink) }
            }
        }, confirmButton = { TextButton(onClick = { if (ChatGptHandoff.copy(context, handoff)) vm.notify("Copied", "Скопировано"); previewValue = false }) { Text(l.label("Copy", "Копировать"), style = StudyType.Button, color = c.ink) } },
        dismissButton = { TextButton(onClick = { ChatGptHandoff.share(context, handoff, l) }) { Text(l.label("Share…", "Поделиться…"), style = StudyType.Button, color = c.ink) } })
}
