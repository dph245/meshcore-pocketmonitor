package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.CompanionRead
import de.meshcore.pocketmonitor.protocol.PrivateRetryOptions
import de.meshcore.pocketmonitor.protocol.PrivateRoute
import de.meshcore.pocketmonitor.protocol.PrivateSend
import de.meshcore.pocketmonitor.protocol.QueuedMessage
import de.meshcore.pocketmonitor.protocol.RepeaterAdminExchange
import de.meshcore.pocketmonitor.protocol.RepeaterAdminReply
import de.meshcore.pocketmonitor.protocol.RepeaterAdminRequest
import de.meshcore.pocketmonitor.protocol.RepeaterCli
import de.meshcore.pocketmonitor.rx.RxFrame
import de.meshcore.pocketmonitor.rx.isJournalable
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeaterCliTest {
    private val key = "ABCDEF012345" + "00".repeat(26)
    private val marker = RepeaterCli.prefix(11)
    private val sent = "06000000000020030000".hexToByteArray()

    @Test
    fun encodesOneCliTransmissionAndValidatesUtf8ByteBudget() {
        val limit = RepeaterCli.textLimit(176)
        assertEquals(157, limit)
        assertEquals(147, RepeaterCli.textLimit(166))
        val text = checkNotNull(RepeaterCli.textBytes(" x ", limit))
        assertArrayEquals("02010000000000abcdef01234530627c7820".hexToByteArray(),
            RepeaterCli.command(key, marker, text))
        assertNotNull(RepeaterCli.textBytes("ä".repeat(78) + "x", limit))
        assertNull(RepeaterCli.textBytes("ä".repeat(79), limit))
        assertNull(RepeaterCli.textBytes("status\nversion", limit))
        assertNull(RepeaterCli.textBytes(" ", limit))
        assertNull(RepeaterCli.textBytes("\uD800", limit))

        val route = checkNotNull(PrivateRoute.create(1, listOf("FF")))
        val action = CompanionAction.Repeater.RunCli(key, "x", PrivateRetryOptions(
            resetPathForFlood = true, manualRouting = true, manualRoute = route,
        ))
        assertEquals(route, action.options.activeRoute)
        assertEquals(1, action.options.pathAttempts)
        assertEquals(1, action.options.floodAttempts)
        assertFalse(action.options.resetPathForFlood)
    }

    @Test
    fun correlatesReplyWithSenderAndMarkerAfterTransportAndSent() {
        for (v3 in listOf(false, true)) {
            val exchange = RepeaterAdminExchange(key, RepeaterAdminRequest.Cli(marker))
            val expected = queueFrame(v3, "0b|Zeile 1\nZeile 2")
            exchange.receiveCli(queueFrame(v3, "aa|verspätet"), false)
            exchange.receiveCli(expected.copyOf().apply { this[if (v3) 4 else 1] = 0 }, false)
            exchange.receiveCli(queueFrame(v3, "0b|Chat", type = 0), false)
            exchange.receiveCli(queueFrame(v3, "0b|Kommando", type = 3), false)
            assertNotNull(exchange.accept(sent))
            assertNull(exchange.result)
            exchange.receiveCli(expected, false)
            assertEquals("Zeile 1\nZeile 2", (exchange.result as RepeaterAdminReply.Cli).output.getOrThrow())
        }

        val exchange = RepeaterAdminExchange(key, RepeaterAdminRequest.Cli(marker))
        exchange.receiveCli(queueFrame(true, "0b|ok"), false)
        assertNull(exchange.accept(sent.copyOf().apply { this[2] = 1 }))
        val write = CompanionRead(byteArrayOf(2), PrivateSend.SENT)
        write.receive(sent)
        assertNull(write.result)
        assertNull(exchange.result)
        write.acknowledgeWrite()
        assertNotNull(exchange.accept(checkNotNull(write.result)))
        assertEquals("ok", (exchange.result as RepeaterAdminReply.Cli).output.getOrThrow())
    }

    @Test
    fun keepsCliOutsideJournalAndRejectsIncompleteOrInvalidText() {
        for (type in listOf(1, 3)) {
            val frame = queueFrame(true, "0b|Beispiel", type)
            assertTrue(QueuedMessage.isCliFrame(frame))
            assertFalse(RxFrame(0, frame).isJournalable())
            assertNull(QueuedMessage.decode(frame))
        }
        assertTrue(RxFrame(0, queueFrame(true, "Chat", 0)).isJournalable())
        assertTrue(QueuedMessage.cliReply(queueFrame(true, "0b|Teil"), key, marker, true)?.isFailure == true)
        val invalid = queueFrame(false, "0b|") + byteArrayOf(0xc3.toByte())
        assertTrue(QueuedMessage.cliReply(invalid, key, marker, false)?.isFailure == true)
        assertNull(QueuedMessage.cliReply(queueFrame(false, "0b"), key, marker, false))
    }

    private fun queueFrame(v3: Boolean, text: String, type: Int = 1): ByteArray =
        (if (v3) "10f40000" else "07").hexToByteArray() + key.take(12).hexToByteArray() +
            byteArrayOf(0xff.toByte(), type.toByte(), 1, 0, 0, 0) + text.encodeToByteArray()
}
