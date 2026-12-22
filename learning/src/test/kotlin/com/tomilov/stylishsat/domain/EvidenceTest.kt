package com.tomilov.stylishsat.domain

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EvidenceTest {
    private val pack by lazy {
        ContentPackCodec.decode(listOf(File("src/main/assets/content/seed-v1.json"), File("app/src/main/assets/content/seed-v1.json"),
            File("../app/src/main/assets/content/seed-v1.json")).first { it.isFile }.readText())
    }
    private fun item(passage: String?, evidence: String?, segments: List<TranscriptSegment> = emptyList()) = Exercise(id = "e", exam = Exam.IELTS,
        skillId = "s", split = ContentSplit.PRACTICE, familyId = "f", type = ExerciseType.SHORT_ANSWER, prompt = "?", passage = passage,
        evidence = evidence, transcriptSegments = segments, author = "Test fixture")

    @Test fun aQuoteIsFoundWordForWordOrNotAtAll() {
        val text = "The mill closed in 1901. It reopened as a school. The school closed in 1950."
        fun found(evidence: String?) = item(text, evidence).evidenceInPassage().map { text.substring(it) }
        assertEquals(listOf("It reopened as a school."), found("It reopened as a school."))
        assertEquals(listOf("The mill", "closed in 1950"), found("The mill ... closed in 1950"))
        assertTrue(found("closed in 1950 ... The mill").isEmpty())
        assertTrue(found("It reopened as a School.").isEmpty())
        assertTrue(found(" ").isEmpty())
        assertTrue(found(null).isEmpty())
        assertTrue(item(null, "The mill").evidenceInPassage().isEmpty())
    }

    @Test fun everyPublishedReadingQuoteCanBeShownInItsPassage() {
        val reading = pack.exercises.filter { it.exam == Exam.IELTS && it.passage != null && it.evidence != null }
        assertEquals(307, reading.size)
        reading.forEach { assertEquals(it.id, it.evidence, it.evidenceInPassage().joinToString { range -> it.passage!!.substring(range) }) }
        val sat = pack.exercises.filter { it.exam == Exam.SAT && it.passage != null && it.evidence != null }
        assertEquals(144, sat.size)
        // The rest quote with changes of their own, so they keep the quotation without a place in the passage.
        assertTrue(sat.count { it.evidenceInPassage().isNotEmpty() } >= 129)
        sat.filter { "..." in it.evidence!! }.forEach { item ->
            item.evidenceInPassage().zipWithNext().forEach { (first, second) -> assertTrue(item.id, first.last < second.first) }
        }
    }

    @Test fun everyPublishedListeningQuoteBelongsToOneStretchOfItsRecording() {
        val listening = pack.exercises.filter { it.audioAssetPath != null }
        assertEquals(240, listening.size)
        listening.forEach { assertTrue(it.id, it.evidence!! in it.evidenceSegment()!!.text) }
        assertNull(item(null, "", listOf(TranscriptSegment(0, 1, "Hello"))).evidenceSegment())
    }
}
