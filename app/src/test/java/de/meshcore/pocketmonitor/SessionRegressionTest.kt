package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.ChannelQuery
import de.meshcore.pocketmonitor.protocol.CompanionProtocol.Command
import de.meshcore.pocketmonitor.protocol.HopResolver
import de.meshcore.pocketmonitor.protocol.PendingReply
import de.meshcore.pocketmonitor.protocol.TracePath
import de.meshcore.pocketmonitor.protocol.TracePhase
import de.meshcore.pocketmonitor.protocol.TraceRun
import de.meshcore.pocketmonitor.rx.ReceptionWriter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class SessionRegressionTest {
    @Test fun unidentifiedWriterCannotLetRestoreOvertakePreviousWriter() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val middle = ReceptionWriter({ error("No identity") }, first, {}, { error(it) })
        middle.close()
        try {
            // The restore barrier observes only the most recently closed writer.
            assertNull(kotlinx.coroutines.withTimeoutOrNull(500) { middle.completion.join(); true })
        } finally {
            first.complete(Unit)
        }
        withTimeout(2_000) { middle.completion.join() }
        assertFalse(middle.completion.isCancelled)
    }

    @Test fun reconnectWithUnconfirmedScopeResetsBeforeMetadata() {
        val query = ChannelQuery.next(0, 4, false, 179, 12, dirty = true)
        assertArrayEquals(byteArrayOf(0x36, 0), query?.command)
        checkNotNull(query).receive(byteArrayOf(0))
        assertFalse(query.resetConfirmed)
        query.acknowledgeWrite()
        assertTrue(query.resetConfirmed)
        assertArrayEquals(byteArrayOf(0x1f, 0), ChannelQuery.next(0, 4, false, 179, 12, false)?.command)
        assertNull(ChannelQuery.next(0, 0, false, 179, 7, true))
    }

    @Test fun rejectedOrMalformedResetCannotReleaseScopeLock() {
        for (frame in listOf(byteArrayOf(1, 6), byteArrayOf(15), byteArrayOf(0, 0), byteArrayOf(0x1c))) {
            val query = checkNotNull(ChannelQuery.next(0, 0, false, 48, 8, true))
            query.acknowledgeWrite()
            query.receive(frame)
            assertFalse(query.resetConfirmed)
        }
    }

    @Test fun deviceInfoRequiresVersionedFieldsWithinTransportBudget() {
        for ((version, length) in listOf(2 to 2, 3 to 80, 8 to 80, 9 to 81, 10 to 82, 14 to 82)) {
            val frame = ByteArray(length).apply { this[0] = 13; this[1] = version.toByte() }
            val short = PendingReply(Command.DEVICE_QUERY)
            assertFalse(short.receive(frame.copyOf(length - 1)))
            assertTrue(short.malformed)
            assertFalse(short.acknowledgeWrite())
            val valid = PendingReply(Command.DEVICE_QUERY)
            assertFalse(valid.receive(frame))
            assertTrue(valid.acknowledgeWrite())
        }
        val ble = PendingReply(Command.DEVICE_QUERY, 53)
        ble.acknowledgeWrite()
        assertTrue(ble.receive(byteArrayOf(13, 14) + ByteArray(48)))
        val invalid = PendingReply(Command.DEVICE_QUERY)
        invalid.acknowledgeWrite()
        assertFalse(invalid.receive(byteArrayOf(13, 0)))
    }

    @Test fun manualTraceUsesDeadlineEvenBeforeTimerCallback() {
        val run = TraceRun("session", 1u, 2u, TracePath.create(1, listOf("AB"), false)!!,
            0, HopResolver.EMPTY, phase = TracePhase.LISTENING)
        assertFalse(run.listeningAnswer(99, 100)!!.late)
        assertTrue(run.listeningAnswer(100, 100)!!.late)
        assertTrue(run.listeningAnswer(101, 100)!!.late)
        assertNull(run.copy(responseTimeoutMs = 100).listeningAnswer(100, 100))
    }

    @Test fun deviceInfoCodeAloneCannotFinishHandshake() {
        val pending = PendingReply(Command.DEVICE_QUERY)
        pending.acknowledgeWrite()
        assertFalse(pending.receive(byteArrayOf(0x0d)))
    }
}
