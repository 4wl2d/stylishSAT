package com.tomilov.stylishsat.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class StudyTextTest {
    @Test fun archivedNotationIsFormattedOnlyForDisplay() {
        val legacy = 0xB7.toChar()
        assertEquals("Math, Module 2", "Math $legacy Module 2".studyText())
        assertEquals("5 × 3^x", "5 $legacy 3^x".studyText())
        assertEquals("10 ГВт ч", "10 ГВт${legacy}ч".studyText())
        assertEquals("10 ТВт ч", "10 ТВт${legacy}ч".studyText())
        assertEquals("5 × 3^x", "5 × 3^x".studyText())
    }
}
