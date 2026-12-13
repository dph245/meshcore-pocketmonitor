package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.security.ServerCredentialTarget
import de.meshcore.pocketmonitor.security.ServerKind
import de.meshcore.pocketmonitor.security.ServerPasswordCipher
import java.security.GeneralSecurityException
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerPasswordCipherTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val target = ServerCredentialTarget("aa".repeat(32), "BB".repeat(32), ServerKind.REPEATER)

    @Test
    fun utf8RoundTripUsesFreshIvAndCanonicalIdentity() {
        val password = "ä".repeat(7) + "x"
        val first = ServerPasswordCipher.encrypt(key, target, password)
        val second = ServerPasswordCipher.encrypt(key, target, password)
        val equivalent = target.copy(companion = target.companion.uppercase(), server = target.server.lowercase())
        assertArrayEquals(target.binding(), equivalent.binding())
        assertFalse(first.copyOfRange(1, 13).contentEquals(second.copyOfRange(1, 13)))
        assertEquals(password, ServerPasswordCipher.decrypt(key, equivalent, first))
        assertEquals(password, ServerPasswordCipher.decrypt(key, target, second))
    }

    @Test
    fun changingCompanionServerKindKeyOrCiphertextRejectsTheRecord() {
        val record = ServerPasswordCipher.encrypt(key, target, "synthetic")
        val otherKey = SecretKeySpec(ByteArray(32) { 0x7f }, "AES")
        val tampered = record.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        for (different in listOf(
            target.copy(companion = "CC".repeat(32)),
            target.copy(server = "BB".repeat(31) + "BC"),
            target.copy(kind = ServerKind.ROOM),
        )) {
            assertThrows(GeneralSecurityException::class.java) {
                ServerPasswordCipher.decrypt(key, different, record)
            }
        }
        assertThrows(GeneralSecurityException::class.java) { ServerPasswordCipher.decrypt(otherKey, target, record) }
        assertThrows(GeneralSecurityException::class.java) { ServerPasswordCipher.decrypt(key, target, tampered) }
    }

    @Test
    fun emptyOverlongOrMalformedRecordsAreRejected() {
        for (password in listOf("", "ä".repeat(8), "a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { ServerPasswordCipher.encrypt(key, target, password) }
        }
        val record = ServerPasswordCipher.encrypt(key, target, "x")
        assertThrows(IllegalArgumentException::class.java) {
            ServerPasswordCipher.decrypt(key, target, record.copyOf(record.size - 1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerPasswordCipher.decrypt(key, target, record.copyOf().apply { this[0] = 0 })
        }
    }
}
