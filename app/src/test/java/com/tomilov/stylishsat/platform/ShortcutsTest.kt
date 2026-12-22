package com.tomilov.stylishsat.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutsTest {
    @Test fun onlyKnownShortcutNamesAreAccepted() {
        StudyShortcut.entries.forEach { assertEquals(it, StudyShortcut.named(it.name)) }
        listOf(null, "", "continue", "SETTINGS", "CONTINUE ").forEach { assertNull(StudyShortcut.named(it)) }
        // Launchers keep these names with pinned shortcuts.
        assertEquals(listOf("CONTINUE", "SHORT_PRACTICE", "NOTEBOOK"), StudyShortcut.entries.map { it.name })
    }

    @Test fun continueIsOfferedOnlyWhileSomethingIsOpen() {
        assertEquals(StudyShortcut.entries.toList(), StudyShortcut.offered(started = true, open = true))
        assertEquals(listOf(StudyShortcut.SHORT_PRACTICE, StudyShortcut.NOTEBOOK), StudyShortcut.offered(started = true, open = false))
        assertEquals(emptyList<StudyShortcut>(), StudyShortcut.offered(started = false, open = true))
    }
}
