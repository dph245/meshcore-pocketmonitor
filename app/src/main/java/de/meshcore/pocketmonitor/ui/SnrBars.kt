package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

internal fun snrBarCount(db: Double?): Int = when {
    db == null || !db.isFinite() -> 0
    db <= -3.0 -> 1
    db <= 0.0 -> 2
    else -> 3
}

@Composable
internal fun SnrBars(db: Double?) {
    val count = snrBarCount(db)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val color = when (count) {
        1 -> if (dark) Color(0xFFFF7777) else Color(0xFFC62828)
        2 -> if (dark) Color(0xFFFFAD42) else Color(0xFFD96100)
        3 -> if (dark) Color(0xFF60DB89) else Color(0xFF188038)
        else -> return
    }
    Canvas(Modifier.size(16.dp, 14.dp)) {
        repeat(count) { index ->
            val height = size.height * (6 + index * 4) / 14
            drawRect(color, Offset(index * size.width * 6 / 16, size.height - height),
                Size(size.width / 4, height))
        }
    }
}
