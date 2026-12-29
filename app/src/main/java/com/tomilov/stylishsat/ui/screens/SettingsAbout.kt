package com.tomilov.stylishsat.ui.screens

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import com.tomilov.stylishsat.BuildConfig
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import com.tomilov.stylishsat.update.REPOSITORY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The app's own licence first, then its libraries with the texts they use, then speech recognition and the lessons. */
internal val licenceFiles = listOf("StylishSAT-MIT", "components", "Apache-2.0", "protobuf-LICENSE", "whisper-LICENSE", "content-notices").map { "licenses/$it.txt" }

internal const val LATEST_RELEASE = "$REPOSITORY/releases/latest"
internal const val CHANGELOG = "$REPOSITORY/blob/main/CHANGELOG.md"
internal const val NEW_ISSUE = "$REPOSITORY/issues/new/choose"

internal fun openLink(context: Context, url: String): Boolean = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }.isSuccess

internal fun linkFailure(l: Language) = l.label("The link could not be opened. Check your browser and connection.", "Ссылка не открылась. Проверьте браузер и подключение.")

private fun buildName(version: String, code: Long, fdroid: Boolean) = "StylishSAT $version ($code)" + if (fdroid) ", F-Droid" else ""

/** What a problem report needs to name the build. Nothing here comes from the learner's records or identifies the device. */
internal fun appDetails(version: String, code: Long, examPack: Int?, roamPack: Int?, android: String, api: Int, width: Int, height: Int, fdroid: Boolean = false): String = listOf(
    buildName(version, code, fdroid),
    "Content: " + listOfNotNull(examPack?.let { "exams v$it" }, roamPack?.let { "Free Roam v$it" }).joinToString(", ").ifEmpty { "none" },
    "Android $android (API $api)",
    "Window: $width × $height dp, " + (if (width < 600) "compact" else if (width < 840) "medium" else "expanded"),
).joinToString("\n")

@Composable
internal fun AboutSection(s: StudyUiState, vm: StudyViewModel, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    val window = studyWindow
    var showLicences by remember { mutableStateOf(false) }
    var linkFailed by remember { mutableStateOf(false) }
    val app = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull() }
    val version = app?.versionName.orEmpty()
    val code = app?.let(PackageInfoCompat::getLongVersionCode) ?: 0
    val fdroid = BuildConfig.EDITION == "fdroid"
    fun open(url: String) { linkFailed = !openLink(context, url) }
    SettingsSection(l.label("About", "О приложении"), modifier) {
        Text(l.label("Private by default. Answers, drafts, recordings and feedback stay on this device and are excluded from system backup. Text leaves only when you copy or share it, or export an encrypted file.",
            "Данные остаются на устройстве. Ответы, черновики, записи и отзывы исключены из системной резервной копии. Текст передаётся только когда вы копируете его, делитесь им или экспортируете зашифрованный файл."),
            style = StudyType.Small, color = c.ink)
        Text(l.label("Lessons and tasks are original AI-authored drafts, machine-validated. Expert editorial review and student testing are pending. Accuracy here is a training estimate, not an official SAT score or IELTS band. AI and external feedback never change keys, grades or mastery.",
            "Уроки и задания — оригинальные ИИ-черновики с машинной проверкой. Экспертная редактура и испытания с учениками ожидаются. Точность здесь — учебная оценка, не официальный SAT score или IELTS band. ИИ и внешние отзывы не меняют ключи, оценки и уровень навыков."),
            style = StudyType.Small, color = c.inkSoft)
        SettingsHint(l.label("SAT is a trademark of the College Board. IELTS is owned by the British Council, IDP IELTS and Cambridge University Press & Assessment. None of them is affiliated with this app or endorses it.",
            "SAT: товарный знак College Board. IELTS принадлежит British Council, IDP IELTS и Cambridge University Press & Assessment. Никто из них не связан с этим приложением и не одобрял его."))
        Column {
            AboutRow(l.label("Latest version ↗", "Последняя версия ↗")) { open(LATEST_RELEASE) }
            AboutRow(l.label("What's new ↗", "Что нового ↗")) { open(CHANGELOG) }
            AboutRow(l.label("Report a problem ↗", "Сообщить о проблеме ↗")) { open(NEW_ISSUE) }
            AboutRow(l.label("Licenses & content provenance", "Лицензии и происхождение материалов")) { showLicences = true }
            if (s.exam.isExam) {
                AboutRow("SAT: College Board ↗") { open("https://satsuite.collegeboard.org/sat/whats-on-the-test/structure") }
                AboutRow("IELTS Academic ↗") { open("https://ielts.org/take-a-test/test-types/ielts-academic-test") }
            }
            Hairline()
        }
        if (linkFailed) Text(linkFailure(l), style = StudyType.Small, color = c.bad)
        SettingsHint(l.label("These links open in your browser. The app looks for updates itself only if you allow it under App updates.",
            "Ссылки открываются в браузере. Само приложение ищет обновления, только если вы разрешили это в разделе «Обновления приложения»."))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).tapSurface(RoundedCornerShape(12.dp), c.paper, onClickLabel = l.label("Copy app details", "Скопировать сведения о приложении")) {
            val details = appDetails(version, code, s.history.packFor(Exam.SAT)?.version, s.history.packFor(Exam.FREE_ROAM)?.version,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT, window.width.value.toInt(), window.height.value.toInt(), fdroid)
            if (copyText(context, "StylishSAT", details)) vm.notify("App details copied", "Сведения о приложении скопированы")
        }, verticalAlignment = Alignment.CenterVertically) {
            Text(buildName(version, code, fdroid), Modifier.weight(1f), style = StudyType.Small, color = c.inkSoft)
            Text(l.label("Copy details", "Скопировать"), style = StudyType.Button.copy(fontSize = 14.sp), color = c.inkSoft)
        }
    }
    if (showLicences) LicencesDialog(l, context) { showLicences = false }
}

@Composable
private fun AboutRow(title: String, action: () -> Unit) {
    val c = Study.colors
    Hairline()
    Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(12.dp), c.paper, onClick = action).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = StudyType.Body, color = c.ink)
        GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
    }
}

@Composable
private fun LicencesDialog(l: Language, context: Context, close: () -> Unit) {
    val c = Study.colors
    val text by produceState("") {
        value = withContext(Dispatchers.IO) { licenceFiles.joinToString("\n\n\n") { path -> context.assets.open(path).bufferedReader().use { it.readText().trim() } } }
    }
    AlertDialog(onDismissRequest = close, containerColor = c.paper,
        title = { Text(l.label("Licenses", "Лицензии"), style = StudyType.Title, color = c.ink) },
        text = { Text(text, Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), style = StudyType.Mono.copy(fontSize = 12.sp, lineHeight = 17.sp), color = c.ink) },
        confirmButton = { TextButton(onClick = close) { Text(l.label("Close", "Закрыть"), style = StudyType.Button, color = c.ink) } })
}
