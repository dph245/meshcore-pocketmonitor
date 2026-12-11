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
    private const val ADDRESS_BYTES = 7
    private const val MAX_ADDRESSES = 8
    private const val CONTROL = 0x03
    private const val POLL_FINAL = 0x10
    private const val END = 0x01
    private const val RESERVED = 0x60
    private const val FLAG = 0x80
    private const val PID_ESCAPE = 0xff
    const val TEXT_PID = 0xf0
    const val MAX_TEXT_BYTES = Kiss.MAX_TX_BODY - (2 * ADDRESS_BYTES + 2)

    fun encodeText(source: Ax25Station, destination: Ax25Station, text: String): ByteArray {
        val info = text.encodeToByteArray()
        require(info.size in 1..MAX_TEXT_BYTES)
        return ByteArray(2 * ADDRESS_BYTES + 2 + info.size).apply {
            writeAddress(destination, 0, FLAG) // UI command, C set on destination.
            writeAddress(source, ADDRESS_BYTES, END)
            this[2 * ADDRESS_BYTES] = CONTROL.toByte()
            this[2 * ADDRESS_BYTES + 1] = TEXT_PID.toByte()
            info.copyInto(this, destinationOffset = 2 * ADDRESS_BYTES + 2)
        }
    }

    fun decode(body: ByteArray): Ax25UiFrame? {
        if (body.size !in (2 * ADDRESS_BYTES + 2)..Kiss.MAX_RX_BODY) return null
        val addresses = mutableListOf<Ax25Hop>()
        var offset = 0
        do {
            if (addresses.size == MAX_ADDRESSES || offset + ADDRESS_BYTES + 2 > body.size) return null
            val flags = body[offset + ADDRESS_BYTES - 1].toInt() and 0xff
            if (flags and RESERVED != RESERVED) return null
            val callsign = StringBuilder()
            for (index in offset until offset + ADDRESS_BYTES - 1) {
                val byte = body[index].toInt() and 0xff
                if (byte and END != 0) return null
                callsign.append((byte shr 1).toChar())
            }
            val decoded = callsign.toString().trimEnd(' ')
            if (decoded.isEmpty() || decoded.any { it !in 'A'..'Z' && it !in '0'..'9' }) return null
            val station = Ax25Station(decoded, (flags shr 1) and 0x0f)
            addresses += Ax25Hop(station, flags and FLAG != 0)
            offset += ADDRESS_BYTES
        } while (flags and END == 0)
        if (addresses.size < 2) return null
        val control = body[offset++].toInt() and 0xff
        if (control and POLL_FINAL.inv() != CONTROL) return null
        var pid = body[offset++].toInt() and 0xff
        if (pid == PID_ESCAPE) {
            if (offset == body.size) return null
            pid = (pid shl 8) or (body[offset++].toInt() and 0xff)
        }
        return Ax25UiFrame(
            addresses[0].station, addresses[1].station, addresses.drop(2),
            control and POLL_FINAL != 0, pid, body.copyOfRange(offset, body.size),
        )
    }

    private fun ByteArray.writeAddress(station: Ax25Station, offset: Int, flags: Int) {
        for ((index, char) in station.callsign.padEnd(ADDRESS_BYTES - 1).withIndex()) {
            this[offset + index] = (char.code shl 1).toByte()
        }
        this[offset + ADDRESS_BYTES - 1] = (RESERVED or (station.ssid shl 1) or flags).toByte()
    }
}

internal val packetHexFormat = HexFormat { bytes.byteSeparator = " " }
