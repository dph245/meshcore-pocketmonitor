package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.TelemetryMetric
import de.meshcore.pocketmonitor.protocol.TelemetryQuery
import de.meshcore.pocketmonitor.protocol.TraceRadio
import de.meshcore.pocketmonitor.ui.formatTemperatures
import de.meshcore.pocketmonitor.ui.formatUptime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TelemetryQueryTest {
    @Test
    fun readsBatteryInMillivoltsFromLegacyAndCurrentReplies() {
        val query = TelemetryQuery(TelemetryMetric.BATTERY)
        assertArrayEquals("14".hexToByteArray(), query.command)
        assertEquals(3987L, query.value("0C930F".hexToByteArray()))
        assertEquals(3987L, query.value("0C930F0100000002000000".hexToByteArray()))
        assertEquals(65534L, query.value("0CFEFF".hexToByteArray()))
        assertNull(query.value("0C00".hexToByteArray()))
        assertNull(query.value("0C0000".hexToByteArray()))
    }

    @Test
    fun readsSignedNoiseFloorAndIgnoresOtherStatsAndPushes() {
        val query = TelemetryQuery(TelemetryMetric.NOISE_FLOOR)
        assertArrayEquals("3801".hexToByteArray(), query.command)
        query.receive("8800AB".hexToByteArray())
        query.receive("1800930F".hexToByteArray())
        val reply = "18018DFFB01C0000000000000000".hexToByteArray()
        query.receive(reply)
        assertNull(query.result)
        query.acknowledgeWrite()
        assertArrayEquals(reply, query.result)
        assertEquals(-115L, query.value(reply))
        assertNull(query.value("18018D".hexToByteArray()))
        assertNull(query.value("18010000".hexToByteArray()))
        assertNull(query.value("18028DFF".hexToByteArray()))
    }

    @Test
    fun readsCoreUptimeAsUnsignedSecondsAndFormatsWholeMinutes() {
        val query = TelemetryQuery(TelemetryMetric.UPTIME)
        assertArrayEquals("3800".hexToByteArray(), query.command)
        query.acknowledgeWrite()
        val radio = "18018DFFB01C0000000000000000".hexToByteArray()
        query.receive(radio)
        assertNull(query.result)
        assertNull(query.value(radio))

        val core = "1800930FA8740100000000".hexToByteArray()
        query.receive(core)
        assertArrayEquals(core, query.result)
        assertNull(query.value(core.copyOf(7)))
        assertEquals(95400L, query.value(core))
        assertEquals(4294967295L, query.value("1800930FFFFFFFFF000000".hexToByteArray()))
        assertEquals("1d 2h 30min", formatUptime(checkNotNull(query.value(core))))
        val boot = checkNotNull(query.value("1800930F00000000000000".hexToByteArray()))
        assertEquals(0L, boot)
        assertEquals("0min", formatUptime(boot))
        assertEquals("1h 0min", formatUptime(3659))
    }

    @Test
    fun recognizesExplicitCommandErrorWithoutInterpretingItAsAReading() {
        val query = TelemetryQuery(TelemetryMetric.NOISE_FLOOR)
        val error = "0101".hexToByteArray()
        query.acknowledgeWrite()
        query.receive(error)
        assertArrayEquals(error, query.result)
        assertNull(query.value(error))
    }

    private val key = "aabbccddeeff" + "00".repeat(26)
    private val header = "8b00aabbccddeeff"

    @Test
    fun selfTelemetryRequiresLocalPrefixAndWriteCompletion() {
        val query = TelemetryQuery(TelemetryMetric.TEMPERATURES, key)
        assertArrayEquals("27000000".hexToByteArray(), query.command)
        query.receive("8b00aabbccddee0101670001".hexToByteArray())
        query.receive("8b01aabbccddeeff01670002".hexToByteArray())
        query.receive((header + "01740180016700ea").hexToByteArray())
        assertNull(query.result)
        assertEquals(emptyList<Int>(), query.temperaturesDeciC())
        query.acknowledgeWrite()
        assertEquals(listOf(234), query.temperaturesDeciC())
        assertEquals("Temperatur 23,4 °C", formatTemperatures(query.temperaturesDeciC()))
    }

    private fun readings(payload: String): List<Int> {
        val query = TelemetryQuery(TelemetryMetric.TEMPERATURES, key)
        query.acknowledgeWrite()
        query.receive((header + payload).hexToByteArray())
        return query.temperaturesDeciC()
    }

    @Test
    fun retainsRepeatedChannelAcrossGpsAndLight() {
        val values = readings("0167012c" + "0188" + "016700ff0000000000" + "01650042" + "0167ffe7")
        assertEquals(listOf(300, -25), values)
        assertEquals("Temperatur 1 30,0 °C · Temperatur 2 -2,5 °C", formatTemperatures(values))
        assertEquals(listOf(0, 0), readings("0167000002670000"))
    }

    @Test
    fun noFabricatedTemperatureForMissingOrMalformedFields() {
        for (data in listOf("", "01740180", "0167ff", "01ff0167012c", "018801670100")) {
            assertNull(formatTemperatures(readings(data)))
        }
        assertEquals(listOf(10), readings("0167000a0267"))
        val query = TelemetryQuery(TelemetryMetric.TEMPERATURES, key)
        query.acknowledgeWrite()
        query.receive(byteArrayOf(0x0f))
        assertArrayEquals(byteArrayOf(0x0f), query.result)
        assertNull(formatTemperatures(query.temperaturesDeciC()))
    }

    @Test
    fun distinguishesFirmwareLabelFromProtocolAndGuardsLegacyCommands() {
        val info = ByteArray(82).apply {
            this[0] = 13
            this[1] = 14
            "v1.18.0".encodeToByteArray().copyInto(this, 60)
        }
        assertEquals("v1.18.0", TraceRadio.fromDeviceInfo(info).firmware)
        assertNull(TraceRadio.fromDeviceInfo(info.copyOf(64)).firmware)
        val metric = TelemetryMetric.TEMPERATURES
        assertEquals(false, metric.supported(5, "v1.6.0"))
        assertEquals(false, metric.supported(5, null))
        assertEquals(true, metric.supported(5, "v1.7.0"))
        assertEquals(true, metric.supported(14, null))
    }
}
