package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.GpsQuery
import de.meshcore.pocketmonitor.protocol.GpsSnapshot
import org.junit.Assert.*
import org.junit.Test

class GpsDiagnosticsTest {
    @Test fun microNmea() {
        val data = GpsSnapshot(mapOf(GpsQuery.DIAG to
            "req:1 en:1 ub:4294967295 ua:100 ok:0 bad:3 na:never sat:0 fix:0 fa:never bc:1 sc:0"))
        assertEquals(0, data.sats)
        assertEquals("4294967295", data.details["UART-Bytes"])
        assertEquals("noch nie", data.overview["Alter des Fixes"])
        assertTrue(data.hint!!.contains("Prüfsummen"))
        assertTrue(data.systems.isEmpty())
        assertNull(data.ttff)
    }

    @Test fun zephyrStandby() {
        val data = GpsSnapshot(mapOf(
            GpsQuery.DIAG to "> req:1 en:0 ok:18 sat:7 fix:1 fa:60000 bc:1 sc:1 ra:1",
            GpsQuery.STATE to "> on state=standby sats=7 fix=60s ago lat=0.000000 lon=0.000000",
            GpsQuery.FIX to "> Fix 1m ago (7 sat): 0.000000, 0.000000",
            GpsQuery.STATS to "> ttf:1m/2h ok:2 miss:0",
            GpsQuery.MODULE to "> diag=on cfg=uart age=20s mod=test sys=G3/R2/E1/B1/?0"))
        assertEquals(60L, data.ttff)
        assertEquals("7200 s", data.details["Längste Fixdauer"])
        assertEquals("Standby", data.overview["Betrieb"])
        assertEquals("Letzte bekannte Position", data.overview["Fix"])
        assertEquals("18", data.details["NMEA gültig"])
        assertEquals("2", data.details["Erfolge in Folge"])
        assertEquals(7, data.systems.sumOf { it.second })
    }

    @Test fun fallbackAndErrors() {
        val fallback = GpsSnapshot(GpsQuery.entries.associateWith { "on, active, fix, 11 sats" })
        assertEquals(setOf(GpsQuery.STATUS), fallback.supported)
        assertEquals(11, fallback.sats)
        assertFalse(GpsSnapshot(mapOf(GpsQuery.DIAG to "gps provider not found",
            GpsQuery.STATS to "Unknown command", GpsQuery.PERIOD to "> 10")).hasReceiver)
        assertFalse(GpsQuery.STATS.accepts("ttf:1s/2s ok:1 miss:"))
        assertFalse(GpsQuery.DIAG.accepts("req:1 en:1 ub:23"))
        assertTrue(GpsQuery.FIX.accepts("> Fix (4 sat): -0.123456, 0.000000"))
    }

    @Test fun acquiringWithoutFix() {
        val data = GpsSnapshot(mapOf(GpsQuery.FIX to "> No fix, acq 20s",
            GpsQuery.STATS to "> ttf:-/- ok:0 miss:2", GpsQuery.FIRST to "> 0 (no limit)",
            GpsQuery.DUTY to "> always on (0)"))
        assertNull(data.ttff)
        assertEquals("20 s", data.overview["Suchdauer"])
        assertEquals("Unbegrenzt", data.details["Erster Fix · Zeitlimit"])
        assertEquals("Dauerbetrieb", data.details["Suchintervall"])
    }
}
