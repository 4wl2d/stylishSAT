package com.tomilov.stylishsat.domain

/** A forgiving word search: letter case, ё or е and the order of the words do not matter, but every word must occur. */
class TextQuery(text: String) {
    private val words = fold(text).split(Regex("\\s+")).map { word -> word.trim { it in EDGES }.ifEmpty { word } }.filter { it.isNotEmpty() }
    val blank: Boolean get() = words.isEmpty()

    fun matches(vararg fields: String): Boolean {
        if (blank) return true
        val text = fields.joinToString("\n", transform = ::fold)
        return words.all { it in text }
    }

    /** The passage of [text] around the first searched word it contains, cut at spaces; null when it contains none. */
    fun excerpt(text: String, around: Int = 48): String? {
        val folded = fold(text)
        val hit = words.map { folded.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
        val from = if (hit <= around) 0 else text.indexOf(' ', hit - around).let { if (it in 0 until hit) it + 1 else hit }
        val limit = hit + around * 2
        val to = if (limit >= text.length) text.length else text.lastIndexOf(' ', limit).let { if (it > hit) it else limit }
        return (if (from > 0) "…" else "") + text.substring(from, to).replace('\n', ' ').trim() + if (to < text.length) "…" else ""
    }

    private companion object {
        const val EDGES = ",.;:!?\"'«»“”„()"
        /** Folds one character to one character, so positions in the folded text are positions in the original. */
        fun fold(text: String): String = buildString(text.length) {
            for (char in text) append(when (val lower = char.lowercaseChar()) { 'ё' -> 'е'; '’' -> '\''; else -> lower })
        }
    }
}
