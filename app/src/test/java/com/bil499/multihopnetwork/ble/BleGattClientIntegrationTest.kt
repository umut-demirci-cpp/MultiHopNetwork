package com.bil499.multihopnetwork.ble

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.bil499.multihopnetwork.testing.ManualScheduledExecutor
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Answers
import org.mockito.MockedStatic
import org.mockito.Mockito.*
import java.util.UUID
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import android.bluetooth.BluetoothStatusCodes
import java.util.concurrent.FutureTask

@Suppress("DEPRECATION")
class BleGattClientIntegrationTest {

    private val clock = ManualScheduledExecutor()

    // Unlike ManualScheduledExecutor.execute(), real network executor tasks
    // are queued, not executed recursively inside the current task.
    private val executor = object : ScheduledExecutorService by clock {
        override fun execute(command: Runnable) {
            clock.schedule(command, 0L, TimeUnit.MILLISECONDS)
        }
    }

    private lateinit var context: Context
    private lateinit var client: BleGattClient
    private var logMock: MockedStatic<Log>? = null
    private var permissionMock: MockedStatic<ContextCompat>? = null

    private val starts = mutableListOf<String>()
    private val states = mutableListOf<Pair<String, BleConnectionState>>()

    private val serviceUuid = UUID.fromString("12345678-1234-1234-1234-123456789abc")
    private val characteristicUuid = UUID.fromString("87654321-4321-4321-4321-cba987654321")

    private class Peer(val address: String, val gatt: BluetoothGatt) {
        lateinit var device: BluetoothDevice
        lateinit var callback: BluetoothGattCallback
    }

    @Before
    fun setUp() {
        logMock = mockStatic(Log::class.java)
        context = mock(Context::class.java)
        permissionMock = mockStatic(ContextCompat::class.java).also { permission ->
            permission.`when`<Int> {
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
            }.thenReturn(PackageManager.PERMISSION_GRANTED)
        }
        client = BleGattClient(context, executor)
        client.onPeerStateChanged = { address, state -> states.add(address to state) }
    }

    @After
    fun tearDown() {
        try {
            if (::client.isInitialized) runOnNetwork { client.disconnectAll() }
        } finally {
            clock.shutdownNow()
            permissionMock?.close()
            logMock?.close()
        }
    }

    private fun runOnNetwork(action: () -> Unit) {
        executor.execute { action() }
        clock.advanceBy(0L)
    }

    private fun peer(address: String, earlyConnected: Boolean = false): Peer {
        val gatt = mock(BluetoothGatt::class.java)
        val service = mock(BluetoothGattService::class.java)
        val characteristic = mock(BluetoothGattCharacteristic::class.java)
        `when`(gatt.getService(serviceUuid)).thenReturn(service)
        `when`(service.getCharacteristic(characteristicUuid)).thenReturn(characteristic)
        `when`(gatt.discoverServices()).thenReturn(true)
        `when`(gatt.requestMtu(247)).thenReturn(true)
        `when`(characteristic.uuid)
            .thenReturn(characteristicUuid)

        `when`(gatt.writeCharacteristic(characteristic))
            .thenReturn(true)

        `when`(
            gatt.writeCharacteristic(
                eq(characteristic),
                any(ByteArray::class.java),
                eq(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            )
        ).thenReturn(0)

        val peer = Peer(address, gatt)
        peer.device = mock(BluetoothDevice::class.java) { invocation ->
            when (invocation.method.name) {
                "getAddress" -> address
                "connectGatt" -> {
                    starts.add(address)
                    peer.callback = invocation.getArgument<BluetoothGattCallback>(2)
                    if (earlyConnected) {
                        peer.callback.onConnectionStateChange(
                            gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED
                        )
                    }
                    gatt
                }
                else -> Answers.RETURNS_DEFAULTS.answer(invocation)
            }
        }
        return peer
    }

    private fun connect(vararg peers: Peer) = runOnNetwork {
        peers.forEach { client.connect(it.device) }
    }

    private fun connected(peer: Peer) {
        peer.callback.onConnectionStateChange(
            peer.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED
        )
        clock.advanceBy(0L)
    }

    private fun servicesDiscovered(peer: Peer) {
        peer.callback.onServicesDiscovered(peer.gatt, BluetoothGatt.GATT_SUCCESS)
        clock.advanceBy(0L)
    }

    private fun ready(peer: Peer, mtu: Int = 247) {
        connected(peer)
        servicesDiscovered(peer)
        peer.callback.onMtuChanged(peer.gatt, mtu, BluetoothGatt.GATT_SUCCESS)
        clock.advanceBy(0L)
    }

    private fun lastState(peer: Peer): BleConnectionState? =
        states.lastOrNull { it.first == peer.address }?.second

    private fun writeCount(peer: Peer): Int {
        return mockingDetails(peer.gatt)
            .invocations
            .count {
                it.method.name == "writeCharacteristic"
            }
    }

    private fun completeWrite(
        peer: Peer,
        status: Int = BluetoothGatt.GATT_SUCCESS
    ) {
        val characteristic = peer.gatt
            .getService(serviceUuid)!!
            .getCharacteristic(characteristicUuid)!!

        peer.callback.onCharacteristicWrite(
            peer.gatt,
            characteristic,
            status
        )

        clock.advanceBy(0L)
    }

    private fun stubWriteResults(
        peer: Peer,
        vararg results: Int
    ) {
        val characteristic = peer.gatt
            .getService(serviceUuid)!!
            .getCharacteristic(characteristicUuid)!!

        val legacyResults = results.map {
            it == BluetoothStatusCodes.SUCCESS
        }

        `when`(
            peer.gatt.writeCharacteristic(characteristic)
        ).thenReturn(
            legacyResults.first(),
            *legacyResults.drop(1).toTypedArray()
        )

        `when`(
            peer.gatt.writeCharacteristic(
                eq(characteristic),
                any(ByteArray::class.java),
                eq(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            )
        ).thenReturn(
            results.first(),
            *results.drop(1).toTypedArray()
        )
    }

    private fun attemptedPayloads(peer: Peer): List<Int> {

        val characteristic = peer.gatt
            .getService(serviceUuid)!!
            .getCharacteristic(characteristicUuid)!!

        val modernWrites = mockingDetails(peer.gatt)
            .invocations
            .filter {
                it.method.name == "writeCharacteristic" &&
                        it.arguments.size == 3
            }

        if (modernWrites.isNotEmpty()) {
            return modernWrites.map {
                (it.arguments[1] as ByteArray)[0].toInt()
            }
        }

        return mockingDetails(characteristic)
            .invocations
            .filter {
                it.method.name == "setValue" &&
                        it.arguments.size == 1 &&
                        it.arguments[0] is ByteArray
            }
            .map {
                (it.arguments[0] as ByteArray)[0].toInt()
            }
    }

    @Test
    fun fifo_preservesEstablishedConnections() {
        val b = peer("B")
        val c = peer("C")
        val d = peer("D")
        val e = peer("E")
        connect(b, c, d, e)
        assertEquals(listOf("B"), starts)
        assertEquals(BleConnectionState.QUEUED, lastState(e))

        connected(b)
        servicesDiscovered(b)
        assertEquals(listOf("B"), starts)
        assertNull(client.getMaxWriteSize("B"))
        b.callback.onMtuChanged(b.gatt, 247, BluetoothGatt.GATT_SUCCESS)
        clock.advanceBy(0L)
        assertEquals(listOf("B", "C"), starts)

        ready(c)
        ready(d)
        ready(e)
        assertEquals(listOf("B", "C", "D", "E"), starts)
        for (p in listOf(b, c, d, e)) {
            assertEquals(BleConnectionState.READY, lastState(p))
            assertEquals(244, client.getMaxWriteSize(p.address))
            verify(p.gatt, never()).close()
        }
    }

    @Test
    fun connectionError_closesGattAndAdvancesQueue() {
        val b = peer("B")
        val c = peer("C")
        connect(b, c)
        b.callback.onConnectionStateChange(b.gatt, 133, BluetoothProfile.STATE_DISCONNECTED)
        clock.advanceBy(0L)
        verify(b.gatt).close()
        assertEquals(BleConnectionState.DISCONNECTED, lastState(b))
        assertEquals(listOf("B", "C"), starts)
        assertEquals(BleConnectionState.CONNECTING, lastState(c))
    }

    @Test
    fun timeout_startsNextPeerWithItsOwnFullTimeout() {
        val b = peer("B")
        val c = peer("C")
        connect(b, c)
        clock.advanceBy(14_999L)
        assertEquals(listOf("B"), starts)
        clock.advanceBy(1L)
        verify(b.gatt).disconnect()
        verify(b.gatt).close()
        assertEquals(listOf("B", "C"), starts)
        clock.advanceBy(14_999L)
        assertEquals(BleConnectionState.CONNECTING, lastState(c))
        verify(c.gatt, never()).close()
        clock.advanceBy(1L)
        verify(c.gatt).close()
        assertEquals(BleConnectionState.DISCONNECTED, lastState(c))
    }

    @Test
    fun staleCallback_cannotCloseRetryAtSameAddress() {
        val old = peer("B")
        connect(old)
        clock.advanceBy(15_000L)
        val retry = peer("B")
        val c = peer("C")
        connect(retry, c)

        old.callback.onConnectionStateChange(old.gatt, 133, BluetoothProfile.STATE_DISCONNECTED)
        old.callback.onMtuChanged(old.gatt, 517, BluetoothGatt.GATT_SUCCESS)
        clock.advanceBy(0L)
        assertEquals(BleConnectionState.CONNECTING, lastState(retry))
        assertEquals(listOf("B", "B"), starts)
        verify(retry.gatt, never()).close()
        ready(retry)
        assertEquals(listOf("B", "B", "C"), starts)
        assertEquals(244, client.getMaxWriteSize("B"))
    }

    @Test
    fun cancelPendingPeer_doesNotStartItsGatt() {
        val b = peer("B")
        val c = peer("C")
        val d = peer("D")
        connect(b, c, d)
        runOnNetwork { client.disconnect("C") }
        ready(b)
        assertEquals(listOf("B", "D"), starts)
        assertEquals(BleConnectionState.DISCONNECTED, lastState(c))
    }

    @Test
    fun disconnectAll_cancelsQueueAndClosesEstablishedAndActivePeers() {
        val b = peer("B")
        val c = peer("C")
        val d = peer("D")
        connect(b, c, d)
        ready(b)
        runOnNetwork { client.disconnectAll() }
        assertEquals(listOf("B", "C"), starts)
        for (p in listOf(b, c, d)) {
            assertEquals(BleConnectionState.DISCONNECTED, lastState(p))
            assertNull(client.getMaxWriteSize(p.address))
        }
        verify(b.gatt).close()
        verify(c.gatt).close()
        clock.advanceBy(60_000L)
        c.callback.onConnectionStateChange(c.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        clock.advanceBy(0L)
        assertEquals(listOf("B", "C"), starts)
        assertEquals(BleConnectionState.DISCONNECTED, client.connectionState)
        assertEquals(0, clock.pendingTaskCount)
    }

    @Test
    fun mtu_isIndependentForEachReadyPeer() {
        val b = peer("B")
        val c = peer("C")
        connect(b, c)
        ready(b, 247)
        ready(c, 185)
        assertEquals(244, client.getMaxWriteSize("B"))
        assertEquals(182, client.getMaxWriteSize("C"))
        b.callback.onMtuChanged(b.gatt, 517, BluetoothGatt.GATT_SUCCESS)
        clock.advanceBy(0L)
        assertEquals(514, client.getMaxWriteSize("B"))
        assertEquals(182, client.getMaxWriteSize("C"))
    }

    @Test
    fun earlyCallback_isProcessedAfterGattRegistration() {
        val b = peer("B", earlyConnected = true)
        connect(b)
        assertEquals(BleConnectionState.CONNECTED, lastState(b))
        verify(b.gatt).discoverServices()
        servicesDiscovered(b)
        b.callback.onMtuChanged(b.gatt, 247, BluetoothGatt.GATT_SUCCESS)
        clock.advanceBy(0L)
        assertEquals(BleConnectionState.READY, lastState(b))
    }

    @Test
    fun discoveryFailure_releasesAttempt() {
        val b = peer("B")
        val c = peer("C")
        `when`(b.gatt.discoverServices()).thenReturn(false)
        connect(b, c)
        connected(b)
        verify(b.gatt).close()
        assertEquals(BleConnectionState.DISCONNECTED, lastState(b))
        assertEquals(listOf("B", "C"), starts)
    }

    @Test
    fun cancelActivePeer_advancesQueue() {
        val b = peer("B")
        val c = peer("C")
        connect(b, c)
        runOnNetwork { client.disconnect("B") }
        verify(b.gatt).close()
        assertEquals(BleConnectionState.DISCONNECTED, lastState(b))
        assertEquals(listOf("B", "C"), starts)
    }

    @Test
    fun writeTimeout_closesOnlyAffectedPeer() {

        val b = peer("B")
        val c = peer("C")

        connect(b, c)

        ready(b)
        ready(c)

        runOnNetwork {
            assertTrue(
                client.sendBytesTo("B", byteArrayOf(1))
            )
        }

        assertEquals(1, writeCount(b))

        clock.advanceBy(4_999L)

        verify(b.gatt, never()).close()

        assertEquals(
            BleConnectionState.READY,
            lastState(b)
        )

        clock.advanceBy(1L)

        verify(b.gatt).disconnect()
        verify(b.gatt).close()

        assertEquals(
            BleConnectionState.DISCONNECTED,
            lastState(b)
        )

        assertNull(client.getMaxWriteSize("B"))

        // C must remain available.
        verify(c.gatt, never()).close()

        assertEquals(
            BleConnectionState.READY,
            lastState(c)
        )

        assertEquals(244, client.getMaxWriteSize("C"))

        runOnNetwork {
            assertTrue(
                client.sendBytesTo("C", byteArrayOf(2))
            )
        }

        assertEquals(1, writeCount(c))

        completeWrite(c)
    }


    @Test
    fun writeCallback_startsNextWriteWithFreshTimeout() {

        val b = peer("B")

        connect(b)
        ready(b)

        runOnNetwork {
            assertTrue(
                client.sendBytesTo("B", byteArrayOf(1))
            )

            assertTrue(
                client.sendBytesTo("B", byteArrayOf(2))
            )
        }

        // Only the first write should start.
        assertEquals(1, writeCount(b))

        clock.advanceBy(4_000L)

        completeWrite(b)

        // The second write now starts.
        assertEquals(2, writeCount(b))

        clock.advanceBy(4_999L)

        verify(b.gatt, never()).close()

        assertEquals(
            BleConnectionState.READY,
            lastState(b)
        )

        clock.advanceBy(1L)

        verify(b.gatt).close()

        assertEquals(
            BleConnectionState.DISCONNECTED,
            lastState(b)
        )
    }


    @Test
    fun successfulWrite_cancelsTimeout() {

        val b = peer("B")

        connect(b)
        ready(b)

        runOnNetwork {
            assertTrue(
                client.sendBytesTo("B", byteArrayOf(1))
            )
        }

        assertEquals(1, clock.pendingTaskCount)

        clock.advanceBy(2_000L)

        completeWrite(b)

        assertEquals(0, clock.pendingTaskCount)

        clock.advanceBy(10_000L)

        verify(b.gatt, never()).close()

        assertEquals(
            BleConnectionState.READY,
            lastState(b)
        )
    }


    @Test
    fun staleWriteCallback_cannotCompleteNewConnectionWrite() {

        val old = peer("B")

        connect(old)
        ready(old)

        runOnNetwork {
            assertTrue(
                client.sendBytesTo("B", byteArrayOf(1))
            )
        }

        // Old connection times out.
        clock.advanceBy(5_000L)

        verify(old.gatt).close()

        val retry = peer("B")

        connect(retry)
        ready(retry)

        runOnNetwork {
            assertTrue(
                client.sendBytesTo("B", byteArrayOf(2))
            )

            assertTrue(
                client.sendBytesTo("B", byteArrayOf(3))
            )
        }

        assertEquals(1, writeCount(retry))

        // A late callback arrives from the old connection.
        completeWrite(old)

        // It must not release the new connection's write queue.
        assertEquals(1, writeCount(retry))

        completeWrite(retry)

        assertEquals(2, writeCount(retry))

        completeWrite(retry)

        clock.advanceBy(10_000L)

        verify(retry.gatt, never()).close()

        assertEquals(
            BleConnectionState.READY,
            lastState(retry)
        )
    }

    @Test
    fun busyWrite_retriesWithoutLosingFifoQueue() {

        val b = peer("B")

        connect(b)
        ready(b)

        stubWriteResults(
            b,
            BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY,
            BluetoothStatusCodes.SUCCESS
        )

        runOnNetwork {
            assertTrue(client.sendBytesTo("B", byteArrayOf(1)))
            assertTrue(client.sendBytesTo("B", byteArrayOf(2)))
            assertTrue(client.sendBytesTo("B", byteArrayOf(3)))
        }

        assertEquals(1, writeCount(b))

        clock.advanceBy(99L)

        assertEquals(1, writeCount(b))

        clock.advanceBy(1L)

        // The first packet was retried.
        assertEquals(2, writeCount(b))

        completeWrite(b)

        assertEquals(3, writeCount(b))

        completeWrite(b)

        assertEquals(4, writeCount(b))

        completeWrite(b)

        assertEquals(
            listOf(1, 1, 2, 3),
            attemptedPayloads(b)
        )

        assertEquals(0, clock.pendingTaskCount)

        verify(b.gatt, never()).close()
    }

    @Test
    fun repeatedBusyWrite_closesOnlyAffectedPeer() {

        val b = peer("B")
        val c = peer("C")

        connect(b, c)
        ready(b)
        ready(c)

        stubWriteResults(
            b,
            BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY
        )

        runOnNetwork {
            assertTrue(client.sendBytesTo("B", byteArrayOf(1)))
            assertTrue(client.sendBytesTo("B", byteArrayOf(2)))
        }

        clock.advanceBy(100L)

        assertEquals(2, writeCount(b))

        clock.advanceBy(200L)

        assertEquals(3, writeCount(b))

        clock.advanceBy(399L)

        assertEquals(3, writeCount(b))

        verify(b.gatt, never()).close()

        clock.advanceBy(1L)

        assertEquals(4, writeCount(b))

        verify(b.gatt).close()

        assertEquals(
            BleConnectionState.DISCONNECTED,
            lastState(b)
        )

        verify(c.gatt, never()).close()

        assertEquals(
            BleConnectionState.READY,
            lastState(c)
        )

        runOnNetwork {
            assertTrue(client.sendBytesTo("C", byteArrayOf(3)))
        }

        completeWrite(c)

        assertEquals(0, clock.pendingTaskCount)
    }

    @Test
    fun disconnectWhileWaitingForWriteRetry_cancelsRetry() {

        val b = peer("B")

        connect(b)
        ready(b)

        stubWriteResults(
            b,
            BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY
        )

        runOnNetwork {
            assertTrue(client.sendBytesTo("B", byteArrayOf(1)))
        }

        assertEquals(1, clock.pendingTaskCount)
        assertEquals(1, writeCount(b))

        runOnNetwork {
            client.disconnect("B")
        }

        assertEquals(0, clock.pendingTaskCount)

        clock.advanceBy(10_000L)

        // No retry should have occurred.
        assertEquals(1, writeCount(b))

        verify(b.gatt).close()

        assertEquals(
            BleConnectionState.DISCONNECTED,
            lastState(b)
        )
    }

    @Test
    fun writeException_closesPeerAndClearsPendingTasks() {

        val b = peer("B")

        connect(b)
        ready(b)

        val characteristic = b.gatt
            .getService(serviceUuid)!!
            .getCharacteristic(characteristicUuid)!!

        `when`(
            b.gatt.writeCharacteristic(characteristic)
        ).thenThrow(SecurityException("Permission revoked"))

        `when`(
            b.gatt.writeCharacteristic(
                eq(characteristic),
                any(ByteArray::class.java),
                eq(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            )
        ).thenThrow(SecurityException("Permission revoked"))

        runOnNetwork {
            client.sendBytesTo("B", byteArrayOf(1))
        }

        verify(b.gatt).close()

        assertEquals(
            BleConnectionState.DISCONNECTED,
            lastState(b)
        )

        assertNull(client.getMaxWriteSize("B"))
        assertEquals(0, clock.pendingTaskCount)
    }

    @Test
    fun failedWriteCallback_doesNotRetryAcceptedPacket() {

        val b = peer("B")

        connect(b)
        ready(b)

        runOnNetwork {
            assertTrue(client.sendBytesTo("B", byteArrayOf(1)))
            assertTrue(client.sendBytesTo("B", byteArrayOf(2)))
        }

        assertEquals(1, writeCount(b))

        completeWrite(b, BluetoothGatt.GATT_FAILURE)

        assertEquals(2, writeCount(b))

        completeWrite(b)

        clock.advanceBy(10_000L)

        assertEquals(
            listOf(1, 2),
            attemptedPayloads(b)
        )

        assertEquals(0, clock.pendingTaskCount)

        verify(b.gatt, never()).close()
    }

    @Test
    fun mutatingOperations_rejectNonNetworkThread() {

        val b = peer("B")

        val task = FutureTask<List<Throwable?>> {

            val operations = listOf<() -> Unit>(
                { client.connect(b.device) },
                { client.sendBytesTo("B", byteArrayOf(1)) },
                { client.sendBytes(byteArrayOf(1)) },
                { client.disconnect("B") },
                { client.disconnectAll() }
            )

            operations.map { operation ->
                runCatching {
                    operation()
                }.exceptionOrNull()
            }
        }

        Thread(task, "WrongNetworkThread").apply {
            isDaemon = true
            start()
        }

        val errors = task.get(5L, TimeUnit.SECONDS)

        assertEquals(5, errors.size)

        errors.forEach { error ->
            assertTrue(error is IllegalStateException)
        }

        // Wrong-thread calls must not change BLE state.
        assertTrue(starts.isEmpty())
        assertTrue(states.isEmpty())

        assertEquals(
            BleConnectionState.DISCONNECTED,
            client.connectionState
        )

        // The correct network thread must still work.
        connect(b)
        ready(b)

        assertEquals(listOf("B"), starts)

        assertEquals(
            BleConnectionState.READY,
            lastState(b)
        )
    }

    @Test
    fun readOnlyOperations_areAvailableFromOtherThreads() {

        val b = peer("B")

        connect(b)
        ready(b, mtu = 247)

        val task = FutureTask<Pair<BleConnectionState, Int?>> {

            client.connectionState to
                    client.getMaxWriteSize("B")
        }

        Thread(task, "ExternalReaderThread").apply {
            isDaemon = true
            start()
        }

        val (state, maxWriteSize) =
            task.get(5L, TimeUnit.SECONDS)

        assertEquals(
            BleConnectionState.READY,
            state
        )

        assertEquals(244, maxWriteSize)

        verify(b.gatt, never()).close()
    }
}