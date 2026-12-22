package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomilov.stylishsat.CalculatorController
import com.tomilov.stylishsat.CalculatorState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

private val keypad = listOf(
    listOf("2nd", "DEG", "(", ")", "⌫"),
    listOf("sin", "cos", "tan", "ln", "log"),
    listOf("√", "^", "!", "%", "÷"),
    listOf("7", "8", "9", "π", "×"),
    listOf("4", "5", "6", "e", "−"),
    listOf("1", "2", "3", "ans", "+"),
    listOf("0", ".", "E", "AC", "="),
)

/** The same keys in five rows for a phone in landscape. */
private val wideKeypad = listOf(
    listOf("2nd", "DEG", "(", ")", "π", "AC", "⌫"),
    listOf("sin", "cos", "tan", "7", "8", "9", "÷"),
    listOf("ln", "log", "√", "4", "5", "6", "×"),
    listOf("^", "!", "%", "1", "2", "3", "−"),
    listOf("e", "E", "ans", "0", ".", "=", "+"),
)

/**
 * A bundled scientific calculator. It only computes: nothing typed here is marked, and a result becomes an answer
 * only through [useResult]. [question] and [clock] repeat what the sheet covers.
 */
@Composable
fun CalculatorSheet(vm: StudyViewModel, l: Language, question: String? = null, clock: (@Composable () -> Unit)? = null,
    useResult: ((String) -> Unit)? = null, dismiss: () -> Unit) {
    val window = studyWindow
    StudySheet(dismiss, scroll = false) { CalculatorPanel(vm.calculator, window, l, question, clock, useResult) }
}

@Composable
internal fun ColumnScope.CalculatorPanel(controller: CalculatorController, window: StudyWindow, l: Language, question: String?,
    clock: (@Composable () -> Unit)?, useResult: ((String) -> Unit)?) {
    val calc by controller.state.collectAsStateWithLifecycle()
    val shown = remember(calc) {
        when {
            calc.evaluated -> Calculator.Result.Value(calc.ans)
            calc.expression.isEmpty() -> null
            else -> Calculator.evaluate(calc.expression, calc.angle, calc.ans)
        }
    }
    @Composable fun Working() {
        ToolHeader(l.label("Calculator", "Калькулятор"), clock, if (calc.angle == Calculator.Angle.DEG) l.label("degrees", "градусы") else l.label("radians", "радианы"))
        question?.let { ToolQuestion(it, window, l) }
        Display(calc, shown, l)
    }
    @Composable fun Results() {
        (shown as? Calculator.Result.Value)?.let { ResultActions(it.value, l, useResult) }
        History(calc, controller, l)
        Text(l.label("Digital SAT Math allows a calculator on every question. Nothing here is checked, and nothing is saved until you use it in your answer.",
            "В Digital SAT Math калькулятор разрешён на всех вопросах. Результат не проверяется и не сохраняется, пока вы не вставите его в ответ."), style = StudyType.Small, color = Study.colors.inkSoft)
    }
    @Composable fun Scrolling(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
        Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    when {
        window.short && window.twoPane -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Scrolling(Modifier.weight(1f)) { Working(); Results() }
            Scrolling(Modifier.width(340.dp)) { Keypad(wideKeypad, false, calc, l, controller::key) }
        }
        // The question and the display stay in place unless large text or a split screen leaves the keys no room.
        window.height / LocalDensity.current.fontScale >= 400.dp -> {
            Working()
            Scrolling(Modifier.weight(1f, fill = false)) { Keypad(keypad, window.roomy, calc, l, controller::key); Results() }
        }
        else -> Scrolling(Modifier.weight(1f, fill = false)) { Working(); Keypad(keypad, false, calc, l, controller::key); Results() }
    }
}

@Composable
private fun Display(calc: CalculatorState, shown: Calculator.Result?, l: Language) {
    val c = Study.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.raised).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(calc.expression.ifEmpty { " " }, style = StudyType.Mono.copy(fontSize = 20.sp, lineHeight = 26.sp), color = c.ink, textAlign = TextAlign.End, maxLines = 3)
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Percent is a plain hundredth here, unlike the discount key of a phone calculator.
            val percent = Calculator.addedPercent(calc.expression)?.takeIf { shown is Calculator.Result.Value }
            Text(percent?.let { "${Calculator.format(it)}% = ${Calculator.format(it / 100)}" }.orEmpty(), Modifier.weight(1f), style = StudyType.Small, color = c.inkSoft)
            Text(when (shown) {
                is Calculator.Result.Value -> "= " + Calculator.format(shown.value) + (Calculator.fraction(shown.value)?.let { " (${it.first}/${it.second})" } ?: "")
                is Calculator.Result.Error -> when (shown.reason) {
                    Calculator.Reason.SYNTAX -> if (calc.rejected) l.label("Check the expression", "Проверьте выражение") else "…"
                    Calculator.Reason.DIVIDE_BY_ZERO -> l.label("Cannot divide by zero", "На ноль делить нельзя")
                    Calculator.Reason.DOMAIN -> l.label("Outside the function's domain", "Вне области определения")
                    Calculator.Reason.OVERFLOW -> l.label("Too large", "Слишком большое число")
                }
                null -> ""
            }, Modifier.semantics { if (calc.evaluated || calc.rejected) liveRegion = LiveRegionMode.Polite },
                style = if (shown is Calculator.Result.Error) StudyType.Small.copy(lineHeight = 30.sp)
                    else StudyType.Mono.copy(fontSize = if (calc.evaluated) 26.sp else 16.sp, lineHeight = 30.sp),
                color = if (calc.rejected) c.warn else if (calc.evaluated) c.ink else c.inkSoft, textAlign = TextAlign.End)
        }
    }
}

@Composable
private fun Keypad(rows: List<List<String>>, roomy: Boolean, calc: CalculatorState, l: Language, press: (String) -> Unit) {
    val c = Study.colors
    val gap = if (roomy) 6.dp else 4.dp
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { key ->
                    val inverse = calc.second && key in setOf("sin", "cos", "tan")
                    val square = calc.second && key == "√"
                    val label = when {
                        key == "DEG" -> if (calc.angle == Calculator.Angle.DEG) "DEG" else "RAD"
                        inverse -> "a$key"
                        square -> "x²"
                        else -> key
                    }
                    val input = when {
                        square -> "^2"
                        key in setOf("sin", "cos", "tan", "ln", "log") -> "$label("
                        else -> key
                    }
                    val tone = when (key) { "=" -> c.ink; "AC", "⌫", "2nd", "DEG" -> c.sunken; else -> c.raised }
                    Box(Modifier.weight(1f).height(if (roomy) 48.dp else 44.dp).tapSurface(RoundedCornerShape(12.dp), if (key == "2nd" && calc.second) c.marker else tone,
                        border = BorderStroke(1.dp, c.line)) { press(input) }
                        .semantics { contentDescription = keyDescription(label, l); if (key == "2nd") selected = calc.second }.padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = StudyType.Mono, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(9.sp, 16.sp, 1.sp),
                            color = if (key == "=") c.paper else if (key == "2nd" && calc.second) c.onMarker else c.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultActions(value: Double, l: Language, useResult: ((String) -> Unit)?) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CopyButton(Calculator.format(value), l)
        val answer = Calculator.answer(value)
        if (useResult != null && answer != null) StudyButton(l.label("Use result", "Вставить в ответ"), { useResult(answer) }, tone = Tone.Ink, compact = true)
    }
}

/** An earlier line gives back its expression for correction or its result for the next calculation. */
@Composable
private fun History(calc: CalculatorState, controller: CalculatorController, l: Language) {
    if (calc.history.isEmpty()) return
    val c = Study.colors
    Column {
        Text(l.label("Recent: tap an expression to edit it or a result to insert it.", "Недавние: нажмите выражение, чтобы изменить его, или результат, чтобы вставить."),
            style = StudyType.Small, color = c.inkSoft)
        calc.history.forEach { line ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val style = StudyType.Mono.copy(fontSize = 13.sp)
                Box(Modifier.weight(1f).tapSurface(RoundedCornerShape(10.dp), c.paper, onClickLabel = l.label("Edit", "Изменить")) { controller.restore(line) }
                    .heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
                    Text(line.expression, style = style, color = c.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.tapSurface(RoundedCornerShape(10.dp), c.paper, onClickLabel = l.label("Insert", "Вставить")) { controller.insert(line.value) }
                    .heightIn(min = 44.dp).widthIn(min = 44.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterEnd) {
                    Text("= " + Calculator.format(line.value), style = style, color = c.ink)
                }
            }
        }
    }
}

private fun keyDescription(key: String, l: Language) = when (key) {
    "⌫" -> l.label("Delete", "Удалить")
    "AC" -> l.label("Clear", "Очистить")
    "√" -> l.label("Square root", "Квадратный корень")
    "x²" -> l.label("Square", "Квадрат")
    "^" -> l.label("Power", "Степень")
    "!" -> l.label("Factorial", "Факториал")
    "." -> l.label("Decimal point", "Десятичная точка")
    "π" -> "pi"
    "E" -> l.label("Times ten to the power", "Умножить на десять в степени")
    "ans" -> l.label("Last answer", "Последний результат")
    "2nd" -> l.label("Inverse functions", "Обратные функции")
    "DEG", "RAD" -> l.label("Angle unit $key", "Единица угла $key")
    else -> key
}
