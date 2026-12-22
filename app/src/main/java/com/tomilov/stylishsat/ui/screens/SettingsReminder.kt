package com.tomilov.stylishsat.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.platform.InAppLanguage
import com.tomilov.stylishsat.platform.Reminder
import com.tomilov.stylishsat.platform.usesTwentyFourHours
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Off by default. Android's permission is asked for only when the learner switches the reminder on. */
@Composable
internal fun ReminderSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    val minute = s.settings.reminderMinute
    var lastMinute by rememberSaveable { mutableIntStateOf(minute ?: Reminder.DEFAULT_MINUTE) }
    var allowed by remember { mutableStateOf(Reminder.allowed(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var twentyFourHours by remember { mutableStateOf(usesTwentyFourHours(context)) }
    // The learner can change both in the system settings and come back.
    LifecycleResumeEffect(context) {
        allowed = Reminder.allowed(context)
        twentyFourHours = usesTwentyFourHours(context)
        onPauseOrDispose {}
    }
    fun set(value: Int?) { vm.changeSettings { it.copy(reminderMinute = value) } }
    fun turnOnIfAllowed() {
        allowed = Reminder.allowed(context)
        refused = !allowed
        if (allowed) set(lastMinute)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { turnOnIfAllowed() }
    fun turnOn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else turnOnIfAllowed()
    }
    SettingsSection(l.label("Daily reminder", "Ежедневное напоминание"), modifier) {
        Row(Modifier.fillMaxWidth().toggleable(minute != null, role = Role.Switch) { if (it) turnOn() else set(null) }
            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(l.label("Remind me to practise", "Напоминать о практике"), style = StudyType.Strong, color = c.ink)
                SettingsHint(l.label("One silent notification a day, and none on a day when you have already answered a task. Android may show it a little later than the chosen time.",
                    "Одно беззвучное уведомление в день. Если в этот день уже есть ответ, напоминания не будет. Android может показать его немного позже выбранного времени."))
            }
            Switch(minute != null, null, colors = SwitchDefaults.colors(
                checkedThumbColor = c.onMarker, checkedTrackColor = c.marker, checkedBorderColor = c.marker,
                uncheckedThumbColor = c.inkSoft, uncheckedTrackColor = c.sunken, uncheckedBorderColor = c.inkFaint))
        }
        if (minute != null) Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(16.dp), c.raised) { choosing = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.Clock, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Text(l.label("Time", "Время"), Modifier.weight(1f), style = StudyType.Strong, color = c.ink)
            Text(timeOfDay(minute, twentyFourHours, l), style = StudyType.Mono, color = c.ink)
        }
        if (!allowed && (refused || minute != null)) {
            Text(l.label("Notifications are off in Android settings, so the reminder cannot appear.",
                "Уведомления отключены в настройках Android, поэтому напоминание не появится."),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StudyType.Small, color = c.bad)
            StudyButton(l.label("Open notification settings", "Открыть настройки уведомлений"), {
                runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            }, tone = Tone.Quiet, compact = true)
        }
    }
    if (choosing && minute != null) ReminderTimeDialog(l, minute, twentyFourHours, { choosing = false }) {
        lastMinute = it
        set(it)
        choosing = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimeDialog(l: Language, minute: Int, twentyFourHours: Boolean, dismiss: () -> Unit, choose: (Int) -> Unit) {
    val c = Study.colors
    val time = rememberTimePickerState(minute / 60, minute % 60, twentyFourHours)
    val roomy = studyWindow.height > TimePickerDialogDefaults.MinHeightForTimePicker
    var typing by rememberSaveable { mutableStateOf(false) }
    TimePickerDialog(onDismissRequest = dismiss, containerColor = c.paper,
        title = { Text(l.label("Reminder time", "Время напоминания"), Modifier.padding(bottom = 16.dp), style = StudyType.Title, color = c.ink) },
        modeToggleButton = if (roomy) ({
            InAppLanguage(l) {
                TimePickerDialogDefaults.DisplayModeToggle({ typing = !typing }, if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker)
            }
        }) else null,
        dismissButton = { TextButton(onClick = dismiss) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.inkSoft) } },
        confirmButton = { TextButton(onClick = { choose(time.hour * 60 + time.minute) }) { Text("OK", style = StudyType.Button, color = c.ink) } },
    ) {
        InAppLanguage(l) { if (typing || !roomy) TimeInput(time) else TimePicker(time) }
    }
}

internal fun timeOfDay(minute: Int, twentyFourHours: Boolean, l: Language): String =
    LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern(if (twentyFourHours) "HH:mm" else "h:mm a", l.locale()))
