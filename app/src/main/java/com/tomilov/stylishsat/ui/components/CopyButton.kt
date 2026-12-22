package com.tomilov.stylishsat.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.screens.label
import kotlinx.coroutines.delay

/** Copies [text] exactly as shown. The button itself confirms, so nothing covers the page. */
@Composable
fun CopyButton(text: String, l: Language, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var copied by remember(text) { mutableStateOf(false) }
    if (copied) LaunchedEffect(text) { delay(2_500); copied = false }
    StudyButton(if (copied) l.label("Copied", "Скопировано") else l.label("Copy", "Копировать"), {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("StylishSAT", text))
        copied = true
    }, modifier.semantics { liveRegion = LiveRegionMode.Polite }, tone = Tone.Quiet, compact = true, glyph = if (copied) Glyph.Check else Glyph.Copy)
}
