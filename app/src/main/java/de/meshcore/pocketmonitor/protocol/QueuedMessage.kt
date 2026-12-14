package de.meshcore.pocketmonitor.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException

internal sealed interface MessageAddress {
    data class Channel(val slot: Int) : MessageAddress
    data class Contact(val prefix: String) : MessageAddress
}

internal data class QueuedMessage(
    val address: MessageAddress,
    val timestampSeconds: Long,
    val text: String,
    val signedSenderPrefix: String?,
) {
    companion object {
        const val NEXT = 0x0a
        const val EMPTY = 0x0a
        const val WAITING = 0x83
        const val MIN_BLE_SYNC_MTU = 176
        private const val CONTACT = 0x07
        private const val CHANNEL = 0x08
        private const val CONTACT_V3 = 0x10
        private const val CHANNEL_V3 = 0x11
        private const val CHANNEL_DATA = 0x1b

        fun isQueueEntry(code: Int?) =
            code == CONTACT || code == CHANNEL || code == CONTACT_V3 || code == CHANNEL_V3 || code == CHANNEL_DATA

        // A notification at the ATT limit can be a complete frame or a prefix of a longer frame.
        fun mayBeTruncated(size: Int, mtu: Int): Boolean =
            mtu < CompanionProtocol.FULL_FRAME_MTU && size == mtu - 3

        fun isCliFrame(frame: ByteArray): Boolean {
            val start = contactAddressStart(frame) ?: return false
            return when (frame.getOrNull(start + 7)) {
                RepeaterCli.DATA_TYPE, RepeaterCli.COMMAND_TYPE -> true
                else -> false
            }
        }

        fun cliReply(
            frame: ByteArray, key: String, prefix: String, mayBeTruncated: Boolean,
        ): Result<String?>? {
            val start = contactAddressStart(frame) ?: return null
            val pathOffset = start + 6
            if (frame.getOrNull(pathOffset + 1) != RepeaterCli.DATA_TYPE ||
                frame.toHexString(start, pathOffset, HexFormat.UpperCase) != key.take(12)
            ) return null
            return RepeaterCli.replyText(frame, pathOffset + 6, prefix, mayBeTruncated)
        }

        private fun contactAddressStart(frame: ByteArray): Int? =
            when (frame.firstOrNull()?.toInt()?.and(0xff)) {
                CONTACT -> 1
                CONTACT_V3 -> 4
                else -> null
            }

        fun decode(frame: ByteArray): QueuedMessage? {
            val code = frame.firstOrNull()?.toInt()?.and(0xff)
            val addressStart = when (code) {
                CONTACT, CHANNEL -> 1
                CONTACT_V3, CHANNEL_V3 -> 4 // SNR and two reserved bytes.
                else -> return null
            }
            val private = code == CONTACT || code == CONTACT_V3
            val pathOffset = addressStart + if (private) 6 else 1
            val timestampOffset = pathOffset + 2
            val timestampEnd = timestampOffset + 4
            if (frame.size < timestampEnd) return null
            val type = frame[pathOffset + 1].toInt()
            if (type != 0 && !(private && type == 2)) return null
            val textOffset = timestampEnd + if (type == 2) 4 else 0
            if (frame.size < textOffset) return null
            val text = try {
                frame.decodeToString(textOffset, frame.size, throwOnInvalidSequence = true)
                    .takeUnless { '\u0000' in it } ?: return null
            } catch (_: CharacterCodingException) {
                return null
            }
            val address = if (private) {
                MessageAddress.Contact(frame.toHexString(addressStart, pathOffset, HexFormat.UpperCase))
            } else {
                MessageAddress.Channel(frame[addressStart].toInt() and 0xff)
            }
            return QueuedMessage(
                address,
                ByteBuffer.wrap(frame, timestampOffset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toUInt().toLong(),
                text,
                if (type == 2) frame.toHexString(timestampEnd, textOffset, HexFormat.UpperCase) else null,
            )
        }
    }
}

/** One session's dequeue state, confined to the companion handler. */
internal class MessageSyncQueue {
    var waiting = true
    var step: MessageSyncStep? = null
        private set
    var writerReady = false
    private var resumeAfterLateReply = false
    private var pendingCommits = 0
    val hasPendingCommits get() = pendingCommits != 0

    fun begin(): MessageSyncStep? {
        if (!waiting || step != null || !writerReady || hasPendingCommits) return null
        waiting = false
        resumeAfterLateReply = false
        return MessageSyncStep().also { step = it }
    }

    fun end(more: Boolean = false) {
        // A pre-timeout WAITING must not trigger a retry until the late reply is handled.
        resumeAfterLateReply = !more && waiting && step?.awaitingReply == true
        step = null
        waiting = more
    }

    fun receive(frame: ByteArray): MessageSyncStep? {
        val active = step
        if (active != null) return active.takeIf { it.receive(frame) }
        // A late NO_MORE_MESSAGES needs no writer commit.
        if (frame.singleOrNull() == QueuedMessage.EMPTY.toByte()) entryHandled(null)
        return null
    }

    fun queued() {
        pendingCommits++
    }

    fun committed(owner: MessageSyncStep?) {
        check(pendingCommits > 0)
        pendingCommits--
        entryHandled(owner)
    }

    fun entryHandled(owner: MessageSyncStep?) {
        if (owner != null && owner === step) owner.entryHandled()
        if (owner == null && step == null && resumeAfterLateReply) {
            resumeAfterLateReply = false
            waiting = true
        }
    }
}

/** A dequeue step has no request ID. Its reply can precede the GATT write callback. */
internal class MessageSyncStep {
    val command = byteArrayOf(QueuedMessage.NEXT.toByte())
    var writeComplete = false
        private set
    private var entryHandled = false
    private var replyCode: Int? = null
    val awaitingReply: Boolean get() = writeComplete && replyCode == null
    // Only the transport and firmware reply have a deadline. Once both arrived,
    // the writer owns the entry until commit or session failure.
    fun timeoutReason(): String? = when {
        !writeComplete -> "Schreibbestätigung fehlt"
        replyCode != null -> null
        else -> "Zeitüberschreitung bei der Companion-Antwort"
    }

    enum class Result { NEXT, EMPTY, REJECTED, MALFORMED }

    val result: Result?
        get() = if (!writeComplete) null else when (replyCode) {
            QueuedMessage.EMPTY -> Result.EMPTY
            CompanionProtocol.ERROR, CompanionProtocol.DISABLED -> Result.REJECTED
            INVALID_REPLY -> Result.MALFORMED
            null -> null
            else -> Result.NEXT.takeIf { entryHandled }
        }

    fun acknowledgeWrite() {
        writeComplete = true
    }

    fun entryHandled() {
        entryHandled = true
    }

    // True only for a newly accepted queue entry. The caller handles it before requesting the next entry.
    fun receive(frame: ByteArray): Boolean {
        if (replyCode != null) return false
        val code = frame.firstOrNull()?.toInt()?.and(0xff)
        if (QueuedMessage.isQueueEntry(code)) {
            replyCode = code
            return true
        }
        replyCode = when (code) {
            QueuedMessage.EMPTY, CompanionProtocol.DISABLED -> if (frame.size == 1) code else INVALID_REPLY
            CompanionProtocol.ERROR -> if (frame.size == 2) code else INVALID_REPLY
            else -> null
        }
        return false
    }

    private companion object {
        const val INVALID_REPLY = -1
    }
}

internal fun splitChannelText(text: String): Pair<String?, String> {
    val separator = text.indexOf(": ")
    return if (separator > 0) text.substring(0, separator) to text.substring(separator + 2)
    else null to text
}
