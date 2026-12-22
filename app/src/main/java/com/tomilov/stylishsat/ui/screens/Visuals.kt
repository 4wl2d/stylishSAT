package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

private fun number(value: Double): String = if (value % 1 == 0.0) "${value.toLong()}" else "%.1f".format(java.util.Locale.ROOT, value)

/** One value the way it is read aloud: "Pears, 2024: 30%". */
internal fun chartValue(chart: ChartData, series: ChartSeries, index: Int): String {
    val value = number(series.values.getOrNull(index) ?: 0.0)
    return "${series.name}, ${chart.labels[index]}: $value" + (if (chart.unit.isEmpty() || chart.unit.startsWith("%")) "" else " ") + chart.unit
}

/** Widths of number columns and the like, which have to grow with the text inside them. */
@Composable
private fun textWidth(value: Int): Dp = with(LocalDensity.current) { value.sp.toDp() }

/** Series shades plus a second cue (dash, marker or number), so colour never carries meaning alone. */
@Composable
private fun seriesShades(): List<Color> {
    val c = Study.colors
    return listOf(c.ink, c.good, c.warn, c.inkSoft, c.bad, c.inkFaint)
}

/** Task 1 visuals: bar, line, pie and table views of the same labelled data. */
@Composable
fun Chart(chart: ChartData, l: Language) {
    val c = Study.colors
    Block {
        Text(chart.title, style = StudyType.Strong, color = c.ink)
        Meta(if (chart.kind == ChartKind.PIE) "${chart.yLabel} (${chart.unit})" else "${chart.xLabel}, ${chart.yLabel} (${chart.unit})")
        when (chart.kind) {
            ChartKind.BAR -> BarChart(chart)
            ChartKind.LINE -> { LineChart(chart); Legend(chart.series.map { it.name }, lines = true) }
            ChartKind.PIE -> PieCharts(chart)
            ChartKind.TABLE -> DataTable(chart)
        }
        if (chart.kind != ChartKind.TABLE) {
            Disclosure(l.label("Values as a table", "Значения таблицей"), null) { DataTable(chart) }
        }
    }
}

@Composable
private fun Legend(names: List<String>, lines: Boolean) {
    if (names.size < 2) return
    val c = Study.colors
    val shades = seriesShades()
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        names.forEachIndexed { index, name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(width = 22.dp, height = 10.dp)) {
                    val color = shades[index % shades.size]
                    if (lines) {
                        drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(),
                            pathEffect = dash(index, this), cap = StrokeCap.Round)
                        marker(index, Offset(size.width / 2, size.height / 2), color, 3.dp.toPx())
                    } else drawRoundRect(color, cornerRadius = CornerRadius(3.dp.toPx()))
                }
                Spacer(Modifier.width(6.dp))
                // The number stands beside every bar of the series, so shades are not the only link.
                Text(if (lines) name else "${index + 1}. $name", style = StudyType.Small, color = c.ink)
            }
        }
    }
}

@Composable
private fun BarChart(chart: ChartData) {
    val c = Study.colors
    val maximum = chart.series.flatMap { it.values }.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val shades = seriesShades()
    Legend(chart.series.map { it.name }, lines = false)
    chart.labels.forEachIndexed { index, label ->
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, style = StudyType.Strong.copy(fontSize = 14.sp), color = c.ink)
            chart.series.forEachIndexed { seriesIndex, series ->
                val value = series.values.getOrNull(index) ?: 0.0
                val spoken = chartValue(chart, series, index)
                // The bar alone would be announced as a share of the longest bar.
                Row(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically) {
                    if (chart.series.size > 1) Text("${seriesIndex + 1}", Modifier.width(textWidth(16)), style = StudyType.Mono.copy(fontSize = 12.sp), color = c.ink)
                    Bar((value / maximum).toFloat(), Modifier.weight(1f), color = shades[seriesIndex % shades.size], height = 10.dp)
                    Text(number(value), Modifier.width(textWidth(56)).padding(start = 8.dp), style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
                }
            }
        }
    }
}

private fun dash(index: Int, scope: DrawScope): PathEffect? = with(scope) {
    when (index % 3) {
        0 -> null
        1 -> PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
        else -> PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))
    }
}

private fun DrawScope.marker(index: Int, at: Offset, color: Color, radius: Float) {
    when (index % 3) {
        0 -> drawCircle(color, radius, at)
        1 -> drawRect(color, Offset(at.x - radius, at.y - radius), Size(radius * 2, radius * 2))
        else -> drawPath(Path().apply {
            moveTo(at.x, at.y - radius * 1.2f); lineTo(at.x + radius * 1.2f, at.y + radius); lineTo(at.x - radius * 1.2f, at.y + radius); close()
        }, color)
    }
}

/** Round the axis top to 1, 2, 2.5 or 5 × a power of ten. */
private fun niceCeiling(value: Double): Double {
    if (value <= 0) return 1.0
    val magnitude = 10.0.pow(kotlin.math.floor(log10(value)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * magnitude >= value }
    return step * magnitude
}

@Composable
private fun LineChart(chart: ChartData) {
    val c = Study.colors
    val shades = seriesShades()
    val measurer = rememberTextMeasurer()
    val top = niceCeiling(chart.series.flatMap { it.values }.maxOrNull() ?: 1.0)
    val labelStyle = StudyType.Mono.copy(fontSize = 10.sp, color = c.inkSoft)
    val description = chart.series.joinToString("; ") { series ->
        series.name + ": " + chart.labels.zip(series.values).joinToString(", ") { (label, value) -> "$label ${number(value)}" }
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.35f).semantics { contentDescription = "${chart.title}. $description" }) {
        // The margins follow the text, so enlarged labels neither leave the chart nor run into the lines.
        val steps = (0..4).map { measurer.measure(number(top * it / 4), labelStyle) }
        val labels = chart.labels.map { measurer.measure(it, labelStyle) }
        val widest = labels.maxOfOrNull { it.size.width } ?: 0
        val overhang = minOf(widest / 2f, size.width / 4)
        val left = maxOf(steps.maxOf { it.size.width } + 12.dp.toPx(), overhang); val right = maxOf(10.dp.toPx(), overhang)
        val bottom = (labels.maxOfOrNull { it.size.height } ?: 0) + 14.dp.toPx(); val topPad = maxOf(10.dp.toPx(), steps.first().size.height / 2f)
        val width = size.width - left - right; val height = size.height - bottom - topPad
        steps.forEachIndexed { step, text ->
            val y = topPad + height - height * step / 4f
            drawLine(c.line, Offset(left, y), Offset(left + width, y), 1.dp.toPx())
            drawText(text, topLeft = Offset(left - text.size.width - 6.dp.toPx(), y - text.size.height / 2f))
        }
        val count = chart.labels.size
        fun x(index: Int) = left + if (count == 1) width / 2 else width * index / (count - 1f)
        // When the labels would touch, every second or third one is enough to read the axis; the table below has them all.
        val every = if (count < 2) 1 else ceil((widest + 4.dp.toPx()) * (count - 1) / width).toInt().coerceAtLeast(1)
        labels.forEachIndexed { index, text ->
            val at = (x(index) - text.size.width / 2f).coerceIn(0f, maxOf(0f, size.width - text.size.width))
            if (index % every == 0) drawText(text, topLeft = Offset(at, topPad + height + 8.dp.toPx()))
        }
        chart.series.forEachIndexed { seriesIndex, series ->
            val color = shades[seriesIndex % shades.size]
            val points = series.values.mapIndexed { index, value -> Offset(x(index), topPad + height - (value / top * height).toFloat()) }
            val path = Path().apply { points.forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) } }
            drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash(seriesIndex, this)))
            points.forEach { marker(seriesIndex, it, color, 3.5.dp.toPx()) }
        }
    }
}

@Composable
private fun PieCharts(chart: ChartData) {
    val c = Study.colors
    val shades = seriesShades()
    val measurer = rememberTextMeasurer()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        chart.series.forEach { series ->
            val total = series.values.sum().takeIf { it > 0 } ?: 1.0
            Text(series.name, style = StudyType.Strong.copy(fontSize = 15.sp), color = c.ink)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(140.dp).semantics {
                    contentDescription = series.name + ": " + chart.labels.zip(series.values).joinToString(", ") { (label, value) -> "$label ${number(value)} ${chart.unit}" }
                }) {
                    var start = -90f
                    val numberStyle = StudyType.Mono.copy(fontSize = 11.sp, color = c.paper)
                    series.values.forEachIndexed { index, value ->
                        val sweep = (value / total * 360).toFloat()
                        drawArc(shades[index % shades.size], start, sweep, useCenter = true)
                        drawArc(c.paper, start, sweep, useCenter = true, style = Stroke(1.5.dp.toPx()))
                        if (sweep > 18f) {
                            val middle = Math.toRadians((start + sweep / 2).toDouble())
                            val radius = size.minDimension * 0.32f
                            val text = measurer.measure("${index + 1}", numberStyle)
                            drawText(text, topLeft = Offset(center.x + (radius * cos(middle)).toFloat() - text.size.width / 2f,
                                center.y + (radius * sin(middle)).toFloat() - text.size.height / 2f))
                        }
                        start += sweep
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    chart.labels.forEachIndexed { index, label ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(shades[index % shades.size]))
                            Spacer(Modifier.width(6.dp))
                            Text("${index + 1}. $label: ${number(series.values[index])}", style = StudyType.Small.copy(fontSize = 13.sp), color = c.ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DataTable(chart: ChartData) {
    val c = Study.colors
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).border(1.dp, c.line, RoundedCornerShape(10.dp))) {
        @Composable fun Cell(text: String, header: Boolean, width: Int, spoken: String = text) = Text(text,
            Modifier.width(textWidth(width)).padding(horizontal = 8.dp, vertical = 7.dp).then(if (header) Modifier else Modifier.semantics { contentDescription = spoken }),
            style = if (header) StudyType.Strong.copy(fontSize = 13.sp) else StudyType.Mono.copy(fontSize = 13.sp), color = c.ink,
            textAlign = if (header) TextAlign.Start else TextAlign.End)
        Row(Modifier.background(c.sunken)) {
            Cell(chart.xLabel, true, 128)
            chart.series.forEach { Cell(it.name, true, 96) }
        }
        chart.labels.forEachIndexed { index, label ->
            Hairline()
            Row {
                Cell(label, true, 128)
                chart.series.forEach { Cell(number(it.values[index]), false, 96, chartValue(chart, it, index)) }
            }
        }
    }
    Meta("${chart.yLabel} (${chart.unit})")
}

/** Short gap labels inside figures: "(14)". */
fun figureLabel(label: String, numbers: Map<String, Int>): String =
    Regex("\\[\\[([^\\]]+)]]").replace(label) { match -> numbers[match.groupValues[1]]?.let { "($it) ……" } ?: "……" }

/** A panel's measured words and the plan they fit into. */
private class DrawnPanel(val plan: FigurePlan, val nodes: Map<String, TextLayoutResult>, val links: Map<FigureLink, TextLayoutResult>)

/** Process diagrams, before/after maps and labelled diagrams drawn from node coordinates. */
@Composable
fun FigureView(figure: Figure, numbers: Map<String, Int> = emptyMap()) {
    val c = Study.colors
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val map = figure.kind == FigureKind.MAP
    Block {
        Text(figure.title, style = StudyType.Strong, color = c.ink)
        figure.panels.forEach { panel ->
            if (panel.title.isNotBlank()) Meta(panel.title, color = c.ink)
            val labels = remember(panel, numbers) { panel.nodes.associate { it.id to figureLabel(it.label, numbers) } }
            val description = remember(panel, labels) {
                panel.nodes.joinToString("; ") { labels.getValue(it.id) } + if (panel.links.isEmpty()) "" else ". " +
                    panel.links.joinToString("; ") { "${labels[it.from]} → ${labels[it.to]}" + if (it.label.isBlank()) "" else " (${it.label})" }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val available = constraints.maxWidth.toFloat()
                val drawn = remember(panel, labels, available, density) {
                    drawPanel(panel, labels, available, if (map) 1.1f else 0.95f, density, measurer)
                }
                val plan = drawn.plan
                Canvas(Modifier.horizontalScroll(rememberScrollState()).size(with(density) { DpSize(plan.width.toDp(), plan.height.toDp()) })
                    .clip(RoundedCornerShape(12.dp)).background(if (map) c.sunken else c.raised)
                    .semantics { contentDescription = "${figure.title}${if (panel.title.isBlank()) "" else ", " + panel.title}: $description" }) {
                    panel.links.zip(plan.arrows).forEach { (link, arrow) ->
                        val end = Offset(arrow.x2, arrow.y2)
                        drawLine(c.inkSoft, Offset(arrow.x1, arrow.y1), end, 2.dp.toPx(), cap = StrokeCap.Round)
                        val angle = atan2(arrow.y2 - arrow.y1, arrow.x2 - arrow.x1)
                        val head = 9.dp.toPx()
                        drawPath(Path().apply {
                            moveTo(end.x, end.y)
                            lineTo(end.x - head * cos(angle - 0.45f), end.y - head * sin(angle - 0.45f))
                            lineTo(end.x - head * cos(angle + 0.45f), end.y - head * sin(angle + 0.45f)); close()
                        }, c.inkSoft)
                        arrow.label?.let { at ->
                            drawRect(if (map) c.sunken else c.raised, Offset(at.left, at.top), Size(at.width, at.height))
                            drawText(drawn.links.getValue(link), c.inkSoft, Offset(at.left, at.top))
                        }
                    }
                    panel.nodes.zip(plan.nodes).forEach { (node, box) ->
                        val corner = Offset(box.left, box.top); val size = Size(box.width, box.height)
                        when (node.shape) {
                            NodeShape.BOX -> {
                                drawRoundRect(c.raised, corner, size, CornerRadius(8.dp.toPx()))
                                drawRoundRect(c.ink, corner, size, CornerRadius(8.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                            }
                            NodeShape.ROUND -> {
                                drawOval(c.raised, corner, size)
                                drawOval(c.ink, corner, size, style = Stroke(1.5.dp.toPx()))
                            }
                            NodeShape.LABEL -> Unit
                        }
                        val gap = labels.getValue(node.id) != node.label
                        val text = drawn.nodes.getValue(node.id)
                        drawText(text, if (gap) c.bad else c.ink, Offset(box.centerX - text.size.width / 2f, box.centerY - text.size.height / 2f))
                    }
                }
            }
        }
        if (figure.caption.isNotBlank()) Text(figure.caption, style = StudyType.Small, color = c.inkSoft)
    }
}

private fun drawPanel(panel: FigurePanel, labels: Map<String, String>, available: Float, aspect: Float, density: Density, measurer: TextMeasurer): DrawnPanel {
    val nodeStyle = StudyType.Small.copy(fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center)
    fun measure(text: String, style: TextStyle, width: Float) =
        measurer.measure(text, style, constraints = Constraints(maxWidth = width.toInt().coerceAtLeast(1)), density = density)
    fun lines(result: TextLayoutResult) = FigureText((0 until result.lineCount).map { result.getLineRight(it) - result.getLineLeft(it) }, result.size.height.toFloat())
    val nodes = mutableMapOf<String, TextLayoutResult>()
    val links = panel.links.associateWith { measurer.measure(it.label, StudyType.Mono.copy(fontSize = 10.sp), density = density) }
    val plan = FigureLayout.plan(panel, available, aspect, density.density,
        word = { ceil(measurer.measure(labels.getValue(it.id), nodeStyle, density = density).multiParagraph.minIntrinsicWidth) },
        text = { node, width -> lines(measure(labels.getValue(node.id), nodeStyle, width).also { nodes[node.id] = it }) },
        linkText = { FigureText(listOf(links.getValue(it).size.width.toFloat()), links.getValue(it).size.height.toFloat()) })
    return DrawnPanel(plan, nodes, links)
}
