package de.meshcore.pocketmonitor.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

internal data class RepeaterNeighbour(val prefix: String, val heardSecondsAgo: Long, val snrDb: Double)

internal data class RepeaterNeighbourPage(
    val offset: Int,
    val limit: Int,
    val total: Int,
    val entries: List<RepeaterNeighbour>,
    val receivedAtMs: Long,
) {
    val previousOffset: Int? get() = (offset - limit).coerceAtLeast(0).takeIf { offset > 0 }
    val nextOffset: Int? get() = (offset + entries.size).takeIf { entries.isNotEmpty() && it < total }
}

internal data class RepeaterNeighbourQuery(val offset: Int, val limit: Int) {
    init {
        require(offset in 0..MAX_OFFSET && limit in 1..MAX_PAGE_SIZE)
    }

    fun command(key: String, nonce: Int = Random.nextInt()): ByteArray =
        byteArrayOf(50) + key.hexToByteArray() + ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
            .put(6) // REQ_TYPE_GET_NEIGHBOURS
            .put(0) // Request version
            .put(limit.toByte())
            .putShort(offset.toShort())
            .put(0) // Newest heard first
            .put(PREFIX_BYTES.toByte())
            .putInt(nonce)
            .array()

    fun response(frame: ByteArray, receivedAtMs: Long): Pair<Long, RepeaterNeighbourPage>? {
        if (frame.size < ENTRIES_OFFSET || (frame[0].toInt() and 0xff) != RESPONSE || frame[1] != 0.toByte()) return null
        val fields = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
        val tag = fields.getInt(2).toUInt().toLong()
        val total = fields.getShort(6).toUShort().toInt()
        val count = fields.getShort(8).toUShort().toInt()
        val remaining = (total - offset).coerceAtLeast(0)
        if (count > minOf(limit, remaining) || (count == 0 && remaining > 0)) return null
        val end = ENTRIES_OFFSET + count * ENTRY_BYTES
        if (frame.size !in end..(end + MAX_PADDING) ||
            (end until frame.size).any { frame[it] != 0.toByte() }
        ) return null
        val entries = List(count) { index ->
            val start = ENTRIES_OFFSET + index * ENTRY_BYTES
            val prefixEnd = start + PREFIX_BYTES
            RepeaterNeighbour(
                frame.toHexString(start, prefixEnd, HexFormat.UpperCase),
                fields.getInt(prefixEnd).toUInt().toLong(),
                frame[prefixEnd + 4] / 4.0,
            )
        }
        return tag to RepeaterNeighbourPage(offset, limit, total, entries, receivedAtMs)
    }

    companion object {
        const val RESPONSE = 0x8c
        const val MAX_OFFSET = 0xffff
        const val MIN_MTU = 47 // 44-byte request plus ATT header
        private const val PREFIX_BYTES = 8
        private const val ENTRY_BYTES = PREFIX_BYTES + 5
        private const val ENTRIES_OFFSET = 10
        private const val MAX_PADDING = 15
        private const val MAX_PAGE_SIZE = 8

        fun pageSize(mtu: Int): Int {
            if (mtu < MIN_MTU) return 0
            return ((mtu - 3 - ENTRIES_OFFSET - MAX_PADDING) / ENTRY_BYTES).coerceAtMost(MAX_PAGE_SIZE)
        }
    }
}
