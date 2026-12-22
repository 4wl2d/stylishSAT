// The app ships as one APK that always holds both languages, so nothing has to be downloaded after a change.
@file:SuppressLint("AppBundleLocaleChanges")

package com.tomilov.stylishsat.platform

import android.annotation.SuppressLint
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.text.format.DateFormat
import android.view.ContextThemeWrapper
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.screens.locale
import java.util.Locale

/** Russian when it is asked for first, otherwise English: the rule a first launch uses. An empty list asks for nothing. */
internal fun languageOf(locales: List<Locale>): Language? =
    locales.firstOrNull()?.let { if (it.language == "ru") Language.RU else Language.EN }

/** The language both sides should have. [tell] means Android's setting still has to be changed to it. */
internal data class LanguageStep(val language: Language, val tell: Boolean)

/**
 * The side that changed last decides. [here] is the app's own choice, [agreed] the language both had when they were
 * last compared, null after a start. [android] is Android's choice for this app, null when it follows the [device].
 */
internal fun agreeOnLanguage(here: Language, agreed: Language?, android: Language?, device: Language, chosen: Boolean, shared: Boolean): LanguageStep = when {
    agreed != null && here != agreed -> LanguageStep(here, tell = here != android)
    android != null -> LanguageStep(android, tell = false)
    shared -> LanguageStep(device, tell = false)
    // The first run with this setting hands over the language the learner already uses.
    else -> LanguageStep(here, tell = chosen)
}

/** Keeps the in-app language and Android's per-app language the same, whichever of them the learner changes. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class LanguageLink(context: Context) {
    private val manager = context.getSystemService(LocaleManager::class.java)
    private var agreed: Language? = null

    fun compare(settings: Settings, adopt: (Language) -> Unit, share: () -> Unit) {
        val android = languageOf(manager.applicationLocales.toList())
        val step = agreeOnLanguage(settings.language, agreed, android, languageOf(manager.systemLocales.toList()) ?: Language.EN,
            settings.languageChosen, settings.languageShared)
        agreed = step.language
        if (step.tell) manager.applicationLocales = LocaleList(step.language.locale())
        if (step.language != settings.language) adopt(step.language)
        if (!settings.languageShared && (step.tell || android != null)) share()
    }
}

private fun LocaleList.toList(): List<Locale> = List(size()) { get(it) }

/** The device's 12 or 24-hour choice. A per-app language must not change it, so its own locale is left out. */
internal fun usesTwentyFourHours(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return DateFormat.is24HourFormat(context)
    val device = Configuration(context.resources.configuration)
    device.setLocales(context.getSystemService(LocaleManager::class.java).systemLocales)
    return DateFormat.is24HourFormat(context.createConfigurationContext(device))
}

/** Library components inside [content] take their own words from here. Before Android 13 they would use the phone's language. */
@Composable
internal fun InAppLanguage(l: Language, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val current = LocalConfiguration.current
    val translated = remember(context, current, l) {
        ContextThemeWrapper(context, 0).apply { applyOverrideConfiguration(Configuration(current).apply { setLocale(l.locale()) }) }
    }
    CompositionLocalProvider(LocalContext provides translated, LocalConfiguration provides translated.resources.configuration,
        LocalResources provides translated.resources, content = content)
}
