package com.tomilov.stylishsat.domain

import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * Scientific calculator for SAT Math, where a calculator is allowed on every question. A working tool only:
 * it never checks or submits an answer.
 *
 * Grammar: expression := term (('+' | '-') term)*; term := unary (('*' | '/' | implicit) unary)*;
 * unary := ('-' | '+') unary | power; power := postfix ('^' unary)?; postfix := primary ('!' | '%' | E integer)*;
 * primary := number | constant | function '(' expression ')' | '(' expression ')' | '√' '(' expression ')' | '√' unary.
 */
object Calculator {
    enum class Angle { DEG, RAD }

    sealed interface Result {
        data class Value(val value: Double) : Result
        data class Error(val reason: Reason) : Result
    }
    enum class Reason { SYNTAX, DIVIDE_BY_ZERO, DOMAIN, OVERFLOW }

    private class Failure(val reason: Reason) : RuntimeException()

    private val functions = setOf("sin", "cos", "tan", "asin", "acos", "atan", "ln", "log", "sqrt", "abs")
    private val constants = setOf("pi", "e", "ans")
    private val names = (functions + constants).sortedByDescending { it.length }

    fun evaluate(expression: String, angle: Angle = Angle.DEG, ans: Double = 0.0): Result = try {
        val parser = Parser(tokens(expression), angle, ans)
        val value = parser.expression()
        if (!parser.done()) throw Failure(Reason.SYNTAX)
        when {
            value.isNaN() -> Result.Error(Reason.DOMAIN)
            value.isInfinite() -> Result.Error(Reason.OVERFLOW)
            else -> Result.Value(if (value == 0.0) 0.0 else value)
        }
    } catch (failure: Failure) { Result.Error(failure.reason) }

    internal fun tokens(expression: String): List<String> {
        val text = expression.replace('×', '*').replace('÷', '/').replace('−', '-').replace("π", "pi").replace(" ", "")
        val tokens = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch.isDigit() || ch == '.' -> {
                    val start = i
                    while (i < text.length && (text[i].isDigit() || text[i] == '.')) i++
                    // Scientific notation such as 1.5E-3.
                    if (text.getOrNull(i) == 'E') i = powerOfTen(text, i)
                    tokens += text.substring(start, i)
                }
                // After a bracket, a constant or a result: (2)E3.
                ch == 'E' -> { val start = i; i = powerOfTen(text, i); tokens += text.substring(start, i) }
                ch.isLetter() -> {
                    // Neighbouring names multiply: πsin(30), ansπ.
                    val name = names.firstOrNull { text.startsWith(it, i, ignoreCase = true) } ?: throw Failure(Reason.SYNTAX)
                    tokens += name
                    i += name.length
                }
                ch in "+-*/^()!%√" -> { tokens += ch.toString(); i++ }
                else -> throw Failure(Reason.SYNTAX)
            }
        }
        return tokens
    }

    /** The end of an "E-3" that starts at [start]. The exponent is a whole number. */
    private fun powerOfTen(text: String, start: Int): Int {
        var i = start + 1
        if (text.getOrNull(i) == '-' || text.getOrNull(i) == '+') i++
        val digits = i
        while (i < text.length && text[i].isDigit()) i++
        if (i == digits || text.getOrNull(i) == '.') throw Failure(Reason.SYNTAX)
        return i
    }

    private class Parser(val tokens: List<String>, val angle: Angle, val ans: Double) {
        var position = 0
        fun done() = position == tokens.size
        fun peek() = tokens.getOrNull(position)
        fun take(): String = tokens.getOrNull(position++) ?: throw Failure(Reason.SYNTAX)

        fun expression(): Double {
            var value = term()
            while (peek() == "+" || peek() == "-") value = if (take() == "+") sum(value, term()) else sum(value, -term())
            return value
        }

        /** 0.3 - 0.1 - 0.2 is zero on paper: what is left that far below both operands is binary residue. Whole numbers leave none. */
        fun sum(a: Double, b: Double): Double {
            val value = a + b
            return if ((a != floor(a) || b != floor(b)) && abs(value) < 1e-14 * maxOf(abs(a), abs(b))) 0.0 else value
        }

        fun term(): Double {
            var value = unary()
            while (true) {
                val next = peek() ?: break
                value = when {
                    next == "*" -> { take(); value * unary() }
                    next == "/" -> { take(); val divisor = unary(); if (divisor == 0.0) throw Failure(Reason.DIVIDE_BY_ZERO); value / divisor }
                    // Implicit multiplication: 2π, 3(4), 2sin(30), (1)(2).
                    next == "(" || next == "√" || next in functions || next in constants || next.first().isDigit() || next.first() == '.' -> value * unary()
                    else -> break
                }
            }
            return value
        }

        fun unary(): Double = when (peek()) {
            "-" -> { take(); -unary() }
            "+" -> { take(); unary() }
            else -> power()
        }

        fun power(): Double {
            val base = postfix()
            if (peek() != "^") return base
            take()
            val exponent = unary()
            if (base == 0.0 && exponent < 0) throw Failure(Reason.DIVIDE_BY_ZERO)
            val value = Math.pow(base, exponent)
            if (value.isNaN() && !base.isNaN()) throw Failure(Reason.DOMAIN)
            return value
        }

        fun postfix(): Double {
            var value = primary()
            while (true) {
                val next = peek() ?: break
                value = when {
                    next == "!" -> factorial(value)
                    next == "%" -> value / 100
                    next.first() == 'E' -> scale(value, next.drop(1).toDouble())
                    else -> break
                }
                take()
            }
            return value
        }

        /** Dividing by 1000 is exact where multiplying by 0.001 is not. */
        fun scale(value: Double, power: Double) = if (power < 0) value / Math.pow(10.0, -power) else value * Math.pow(10.0, power)

        fun primary(): Double {
            val token = take()
            return when {
                token.first().isDigit() || token.first() == '.' -> token.toDoubleOrNull() ?: throw Failure(Reason.SYNTAX)
                token == "pi" -> Math.PI
                token == "e" -> Math.E
                token == "ans" -> ans
                token == "(" -> closed()
                // With brackets the root ends where they do, so √(9)! is 3!.
                token == "√" -> root(if (peek() == "(") { take(); closed() } else unary())
                token in functions -> {
                    if (take() != "(") throw Failure(Reason.SYNTAX)
                    apply(token, closed())
                }
                else -> throw Failure(Reason.SYNTAX)
            }
        }

        fun closed(): Double = expression().also { if (take() != ")") throw Failure(Reason.SYNTAX) }

        fun root(value: Double): Double = if (value < 0) throw Failure(Reason.DOMAIN) else Math.sqrt(value)

        fun toRadians(value: Double) = if (angle == Angle.DEG) Math.toRadians(value) else value
        fun fromRadians(value: Double) = if (angle == Angle.DEG) Math.toDegrees(value) else value

        fun apply(name: String, x: Double): Double = when (name) {
            "sin" -> clean(Math.sin(toRadians(x)))
            "cos" -> clean(Math.cos(toRadians(x)))
            "tan" -> {
                // tan is undefined at odd multiples of 90 degrees.
                val half = if (angle == Angle.DEG) 180.0 else Math.PI
                if (abs(((x % half) + half) % half - half / 2) < maxOf(1e-12, abs(x) * 1e-15)) throw Failure(Reason.DOMAIN)
                clean(Math.tan(toRadians(x)))
            }
            "asin" -> if (x < -1 || x > 1) throw Failure(Reason.DOMAIN) else fromRadians(Math.asin(x))
            "acos" -> if (x < -1 || x > 1) throw Failure(Reason.DOMAIN) else fromRadians(Math.acos(x))
            "atan" -> fromRadians(Math.atan(x))
            "ln" -> if (x <= 0) throw Failure(Reason.DOMAIN) else Math.log(x)
            "log" -> if (x <= 0) throw Failure(Reason.DOMAIN) else Math.log10(x)
            "sqrt" -> root(x)
            "abs" -> abs(x)
            else -> throw Failure(Reason.SYNTAX)
        }

        /** sin 30° is exactly 0.5 on paper; remove binary rounding residue near whole ratios. */
        fun clean(value: Double): Double {
            val rounded = Math.round(value * 1e12) / 1e12
            return if (abs(value - rounded) < 1e-13) rounded else value
        }

        fun factorial(value: Double): Double {
            if (value < 0 || value != floor(value)) throw Failure(Reason.DOMAIN)
            if (value > 170) throw Failure(Reason.OVERFLOW)
            var result = 1.0
            for (n in 2..value.toInt()) result *= n
            return result
        }
    }

    /** Up to [digits] significant digits without trailing zeros; digits before the decimal point are never rounded away. */
    fun format(value: Double, digits: Int = 10): String {
        if (value == 0.0) return "0"
        val magnitude = abs(value)
        if (magnitude >= 1e15 || magnitude < 1e-9) return String.format(Locale.ROOT, "%.${digits - 1}E", value).replace(Regex("\\.?0+E"), "E")
        val whole = magnitude.toLong().toString().length
        return BigDecimal(value).round(MathContext(maxOf(digits, whole))).stripTrailingZeros().toPlainString()
    }

    /** A result as it can be typed into an answer: the decimal when it is exact, otherwise the fraction it stands for. */
    fun answer(value: Double): String? {
        val decimal = format(value)
        if ('E' in decimal) return null
        val (numerator, denominator) = fraction(value) ?: return decimal
        val exact = (BigDecimal(decimal) * BigDecimal(denominator)).compareTo(BigDecimal(numerator)) == 0
        return if (exact) decimal else "$numerator/$denominator"
    }

    /** The last bare percent after a plus or minus. 80 - 15% is 79.85 here, not a discount, so it needs a word. */
    fun addedPercent(expression: String): Double? = Regex("(?<=[0-9.)!%πes])[+−-]([0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)%(?=[+−)-]|$)")
        .findAll(expression).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()

    /** The simplest fraction equal to [value] up to rounding noise, with a denominator from 2 to [maxDenominator], if any. */
    fun fraction(value: Double, maxDenominator: Long = 1000): Pair<Long, Long>? {
        if (!value.isFinite() || abs(value) > 1e6 || value == floor(value)) return null
        // 1000000÷7−142857 carries the rounding of the larger number. A decimal typed with ten digits still stays a decimal.
        val noise = maxOf(2e-11, 4 * Math.ulp(value))
        var h0 = 0L; var h1 = 1L; var k0 = 1L; var k1 = 0L
        var x = abs(value)
        repeat(40) {
            val a = floor(x).toLong()
            val h2 = a * h1 + h0; val k2 = a * k1 + k0
            if (k2 > maxDenominator) return null
            h0 = h1; h1 = h2; k0 = k1; k1 = k2
            if (abs(abs(value) - h1.toDouble() / k1) < noise) return ((if (value < 0) -h1 else h1) to k1).takeIf { h1 != 0L && k1 > 1 }
            val rest = x - a
            if (rest < 1e-12) return null
            x = 1 / rest
        }
        return null
    }
}
