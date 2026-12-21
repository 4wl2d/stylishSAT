package com.tomilov.stylishsat.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import com.tomilov.stylishsat.BackupStatus
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.data.BackupException
import com.tomilov.stylishsat.data.TextSize
import com.tomilov.stylishsat.data.ThemeChoice
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.speech.Recording
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import com.tomilov.stylishsat.ui.theme.rememberSystemAnimationsOff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
fun SettingsScreen(s: StudyUiState, vm: StudyViewModel, back: () -> Unit) {
    val l = s.language
    val c = Study.colors
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), back)
            Spacer(Modifier.width(4.dp))
            Text(l.label("Settings", "Настройки"), style = StudyType.Title, color = c.ink)
        }
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(34.dp)) {
            if (s.exam.isExam) ProfileSection(s, vm, Modifier.rise(0))
            else Section(l.label("Free Roam: minutes a day", "Free Roam: минут в день"), Modifier.rise(0)) {
                Segmented(listOf(5, 10, 15, 20).map { it to "$it" }, s.profile.dailyMinutes, { value ->
                    vm.saveProfile(s.profile.copy(dailyMinutes = value))
                }, Modifier.fillMaxWidth(), fill = true)
                Hint(l.label("Your daily goal includes time spent on saved answers.",
                    "К цели засчитывается время работы над сохранёнными ответами."))
            }
            Section(l.label("Language", "Язык"), Modifier.rise(1)) {
                Segmented(Language.entries.map { it to if (it == Language.RU) "Русский" else "English" }, l, vm::selectLanguage, Modifier.fillMaxWidth(), fill = true)
                Hint(l.label("Menus and explanations follow this choice. Tasks stay in English.", "Язык меняется для меню и объяснений. Задания остаются на английском."))
            }
            AppearanceSection(s, vm, Modifier.rise(2))
            ModelsSection(s, vm, Modifier.rise(3))
            ContentSection(s, vm, Modifier.rise(4))
            RecordingsSection(s, vm)
            DataSection(s, vm)
            AboutSection(s, Modifier.rise(5))
        }
    }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(title)
        content()
    }
}

@Composable
private fun Hint(text: String) { Text(text, style = StudyType.Small, color = Study.colors.inkSoft) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val profile = s.profile
    var targetValue by rememberSaveable(s.exam, profile.target) { mutableStateOf(profile.target) }
    var knownValue by rememberSaveable(s.exam, profile.knownResult) { mutableStateOf(profile.knownResult) }
    var dateValue by rememberSaveable(s.exam, profile.examDateEpochDay) { mutableStateOf(profile.examDateEpochDay) }
    var minutesValue by rememberSaveable(s.exam, profile.dailyMinutes) { mutableIntStateOf(profile.dailyMinutes) }
    var pickerValue by rememberSaveable { mutableStateOf(false) }
    var savedValue by remember(s.exam) { mutableStateOf(false) }
    val dirty = targetValue.trim() != profile.target || knownValue.trim() != profile.knownResult ||
        dateValue != profile.examDateEpochDay || minutesValue != profile.dailyMinutes
    Section(l.label("${if (s.exam == Exam.IELTS) "IELTS" else "SAT"} profile", "Профиль ${if (s.exam == Exam.IELTS) "IELTS" else "SAT"}"), modifier) {
        Text(l.label("Minutes a day", "Минут в день"), style = StudyType.Strong, color = c.ink)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(15, 30, 45, 60, 75, 90, 105, 120) + profile.dailyMinutes).distinct().sorted().forEach { value ->
                val on = value == minutesValue
                Text("$value", Modifier.tapSurface(RoundedCornerShape(50), if (on) c.ink else c.sunken) { minutesValue = value; savedValue = false }
                    .padding(horizontal = 16.dp, vertical = 10.dp), style = StudyType.Mono.copy(fontSize = 15.sp), color = if (on) c.paper else c.ink)
            }
        }
        Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(16.dp), c.raised) { pickerValue = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.Calendar, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(l.label("Exam date", "Дата экзамена"), style = StudyType.Strong, color = c.ink)
                Text(dateValue?.let { shortDate(it, l) + " " + LocalDate.ofEpochDay(it).year } ?: l.label("Not set", "Не указана"), style = StudyType.Small, color = c.inkSoft)
            }
            if (dateValue != null) Text(l.label("Clear", "Сбросить"), Modifier.tapSurface(RoundedCornerShape(50), c.raised) { dateValue = null; savedValue = false }
                .padding(horizontal = 10.dp, vertical = 6.dp), style = StudyType.Button.copy(fontSize = 14.sp), color = c.inkSoft)
        }
        OutlinedTextField(targetValue, { targetValue = it; savedValue = false }, Modifier.fillMaxWidth(), label = { Text(l.label("Goal", "Цель")) },
            singleLine = true, shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
        OutlinedTextField(knownValue, { knownValue = it; savedValue = false }, Modifier.fillMaxWidth(), label = { Text(l.label("Known result (optional)", "Известный результат (необязательно)")) },
            singleLine = true, shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
        if (dirty) StudyButton(l.label("Save profile", "Сохранить профиль"), {
            vm.saveProfile(profile.copy(target = targetValue.trim(), knownResult = knownValue.trim(), examDateEpochDay = dateValue, dailyMinutes = minutesValue))
            savedValue = true
        }, Modifier.fillMaxWidth().popIn(from = 0.9f)) else if (savedValue) Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.Check, Modifier.popIn(from = 0.2f), tint = c.good, size = 16.dp); Spacer(Modifier.width(6.dp)); Meta(l.label("Saved on this device", "Сохранено на устройстве"), color = c.good)
        }
    }
    if (pickerValue) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (dateValue ?: LocalDate.now().toEpochDay()).let {
            LocalDate.ofEpochDay(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        })
        val colors = DatePickerDefaults.colors(containerColor = c.paper, selectedDayContainerColor = c.ink, selectedDayContentColor = c.paper,
            todayDateBorderColor = c.ink, todayContentColor = c.ink, headlineContentColor = c.ink, titleContentColor = c.inkSoft)
        DatePickerDialog(onDismissRequest = { pickerValue = false }, colors = colors, confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { dateValue = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay(); savedValue = false }
                pickerValue = false
            }) { Text("OK", style = StudyType.Button, color = c.ink) }
        }, dismissButton = { TextButton(onClick = { pickerValue = false }) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.inkSoft) } }) {
            DatePicker(state, colors = colors)
        }
    }
}

@Composable
private fun ModelsSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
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
    Section(l.label("On-device AI", "ИИ на устройстве"), modifier) {
        Hint(if (capability.supported) l.label("This 8 GB+ ARM64 device can run optional local feedback and transcription. Practice never needs them.", "Это устройство (ARM64, 8+ ГБ) может запускать локальный разбор и распознавание. Для практики они не нужны.")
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
                if (verifying?.modelId == spec.id) Hint(l.label("Verifying every byte…", "Проверка контрольной суммы…"))
                if (installed?.get(spec.id) == true && downloading?.modelId != spec.id) Hint(l.label("Installed and verified", "Установлено и проверено"))
            }
        }
        when (val status = downloadValue) {
            is DownloadState.Failed -> Text(l.label(status.message, "Загрузка прервана. Можно продолжить после проверки сети и свободного места. ${status.message}"), style = StudyType.Small, color = c.bad)
            is DownloadState.Paused -> Hint(l.label("Paused. The download resumes from the saved part.", "Пауза. Загрузка продолжится с сохранённого места."))
            else -> Unit
        }
        Hint(l.label("Keep the app open while downloading. Interrupted downloads resume after a restart.", "Не закрывайте приложение во время загрузки. После прерывания загрузку можно продолжить."))
        if (eligible) Block(spacing = 10.dp) {
            Text(l.label("Fast local feedback", "Быстрый локальный разбор"), style = StudyType.Strong, color = c.ink)
            when (val preparation = accelerationValue) {
                is LocalAccelerationState.Ready -> Hint(l.label("Prepared on this device. The preparation is reused after restarts.", "Подготовлено на этом устройстве. Подготовка сохраняется после перезапуска."))
                is LocalAccelerationState.Preparing -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.ink, trackColor = c.sunken)
                    Hint(l.label("Preparing locally. Keep the app open; lessons stay available.", "Идёт локальная подготовка. Не закрывайте приложение; уроки доступны."))
                }
                else -> {
                    Hint(l.label("One-time setup after downloading Gemma. It took about 40 seconds on the tested phone; allow up to a minute.", "Однократная подготовка после загрузки Gemma. На проверенном телефоне заняла около 40 секунд; выделите до минуты."))
                    if (preparation is LocalAccelerationState.Failed) Text(runtimeMessage(preparation.message, l), style = StudyType.Small, color = c.bad)
                    StudyButton(l.label("Prepare fast feedback", "Подготовить быстрый разбор"), vm::prepareLocalAcceleration, tone = Tone.Ink, compact = true,
                        enabled = installed?.get(ModelCatalog.gemma.id) == true && downloadValue !is DownloadState.Downloading && downloadValue !is DownloadState.Verifying)
                }
            }
        }
    }
}

/** Calmer motion keeps touch feedback but drops slides, bursts, shakes and staggered entrances. */
@Composable
private fun AppearanceSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val systemOff = rememberSystemAnimationsOff()
    Section(l.label("Appearance", "Оформление"), modifier) {
        Text(l.label("Theme", "Тема"), style = StudyType.Strong, color = c.ink)
        Segmented(listOf(ThemeChoice.SYSTEM to l.label("System", "Системная"), ThemeChoice.LIGHT to l.label("Light", "Светлая"),
            ThemeChoice.DARK to l.label("Dark", "Тёмная")), s.settings.theme, { theme -> vm.changeSettings { it.copy(theme = theme) } },
            Modifier.fillMaxWidth(), fill = true)
        Text(l.label("Text size in lessons and tasks", "Размер текста в уроках и заданиях"), style = StudyType.Strong, color = c.ink)
        Segmented(TextSize.entries.map { it to "${(it.scale * 100).toInt()}%" }, s.settings.textSize, { size -> vm.changeSettings { it.copy(textSize = size) } },
            Modifier.fillMaxWidth(), fill = true)
        StudyText(s.settings.textSize) {
            Text("Residents borrow a drill for a small fee and return it when the work is done.",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.raised).padding(16.dp),
                style = StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 28.sp), color = c.ink)
        }
        Row(Modifier.fillMaxWidth().toggleable(s.settings.reduceMotion || systemOff, enabled = !systemOff, role = Role.Switch) { vm.setReduceMotion(it) }
            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(l.label("Calmer motion", "Спокойная анимация"), style = StudyType.Strong, color = c.ink)
                Hint(if (systemOff) l.label("Android animations are off, so the app stays still.", "Анимации Android отключены, поэтому приложение не анимируется.")
                    else l.label("Fades instead of slides. No confetti, shakes or staggered entrances.", "Плавная смена вместо сдвигов. Без конфетти, встряхиваний и поочерёдного появления."))
            }
            Switch(s.settings.reduceMotion || systemOff, null, enabled = !systemOff, colors = SwitchDefaults.colors(
                checkedThumbColor = c.onMarker, checkedTrackColor = c.marker, checkedBorderColor = c.marker,
                uncheckedThumbColor = c.inkSoft, uncheckedTrackColor = c.sunken, uncheckedBorderColor = c.inkFaint))
        }
    }
}

private fun sizeLabel(bytes: Long) = if (bytes >= 1_000_000_000) "%.2f GB".format(java.util.Locale.ROOT, bytes / 1e9) else "${(bytes + 500_000) / 1_000_000} MB"

@Composable
private fun ContentSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val pack = s.pack ?: return
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importContent) }
    Section(l.label("Content", "Материалы"), modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${pack.title.text(l)}, v${pack.version}", style = StudyType.Strong, color = c.ink)
                Hint(l.label("${pack.exercises.size} tasks, ${pack.lessons.size} lessons", "${pack.exercises.size} заданий, ${pack.lessons.size} уроков"))
            }
            if (s.exam.isExam) StudyButton(l.label("Import", "Импорт"), { importLauncher.launch(arrayOf("application/json", "text/plain")) }, tone = Tone.Quiet, compact = true)
        }
        if (!s.exam.isExam) Hint(l.label("Includes offline voice notes, examples and self-checks.",
            "Включает офлайн-аудио, примеры и вопросы для самопроверки."))
        else Hint(l.label("Imports are validated. Your answers and the exact task versions you answered are kept.", "Импорт проверяется. Ваши ответы и точные версии заданий сохраняются."))
    }
}

@Composable
private fun RecordingsSection(s: StudyUiState, vm: StudyViewModel) {
    val l = s.language
    val c = Study.colors
    var recordingsValue by remember { mutableStateOf<List<Recording>>(emptyList()) }
    LaunchedEffect(s.attempts.size, s.session?.recordingPath) {
        recordingsValue = withContext(Dispatchers.IO) { vm.runtime.recorder.recordings() }
    }
    StopPlaybackOnLeave(vm.runtime.playback)
    if (recordingsValue.isEmpty()) return
    Section(l.label("Recordings", "Записи")) {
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

private const val MIN_PASSPHRASE = 10

/** Encrypted export and restore. No account or cloud: the learner decides where the file goes. */
@Composable
private fun DataSection(s: StudyUiState, vm: StudyViewModel) {
    val l = s.language
    val c = Study.colors
    val status by vm.backups.backup.collectAsStateWithLifecycle()
    // The passphrase is kept only in memory for the file picker round trip and is never saved.
    val passphrase = remember { TextFieldState() }
    val confirm = remember { TextFieldState() }
    fun passphraseCopy() = CharArray(passphrase.text.length) { passphrase.text[it] }
    var dialog by remember { mutableStateOf<Boolean?>(null) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var lostPassphrase by remember { mutableStateOf(false) }
    fun clear() { passphrase.clearText(); confirm.clearText(); dialog = null }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && passphrase.text.length >= MIN_PASSPHRASE) vm.backups.exportBackup(uri, passphraseCopy()) else if (uri != null) lostPassphrase = true
        clear()
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { restoreUri = uri; vm.backups.clearBackupStatus(); dialog = false }
    }
    val working = status is BackupStatus.Working
    Section(l.label("Your data", "Ваши данные")) {
        Text(l.label("Everything stays on this device, and uninstalling the app deletes it. Export an encrypted file to keep your own copy: no account and no cloud.",
            "Всё хранится только на устройстве, и удаление приложения стирает данные. Экспортируйте зашифрованный файл, чтобы сохранить свою копию: без аккаунта и облака."),
            style = StudyType.Small, color = c.ink)
        Hint(l.label("Includes answers, drafts, revisions, plans, notes, sittings and recordings across all three modes. Downloaded models and app settings are not included.",
            "Включает ответы, черновики, версии, планы, заметки, пробные экзамены и записи всех трёх режимов. Скачанные модели и настройки приложения не включаются."))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StudyButton(l.label("Export encrypted file", "Экспорт в зашифрованный файл"), { vm.backups.clearBackupStatus(); dialog = true }, Modifier.weight(1f), tone = Tone.Quiet, compact = true, enabled = !working)
            StudyButton(l.label("Restore", "Восстановить"), { restoreLauncher.launch(arrayOf("*/*")) }, tone = Tone.Quiet, compact = true, enabled = !working)
        }
        val message = when (val current = status) {
            is BackupStatus.NeedsPackage -> l.label(
                "This backup uses exam package v${current.version}. Import the matching package in SAT or IELTS settings, then restore again. Nothing has changed.",
                "Для этой копии нужен пакет заданий v${current.version}. Импортируйте его в настройках SAT или IELTS и повторите восстановление. Данные не изменились.")
            BackupStatus.Idle -> if (lostPassphrase) l.label("The passphrase was cleared while choosing the file. Start the export again.", "Пароль сброшен при выборе файла. Начните экспорт снова.") else null
            is BackupStatus.Working -> if (current.export) l.label("Encrypting…", "Шифрование…") else l.label("Checking the file and restoring…", "Проверка файла и восстановление…")
            is BackupStatus.Exported -> l.label("Saved ${current.answers} answers and ${current.recordings} recordings. Keep the file and passphrase safe: without the passphrase nobody, including you, can open it.",
                "Сохранено ответов: ${current.answers}, записей: ${current.recordings}. Храните файл и пароль: без пароля файл не откроет никто, включая вас.")
            is BackupStatus.Restored -> l.label("Restored ${current.added + current.replacedFresh} items." + if (current.keptLocal > 0) " ${current.keptLocal} items already on this device were newer or different and were kept." else "",
                "Восстановлено элементов: ${current.added + current.replacedFresh}." + if (current.keptLocal > 0) " Элементов, уже бывших на устройстве и оставленных без изменений: ${current.keptLocal}." else "")
            is BackupStatus.Failed -> when (current.reason) {
                BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED -> l.label("Wrong passphrase, or the file is damaged. Nothing was restored.", "Неверный пароль или файл повреждён. Ничего не восстановлено.")
                BackupException.Reason.TRUNCATED -> l.label("The file is incomplete. Nothing was restored.", "Файл неполный. Ничего не восстановлено.")
                BackupException.Reason.NOT_A_BACKUP -> l.label("This is not a StylishSAT backup file.", "Это не файл резервной копии StylishSAT.")
                BackupException.Reason.UNSUPPORTED_FORMAT, BackupException.Reason.UNSAFE_ENTRY -> l.label("This file was made by a newer app version or contains unexpected data. Nothing was restored.",
                    "Файл создан более новой версией приложения или содержит неожиданные данные. Ничего не восстановлено.")
                null -> l.label("Could not finish: ${current.detail}", "Не удалось завершить: ${current.detail}")
            }
        }
        message?.let { Row(verticalAlignment = Alignment.CenterVertically) {
            if (working) { CircularProgressIndicator(Modifier.size(16.dp), color = c.ink, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
            Text(it, style = StudyType.Small, color = if (status is BackupStatus.Failed) c.bad else c.inkSoft)
        } }
    }
    dialog?.let { exporting ->
        val tooShort = passphrase.text.length < MIN_PASSPHRASE
        val mismatch = exporting && !confirm.text.contentEquals(passphrase.text)
        AlertDialog(onDismissRequest = { clear(); restoreUri = null }, containerColor = c.paper,
            title = { Text(if (exporting) l.label("Encrypt your data", "Зашифровать данные") else l.label("Open backup", "Открыть копию"), style = StudyType.Title, color = c.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (exporting) l.label("Choose a passphrase of at least $MIN_PASSPHRASE characters. It is not stored anywhere and cannot be recovered.",
                        "Придумайте пароль не короче $MIN_PASSPHRASE символов. Он нигде не хранится и не может быть восстановлен.")
                        else l.label("Enter the passphrase used for this file. Work already on this device is kept.", "Введите пароль этого файла. Данные, уже бывшие на устройстве, сохранятся."),
                        style = StudyType.Small, color = c.inkSoft)
                    OutlinedSecureTextField(state = passphrase, modifier = Modifier.fillMaxWidth(),
                        label = { Text(l.label("Passphrase", "Пароль")) }, shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
                    if (exporting) OutlinedSecureTextField(state = confirm, modifier = Modifier.fillMaxWidth(),
                        label = { Text(l.label("Repeat passphrase", "Повторите пароль")) },
                        shape = RoundedCornerShape(16.dp), colors = studyFieldColors(), isError = confirm.text.isNotEmpty() && mismatch)
                }
            },
            confirmButton = {
                TextButton(enabled = !tooShort && !mismatch, onClick = {
                    if (exporting) { lostPassphrase = false; dialog = null; exportLauncher.launch("stylishsat-backup-${LocalDate.now()}.stylishsat") }
                    else { restoreUri?.let { vm.backups.restoreBackup(it, passphraseCopy()) }; restoreUri = null; clear() }
                }) { Text(if (exporting) l.label("Choose where to save", "Выбрать место") else l.label("Restore", "Восстановить"), style = StudyType.Button, color = if (!tooShort && !mismatch) c.ink else c.inkFaint) }
            },
            dismissButton = { TextButton(onClick = { clear(); restoreUri = null }) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.inkSoft) } })
    }
}

@Composable
private fun AboutSection(s: StudyUiState, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    var licensesValue by remember { mutableStateOf<String?>(null) }
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
    Section(l.label("About", "О приложении"), modifier) {
        Text(l.label("Private by default. Answers, drafts, recordings and feedback stay on this device and are excluded from system backup. Text leaves only when you copy or share it, or export an encrypted file.",
            "Данные остаются на устройстве. Ответы, черновики, записи и отзывы исключены из системной резервной копии. Текст передаётся только когда вы копируете его, делитесь им или экспортируете зашифрованный файл."),
            style = StudyType.Small, color = c.ink)
        Text(l.label("Lessons and tasks are original AI-authored drafts, machine-validated. Expert editorial review and student testing are pending. Accuracy here is a training estimate, not an official SAT score or IELTS band. AI and external feedback never change keys, grades or mastery.",
            "Уроки и задания — оригинальные ИИ-черновики с машинной проверкой. Экспертная редактура и испытания с учениками ожидаются. Точность здесь — учебная оценка, не официальный SAT score или IELTS band. ИИ и внешние отзывы не меняют ключи, оценки и уровень навыков."),
            style = StudyType.Small, color = c.inkSoft)
        Column {
            val rows = listOf<Pair<String, () -> Unit>>(
                l.label("Licenses & content provenance", "Лицензии и происхождение материалов") to {
                    licensesValue = listOf("licenses/whisper-LICENSE.txt", "licenses/content-notices.txt").joinToString("\n\n") { path -> runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrDefault(path) }
                },
                "SAT: College Board ↗" to { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://satsuite.collegeboard.org/sat/whats-on-the-test/structure".toUri())) }.getOrNull() },
                "IELTS Academic ↗" to { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://ielts.org/take-a-test/test-types/ielts-academic-test".toUri())) }.getOrNull() },
            )
            rows.take(if (s.exam.isExam) rows.size else 1).forEach { (title, action) ->
                Hairline()
                Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(12.dp), c.paper, onClick = action).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = StudyType.Body, color = c.ink)
                    GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
                }
            }
            Hairline()
        }
        Meta("stylishSAT ${version.orEmpty()}", color = c.inkFaint)
    }
    licensesValue?.let { text ->
        AlertDialog(onDismissRequest = { licensesValue = null }, containerColor = c.paper,
            title = { Text(l.label("Licenses", "Лицензии"), style = StudyType.Title, color = c.ink) },
            text = { Text(text, Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), style = StudyType.Mono.copy(fontSize = 12.sp, lineHeight = 17.sp), color = c.ink) },
            confirmButton = { TextButton(onClick = { licensesValue = null }) { Text("OK", style = StudyType.Button, color = c.ink) } })
    }
}
