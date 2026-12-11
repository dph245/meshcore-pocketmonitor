package de.meshcore.pocketmonitor.packet

internal object Ax25Address {
    const val SIZE = 7
    const val MAX_VIA = 6
    private const val END = 0x01
    private const val RESERVED = 0x60
    private const val FLAG = 0x80

    data class Header(val destination: Ax25Hop, val source: Ax25Hop, val via: List<Ax25Hop>, val controlOffset: Int)

    fun decode(body: ByteArray): Header? {
        if (body.size !in (2 * SIZE + 1)..Kiss.MAX_RX_BODY) return null
        val addresses = mutableListOf<Ax25Hop>()
        var offset = 0
        do {
            if (addresses.size == MAX_VIA + 2 || offset + SIZE >= body.size) return null
            val flags = body[offset + SIZE - 1].toInt() and 0xff
            if (flags and RESERVED != RESERVED) return null
            val callsign = StringBuilder()
            for (index in offset until offset + SIZE - 1) {
                val byte = body[index].toInt() and 0xff
                if (byte and END != 0) return null
                callsign.append((byte shr 1).toChar())
            }
            val decoded = callsign.toString().trimEnd(' ')
            if (decoded.isEmpty() || decoded.any { it !in 'A'..'Z' && it !in '0'..'9' }) return null
            addresses += Ax25Hop(Ax25Station(decoded, (flags shr 1) and 0x0f), flags and FLAG != 0)
            offset += SIZE
        } while (flags and END == 0)
        if (addresses.size < 2) return null
        return Header(addresses[0], addresses[1], addresses.drop(2), offset)
    }

    fun encode(
        source: Ax25Station, destination: Ax25Station, command: Boolean, via: List<Ax25Hop>, payload: ByteArray,
    ): ByteArray {
        require(via.size <= MAX_VIA)
        val addresses = listOf(Ax25Hop(destination, command), Ax25Hop(source, !command)) + via
        val offset = addresses.size * SIZE
        return ByteArray(offset + payload.size).apply {
            addresses.forEachIndexed { index, hop ->
                val start = index * SIZE
                hop.station.callsign.padEnd(SIZE - 1).forEachIndexed { i, char ->
                    this[start + i] = (char.code shl 1).toByte()
                }
                val flag = if (hop.repeated) FLAG else 0
                val end = if (index == addresses.lastIndex) END else 0
                this[start + SIZE - 1] = (RESERVED or (hop.station.ssid shl 1) or flag or end).toByte()
            }
            payload.copyInto(this, offset)
        }
    }
}
