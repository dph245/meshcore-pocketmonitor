package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.*
import org.junit.Assert.*
import org.junit.Test

class HfDiagnosticsTest {
    private val m1Lbt = "streak:0ms max:5609ms ref:0 ceil:0 clr:230 busy:92(29%) rx:43 err:0 gate:0 slot:20ms cad:4s"
    private val seeedLbt = "streak:0ms max:1603ms ref:0 ceil:0 clr:24 busy:6(20%) rx:2 err:0 gate:0 slot:20ms cad:4s"
    private val m1 = """a:on o:-1 pk:21(b22/4s) sp:0.3/72%(6233 r49872/b0/a0/d0/c1/l0) bc:15%
 -2(20) 417p 76b 43f 29t 3u 10%
*-1(21) 832p 51b 16f 33t 1u 2%
 +0(22) 414p 16b 2f 13t 0u 0%"""
    private val seeed = """a:on o:-2 pk:48(b50/4s) sp:0.8/44%(2307 r18488/b0/a0/d0/c4/l0) bc:15%
 -3(47) 403p 56b 42f 12t 2u 10%
*-2(48) 806p 59b 48f 9t 2u 6%
 -1(49) 403p 22b 21f 0t 1u 5%"""

    @Test fun thinkNode() {
        val lbt = HfQuery.LBT.parse(m1Lbt) as LbtReading
        assertEquals(29, lbt.busyPercent)
        assertEquals(listOf(0L, 5609L, 0L, 0L, 230L, 92L, 43L, 0L, 0L, 20L, 4L), lbt.counts.values.toList())
        val cad = HfQuery.CAD.parse(m1) as CadReading
        assertEquals(CadPoint(-1, 21, true, 832, 51, 16, 33, 1), cad.points.single { it.current })
        assertEquals(listOf(10, 2, 0), cad.points.map { it.falsePercent })
        assertEquals(22, cad.base)
        assertEquals(4, cad.symbols)
        assertEquals(15, cad.busyCap)
        assertEquals(RssiSampler(0.3, 72, 6233, mapOf("r" to 49872L, "b" to 0L, "a" to 0L,
            "d" to 0L, "c" to 1L, "l" to 0L)), cad.sampler)
        assertEquals(CeilingReading(15), HfQuery.CEILING.parse("15"))
    }

    @Test fun seeedTracker() {
        val lbt = HfQuery.LBT.parse(seeedLbt) as LbtReading
        assertEquals(20, lbt.busyPercent)
        assertEquals(1603L, lbt.counts["max"])
        val cad = HfQuery.CAD.parse(seeed) as CadReading
        assertEquals(50, cad.base)
        assertEquals(48, cad.peak)
        assertEquals(listOf(10, 6, 5), cad.points.map { it.falsePercent })
        assertEquals(CadPoint(-2, 48, true, 806, 59, 48, 9, 2), cad.points.single { it.current })
        assertEquals(4L, cad.sampler?.counters?.get("c"))
        assertEquals(44, cad.sampler?.zeroPercent)
    }

    @Test fun extensionsAndMissingFields() {
        for (sep in listOf("\r", "\r\n", "\n")) {
            val text = m1.replace("\n", sep).replace("1u", "9x").replace("c1", "z34").replace("2%$sep", "99%$sep")
            val cad = HfQuery.CAD.parse(text) as CadReading
            assertEquals(34L, cad.sampler?.counters?.get("z"))
            assertNull(cad.points[1].incomplete)
            assertEquals(2, cad.points[1].falsePercent)
        }
        val short = HfQuery.CAD.parse("a:off o:0 pk:50 extra:3\n*+0(50) 0p 0b 0f") as CadReading
        assertNull(short.sampler)
        assertNull(short.points.single().falsePercent)
        assertNull(short.points.single().truePositive)
        assertNull((HfQuery.LBT.parse("busy:0 clr:0") as LbtReading).busyPercent)
        assertEquals(25,(HfQuery.LBT.parse("more:8 busy:1(99%) clr:3") as LbtReading).busyPercent)
        assertNull(HfQuery.LBT.parse("busy:4"))
        assertNull(HfQuery.CAD.parse("a:on o:-1 pk:"))
        assertNull(HfQuery.CEILING.parse("15x"))
    }

    @Test fun originalFirmwareAndNewSession() {
        val original = HfSession("original")
        for (q in original.queries(false)) {
            val frame = byteArrayOf(CompanionManagement.CLI_REPLY.toByte()) + "00|Unknown command".encodeToByteArray()
            original.complete(original.begin(q)!!, CompanionManagement.cliReply(frame, "00|"), 1)
        }
        assertTrue(original.samples.isEmpty())
        assertTrue(original.queries(true).isEmpty())
        val fork = HfSession("fork")
        assertEquals(3, fork.queries(false).size)
        fork.complete(fork.begin(HfQuery.CAD)!!, seeed, 5)
        fork.complete(fork.begin(HfQuery.LBT)!!, "ERROR clr:1 busy:3", 6)
        fork.complete(fork.begin(HfQuery.CEILING)!!, null, 7)
        assertEquals(listOf(HfQuery.CAD), fork.queries(true))
        assertTrue(fork.queries(false).isEmpty())
    }

    @Test fun timeoutAndLateReplyCannotReplaceSample() {
        val state = HfSession("first")
        val q = HfQuery.LBT
        state.complete(state.begin(q)!!, m1Lbt, 10)
        val sample = state.samples.getValue(q)
        assertFalse(sample.stale(120009))
        assertTrue(sample.stale(120010))
        val timedOut = state.begin(q)!!
        assertNull(state.begin(HfQuery.CAD))
        state.complete(timedOut, null, 20)
        state.complete(timedOut, seeedLbt, 21)
        assertEquals(sample.copy(failed = true), state.samples[q])
        val next = HfSession("second")
        val active = next.begin(q)!!
        next.complete(timedOut, m1Lbt, 22)
        assertTrue(next.samples.isEmpty())
        val reply = byteArrayOf(CompanionManagement.CLI_REPLY.toByte()) + "00|$m1Lbt".encodeToByteArray()
        assertNull(CompanionManagement.cliReply(reply, "01|"))
        next.complete(active, seeedLbt, 23)
        assertEquals(20, (next.samples[q]?.reading as LbtReading).busyPercent)
    }

    @Test fun unsupportedAfterSuccessStopsPolling() {
        val session = HfSession("changed")
        val query = HfQuery.CEILING
        session.complete(session.begin(query)!!, "15", 10)
        session.complete(session.begin(query)!!, "Unknown command", 11)
        assertTrue(session.samples.getValue(query).failed)
        assertNull(session.begin(query))
        assertFalse(query in session.queries(true))
    }

    @Test fun localWireOnlyAndWriteConfirmation() {
        for (q in HfQuery.entries) {
            val command = CompanionManagement.cliCommand(q.command, "01|", 160)!!
            assertArrayEquals(byteArrayOf(0x42) + "01|get ".encodeToByteArray() +
                when (q) {
                    HfQuery.LBT -> "lbt.stats"
                    HfQuery.CAD -> "cad.stats"
                    HfQuery.CEILING -> "cad.ceiling"
                }.encodeToByteArray(), command)
            val read = CompanionManagement.cliRead(command, "01|")
            read.receive(byteArrayOf(0x1d) + "00|15".encodeToByteArray())
            val unknown = byteArrayOf(0x1d) + "01|Unknown command".encodeToByteArray()
            read.receive(unknown)
            assertNull(read.result)
            read.acknowledgeWrite()
            assertArrayEquals(unknown, read.result)
            assertNull(q.parse(CompanionManagement.cliReply(read.result!!, "01|")!!))
        }
    }
}
