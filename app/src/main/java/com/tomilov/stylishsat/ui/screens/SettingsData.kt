package com.tomilov.stylishsat.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomilov.stylishsat.BackupStatus
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.data.BackupException
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.LocalDate

private const val MIN_PASSPHRASE = 10

/** Encrypted export and restore. No account or cloud: the learner decides where the file goes. */
@Composable
internal fun DataSection(s: StudyUiState, vm: StudyViewModel) {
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
    SettingsSection(l.label("Your data", "Ваши данные")) {
        Text(l.label("Everything stays on this device, and uninstalling the app deletes it. Export an encrypted file to keep your own copy: no account and no cloud.",
            "Всё хранится только на устройстве, и удаление приложения стирает данные. Экспортируйте зашифрованный файл, чтобы сохранить свою копию: без аккаунта и облака."),
            style = StudyType.Small, color = c.ink)
        SettingsHint(l.label("Includes answers, drafts, revisions, plans, notes, sittings and recordings across all three modes. Downloaded models and app settings are not included.",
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
