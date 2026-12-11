package de.meshcore.pocketmonitor.packet

import java.io.ByteArrayOutputStream

/** ZInkPacket's transparent KISS port 0. AX.25 bodies here exclude the FCS. */
internal object Kiss {
    const val MAX_TX_BODY = 182
    const val MAX_RX_BODY = 253
    const val BLE_CHUNK_SIZE = 20

    private const val FEND = 0xc0
    private const val FESC = 0xdb
    private const val TFEND = 0xdc
    private const val TFESC = 0xdd
    private const val DATA_PORT_ZERO = 0

    fun encode(body: ByteArray): ByteArray {
        require(body.size in 1..MAX_TX_BODY)
        val wire = ByteArrayOutputStream(body.size + 3)
        wire.write(FEND)
        wire.write(DATA_PORT_ZERO)
        for (byte in body) {
            when (val value = byte.toInt() and 0xff) {
                FEND -> { wire.write(FESC); wire.write(TFEND) }
                FESC -> { wire.write(FESC); wire.write(TFESC) }
                else -> wire.write(value)
            }
        }
        wire.write(FEND)
        return wire.toByteArray()
    }

    class Decoder {
        private enum class State { WAIT, DATA, ESCAPE }

        private val buffer = ByteArray(1 + MAX_RX_BODY)
        private var size = 0
        private var state = State.WAIT

        fun reset() {
            size = 0
            state = State.WAIT
        }

        fun receive(chunk: ByteArray, onBody: (ByteArray) -> Unit) {
            for (byte in chunk) {
                val value = byte.toInt() and 0xff
                if (value == FEND) {
                    val body = if (state == State.DATA && size > 1 && buffer[0].toInt() == DATA_PORT_ZERO) {
                        buffer.copyOfRange(1, size)
                    } else null
                    size = 0
                    state = State.DATA
                    body?.let(onBody)
                } else if (state == State.ESCAPE) {
                    state = State.DATA
                    when (value) {
                        TFEND -> append(FEND)
                        TFESC -> append(FESC)
                        else -> reset()
                    }
                } else if (state == State.DATA) {
                    if (value == FESC) state = State.ESCAPE else append(value)
                }
            }
        }

        private fun append(value: Int) {
            if (size == buffer.size) reset() else buffer[size++] = value.toByte()
        }
    }
}
