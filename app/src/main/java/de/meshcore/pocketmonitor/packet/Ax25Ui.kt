package de.meshcore.pocketmonitor.packet

import java.nio.charset.CharacterCodingException
import java.util.Locale

internal data class Ax25Station(val callsign: String, val ssid: Int) {
    init {
        require(CALLSIGN.matches(callsign) && ssid in 0..15)
    }

    override fun toString(): String = if (ssid == 0) callsign else "$callsign-$ssid"

    companion object {
        private val CALLSIGN = Regex("[A-Z0-9]{1,6}")
        private val STATION = Regex("([A-Za-z0-9]{1,6})(?:-([0-9]{1,2}))?")

        fun parse(input: String): Ax25Station? {
            val parsed = STATION.matchEntire(input.trim()) ?: return null
            val ssid = parsed.groupValues[2].toIntOrNull() ?: 0
            if (ssid !in 0..15) return null
            return Ax25Station(parsed.groupValues[1].uppercase(Locale.ROOT), ssid)
        }
    }
}

internal data class Ax25Hop(val station: Ax25Station, val repeated: Boolean)

internal data class Ax25UiFrame(
    val destination: Ax25Station,
    val source: Ax25Station,
    val via: List<Ax25Hop>,
    val pollFinal: Boolean,
    val pid: Int,
    val information: ByteArray,
) {
    fun textForMonitor(): String {
        if (pid == Ax25Ui.TEXT_PID) {
            val text = try {
                information.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                null
            }
            if (text != null && text.none { it.isISOControl() && it !in "\r\n\t" }) return text
        }
        return information.toHexString(packetHexFormat)
    }
}

internal object Ax25Ui {
    private const val CONTROL = 0x03
    private const val POLL_FINAL = 0x10
    private const val PID_ESCAPE = 0xff
    const val TEXT_PID = 0xf0
    const val MAX_TEXT_BYTES = Kiss.MAX_TX_BODY - (2 * Ax25Address.SIZE + 2)

    fun encodeText(source: Ax25Station, destination: Ax25Station, text: String): ByteArray {
        val info = text.encodeToByteArray()
        require(info.size in 1..MAX_TEXT_BYTES)
        return Ax25Address.encode(source, destination, command = true, via = emptyList(),
            payload = byteArrayOf(CONTROL.toByte(), TEXT_PID.toByte()) + info)
    }

    fun decode(body: ByteArray): Ax25UiFrame? {
        val header = Ax25Address.decode(body) ?: return null
        var offset = header.controlOffset
        if (body.size - offset < 2) return null
        val control = body[offset++].toInt() and 0xff
        if (control and POLL_FINAL.inv() != CONTROL) return null
        var pid = body[offset++].toInt() and 0xff
        if (pid == PID_ESCAPE) {
            if (offset == body.size) return null
            pid = (pid shl 8) or (body[offset++].toInt() and 0xff)
        }
        return Ax25UiFrame(
            header.destination.station, header.source.station, header.via,
            control and POLL_FINAL != 0, pid, body.copyOfRange(offset, body.size),
        )
    }
}

internal val packetHexFormat = HexFormat { bytes.byteSeparator = " " }
