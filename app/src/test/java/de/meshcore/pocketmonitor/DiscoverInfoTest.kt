package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.*
import org.junit.Assert.*
import org.junit.Test

class DiscoverInfoTest {
    private val key = "AB".repeat(32)
    private val sent = byteArrayOf(6, 0, 1, 2, 3, -1, 0, 1, 0, 0)
    private fun push(text: String) = byteArrayOf(-116, 0, 1, 2, 3, -1, 11, 12, 13, 14) + text.encodeToByteArray()

    @Test fun directRequestsNeedFullKey() {
        val header = byteArrayOf(0x39) + ByteArray(32) { 0xab.toByte() }
        assertArrayEquals(header + byteArrayOf(2, 0), DiscoverInfo.OWNER.command(key))
        assertArrayEquals(header + byteArrayOf(1, 0), DiscoverInfo.REGIONS.command(key))
        assertNull(DiscoverInfo.OWNER.command(key.take(16)))
        assertNull(DiscoverInfo.OWNER.command("0".repeat(64)))
    }

    @Test fun earlyOwnerRetainsLinesAndWaitsForSent() {
        val exchange = DiscoverInfoExchange(DiscoverInfo.OWNER)
        val text = "Test\nBüro\nTestfeld"
        exchange.receive(push(text) + ByteArray(15))
        assertNull(exchange.result)
        assertNull(exchange.accept(sent.take(5).toByteArray()))
        assertNotNull(exchange.accept(sent))
        assertEquals(text, exchange.result)
    }

    @Test fun emptyOwnerKeepsNameAndSeparatorWithOrWithoutPadding() {
        for (padding in 0..15) {
            val exchange = DiscoverInfoExchange(DiscoverInfo.OWNER)
            exchange.accept(sent)
            exchange.receive(push("Test\n") + ByteArray(padding))
            assertEquals("Test\n", exchange.result)
        }
    }

    @Test fun regionsRequireMatchingTag() {
        val exchange = DiscoverInfoExchange(DiscoverInfo.REGIONS)
        exchange.accept(sent)
        exchange.receive(push("Falsch").apply { this[2] = 2 })
        assertNull(exchange.result)
        exchange.receive(push("*,Nord,Süd"))
        assertEquals("*,Nord,Süd", exchange.result)
        assertEquals("", DiscoverInfo.REGIONS.decode(push("") + ByteArray(8)))
    }

    @Test fun rejectsMalformedReplies() {
        assertNull(DiscoverInfo.OWNER.decode(push("Name")))
        assertNull(DiscoverInfo.REGIONS.decode(push("X\u0000Y")))
        assertNull(DiscoverInfo.REGIONS.decode(push("") + ByteArray(16)))
        assertNull(DiscoverInfo.REGIONS.decode(push("") + byteArrayOf(-1)))
        assertNull(DiscoverInfo.REGIONS.decode(ByteArray(9)))
        assertNull(DiscoverInfo.REGIONS.decode(push("x".repeat(167))))
    }

    @Test fun onlyDiscoveredContactStartsDirect() {
        val add = CompanionAction.AddContact(key, "Test", ContactCategory.REPEATER)
        assertEquals(255, CompanionManagement.addContact(add)!![35].toInt() and 255)
        val direct = CompanionManagement.addContact(add.copy(discovered = true))!!
        assertEquals(0, direct[35].toInt())
        assertEquals(2, direct[33].toInt())
    }
}
