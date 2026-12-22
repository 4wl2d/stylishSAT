package com.tomilov.stylishsat.platform

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.annotation.DrawableRes
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import com.tomilov.stylishsat.MainActivity
import com.tomilov.stylishsat.R
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.screens.label

/** Launcher shortcuts in the order they are shown. The names are saved by launchers with pinned copies, so keep them. */
enum class StudyShortcut(val en: String, val ru: String, @DrawableRes val icon: Int) {
    CONTINUE("Continue", "Продолжить", R.drawable.ic_shortcut_continue),
    SHORT_PRACTICE("Short practice", "Короткая практика", R.drawable.ic_shortcut_practice),
    NOTEBOOK("Mistake notebook", "Тетрадь ошибок", R.drawable.ic_shortcut_notebook);

    companion object {
        const val EXTRA = "com.tomilov.stylishsat.SHORTCUT"
        fun named(value: String?) = entries.firstOrNull { it.name == value }

        /** Nothing before the first run is finished, and Continue only while there is something to return to. */
        fun offered(started: Boolean, open: Boolean) = if (started) entries.filter { it != CONTINUE || open } else emptyList()
    }
}

/** The same intent as the launcher icon, so it returns to the open app instead of adding a second copy of it. */
internal fun launchIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Clears pages of other apps opened from here, such as a file picker, so the running copy of the app receives it. */
internal fun shortcutIntent(context: Context, shortcut: StudyShortcut): Intent = launchIntent(context)
    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(StudyShortcut.EXTRA, shortcut.name)

@WorkerThread
internal fun publishShortcuts(context: Context, l: Language, shortcuts: List<StudyShortcut>) {
    context.getSystemService(ShortcutManager::class.java)?.dynamicShortcuts = shortcuts.mapIndexed { rank, shortcut ->
        ShortcutInfo.Builder(context, shortcut.name).setShortLabel(l.label(shortcut.en, shortcut.ru))
            .setIcon(Icon.createWithResource(context, shortcut.icon)).setRank(rank)
            .setIntent(shortcutIntent(context, shortcut)).build()
    }
}

/** Holds a tapped shortcut until the app has loaded. As a view model it outlives a rotation, and it is handed over once. */
class ShortcutInbox : ViewModel() {
    var pending by mutableStateOf<StudyShortcut?>(null)
        private set

    /** Any app can start the launcher activity, so everything except the known names is ignored. */
    fun receive(intent: Intent?) {
        // Reopening from Recents repeats the old intent. The learner did not tap the shortcut again.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        // Extras that cannot be read here must not stop the app from opening.
        pending = StudyShortcut.named(runCatching { intent.getStringExtra(StudyShortcut.EXTRA) }.getOrNull()) ?: return
    }

    fun take(): StudyShortcut? = pending.also { pending = null }
}

/** Hands a waiting shortcut to [open] once the app is [ready]. */
@Composable
internal fun OpenShortcut(inbox: ShortcutInbox, ready: Boolean, open: (StudyShortcut) -> Unit) {
    val waiting = inbox.pending
    val context = LocalContext.current
    if (ready && waiting != null) LaunchedEffect(waiting) {
        inbox.take()?.let {
            context.getSystemService(ShortcutManager::class.java)?.reportShortcutUsed(it.name)
            open(it)
        }
    }
}
