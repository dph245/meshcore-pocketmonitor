package de.meshcore.pocketmonitor.protocol

import java.nio.charset.CharacterCodingException

internal object RepeaterCli {
    private const val SEND_TEXT: Byte = 0x02
    internal const val DATA_TYPE: Byte = 1
    internal const val COMMAND_TYPE: Byte = 3
    private const val HEADER_SIZE = 13
    private const val PREFIX_SIZE = 3
    private const val MAX_RADIO_TEXT_BYTES = 160
    const val PREFIX_COUNT = 36 * 36

    fun prefix(sequence: Int): String = (sequence % PREFIX_COUNT).toString(36).padStart(2, '0') + "|"

    fun textLimit(mtu: Int): Int = minOf(MAX_RADIO_TEXT_BYTES, mtu - 3 - HEADER_SIZE) - PREFIX_SIZE

    fun textBytes(input: String, limit: Int): ByteArray? {
        if (input.any(Char::isISOControl)) return null
        // The Repeater only echoes the marker when the entire C string exceeds four bytes.
        return GroupSend.textBytes(input.trim().padEnd(2))?.takeIf { it.size <= limit }
    }

    fun command(key: String, prefix: String, text: ByteArray): ByteArray =
        byteArrayOf(SEND_TEXT, DATA_TYPE, 0) + ByteArray(4) + key.take(12).hexToByteArray() +
            prefix.encodeToByteArray() + text

    internal fun replyText(
        frame: ByteArray, offset: Int, prefix: String, mayBeTruncated: Boolean,
    ): Result<String?>? {
        val textStart = offset + PREFIX_SIZE
        if (frame.size < textStart || frame.decodeToString(offset, textStart) != prefix) return null
        if (mayBeTruncated) {
            return Result.failure(IllegalStateException(
                "CLI-Antwort möglicherweise gekürzt. Für lange Antworten BLE-MTU 179 oder TCP verwenden.",
            ))
        }
        return try {
            val text = frame.decodeToString(textStart, frame.size, throwOnInvalidSequence = true)
            if ('\u0000' in text) invalidReply() else Result.success(text)
        } catch (_: CharacterCodingException) {
            invalidReply()
        }
    }

    private fun invalidReply(): Result<String?> =
        Result.failure(IllegalStateException("CLI-Antwort enthält ungültigen Text. Ausführung unbestätigt."))
}
