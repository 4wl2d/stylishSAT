package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.DownloadState
import com.tomilov.stylishsat.ai.LocalAccelerationState
import com.tomilov.stylishsat.ai.LocalRuntime
import com.tomilov.stylishsat.ai.ModelCatalog
import com.tomilov.stylishsat.ai.RuntimeServices
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
internal fun IntensiveSheet(s: StudyUiState, vm: StudyViewModel, dismiss: () -> Unit) {
    val l = s.language
    val c = Study.colors
    StudySheet(dismiss) {
        Text(l.label("Intensive", "Интенсив"), style = StudyType.Headline, color = c.ink)
        Text(l.label("Up to three priorities, timed checks, a review of your own errors and an exam-day checklist.",
            "До трёх приоритетов, проверки на время, разбор ваших ошибок и чек-лист к экзамену."), style = StudyType.Body, color = c.inkSoft)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(2, 4, 6).forEachIndexed { index, hours ->
                Column(Modifier.weight(1f).popIn(120L + index * 50L, 0.8f).tapSurface(RoundedCornerShape(20.dp), c.raised, border = BorderStroke(1.dp, c.line)) { vm.makePlan(hours); dismiss() }
                    .padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$hours", style = StudyType.Numeral, color = c.ink)
                    Meta(l.label("hours", if (hours == 6) "часов" else "часа"))
                }
            }
        }
        if (s.session?.finished == false) Text(l.label("Your current session will be saved and closed.", "Текущая сессия будет сохранена и закрыта."), style = StudyType.Small, color = c.inkSoft)
        Hairline()
        IntensiveOfflineReadiness(l, s.pack?.version ?: 0, vm.runtime)
    }
}

@Composable
internal fun IntensiveTimeline(s: StudyUiState, vm: StudyViewModel, plan: StudyPlan) {
    val l = s.language
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionLabel(l.label("Intensive plan", "План интенсива"), Modifier.padding(bottom = 6.dp), minutes(plan.totalMinutes, l))
        plan.blocks.forEach { block ->
            Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(14.dp), c.paper) { vm.completeBlock(block.id) }.padding(vertical = 10.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.pop(block.completed.takeIf { it }).size(24.dp).clip(CircleShape).background(if (block.completed) c.ink else Color.Transparent)
                    .border(1.5.dp, if (block.completed) c.ink else c.inkFaint, CircleShape), contentAlignment = Alignment.Center) {
                    if (block.completed) GlyphIcon(Glyph.Check, tint = c.paper, size = 14.dp)
                }
                Spacer(Modifier.width(14.dp))
                Text(blockTitle(block.type, l), Modifier.weight(1f), style = StudyType.Strong, color = if (block.completed) c.inkSoft else c.ink)
                Text(minutes(block.minutes, l), style = StudyType.Mono, color = c.inkSoft)
            }
        }
        val unfinished = plan.blocks.filterNot { it.completed }.sumOf { it.minutes }
        val remaining = key(plan.id, unfinished) { rememberSliderState(StudyPlanner.intensiveRemainder(plan).toFloat(), steps = 10, trackRange = 30f..360f) }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(l.label("Time left today", "Осталось сегодня"), Modifier.weight(1f), style = StudyType.Small, color = c.inkSoft)
            Text(minutes(remaining.value.toInt(), l), style = StudyType.Mono, color = c.ink)
        }
        Slider(remaining, onValueChange = { remaining.value = it }, Modifier.semantics {
            contentDescription = l.label("Time left today", "Осталось сегодня")
            stateDescription = minutes(remaining.value.toInt(), l)
        },
            colors = SliderDefaults.colors(thumbColor = c.ink, activeTrackColor = c.ink, inactiveTrackColor = c.sunken, activeTickColor = c.paper, inactiveTickColor = c.inkFaint))
        StudyButton(l.label("Fit the rest into this time", "Уложить остаток в это время"), { vm.recalculate(remaining.value.toInt()) }, Modifier.fillMaxWidth(),
            tone = Tone.Quiet, compact = true, enabled = unfinished > 0 && remaining.value.toInt() != unfinished)
    }
}

private data class IntensiveOfflineFiles(
    val modelsSupported: Boolean,
    val gemmaInstalled: Boolean,
    val whisperInstalled: Boolean,
    val accelerationEligible: Boolean,
)

/** Read download/preparation state only here, so progress cannot recompose the whole course. */
@Composable
private fun IntensiveOfflineReadiness(l: Language, packVersion: Int, runtime: RuntimeServices) {
    val c = Study.colors
    val owner = LocalLifecycleOwner.current
    val downloadValue by runtime.downloads.state.collectAsStateWithLifecycle()
    val accelerationValue by runtime.acceleration.state.collectAsStateWithLifecycle()
    val installationValue by produceState<Result<IntensiveOfflineFiles>?>(null, runtime, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            runtime.downloads.state.map { state ->
                // Byte progress changes frequently; installation receipts need checking only at phase changes.
                when (state) {
                    is DownloadState.Downloading -> "downloading:${state.modelId}"
                    is DownloadState.Verifying -> "verifying:${state.modelId}"
                    is DownloadState.Installed -> "installed:${state.modelId}"
                    is DownloadState.Paused -> "paused:${state.modelId}"
                    is DownloadState.Failed -> "failed:${state.modelId}"
                    DownloadState.Idle -> "idle"
                }
            }.distinctUntilChanged().collect {
                value = try {
                    Result.success(withContext(Dispatchers.IO) {
                        // Existing lightweight receipt/file-stat checks. No native initialization or full-file hash.
                        runtime.acceleration.refresh()
                        IntensiveOfflineFiles(runtime.capability.supported,
                            runtime.downloads.isInstalled(ModelCatalog.gemma),
                            runtime.downloads.isInstalled(ModelCatalog.whisper), runtime.acceleration.eligible)
                    })
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (error: Exception) { Result.failure(error) }
            }
        }
    }
    val files = installationValue?.getOrNull()
    val failed = installationValue?.isFailure == true
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Meta(l.label("Works offline", "Работает без интернета"), color = c.ink)
        StatusLine(l.label("Lessons & audio", "Уроки и аудио"), "v$packVersion", true)
        if (LocalRuntime.INCLUDED) StatusLine("Gemma", intensiveModelStatus(l, ModelCatalog.gemma.id, files?.gemmaInstalled, files?.modelsSupported, failed, downloadValue), files?.gemmaInstalled == true && files.modelsSupported)
        StatusLine("Whisper", intensiveModelStatus(l, ModelCatalog.whisper.id, files?.whisperInstalled, files?.modelsSupported, failed, downloadValue), files?.whisperInstalled == true && files.modelsSupported)
        if (files?.accelerationEligible == true) StatusLine(l.label("Fast feedback", "Быстрый разбор"), when (accelerationValue) {
            is LocalAccelerationState.Ready -> l.label("prepared", "подготовлен")
            is LocalAccelerationState.Preparing -> l.label("preparing", "готовится")
            is LocalAccelerationState.Failed -> l.label("check Settings", "см. настройки")
            is LocalAccelerationState.Idle -> l.label("not prepared", "не подготовлен")
        }, accelerationValue is LocalAccelerationState.Ready)
        Text(if (files?.modelsSupported == false) l.label("Local AI needs 8 GB+ RAM and ARM64. Lessons, audio and self-check work on this device.",
            "Для локального ИИ нужны 8+ ГБ RAM и ARM64. Уроки, аудио и самопроверка работают на этом устройстве.")
            else l.label("Model downloads live in Settings.", "Загрузка моделей — в настройках."), style = StudyType.Small, color = c.inkSoft)
    }
}

@Composable
fun StatusLine(name: String, status: String, ok: Boolean) {
    val c = Study.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (ok) c.good else c.inkFaint))
        Spacer(Modifier.width(10.dp))
        Text(name, Modifier.weight(1f), style = StudyType.Strong.copy(fontSize = 15.sp), color = c.ink)
        Text(status, style = StudyType.Small, color = c.inkSoft)
    }
}

private fun intensiveModelStatus(l: Language, modelId: String, installed: Boolean?, supported: Boolean?, failed: Boolean, state: DownloadState): String = when {
    failed -> l.label("status unavailable", "статус недоступен")
    supported == false -> if (installed == true) l.label("installed but unavailable here", "установлено, но запуск недоступен") else l.label("not supported here", "не поддерживается")
    state is DownloadState.Downloading && state.modelId == modelId -> l.label("downloading", "загружается")
    state is DownloadState.Verifying && state.modelId == modelId -> l.label("verifying", "проверяется")
    installed == null -> l.label("checking…", "проверка…")
    installed == true -> l.label("installed", "установлено")
    state is DownloadState.Paused && state.modelId == modelId -> l.label("paused", "пауза")
    state is DownloadState.Failed && state.modelId == modelId -> l.label("retry in Settings", "повторите в настройках")
    else -> l.label("not installed", "не установлено")
}

fun blockTitle(type: PlanBlockType, l: Language) = when (type) {
    PlanBlockType.DIAGNOSTIC -> l.label("Diagnostic", "Диагностика")
    PlanBlockType.LESSON_PRACTICE -> l.label("Lessons & practice", "Уроки и практика")
    PlanBlockType.BREAK -> l.label("Break", "Перерыв")
    PlanBlockType.TIMED_CHECK -> l.label("Timed check", "Проверка на время")
    PlanBlockType.REVIEW -> l.label("Error review", "Разбор ошибок")
    PlanBlockType.CHECKLIST -> l.label("Exam-day checklist", "Чек-лист к экзамену")
}
