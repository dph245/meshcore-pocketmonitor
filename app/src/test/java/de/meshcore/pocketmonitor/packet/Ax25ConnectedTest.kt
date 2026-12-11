package de.meshcore.pocketmonitor.packet

import de.meshcore.pocketmonitor.packet.Ax25Control.*
import org.junit.Assert.*
import org.junit.Test

class Ax25ConnectedTest {
    private val a = Ax25Station("PMTEST", 1)
    private val b = Ax25Station("PMLAB", 2)
    private val d1 = Ax25Station("DIGI", 3)
    private val d2 = Ax25Station("DIGI", 4)
    private val link = Ax25Link()
    private var now = 0L

    @Test
    fun wireVectorsAndMalformedBodies() {
        val sabm = Ax25ConnectedFrame(a, b, emptyList(), SABM, true, true)
        val header = "a09a98828440e4a09aa88aa6a863"
        assertArrayEquals((header + "3f").hexToByteArray(), sabm.encode())
        val i = sabm.copy(control = I, ns = 3, nr = 7, information = "ä".encodeToByteArray())
        assertArrayEquals((header + "f6f0c3a4").hexToByteArray(), i.encode())
        assertEquals(7, Ax25ConnectedFrame.decode(i.encode())?.nr)
        assertEquals(3, Ax25ConnectedFrame.decode(i.encode())?.ns)
        assertNull(Ax25ConnectedFrame.decode(i.encode().copyOf(15)))
        assertNull(Ax25ConnectedFrame.decode(sabm.encode() + byteArrayOf(0)))
        assertNull(Ax25ConnectedFrame.decode((header + "7f").hexToByteArray())) // SABME
        assertNull(Ax25ConnectedFrame.decode((header + "0006").hexToByteArray())) // Other PID
        assertNull(Ax25ConnectedFrame.decode(sabm.encode().apply { this[6] = 0x64 })) // Equal C bits
        val via = listOf(Ax25Hop(d1, false), Ax25Hop(d2, true))
        val s = Ax25ConnectedFrame(b, a, via, RNR, false, true, nr = 7)
        val encoded = s.encode()
        assertEquals(0x62, encoded[6].toUByte().toInt())
        assertEquals(0xe4, encoded[13].toUByte().toInt())
        assertEquals(0x66, encoded[20].toUByte().toInt())
        assertEquals(0xe9, encoded[27].toUByte().toInt())
        assertEquals(0xf5, encoded.last().toUByte().toInt())
        assertEquals(via, Ax25ConnectedFrame.decode(encoded)?.via)
    }

    @Test
    fun setupViaValidatesFullyRepeatedReturnRouteAndClosesInOrder() {
        link.connect(Ax25Link.Route(a, b, listOf(d1, d2)))
        assertEquals(listOf(Ax25Hop(d1, false), Ax25Hop(d2, false)), send(SABM).via)
        val returnPath = listOf(Ax25Hop(d2, true), Ax25Hop(d1, true))
        input(UA, pf = false, via = returnPath)
        input(UA, via = returnPath.reversed())
        input(UA, via = returnPath.map { it.copy(repeated = false) })
        assertEquals(Ax25Link.Phase.CONNECTING, link.state.phase)
        input(UA, via = returnPath)
        assertEquals(Ax25Link.Phase.UP, link.state.phase)
        link.send("Text")
        link.disconnect()
        assertTrue(link.state.draining)
        assertEquals(0, send(I).ns)
        assertNull(link.takeOutput())
        input(RR, pf = false, nr = 1, via = returnPath)
        send(DISC)
        input(UA, via = returnPath)
        assertEquals(Ax25Link.Result.CLOSED, link.state.result)
        assertEquals(Ax25Link.Delivery.ACKNOWLEDGED, link.state.messages.single().delivery)
    }

    @Test
    fun inboundSetupReverseRouteAndRemoteDisc() {
        val forward = listOf(Ax25Hop(d1, true), Ax25Hop(d2, true))
        input(SABM, command = true, via = forward)
        assertNull(link.takeOutput())
        input(SABM, command = true, via = forward, accept = true)
        input(SABM, command = true, via = forward, accept = true)
        val ua = send(UA)
        assertFalse(ua.command)
        assertTrue(ua.pollFinal)
        assertEquals(listOf(Ax25Hop(d2, false), Ax25Hop(d1, false)), ua.via)
        assertNull(link.takeOutput())
        link.receive(Ax25ConnectedFrame(d1, a, emptyList(), SABM, true, true), a, true, now)
        assertEquals(d1, send(DM).destination)
        input(DISC, command = true, via = forward)
        assertEquals(Ax25Link.Result.REMOTE_CLOSED, link.state.result)
        send(UA)
    }

    @Test
    fun windowOneDuplexWrapRejectAndDuplicateSuppression() {
        open()
        input(I, command = true, ns = 7, text = "future")
        assertEquals(0, send(REJ).nr)
        input(I, command = true, pf = false, ns = 7, text = "future")
        assertNull(link.takeOutput())
        repeat(10) { index ->
            val sequence = index and 7
            val next = (index + 1) and 7
            link.send("TX-$index")
            link.send("not admitted")
            assertEquals(sequence, send(I).ns)
            // I-frames can piggyback the acknowledgment while carrying data in the other direction.
            input(I, command = true, ns = sequence, nr = next, text = "RX-$index")
            assertEquals(next, send(RR).nr)
            input(I, command = true, ns = sequence, nr = next, text = "duplicate")
            assertEquals(next, send(RR).nr)
        }
        assertEquals(20, link.state.messages.size)
        assertEquals(10, link.state.messages.count { it.delivery == Ax25Link.Delivery.ACKNOWLEDGED })
        assertEquals((0..9).map { "RX-$it" }, link.state.messages.filter {
            it.delivery == Ax25Link.Delivery.RECEIVED
        }.map { it.text })
    }

    @Test
    fun retryStartsAtWriteCompletionAndRetransmitsAfterPoll() {
        open()
        link.send("lost")
        val first = take(I)
        advance(2 * Ax25Link.T1_MS)
        assertNull(link.takeOutput())
        link.written(first, now)
        advance(Ax25Link.T1_MS - 1)
        assertNull(link.takeOutput())
        advance(1)
        assertTrue(send(RR).pollFinal)
        input(RR)
        assertArrayEquals(first.frame.encode(), send(I).encode())
        advance()
        send(RR)
        input(RR, nr = 1)
        assertEquals(Ax25Link.Delivery.ACKNOWLEDGED, link.state.messages.single().delivery)
        assertNull(link.takeOutput())
    }

    @Test
    fun rnrStopsDataAndResumesWithSameSequence() {
        open()
        link.send("pending")
        send(I)
        input(RNR, pf = false)
        assertTrue(link.state.remoteBusy)
        assertFalse(link.state.canSend)
        advance()
        send(RR)
        input(RNR)
        assertNull(link.takeOutput())
        advance()
        val poll = take(RR)
        // Final can arrive before the last GATT callback.
        input(RNR)
        link.written(poll, now)
        input(RR, pf = false)
        assertEquals(0, send(I).ns)
        input(RR, nr = 1, pf = false)
        assertTrue(link.state.canSend)
        assertNull(link.deadline)
    }

    @Test
    fun rejRetriesAreBoundedAndInvalidAckCannotDeliver() {
        open()
        link.send("pending")
        input(RR, pf = false, nr = 1)
        val first = send(I).encode()
        input(RR, pf = false, nr = 3)
        input(RR, nr = 1) // Unsolicited Final
        assertTrue(link.state.waitingForAck)
        repeat(Ax25Link.N2) {
            input(REJ, pf = false)
            input(REJ, pf = false) // Repeated before the serial writer can start.
            assertArrayEquals(first, send(I).encode())
        }
        input(REJ, pf = false)
        assertEquals(Ax25Link.Result.TIMEOUT, link.state.result)
        assertEquals(Ax25Link.Delivery.UNCONFIRMED, link.state.messages.single().delivery)
    }

    @Test
    fun newSetupPreservesOlderReleaseResponseInWriterQueue() {
        open()
        input(DISC, command = true)
        link.connect(Ax25Link.Route(a, b, emptyList()))
        send(UA)
        send(SABM)
    }

    @Test
    fun setupReleaseAndTransportFailuresStopTimers() {
        link.connect(Ax25Link.Route(a, b, emptyList()))
        repeat(Ax25Link.N2 + 1) {
            send(SABM)
            advance()
        }
        assertEquals(Ax25Link.Result.TIMEOUT, link.state.result)
        link.connect(Ax25Link.Route(a, b, emptyList()))
        send(SABM)
        input(DM)
        assertEquals(Ax25Link.Result.REFUSED, link.state.result)
        open()
        link.disconnect()
        repeat(Ax25Link.N2 + 1) {
            send(DISC)
            advance()
        }
        assertEquals(Ax25Link.Result.TIMEOUT, link.state.result)
        open()
        link.send("transport")
        val oldWrite = take(I)
        link.transportLost()
        link.written(oldWrite, now)
        assertNull(link.deadline)
        assertEquals(Ax25Link.Result.TRANSPORT_LOST, link.state.result)
        assertEquals(Ax25Link.Delivery.UNCONFIRMED, link.state.messages.single().delivery)
    }

    private fun open() {
        link.connect(Ax25Link.Route(a, b, emptyList()))
        send(SABM)
        input(UA)
        assertEquals(Ax25Link.Phase.UP, link.state.phase)
    }

    private fun input(
        control: Ax25Control, command: Boolean = false, pf: Boolean = true, ns: Int = 0, nr: Int = 0,
        text: String = "", via: List<Ax25Hop> = emptyList(), accept: Boolean = false,
    ) {
        val wire = Ax25ConnectedFrame(b, a, via, control, command, pf, ns, nr, text.encodeToByteArray()).encode()
        link.receive(checkNotNull(Ax25ConnectedFrame.decode(wire)), a, accept, now)
    }

    private fun take(control: Ax25Control): Ax25Link.Output {
        val output = checkNotNull(link.takeOutput()) { "Expected $control" }
        assertEquals(control, output.frame.control)
        return output
    }

    private fun send(control: Ax25Control): Ax25ConnectedFrame = take(control).also { link.written(it, now) }.frame

    private fun advance(ms: Long = Ax25Link.T1_MS) {
        now += ms
        link.tick(now)
    }
}
