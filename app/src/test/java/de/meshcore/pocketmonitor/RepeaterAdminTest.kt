package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.CompanionRead
import de.meshcore.pocketmonitor.protocol.PrivateSend
import de.meshcore.pocketmonitor.protocol.RepeaterAccess
import de.meshcore.pocketmonitor.protocol.RepeaterAdmin
import de.meshcore.pocketmonitor.protocol.RepeaterAdminExchange
import de.meshcore.pocketmonitor.protocol.RepeaterAdminReply
import de.meshcore.pocketmonitor.protocol.RepeaterAdminRequest
import de.meshcore.pocketmonitor.protocol.RepeaterStatus
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RepeaterAdminTest {
    private val keyBytes = ByteArray(32) { (it + 1).toByte() }
    private val key = keyBytes.toHexString(HexFormat.UpperCase)
    private val prefix = keyBytes.copyOf(6)

    @Test
    fun commandsUseTheFullKeyAndLimitPasswordBytes() {
        assertArrayEquals(byteArrayOf(26) + keyBytes, RepeaterAdmin.login(key, ""))
        assertArrayEquals(byteArrayOf(26) + keyBytes + "ä".encodeToByteArray(), RepeaterAdmin.login(key, "ä"))
        assertArrayEquals(byteArrayOf(27) + keyBytes, RepeaterAdmin.statusRequest(key))
        assertNotNull(RepeaterAdmin.login(key, "ä".repeat(7) + "x"))
        assertNull(RepeaterAdmin.login(key, "ä".repeat(8)))
        assertNull(RepeaterAdmin.login(key, "ab\u0000c"))
        assertNull(RepeaterAdmin.login(key, "\tabc"))
    }

    @Test
    fun loginRequiresMatchingSentAndSixBytePushInEitherOrder() {
        val exchange = RepeaterAdminExchange(key, RepeaterAdminRequest.Login)
        val admin = loginReply(1, 3)
        exchange.receive(admin.copyOf().apply { this[7] = 0 }, 123)
        exchange.receive(admin, 123)
        assertNull(exchange.result)
        assertNull(exchange.accept(sent(byteArrayOf(1, 2, 3, 0))))
        assertNull(exchange.result)
        val command = CompanionRead(checkNotNull(RepeaterAdmin.login(key, "")), PrivateSend.SENT)
        command.receive(admin)
        command.receive(sent(keyBytes.copyOf(4)))
        assertNull(command.result)
        assertNull(exchange.result)
        command.acknowledgeWrite()
        assertNotNull(exchange.accept(checkNotNull(command.result)))
        assertEquals(RepeaterAdminReply.Login(RepeaterAccess.ADMIN), exchange.result)

        val denied = RepeaterAdminExchange(key, RepeaterAdminRequest.Login)
        assertNotNull(denied.accept(sent(keyBytes.copyOf(4))))
        denied.receive(byteArrayOf(0x86.toByte(), 0) + prefix, 123)
        assertEquals(RepeaterAdminReply.Login(null), denied.result)
    }

    @Test
    fun loginKeepsAclRolesAndRejectsInconsistentAdminFlags() {
        val exchange = RepeaterAdminExchange(key, RepeaterAdminRequest.Login)
        exchange.accept(sent(keyBytes.copyOf(4)))
        exchange.receive(loginReply(1, 0), 123)
        exchange.receive(statusReply(), 123)
        assertNull(exchange.result)
        exchange.receive(loginReply(0, 0x42), 123)
        assertEquals(RepeaterAdminReply.Login(RepeaterAccess.READ_WRITE), exchange.result)

        val guest = RepeaterAdminExchange(key, RepeaterAdminRequest.Login)
        guest.accept(sent(keyBytes.copyOf(4)))
        guest.receive(loginReply(0, 0), 123)
        assertEquals(RepeaterAdminReply.Login(RepeaterAccess.GUEST), guest.result)

        val legacy = RepeaterAdminExchange(key, RepeaterAdminRequest.Login)
        legacy.accept(sent(keyBytes.copyOf(4)))
        legacy.receive(byteArrayOf(0x85.toByte(), 0) + prefix, 123)
        assertEquals(RepeaterAdminReply.Login(RepeaterAccess.LEGACY_USER), legacy.result)
    }

    @Test
    fun statusUsesThePrefixRatherThanTheSentTagAndDecodesPaddedStats() {
        val exchange = RepeaterAdminExchange(key, RepeaterAdminRequest.Status)
        val status = statusReply()
        exchange.receive(loginReply(1, 3), 123)
        exchange.receive(status.copyOf(63), 123)
        exchange.receive(status + byteArrayOf(1), 123)
        exchange.receive(status + ByteArray(16), 123)
        exchange.receive(status.copyOf().apply { this[7] = 0 }, 123)
        assertNotNull(exchange.accept(sent(byteArrayOf(7, 8, 9, 10))))
        assertNull(exchange.result)
        exchange.receive(status + ByteArray(15), 123)
        assertEquals(
            RepeaterAdminReply.Status(RepeaterStatus(
                4190, 5, -112, -98, 4_294_967_295L, 2, 3, 4, 5, 6, 7, 8,
                0x8001, -3.25, 0xffff, 10, 11, 12,
            ), 123),
            exchange.result,
        )
    }

    private fun loginReply(adminFlag: Int, permissions: Int): ByteArray =
        byteArrayOf(0x85.toByte(), adminFlag.toByte()) + prefix + ByteArray(4) +
            byteArrayOf(permissions.toByte(), 8)

    private fun sent(token: ByteArray): ByteArray = byteArrayOf(6, 0) + token + byteArrayOf(10, 0, 0, 0)

    private fun statusReply(): ByteArray {
        val fields = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
        fields.putShort(4190).putShort(5).putShort(-112).putShort(-98)
        fields.putInt(-1).putInt(2).putInt(3).putInt(4).putInt(5).putInt(6).putInt(7).putInt(8)
        fields.putShort(0x8001.toShort()).putShort(-13).putShort(-1).putShort(10).putInt(11).putInt(12)
        return byteArrayOf(0x87.toByte(), 0) + prefix + fields.array()
    }
}
