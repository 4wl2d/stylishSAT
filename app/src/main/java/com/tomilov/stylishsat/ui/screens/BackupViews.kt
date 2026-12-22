package com.tomilov.stylishsat.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomilov.stylishsat.BackupPrompt
import com.tomilov.stylishsat.BackupStatus
import com.tomilov.stylishsat.StorageTrouble
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.text
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.LocalDate

private const val MIN_PASSPHRASE = 10

/**
 * The questions of an export or a restore, asked once for the whole app: any page can start one through [StudyViewModel.backups],
 * and a rotation or a change of page while the system picker is open does not lose the answer.
 */
@Composable
internal fun BackupHost(s: StudyUiState, vm: StudyViewModel) {
    val backups = vm.backups
    val prompt by backups.prompt.collectAsStateWithLifecycle()
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), backups::documentPicked)
    val openFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), backups::backupPicked)
    fun pick(launch: () -> Unit) { try { launch() } catch (_: ActivityNotFoundException) { backups.noFileApp() } }
    if (s.databaseLost) DatabaseLostDialog(s.language, vm)
    when (val asked = prompt) {
        null -> {}
        BackupPrompt.NewPassphrase -> PassphraseDialog(s.language, exporting = true, backups::closePrompt) { passphrase ->
            backups.holdPassphrase(passphrase)
            pick { saveTo.launch("stylishsat-backup-${LocalDate.now()}.stylishsat") }
        }
        BackupPrompt.PickBackup -> LaunchedEffect(Unit) { backups.closePrompt(); pick { openFrom.launch(arrayOf("*/*")) } }
        is BackupPrompt.Passphrase -> PassphraseDialog(s.language, exporting = false, backups::closePrompt) { backups.restoreBackup(asked.file, it) }
    }
}

/** What still keeps the passphrase from being used; null when it is ready. [repeated] is null when it is typed only once. */
internal fun passphraseProblem(passphrase: CharSequence, repeated: CharSequence?, l: Language): String? {
    val missing = MIN_PASSPHRASE - passphrase.length
    return when {
        missing > 0 -> l.label("More characters needed: $missing", "Ещё символов: $missing")
        repeated == null || repeated.contentEquals(passphrase) -> null
        repeated.isEmpty() -> l.label("Repeat the passphrase", "Повторите пароль")
        else -> l.label("The passphrases do not match", "Пароли не совпадают")
    }
}

@Composable
private fun PassphraseDialog(l: Language, exporting: Boolean, dismiss: () -> Unit, use: (CharArray) -> Unit) {
    val c = Study.colors
    // Typed text lives only as long as the dialog. After that the passphrase is a char array that gets wiped.
    val passphrase = remember { TextFieldState() }
    val repeated = remember { TextFieldState() }
    var visible by remember { mutableStateOf(false) }
    val problem = passphraseProblem(passphrase.text, repeated.text.takeIf { exporting }, l)
    val submit = { if (problem == null) use(CharArray(passphrase.text.length) { passphrase.text[it] }) }
    @Composable
    fun Field(state: TextFieldState, title: String, last: Boolean) = OutlinedSecureTextField(state = state, modifier = Modifier.fillMaxWidth(),
        label = { Text(title) }, shape = RoundedCornerShape(16.dp), colors = studyFieldColors(),
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = if (last) ImeAction.Done else ImeAction.Next),
        onKeyboardAction = { default -> if (last) submit() else default() })
    AlertDialog(onDismissRequest = dismiss, containerColor = c.paper,
        title = { Text(if (exporting) l.label("Encrypt your data", "Зашифровать данные") else l.label("Open backup", "Открыть копию"), style = StudyType.Title, color = c.ink) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (exporting) l.label("Choose a passphrase of at least $MIN_PASSPHRASE characters. It is not stored anywhere and cannot be recovered.",
                    "Придумайте пароль не короче $MIN_PASSPHRASE символов. Он нигде не хранится и не может быть восстановлен.")
                    else l.label("Enter the passphrase used for this file. Newer work on this device is kept.", "Введите пароль этого файла. Более новые данные на устройстве сохранятся."),
                    style = StudyType.Small, color = c.inkSoft)
                Field(passphrase, l.label("Passphrase", "Пароль"), last = !exporting)
                if (exporting) Field(repeated, l.label("Repeat passphrase", "Повторите пароль"), last = true)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(problem.orEmpty(), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = StudyType.Small, color = c.ink)
                    TextButton(onClick = { visible = !visible }) {
                        Text(if (visible) l.label("Hide", "Скрыть") else l.label("Show", "Показать"), style = StudyType.Button, color = c.ink)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = problem == null) {
                Text(if (exporting) l.label("Choose where to save", "Выбрать место") else l.label("Restore", "Восстановить"), style = StudyType.Button,
                    color = if (problem == null) c.ink else c.inkFaint)
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.inkSoft) } })
}

/** Progress, result or reason of the last export or restore. Draws nothing when there is nothing to say. */
@Composable
internal fun BackupStatusLine(vm: StudyViewModel, l: Language, modifier: Modifier = Modifier) {
    val c = Study.colors
    val status by vm.backups.backup.collectAsStateWithLifecycle()
    val message = status.text(l) ?: return
    val working = status as? BackupStatus.Working
    if (working == null) {
        Text(message, modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StudyType.Small, color = if (status is BackupStatus.Failed) c.bad else c.ink)
        return
    }
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (working.export) CircularProgressIndicator({ working.percent / 100f }, Modifier.size(18.dp), color = c.ink, strokeWidth = 2.5.dp, trackColor = c.line)
        else CircularProgressIndicator(Modifier.size(18.dp), color = c.ink, strokeWidth = 2.5.dp)
        Text(message, Modifier.weight(1f), style = StudyType.Small, color = c.ink)
        if (working.export) TextButton(onClick = vm.backups::cancelExport) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.ink) }
    }
}

@Composable
internal fun backupRunning(vm: StudyViewModel): Boolean = vm.backups.backup.collectAsStateWithLifecycle().value is BackupStatus.Working

/** Shown once after SQLite had to give up on the database file. */
@Composable
private fun DatabaseLostDialog(l: Language, vm: StudyViewModel) {
    val c = Study.colors
    val status by vm.backups.backup.collectAsStateWithLifecycle()
    val restored = status is BackupStatus.Restored
    val running = status is BackupStatus.Working
    // Told only once, so a stray tap beside the dialog must not close it.
    AlertDialog(onDismissRequest = { if (!running) vm.databaseLossSeen() }, properties = DialogProperties(dismissOnClickOutside = false), containerColor = c.paper,
        title = { Text(l.label("Your study data was damaged", "Учебные данные повреждены"), style = StudyType.Title, color = c.ink) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(l.label("The study database could not be opened, so the app started a new one. A copy of the damaged files was kept on this device. Restore your latest backup to bring your work back.",
                    "База данных не открылась, поэтому приложение создало новую. Копия повреждённых файлов сохранена на устройстве. Чтобы вернуть свою работу, восстановите последнюю резервную копию."),
                    style = StudyType.Body, color = c.ink)
                BackupStatusLine(vm, l)
            }
        },
        confirmButton = {
            if (restored) TextButton(onClick = vm::databaseLossSeen) { Text(l.label("Done", "Готово"), style = StudyType.Button, color = c.ink) }
            else TextButton(onClick = vm.backups::askRestore, enabled = !running) { Text(l.label("Restore", "Восстановить"), style = StudyType.Button, color = if (running) c.inkFaint else c.ink) }
        },
        dismissButton = {
            if (!restored) TextButton(onClick = vm::databaseLossSeen, enabled = !running) { Text(l.label("Not now", "Не сейчас"), style = StudyType.Button, color = if (running) c.inkFaint else c.inkSoft) }
        })
}

/** The saved data could not be opened. Nothing here needs it decoded, so the learner can still take a copy of it away. */
@Composable
internal fun LoadFailedScreen(s: StudyUiState, vm: StudyViewModel) {
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    val running = backupRunning(vm)
    val trouble = s.loadTrouble ?: return
    val damaged = trouble.kind == StorageTrouble.Kind.DAMAGED
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.contentWidth(520.dp).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ScreenTitle(l.label("Your data did not open", "Данные не открылись"))
            Text(trouble.opening(l), style = StudyType.Body, color = c.ink)
            if (damaged) StudyButton(l.label("Start the app again", "Запустить заново"), { restart(context) }, Modifier.fillMaxWidth(), enabled = !running)
            else {
                StudyButton(l.label("Try again", "Попробовать снова"), vm::retryLoad, Modifier.fillMaxWidth(), enabled = !running)
                StudyButton(l.label("Export encrypted file", "Экспорт в зашифрованный файл"), vm.backups::askExport, Modifier.fillMaxWidth(), tone = Tone.Quiet, enabled = !running)
                StudyButton(l.label("Restore", "Восстановить"), vm.backups::askRestore, Modifier.fillMaxWidth(), tone = Tone.Quiet, enabled = !running)
                SettingsHint(l.label("The export holds everything saved so far, even if the app can't show it now.", "В экспорт попадёт всё сохранённое, даже если приложение сейчас не может это показать."))
            }
            BackupStatusLine(vm, l)
            if (trouble.detail.isNotBlank()) Disclosure(l.label("Details", "Подробнее"), null) {
                Text(trouble.detail, style = StudyType.Mono, color = c.inkSoft)
            }
        }
    }
}

/** A damaged database stays closed for the rest of the process, so only a new one can continue. */
private fun restart(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch))
    Runtime.getRuntime().exit(0)
}
