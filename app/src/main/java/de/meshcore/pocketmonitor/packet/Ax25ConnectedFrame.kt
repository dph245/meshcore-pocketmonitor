package de.meshcore.pocketmonitor.packet

internal enum class Ax25Control(val code: Int) {
    I(0x00), RR(0x01), RNR(0x05), REJ(0x09), SABM(0x2f), UA(0x63), DISC(0x43), DM(0x0f);

    val supervisory: Boolean get() = code and 3 == 1
}

internal data class Ax25ConnectedFrame(
    val source: Ax25Station,
    val destination: Ax25Station,
    val via: List<Ax25Hop>,
    val control: Ax25Control,
    val command: Boolean,
    val pollFinal: Boolean,
    val ns: Int = 0,
    val nr: Int = 0,
    val information: ByteArray = byteArrayOf(),
) {
    fun encode(): ByteArray {
        require(ns in 0..7 && nr in 0..7)
        val octet = control.code or (if (pollFinal) PF else 0) or (ns shl 1) or (nr shl 5)
        val payload = if (control == Ax25Control.I) {
            byteArrayOf(octet.toByte(), Ax25Ui.TEXT_PID.toByte()) + information
        } else {
            byteArrayOf(octet.toByte())
        }
        return Ax25Address.encode(source, destination, command, via, payload).also {
            require(it.size <= Kiss.MAX_TX_BODY)
        }
    }

    companion object {
        private const val PF = 0x10

        fun maxTextBytes(viaCount: Int) = Kiss.MAX_TX_BODY - (2 + viaCount) * Ax25Address.SIZE - 2

        fun decode(body: ByteArray): Ax25ConnectedFrame? {
            val header = Ax25Address.decode(body) ?: return null
            if (header.destination.repeated == header.source.repeated) return null
            var offset = header.controlOffset
            val octet = body[offset++].toInt() and 0xff
            val code = when {
                octet and 1 == 0 -> 0
                octet and 3 == 1 -> octet and 0x0f
                else -> octet and PF.inv()
            }
            val control = Ax25Control.entries.firstOrNull { it.code == code } ?: return null
            val command = header.destination.repeated
            when (control) {
                Ax25Control.I -> if (!command || offset >= body.size ||
                    body[offset++].toInt() and 0xff != Ax25Ui.TEXT_PID
                ) return null
                Ax25Control.SABM, Ax25Control.DISC -> if (!command) return null
                Ax25Control.UA, Ax25Control.DM -> if (command) return null
                else -> Unit
            }
            if (control != Ax25Control.I && offset != body.size) return null
            return Ax25ConnectedFrame(
                header.source.station, header.destination.station, header.via, control, command, octet and PF != 0,
                ns = if (control == Ax25Control.I) (octet shr 1) and 7 else 0,
                nr = if (control == Ax25Control.I || control.supervisory) octet shr 5 else 0,
                information = body.copyOfRange(offset, body.size),
            )
        }
    }
}
