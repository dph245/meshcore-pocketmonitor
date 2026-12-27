package de.meshcore.pocketmonitor.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.meshcore.pocketmonitor.protocol.GpsSnapshot
import de.meshcore.pocketmonitor.protocol.SkySatellite
import java.util.Locale

private enum class SystemColor(val code: Char, val title: String, val light: Color, val dark: Color) {
    GPS('G', "GPS", Color(0xff005db2), Color(0xff73caff)),
    GALILEO('E', "Galileo", Color(0xff007451), Color(0xff69e4ab)),
    BEIDOU('B', "BeiDou", Color(0xffaa4b00), Color(0xffffb35c)),
    GLONASS('R', "GLONASS", Color(0xff993b90), Color(0xfff69de3)),
    SBAS('S', "SBAS", Color(0xff685300), Color(0xffffe369)),
    QZSS('Q', "QZSS", Color(0xff6742b4), Color(0xffb6a4ff)),
    OTHER('?', "Sonstige", Color(0xff525c65), Color(0xffcbd4db));

    fun color(darkMode: Boolean) = if (darkMode) dark else light
}

private val SkySatellite.group get() = SystemColor.entries.first { it.code == system }
private fun seconds(ms: Int) = String.format(Locale.GERMANY, "%.1f s", ms / 1000.0)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GpsSkyPanel(data: GpsSnapshot, updated: String) {
    val header = data.sky
    val quality = data.quality
    if (header == null && quality == null) return
    var selected by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (header == null) "Fixqualität" else "Skyplot · $updated", style = MaterialTheme.typography.titleMedium)
            if (quality != null) {
                val summary = when (quality.fix) {
                    null -> "Keine aktuelle Fixmessung"
                    0 -> "Kein Fix"
                    else -> String.format(Locale.GERMANY, "%d im Fix · HDOP %.2f · %.1f m Höhe",
                        quality.used, requireNotNull(quality.hdopMilli) / 1000.0, requireNotNull(quality.altitudeMm) / 1000.0)
                }
                Text(summary, style = MaterialTheme.typography.bodyMedium)
                quality.ageMs?.let {
                    Text("Alter der Fixmessung beim Abruf: ${seconds(it)}", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (header == null) return@Column
            val rows = data.satellites
            if (rows == null || rows.isEmpty()) {
                Text(when {
                    rows == null -> "Aufnahme unvollständig oder abgelaufen. Bitte aktualisieren."
                    header.state == "standby" -> "Standby · Beim nächsten Suchlauf erneut abrufen."
                    header.state == "off" -> "GPS ist ausgeschaltet."
                    header.state == "missing" -> "Kein GPS-Empfänger erkannt."
                    else -> "Noch keine Satellitendaten. Aktualisieren oder Live starten."
                })
                return@Column
            }
            val ordered = remember(rows) { rows.sortedWith(compareBy<SkySatellite> { it.group.ordinal }
                .thenBy { it.id.drop(1).toInt() }) }
            val active = rows.find { it.id == selected }
            val toggle: (String) -> Unit = { selected = if (selected == it) null else it }
            Text("${rows.size} gemeldet · ${rows.count { it.signal != null }} mit Signalwert",
                style = MaterialTheme.typography.labelLarge)
            if (header.clipped) Text("Firmware meldet eine gekürzte Satellitenliste.")
            SkyDisc(ordered, active, dark, toggle, Modifier.align(Alignment.CenterHorizontally))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((system, count) in ordered.groupingBy { it.group }.eachCount()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).background(system.color(dark), CircleShape))
                        Text("  ${system.title} $count", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Text("Zenit in der Mitte · Offene Kreise ohne Signalwert", style = MaterialTheme.typography.bodySmall)
            Text(if (active == null) "Satellit im Diagramm oder in der Liste antippen."
                else "${active.id} · Azimut ${active.azimuth}° · Höhe ${active.elevation}° · Signal ${active.signal ?: "–"}",
                style = MaterialTheme.typography.labelLarge)
            Text("Datenalter bei Aufnahme bis ${seconds(rows.maxOf { it.ageMs })} · Die Fix-Zuordnung je Satellit ist unbekannt.",
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Satellitenliste ausblenden" else "Satellitenliste anzeigen (${rows.size})")
            }
            if (expanded) {
                Text("Kennung · Azimut / Elevation · Signal (0–99)", style = MaterialTheme.typography.labelMedium)
                for (sat in ordered) {
                    val color = sat.group.color(dark)
                    val value = sat.signal
                    Row(Modifier.fillMaxWidth().background(if (sat == active) color.copy(alpha = 0.13f) else Color.Transparent)
                        .clickable { toggle(sat.id) }.heightIn(min = 48.dp).padding(horizontal = 4.dp)
                        .semantics {
                            contentDescription = "${sat.group.title} ${sat.id}, Azimut ${sat.azimuth} Grad, " +
                                "Elevation ${sat.elevation} Grad, Signal ${value ?: "unbekannt"}"
                        }, verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(sat.id, color = color, style = MaterialTheme.typography.labelLarge)
                        Text("${sat.azimuth}° / ${sat.elevation}°", style = MaterialTheme.typography.bodySmall)
                        Box(Modifier.weight(1f).height(7.dp).background(color.copy(alpha = 0.12f), CircleShape)) {
                            if (value != null) Box(Modifier.fillMaxWidth(value / 99f).fillMaxHeight().background(color, CircleShape))
                        }
                        Text(value?.toString() ?: "–", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun SkyDisc(rows: List<SkySatellite>, active: SkySatellite?, dark: Boolean, toggle: (String) -> Unit,
                    modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val background = MaterialTheme.colorScheme.surface
    val onTap by rememberUpdatedState(toggle)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    fun point(sat: SkySatellite, center: Offset, radius: Float) = center + Offset(sat.east, sat.south) * radius
    Canvas(modifier.widthIn(max = 400.dp).fillMaxWidth().aspectRatio(1f)
        .semantics { contentDescription = "Skyplot mit ${rows.size} Satelliten. Norden oben, Osten rechts." }
        .pointerInput(rows) {
            detectTapGestures { tap ->
                val mid = Offset(size.width / 2f, size.height / 2f)
                fun distance(s: SkySatellite) = (point(s, mid, mid.x - 24.dp.toPx()) - tap).getDistance()
                rows.minByOrNull(::distance)?.takeIf { distance(it) <= 22.dp.toPx() }?.let { onTap(it.id) }
            }
        }) {
        val radius = center.x - 24.dp.toPx()
        if (radius <= 0f) return@Canvas
        val grid = ink.copy(alpha = 0.23f)
        val stroke = Stroke(1.dp.toPx())
        drawCircle(background, radius)
        for (i in 1..3) drawCircle(grid, radius * i / 3, style = stroke)
        paint.textSize = 12.sp.toPx().coerceAtMost(16.dp.toPx())
        paint.color = ink.toArgb()
        for ((name, dir) in listOf("N" to Offset(0f,-1f), "O" to Offset(1f,0f),
            "S" to Offset(0f,1f), "W" to Offset(-1f,0f))) {
            drawLine(grid, center, center + dir * radius, stroke.width)
            val p = center + dir * (radius + 15.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(name, p.x, p.y + paint.textSize * .35f, paint)
        }
        val points = rows.associateWith { point(it, center, radius) }
        val occupied = points.values.map { Rect(it, 7.dp.toPx()) }.toMutableList()
        paint.textSize = 10.sp.toPx().coerceAtMost(14.dp.toPx())
        for ((sat, p) in points) {
            val color = sat.group.color(dark)
            val r = 5.dp.toPx()
            drawCircle(background, r + stroke.width, p)
            if (sat.signal == null) drawCircle(color, r, p, style = Stroke(2.dp.toPx()))
            else drawCircle(color, r, p)
        }
        active?.let { drawCircle(ink, 9.dp.toPx(), points.getValue(it), style = Stroke(2.dp.toPx())) }
        // Keep every point. Omit only labels that would obscure another point or label.
        for (sat in rows.sortedByDescending { it == active }) {
            val p = points.getValue(sat)
            val w = paint.measureText(sat.id) / 2 + 2.dp.toPx()
            val h = paint.textSize * .65f
            val dx = w + 8.dp.toPx()
            val dy = h + 8.dp.toPx()
            for (shift in listOf(Offset(dx,0f), Offset(-dx,0f), Offset(0f,-dy), Offset(0f,dy))) {
                val pos = p + shift
                val box = Rect(pos.x-w, pos.y-h, pos.x+w, pos.y+h)
                if (box.left < 0 || box.top < 0 || box.right > size.width || box.bottom > size.height ||
                    (pos-center).getDistance() > radius || occupied.any { it.overlaps(box) }) continue
                occupied.add(box)
                drawRect(background, box.topLeft, box.size)
                drawContext.canvas.nativeCanvas.drawText(sat.id, pos.x, pos.y + paint.textSize * .34f, paint)
                break
            }
        }
    }
}
