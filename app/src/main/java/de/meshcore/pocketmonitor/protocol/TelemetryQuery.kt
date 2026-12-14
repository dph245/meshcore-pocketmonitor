package de.meshcore.pocketmonitor.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal enum class TelemetryMetric(
    val command: ByteArray,
    val responseCode: Int,
    val responseSubtype: Int?,
    val minimumVersion: Int,
) {
    BATTERY(byteArrayOf(0x14), 0x0c, null, 0),
    NOISE_FLOOR(byteArrayOf(0x38, 0x01), 0x18, 1, 8),
    UPTIME(byteArrayOf(0x38, 0x00), 0x18, 0, 8),
    // Exactly four bytes select local sensors. A public key would request remote telemetry.
    TEMPERATURES(byteArrayOf(0x27, 0, 0, 0), 0x8b, 0, 5);

    fun supported(protocol: Int, firmware: String?): Boolean {
        if (protocol < minimumVersion) return false
        // Both MeshCore 1.6 and 1.7 advertise protocol 5. Only 1.7 added self telemetry.
        return this != TEMPERATURES || protocol > 5 ||
            firmware?.matches(Regex("v?1[.]7[.][0-9]+.*")) == true
    }
}

internal class TelemetryQuery(val metric: TelemetryMetric, selfKey: String? = null) : CompanionRead(
    metric.command, metric.responseCode, metric.responseSubtype,
    matchesReply = { frame ->
        metric != TelemetryMetric.TEMPERATURES ||
            (frame.size >= 8 && selfKey?.length == 64 && selfKey.startsWith(frame.toHexString(2, 8)))
    },
) {
    fun value(frame: ByteArray): Long? {
        val offset = if (metric.responseSubtype == null) 1 else 2
        if (frame.size < offset + 2 || frame[0].toInt() != metric.responseCode) return null
        if (metric.responseSubtype != null && frame[1].toInt() != metric.responseSubtype) return null
        val raw = (frame[offset].toInt() and 0xff) or ((frame[offset + 1].toInt() and 0xff) shl 8)
        return when (metric) {
            TelemetryMetric.TEMPERATURES -> null
            TelemetryMetric.BATTERY -> raw.toLong().takeUnless { it == 0L }
            TelemetryMetric.NOISE_FLOOR -> raw.toShort().toLong().takeUnless { it == 0L }
            // Core stats carry battery millivolts before the unsigned uptime in seconds.
            TelemetryMetric.UPTIME -> frame.takeIf { it.size >= 11 }?.let {
                ByteBuffer.wrap(it, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toUInt().toLong()
            }
        }
    }

    // Cayenne LPP fields have no length byte. Stop at an unknown or incomplete field
    // rather than interpreting bytes inside a GPS fix or another value as a sensor.
    fun temperaturesDeciC(): List<Int> {
        val frame = result ?: return emptyList()
        if (metric != TelemetryMetric.TEMPERATURES || frame.size < 8) return emptyList()
        val readings = mutableListOf<Int>()
        var offset = 8
        while (offset + 2 <= frame.size) {
            val type = frame[offset + 1].toInt() and 0xff
            offset += 2
            val size = when (type) {
                0, 1, 102, 104, 120, 142 -> 1
                2, 3, 101, 103, 115, 116, 117, 121, 125, 128, 132 -> 2
                135 -> 3
                100, 118, 130, 131, 133 -> 4
                113, 134 -> 6
                136 -> 9
                else -> break
            }
            if (offset + size > frame.size) break
            if (type == 103) {
                // Both T1000-E readings can share the same channel.
                readings += (frame[offset].toInt() shl 8) or (frame[offset + 1].toInt() and 0xff)
            }
            offset += size
        }
        return readings
    }
}
