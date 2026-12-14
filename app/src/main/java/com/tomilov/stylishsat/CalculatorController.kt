package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.Calculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The calculator's working state for this app session. Not persisted and never an answer. */
data class CalculatorState(
    val expression: String = "",
    val history: List<String> = emptyList(),
    val angle: Calculator.Angle = Calculator.Angle.DEG,
    val ans: Double = 0.0,
    val second: Boolean = false,
    val evaluated: Boolean = false,
)

class CalculatorController {
    private val calculatorState = MutableStateFlow(CalculatorState())
    val state = calculatorState.asStateFlow()

    /** Calculator keypad input. Evaluation is deterministic and local; nothing is saved or marked. */
    fun key(key: String) {
        calculatorState.update { calc ->
            val operators = setOf("+", "−", "×", "÷", "^", "!", "%")
            when (key) {
                "AC" -> calc.copy(expression = "", evaluated = false)
                "⌫" -> calc.copy(expression = if (calc.evaluated) "" else calculatorBackspace(calc.expression), evaluated = false)
                "2nd" -> calc.copy(second = !calc.second)
                "DEG" -> calc.copy(angle = if (calc.angle == Calculator.Angle.DEG) Calculator.Angle.RAD else Calculator.Angle.DEG)
                "=" -> when (val result = Calculator.evaluate(calc.expression, calc.angle, calc.ans)) {
                    is Calculator.Result.Value -> calc.copy(ans = result.value, evaluated = true,
                        history = (listOf("${calc.expression} = ${Calculator.format(result.value)}") + calc.history).take(6))
                    is Calculator.Result.Error -> calc
                }
                else -> {
                    val base = when {
                        !calc.evaluated -> calc.expression
                        key in operators -> "ans"
                        else -> ""
                    }
                    calc.copy(expression = base + key, evaluated = false, second = false)
                }
            }
        }
    }

    /** A function name and its bracket, or "ans", are deleted as one key. */
    private fun calculatorBackspace(expression: String): String =
        Regex("(asin|acos|atan|sin|cos|tan|ln|log|abs)\\($|ans$").find(expression)?.let { expression.removeRange(it.range) } ?: expression.dropLast(1)

    fun insert(text: String) = calculatorState.update { it.copy(expression = (if (it.evaluated) "" else it.expression) + text, evaluated = false) }
}
