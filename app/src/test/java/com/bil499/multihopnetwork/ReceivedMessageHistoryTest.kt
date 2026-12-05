package com.bil499.multihopnetwork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceivedMessageHistoryTest {
    private fun message(index: Int) = ReceivedMessage(2, "message $index", 1, index.toLong())

    @Test
    fun history_retainsLatestFiftyInOrder() {
        val history = ReceivedMessageHistory()
        (1..55).forEach { history.add(message(it)) }
        assertEquals((6..55).map { message(it) }, history.snapshot())
    }

    @Test
    fun snapshot_isIndependentOfLaterChanges() {
        val history = ReceivedMessageHistory()
        history.add(message(1))
        val snapshot = history.snapshot()
        history.add(message(2))
        history.clear()
        assertEquals(listOf(message(1)), snapshot)
        assertTrue(history.snapshot().isEmpty())
    }

    @Test
    fun clear_startsAnEmptyHistoryForNextSession() {
        val history = ReceivedMessageHistory()
        history.add(message(1))
        history.clear()
        assertTrue(history.snapshot().isEmpty())
        history.add(message(2))
        assertEquals(listOf(message(2)), history.snapshot())
    }
}