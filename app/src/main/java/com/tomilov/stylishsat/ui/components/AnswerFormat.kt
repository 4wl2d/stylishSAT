package com.tomilov.stylishsat.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight

/**
 * Shows the simple Markdown that language models write: bold, headings, lists and short formulas. For display only,
 * the stored text keeps every symbol. A marker without its pair, as in a text still being written, stays as typed.
 */
fun formatAnswer(text: String): AnnotatedString = buildAnnotatedString {
    text.lines().forEachIndexed { index, line ->
        if (index > 0) append('\n')
        val heading = headingLine.matchEntire(line)
        val bullet = bulletLine.matchEntire(line)
        when {
            heading != null -> bold { formatted(heading.groupValues[1]) }
            bullet != null -> { append(bullet.groupValues[1]); append("• "); formatted(bullet.groupValues[2]) }
            else -> formatted(line)
        }
    }
}

private val headingLine = Regex("#{1,6}\\s+(.+?)\\s*#*")
/** A dash before a number may be a minus, so it stays. */
private val bulletLine = Regex("(\\s*)(?:[*+]\\s+|-\\s+(?!\\d))(.+)")
private val boldText = Regex("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*")
/** A closing dollar sign never stands before a digit, which keeps "$5 and $10" two prices. */
private val formula = Regex("\\$(?=\\S)([^$\\n]+?)(?<=\\S)\\$(?!\\d)")
private val word = Regex("\\p{L}{3,}")

private fun AnnotatedString.Builder.bold(content: AnnotatedString.Builder.() -> Unit) {
    val style = pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
    content()
    pop(style)
}

private fun AnnotatedString.Builder.formatted(line: String) {
    var from = 0
    boldText.findAll(line).forEach { match ->
        append(formulas(line.substring(from, match.range.first)))
        bold { append(formulas(match.groupValues[1])) }
        from = match.range.last + 1
    }
    append(formulas(line.substring(from)))
}

/** Dollar signs go only around something that is clearly a formula and that can be written out completely. */
private fun formulas(text: String): String = formula.replace(text) { match ->
    val plain = FormulaReader(match.groupValues[1]).read()
    // Words between two dollar signs are prose about money.
    if (plain == null || word.containsMatchIn(plain.replace(Regex("sin|cos|tan|log"), "")) && "\\text" !in match.value) match.value else plain
}

private val symbols = mapOf(
    "times" to "×", "cdot" to "×", "div" to "÷", "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠",
    "approx" to "≈", "pm" to "±", "pi" to "π", "theta" to "θ", "alpha" to "α", "beta" to "β", "circ" to "°", "degree" to "°",
    "angle" to "∠", "triangle" to "△", "infty" to "∞", "implies" to "⇒", "rightarrow" to "→", "to" to "→",
    "sin" to "sin", "cos" to "cos", "tan" to "tan", "log" to "log", "ln" to "ln", "left" to "", "right" to "",
    "%" to "%", "$" to "$", "," to " ", ";" to " ", " " to " ",
)
private val single = Regex("√?([0-9]+(\\.[0-9]+)?|\\p{L})°?")
private const val RAISED = "⁰¹²³⁴⁵⁶⁷⁸⁹"

/** Reads the small part of LaTeX that models use in school mathematics. Null means it met something else. */
private class FormulaReader(private val source: String) {
    private var at = 0

    fun read(): String? = try { group(end = null).trim().replace(Regex(" {2,}"), " ") } catch (_: IllegalArgumentException) { null }

    private fun group(end: Char?): String = buildString {
        while (at < source.length) {
            val char = source[at]
            if (char == end) { at++; return@buildString }
            append(when (char) {
                '\\' -> command()
                '^' -> { at++; raised(argument()) }
                '_' -> { at++; "_" + bracketed(argument()) }
                '{' -> argument()
                else -> { at++; char.toString() }
            })
        }
        require(end == null)
    }

    private fun command(): String {
        at++
        val name = source.drop(at).takeWhile { it.isLetter() }.ifEmpty { source.drop(at).take(1) }
        at += name.length
        return when (name) {
            "frac", "dfrac", "tfrac" -> "${bracketed(argument())}/${bracketed(argument())}"
            "sqrt" -> "√${bracketed(argument())}"
            "text", "mathrm" -> argument()
            else -> requireNotNull(symbols[name])
        }
    }

    /** One braced group, one command or one character. */
    private fun argument(): String {
        while (source.getOrNull(at) == ' ') at++
        return when (val next = requireNotNull(source.getOrNull(at))) {
            '{' -> { at++; group('}') }
            '\\' -> command()
            else -> { at++; next.toString() }
        }
    }

    private fun raised(power: String) = when {
        power == "°" -> power
        power.isNotEmpty() && power.all { it in '0'..'9' } -> power.map { RAISED[it - '0'] }.joinToString("")
        else -> "^" + bracketed(power)
    }

    /** One number or one letter needs no brackets. In "1/(2x)" they keep the meaning. */
    private fun bracketed(part: String) = if (single.matches(part)) part else "($part)"
}
