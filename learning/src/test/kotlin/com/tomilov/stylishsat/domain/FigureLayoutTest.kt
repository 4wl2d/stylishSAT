package com.tomilov.stylishsat.domain

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Every bundled figure has to stay readable when the learner enlarges text. Letters are approximated by their average width. */
class FigureLayoutTest {
    private val figures by lazy {
        val pack = ContentPackCodec.decode(File("app/src/main/assets/content/seed-v1.json").readText())
        pack.exercises.flatMap { listOfNotNull(it.figure, it.group?.figure) }.distinct()
    }

    private class Letters(val scale: Float) {
        fun width(text: String) = text.length * 5.8f * scale
        fun wrap(text: String, max: Float): FigureText {
            val lines = mutableListOf("")
            text.split(' ').forEach { word ->
                val next = "${lines.last()} $word".trim()
                if (lines.last().isEmpty() || width(next) <= max) lines[lines.lastIndex] = next else lines += word
            }
            return FigureText(lines.map(::width), lines.size * 14 * scale)
        }
        fun link(link: FigureLink) = FigureText(listOf(link.label.length * 6 * scale), 13 * scale)
        fun label(node: FigureNode) = node.label.replace(Regex("\\[\\[[^\\]]+]]"), "(14) ……")
        fun longest(node: FigureNode) = label(node).split(' ').maxOf(::width)
        fun plan(panel: FigurePanel, width: Float) = FigureLayout.plan(panel, width, 0.95f, 1f, ::longest, { node, max -> wrap(label(node), max) }, ::link)
    }

    @Test fun labelsFitTheirBoxesAtEveryTextSize() {
        assertTrue(figures.size >= 5)
        for (figure in figures) for (panel in figure.panels) for (width in listOf(284f, 336f, 636f)) for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
            val letters = Letters(scale)
            val plan = letters.plan(panel, width)
            val case = "${figure.title}, ${panel.title}, $width at $scale"
            panel.nodes.zip(plan.nodes).filter { it.first.shape != NodeShape.LABEL }.forEach { (node, box) ->
                val text = letters.wrap(letters.label(node), box.width * if (node.shape == NodeShape.ROUND) 0.92f else 1f)
                assertTrue("$case: ${node.label} is wider than its box", text.width <= box.width)
                assertTrue("$case: ${node.label} is taller than its box", text.height <= box.height)
                assertTrue("$case: ${node.label} leaves the figure", box.within(plan.width + 1, plan.height + 1))
            }
            for (i in plan.nodes.indices) for (j in 0 until i) if (panel.nodes[i].shape != NodeShape.LABEL && panel.nodes[j].shape != NodeShape.LABEL)
                assertFalse("$case: ${panel.nodes[i].label} covers ${panel.nodes[j].label}", plan.nodes[i].overlaps(plan.nodes[j]))
        }
    }

    @Test fun arrowLabelsAreNeverHiddenBehindABox() {
        for (figure in figures) for (panel in figure.panels) for (scale in listOf(1f, 1.5f, 2f)) {
            val plan = Letters(scale).plan(panel, 284f)
            assertEquals(panel.links.size, plan.arrows.size)
            val labels = panel.links.zip(plan.arrows).filter { it.first.label.isNotBlank() }.map { (link, arrow) -> link.label to arrow.label!! }
            labels.forEach { (label, box) ->
                assertTrue("$label leaves the figure", box.within(plan.width + 1, plan.height + 1))
                panel.nodes.zip(plan.nodes).filter { it.first.shape != NodeShape.LABEL }.forEach { (node, other) ->
                    assertFalse("$label is hidden by ${node.label} at $scale", box.overlaps(other))
                }
            }
            for (i in labels.indices) for (j in 0 until i) assertFalse(labels[i].second.overlaps(labels[j].second))
            panel.links.zip(plan.arrows).filter { it.first.label.isBlank() }.forEach { assertNull(it.second.label) }
        }
    }

    @Test fun ordinaryTextNeedsNoSidewaysScrolling() {
        for (figure in figures) for (panel in figure.panels) assertEquals(figure.title, 336f, Letters(1f).plan(panel, 336f).width, 0f)
        val roomy = FigurePanel(nodes = listOf(FigureNode("a", "One", 0.1f, 0.1f), FigureNode("b", "Two", 0.6f, 0.1f)), links = listOf(FigureLink("a", "b", "to")))
        val plan = Letters(1f).plan(roomy, 380f)
        assertEquals(380f / 0.95f, plan.height, 0.01f)
        assertEquals(38f, plan.nodes[0].left, 0.01f)
    }

    @Test fun crowdedImportsStillShowTheirNodes() {
        // Two boxes fill the panel, so the arrow label has nowhere to go; it is still placed and the plan still ends.
        val full = FigurePanel(nodes = listOf(FigureNode("a", "Left half", 0f, 0f, 0.5f, 1f), FigureNode("b", "Right half", 0.5f, 0f, 0.5f, 1f)),
            links = listOf(FigureLink("a", "b", "squeezed between them")))
        val plan = Letters(2f).plan(full, 300f)
        assertNotNull(plan.arrows.single().label)
        assertTrue(plan.height < 1_000)
    }
}
