package com.tomilov.stylishsat.domain

/** Picks the noun form that agrees with [count]: 1 word, 2 words; 1 слово, 2 слова, 5 слов, 21 слово. */
fun Language.form(count: Int, one: String, many: String, ruOne: String, ruFew: String, ruMany: String): String {
    val value = kotlin.math.abs(count.toLong())
    if (this != Language.RU) return if (value == 1L) one else many
    val tens = value % 100
    return when {
        tens in 11..14 -> ruMany
        value % 10 == 1L -> ruOne
        value % 10 in 2..4 -> ruFew
        else -> ruMany
    }
}

/** The number followed by its noun in the right form. */
fun Language.plural(count: Int, one: String, many: String, ruOne: String, ruFew: String, ruMany: String): String =
    "$count ${form(count, one, many, ruOne, ruFew, ruMany)}"

fun Language.words(count: Int) = plural(count, "word", "words", "слово", "слова", "слов")
fun Language.questions(count: Int) = plural(count, "question", "questions", "вопрос", "вопроса", "вопросов")
fun Language.days(count: Int) = plural(count, "day", "days", "день", "дня", "дней")
fun Language.answers(count: Int) = plural(count, "answer", "answers", "ответ", "ответа", "ответов")
/** After "no more than" Russian takes the genitive: не более 1 слова, не более 2 слов. */
fun Language.wordLimit(count: Int) = if (this == Language.RU) "Не более $count ${form(count, "", "", "слова", "слов", "слов")}."
    else "No more than ${words(count)}."
