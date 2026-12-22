package com.tomilov.stylishsat.domain

import com.tomilov.stylishsat.domain.Calculator.Angle
import com.tomilov.stylishsat.domain.Calculator.Reason
import com.tomilov.stylishsat.domain.Calculator.Result
import org.junit.Assert.*
import org.junit.Test

class WorkingToolsTest {
    private fun value(expression: String, angle: Angle = Angle.DEG, ans: Double = 0.0): Double =
        (Calculator.evaluate(expression, angle, ans) as Result.Value).value

    private fun error(expression: String, angle: Angle = Angle.DEG): Reason = (Calculator.evaluate(expression, angle) as Result.Error).reason

    @Test fun arithmeticFollowsConventionalPrecedence() {
        assertEquals(14.0, value("2+3×4"), 0.0)
        assertEquals(20.0, value("(2+3)*4"), 0.0)
        assertEquals(-4.0, value("-2^2"), 0.0)
        assertEquals(512.0, value("2^3^2"), 0.0)
        assertEquals(0.5, value("2^-1"), 0.0)
        assertEquals(2.0, value("8÷4"), 0.0)
        assertEquals(-1.0, value("3−4"), 0.0)
        assertEquals(0.3, value("0.1+0.2"), 1e-15)
        assertEquals(1500.0, value("1.5E3"), 0.0)
    }

    @Test fun implicitMultiplicationConstantsAndAnswerRecall() {
        assertEquals(2 * Math.PI, value("2π"), 1e-12)
        assertEquals(12.0, value("3(4)"), 0.0)
        assertEquals(6.0, value("(2)(3)"), 0.0)
        assertEquals(1.0, value("2sin(30)"), 1e-12)
        assertEquals(Math.E * Math.E, value("e^2"), 1e-12)
        assertEquals(10.0, value("ans+3", ans = 7.0), 0.0)
        assertEquals(120.0, value("5!"), 0.0)
        assertEquals(0.25, value("25%"), 0.0)
        assertEquals(7.0, value("√4+5"), 0.0)
        assertEquals(3.0, value("√(4+5)"), 0.0)
    }

    @Test fun trigonometryRespectsTheAngleMode() {
        assertEquals(0.5, value("sin(30)"), 0.0)
        assertEquals(0.5, value("cos(60)"), 0.0)
        assertEquals(1.0, value("tan(45)"), 1e-12)
        assertEquals(30.0, value("asin(0.5)"), 1e-9)
        assertEquals(1.0, value("sin(pi/2)", Angle.RAD), 1e-12)
        assertEquals(Math.PI / 4, value("atan(1)", Angle.RAD), 1e-12)
        assertEquals(2.0, value("log(100)"), 1e-12)
        assertEquals(1.0, value("ln(e)"), 1e-12)
        assertEquals(5.0, value("abs(-5)"), 0.0)
    }

    @Test fun errorsAreNamedInsteadOfShowingNonsense() {
        assertEquals(Reason.DIVIDE_BY_ZERO, error("1/0"))
        assertEquals(Reason.DOMAIN, error("√-4"))
        assertEquals(Reason.DOMAIN, error("ln(0)"))
        assertEquals(Reason.DOMAIN, error("asin(2)"))
        assertEquals(Reason.DOMAIN, error("tan(90)"))
        assertEquals(Reason.DOMAIN, error("2.5!"))
        assertEquals(Reason.DOMAIN, error("(-8)^(1/3)"))
        assertEquals(Reason.OVERFLOW, error("171!"))
        listOf("", "2+", "(1+2", "1+2)", "sin 30", "x+1", "3..4", "*2").forEach { assertEquals(it, Reason.SYNTAX, error(it)) }
    }

    @Test fun resultsAreShownReadablyWithAnExactFractionWhenOneExists() {
        assertEquals("0.3333333333", Calculator.format(1.0 / 3))
        assertEquals("0.3", Calculator.format(0.1 + 0.2))
        assertEquals("1500", Calculator.format(1500.0))
        assertEquals("-2.5", Calculator.format(-2.5))
        assertEquals(1L to 3L, Calculator.fraction(1.0 / 3))
        assertEquals(-3L to 4L, Calculator.fraction(-0.75))
        assertEquals(22L to 7L, Calculator.fraction(22.0 / 7))
        assertNull(Calculator.fraction(Math.PI))
        assertNull(Calculator.fraction(4.0))
    }

    @Test fun wholeResultsKeepEveryDigit() {
        assertEquals("34359738368", Calculator.format(value("2^35")))
        assertEquals("12345654321", Calculator.format(value("111111×111111")))
        assertEquals("80779853376", Calculator.format(value("123456×654321")))
        assertEquals("10000000001", Calculator.format(value("10^10+1")))
        assertEquals("999999999999999", Calculator.format(999_999_999_999_999.0))
        // Digits before the point are never rounded away either.
        assertEquals("12345678902", Calculator.format(12_345_678_901.5))
        assertEquals("1.152921505E18", Calculator.format(value("2^60")).replace("+", ""))
        assertEquals("1E-10", Calculator.format(1e-10))
    }

    @Test fun neighbouringNamesMultiply() {
        assertEquals(Math.PI / 2, value("πsin(30)"), 1e-12)
        assertEquals(Math.PI, value("2πsin(30)"), 1e-12)
        assertEquals(Math.PI * Math.E, value("πe"), 1e-12)
        assertEquals(Math.PI * Math.E, value("eπ"), 1e-12)
        assertEquals(3 * Math.PI, value("ansπ", ans = 3.0), 1e-12)
        assertEquals(3 * Math.PI, value("πans", ans = 3.0), 1e-12)
        assertEquals(Math.PI * Math.log(2.0), value("πln(2)"), 1e-12)
        assertEquals(Math.E * 30, value("easin(0.5)"), 1e-9)
        listOf("x+1", "πx", "sinπ", "cose(2)").forEach { assertEquals(it, Reason.SYNTAX, error(it)) }
    }

    @Test fun capitalEIsAlwaysAPowerOfTen() {
        assertEquals(5000.0, value("5E3"), 0.0)
        assertEquals(0.05, value("5E−2"), 0.0)
        assertEquals(2000.0, value("(2)E3"), 0.0)
        assertEquals(0.3, value("(3)E−1"), 0.0)
        assertEquals(5000.0, value("ansE3", ans = 5.0), 0.0)
        assertEquals(1000 * Math.PI, value("πE3"), 1e-9)
        assertEquals(500.0, value("sin(30)E3"), 1e-9)
        assertEquals(4000.0, value("√(16)E3"), 1e-9)
        assertEquals(6.0, value("√(9)!"), 0.0)
        // An unfinished or fractional power is not quietly read as Euler's number or a product.
        listOf("E3", "E", "5E", "5E−", "5+E3", "(2)E", "5E3.5").forEach { assertEquals(it, Reason.SYNTAX, error(it)) }
    }

    @Test fun binaryResidueIsNotShownAsAResult() {
        listOf("0.3−0.1−0.2", "1.1×1.1−1.21", "√2×√2−2", "0.1+0.2−0.3").forEach { assertEquals(it, 0.0, value(it), 0.0) }
        assertEquals(Reason.DIVIDE_BY_ZERO, error("1÷(0.3−0.1−0.2)"))
        // Small but real differences stay.
        assertEquals(1e-10, value("1−0.9999999999"), 1e-16)
        assertEquals(1e-10, value("1E−10"), 0.0)
        assertEquals(1e-10, value("1E−10+0"), 0.0)
        assertEquals(1e-13, value("1+1E−13−1"), 1e-15)
        assertEquals("Whole numbers leave no residue to remove", 1.0, value("(10^15+1)−10^15"), 0.0)
    }

    @Test fun undefinedValuesAreNamedInBothAngleUnits() {
        assertEquals(Reason.DIVIDE_BY_ZERO, error("0^−1"))
        assertEquals(Reason.DOMAIN, error("tan(π÷2)", Angle.RAD))
        assertEquals(Reason.DOMAIN, error("tan(−3π÷2)", Angle.RAD))
        assertEquals(Reason.DOMAIN, error("tan(270)"))
        assertEquals(1.0, value("tan(π÷4)", Angle.RAD), 1e-12)
        assertEquals(0.0, value("tan(π)", Angle.RAD), 0.0)
    }

    @Test fun fractionsAppearOnlyWhenTheySaySomething() {
        assertNull(Calculator.fraction(value("asin(0.5)")))
        assertNull(Calculator.fraction(value("0.07×100")))
        assertNull(Calculator.fraction(value("0.5^40")))
        assertNull(Calculator.fraction(0.0))
        // What is left of a larger number carries its rounding.
        assertEquals(1L to 3L, Calculator.fraction(value("100000÷3−33333")))
        assertEquals(1L to 7L, Calculator.fraction(value("1000000÷7−142857")))
        // A rounded decimal is close to one third but is not one third.
        assertNull(Calculator.fraction(0.3333333333))
        for (denominator in 2L..1000L) for (numerator in listOf(1L, 7L, denominator - 1, 12_345L)) {
            val divisor = numerator.toBigInteger().gcd(denominator.toBigInteger()).toLong()
            val expected = (numerator / divisor to denominator / divisor).takeIf { it.second > 1 }
            assertEquals("$numerator/$denominator", expected, Calculator.fraction(numerator.toDouble() / denominator))
        }
    }

    @Test fun aResultBecomesAnAnswerThatCanBeMarked() {
        assertEquals("3.2", Calculator.answer(value("16÷5")))
        assertEquals("2/15", Calculator.answer(value("2÷15")))
        assertEquals("-1/3", Calculator.answer(value("−1÷3")))
        assertEquals("0.3", Calculator.answer(value("0.1+0.2")))
        assertEquals("30", Calculator.answer(value("asin(0.5)")))
        assertEquals("1.414213562", Calculator.answer(value("√2")))
        assertNull(Calculator.answer(value("2^60")))
        assertNull(Calculator.answer(1e-12))
    }

    @Test fun percentStaysAPlainHundredthAndSaysSoAfterPlusOrMinus() {
        assertEquals(79.85, value("80−15%"), 1e-12)
        assertEquals(20.0, value("200×10%"), 1e-12)
        assertEquals(15.0, Calculator.addedPercent("80−15%")!!, 0.0)
        assertEquals(7.5, Calculator.addedPercent("200+7.5%")!!, 0.0)
        assertEquals(10.0, Calculator.addedPercent("(1+10%)×80")!!, 0.0)
        listOf("25%", "−15%", "200×10%", "5+(10%)", "80−15", "2×−15%", "80−15%×3", "80−15%!").forEach { assertNull(it, Calculator.addedPercent(it)) }
    }

    @Test fun sentencesCoverTheWholePassageForHighlighting() {
        val text = "A. Plants cannot walk. Wind carries seeds!\n\nB. \"Ants help,\" she said. Dr. Olsen agreed."
        val ranges = Passages.sentences(text)
        assertEquals(text, ranges.joinToString("") { text.substring(it) })
        assertTrue(ranges.any { text.substring(it) == "Plants cannot walk. " })
        assertTrue(ranges.any { text.substring(it).startsWith("Wind carries seeds!") })
        assertTrue(ranges.all { !it.isEmpty() })
        assertEquals(emptyList<IntRange>(), Passages.sentences(""))
    }
}
