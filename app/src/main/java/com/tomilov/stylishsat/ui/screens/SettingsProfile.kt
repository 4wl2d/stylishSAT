package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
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
    SettingsSection(l.label("${if (s.exam == Exam.IELTS) "IELTS" else "SAT"} profile", "Профиль ${if (s.exam == Exam.IELTS) "IELTS" else "SAT"}"), modifier) {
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
