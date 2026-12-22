package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import com.tomilov.stylishsat.unreadableText

/** Encrypted export and restore. No account or cloud: the learner decides where the file goes. */
@Composable
internal fun DataSection(s: StudyUiState, vm: StudyViewModel) {
    val l = s.language
    val running = backupRunning(vm)
    SettingsSection(l.label("Your data", "Ваши данные")) {
        Text(l.label("Everything stays on this device, and uninstalling the app deletes it. Export an encrypted file to keep your own copy: no account and no cloud.",
            "Всё хранится только на устройстве, и удаление приложения стирает данные. Экспортируйте зашифрованный файл, чтобы сохранить свою копию: без аккаунта и облака."),
            style = StudyType.Small, color = Study.colors.ink)
        SettingsHint(l.label("Includes answers, drafts, revisions, plans, notes, sittings and recordings across all three modes. Downloaded models and app settings are not included.",
            "Включает ответы, черновики, версии, планы, заметки, пробные экзамены и записи всех трёх режимов. Скачанные модели и настройки приложения не включаются."))
        Text(lastExport(s.settings, s.attempts.size, l), style = StudyType.Small, color = Study.colors.ink)
        if (s.unreadable > 0) SettingsHint(unreadableText(s.unreadable, l) + l.label(" Exports include them.", " Экспорт включает и их."))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StudyButton(l.label("Export encrypted file", "Экспорт в зашифрованный файл"), { vm.backups.askExport() }, tone = Tone.Quiet, compact = true, enabled = !running)
            StudyButton(l.label("Restore", "Восстановить"), vm.backups::askRestore, tone = Tone.Quiet, compact = true, enabled = !running)
        }
        BackupStatusLine(vm, l)
    }
}

internal fun lastExport(settings: Settings, answers: Int, l: Language): String {
    val at = settings.lastExportAt ?: return l.label("No copy exported yet.", "Копий ещё нет.")
    val since = (answers - settings.lastExportAnswers).coerceAtLeast(0)
    return l.label("Last export: ${fullDate(epochDay(at), l)}. New answers since then: $since.",
        "Последний экспорт: ${fullDate(epochDay(at), l)}. Новых ответов с тех пор: $since.")
}
