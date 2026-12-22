package com.tomilov.stylishsat.domain

/** Where the published evidence for a key stands in its own source. Shown after marking only; it never reaches marking. */

/** The quoted words in reading order; "a ... b" quotes two parts. Empty unless every part is in the passage word for word. */
fun Exercise.evidenceInPassage(): List<IntRange> {
    val text = passage ?: return emptyList()
    var from = 0
    return evidence.orEmpty().split("...").map(String::trim).filter(String::isNotEmpty).map { part ->
        val start = text.indexOf(part, from)
        if (start < 0) return emptyList()
        from = start + part.length
        start until from
    }
}

/** The stretch of the recording in which the evidence is said. */
fun Exercise.evidenceSegment(): TranscriptSegment? =
    evidence?.takeIf(String::isNotBlank)?.let { quote -> transcriptSegments.firstOrNull { quote in it.text } }
