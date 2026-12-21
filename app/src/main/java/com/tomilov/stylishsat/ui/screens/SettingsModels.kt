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
import kotlinx.coroutines.withContext

@Composable
internal fun ModelsSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val downloadValue by vm.runtime.downloads.state.collectAsStateWithLifecycle()
    val accelerationValue by vm.runtime.acceleration.state.collectAsStateWithLifecycle()
    val capability = remember { vm.runtime.capability }
    val eligible = remember { vm.runtime.acceleration.eligible }
    // Receipt and file checks run off the main thread, once per download phase rather than per progress byte.
    val phase = when (val state = downloadValue) {
        is DownloadState.Downloading -> "downloading:${state.modelId}"
        else -> state.toString()
    }
    val installed by produceState<Map<String, Boolean>?>(null, phase) {
        value = withContext(Dispatchers.IO) {
            vm.runtime.acceleration.refresh()
            ModelCatalog.all.associate { it.id to vm.runtime.downloads.isInstalled(it) }
        }
    }
    SettingsSection(l.label("On-device AI", "ИИ на устройстве"), modifier) {
        SettingsHint(if (capability.supported) l.label("This 8 GB+ ARM64 device can run optional local feedback and transcription. Practice never needs them.", "Это устройство (ARM64, 8+ ГБ) может запускать локальный разбор и распознавание. Для практики они не нужны.")
            else l.label("Local AI needs 8 GB+ RAM and ARM64. Lessons, practice, recording and manual transcripts work on this device.", "Для локального ИИ нужны 8+ ГБ RAM и ARM64. Уроки, практика, запись и ручной транскрипт работают на этом устройстве."))
        ModelCatalog.all.forEach { spec ->
            val downloading = downloadValue as? DownloadState.Downloading
            val verifying = downloadValue as? DownloadState.Verifying
            Block(spacing = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(spec.name, style = StudyType.Strong, color = c.ink)
                        Meta("${sizeLabel(spec.sizeBytes)}, SHA-256")
                    }
                    when {
                        downloading?.modelId == spec.id -> StudyButton(l.label("Pause", "Пауза"), vm.runtime.downloads::cancel, tone = Tone.Quiet, compact = true, glyph = Glyph.Pause)
                        verifying?.modelId == spec.id -> CircularProgressIndicator(Modifier.size(22.dp), color = c.ink, strokeWidth = 2.dp)
                        installed?.get(spec.id) == true -> GlyphIcon(Glyph.Check, tint = c.good, size = 22.dp)
                        installed == null -> Unit
                        else -> StudyButton(l.label("Get", "Скачать"), { vm.runtime.downloads.start(spec) }, tone = Tone.Ink, compact = true, glyph = Glyph.Download,
                            enabled = capability.supported && downloading == null && verifying == null)
                    }
                }
                if (downloading?.modelId == spec.id) {
                    Bar(downloading.downloadedBytes.toFloat() / downloading.totalBytes.coerceAtLeast(1))
                    Text("${downloading.downloadedBytes / 1_000_000} / ${downloading.totalBytes / 1_000_000} MB", style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
                }
                if (verifying?.modelId == spec.id) SettingsHint(l.label("Verifying every byte…", "Проверка контрольной суммы…"))
                if (installed?.get(spec.id) == true && downloading?.modelId != spec.id) SettingsHint(l.label("Installed and verified", "Установлено и проверено"))
            }
        }
        when (val status = downloadValue) {
            is DownloadState.Failed -> Text(l.label(status.message, "Загрузка прервана. Можно продолжить после проверки сети и свободного места. ${status.message}"), style = StudyType.Small, color = c.bad)
            is DownloadState.Paused -> SettingsHint(l.label("Paused. The download resumes from the saved part.", "Пауза. Загрузка продолжится с сохранённого места."))
            else -> Unit
        }
        SettingsHint(l.label("Keep the app open while downloading. Interrupted downloads resume after a restart.", "Не закрывайте приложение во время загрузки. После прерывания загрузку можно продолжить."))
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
                    if (preparation is LocalAccelerationState.Failed) Text(runtimeMessage(preparation.message, l), style = StudyType.Small, color = c.bad)
                    StudyButton(l.label("Prepare fast feedback", "Подготовить быстрый разбор"), vm::prepareLocalAcceleration, tone = Tone.Ink, compact = true,
                        enabled = installed?.get(ModelCatalog.gemma.id) == true && downloadValue !is DownloadState.Downloading && downloadValue !is DownloadState.Verifying)
                }
            }
        }
    }
}

private fun sizeLabel(bytes: Long) = if (bytes >= 1_000_000_000) "%.2f GB".format(java.util.Locale.ROOT, bytes / 1e9) else "${(bytes + 500_000) / 1_000_000} MB"
