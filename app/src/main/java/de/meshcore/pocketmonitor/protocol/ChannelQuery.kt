package de.meshcore.pocketmonitor.protocol

import java.nio.charset.CharacterCodingException

internal data class ChannelSlot(val index: Int, val channel: RadioChannel) {
    fun signature() = Triple(index, channel.name, channel.identity)
}

internal class ChannelQuery(private val slot: Int? = null, val resetsScope: Boolean = false) : CompanionRead(
    command = when {
        resetsScope -> GroupSend.restoreScope
        slot == null -> byteArrayOf(GET_DEFAULT_FLOOD_SCOPE)
        else -> byteArrayOf(GET_CHANNEL, slot.toByte())
    },
    responseCode = when {
        resetsScope -> CompanionProtocol.OK
        slot == null -> DEFAULT_FLOOD_SCOPE
        else -> CHANNEL_INFO
    },
    responseSubtype = slot,
) {
    val resetConfirmed: Boolean
        get() = resetsScope && result?.contentEquals(byteArrayOf(CompanionProtocol.OK.toByte())) == true

    fun slotReadFailed(frame: ByteArray): Boolean {
        if (slot == null) return false
        val missingSlot = frame.contentEquals(byteArrayOf(CompanionProtocol.ERROR.toByte(), 0x02))
        return !missingSlot && (frame.size != CHANNEL_FRAME_SIZE || frame[0] != CHANNEL_INFO.toByte())
    }

    companion object {
        fun next(slot: Int, slots: Int, scopeQueried: Boolean, mtu: Int, version: Int, dirty: Boolean): ChannelQuery? =
            when {
                dirty && version >= GroupSend.SCOPE_MIN_VERSION -> ChannelQuery(resetsScope = true)
                slot < slots -> ChannelQuery(slot)
                !scopeQueried && mtu >= SCOPE_MTU && version >= SCOPE_MIN_VERSION -> ChannelQuery()
                else -> null
            }

        private const val GET_CHANNEL: Byte = 0x1f
        private const val GET_DEFAULT_FLOOD_SCOPE: Byte = 0x40
        const val CHANNEL_INFO = 0x12
        const val DEFAULT_FLOOD_SCOPE = 0x1c
        const val SCOPE_MIN_VERSION = 10
        const val CHANNEL_FRAME_SIZE = 50
        const val CHANNEL_MTU = 53
        const val SCOPE_MTU = 51

        fun emptySlot(frame: ByteArray): Boolean =
            frame.size == CHANNEL_FRAME_SIZE && frame[0] == CHANNEL_INFO.toByte() &&
                frame[2] == 0.toByte() && (34 until 50).all { frame[it] == 0.toByte() }

        fun configuredSlot(frame: ByteArray): ChannelSlot? {
            if (frame.size != CHANNEL_FRAME_SIZE || frame[0] != CHANNEL_INFO.toByte()) return null
            val name = frame.name(2, 34)?.takeIf { it.isNotEmpty() } ?: return null
            return ChannelSlot(frame[1].toInt() and 0xff, RadioChannel(name, frame.copyOfRange(34, 50)))
        }

        fun defaultScope(frame: ByteArray): FloodScope? {
            if (frame.size != 48 || frame[0] != DEFAULT_FLOOD_SCOPE.toByte()) return null
            val name = frame.name(1, 32)?.takeIf { it.isNotBlank() } ?: return null
            val key = frame.copyOfRange(32, 48)
            if (key.all { it == 0.toByte() }) return null
            // Firmware build defaults can omit the leading '#' from the name field.
            return FloodScope(if (name.startsWith('#')) name else "#$name", key)
        }

        private fun ByteArray.name(start: Int, end: Int): String? {
            val stop = (start until end).firstOrNull { this[it] == 0.toByte() } ?: end
            return try {
                decodeToString(start, stop, throwOnInvalidSequence = true).takeUnless { it.any(Char::isISOControl) }
            } catch (_: CharacterCodingException) {
                null
            }
        }
    }
}
