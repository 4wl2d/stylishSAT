package com.tomilov.stylishsat.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.screens.label
import kotlinx.coroutines.delay

/** Copies [text] as it is shown. The button itself confirms, so no extra message covers the page. */
@Composable
fun CopyButton(text: String, l: Language, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var copiedValue by remember(text) { mutableStateOf(false) }
    if (copiedValue) LaunchedEffect(text) { delay(2_500); copiedValue = false }
    StudyButton(if (copiedValue) l.label("Copied", "Скопировано") else l.label("Copy", "Копировать"), {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("StylishSAT", text))
        copiedValue = true
    }, modifier.semantics { if (copiedValue) liveRegion = LiveRegionMode.Polite }, tone = Tone.Quiet, compact = true,
        glyph = if (copiedValue) Glyph.Check else Glyph.Sheet)
}
