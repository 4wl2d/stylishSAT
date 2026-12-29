package com.tomilov.stylishsat.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomilov.stylishsat.BuildConfig
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.DownloadProblem
import com.tomilov.stylishsat.ai.DownloadState
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.platform.usesTwentyFourHours
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import com.tomilov.stylishsat.update.AppRelease
import com.tomilov.stylishsat.update.InstallProblem
import com.tomilov.stylishsat.update.UpdateState
import java.time.Instant
import java.time.ZoneId

/** A newer version, on the app's own highlighter. One tap downloads it and brings up Android's question to install it. */
@Composable
internal fun UpdateBanner(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val updates = vm.updates
    val state by updates.state.collectAsStateWithLifecycle()
    val release = state.release?.takeIf { s.settings.checkUpdates == true } ?: return
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    val resting = !backupRunning(vm) && s.pendingWrites == 0
    var wanted by rememberSaveable(release.versionCode) { mutableStateOf(false) }
    var askMetered by rememberSaveable { mutableStateOf(false) }
    var linkFailed by remember { mutableStateOf(false) }
    var installsAllowed by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    LifecycleResumeEffect(context) {
        installsAllowed = context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    KeepScreenOn(state.downloading || state.preparing)
    // Installation closes the app, so it starts only while this page is open and nothing is being saved.
    LaunchedEffect(wanted, state.downloaded, resting) {
        if (wanted && state.downloaded && resting) { wanted = false; updates.install() }
    }
    fun start() { wanted = true; if (!state.downloaded) updates.download() }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(c.marker)) {
        GlyphIcon(Glyph.Download, Modifier.align(Alignment.TopEnd).offset(x = 44.dp, y = (-44).dp).popIn(200, 0.7f), tint = c.onMarker.copy(alpha = 0.09f), size = 150.dp)
        Column(Modifier.padding(start = 22.dp, top = 22.dp, end = 22.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Meta(l.label("New version", "Новая версия"), color = c.onMarker)
            Text(l.label("${release.versionName} is ready to install", "Версия ${release.versionName} готова к установке"), Modifier.semantics { heading() },
                style = StudyType.Headline.copy(fontSize = 28.sp, lineHeight = 32.sp), color = c.onMarker)
            Text(l.label("Your answers, drafts and recordings stay. The app closes while Android installs the update, then you can open it again.",
                "Ответы, черновики и записи останутся. На время установки приложение закроется, потом его можно открыть снова."), style = StudyType.Small, color = c.onMarker)
            if (BuildConfig.EDITION == "fdroid") Text(l.label("This file comes from the developer's GitHub page. F-Droid has not checked it.",
                "Этот файл со страницы разработчика на GitHub. F-Droid его не проверял."), style = StudyType.Small, color = c.onMarker)
            val download = state.download
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val problem = state.installProblem?.let { installText(it, l) } ?: (download as? DownloadState.Failed)?.let { downloadText(it, state.partialBytes > 0, l) }
                problem?.let { Text(it, style = StudyType.Strong.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.onMarker) }
                if (!installsAllowed) Text(l.label("Android will first ask you to allow installs from StylishSAT.", "Сначала Android попросит разрешить установку из StylishSAT."),
                    style = StudyType.Small, color = c.onMarker)
            }
            if (download is DownloadState.Downloading) {
                Bar(download.downloadedBytes.toFloat() / download.totalBytes.coerceAtLeast(1), color = c.onMarker, track = c.onMarker.copy(alpha = 0.16f), live = true)
                Text("${download.downloadedBytes / 1_000_000} / ${sizeText(download.totalBytes, l)}", style = StudyType.Mono, color = c.onMarker)
            }
            Spacer(Modifier.height(2.dp))
            when {
                download is DownloadState.Downloading -> StudyButton(l.label("Pause", "Пауза"), { wanted = false; updates.pause() }, Modifier.fillMaxWidth(), tone = Tone.Night, glyph = Glyph.Pause)
                download is DownloadState.Verifying || state.preparing -> StudyButton(l.label("Checking the file…", "Проверяем файл…"), {}, Modifier.fillMaxWidth(), enabled = false)
                state.downloaded -> StudyButton(l.label("Install", "Установить"), ::start, Modifier.fillMaxWidth(), tone = Tone.Night, arrow = true, enabled = resting)
                else -> {
                    val size = sizeText(release.file.sizeBytes - state.partialBytes, l)
                    StudyButton(if (state.partialBytes > 0) l.label("Resume, $size left", "Продолжить, осталось $size") else l.label("Install, $size", "Установить, $size"),
                        { if (updates.metered) askMetered = true else start() }, Modifier.fillMaxWidth(), tone = Tone.Night, arrow = true)
                }
            }
            Text(l.label("What's new ↗", "Что нового ↗"), Modifier.tapSurface(RoundedCornerShape(50), c.marker) { linkFailed = !openLink(context, LATEST_RELEASE) }
                .padding(vertical = 14.dp, horizontal = 4.dp), style = StudyType.Button.copy(fontSize = 14.sp), color = c.onMarker)
            if (linkFailed) Text(linkFailure(l), style = StudyType.Small, color = c.onMarker)
        }
    }
    if (askMetered) MeteredDialog(release, state, l, { askMetered = false }, ::start)
}

@Composable
private fun MeteredDialog(release: AppRelease, state: UpdateState, l: Language, dismiss: () -> Unit, start: () -> Unit) {
    val left = sizeText(release.file.sizeBytes - state.partialBytes, l)
    ConfirmDialog(l.label("Download $left now?", "Скачать $left сейчас?"), meteredText(l), l.label("Download", "Скачать"), l, dismiss, start)
}

private fun installText(problem: InstallProblem, l: Language) = when (problem) {
    InstallProblem.STORAGE -> l.label("Not enough space to install the update. Free some and try again.", "Не хватает места для установки. Освободите память и попробуйте ещё раз.")
    InstallProblem.REFUSED -> l.label("Android did not install the update. Nothing has changed. Try again or get the file from the release page.",
        "Android не установил обновление. Ничего не изменилось. Попробуйте ещё раз или скачайте файл со страницы версии.")
}

/** Off until the learner allows it. Until then the app makes no request, and saying no takes the same single tap as saying yes. */
@Composable
internal fun UpdatesSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier, showBanner: suspend () -> Unit) {
    val l = s.language
    val c = Study.colors
    val state by vm.updates.state.collectAsStateWithLifecycle()
    // The banner appears above all sections. It pushes this one down, so someone who asked for the check is taken to it.
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(asked, state.checking, state.release) {
        if (asked && !state.checking && state.checkProblem == null && state.release != null) { showBanner(); asked = false }
    }
    val allowed = s.settings.checkUpdates
    val bypass = l.label("These files come straight from the developer's GitHub page. If you use F-Droid, they skip its checks: F-Droid has not reviewed or built them.",
        "Эти файлы приходят прямо со страницы разработчика на GitHub. Если вы пользуетесь F-Droid, они обходят его проверку: F-Droid их не проверял и не собирал.")
    val request = l.label("GitHub sees your IP address, as any website does. The app sends nothing about you or your studies.",
        "GitHub увидит ваш IP-адрес, как любой сайт. Приложение не передаёт ничего о вас и вашей учёбе.")
    SettingsSection(l.label("App updates", "Обновления приложения"), modifier) {
        when {
            !vm.updates.supported -> SettingsHint(l.label("This copy is signed with another key, so Android will not accept updates from GitHub. Update it where you got it.",
                "Эта копия подписана другим ключом, поэтому Android не примет обновления с GitHub. Обновляйте её там, где вы её взяли."))
            allowed == null -> Block {
                Text(l.label("Get updates from GitHub?", "Получать обновления с GitHub?"), Modifier.semantics { heading() }, style = StudyType.Strong, color = c.ink)
                Text(l.label("If you agree, the app looks for a new version once a day while it is open. It downloads and installs one only when you tap the button.",
                    "Если вы согласны, приложение раз в день, пока оно открыто, проверяет, есть ли новая версия. Скачает и установит её только по вашему нажатию."), style = StudyType.Small, color = c.ink)
                Text(bypass, style = StudyType.Small, color = c.ink)
                SettingsHint(request)
                val answers: @Composable (Modifier) -> Unit = { cell ->
                    StudyButton(l.label("No, thanks", "Нет, спасибо"), { vm.allowUpdates(false) }, cell, tone = Tone.Ink, compact = true)
                    StudyButton(l.label("Allow", "Разрешить"), { asked = true; vm.allowUpdates(true) }, cell, tone = Tone.Ink, compact = true)
                }
                // Side by side, large text would cut the refusal.
                if (LocalDensity.current.fontScale >= 1.5f) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { answers(Modifier.fillMaxWidth()) }
                else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) { answers(Modifier.weight(1f).fillMaxHeight()) }
            }
            else -> {
                Row(Modifier.fillMaxWidth().toggleable(allowed, role = Role.Switch, onValueChange = { asked = it; vm.allowUpdates(it) }).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(l.label("Look for updates on GitHub", "Искать обновления на GitHub"), style = StudyType.Strong, color = c.ink)
                        SettingsHint(l.label("Once a day while the app is open. ", "Раз в день, пока приложение открыто. ") + bypass)
                    }
                    Switch(allowed, null, colors = SwitchDefaults.colors(
                        checkedThumbColor = c.onMarker, checkedTrackColor = c.marker, checkedBorderColor = c.marker,
                        uncheckedThumbColor = c.inkSoft, uncheckedTrackColor = c.sunken, uncheckedBorderColor = c.inkFaint))
                }
                SettingsHint(request)
                if (allowed) CheckLine(state, l) { asked = true; vm.updates.check() }
            }
        }
    }
}

@Composable
private fun CheckLine(state: UpdateState, l: Language, check: () -> Unit) {
    val c = Study.colors
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(checkText(state, context, l), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = StudyType.Small,
            color = if (state.checkProblem != null) c.bad else c.ink)
        StudyButton(l.label("Check now", "Проверить"), check, tone = Tone.Quiet, compact = true, enabled = !state.checking && !state.downloading && !state.preparing)
    }
}

private fun checkText(state: UpdateState, context: Context, l: Language): String {
    val release = state.release
    val checked = state.checkedAt?.let(Instant::ofEpochMilli)?.atZone(ZoneId.systemDefault())
    return when {
        state.checking -> l.label("Checking…", "Проверяем…")
        state.checkProblem == DownloadProblem.NO_CONNECTION -> l.label("No connection to GitHub. Try again later.", "Нет связи с GitHub. Попробуйте позже.")
        state.checkProblem != null -> l.label("The latest version could not be found out. Try again later.", "Не удалось узнать последнюю версию. Попробуйте позже.")
        release != null -> l.label("Version ${release.versionName} is available. The button is at the top of this page.", "Доступна версия ${release.versionName}. Кнопка вверху этой страницы.")
        state.needsLaterAndroid != null -> l.label("Version ${state.needsLaterAndroid} is out, but it needs a later version of Android.", "Вышла версия ${state.needsLaterAndroid}, но для неё нужен более новый Android.")
        checked == null -> l.label("Not checked yet.", "Ещё не проверяли.")
        else -> {
            val time = "${shortDate(checked.toLocalDate().toEpochDay(), l)}, ${timeOfDay(checked.hour * 60 + checked.minute, usesTwentyFourHours(context), l)}"
            l.label("You have the latest version. Checked $time.", "У вас последняя версия. Проверено: $time.")
        }
    }
}
