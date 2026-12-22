package com.tomilov.stylishsat.domain

import com.tomilov.stylishsat.curriculum.Books
import com.tomilov.stylishsat.curriculum.search
import org.junit.Assert.*
import org.junit.Test

class LibrarySearchTest {
    private fun search(text: String, exam: Exam = Exam.SAT) = librarySearch(Books.exams, exam, TextQuery(text))

    @Test fun aRuleLeadsToTheLessonThatExplainsIt() {
        val found = search("semicolon")
        assertTrue(found.lessons.any { it.id == "lesson_sat_conventions" })
        assertEquals(found.lessons.map { it.id }, search("  SemiColon,  ").lessons.map { it.id })
        // Word order and the words between them do not matter, but every word has to be there.
        assertTrue(search("comma semicolon").lessons.any { it.id == "lesson_sat_conventions" })
        assertTrue(search("semicolon zeppelin").empty)
    }

    @Test fun yoAndYeAreTheSameLetter() {
        for ((plain, dotted) in listOf("объем" to "объём", "еще" to "ещё")) {
            assertFalse(search(dotted).empty)
            assertEquals(search(dotted), search(plain))
        }
    }

    @Test fun resultsStayInsideTheSelectedExam() {
        assertTrue(search("semicolon", Exam.IELTS).lessons.all { it.skillId.startsWith("ielts_") })
        assertEquals(listOf("sat_algebra"), search("algebra").skills.map { it.id })
        assertTrue(search("algebra", Exam.IELTS).skills.isEmpty())
        assertTrue(search("reading").sections.isEmpty())
    }

    @Test fun fullSectionsAreFoundByTitleAndHeldBackOnesAreNot() {
        val practice = Sections.of(Books.exams, Exam.IELTS, ContentSplit.PRACTICE)
        val target = practice.first()
        assertTrue(search(target.title, Exam.IELTS).sections.any { it.sourceId == target.sourceId })
        val held = Sections.of(Books.exams, Exam.IELTS, ContentSplit.ASSESSMENT).map { it.sourceId }.toSet()
        assertTrue(held.isNotEmpty())
        assertTrue(search("reading", Exam.IELTS).sections.none { it.sourceId in held })
    }

    @Test fun titleMatchesComeBeforeMatchesInsideTheText() {
        val lessons = search("evidence").lessons
        val inTitle = lessons.map { TextQuery("evidence").matches(it.title.en, it.title.ru) }
        assertTrue(inTitle.first())
        assertEquals(inTitle.sortedDescending(), inTitle)
    }

    @Test fun anExcerptShowsTheMatchWithoutCuttingWords() {
        val text = "Join two independent clauses with a full stop or a semicolon, never with a single comma on its own."
        val excerpt = TextQuery("SEMICOLON").excerpt(text, around = 12)!!
        assertEquals("…stop or a semicolon, never with a…", excerpt)
        assertEquals("Объём куба", TextQuery("объем").excerpt("Объём куба"))
        assertNull(TextQuery("ellipse").excerpt(text))
    }

    @Test fun aBlankQueryMatchesEverythingAndPunctuationAloneIsKept() {
        assertTrue(TextQuery("   ").blank)
        assertTrue(TextQuery("").matches("anything"))
        assertTrue(TextQuery("?").matches("Why?"))
        assertFalse(TextQuery("?").matches("Because"))
    }

    @Test fun anUncollectedPhraseIsNotGivenAway() {
        val book = Books.roam
        val scene = book.scenes.first()
        val query = TextQuery(scene.phrase)
        assertTrue(book.search(query, emptySet()).isEmpty())
        assertEquals(listOf(scene.id), book.search(query, setOf(scene.skillId)).map { it.id })
        assertTrue(book.search(TextQuery(scene.title.ru), emptySet()).any { it.id == scene.id })
    }
}
