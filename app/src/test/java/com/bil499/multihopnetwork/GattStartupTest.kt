package com.bil499.multihopnetwork

import com.bil499.multihopnetwork.testing.ManualScheduledExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GattStartupTest {

    private lateinit var executor: ManualScheduledExecutor

    private lateinit var serverCallback: (Boolean) -> Unit

    private lateinit var results: MutableList<GattStartupResult>

    private var sessionActive = true

    private val timeoutMs = 15_000L

    @Before
    fun setUp() {
        executor = ManualScheduledExecutor()
        results = mutableListOf()
        sessionActive = true

        awaitGattStartup(
            executor = executor,
            timeoutMs = timeoutMs,

            startServer = { callback ->
                serverCallback = callback
            },

            postEvent = { action ->
                if (sessionActive) {
                    executor.execute {
                        if (sessionActive) {
                            action()
                        }
                    }
                }
            },

            onResult = { result ->
                results.add(result)
            }
        )
    }

    @Test
    fun startup_waitsForServerCallback() {
        assertTrue(results.isEmpty())

        executor.advanceBy(5_000L)

        assertTrue(results.isEmpty())
    }

    @Test
    fun startup_success_returnsReady() {
        serverCallback(true)

        assertEquals(
            listOf(GattStartupResult.READY),
            results
        )

        assertEquals(0, executor.pendingTaskCount)
    }

    @Test
    fun startup_failure_returnsFailed() {
        serverCallback(false)

        assertEquals(
            listOf(GattStartupResult.FAILED),
            results
        )

        assertEquals(0, executor.pendingTaskCount)
    }

    @Test
    fun startup_noCallback_returnsTimeout() {
        executor.advanceBy(timeoutMs - 1)

        assertTrue(results.isEmpty())

        executor.advanceBy(1L)

        assertEquals(
            listOf(GattStartupResult.TIMEOUT),
            results
        )
    }

    @Test
    fun startup_lateCallbackAfterTimeout_isIgnored() {
        executor.advanceBy(timeoutMs)

        serverCallback(true)

        assertEquals(
            listOf(GattStartupResult.TIMEOUT),
            results
        )
    }

    @Test
    fun startup_duplicateCallback_isIgnored() {
        serverCallback(true)
        serverCallback(false)
        serverCallback(true)

        executor.advanceBy(timeoutMs)

        assertEquals(
            listOf(GattStartupResult.READY),
            results
        )
    }

    @Test
    fun startup_callbackAfterStop_isIgnored() {
        sessionActive = false

        executor.shutdownNow()

        serverCallback(true)

        assertTrue(results.isEmpty())
    }
}