package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.RepeaterAdminExchange
import de.meshcore.pocketmonitor.protocol.RepeaterAdminReply
import de.meshcore.pocketmonitor.protocol.RepeaterAdminRequest
import de.meshcore.pocketmonitor.protocol.RepeaterNeighbour
import de.meshcore.pocketmonitor.protocol.RepeaterNeighbourQuery
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RepeaterNeighboursTest {
    private val key = "1234567890ABCDEF" + "00".repeat(24)
    private val prefix = "A1B2C3D4E5F60718"
    private val tag = 0xf2345678L

    @Test
    fun requestUsesFullRepeaterKeyAndLittleEndianPageFields() {
        val query = RepeaterNeighbourQuery(offset = 0x1234, limit = 8)
        assertArrayEquals(
            ("32" + key + "0600083412000878563412").hexToByteArray(),
            query.command(key, nonce = 0x12345678),
        )
        assertEquals(0, RepeaterNeighbourQuery.pageSize(46))
        assertEquals(1, RepeaterNeighbourQuery.pageSize(47))
        assertEquals(2, RepeaterNeighbourQuery.pageSize(54))
        assertEquals(8, RepeaterNeighbourQuery.pageSize(176))
    }

    @Test
    fun pageDecodesUnsignedAgeSignedSnrAndFloodPadding() {
        val query = RepeaterNeighbourQuery(offset = 8, limit = 8)
        val (actualTag, page) = checkNotNull(query.response(frame(tag, total = 10, count = 2) + ByteArray(15), 123))
        assertEquals(tag, actualTag)
        assertEquals(10, page.total)
        assertEquals(123L, page.receivedAtMs)
        assertEquals(0, page.previousOffset)
        assertNull(page.nextOffset)
        assertEquals(List(2) { RepeaterNeighbour(prefix, 4_294_967_295L, -3.25) }, page.entries)
        val firstPage = checkNotNull(RepeaterNeighbourQuery(0, 2).response(frame(tag, 10, 2), 123)).second
        assertNull(firstPage.previousOffset)
        assertEquals(2, firstPage.nextOffset)
    }

    @Test
    fun pageRejectsInvalidCountsTruncationAndNonzeroPadding() {
        val query = RepeaterNeighbourQuery(offset = 2, limit = 2)
        val valid = frame(tag, total = 4, count = 2)
        assertNull(query.response(valid.copyOf(valid.size - 1), 0))
        assertNull(query.response(valid + byteArrayOf(1), 0))
        assertNull(query.response(valid + ByteArray(16), 0))
        assertNull(query.response(frame(tag, total = 4, count = 3), 0))
        assertNull(query.response(frame(tag, total = 3, count = 2), 0))
        assertNull(query.response(frame(tag, total = 4, count = 0), 0))
        val empty = checkNotNull(query.response(frame(tag, total = 1, count = 0) + ByteArray(8), 0)).second
        assertEquals(emptyList<RepeaterNeighbour>(), empty.entries)
        assertEquals(0, empty.previousOffset)
        assertNull(empty.nextOffset)
    }

    @Test
    fun acceptedTagDisambiguatesEarlyAndLateNeighbourReplies() {
        val request = RepeaterAdminRequest.Neighbours(RepeaterNeighbourQuery(offset = 0, limit = 2))
        val early = RepeaterAdminExchange(key, request)
        early.receive(frame(tag - 1, total = 0, count = 0), 1)
        early.receive(frame(tag, total = 1, count = 1), 2)
        assertNull(early.result)
        assertNotNull(early.accept(sent(tag)))
        assertEquals(2L, (early.result as RepeaterAdminReply.Neighbours).page.receivedAtMs)

        val retry = RepeaterAdminExchange(key, request)
        assertNotNull(retry.accept(sent(tag + 1)))
        retry.receive(frame(tag, total = 1, count = 1), 3)
        assertNull(retry.result)
        retry.receive(frame(tag + 1, total = 0, count = 0), 4)
        assertEquals(0, (retry.result as RepeaterAdminReply.Neighbours).page.total)
    }

    private fun frame(tag: Long, total: Int, count: Int): ByteArray =
        ByteBuffer.allocate(10 + 13 * count).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(0x8c.toByte()).put(0).putInt(tag.toInt()).putShort(total.toShort()).putShort(count.toShort())
            repeat(count) { put(prefix.hexToByteArray()).putInt(-1).put((-13).toByte()) }
        }.array()

    private fun sent(tag: Long): ByteArray = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
        .put(6).put(0).putInt(tag.toInt()).putInt(10_000).array()
}
