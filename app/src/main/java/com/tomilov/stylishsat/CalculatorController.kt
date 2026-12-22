package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.Calculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A finished calculation. [ans] is what "ans" meant inside [expression]. */
data class CalculatorLine(val expression: String, val value: Double, val ans: Double)

/** The calculator's working state for this app session. Not persisted and never an answer. */
data class CalculatorState(
    val expression: String = "",
    val history: List<CalculatorLine> = emptyList(),
    val angle: Calculator.Angle = Calculator.Angle.DEG,
    val ans: Double = 0.0,
    val second: Boolean = false,
    /** [ans] is the result of [expression], which is then the first line of [history]. */
    val evaluated: Boolean = false,
    /** "=" could not read [expression]. */
    val rejected: Boolean = false,
)

class CalculatorController {
    private val calculatorState = MutableStateFlow(CalculatorState())
    val state = calculatorState.asStateFlow()

    /** Calculator keypad input. Evaluation is deterministic and local; nothing is saved or marked. */
    fun key(key: String) {
        calculatorState.update { calc ->
            when (key) {
                "AC" -> calc.edit("")
                "⌫" -> calc.reopened().let { it.edit(calculatorBackspace(it.expression)) }
                "2nd" -> calc.copy(second = !calc.second)
                // A result belongs to the unit it was computed in, so the expression is open again under the new one.
                "DEG" -> calc.reopened().copy(rejected = false,
                    angle = if (calc.angle == Calculator.Angle.DEG) Calculator.Angle.RAD else Calculator.Angle.DEG)
                "=" -> if (calc.evaluated || calc.expression.isEmpty()) calc else equals(calc)
                else -> calc.edit(when {
                    !calc.evaluated -> calc.expression
                    key.first() in "+−×÷^!%E" -> "ans"
                    else -> ""
                } + key).copy(second = false)
            }
        }
    }

    /** The evaluator is strict about brackets; the ones left open at the end are closed here, where the learner sees it. */
    private fun equals(calc: CalculatorState): CalculatorState {
        val complete = calc.expression + ")".repeat((calc.expression.count { it == '(' } - calc.expression.count { it == ')' }).coerceAtLeast(0))
        return when (val result = Calculator.evaluate(complete, calc.angle, calc.ans)) {
            is Calculator.Result.Value -> {
                val line = CalculatorLine(complete, result.value, calc.ans)
                val repeated = calc.history.firstOrNull()?.let { it.expression == complete && it.value == result.value } == true
                calc.copy(expression = complete, ans = result.value, evaluated = true, rejected = false,
                    history = (listOf(line) + calc.history.drop(if (repeated) 1 else 0)).take(6))
            }
            is Calculator.Result.Error -> calc.copy(rejected = true)
        }
    }

    private fun CalculatorState.edit(expression: String) = copy(expression = expression, evaluated = false, rejected = false)

    private fun CalculatorState.reopened() = if (evaluated) opened(history.first()) else this

    /** An "ans" inside the expression keeps the value it was evaluated with. */
    private fun CalculatorState.opened(line: CalculatorLine) =
        edit(line.expression).copy(ans = if ("ans" in line.expression) line.ans else ans)

    /** A function name and its bracket, or "ans", are deleted as one key. */
    private fun calculatorBackspace(expression: String): String =
        Regex("(asin|acos|atan|sin|cos|tan|ln|log|abs)\\($|ans$").find(expression)?.let { expression.removeRange(it.range) } ?: expression.dropLast(1)

    /** Puts an earlier expression back for correction. */
    fun restore(line: CalculatorLine) = calculatorState.update { it.opened(line) }

    /** Reuses an earlier result. After a digit, bracket or constant it multiplies instead of extending the number. */
    fun insert(value: Double) = calculatorState.update {
        val before = if (it.evaluated) "" else it.expression
        val number = Calculator.format(value, 15).replace('-', '−')
        it.edit(before + (if (Regex("[0-9.)!%πes]$").containsMatchIn(before)) "×" else "") + if (value < 0) "($number)" else number)
    }
}
