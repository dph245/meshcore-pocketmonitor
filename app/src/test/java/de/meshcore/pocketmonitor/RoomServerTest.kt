package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.RoomAccess
import de.meshcore.pocketmonitor.protocol.RoomLoginExchange
import de.meshcore.pocketmonitor.protocol.RoomServer
import org.junit.Assert.*
import org.junit.Test

class RoomServerTest {
    private val key = "123456789ABC" + "00".repeat(26)
    private val receipt = "06011234567810270000".hexToByteArray()
    private val writable = "8500123456789ABC785634120201".hexToByteArray()

    @Test
    fun roomSendersUseContactDisplayNamesOnlyForUniqueFourBytePrefixes() {
        val sender = CompanionContact(key, "Ada", 1, 0, 0, "", 0, 0.0, 0.0, 0)
        val unnamed = sender.copy(publicKey = "AB".repeat(32), name = "")
        val collision = sender.copy(publicKey = key.take(8) + "FF".repeat(28),
            type = CompanionContact.TYPE_REPEATER)
        assertEquals(mapOf("12345678" to "Ada", "ABABABAB" to "Ohne Namen"),
            RoomServer.senderNames(listOf(sender, unnamed)))
        assertNull(RoomServer.senderNames(listOf(sender, collision))["12345678"])
        assertNull(RoomServer.senderNames(listOf(sender))["87654321"])
    }

    @Test
    fun loginEncodesFullKeyAndBoundsPasswordByUtf8Bytes() {
        assertArrayEquals(byteArrayOf(26) + key.hexToByteArray(), RoomServer.login(key, ""))
        val maximum = "ä".repeat(7) + "a"
        assertArrayEquals(byteArrayOf(26) + key.hexToByteArray() + maximum.encodeToByteArray(), RoomServer.login(key, maximum))
        assertNull(RoomServer.login(key, "ä".repeat(8)))
        assertNull(RoomServer.login(key, "a\u0000b"))
        assertArrayEquals(byteArrayOf(29) + key.hexToByteArray(), RoomServer.logout(key))
    }

    @Test
    fun earlyRadioReplyNeedsMatchingCompanionReceipt() {
        val login = RoomLoginExchange(key)
        login.receive(writable)
        assertNull(login.result)
        assertNull(login.accept(receipt.copyOf().apply { this[2] = 0 }))
        assertNull(login.result)
        assertEquals(10_000L, login.accept(receipt)?.estimateMs)
        assertEquals(RoomAccess.READ_WRITE, login.result?.access)
    }

    @Test
    fun foreignOrMalformedPushCannotCompleteAcceptedLogin() {
        val login = RoomLoginExchange(key)
        assertNotNull(login.accept(receipt))
        login.receive(writable.copyOf().apply { this[7] = 0 })
        login.receive(writable.copyOf(11))
        assertNull(login.result)
        login.receive("8600123456789ABC".hexToByteArray())
        assertNotNull(login.result)
        assertNull(login.result?.access)
    }

    @Test
    fun invalidatedContactCannotAuthenticateFromConfirmedOrBufferedReply() {
        val accepted = RoomLoginExchange(key)
        assertNotNull(accepted.accept(receipt))
        accepted.invalidateContact()
        accepted.receive(writable)
        assertNull(accepted.result)

        val buffered = RoomLoginExchange(key)
        buffered.receive(writable)
        buffered.invalidateContact()
        assertNotNull(buffered.accept(receipt))
        assertNull(buffered.result)
    }

    @Test
    fun modernAclOverridesLegacyFlagsAndOlderRepliesUseFlags() {
        assertEquals(RoomAccess.READ_ONLY,
            RoomServer.loginReply(writable.copyOf().apply { this[12] = 0 })?.access)
        assertEquals(RoomAccess.READ_WRITE, RoomServer.loginReply(writable.copyOf(12))?.access)
        assertEquals(RoomAccess.READ_ONLY,
            RoomServer.loginReply(writable.copyOf(12).apply { this[1] = 2 })?.access)
    }

    @Test
    fun sendUsesUnsignedCompanionClockAndRoomByteLimit() {
        assertEquals(0xF2345678L, RoomServer.clock("09785634f2".hexToByteArray()))
        assertNull(RoomServer.clock("09ffffffff".hexToByteArray()))
        assertNull(RoomServer.clock("09785634".hexToByteArray()))
        assertEquals(150, RoomServer.textLimit(179))
        assertEquals(84, RoomServer.textLimit(100))
    }
}
