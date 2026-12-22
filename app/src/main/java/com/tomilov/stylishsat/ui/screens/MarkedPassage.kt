package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.tomilov.stylishsat.domain.Passages
import com.tomilov.stylishsat.ui.theme.Study

/**
 * The passage after marking: the learner's highlights as they were, and the [evidence] for the key in bold and
 * underlined, so the two never look alike. [placed] reports where the evidence starts inside the text.
 */
@Composable
internal fun MarkedPassage(text: String, highlights: List<Int>, evidence: List<IntRange>, style: TextStyle, modifier: Modifier = Modifier, placed: (Rect) -> Unit) {
    val c = Study.colors
    val annotated = remember(text, highlights, evidence, c) {
        buildAnnotatedString {
            append(text)
            Passages.sentences(text).forEachIndexed { index, range ->
                if (index in highlights) addStyle(SpanStyle(background = c.marker, color = c.onMarker), range.first, range.last + 1)
            }
            evidence.forEach { addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline), it.first, it.last + 1) }
        }
    }
    SelectionContainer {
        Text(annotated, modifier, style = style, color = c.ink, onTextLayout = { layout ->
            evidence.firstOrNull()?.let { placed(layout.getPathForRange(it.first, it.last + 1).getBounds()) }
        })
    }
}
