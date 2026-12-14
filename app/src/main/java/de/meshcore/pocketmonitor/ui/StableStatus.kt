package de.meshcore.pocketmonitor.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle

// Measure every transient message at the actual width and font scale. Only place the active one.
@Composable
internal fun StableStatus(
    message: String?,
    variants: List<String>,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
    style: TextStyle = LocalTextStyle.current,
) {
    Layout(modifier = modifier, content = {
        variants.forEach { Text(it, Modifier.clearAndSetSemantics { }, style = style) }
        if (message != null) Text(message, color = color, style = style)
    }) { children, constraints ->
        val lines = children.map { it.measure(constraints) }
        layout(lines.maxOf { it.width }, lines.maxOf { it.height }) {
            if (message != null) lines.last().placeRelative(0, 0)
        }
    }
}
