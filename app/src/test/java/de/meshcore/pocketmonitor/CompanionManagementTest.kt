package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.AutoAddContactType
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.CompanionGps
import de.meshcore.pocketmonitor.protocol.CompanionManagement
import de.meshcore.pocketmonitor.protocol.CompanionPosition
import de.meshcore.pocketmonitor.protocol.CompanionRead
import de.meshcore.pocketmonitor.protocol.ContactCategory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionManagementTest {
    @Test
    fun rebootHasNoSuccessReplyButCanBeRejected() {
        val command = CompanionManagement.rebootCommand()
        assertArrayEquals("137265626f6f74".hexToByteArray(), command)
        val request = CompanionRead(command, responseCode = null)
        request.receive(byteArrayOf())
        request.receive(byteArrayOf(0))
        request.acknowledgeWrite()
        assertTrue(request.writeAcknowledged)
        assertNull(request.result)

        val rejected = byteArrayOf(1, 1)
        request.receive(rejected)
        assertArrayEquals(rejected, request.result)
    }

    @Test
    fun selfAdvertRoutesHaveDistinctModeBytes() {
        assertArrayEquals(byteArrayOf(0x07, 0x00), CompanionManagement.advertCommand(flood = false))
        assertArrayEquals(byteArrayOf(0x07, 0x01), CompanionManagement.advertCommand(flood = true))
    }

    @Test
    fun positionUsesSignedLittleEndianMicrodegrees() {
        val position = checkNotNull(CompanionPosition.parse(" -1,234567 ", "2.345678"))
        val command = "0e7929edffceca2300".hexToByteArray()
        assertArrayEquals(command, CompanionManagement.positionCommand(position))
        assertArrayEquals("0e0000000000000000".hexToByteArray(), CompanionManagement.positionCommand(CompanionPosition.ZERO))
        val selfInfo = ByteArray(36).apply { this[0] = 0x05 } + command.copyOfRange(1, 9)
        assertEquals(position, CompanionManagement.selfPosition(selfInfo))
        assertNull(CompanionManagement.selfPosition(selfInfo.copyOf(43)))
        assertNull(CompanionManagement.selfPosition(selfInfo.copyOf().apply { this[43] = 0x7f }))
        assertEquals(CompanionPosition(-90_000_000, 180_000_000), CompanionPosition.parse("-90", "180"))
        assertEquals(CompanionPosition(52_123_457, 13_000_000), CompanionPosition.fromDegrees(52.1234567, 13.0))
        assertNull(CompanionPosition.parse("90.0000001", "1"))
        assertNull(CompanionPosition.parse("0", "-180.0000001"))
        assertNull(CompanionPosition.parse("NaN", "0"))
    }

    @Test
    fun advertLocationCommandPreservesContactAndTelemetryFlagsAndOmitsMultiAck() {
        val info = ByteArray(58).apply {
            this[0] = 0x05
            this[44] = 0x01
            this[45] = 0x02
            this[46] = 0x39
            this[47] = 0xa5.toByte()
        }
        val settings = checkNotNull(CompanionManagement.otherParams(info))
        assertTrue(settings.advertLocationEnabled)
        assertArrayEquals("26a53900".hexToByteArray(),
            CompanionManagement.otherParamCommand(settings, CompanionAction.SetAdvertLocation(false)))
        assertArrayEquals("26a53901".hexToByteArray(),
            CompanionManagement.otherParamCommand(settings, CompanionAction.SetAdvertLocation(true)))
        assertNull(CompanionManagement.otherParams(info.copyOf(47)))
        assertNull(CompanionManagement.otherParams(info.copyOf().apply { this[0] = 0x01 }))
    }

    @Test
    fun multiAcksPreservesOtherParamsAndDecodesOnlyBinaryValues() {
        val info = ByteArray(58).apply {
            this[0] = 0x05
            this[45] = 0x02 // Preserve the full advert-location policy.
            this[46] = 0x39
            this[47] = 0xa5.toByte()
        }
        val off = checkNotNull(CompanionManagement.otherParams(info))
        assertEquals(false, off.multiAcks)
        assertArrayEquals("26a5390201".hexToByteArray(),
            CompanionManagement.otherParamCommand(off, CompanionAction.SetMultiAcks(true)))
        info[44] = 1
        val on = checkNotNull(CompanionManagement.otherParams(info))
        assertEquals(true, on.multiAcks)
        assertArrayEquals("26a5390200".hexToByteArray(),
            CompanionManagement.otherParamCommand(on, CompanionAction.SetMultiAcks(false)))
        info[44] = 2
        assertNull(checkNotNull(CompanionManagement.otherParams(info)).multiAcks)
    }

    @Test
    fun pathHashWidthUsesZeroBasedModesAndRequiresCompleteDeviceInfo() {
        val info = ByteArray(82).apply {
            this[0] = 0x0d
            this[1] = 10
        }
        for (width in 1..3) {
            val mode = (width - 1).toByte()
            info[81] = mode
            assertEquals(width, CompanionManagement.pathHashWidth(info))
            assertArrayEquals(byteArrayOf(0x3d, 0, mode), CompanionManagement.pathHashCommand(width))
        }
        assertNull(CompanionManagement.pathHashWidth(info.copyOf(81)))
        assertNull(CompanionManagement.pathHashWidth(info.copyOf().apply { this[0] = 0x05 }))
        assertNull(CompanionManagement.pathHashWidth(info.copyOf().apply { this[1] = 9 }))
        assertNull(CompanionManagement.pathHashWidth(info.copyOf().apply { this[81] = 3 }))
        assertNull(CompanionManagement.pathHashCommand(0))
        assertNull(CompanionManagement.pathHashCommand(4))
    }

    @Test
    fun gpsCustomVariableDistinguishesOnOffAndMissingModule() {
        fun settings(value: String) = CompanionManagement.gpsSetting(byteArrayOf(0x15) + value.encodeToByteArray())
        assertEquals(CompanionGps.ENABLED, settings("gps:1,gps_interval:10,meshtimesync:0"))
        assertEquals(CompanionGps.DISABLED, settings("gps_interval:10,gps:0"))
        assertEquals(CompanionGps.UNAVAILABLE, settings(""))
        assertEquals(CompanionGps.UNAVAILABLE, settings("gps_interval:10"))
        assertEquals(CompanionGps.UNKNOWN, settings("gps:"))
        assertEquals(CompanionGps.UNKNOWN, settings("gps:1,gps:0"))
        assertEquals(CompanionGps.UNKNOWN, CompanionManagement.gpsSetting(byteArrayOf(0x01, 0x01)))
        assertArrayEquals(byteArrayOf(0x29) + "gps:1".encodeToByteArray(), CompanionManagement.gpsCommand(true))
        assertArrayEquals(byteArrayOf(0x29) + "gps:0".encodeToByteArray(), CompanionManagement.gpsCommand(false))
    }

    @Test
    fun defaultScopeUsesFixedUtf8FieldAndVerifiesReturnedNameAndKey() {
        val set = checkNotNull(CompanionManagement.scopeCommand(" grüße "))
        val name = "#grüße".encodeToByteArray()
        assertArrayEquals(byteArrayOf(0x3f) + name.copyOf(31) +
            "6ee2ba1397d3b2785eeecb3efe1889f3".hexToByteArray(), set)

        val readBack = set.copyOf().apply {
            this[0] = 0x1c
            this[2 + name.size] = 0x7f // stale bytes beyond the terminator
        }
        assertTrue(CompanionManagement.scopeMatches(set, readBack))
        assertFalse(CompanionManagement.scopeMatches(set, readBack.copyOf().apply { this[47] = 0 }))
        assertFalse(CompanionManagement.scopeMatches(set, byteArrayOf(1, 2)))
        assertNull(CompanionManagement.scopeCommand("ä".repeat(15)))
        assertNull(CompanionManagement.scopeCommand("#de ni"))

        val clear = checkNotNull(CompanionManagement.scopeCommand(""))
        assertArrayEquals(byteArrayOf(0x3f), clear)
        assertTrue(CompanionManagement.scopeMatches(clear, byteArrayOf(0x1c)))
        assertFalse(CompanionManagement.scopeMatches(clear, readBack))
    }

    @Test
    fun contactCommandsUseFullKeyAndInitializeNewContactWithoutLearnedPath() {
        val key = "ab".repeat(32)
        for (category in listOf(ContactCategory.CHAT, ContactCategory.REPEATER, ContactCategory.ROOMSERVER)) {
            val action = CompanionAction.AddContact(key, "Möwe", category)
            val add = checkNotNull(CompanionManagement.addContact(action))
            assertEquals(0x09, add[0].toInt())
            assertEquals(144, add.size)
            val nameEnd = 100 + "Möwe".encodeToByteArray().size
            assertArrayEquals(ByteArray(144 - nameEnd), add.copyOfRange(nameEnd, 144))
            val contact = checkNotNull(CompanionContact.decode(add.copyOf(148).apply { this[0] = 3 }))
            assertEquals(key.uppercase(), contact.publicKey)
            assertEquals(255, contact.outPathLength)
            assertEquals("Möwe", contact.name)
            assertTrue(category.contains(contact))
            assertFalse(ContactCategory.OTHER.contains(contact))
        }
        assertArrayEquals(byteArrayOf(0x0f) + key.hexToByteArray(), CompanionManagement.removeContact(key))
        assertNull(CompanionManagement.removeContact(key.dropLast(1)))
        assertNull(CompanionManagement.addContact(CompanionAction.AddContact(key, "ä".repeat(16), ContactCategory.CHAT)))
    }

    @Test
    fun favoriteChangesOnlyItsBitInTheFullContactFrame() {
        val frame = ByteArray(148) { it.toByte() }.apply {
            this[0] = 3
            this[34] = 0xa4.toByte()
        }
        val key = frame.toHexString(1, 33, HexFormat.UpperCase)
        assertFalse(checkNotNull(CompanionContact.decode(frame)).isFavorite)

        val mark = checkNotNull(CompanionManagement.setContactFavorite(frame, key, true))
        assertArrayEquals(frame.copyOf().apply { this[0] = 9; this[34] = 0xa5.toByte() }, mark)
        val markedContact = mark.copyOf().apply { this[0] = 3 }
        assertTrue(checkNotNull(CompanionContact.decode(markedContact)).isFavorite)
        assertArrayEquals(frame.copyOf().apply { this[0] = 9 },
            CompanionManagement.setContactFavorite(markedContact, key, false))
        assertNull(CompanionManagement.setContactFavorite(markedContact.copyOf(147), key, false))
        assertNull(CompanionManagement.setContactFavorite(markedContact, "AB".repeat(32), false))
        assertNull(CompanionManagement.setContactFavorite(mark, key, false))
    }

    @Test
    fun overwriteOldestAndContactTypesPreserveOtherFlagsAndOmitHopLimit() {
        val oldFirmware = checkNotNull(CompanionManagement.autoAddConfig("1996".hexToByteArray()))
        val current = checkNotNull(CompanionManagement.autoAddConfig("199707".hexToByteArray()))
        assertFalse(oldFirmware.overwriteOldest)
        assertTrue(current.overwriteOldest)
        fun change(action: CompanionAction.EditAutoAddConfig) = CompanionManagement.autoAddCommand(
            checkNotNull(current.withChange(action)), includeHopLimit = false,
        )
        assertArrayEquals("3a96".hexToByteArray(), change(CompanionAction.SetOverwriteOldest(false)))
        val typeBits = listOf(0x02, 0x04, 0x08, 0x10)
        AutoAddContactType.entries.zip(typeBits).forEach { (type, bit) ->
            val included = (0x97 and bit) != 0
            assertEquals(included, current.includes(type))
            assertArrayEquals(byteArrayOf(58, (0x97 xor bit).toByte()), change(CompanionAction.SetAutoAddType(type, !included)))
        }
        assertNull(CompanionManagement.autoAddConfig(byteArrayOf(25)))
        assertNull(CompanionManagement.autoAddConfig(byteArrayOf(1, 2)))
    }

    @Test
    fun autoAddHopLimitDistinguishesUnsupportedUnlimitedDirectAndMax() {
        val current = checkNotNull(CompanionManagement.autoAddConfig("199707".hexToByteArray()))
        val oldFirmware = checkNotNull(CompanionManagement.autoAddConfig("1997".hexToByteArray()))
        assertEquals(6, current.maxHops)
        assertNull(oldFirmware.wireHopLimit)
        assertNull(oldFirmware.withChange(CompanionAction.SetAutoAddMaxHops(0)))
        assertNull(current.withChange(CompanionAction.SetAutoAddMaxHops(-1)))
        assertNull(current.withChange(CompanionAction.SetAutoAddMaxHops(64)))
        for ((hops, wire) in listOf(null to 0, 0 to 1, 1 to 2, 63 to 64)) {
            val changed = checkNotNull(current.withChange(CompanionAction.SetAutoAddMaxHops(hops)))
            val command = CompanionManagement.autoAddCommand(changed, includeHopLimit = true)
            assertArrayEquals(byteArrayOf(58, 0x97.toByte(), wire.toByte()), command)
            val readBack = checkNotNull(CompanionManagement.autoAddConfig(command.copyOf().apply { this[0] = 25 }))
            assertEquals(hops, readBack.maxHops)
        }
    }

    @Test
    fun autoAddAllChangesOnlyManualAddBitAndOmitsOtherSettings() {
        val frame = ByteArray(58).apply {
            this[0] = 5
            this[44] = 1
            this[45] = 2
            this[46] = 0x39
            this[47] = 0xa4.toByte()
        }
        val all = checkNotNull(CompanionManagement.otherParams(frame))
        assertTrue(all.autoAddAll)
        assertArrayEquals("26a5".hexToByteArray(),
            CompanionManagement.otherParamCommand(all, CompanionAction.SetAutoAddAll(false)))
        frame[47] = 0xa5.toByte()
        val filtered = checkNotNull(CompanionManagement.otherParams(frame))
        assertFalse(filtered.autoAddAll)
        assertArrayEquals("26a4".hexToByteArray(),
            CompanionManagement.otherParamCommand(filtered, CompanionAction.SetAutoAddAll(true)))
    }

    @Test
    fun cliReservesFrameOverheadAndAcceptsOnlyCorrelatedReplies() {
        val limit = CompanionManagement.cliTextLimit(23)
        assertEquals(16, limit)
        assertArrayEquals(byteArrayOf(0x42) + "01|x ".encodeToByteArray(),
            CompanionManagement.cliCommand("x", "01|", limit))
        assertNull(CompanionManagement.cliCommand("get name\nreboot", "01|", 160))
        assertNull(CompanionManagement.cliCommand("a".repeat(17), "01|", limit))
        assertEquals("OK", CompanionManagement.cliReply(byteArrayOf(0x1d) + "01|OK".encodeToByteArray(), "01|"))
        assertEquals("", CompanionManagement.cliReply(byteArrayOf(0x1d) + "01|".encodeToByteArray(), "01|"))
        assertNull(CompanionManagement.cliReply(byteArrayOf(0x1d) + "00|OK".encodeToByteArray(), "01|"))
    }
}
