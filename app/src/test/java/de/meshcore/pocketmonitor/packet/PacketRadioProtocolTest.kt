package de.meshcore.pocketmonitor.packet

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketRadioProtocolTest {
    // Destination APRS, source N0CALL-7, UI/PID F0, "Hi"; no on-air FCS.
    private val ui = "82a0a4a64040e09c60868298986f03f04869".hexToByteArray()

    @Test
    fun encodesUiCommandWithIndependentWireVector() {
        val source = Ax25Station.parse("n0call-7")!!
        val destination = Ax25Station.parse("APRS")!!
        assertArrayEquals(ui, Ax25Ui.encodeText(source, destination, "Hi"))
        val decoded = Ax25Ui.decode(ui)!!
        assertEquals(source, decoded.source)
        assertEquals(destination, decoded.destination)
        assertEquals("Hi", decoded.textForMonitor())
        assertFalse(decoded.pollFinal)
        assertTrue(decoded.via.isEmpty())
    }

    @Test
    fun decodesDigipeaterFlagPollFinalAndEscapedPid() {
        val wire = "82a0a4a64040e09c60868298986eae92888a6240e513ff01c0db".hexToByteArray()
        val decoded = Ax25Ui.decode(wire)!!
        assertEquals(listOf(Ax25Hop(Ax25Station("WIDE1", 2), true)), decoded.via)
        assertTrue(decoded.pollFinal)
        assertEquals(0xff01, decoded.pid)
        assertArrayEquals("c0db".hexToByteArray(), decoded.information)
        assertEquals("c0 db", decoded.textForMonitor())
        assertNull(Ax25Ui.decode(wire.copyOf(23)))
    }

    @Test
    fun rejectsInvalidAddressChainAndNonUiControl() {
        assertNull(Ax25Ui.decode(ui.copyOf(15)))
        assertNull(Ax25Ui.decode(ui.copyOf().apply { this[6] = 0xe1.toByte() }))
        assertNull(Ax25Ui.decode(ui.copyOf().apply { this[7] = 0x9d.toByte() }))
        assertNull(Ax25Ui.decode(ui.copyOf().apply { this[8] = 0x40 }))
        assertNull(Ax25Ui.decode(ui.copyOf().apply { this[13] = 0x0f }))
        assertNull(Ax25Ui.decode(ui.copyOf().apply { this[14] = 0x2f }))
        val via = "ae92888a624060".hexToByteArray()
        val prefix = ui.copyOfRange(0, 14).apply { this[13] = 0x6e }
        val tail = "ae92888a62406103f0".hexToByteArray()
        val sixVias = prefix + List(5) { via }.fold(byteArrayOf()) { path, hop -> path + hop } + tail
        assertEquals(6, Ax25Ui.decode(sixVias)!!.via.size)
        assertNull(Ax25Ui.decode(prefix + via + sixVias.copyOfRange(14, sixVias.size)))
    }

    @Test
    fun validatesStationAndUtf8ByteLimits() {
        val source = Ax25Station.parse(" n0call-15 ")!!
        val destination = Ax25Station.parse("aprs-0")!!
        assertEquals("N0CALL-15", source.toString())
        assertEquals(0, destination.ssid)
        for (invalid in listOf("", "TOOLONG", "N0CALL-", "N0CALL-16", "N0CALL--1", "NØCALL", "N0 CALL", "ß")) {
            assertNull(invalid, Ax25Station.parse(invalid))
        }
        val full = "ä".repeat(83)
        val frame = Ax25Ui.encodeText(source, destination, full)
        assertEquals(182, frame.size)
        assertEquals(full, Ax25Ui.decode(frame)!!.textForMonitor())
        assertThrows(IllegalArgumentException::class.java) { Ax25Ui.encodeText(source, destination, full + "!") }
        val binary = ui.copyOf().apply { this[lastIndex] = 0xff.toByte() }
        assertEquals("48 ff", Ax25Ui.decode(binary)!!.textForMonitor())
    }

    @Test
    fun decodesMultipleFramesAndEscapesAtEveryFragmentBoundary() {
        val escapedBody = ui + "c0db".hexToByteArray()
        val golden = "c00082a0a4a64040e09c60868298986f03f04869dbdcdbddc0".hexToByteArray()
        assertArrayEquals(golden, Kiss.encode(escapedBody))
        val combined = golden + golden.copyOfRange(1, golden.size)
        for (split in 0..combined.size) {
            val decoder = Kiss.Decoder()
            val received = mutableListOf<ByteArray>()
            decoder.receive(combined.copyOfRange(0, split), received::add)
            decoder.receive(combined.copyOfRange(split, combined.size), received::add)
            assertEquals(2, received.size)
            received.forEach { assertArrayEquals(escapedBody, it) }
        }
    }

    @Test
    fun ignoresNoiseOtherPortsCommandsAndBadEscapesThenResynchronizes() {
        val junk = "00ffc000db10aac000dbc01042c00142c000c0".hexToByteArray()
        val received = mutableListOf<ByteArray>()
        Kiss.Decoder().receive(junk + Kiss.encode(ui), received::add)
        assertArrayEquals(ui, received.single())
    }

    @Test
    fun clearsIncompleteFramesOnDisconnect() {
        val decoder = Kiss.Decoder()
        val received = mutableListOf<ByteArray>()
        decoder.receive("c00041db".hexToByteArray(), received::add)
        decoder.reset()
        decoder.receive("dc42c0".hexToByteArray(), received::add)
        assertTrue(received.isEmpty())
        decoder.receive(Kiss.encode(ui), received::add)
        assertArrayEquals(ui, received.single())
    }

    @Test
    fun limitsReceiveBufferAndRecoversAfterOverflow() {
        val valid = ui.copyOf(253)
        val oversized = ui.copyOf(254)
        val stream = "c000".hexToByteArray() + valid + "c000".hexToByteArray() + oversized + Kiss.encode(ui)
        val received = mutableListOf<ByteArray>()
        val decoder = Kiss.Decoder()
        for (rangeStart in stream.indices step 20) {
            decoder.receive(stream.copyOfRange(rangeStart, minOf(stream.size, rangeStart + 20)), received::add)
        }
        assertEquals(2, received.size)
        assertArrayEquals(valid, received[0])
        assertNotNull(Ax25Ui.decode(received[0]))
        assertArrayEquals(ui, received[1])
        assertThrows(IllegalArgumentException::class.java) { Kiss.encode(ByteArray(183)) }
    }
}
