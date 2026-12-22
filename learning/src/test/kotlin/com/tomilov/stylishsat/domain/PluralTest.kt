package com.tomilov.stylishsat.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PluralTest {
    @Test fun russianNounsAgreeWithTheirNumber() {
        val expected = mapOf(0 to "слов", 1 to "слово", 2 to "слова", 4 to "слова", 5 to "слов", 11 to "слов", 12 to "слов",
            14 to "слов", 21 to "слово", 22 to "слова", 25 to "слов", 101 to "слово", 111 to "слов", 112 to "слов", 122 to "слова")
        expected.forEach { (count, noun) -> assertEquals("$count $noun", Language.RU.words(count)) }
    }

    @Test fun englishUsesTheSingularOnlyForOne() {
        listOf(0, 2, 11, 21, 101).forEach { assertEquals("$it days", Language.EN.days(it)) }
        assertEquals("1 day", Language.EN.days(1))
    }

    @Test fun wordLimitsUseTheGenitive() {
        assertEquals("Не более 1 слова.", Language.RU.wordLimit(1))
        assertEquals("Не более 2 слов.", Language.RU.wordLimit(2))
        assertEquals("Не более 5 слов.", Language.RU.wordLimit(5))
        assertEquals("Не более 21 слова.", Language.RU.wordLimit(21))
        assertEquals("No more than 1 word.", Language.EN.wordLimit(1))
        assertEquals("No more than 3 words.", Language.EN.wordLimit(3))
    }
}
