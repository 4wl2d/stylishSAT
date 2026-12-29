package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class ModelFiles(val installed: Boolean, val partialBytes: Long)

@Composable
internal fun ModelsSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val downloads = vm.runtime.downloads
    val scope = rememberCoroutineScope()
    val downloadValue by downloads.state.collectAsStateWithLifecycle()
    val accelerationValue by vm.runtime.acceleration.state.collectAsStateWithLifecycle()
    val capability = remember { vm.runtime.capability }
    val eligible = remember { vm.runtime.acceleration.eligible }
    var removalsValue by remember { mutableIntStateOf(0) }
    var removeValue by remember { mutableStateOf<ModelSpec?>(null) }
    var meteredValue by remember { mutableStateOf<ModelSpec?>(null) }
    // Receipt and file checks run off the main thread, once per download phase rather than per progress byte.
    val phase = when (val state = downloadValue) {
        is DownloadState.Downloading -> "downloading:${state.modelId}"
        else -> state.toString()
    }
    val files by produceState<Map<String, ModelFiles>?>(null, phase, removalsValue) {
        value = withContext(Dispatchers.IO) {
            vm.runtime.acceleration.refresh()
            ModelCatalog.all.associate { it.id to ModelFiles(downloads.isInstalled(it), downloads.partialBytes(it)) }
        }
    }
    val busy = downloadValue is DownloadState.Downloading || downloadValue is DownloadState.Verifying
    KeepScreenOn(busy || accelerationValue is LocalAccelerationState.Preparing)
    SettingsSection(l.label("On-device AI", "ИИ на устройстве"), modifier) {
        SettingsHint(if (capability.supported && !LocalRuntime.INCLUDED) l.label("This 8 GB+ ARM64 device can run optional local transcription. Practice never needs it.", "Это устройство (ARM64, 8+ ГБ) может запускать локальное распознавание речи. Для практики оно не нужно.")
            else if (capability.supported) l.label("This 8 GB+ ARM64 device can run optional local feedback and transcription. Practice never needs them.", "Это устройство (ARM64, 8+ ГБ) может запускать локальный разбор и распознавание. Для практики они не нужны.")
            else l.label("Local AI needs 8 GB+ RAM and ARM64. Lessons, practice, recording and manual transcripts work on this device.", "Для локального ИИ нужны 8+ ГБ RAM и ARM64. Уроки, практика, запись и ручной транскрипт работают на этом устройстве."))
        ModelCatalog.all.forEach { spec ->
            val found = files?.get(spec.id)
            // An app installed from GitHub may have left Gemma behind. It can only be removed here.
            val included = spec != ModelCatalog.gemma || LocalRuntime.INCLUDED
            if (!included && found?.installed != true && (found?.partialBytes ?: 0) == 0L) return@forEach
            val downloading = (downloadValue as? DownloadState.Downloading)?.takeIf { it.modelId == spec.id }
            val verifying = (downloadValue as? DownloadState.Verifying)?.modelId == spec.id
            val partial = found?.partialBytes?.takeIf { it > 0 && downloading == null && !verifying }
            Block(spacing = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(spec.name, style = StudyType.Strong, color = c.ink)
                        Meta("${sizeText(spec.sizeBytes, l)}, SHA-256")
                    }
                    when {
                        downloading != null -> StudyButton(l.label("Pause", "Пауза"), downloads::cancel, tone = Tone.Quiet, compact = true, glyph = Glyph.Pause)
                        verifying -> CircularProgressIndicator(Modifier.size(22.dp), color = c.ink, strokeWidth = 2.dp)
                        found == null -> Unit
                        !included -> Unit
                        found.installed -> GlyphIcon(Glyph.Check, tint = c.good, size = 22.dp)
                        else -> StudyButton(if (partial == null) l.label("Get", "Скачать") else l.label("Resume", "Продолжить"),
                            { if (downloads.metered()) meteredValue = spec else downloads.start(spec) },
                            tone = Tone.Ink, compact = true, glyph = Glyph.Download, enabled = capability.supported && !busy)
                    }
                }
                downloading?.let {
                    Bar(it.downloadedBytes.toFloat() / it.totalBytes.coerceAtLeast(1))
                    Text("${it.downloadedBytes / 1_000_000} / ${it.totalBytes / 1_000_000} ${l.label("MB", "МБ")}", style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
                }
                if (verifying) SettingsHint(l.label("Verifying every byte…", "Проверка контрольной суммы…"))
                (downloadValue as? DownloadState.Failed)?.takeIf { it.modelId == spec.id }?.let {
                    Text(downloadText(it, partial != null, l), style = StudyType.Small, color = c.bad)
                }
                partial?.let { SettingsHint(l.label("${sizeText(it, l)} of ${sizeText(spec.sizeBytes, l)} downloaded.", "Загружено ${sizeText(it, l)} из ${sizeText(spec.sizeBytes, l)}.")) }
                if (!included) SettingsHint(LocalProblem.NOT_INCLUDED.text.text(l))
                else if (found?.installed == true && !verifying) SettingsHint(l.label("Installed and verified", "Установлено и проверено"))
                if (partial != null || found?.installed == true && !verifying)
                    StudyButton(if (partial == null) l.label("Remove", "Удалить") else l.label("Discard download", "Удалить загрузку"), { removeValue = spec },
                        tone = Tone.Quiet, compact = true, enabled = !busy && accelerationValue !is LocalAccelerationState.Preparing)
            }
        }
        SettingsHint(l.label("Models come from Hugging Face, which sees your IP address. Keep the app open while downloading. Interrupted downloads resume after a restart.", "Модели загружаются с Hugging Face, и сайт увидит ваш IP-адрес. Не закрывайте приложение во время загрузки. После прерывания загрузку можно продолжить."))
        if (eligible) Block(spacing = 10.dp) {
            Text(l.label("Fast local feedback", "Быстрый локальный разбор"), style = StudyType.Strong, color = c.ink)
            when (val preparation = accelerationValue) {
                is LocalAccelerationState.Ready -> SettingsHint(l.label("Prepared on this device. The preparation is reused after restarts.", "Подготовлено на этом устройстве. Подготовка сохраняется после перезапуска."))
                is LocalAccelerationState.Preparing -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.ink, trackColor = c.sunken)
                    SettingsHint(l.label("Preparing locally. Keep the app open; lessons stay available.", "Идёт локальная подготовка. Не закрывайте приложение; уроки доступны."))
                }
                else -> {
                    SettingsHint(l.label("One-time setup after downloading Gemma. It took about 40 seconds on the tested phone; allow up to a minute.", "Однократная подготовка после загрузки Gemma. На проверенном телефоне заняла около 40 секунд; выделите до минуты."))
                    if (preparation is LocalAccelerationState.Failed) Text(if (preparation.problem == LocalProblem.FAILED)
                        l.label("The setup did not finish. Local feedback still works without it.", "Подготовка не завершилась. Локальный разбор работает и без неё.")
                        else preparation.problem.text.text(l), style = StudyType.Small, color = c.bad)
                    StudyButton(l.label("Prepare fast feedback", "Подготовить быстрый разбор"), vm::prepareLocalAcceleration, tone = Tone.Ink, compact = true,
                        enabled = files?.get(ModelCatalog.gemma.id)?.installed == true && !busy)
                }
            }
        }
    }
    meteredValue?.let { spec ->
        val left = sizeText(spec.sizeBytes - (files?.get(spec.id)?.partialBytes ?: 0), l)
        ConfirmDialog(l.label("Download $left now?", "Скачать $left сейчас?"),
            meteredText(l), l.label("Download", "Скачать"), l, { meteredValue = null }) { downloads.start(spec) }
    }
    removeValue?.let { spec ->
        val found = files?.get(spec.id)
        val installed = found?.installed == true
        val size = sizeText(if (installed) spec.sizeBytes else found?.partialBytes ?: 0, l)
        ConfirmDialog(if (installed) l.label("Remove ${spec.name}?", "Удалить ${spec.name}?") else l.label("Discard this download?", "Удалить незаконченную загрузку?"),
            l.label("This frees $size. Your answers, progress and recordings stay.", "Освободится $size. Ответы, прогресс и записи останутся."),
            if (installed) l.label("Remove", "Удалить") else l.label("Discard", "Удалить"), l, { removeValue = null }) {
            scope.launch {
                if (!vm.runtime.removeModel(spec)) vm.notify("The model is being used. Try again when it has finished.", "Модель сейчас работает. Попробуйте, когда она закончит.")
                removalsValue++
            }
        }
    }
}

internal fun meteredText(l: Language) = l.label("You are on mobile data or on Wi-Fi with a data limit.", "Сейчас используется мобильный интернет или Wi-Fi с лимитом трафика.")

/** A question before something that costs data or cannot be undone. The text names the consequence. */
@Composable
internal fun ConfirmDialog(title: String, text: String, confirm: String, l: Language, dismiss: () -> Unit, onConfirm: () -> Unit) {
    val c = Study.colors
    AlertDialog(onDismissRequest = dismiss, containerColor = c.paper,
        title = { Text(title, style = StudyType.Title, color = c.ink) },
        text = { Text(text, style = StudyType.Body, color = c.ink) },
        confirmButton = { TextButton(onClick = { dismiss(); onConfirm() }) { Text(confirm, style = StudyType.Button, color = c.ink) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.ink) } })
}

internal fun downloadText(failure: DownloadState.Failed, partKept: Boolean, l: Language): String = when (failure.problem) {
    DownloadProblem.NO_CONNECTION -> if (partKept) l.label("The connection was lost. The downloaded part is kept.", "Связь прервалась. Загруженная часть сохранена.")
        else l.label("No connection. Check the network and try again.", "Нет связи. Проверьте сеть и попробуйте ещё раз.")
    DownloadProblem.SERVER -> l.label("The server did not send the file. Try again later.", "Сервер не отдал файл. Попробуйте позже.")
    DownloadProblem.STORAGE -> l.label("Not enough space: ${sizeText(failure.neededBytes, l)} needed, ${sizeText(failure.freeBytes, l)} free.",
        "Не хватает места: нужно ${sizeText(failure.neededBytes, l)}, свободно ${sizeText(failure.freeBytes, l)}.")
    DownloadProblem.DAMAGED -> l.label("The file arrived damaged and was deleted. Download it again.", "Файл загрузился с ошибкой и удалён. Скачайте его ещё раз.")
}

/** Sizes as Android's own settings show them: 2.6 GB, 148 MB. */
internal fun sizeText(bytes: Long, l: Language): String = if (bytes >= 1_000_000_000) "%.1f".format(l.locale(), bytes / 1e9) + l.label(" GB", " ГБ")
    else "${(bytes + 500_000) / 1_000_000} ${l.label("MB", "МБ")}"
