package com.tomilov.stylishsat.domain

import java.math.BigInteger
import java.text.Normalizer

/**
 * Reads what a learner typed on a phone keyboard. It only undoes differences in notation: published keys
 * stay strict, and no spelling, plural or near miss is ever accepted.
 */
internal object TypedAnswers {
    private val dashes = Regex("[\u2010-\u2015\u2212]")
    private val slashes = Regex("[\u2044\u2215]")
    private val apostrophes = Regex("[`\u00B4\u02B9\u02BC\u2018\u2019\u201B\u2032]")
    private val spaces = Regex("\\s+")
    private val thousands = Regex("[+-]?[1-9][0-9]{0,2}(?:,[0-9]{3})+(?:\\.[0-9]*)?")
    private val decimalComma = Regex("[+-]?[0-9]*,[0-9]+")

    /**
     * Every number the text can mean, empty when it is not a number. "7,5" is a decimal comma and "3,360,000" a
     * grouped integer; "3,360" is written both ways, so both readings count and the value still has to equal the key.
     */
    fun numbers(answer: String): Set<Pair<BigInteger, BigInteger>> {
        if (answer.length > 128) return emptySet()
        val plain = expandFraction(answer.trim()) ?: return emptySet()
        val clean = plain.replace(dashes, "-").replace(slashes, "/").replace(Regex("^([+-])\\s+"), "$1")
            .removePrefix("$").removeSuffix("$").replace(Regex("^([+-])\\$"), "$1").trim()
            .let { if (it.count { char -> char == '.' } == 1 && it.length > 1) it.removeSuffix(".") else it }
        if (',' !in clean) return setOfNotNull(AnswerChecker.rational(clean))
        return setOfNotNull(
            clean.takeIf(thousands::matches)?.let { AnswerChecker.rational(it.replace(",", "")) },
            clean.takeIf(decimalComma::matches)?.let { AnswerChecker.rational(it.replace(',', '.')) },
        )
    }

    /** A digit next to a vulgar fraction is a mixed number, which must not be read as 71/2. */
    private fun expandFraction(text: String): String? {
        val index = text.indexOfFirst { Character.getType(it) == Character.OTHER_NUMBER.toInt() && '\u2044' in Normalizer.normalize(it.toString(), Normalizer.Form.NFKC) }
        if (index < 0) return text
        val before = text.take(index).trim().replace(dashes, "-")
        if (before !in setOf("", "-", "+") || text.drop(index + 1).isNotBlank()) return null
        return before + Normalizer.normalize(text[index].toString(), Normalizer.Form.NFKC)
    }

    fun isMixedNumber(answer: String): Boolean =
        Regex("[+-]?\\s*[0-9]+\\s+[0-9]+\\s*/\\s*[0-9]+").matches(answer.trim().replace(dashes, "-").replace(slashes, "/")) ||
            Regex("[+-]?\\s*[0-9]+\\s*[\u00BC-\u00BE\u2150-\u215E]").matches(answer.trim().replace(dashes, "-"))

    /** A trailing full stop from a double space and the keyboard's own apostrophes and hyphens are not part of the answer. */
    private fun typed(answer: String): String = AnswerChecker.normalize(answer.replace(apostrophes, "'").replace(dashes, "-"))
        .trimEnd { it in ".,;:!?" || it.isWhitespace() }

    fun matches(exercise: Exercise, answer: String): Boolean {
        val given = typed(answer)
        if (given.isEmpty()) return false
        val keys = exercise.acceptedAnswers.map(::typed)
        if (given in keys) return true
        if (exercise.labelChoices.isNotEmpty()) return label(given) in keys
        if (!exercise.allowsNumber) return false
        val number = figures(given)
        if (keys.any { figures(it) == number }) return true
        // "How many people are in the group?" invites "4 people". Only words of the question itself may follow the number.
        val asked = exercise.prompt.takeIf { '_' !in it }?.let { typed(it).split(Regex("[^\\p{L}\\p{N}'-]+")).toSet() } ?: return false
        val (figure, rest) = number.removePrefix("\u00A3").split(' ').partition { word -> word.any(Char::isDigit) }
        return figure.size == 1 && rest.all { it in asked } && keys.any { figures(it) == figure.single() }
    }

    /** What "ng" or "True." stands for among fixed labels, in lower case. */
    fun label(answer: String): String = typed(answer).let { shortLabels[it] ?: it }

    /** Words that count towards the limit. "ONE WORD AND/OR A NUMBER" allows one number on top of the words. */
    fun countedWords(exercise: Exercise, answer: String): Int {
        val total = AnswerChecker.wordCount(answer)
        if (!exercise.allowsNumber) return total
        val tokens = typed(answer).split(' ').filter { it.isNotEmpty() }
        var longest = 0
        var run = 0
        tokens.forEach { token ->
            run = if (token.any(Char::isDigit) || token.split('-').all { it in units || it in tens }) run + 1 else 0
            longest = maxOf(longest, run)
        }
        return (tokens.size - longest).coerceAtLeast(if (longest > 0) 0 else total)
    }

    /** Writes whole numbers below one hundred as figures, so "twenty eight", "twenty-eight" and "28" agree. */
    private fun figures(text: String): String {
        val words = text.split(' ').flatMap { word ->
            val parts = word.split('-')
            if (parts.size == 2 && parts[0] in tens && units[parts[1]] in 1..9) parts else listOf(word)
        }
        val result = mutableListOf<String>()
        var index = 0
        while (index < words.size) {
            val word = words[index]
            val ten = tens[word]
            val unit = words.getOrNull(index + 1)?.let(units::get)?.takeIf { it in 1..9 }
            result += when {
                ten != null && unit != null -> { index++; "${ten + unit}" }
                ten != null -> "$ten"
                units[word] != null -> "${units[word]}"
                else -> word.replace(Regex("^0(?=[0-9][:.][0-9]{2}$)"), "")
            }
            index++
        }
        return result.joinToString(" ")
    }

    private val shortLabels = mapOf("t" to "true", "f" to "false", "ng" to "not given", "y" to "yes", "n" to "no")
    private val units = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { (value, word) -> word to value }
    private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        .withIndex().associate { (index, word) -> word to (index + 2) * 10 }
}

/** The instruction lets a number stand beside the words, as in "ONE WORD AND/OR A NUMBER". */
val Exercise.allowsNumber: Boolean
    get() = exam == Exam.IELTS && type == ExerciseType.SHORT_ANSWER && ("A NUMBER" in prompt || "A NUMBER" in group?.instruction.orEmpty())

/** The label an answer stands for. Text typed before these items had buttons still shows as chosen; what was saved stays as it is. */
fun Exercise.chosenLabel(answer: String): String =
    if (answer.isBlank()) answer else TypedAnswers.label(answer).let { typed -> labelChoices.firstOrNull { it.lowercase() == typed } } ?: answer

private val truthLabels = listOf("TRUE", "FALSE", "NOT GIVEN")
private val opinionLabels = listOf("YES", "NO", "NOT GIVEN")

/** Fixed labels of a TRUE / FALSE / NOT GIVEN item published as a typed answer; empty for every other question. */
val Exercise.labelChoices: List<String>
    get() = if (type != ExerciseType.SHORT_ANSWER || options.isNotEmpty() || acceptedAnswers.isEmpty()) emptyList()
        else listOf(truthLabels, opinionLabels).firstOrNull { labels ->
            acceptedAnswers.all { it.uppercase() in labels } && labels.dropLast(1).all { Regex("\\b$it\\b").containsMatchIn(prompt) }
        }.orEmpty()
