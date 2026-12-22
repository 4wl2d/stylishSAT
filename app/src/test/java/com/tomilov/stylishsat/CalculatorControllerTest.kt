package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.Calculator
import com.tomilov.stylishsat.domain.Calculator.Angle
import org.junit.Assert.*
import org.junit.Test

class CalculatorControllerTest {
    private val calculator = CalculatorController()
    private val state get() = calculator.state.value
    private val shown: Double get() = (Calculator.evaluate(state.expression, state.angle, state.ans) as Calculator.Result.Value).value

    private fun press(vararg keys: String) = keys.forEach(calculator::key)
    private fun result(vararg keys: String): Double { press(*keys, "="); assertTrue(state.evaluated); return state.ans }

    @Test fun everyOperatorContinuesFromTheResult() {
        assertEquals(7.0, result("3", "+", "4"), 0.0)
        press("2nd", "^2")
        assertEquals("ans^2", state.expression)
        assertEquals(49.0, result(), 0.0)
        press("!")
        assertEquals("ans!", state.expression)
        press("AC")
        result("5")
        assertEquals(5000.0, result("E", "3"), 0.0)
        // A digit or a function starts a new expression.
        press("8")
        assertEquals("8", state.expression)
    }

    @Test fun changingTheAngleUnitNeverRelabelsAnOldResult() {
        assertEquals(0.5, result("sin(", "3", "0", ")"), 0.0)
        press("DEG")
        assertEquals(Angle.RAD, state.angle)
        assertFalse(state.evaluated)
        assertEquals("sin(30)", state.expression)
        assertEquals(Math.sin(30.0), shown, 1e-12)
        press("DEG")
        assertEquals(0.5, shown, 0.0)
    }

    @Test fun equalsClosesBracketsAndShowsTheCompletedExpression() {
        assertEquals(0.5, result("sin(", "3", "0"), 0.0)
        assertEquals("sin(30)", state.expression)
        assertEquals("sin(30)", state.history.single().expression)
        press("AC")
        assertEquals(12.0, result("(", "1", "+", "√", "(", "9", ")", ")", "×", "(", "3"), 0.0)
        assertEquals("(1+√(9))×(3)", state.expression)
    }

    @Test fun anExpressionThatCannotBeReadIsKeptAndNamed() {
        press("5", "+", "(", "=")
        assertTrue(state.rejected)
        assertFalse(state.evaluated)
        assertEquals("5+(", state.expression)
        assertTrue(state.history.isEmpty())
        press("2")
        assertFalse(state.rejected)
        assertEquals(7.0, result(), 0.0)
        press("AC", "=")
        assertFalse(state.rejected)
    }

    @Test fun repeatedEqualsAddsNothingToTheHistory() {
        result("5", "+", "1")
        press("=", "=", "=")
        assertEquals(listOf("5+1"), state.history.map { it.expression })
        result("5", "+", "1")
        assertEquals(1, state.history.size)
        result("+", "1")
        assertEquals(listOf("ans+1", "5+1"), state.history.map { it.expression })
        repeat(9) { result("$it", "+", "1") }
        assertEquals(6, state.history.size)
    }

    @Test fun deleteReturnsToTheExpressionBehindAResult() {
        result("1", "2", "+", "3", "4")
        press("⌫")
        assertEquals("12+3", state.expression)
        assertFalse(state.evaluated)
        press("5")
        assertEquals(47.0, result(), 0.0)
        // Inside the expression "ans" still means what it meant when the result was shown.
        assertEquals(94.0, result("×", "2"), 0.0)
        press("⌫", "3")
        assertEquals("ans×3", state.expression)
        assertEquals(141.0, shown, 0.0)
    }

    @Test fun functionNamesAreDeletedAsOneKey() {
        press("2", "asin(", "⌫")
        assertEquals("2", state.expression)
        press("+", "ans", "⌫", "⌫")
        assertEquals("2", state.expression)
    }

    @Test fun aRecentResultKeepsItsPrecisionAndNeverGluesDigits() {
        result("1", "÷", "3")
        press("AC")
        calculator.insert(state.history.first().value)
        assertEquals("0.333333333333333", state.expression)
        assertEquals(1.0, result("×", "3"), 1e-12)
        assertEquals("1", Calculator.format(state.ans))
        press("AC", "1", "2")
        calculator.insert(15.0)
        assertEquals("12×15", state.expression)
        press("AC", "2", "π")
        calculator.insert(4.0)
        assertEquals("2π×4", state.expression)
        press("AC", "2", "+")
        calculator.insert(-3.0)
        assertEquals("2+(−3)", state.expression)
        assertEquals(-1.0, result(), 0.0)
        calculator.insert(8.0)
        assertEquals("8", state.expression)
        press("AC")
        calculator.insert(-3.0)
        assertEquals(9.0, result("^2"), 0.0)
        press("AC")
        // What the display rounds, the reused value does not: 2^35 − 2^35 is zero.
        result("2", "^", "3", "5")
        result("2", "^", "3", "5", "−", "1")
        press("2", "^", "3", "5", "−")
        calculator.insert(state.history[1].value)
        assertEquals(0.0, result(), 0.0)
        press("AC")
        calculator.insert(0.1 + 0.2)
        assertEquals("0.3", state.expression)
    }

    @Test fun aRecentExpressionCanBeCorrected() {
        result("5")
        result("×", "2")
        val line = state.history.first()
        result("8", "−", "1")
        calculator.restore(line)
        assertEquals("ans×2", state.expression)
        assertEquals(10.0, shown, 0.0)
        assertFalse(state.evaluated)
        press("⌫", "3")
        assertEquals(15.0, result(), 0.0)
    }
}
