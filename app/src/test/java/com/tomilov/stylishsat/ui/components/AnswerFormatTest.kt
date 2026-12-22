package com.tomilov.stylishsat.ui.components

import org.junit.Assert.*
import org.junit.Test

class AnswerFormatTest {
    private fun plain(text: String) = formatAnswer(text).text
    private fun bold(text: String) = formatAnswer(text).run { spanStyles.map { this.text.substring(it.start, it.end) } }

    @Test fun boldHeadingsAndListsLoseTheirMarks() {
        val text = "## Why B is wrong\n**Key idea:** read the last line.\n* First point\n- Second point\n1. Step"
        assertEquals("Why B is wrong\nKey idea: read the last line.\n• First point\n• Second point\n1. Step", plain(text))
        assertEquals(listOf("Why B is wrong", "Key idea:"), bold(text))
    }

    @Test fun boldInsideAListItemIsKept() {
        assertEquals("• Task: answer both parts", plain("*   **Task:** answer both parts"))
        assertEquals(listOf("Task:"), bold("*   **Task:** answer both parts"))
    }

    @Test fun shortFormulasReadAsWritten() {
        mapOf(
            "So \$x = 3\$." to "So x = 3.",
            "\$1.8 \\times \\frac{3600}{1000} = 6.48\$" to "1.8 × 3600/1000 = 6.48",
            "a \$90^\\circ\$ angle" to "a 90° angle",
            "\$x^2 + y^{10} \\le \\sqrt{2x}\$" to "x² + y¹⁰ ≤ √(2x)",
            "\$\\frac{a + b}{2}\$" to "(a + b)/2",
            "\$\\frac{1}{2x}\$" to "1/(2x)",
            "\$\\frac{\\sqrt{3}}{2}\$" to "√3/2",
            "the point \$(2, 5)\$" to "the point (2, 5)",
            "\$\\sin(\\theta) = 0.5\$ and \$20\\%\$" to "sin(θ) = 0.5 and 20%",
            "\$v = 6 \\text{ km/h}\$" to "v = 6 km/h",
        ).forEach { (source, shown) -> assertEquals(shown, plain(source)) }
    }

    @Test fun moneyUnknownCommandsAndUnfinishedMarksStayAsTyped() {
        listOf(
            "It costs \$5 and \$10.", "\$5 per ticket and 10\$ more", "Between \$20 and \$30, then \$40",
            "**Unfinished", "A ** B", "2 * 3 * 4", "- 3 is the minimum", "\$\\begin{matrix} 1 \\end{matrix}\$", "\$x = \\frac{1}{2", "#hashtag",
        ).forEach { assertEquals(it, plain(it)); assertTrue(it, bold(it).isEmpty()) }
    }
}
