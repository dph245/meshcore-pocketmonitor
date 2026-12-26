package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.*
import de.meshcore.pocketmonitor.protocol.DiscoverPath.Next
import org.junit.Assert.*
import org.junit.Test

class DiscoverPathTest {
    private val key = "AB".repeat(32)
    private val ok = byteArrayOf(0)
    private val missing = byteArrayOf(1, 2)

    private fun contact(length: Int, type: Int = 2) = ByteArray(148).apply {
        this[0] = 3
        key.hexToByteArray().copyInto(this, 1)
        this[33] = type.toByte()
        this[34] = 5
        this[35] = length.toByte()
        for (i in 36..99) this[i] = i.toByte()
        "Test".encodeToByteArray().copyInto(this, 100)
        this[144] = 42
    }

    @Test fun zeroHopAndUnknownNeedNoWrites() {
        for (reply in listOf(missing, contact(0, 0), contact(0), contact(64), contact(128))) {
            val path = DiscoverPath(key)
            assertEquals(Next.Send, path.advance(reply))
            assertFalse(path.beginRestore("ok", null))
        }
    }

    @Test fun addressBookRequiresFreshRepeaterWithMatchingFullKey() {
        val request = CompanionAction.ReadContactInfo(key, DiscoverInfo.OWNER)
        for (frame in listOf(missing, contact(0, 0), contact(0, 1), contact(0, 3), contact(0).apply { this[32] = 0 })) {
            assertTrue(DiscoverPath(request).advance(frame) is Next.Stop)
        }
        for (length in listOf(0, 64, 128)) {
            assertEquals(Next.Send, DiscoverPath(request).advance(contact(length)))
        }
    }

    @Test fun addressBookRequiresZeroHopReadbackBeforeEitherRequest() {
        for (info in DiscoverInfo.entries) {
            val request = CompanionAction.ReadContactInfo(key, info)
            val path = DiscoverPath(request)
            assertTrue(path.advance(contact(255)) is Next.Write)
            assertEquals(Next.Read, path.advance(ok))
            assertTrue(path.advance(contact(1)) is Next.Stop)
            assertTrue(DiscoverPath(request).advance(contact(0), path.original) is Next.Write)
        }
    }

    @Test fun restoreDirectOrFloodOnSuccessAndTimeoutWithFreshMetadata() {
        for (length in listOf(1, 63, 66, 96, 129, 149, 255)) {
            for (error in listOf(null, "timeout")) {
                val path = DiscoverPath(CompanionAction.ReadContactInfo(key, DiscoverInfo.REGIONS))
                val before = contact(length)
                val change = (path.advance(before) as Next.Write).bytes
                assertArrayEquals(before.copyOf().apply { this[0] = 9; fill(0, 35, 100) }, change)
                assertEquals(Next.Read, path.advance(ok))
                val fresh = change.copyOf().apply { this[0] = 3 }
                assertEquals(Next.Send, path.advance(fresh))
                val result = if (error == null) "Test\n" else null
                assertTrue(path.beginRestore(result, error))
                fresh[34] = 6
                fresh[100] = 65
                fresh[144] = 43
                val restore = (path.advance(fresh) as Next.Write).bytes
                assertArrayEquals(fresh.copyOf().apply {
                    this[0] = 9
                    before.copyInto(this, 35, 35, 100)
                }, restore)
                assertEquals(Next.Read, path.advance(ok))
                assertEquals(Next.Restored, path.advance(restore.apply { this[0] = 3 }))
                assertEquals(error, path.failure)
                assertEquals(result, path.output)
                assertFalse(path.beginRestore(null, null))
            }
        }
    }

    @Test fun recoveryAfterDisconnectRestoresWithoutRadioRequest() {
        val path = DiscoverPath(key)
        val before = contact(66)
        path.advance(before)
        val recovery = DiscoverPath(key)
        val restore = recovery.advance(contact(0), path.original) as Next.Write
        assertEquals(66, restore.bytes[35].toInt())
        assertEquals(Next.Read, recovery.advance(ok))
        assertEquals(Next.Restored, recovery.advance(before))
        assertNotNull(recovery.failure)
        assertTrue(DiscoverPath(key).advance(missing, path.original) is Next.Stop)
    }

    @Test fun neverOverwriteChangedRouteOrAcceptWrongContact() {
        val path = DiscoverPath(key)
        path.advance(contact(66))
        path.advance(ok)
        assertTrue(path.advance(contact(66)) is Next.Stop)
        assertTrue(path.beginRestore(null, "check"))
        assertTrue(path.advance(contact(1)) is Next.Stop)
        for (bad in listOf(contact(192), contact(150), contact(0, 1), contact(0).apply { this[1] = 0 },
            byteArrayOf(1, 3), ByteArray(147))) {
            assertTrue(DiscoverPath(key).advance(bad) is Next.Stop)
        }
    }

    @Test fun rejectUnexpectedAckAndMismatchedReadback() {
        val path = DiscoverPath(key)
        path.advance(contact(255))
        assertTrue((path.advance(byteArrayOf(0, 0)) as Next.Stop).uncertain)
        val recovery = DiscoverPath(key)
        recovery.advance(contact(0), path.original)
        recovery.advance(ok)
        assertTrue(recovery.advance(contact(0)) is Next.Stop)
        assertFalse(recovery.beginRestore(null, null))
    }

    @Test fun manualSaveAllowsOnlyUnknownOrMatchingTemporaryTargets() {
        val add = CompanionAction.AddContact(key, "Test", ContactCategory.REPEATER, discovered = true)
        assertTrue(add.canWriteDiscovered(missing))
        assertTrue(add.canWriteDiscovered(contact(0, 0)))
        assertFalse(add.canWriteDiscovered(contact(0)))
        assertFalse(add.canWriteDiscovered(contact(0, 0).apply { this[32] = 0 }))
        assertFalse(add.canWriteDiscovered(byteArrayOf(1, 3)))
        assertFalse(add.canWriteDiscovered(byteArrayOf(1, 2, 0)))
        assertFalse(add.copy(discovered = false).canWriteDiscovered(missing))
    }

    @Test fun saveRequiresBothChecksAndExactIdentity() {
        val add = CompanionAction.AddContact(key, "Test", ContactCategory.REPEATER, discovered = true)
        fun matches(bytes: ByteArray) = add.matchesDiscovered(CompanionContact.decode(bytes))
        assertTrue(matches(contact(0)))
        assertTrue(matches(contact(128)))
        assertFalse(matches(contact(1)))
        assertFalse(matches(contact(0, 0)))
        assertFalse(matches(contact(0).apply { this[32] = 0 }))
        assertFalse(matches(contact(0).apply { this[100] = 0 }))
        assertNull(discoverSaveError(true, true))
        assertNotNull(discoverSaveError(false, true))
        assertNotNull(discoverSaveError(true, false))
        assertNotNull(discoverSaveError(true, null))
    }
}
