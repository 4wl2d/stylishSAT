package com.tomilov.stylishsat.platform

import com.tomilov.stylishsat.domain.Language
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLanguageTest {
    @Test fun languagesMapToTheTwoTheAppSpeaks() {
        fun of(vararg tags: String) = languageOf(tags.map(Locale::forLanguageTag))
        assertNull(of())
        assertEquals(Language.RU, of("ru"))
        assertEquals(Language.RU, of("ru-KZ", "en-US"))
        assertEquals(Language.EN, of("en-GB", "ru-RU"))
        assertEquals(Language.EN, of("de-DE"))
    }

    @Test fun theSideThatChangedLastDecidesTheLanguage() {
        fun step(here: Language, agreed: Language? = null, android: Language? = null, device: Language = Language.EN, chosen: Boolean = true, shared: Boolean = true) =
            agreeOnLanguage(here, agreed, android, device, chosen, shared)
        val ru = Language.RU
        val en = Language.EN
        // The first run of a version with this setting keeps the learner's language and hands it over.
        assertEquals(LanguageStep(ru, tell = true), step(ru, shared = false))
        // A new install follows the device until the learner has chosen.
        assertEquals(LanguageStep(en, tell = false), step(en, chosen = false, shared = false))
        assertEquals(LanguageStep(ru, tell = true), step(ru, agreed = en, chosen = false, shared = false))
        // Changed in the app, then in Android, then set back to the system default there.
        assertEquals(LanguageStep(en, tell = true), step(en, agreed = ru, android = ru))
        assertEquals(LanguageStep(ru, tell = false), step(en, agreed = en, android = ru))
        assertEquals(LanguageStep(ru, tell = false), step(en, android = ru))
        assertEquals(LanguageStep(en, tell = false), step(ru, agreed = ru, device = en))
        assertEquals(LanguageStep(en, tell = false), step(ru, device = en))
        // The same choice made explicitly while Android follows the device is still handed over.
        assertEquals(LanguageStep(ru, tell = true), step(ru, agreed = en, device = ru))
    }

    @Test fun languageChangesSettleAfterOneExchange() {
        for (here in Language.entries) for (agreed in Language.entries + null) for (android in Language.entries + null) for (device in Language.entries)
            for (chosen in listOf(true, false)) for (shared in listOf(true, false)) {
                val step = agreeOnLanguage(here, agreed, android, device, chosen, shared)
                val told = if (step.tell) step.language else android
                val next = agreeOnLanguage(step.language, step.language, told, device, chosen, shared || step.tell || android != null)
                assertEquals(LanguageStep(step.language, tell = false), next)
            }
    }
}
