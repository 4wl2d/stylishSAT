package com.tomilov.stylishsat.domain

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Laid-out text in pixels: the width of each line and the height of all of them. */
data class FigureText(val lines: List<Float>, val height: Float) {
    val width get() = lines.maxOrNull() ?: 0f
}

data class FigureBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    fun overlaps(other: FigureBox, gap: Float = 0f) =
        left < other.right + gap && other.left < right + gap && top < other.bottom + gap && other.top < bottom + gap
    fun within(width: Float, height: Float) = left >= 0 && top >= 0 && right <= width && bottom <= height
}

/** From edge to edge; [label] is where the link's words go, if it has any. */
data class FigureArrow(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val label: FigureBox?)

data class FigurePlan(val width: Float, val height: Float, val nodes: List<FigureBox>, val arrows: List<FigureArrow>)

/**
 * Places a figure's nodes and labels. Node positions are fractions chosen for ordinary text, so a panel keeps its
 * proportions while the text fits and grows only when it does not: wider for a long word, taller for more lines.
 */
object FigureLayout {
    /** A line inside an oval may use this much of its width. */
    private const val OVAL = 0.92f
    private const val STEP = 1.04f

    /**
     * [text] measures a node label wrapped at a width and [word] its longest word; link labels stay on one line.
     * [unit] is one dp in pixels and [aspect] the panel's usual width divided by its height.
     */
    fun plan(panel: FigurePanel, available: Float, aspect: Float, unit: Float, word: (FigureNode) -> Float,
        text: (FigureNode, Float) -> FigureText, linkText: (FigureLink) -> FigureText): FigurePlan {
        val nodes = panel.nodes
        val words = nodes.map { node -> if (node.shape == NodeShape.ROUND) word(node) / OVAL + 4 * unit else word(node) + 6 * unit }
        val links = panel.links.associateWith(linkText)
        val widths = generateSequence(max(available, links.values.maxOfOrNull { it.width } ?: 0f)) { it * STEP }.take(60)
        val width = widths.firstOrNull { wideEnough(nodes, words, it, unit) } ?: widths.last()
        val spans = across(nodes, words, width)
        val texts = nodes.mapIndexed { i, node ->
            text(node, when (node.shape) { NodeShape.ROUND -> spans[i].width * OVAL; NodeShape.BOX -> spans[i].width - 6 * unit; NodeShape.LABEL -> spans[i].width })
        }
        val heights = generateSequence(available / aspect) { it * STEP }.take(60)
        // An imported figure may leave no free place for a link label. Its nodes still have to be readable.
        val height = heights.firstOrNull { nodesFit(nodes, spans, texts, it, unit) && arrows(panel, spans, texts, links, width, it, unit) != null }
            ?: heights.firstOrNull { nodesFit(nodes, spans, texts, it, unit) } ?: heights.first()
        return FigurePlan(width, height, nodes.mapIndexed { i, node -> spans[i].copy(top = node.y * height, bottom = (node.y + node.height) * height) },
            arrows(panel, spans, texts, links, width, height, unit, settle = true).orEmpty())
    }

    /** Horizontal extents. A node too narrow for its longest word widens around its centre. */
    private fun across(nodes: List<FigureNode>, words: List<Float>, width: Float) = nodes.mapIndexed { i, node ->
        val span = max(node.width * width, words[i])
        val left = ((node.x + node.width / 2) * width - span / 2).coerceIn(0f, max(0f, width - span))
        FigureBox(left, 0f, left + span, 0f)
    }

    private fun wideEnough(nodes: List<FigureNode>, words: List<Float>, width: Float, unit: Float): Boolean {
        val spans = across(nodes, words, width)
        if (spans.any { it.right > width + 0.5f }) return false
        return pairs(nodes).all { (i, j) ->
            val a = nodes[i]; val b = nodes[j]
            val sideBySide = a.y < b.y + b.height && b.y < a.y + a.height
            // Arrows need room between neighbours, but never more than the figure left them.
            val declared = (max(a.x, b.x) - min(a.x + a.width, b.x + b.width)) * width
            !sideBySide || declared < 0 || max(spans[i].left, spans[j].left) - min(spans[i].right, spans[j].right) >= min(declared, 10 * unit) - 0.5f
        }
    }

    private fun nodesFit(nodes: List<FigureNode>, spans: List<FigureBox>, texts: List<FigureText>, height: Float, unit: Float): Boolean {
        val inside = nodes.indices.all { i ->
            val room = nodes[i].height * height
            when (nodes[i].shape) {
                NodeShape.BOX -> texts[i].height + 4 * unit <= room
                NodeShape.ROUND -> insideOval(texts[i], spans[i].width, room)
                NodeShape.LABEL -> true
            }
        }
        if (!inside) return false
        val taken = occupied(nodes, spans, texts, height, unit)
        return pairs(nodes).all { (i, j) ->
            nodes[i].shape != NodeShape.LABEL && nodes[j].shape != NodeShape.LABEL || overlapsByDesign(nodes[i], nodes[j]) || !taken[i].overlaps(taken[j], 2 * unit)
        } && nodes.indices.all { nodes[it].shape != NodeShape.LABEL || taken[it].top >= 0 && taken[it].bottom <= height }
    }

    private fun insideOval(text: FigureText, width: Float, height: Float): Boolean {
        if (text.height > height) return false
        val line = text.height / text.lines.size.coerceAtLeast(1)
        return text.lines.withIndex().all { (i, length) ->
            // The outer edge of the letters; a line also carries a little empty space above and below them.
            val y = max(text.height / 2 - i * line, (i + 1) * line - text.height / 2) - 0.15f * line
            hypot(length / width, 2 * y / height) <= 1f
        }
    }

    /** What a node covers: its shape, or only the words of a bare label. */
    private fun occupied(nodes: List<FigureNode>, spans: List<FigureBox>, texts: List<FigureText>, height: Float, unit: Float) = nodes.mapIndexed { i, node ->
        val middle = (node.y + node.height / 2) * height
        if (node.shape != NodeShape.LABEL) spans[i].copy(top = node.y * height, bottom = (node.y + node.height) * height)
        else FigureBox(spans[i].centerX - texts[i].width / 2 - unit, middle - texts[i].height / 2, spans[i].centerX + texts[i].width / 2 + unit, middle + texts[i].height / 2)
    }

    private fun overlapsByDesign(a: FigureNode, b: FigureNode) =
        FigureBox(a.x, a.y, a.x + a.width, a.y + a.height).overlaps(FigureBox(b.x, b.y, b.x + b.width, b.y + b.height))

    private fun pairs(nodes: List<FigureNode>) = nodes.indices.flatMap { i -> (i + 1 until nodes.size).map { i to it } }

    private class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    /** Null while a label has no free place beside its arrow or its two nodes, unless it has to [settle] for a taken one. */
    private fun arrows(panel: FigurePanel, spans: List<FigureBox>, texts: List<FigureText>, links: Map<FigureLink, FigureText>,
        width: Float, height: Float, unit: Float, settle: Boolean = false): List<FigureArrow>? {
        val taken = occupied(panel.nodes, spans, texts, height, unit)
        val boxes = panel.nodes.map { it.id }.zip(taken).toMap()
        val lines = panel.links.map { link ->
            val from = boxes.getValue(link.from); val to = boxes.getValue(link.to)
            val (x1, y1) = edge(from, to, unit); val (x2, y2) = edge(to, from, unit)
            Line(x1, y1, x2, y2)
        }
        val placed = mutableListOf<FigureBox>()
        return panel.links.mapIndexed { i, link ->
            val line = lines[i]
            val label = if (link.label.isBlank()) null else {
                val (near, far) = places(line, boxes.getValue(link.from), boxes.getValue(link.to), links.getValue(link), width, unit)
                fun free(spots: List<FigureBox>) = spots.filter { spot -> spot.within(width, height) && taken.none(spot::overlaps) &&
                    placed.none(spot::overlaps) && lines.none { it !== line && crosses(it, spot) } }
                // Beside its arrow is best, then over it; above or below both nodes only when the gap between them is too narrow.
                free(near).let { spots -> spots.firstOrNull { !crosses(line, it) } ?: spots.firstOrNull() } ?: free(far).firstOrNull()
                    ?: if (settle) near.first() else return null
            }
            label?.let(placed::add)
            FigureArrow(line.x1, line.y1, line.x2, line.y2, label)
        }
    }

    /** Spots at the middle of the arrow, and spots above and below both of its nodes. */
    private fun places(line: Line, from: FigureBox, to: FigureBox, text: FigureText, width: Float, unit: Float): Pair<List<FigureBox>, List<FigureBox>> {
        val gap = 3 * unit
        val x = (line.x1 + line.x2) / 2; val y = (line.y1 + line.y2) / 2
        fun at(left: Float, top: Float) = FigureBox(left, top, left + text.width, top + text.height)
        val centred = (x - text.width / 2).coerceIn(0f, max(0f, width - text.width))
        return listOf(at(centred, y - text.height - gap), at(centred, y + gap),
            at(max(line.x1, line.x2) + gap, y - text.height / 2), at(min(line.x1, line.x2) - gap - text.width, y - text.height / 2)) to
            listOf(at(centred, min(from.top, to.top) - text.height - gap), at(centred, max(from.bottom, to.bottom) + gap))
    }

    /** The point just outside [box] on the way to the centre of [toward]. */
    private fun edge(box: FigureBox, toward: FigureBox, unit: Float): Pair<Float, Float> {
        val dx = toward.centerX - box.centerX; val dy = toward.centerY - box.centerY
        if (dx == 0f && dy == 0f) return box.centerX to box.centerY
        val scale = 1f / max(abs(dx) / (box.width / 2 + unit), abs(dy) / (box.height / 2 + unit))
        return box.centerX + dx * scale to box.centerY + dy * scale
    }

    /** Whether a straight line passes through a box (Liang and Barsky clipping). */
    private fun crosses(line: Line, box: FigureBox): Boolean {
        var enter = 0f; var leave = 1f
        val dx = line.x2 - line.x1; val dy = line.y2 - line.y1
        for ((p, q) in listOf(-dx to line.x1 - box.left, dx to box.right - line.x1, -dy to line.y1 - box.top, dy to box.bottom - line.y1)) {
            if (p == 0f) { if (q < 0) return false } else if (p < 0) enter = max(enter, q / p) else leave = min(leave, q / p)
        }
        return enter <= leave
    }
}
