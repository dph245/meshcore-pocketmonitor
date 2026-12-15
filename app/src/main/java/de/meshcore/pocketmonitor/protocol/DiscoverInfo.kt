package de.meshcore.pocketmonitor.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException

internal enum class DiscoverInfo(val type: Byte) {
    OWNER(2), REGIONS(1);

    fun command(key: String): ByteArray? {
        if (!key.matches(Regex("[0-9A-Fa-f]{64}")) || key.all { it == '0' }) return null
        return byteArrayOf(57) + key.hexToByteArray() + byteArrayOf(type, 0) // zero-hop return path
    }

    fun decode(frame: ByteArray): String? {
        // Binary push header and tag, then remote clock, text and optional AES padding.
        if (frame.size !in 10..176 || frame[0] != 0x8c.toByte() || frame[1].toInt() != 0) return null
        val end = (10 until frame.size).firstOrNull { frame[it].toInt() == 0 } ?: frame.size
        if (frame.size - end > 15 || (end until frame.size).any { frame[it].toInt() != 0 }) return null
        val text = try {
            frame.decodeToString(10, end, throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            return null
        }
        return when (this) {
            OWNER -> text.takeIf { '\n' in it }
            REGIONS -> text.takeUnless { it.any(Char::isISOControl) }
        }
    }
}

internal class DiscoverInfoExchange(private val info: DiscoverInfo) {
    private val early = linkedMapOf<Long, ByteArray>()
    private var token: Long? = null
    var result: String? = null
        private set

    fun accept(frame: ByteArray): PrivateSendReceipt? {
        val sent = PrivateSendReceipt.decode(frame) ?: return null
        token = sent.token
        early[sent.token]?.let { result = info.decode(it) }
        early.clear()
        return sent
    }

    fun receive(frame: ByteArray) {
        if (frame.size !in 10..176 || frame[0] != 0x8c.toByte() || frame[1].toInt() != 0) return
        val tag = ByteBuffer.wrap(frame, 2, 4).order(ByteOrder.LITTLE_ENDIAN).int.toUInt().toLong()
        if (token == null) {
            if (early.size == 8) early.remove(early.keys.first())
            early[tag] = frame.copyOf()
        } else if (tag == token) result = info.decode(frame)
    }
}
