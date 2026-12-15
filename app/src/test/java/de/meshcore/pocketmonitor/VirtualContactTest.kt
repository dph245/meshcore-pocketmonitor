package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.VirtualContact
import org.junit.Assert.*
import org.junit.Test

class VirtualContactTest {
    private val device = CompanionContact("AB".repeat(32), "vTest", 1, 1, 0, "", 7, 0.0, 0.0, 7)
    private val other = device.copy(publicKey = "CD".repeat(32), name = "Test")
    private fun key(vararg contacts: CompanionContact) =
        VirtualContact.key("0.2.7-zinkcore", "Test".encodeToByteArray(), contacts.toList())

    @Test fun onlyUniqueVirtualTailMatches() {
        assertEquals(device.publicKey, key(other, device))
        assertNull(key(device, other))
        assertNull(key(other.copy(name = "vTest"), device))
        assertNull(key(other))
        assertNull(key(device.copy(type = 3)))
        assertNull(key(device.copy(outPathLength = 1)))
        assertNull(key(device.copy(latitude = 1.0)))
        assertNull(key(device.copy(lastModifiedSeconds = 8)))
        assertNull(VirtualContact.key("v1.18.0", "Test".encodeToByteArray(), listOf(device)))
        assertFalse(VirtualContact.supported(null))
        val name = "a".repeat(31)
        assertEquals(device.publicKey, VirtualContact.key("1.18.3-zephcore", name.encodeToByteArray(),
            listOf(device.copy(name = "v" + name.take(30)))))
    }

    @Test fun correctOnlyValidClockRepliesWithDifferentTime() {
        val zero = byteArrayOf(9, 0, 0, 0, 0)
        assertArrayEquals(byteArrayOf(6, 4, 3, 2, 1), VirtualContact.correction(zero, 0x01020304))
        assertNull(VirtualContact.correction(byteArrayOf(9, 1, 0, 0, 0), 1))
        assertNull(VirtualContact.correction(byteArrayOf(1, 2), 123))
        assertNull(VirtualContact.correction(zero.copyOf(4), 123))
        assertNull(VirtualContact.correction(zero, 0x100000000L))
    }
}
