package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.protocol.MessageSyncQueue
import de.meshcore.pocketmonitor.protocol.MessageSyncStep
import de.meshcore.pocketmonitor.protocol.QueuedMessage
import org.junit.Assert.*
import org.junit.Test

class MessageSyncQueueTest {
    private val entry = "11f40000034000785634f241".hexToByteArray()
    private val writes = mutableListOf<String>()

    private fun poll(queue: MessageSyncQueue) {
        queue.begin()?.let { writes.add(it.command.toHexString()) }
    }

    @Test fun waitingBeforeTimeoutResumesExactlyOnceAfterLateEmpty() {
        val queue = MessageSyncQueue().apply { writerReady = true }
        poll(queue)
        val first = checkNotNull(queue.step)
        first.acknowledgeWrite()
        queue.waiting = true
        assertNotNull(first.timeoutReason())
        queue.end()
        poll(queue)
        assertEquals(listOf("0a"), writes)
        repeat(2) { queue.receive(byteArrayOf(QueuedMessage.EMPTY.toByte())) }
        repeat(3) { poll(queue) }
        assertEquals(listOf("0a", "0a"), writes)
    }

    @Test fun lateEmptyRequiresValidFrameAndEarlyWaitingAndRespectsPendingCommits() {
        for (hint in listOf(false, true)) {
            val queue = MessageSyncQueue().apply { writerReady = true }
            checkNotNull(queue.begin()).acknowledgeWrite()
            queue.waiting = hint
            queue.end()
            queue.receive(byteArrayOf(0x0a, 0))
            assertFalse(queue.waiting)
            queue.queued()
            queue.receive(byteArrayOf(0x0a))
            assertEquals(hint, queue.waiting)
            assertNull(queue.begin())
            queue.committed(null)
            assertEquals(hint, queue.begin() != null)
        }
    }

    @Test fun waitingBeforeReplyTimeoutResumesExactlyOnceAfterLateCommit() {
        val queue = MessageSyncQueue().apply { writerReady = true }
        poll(queue)
        val first = checkNotNull(queue.step)
        first.acknowledgeWrite()
        repeat(3) {
            assertFalse(first.receive(byteArrayOf(QueuedMessage.WAITING.toByte())))
            queue.waiting = true
            poll(queue)
        }
        assertNotNull(first.timeoutReason())
        queue.end()
        poll(queue) // Other handler activity must not retry the unanswered request.
        assertEquals(listOf("0a"), writes)
        assertTrue(QueuedMessage.isQueueEntry(entry.first().toInt()))
        queue.queued()
        poll(queue)
        assertEquals(listOf("0a"), writes)
        queue.committed(null)
        repeat(3) { poll(queue) }
        assertEquals(listOf("0a", "0a"), writes)
    }

    @Test fun earlyWaitingStillRequiresAllLateCommits() {
        val queue = MessageSyncQueue().apply { writerReady = true }
        poll(queue)
        checkNotNull(queue.step).acknowledgeWrite()
        queue.waiting = true
        queue.end()
        queue.queued()
        queue.queued()
        queue.committed(null)
        poll(queue)
        assertEquals(listOf("0a"), writes)
        queue.committed(null)
        repeat(2) { poll(queue) }
        assertEquals(listOf("0a", "0a"), writes)
    }

    @Test fun earlyWaitingResumesAfterLateCliHandlingWithoutJournalWrite() {
        val queue = MessageSyncQueue().apply { writerReady = true }
        poll(queue)
        checkNotNull(queue.step).acknowledgeWrite()
        queue.waiting = true
        queue.end()
        assertFalse(queue.waiting)
        queue.entryHandled(null)
        assertTrue(queue.waiting)
        repeat(2) { poll(queue) }
        assertEquals(listOf("0a", "0a"), writes)
    }

    @Test fun missingWriteOrRejectedRequestDoesNotRetainEarlyWaiting() {
        for (rejected in listOf(false, true)) {
            val queue = MessageSyncQueue().apply { writerReady = true }
            val step = checkNotNull(queue.begin())
            queue.waiting = true
            if (rejected) {
                step.acknowledgeWrite()
                step.receive(byteArrayOf(1, 6))
            }
            queue.end()
            queue.queued()
            queue.committed(null)
            assertNull(queue.begin())
        }
    }

    @Test fun delayedEntryAfterReplyTimeoutBlocksWaitingUntilCommit() {
        val queue = MessageSyncQueue().apply { writerReady = true }
        poll(queue)
        val first = checkNotNull(queue.step)
        first.acknowledgeWrite()
        assertNotNull(first.timeoutReason())
        queue.end()
        assertTrue(QueuedMessage.isQueueEntry(entry.first().toInt()))
        queue.queued()
        repeat(3) {
            queue.waiting = true
            poll(queue)
        }
        assertEquals(listOf("0a"), writes)
        queue.committed(null)
        repeat(3) { poll(queue) }
        assertEquals(listOf("0a", "0a"), writes)
    }

    @Test fun reconnectWaitsForPreviousCommitAndNewWriterIdentification() {
        val old = MessageSyncQueue().apply { writerReady = true }
        poll(old)
        val first = checkNotNull(old.step)
        first.acknowledgeWrite()
        assertTrue(first.receive(entry))
        old.queued()
        val reconnect = MessageSyncQueue()
        poll(reconnect)
        assertEquals(listOf("0a"), writes)
        old.committed(first)
        assertEquals(MessageSyncStep.Result.NEXT, first.result)
        poll(reconnect)
        assertEquals(listOf("0a"), writes)
        reconnect.writerReady = true
        repeat(3) { poll(reconnect) }
        assertEquals(listOf("0a", "0a"), writes)
    }

    @Test fun delayedCommitAloneDoesNotRetryTimedOutRequest() {
        val queue = MessageSyncQueue().apply { writerReady = true }
        poll(queue)
        checkNotNull(queue.step).acknowledgeWrite()
        queue.end()
        queue.queued()
        queue.committed(null)
        poll(queue)
        assertEquals(listOf("0a"), writes)
    }

    @Test fun automaticContinuationWaitsForEveryQueuedEntry() {
        val queue = MessageSyncQueue().apply { writerReady = true }
        poll(queue)
        val step = checkNotNull(queue.step)
        step.acknowledgeWrite()
        assertTrue(step.receive(entry))
        queue.queued()
        // The extra reply cannot own this step, but it still requires a commit.
        assertFalse(step.receive(entry))
        queue.queued()
        queue.committed(step)
        assertEquals(MessageSyncStep.Result.NEXT, step.result)
        queue.end(more = true)
        poll(queue)
        assertEquals(listOf("0a"), writes)
        queue.committed(null)
        repeat(2) { poll(queue) }
        assertEquals(listOf("0a", "0a"), writes)
    }

    @Test fun writerReadinessCannotReleaseOutstandingEntries() {
        val queue = MessageSyncQueue()
        queue.queued()
        queue.queued()
        queue.writerReady = true
        poll(queue)
        queue.committed(null)
        poll(queue)
        assertTrue(writes.isEmpty())
        queue.committed(null)
        repeat(3) { poll(queue) }
        assertEquals(listOf("0a"), writes)
    }
}
