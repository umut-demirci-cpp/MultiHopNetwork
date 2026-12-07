package com.bil499.multihopnetwork.ble

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ConnectionSchedulerTest {

    private lateinit var scheduler: ConnectionScheduler

    @Before
    fun setUp() {
        scheduler = ConnectionScheduler()
    }

    @Test
    fun requests_areProcessedInFifoOrder() {

        scheduler.enqueue("B")
        scheduler.enqueue("C")
        scheduler.enqueue("D")
        scheduler.enqueue("E")

        for (address in listOf("B", "C", "D", "E")) {

            val attempt = scheduler.takeNext()!!

            assertEquals(address, attempt.address)
            assertTrue(scheduler.finish(attempt))
        }

        assertNull(scheduler.takeNext())
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun duplicatePendingRequests_areIgnored() {

        assertTrue(scheduler.enqueue("B"))
        assertFalse(scheduler.enqueue("B"))
        assertFalse(scheduler.enqueue("B"))

        assertEquals(1, scheduler.pendingCount)
    }

    @Test
    fun duplicateActiveRequest_isIgnored() {

        scheduler.enqueue("B")
        scheduler.takeNext()

        assertFalse(scheduler.enqueue("B"))
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun onlyOneAttempt_canBeActive() {

        scheduler.enqueue("B")
        scheduler.enqueue("C")

        val first = scheduler.takeNext()!!

        assertNull(scheduler.takeNext())
        assertEquals(1, scheduler.pendingCount)

        scheduler.finish(first)

        assertEquals("C", scheduler.takeNext()?.address)
    }

    @Test
    fun failedAttempt_canRejoinAtEndOfQueue() {

        scheduler.enqueue("B")
        scheduler.enqueue("C")
        scheduler.enqueue("D")
        scheduler.enqueue("E")

        val failed = scheduler.takeNext()!!

        scheduler.finish(failed)
        scheduler.enqueue("B")

        for (address in listOf("C", "D", "E", "B")) {

            val attempt = scheduler.takeNext()!!

            assertEquals(address, attempt.address)
            scheduler.finish(attempt)
        }
    }

    @Test
    fun staleAttempt_cannotFinishNewAttempt() {

        scheduler.enqueue("B")

        val oldAttempt = scheduler.takeNext()!!

        scheduler.finish(oldAttempt)

        scheduler.enqueue("B")

        val newAttempt = scheduler.takeNext()!!

        assertFalse(scheduler.finish(oldAttempt))
        assertSame(newAttempt, scheduler.activeAttempt)
    }

    @Test
    fun pendingRequest_canBeCancelled() {

        scheduler.enqueue("B")
        scheduler.enqueue("C")
        scheduler.enqueue("D")

        assertTrue(scheduler.cancelPending("C"))

        val first = scheduler.takeNext()!!

        assertEquals("B", first.address)

        scheduler.finish(first)

        assertEquals("D", scheduler.takeNext()?.address)
    }

    @Test
    fun cancellingActiveRequest_doesNotReleaseAttempt() {

        scheduler.enqueue("B")

        val attempt = scheduler.takeNext()!!

        assertFalse(scheduler.cancelPending("B"))
        assertSame(attempt, scheduler.activeAttempt)
    }

    @Test
    fun reset_clearsAllSchedulerState() {

        scheduler.enqueue("B")
        scheduler.enqueue("C")
        scheduler.enqueue("D")

        val oldAttempt = scheduler.takeNext()!!

        scheduler.reset()

        assertNull(scheduler.activeAttempt)
        assertEquals(0, scheduler.pendingCount)
        assertNull(scheduler.takeNext())
        assertFalse(scheduler.finish(oldAttempt))
    }

    @Test
    fun emptyQueue_returnsNull() {

        assertNull(scheduler.takeNext())
        assertNull(scheduler.activeAttempt)
        assertEquals(0, scheduler.pendingCount)
    }
}