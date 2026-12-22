package com.tomilov.stylishsat

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteFullException
import com.tomilov.stylishsat.data.ExportStage
import com.tomilov.stylishsat.data.ImportException
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.domain.answers
import com.tomilov.stylishsat.domain.form
import com.tomilov.stylishsat.domain.plural
import com.tomilov.stylishsat.ui.screens.label
import java.io.FileNotFoundException

/** Why this device could not read or write study data. [detail] is the raw message, shown at most as a second, technical line. */
class StorageTrouble(val kind: Kind, val detail: String) {
    enum class Kind { FULL, DAMAGED, OTHER }

    fun opening(l: Language) = when (kind) {
        Kind.FULL -> l.label("The storage on this device is full, so your study data can't be opened. Free some space and try again.",
            "На устройстве закончилось место, поэтому учебные данные не открываются. Освободите место и попробуйте снова.")
        Kind.DAMAGED -> l.label("The study database was damaged and could not be opened. A copy was kept on this device. Start the app again, then restore your latest backup.",
            "База данных повреждена и не открылась. Копия сохранена на устройстве. Запустите приложение снова и восстановите последнюю резервную копию.")
        Kind.OTHER -> l.label("Your study data could not be opened. Nothing was deleted.", "Не удалось открыть учебные данные. Ничего не удалено.")
    }

    fun saving(l: Language) = when (kind) {
        Kind.FULL -> l.label("The storage on this device is full. Free some space and keep the app open: it saves your work as soon as it can.",
            "На устройстве закончилось место. Освободите его и не закрывайте приложение: работа сохранится, как только это станет возможно.")
        Kind.DAMAGED -> l.label("The study database was damaged. A copy was kept on this device. New answers can't be saved until you close the app completely and open it again.",
            "База данных повреждена. Копия сохранена на устройстве. Чтобы новые ответы снова сохранялись, полностью закройте приложение и откройте его заново.")
        Kind.OTHER -> l.label("Could not save on this device. Keep the app open: it tries again by itself.",
            "Не удалось сохранить данные на устройстве. Не закрывайте приложение: сохранение повторяется само.")
    }

    companion object {
        /** After damage the connection stays closed until the next start, so [damaged] explains a refusal that names no reason. */
        fun of(error: Throwable, damaged: Boolean = false): StorageTrouble {
            val causes = generateSequence(error) { it.cause }.take(8).toList()
            val kind = when {
                causes.any { it is SQLiteDatabaseCorruptException } || damaged && causes.any { it is IllegalStateException } -> Kind.DAMAGED
                causes.any { it is SQLiteFullException || it.message.orEmpty().let { text -> "ENOSPC" in text || "No space left" in text || "disk is full" in text } } -> Kind.FULL
                else -> Kind.OTHER
            }
            return StorageTrouble(kind, error.message.orEmpty())
        }
    }
}

fun Language.technical(detail: String) = if (detail.isBlank()) "" else "\n\n" + label("Technical detail: ", "Технические сведения: ") + detail.take(300)

fun ImportException.Reason.text(l: Language): String = when (this) {
    ImportException.Reason.NOT_A_PACKAGE -> l.label("This file is not a StylishSAT content package.", "Этот файл не является пакетом материалов StylishSAT.")
    ImportException.Reason.NEWER_FORMAT -> l.label("This package needs a newer version of the app. Update the app and import it again.",
        "Для этого пакета нужна более новая версия приложения. Обновите приложение и повторите импорт.")
    ImportException.Reason.INVALID_CONTENT -> l.label("The package did not pass the checks, so it was not installed.", "Пакет не прошёл проверку и не установлен.")
    ImportException.Reason.WRONG_PACKAGE -> l.label("This is a different package. Only a newer version of the installed one can be imported.",
        "Это другой пакет. Импортировать можно только более новую версию установленного.")
    ImportException.Reason.NOT_NEWER -> l.label("This version, or a newer one, is already installed.", "Эта или более новая версия уже установлена.")
    ImportException.Reason.CHANGED_ITEM -> l.label("The package changes tasks that were already published. It was not installed, so your past answers stay exact.",
        "В пакете изменены уже опубликованные задания. Он не установлен, чтобы прошлые ответы остались точными.")
    ImportException.Reason.MISSING_MEDIA -> l.label("The package refers to audio that is not in the app, so it was not installed.",
        "Пакет ссылается на аудио, которого нет в приложении, поэтому он не установлен.")
    ImportException.Reason.TOO_LARGE -> l.label("The file is larger than 16 MB.", "Файл больше 16 МБ.")
}

fun importProblem(error: Exception, l: Language): String = when {
    error is ImportException -> error.reason.text(l) + if (error.reason == ImportException.Reason.INVALID_CONTENT) l.technical(error.message.orEmpty()) else ""
    error is FileNotFoundException || error is SecurityException -> BackupProblem.CANNOT_OPEN.text(l)
    StorageTrouble.of(error).kind == StorageTrouble.Kind.FULL -> BackupProblem.STORAGE_FULL.text(l)
    else -> l.label("The package could not be installed. Nothing has changed.", "Не удалось установить пакет. Ничего не изменилось.") + l.technical(error.message.orEmpty())
}

fun settingNotSaved(l: Language) = l.label("This setting could not be saved. It lasts until you close the app.",
    "Не удалось сохранить настройку. Она действует, пока приложение открыто.")

/** Null when there is nothing to say. */
fun BackupStatus.text(l: Language): String? = when (this) {
    BackupStatus.Idle -> null
    is BackupStatus.Working -> if (!export) l.label("Checking the file and restoring…", "Проверка файла и восстановление…") else when (stage) {
        ExportStage.ENCRYPT -> l.label("Encrypting, $percent%", "Шифрование, $percent%")
        ExportStage.CHECK -> l.label("Checking the archive, $percent%", "Проверка архива, $percent%")
        ExportStage.SAVE -> l.label("Saving, $percent%", "Сохранение, $percent%")
    }
    is BackupStatus.Exported -> l.label("Saved ${l.answers(answers)} and ${l.recordings(recordings)}.", "Сохранено: ${l.answers(answers)}, ${l.recordings(recordings)}.") +
        (if (checked) l.label(" The file was checked after saving.", " Файл проверен после сохранения.") else "") +
        (if (unreadable > 0) " " + l.label("It also holds ${l.items(unreadable)} the app could not read.", "В нём также ${l.items(unreadable)}, ${l.which(unreadable)} приложение не смогло прочитать.") else "") +
        l.label(" Keep the file and passphrase safe: without the passphrase nobody, including you, can open it.", " Храните файл и пароль: без пароля файл не откроет никто, включая вас.")
    is BackupStatus.Cancelled -> l.label("Export cancelled.", "Экспорт отменён.") + unfinishedFile(l, fileTouched)
    is BackupStatus.Restored -> buildList {
        add(l.label("Added from the backup: ${added + replacedFresh}.", "Добавлено из копии: ${added + replacedFresh}."))
        if (updated > 0) add(l.label("Updated from the backup: $updated.", "Обновлено из копии: $updated."))
        if (keptLocal > 0) add(l.label("Kept as they were on this device: $keptLocal.", "Оставлено как на устройстве: $keptLocal."))
        if (unreadable > 0) add(l.label("The backup also holds ${l.items(unreadable)} that can't be read. A copy was kept on this device.",
            "В копии есть ${l.items(unreadable)}, ${l.which(unreadable)} не удалось прочитать. Их содержимое сохранено на устройстве."))
        if (reopen) add(l.label("Close the app and open it again to see them.", "Закройте приложение и откройте его снова, чтобы увидеть данные."))
    }.joinToString(" ")
    is BackupStatus.NeedsPackage -> if (appVersion.isBlank()) l.label(
        "This backup uses exam package v$version. Update this app and restore again. If you imported that package yourself, import it here first. Nothing has changed.",
        "Для этой копии нужен пакет заданий v$version. Обновите приложение и повторите восстановление. Если вы импортировали пакет сами, сначала импортируйте его здесь. Данные не изменились.")
    else l.label(
        "This backup was made in StylishSAT $appVersion with exam package v$version. Update this app and restore again. If you imported that package yourself, import it here first. Nothing has changed.",
        "Копия создана в StylishSAT $appVersion с пакетом заданий v$version. Обновите приложение и повторите восстановление. Если вы импортировали пакет сами, сначала импортируйте его здесь. Данные не изменились.")
    is BackupStatus.Failed -> problem.text(l) + unfinishedFile(l, fileTouched)
}

private fun unfinishedFile(l: Language, touched: Boolean) =
    if (touched) l.label(" The file you chose may be incomplete.", " Выбранный файл может быть неполным.") else ""

fun BackupProblem.text(l: Language): String = when (this) {
    BackupProblem.WRONG_PASSPHRASE -> l.label("Wrong passphrase, or the file is damaged. Nothing was restored.", "Неверный пароль или файл повреждён. Ничего не восстановлено.")
    BackupProblem.TRUNCATED -> l.label("The file is incomplete. Nothing was restored.", "Файл неполный. Ничего не восстановлено.")
    BackupProblem.NOT_A_BACKUP -> l.label("This is not a StylishSAT backup file.", "Это не файл резервной копии StylishSAT.")
    BackupProblem.UNEXPECTED_DATA -> l.label("This file was made by a newer app version or contains unexpected data. Nothing was restored.",
        "Файл создан более новой версией приложения или содержит неожиданные данные. Ничего не восстановлено.")
    BackupProblem.CANNOT_OPEN -> l.label("The file could not be opened. Choose it again.", "Не удалось открыть файл. Выберите его ещё раз.")
    BackupProblem.NO_FILE_APP -> l.label("This device has no app for choosing files.", "На устройстве нет приложения для выбора файлов.")
    BackupProblem.PASSPHRASE_LOST -> l.label("The passphrase was cleared while the file was being chosen. Start the export again.",
        "Пароль сброшен, пока вы выбирали файл. Начните экспорт снова.")
    BackupProblem.STORAGE_FULL -> l.label("There is not enough free space. Free some and try again. Your data has not changed.",
        "Недостаточно свободного места. Освободите его и попробуйте снова. Ваши данные не изменились.")
    BackupProblem.EXPORT_STOPPED -> l.label("The export did not finish. Your data has not changed.", "Экспорт не завершён. Ваши данные не изменились.")
    BackupProblem.RESTORE_STOPPED -> l.label("The restore did not finish. Nothing was restored.", "Восстановление не завершено. Ничего не восстановлено.")
}

fun Language.recordings(count: Int) = plural(count, "recording", "recordings", "запись", "записи", "записей")
private fun Language.which(count: Int) = form(count, "that", "that", "который", "которые", "которые")
fun Language.items(count: Int) = plural(count, "item", "items", "элемент", "элемента", "элементов")

/** Rows that stay in the database although this version cannot show them. */
fun unreadableText(count: Int, l: Language) = l.label(
    "${l.items(count)} could not be read. ${if (count == 1) "It is" else "They are"} kept on this device.",
    "Не удалось прочитать ${l.items(count)}. ${l.form(count, "", "", "Он сохранён", "Они сохранены", "Они сохранены")} на устройстве.")
