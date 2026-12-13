package de.meshcore.pocketmonitor.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal enum class RoomAccess { READ_ONLY, READ_WRITE }

internal data class RoomLoginReply(val prefix: String, val access: RoomAccess?)

internal object RoomServer {
    const val TIME_REPLY = 9
    val readTime get() = byteArrayOf(5)

    fun textLimit(mtu: Int): Int = minOf(150, PrivateSend.textLimit(mtu))

    fun senderNames(contacts: List<CompanionContact>): Map<String, String> = contacts
        .groupBy { it.publicKey.take(8) }
        .mapNotNull { (prefix, matches) -> matches.singleOrNull()?.let { prefix to it.displayName } }
        .toMap()

    fun login(key: String, password: String): ByteArray? {
        val bytes = password.encodeToByteArray()
        if (bytes.size > 15 || '\u0000' in password) return null
        return byteArrayOf(26) + key.hexToByteArray() + bytes
    }

    fun logout(key: String): ByteArray = byteArrayOf(29) + key.hexToByteArray()

    fun loginReply(frame: ByteArray): RoomLoginReply? {
        if (frame.size !in setOf(8, 12, 13, 14)) return null
        val flags = frame[1].toInt() and 0xff
        val access = when (frame[0].toInt() and 0xff) {
            0x85 -> {
                // Older Companions expose only the server's legacy flags.
                val writable = if (frame.size >= 13) (frame[12].toInt() and 3) >= 2 else flags in 0..1
                if (writable) RoomAccess.READ_WRITE else RoomAccess.READ_ONLY
            }
            0x86 -> {
                if (frame.size != 8 || flags != 0) return null
                null
            }
            else -> return null
        }
        return RoomLoginReply(frame.toHexString(2, 8, HexFormat.UpperCase), access)
    }

    fun clock(frame: ByteArray): Long? =
        frame.takeIf { it.size == 5 && it[0] == TIME_REPLY.toByte() }?.let {
            ByteBuffer.wrap(it, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int.toUInt().toLong()
                .takeIf { seconds -> seconds < UInt.MAX_VALUE.toLong() }
        }
}

/** One firmware login slot. The radio push can arrive before write and SENT are both confirmed. */
internal class RoomLoginExchange(val key: String) {
    private var received: RoomLoginReply? = null
    private var accepted = false
    var contactInvalidated = false
        private set

    val result: RoomLoginReply? get() = received.takeIf { accepted && !contactInvalidated }

    fun invalidateContact() {
        contactInvalidated = true
        received = null
    }

    fun receive(frame: ByteArray) {
        if (contactInvalidated) return
        val reply = RoomServer.loginReply(frame) ?: return
        if (key.startsWith(reply.prefix) && received == null) received = reply
    }

    fun accept(frame: ByteArray): PrivateSendReceipt? {
        val receipt = PrivateSendReceipt.decode(frame) ?: return null
        if (frame.toHexString(2, 6, HexFormat.UpperCase) != key.take(8) ||
            receipt.estimateMs !in 0..600_000
        ) return null
        accepted = true
        return receipt
    }
}
