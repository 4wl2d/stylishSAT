package com.tomilov.stylishsat.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.data.TextSize
import com.tomilov.stylishsat.data.ThemeChoice
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import com.tomilov.stylishsat.ui.theme.rememberSystemAnimationsOff

@Composable
fun SettingsScreen(s: StudyUiState, vm: StudyViewModel, back: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val scroll = rememberScrollState()
    val reduced = LocalReducedMotion.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), back)
            Spacer(Modifier.width(4.dp))
            Text(l.label("Settings", "Настройки"), style = StudyType.Title, color = c.ink)
        }
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll).navigationBarsPadding()
            .padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(34.dp)) {
            UpdateBanner(s, vm, Modifier.rise(0))
            if (s.exam.isExam) ProfileSection(s, vm, Modifier.rise(0))
            else SettingsSection(l.label("Free Roam: minutes a day", "Free Roam: минут в день"), Modifier.rise(0)) {
                Segmented(listOf(5, 10, 15, 20).map { it to "$it" }, s.profile.dailyMinutes, { value ->
                    vm.saveProfile(s.profile.copy(dailyMinutes = value))
                }, Modifier.fillMaxWidth(), fill = true)
                SettingsHint(l.label("Your daily goal includes time spent on saved answers.",
                    "К цели засчитывается время работы над сохранёнными ответами."))
            }
            SettingsSection(l.label("Language", "Язык"), Modifier.rise(1)) {
                Segmented(Language.entries.map { it to if (it == Language.RU) "Русский" else "English" }, l, vm::selectLanguage, Modifier.fillMaxWidth(), fill = true)
                SettingsHint(l.label("Menus and explanations follow this choice. Tasks stay in English.", "Язык меняется для меню и объяснений. Задания остаются на английском."))
            }
            ReminderSection(s, vm, Modifier.rise(2))
            AppearanceSection(s, vm, Modifier.rise(2))
            ModelsSection(s, vm, Modifier.rise(3))
            ContentSection(s, vm, Modifier.rise(4))
            RecordingsSection(s, vm)
            DataSection(s, vm)
            UpdatesSection(s, vm, showBanner = { if (reduced) scroll.scrollTo(0) else scroll.animateScrollTo(0) })
            AboutSection(s, vm, Modifier.rise(5))
        }
    }
}

@Composable
internal fun SettingsSection(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(title)
        content()
    }
}

@Composable
internal fun SettingsHint(text: String) { Text(text, style = StudyType.Small, color = Study.colors.inkSoft) }

/** Calmer motion keeps touch feedback but drops slides, bursts, shakes and staggered entrances. */
@Composable
private fun AppearanceSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val systemOff = rememberSystemAnimationsOff()
    SettingsSection(l.label("Appearance", "Оформление"), modifier) {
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
                SettingsHint(if (systemOff) l.label("Android animations are off, so the app stays still.", "Анимации Android отключены, поэтому приложение не анимируется.")
                    else l.label("Fades instead of slides. No confetti, shakes or staggered entrances.", "Плавная смена вместо сдвигов. Без конфетти, встряхиваний и поочерёдного появления."))
            }
            Switch(s.settings.reduceMotion || systemOff, null, enabled = !systemOff, colors = SwitchDefaults.colors(
                checkedThumbColor = c.onMarker, checkedTrackColor = c.marker, checkedBorderColor = c.marker,
                uncheckedThumbColor = c.inkSoft, uncheckedTrackColor = c.sunken, uncheckedBorderColor = c.inkFaint))
        }
    }
}

@Composable
private fun ContentSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val pack = s.pack ?: return
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importContent) }
    SettingsSection(l.label("Content", "Материалы"), modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${pack.title.text(l)}, v${pack.version}", style = StudyType.Strong, color = c.ink)
                SettingsHint(l.plural(pack.exercises.size, "task", "tasks", "задание", "задания", "заданий") + ", " +
                    l.plural(pack.lessons.size, "lesson", "lessons", "урок", "урока", "уроков"))
            }
            if (s.exam.isExam) StudyButton(l.label("Import", "Импорт"), { importLauncher.launch(arrayOf("application/json", "text/plain")) }, tone = Tone.Quiet, compact = true)
        }
        if (!s.exam.isExam) SettingsHint(l.label("Includes offline voice notes, examples and self-checks.",
            "Включает офлайн-аудио, примеры и вопросы для самопроверки."))
        else SettingsHint(l.label("Imports are validated. Your answers and the exact task versions you answered are kept.", "Импорт проверяется. Ваши ответы и точные версии заданий сохраняются."))
    }
}
