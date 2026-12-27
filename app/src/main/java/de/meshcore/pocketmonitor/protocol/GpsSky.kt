package de.meshcore.pocketmonitor.protocol

import kotlin.math.cos
import kotlin.math.sin

internal data class SkySatellite(
    val id: String, val azimuth: Int, val elevation: Int, val signal: Int?, val ageMs: Int
) {
    val system get() = id.first()
    private val radius = (90 - elevation) / 90f
    private val angle = Math.toRadians(azimuth.toDouble())
    val east = radius * sin(angle).toFloat()
    val south = -radius * cos(angle).toFloat()
}

internal data class SkyHeader(val id: UInt, val count: Int, val pages: Int, val state: String, val clipped: Boolean) {
    fun command(page: Int): String {
        require(page in 0 until pages)
        return "${GpsQuery.SKY.command} $id $page"
    }
}

internal data class GpsQuality(val state: String, val ageMs: Int?, val fix: Int?,
    val used: Int? = null, val hdopMilli: Long? = null, val altitudeMm: Int? = null)

internal object GpsSky {
    private const val STATE = "(acquiring|standby|off|missing)"
    private val header = Regex("sky:1 id:([0-9]+) n:([0-9]+) pages:([0-9]+) state:$STATE clipped:([01])")
    private val quality = Regex("state:$STATE (?:q:-|age:([0-9]+) q:(0|[1-9][0-9]* used:[0-9]+ hdop_milli:[0-9]+ alt_mm:-?[0-9]+))")
    private val row = Regex("""([GSREBQ?])([0-9]+),([0-9]+),([0-9]+),([0-9]+),([0-9]+)""")
    private fun clean(raw: String) = raw.trim().removePrefix(">").trim()
    private fun String.bounded(max: Int) = toIntOrNull()?.takeIf { it in 0..max }

    fun header(raw: String): SkyHeader? {
        val g = header.matchEntire(clean(raw))?.groupValues ?: return null
        val id = g[1].toUIntOrNull()?.takeIf { it != 0u } ?: return null
        val n = g[2].bounded(64) ?: return null
        val pages = g[3].bounded(16) ?: return null
        if (pages != (n + 3) / 4) return null
        return SkyHeader(id, n, pages, g[4], g[5] == "1")
    }

    fun quality(raw: String): GpsQuality? {
        val g = quality.matchEntire(clean(raw))?.groupValues ?: return null
        if (g[2].isEmpty()) return GpsQuality(g[1], null, null)
        val age = g[2].bounded(29999) ?: return null
        if (g[3] == "0") return GpsQuality(g[1], age, 0)
        val values = g[3].split(' ').map { it.substringAfter(':') }
        return GpsQuality(g[1], age, values[0].bounded(255) ?: return null,
            values[1].bounded(255) ?: return null, values[2].toUIntOrNull()?.toLong() ?: return null,
            values[3].toIntOrNull() ?: return null)
    }

    fun page(h: SkyHeader, index: Int, raw: String): List<SkySatellite>? {
        if (index !in 0 until h.pages) return null
        val prefix = "id:${h.id} p:$index/${h.pages} "
        val text = clean(raw)
        if (!text.startsWith(prefix)) return null
        val rows = text.removePrefix(prefix).split(' ')
        if (rows.size != minOf(4, h.count - index * 4)) return null
        return rows.map {
            val g = row.matchEntire(it)?.groupValues ?: return null
            val prn = g[2].bounded(255) ?: return null
            val signal = g[5].bounded(255)?.takeIf { s -> s <= 99 || s == 255 } ?: return null
            SkySatellite(g[1] + prn, g[3].bounded(359) ?: return null, g[4].bounded(90) ?: return null,
                signal.takeUnless { s -> s == 255 }, g[6].bounded(29999) ?: return null)
        }
    }

    // One frozen snapshot per device. Never combine pages from different reads.
    suspend fun read(h: SkyHeader, send: suspend (String) -> String?): List<SkySatellite>? {
        val rows = mutableListOf<SkySatellite>()
        for (index in 0 until h.pages) {
            val reply = send(h.command(index)) ?: return null
            rows += page(h, index, reply) ?: return null
        }
        return rows.takeIf { it.distinctBy { sat -> sat.id }.size == h.count }
    }
}
