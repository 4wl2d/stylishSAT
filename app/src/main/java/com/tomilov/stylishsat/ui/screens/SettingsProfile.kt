package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** Taps apply at once, like every other setting. Typed text is saved when its field is left, whichever way that happens. */
@Composable
internal fun ProfileSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val exam = s.exam
    val profile = s.profile
    var picking by rememberSaveable { mutableStateOf(false) }
    var saved by remember(exam) { mutableStateOf(false) }
    /** Changes start from the newest profile, so one field never carries an old value of another. */
    fun save(change: (ExamProfile) -> ExamProfile) {
        val current = vm.state.value.profiles.getValue(exam)
        val next = change(current)
        if (next != current) { vm.saveProfile(next); saved = true }
    }
    SettingsSection(l.label("${if (exam == Exam.IELTS) "IELTS" else "SAT"} profile", "Профиль ${if (exam == Exam.IELTS) "IELTS" else "SAT"}"), modifier) {
        Text(l.label("Minutes a day", "Минут в день"), style = StudyType.Strong, color = c.ink)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(15, 30, 45, 60, 75, 90, 105, 120) + profile.dailyMinutes).distinct().sorted().forEach { value ->
                val on = value == profile.dailyMinutes
                Box(Modifier.heightIn(min = 48.dp).tapSurface(RoundedCornerShape(50), if (on) c.ink else c.sunken, role = Role.RadioButton) { save { it.copy(dailyMinutes = value) } }
                    .semantics { selected = on }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Text("$value", style = StudyType.Mono.copy(fontSize = 15.sp), color = if (on) c.paper else c.ink)
                }
            }
        }
        Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(16.dp), c.raised) { picking = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.Calendar, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(l.label("Exam date", "Дата экзамена"), style = StudyType.Strong, color = c.ink)
                Text(profile.examDateEpochDay?.let { fullDate(it, l) } ?: l.label("Not set", "Не указана"), style = StudyType.Small, color = c.inkSoft)
            }
            if (profile.examDateEpochDay != null) Box(Modifier.heightIn(min = 48.dp).tapSurface(RoundedCornerShape(50), c.raised) { save { it.copy(examDateEpochDay = null) } }
                .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(l.label("Clear", "Сбросить"), style = StudyType.Button.copy(fontSize = 14.sp), color = c.inkSoft)
            }
        }
        ProfileText(l.label("Goal", "Цель"), exam, profile.target) { text -> save { it.copy(target = text) } }
        ProfileText(l.label("Known result (optional)", "Известный результат (необязательно)"), exam, profile.knownResult) { text -> save { it.copy(knownResult = text) } }
        if (saved) Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.Check, Modifier.popIn(from = 0.2f), tint = c.good, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Meta(l.label("Saved on this device", "Сохранено на устройстве"), color = c.good)
        }
    }
    if (picking) ExamDateDialog(l, profile.examDateEpochDay, s.today, dismiss = { picking = false }) { day ->
        save { it.copy(examDateEpochDay = day) }
        picking = false
    }
}

@Composable
private fun ProfileText(title: String, exam: Exam, stored: String, save: (String) -> Unit) {
    var text by rememberSaveable(exam, stored) { mutableStateOf(stored) }
    val leave by rememberUpdatedState { save(text.trim()) }
    val focus = LocalFocusManager.current
    // Back closes the page without taking focus from the field first, and the system can stop the app at any time after that.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { leave() }
    DisposableEffect(exam) { onDispose { leave() } }
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().onFocusChanged { now ->
        if (focused && !now.isFocused) leave()
        focused = now.isFocused
    }, label = { Text(title) }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = studyFieldColors(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
}
