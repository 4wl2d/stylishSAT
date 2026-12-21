package com.tomilov.stylishsat.ui.screens

import android.content.Intent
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
import androidx.core.net.toUri
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.ai.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

@Composable
internal fun AboutSection(s: StudyUiState, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val context = LocalContext.current
    var licensesValue by remember { mutableStateOf<String?>(null) }
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
    SettingsSection(l.label("About", "О приложении"), modifier) {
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
