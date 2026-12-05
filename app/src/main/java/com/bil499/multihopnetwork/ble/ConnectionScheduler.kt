package com.bil499.multihopnetwork.ble

/**
 * Manages outgoing BLE connection attempts in FIFO order.
 *
 * Only one connection attempt can be active at a time.
 * Established connections are managed by BleGattClient.
 *
 * All operations must run on the same executor.
 */
internal class ConnectionScheduler {

    class Attempt internal constructor(
        val address: String
    )

    private val pendingAddresses = LinkedHashSet<String>()

    var activeAttempt: Attempt? = null
        private set

    val pendingCount: Int
        get() = pendingAddresses.size

    /**
     * Adds a connection request without creating duplicates.
     */
    fun enqueue(address: String): Boolean {

        if (activeAttempt?.address == address) {
            return false
        }

        return pendingAddresses.add(address)
    }

    /**
     * Starts the next queued attempt when no attempt is active.
     */
    fun takeNext(): Attempt? {

        if (activeAttempt != null) {
            return null
        }

        val address = pendingAddresses.firstOrNull()
            ?: return null

        pendingAddresses.remove(address)

        return Attempt(address).also {
            activeAttempt = it
        }
    }

    /**
     * Releases the active attempt.
     * Stale attempts are ignored.
     */
    fun finish(attempt: Attempt): Boolean {

        if (activeAttempt !== attempt) {
            return false
        }

        activeAttempt = null
        return true
    }

    /**
     * Cancels a connection request that has not started.
     */
    fun cancelPending(address: String): Boolean {
        return pendingAddresses.remove(address)
    }

    /**
     * Clears scheduler state after connection cleanup.
     */
    fun reset() {
        pendingAddresses.clear()
        activeAttempt = null
    }
}