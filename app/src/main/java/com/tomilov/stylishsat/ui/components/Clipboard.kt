package com.tomilov.stylishsat.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * Copies [text] and returns true when the app has to confirm it: from Android 13 the system shows its own message. [sensitive]
 * keeps the learner's words out of that message.
 */
fun copyText(context: Context, label: String, text: String, sensitive: Boolean = false): Boolean {
    val clip = ClipData.newPlainText(label, text)
    val system = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    if (system && sensitive) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    return !system
}
