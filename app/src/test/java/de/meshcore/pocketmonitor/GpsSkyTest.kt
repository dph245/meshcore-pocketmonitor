package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GpsSkyTest {
    private val first = "> id:6 p:0/2 G18,129,73,25,725 G26,234,71,33,725 G16,300,42,46,725 G29,81,36,21,725"
    private val last = "> id:6 p:1/2 E30,134,56,255,724"
    private val header = GpsSky.header("> sky:1 id:6 n:5 pages:2 state:standby clipped:0")!!

    @Test fun recognitionIsIndependentOfVersionFixAndCount() = runBlocking {
        val raw = "> sky:1 id:4294967295 n:0 pages:0 state:standby clipped:0"
        val snapshot = GpsSnapshot(mapOf(GpsQuery.SKY to raw, GpsQuery.QUALITY to "on, active, fix, 11 sats"))
        assertTrue(snapshot.hasReceiver)
        assertEquals(setOf(GpsQuery.SKY), snapshot.supported)
        assertEquals(0, GpsSky.read(snapshot.sky!!) { error("must not request pages") }!!.size)
        for (invalid in listOf("off", "Unknown command", raw.replace("sky:1", "sky:2"),
            raw.replace("4294967295","0"), raw.replace("n:0","n:65"), raw.replace("pages:0","pages:1"),
            raw.replace("standby","other"), raw.replace("clipped:0","clipped:2"))) {
            assertFalse(GpsQuery.SKY.accepts(invalid))
        }
    }

    @Test fun qualityWithAndWithoutFix() {
        val q = GpsSky.quality("> state:standby age:614 q:1 used:13 hdop_milli:1210 alt_mm:-124600")!!
        assertEquals(13, q.used)
        assertEquals(1210L, q.hdopMilli)
        assertEquals(-124600, q.altitudeMm)
        assertNull(GpsSky.quality("state:acquiring age:93 q:0")!!.used)
        assertNull(GpsSky.quality("state:standby q:-")!!.fix)
        assertFalse(GpsQuery.QUALITY.accepts("> state:acquiring age:93 q:0 used:3"))
        assertFalse(GpsQuery.QUALITY.accepts("> state:standby age:0 q:1"))
    }

    @Test fun completeOrDiscard() = runBlocking {
        val commands = mutableListOf<String>()
        val rows = GpsSky.read(header) { commands.add(it); if (commands.size == 1) first else last }!!
        assertEquals(listOf("gps sky 6 0", "gps sky 6 1"), commands)
        assertEquals(5, rows.size)
        assertEquals(46, rows[2].signal)
        assertNull(rows.last().signal)
        for (bad in listOf(null, "Error, stale sky", "off", last.replace("id:6","id:7"), first,
            last.replace("1/2","1/3"), last.replace("E30","G18"), last.dropLast(4), "$last G1,0,0,0,0")) {
            assertNull(GpsSky.read(header) { if (it.endsWith(" 0")) first else bad })
        }
        var calls = 0
        assertNull(GpsSky.read(header) { calls++; first.substringBefore(" G29") })
        assertEquals(1, calls)
    }

    @Test fun limitsAndSignalSentinel() = runBlocking {
        val full = GpsSky.header("sky:1 id:4294967295 n:64 pages:16 state:acquiring clipped:1")!!
        assertTrue(full.clipped)
        val rows = GpsSky.read(full) {
            val p = it.substringAfterLast(' ').toInt()
            "> id:4294967295 p:$p/16" + (1..4).joinToString("") { i -> " B${p*4+i},359,90,0,29999" }
        }!!
        assertEquals(64, rows.size)
        assertEquals(0, rows.last().signal)
        for (bad in listOf("G1,360,0,1,1", "G1,2,91,1,1", "G1,2,3,100,1", "S1,2,3,4,30000",
            "B256,1,2,3,4", "X1,2,3,4,5", "G1,-1,2,3,4", "G1,2,3,4,")) {
            assertNull(GpsSky.page(header, 1, "id:6 p:1/2 $bad"))
        }
        for (system in "GSREBQ?") assertNotNull(GpsSky.page(header, 1, "id:6 p:1/2 ${system}1,0,0,99,0"))
    }

    @Test fun compassAndZenith() {
        fun check(az: Int, el: Int, x: Float, y: Float) {
            val sat = SkySatellite("G1", az, el, null, 0)
            assertEquals(x, sat.east, .0001f)
            assertEquals(y, sat.south, .0001f)
        }
        check(0,0,0f,-1f)
        check(90,45,.5f,0f)
        check(180,0,0f,1f)
        check(270,0,-1f,0f)
        check(123,90,0f,0f)
    }

    @Test fun sky7SevenPages() = runBlocking {
        val h = GpsSky.header("> sky:1 id:6 n:28 pages:7 state:standby clipped:0")!!
        val pages = listOf(
            "> id:6 p:0/7 G18,129,73,25,725 G26,234,71,33,725 G16,300,42,46,725 G29,81,36,21,725",
            "> id:6 p:1/7 G31,222,27,36,725 G5,46,24,255,725 G27,270,19,37,725 G23,147,14,255,725",
            "> id:6 p:2/7 G28,201,10,22,725 G21,21,6,255,725 G25,138,3,255,725 G9,323,1,255,725",
            "> id:6 p:3/7 R15,270,74,32,725 R17,235,61,21,725 R18,229,14,30,725 E27,288,68,32,724",
            "> id:6 p:4/7 E30,134,56,255,724 E36,40,15,255,724 E4,357,5,255,724 B169,86,80,21,705",
            "> id:6 p:5/7 B184,231,67,31,705 B193,247,59,42,705 B165,85,31,255,705 B179,175,29,17,705",
            "> id:6 p:6/7 B183,239,21,37,705 B170,60,12,255,705 B198,82,9,255,705 B158,106,4,255,705"
        )
        var i = 0
        val rows = GpsSky.read(h) { command ->
            assertEquals("gps sky 6 $i", command)
            pages[i++]
        }!!
        assertEquals(28, rows.size)
        assertEquals(mapOf('G' to 12, 'R' to 3, 'E' to 4, 'B' to 9), rows.groupingBy { it.system }.eachCount())
        assertEquals(16, rows.count { it.signal != null })
    }
}
