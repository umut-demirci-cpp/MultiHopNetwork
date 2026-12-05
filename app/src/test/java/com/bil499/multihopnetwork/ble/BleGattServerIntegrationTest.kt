package com.bil499.multihopnetwork.ble

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.*
import java.util.UUID

@Suppress("DEPRECATION")
class BleGattServerIntegrationTest {

    private val serviceUuid = UUID.fromString("12345678-1234-1234-1234-123456789abc")
    private val characteristicUuid = UUID.fromString("87654321-4321-4321-4321-cba987654321")
    private val address = "00:11:22:33:44:55"

    private lateinit var context: Context
    private lateinit var manager: BluetoothManager
    private lateinit var server: BleGattServer
    private lateinit var device: BluetoothDevice
    private lateinit var characteristic: BluetoothGattCharacteristic

    private var logMock: MockedStatic<Log>? = null
    private var permissionMock: MockedStatic<ContextCompat>? = null
    private var serviceMocks: MockedConstruction<BluetoothGattService>? = null
    private var characteristicMocks: MockedConstruction<BluetoothGattCharacteristic>? = null

    private data class Session(
        val gatt: BluetoothGattServer,
        val callback: BluetoothGattServerCallback,
        val service: BluetoothGattService,
        val results: MutableList<Boolean>
    )

    @Before
    fun setUp() {
        logMock = mockStatic(Log::class.java)
        context = mock(Context::class.java)
        manager = mock(BluetoothManager::class.java)
        `when`(context.getSystemService(Context.BLUETOOTH_SERVICE)).thenReturn(manager)

        // ActivityCompat inherits this static method from ContextCompat.
        permissionMock = mockStatic(ContextCompat::class.java).also { permission ->
            permission.`when`<Int> {
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
            }.thenReturn(PackageManager.PERMISSION_GRANTED)
        }

        // The local JVM has no functional Android framework constructors.
        serviceMocks = mockConstruction(BluetoothGattService::class.java) { mock, construction ->
            `when`(mock.uuid).thenReturn(construction.arguments()[0] as UUID)
            `when`(mock.addCharacteristic(any(BluetoothGattCharacteristic::class.java)))
                .thenReturn(true)
        }
        characteristicMocks = mockConstruction(BluetoothGattCharacteristic::class.java) { mock, construction ->
            `when`(mock.uuid).thenReturn(construction.arguments()[0] as UUID)
        }

        device = mock(BluetoothDevice::class.java)
        `when`(device.address).thenReturn(address)
        characteristic = mock(BluetoothGattCharacteristic::class.java)
        `when`(characteristic.uuid).thenReturn(characteristicUuid)
        server = BleGattServer(context)
    }

    @After
    fun tearDown() {
        try {
            if (::server.isInitialized) server.stopServer()
        } finally {
            characteristicMocks?.close()
            serviceMocks?.close()
            permissionMock?.close()
            logMock?.close()
        }
    }

    private fun startSession(): Session {
        val gatt = mock(BluetoothGattServer::class.java)
        var callback: BluetoothGattServerCallback? = null
        val results = mutableListOf<Boolean>()

        doAnswer { invocation ->
            callback = invocation.getArgument<BluetoothGattServerCallback>(1)
            gatt
        }.`when`(manager).openGattServer(
            eq(context), any(BluetoothGattServerCallback::class.java)
        )

        `when`(gatt.addService(any(BluetoothGattService::class.java))).thenReturn(true)
        // Successful response submission is the default for these tests.
        doReturn(true).`when`(gatt).sendResponse(
            eq(device), anyInt(), anyInt(), eq(0), isNull<ByteArray>()
        )
        val previousServiceCount = serviceMocks!!.constructed().size
        server.startServer { results.add(it) }

        val constructed = serviceMocks!!.constructed()
        assertEquals(previousServiceCount + 1, constructed.size)
        val service = constructed.last()
        verify(gatt).addService(service)
        return Session(gatt, requireNotNull(callback), service, results)
    }

    private fun ready(session: Session) {
        session.callback.onServiceAdded(BluetoothGatt.GATT_SUCCESS, session.service)
        assertEquals(listOf(true), session.results)
    }

    private fun write(
        session: Session,
        requestId: Int,
        value: ByteArray = byteArrayOf(1),
        target: BluetoothGattCharacteristic = characteristic,
        prepared: Boolean = false,
        responseNeeded: Boolean = true,
        offset: Int = 0
    ) {
        session.callback.onCharacteristicWriteRequest(
            device, requestId, target, prepared, responseNeeded, offset, value
        )
    }

    private fun expectResponse(session: Session, requestId: Int, status: Int) {
        verify(session.gatt).sendResponse(device, requestId, status, 0, null)
    }

    @Test
    fun startup_waitsForMatchingServiceAndCompletesOnce() {
        val session = startSession()
        assertTrue(session.results.isEmpty())

        val unrelatedService = mock(BluetoothGattService::class.java)
        `when`(unrelatedService.uuid).thenReturn(UUID(0L, 0L))
        session.callback.onServiceAdded(BluetoothGatt.GATT_SUCCESS, unrelatedService)
        assertTrue(session.results.isEmpty())

        ready(session)
        session.callback.onServiceAdded(BluetoothGatt.GATT_SUCCESS, session.service)
        assertEquals(listOf(true), session.results)
        verify(session.gatt, never()).close()
    }

    @Test
    fun serviceFailure_closesServerAndCompletesOnce() {
        val session = startSession()
        session.callback.onServiceAdded(BluetoothGatt.GATT_FAILURE, session.service)
        assertEquals(listOf(false), session.results)
        verify(session.gatt).close()

        session.callback.onServiceAdded(BluetoothGatt.GATT_SUCCESS, session.service)
        assertEquals(listOf(false), session.results)
    }

    @Test
    fun writeBeforeReady_isRejectedAndReadyWriteIsAccepted() {
        val received = mutableListOf<Int>()
        server.onBytesReceivedFromPeer = { _, bytes -> received.add(bytes[0].toInt()) }
        val session = startSession()

        write(session, 1)
        assertTrue(received.isEmpty())
        expectResponse(session, 1, BluetoothGatt.GATT_FAILURE)

        ready(session)
        write(session, 2, byteArrayOf(2))
        assertEquals(listOf(2), received)
        expectResponse(session, 2, BluetoothGatt.GATT_SUCCESS)
    }

    @Test
    fun staleCallbacks_cannotCompleteOrDeliverToNewSession() {
        val old = startSession()
        ready(old)
        server.stopServer()
        verify(old.gatt).close()

        val received = mutableListOf<Int>()
        server.onBytesReceivedFromPeer = { _, bytes -> received.add(bytes[0].toInt()) }
        val current = startSession()
        assertNotSame(old.callback, current.callback)

        old.callback.onServiceAdded(BluetoothGatt.GATT_SUCCESS, old.service)
        assertTrue(current.results.isEmpty())
        write(old, 1)
        assertTrue(received.isEmpty())

        ready(current)
        write(old, 2)
        assertTrue(received.isEmpty())
        write(current, 3, byteArrayOf(3))
        assertEquals(listOf(3), received)

        assertFalse(mockingDetails(old.gatt).invocations.any { it.method.name == "sendResponse" })
        expectResponse(current, 3, BluetoothGatt.GATT_SUCCESS)
        assertEquals(1, mockingDetails(current.gatt).invocations.count { it.method.name == "sendResponse" })
    }

    @Test
    fun invalidWriteRequests_areRejectedWithoutDelivery() {
        val session = startSession()
        ready(session)
        var deliveries = 0
        server.onBytesReceivedFromPeer = { _, _ -> deliveries++ }

        val foreign = mock(BluetoothGattCharacteristic::class.java)
        `when`(foreign.uuid).thenReturn(UUID(0L, 0L))
        write(session, 1, target = foreign)
        write(session, 2, prepared = true)
        write(session, 3, offset = 1)

        assertEquals(0, deliveries)
        for (requestId in 1..3) {
            expectResponse(session, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED)
        }
    }

    @Test
    fun receivedPayload_isIndependentOfFrameworkBuffer() {
        val session = startSession()
        ready(session)
        val original = byteArrayOf(7, 8)
        var received: ByteArray? = null
        var sender: String? = null
        server.onBytesReceivedFromPeer = { peer, bytes ->
            sender = peer
            received = bytes
        }

        write(session, 1, original)
        original[1] = 42

        assertEquals(address, sender)
        assertArrayEquals(byteArrayOf(7, 8), received)
        assertNotSame(original, received)
        received!![0] = 99
        assertEquals(7, original[0].toInt())
        expectResponse(session, 1, BluetoothGatt.GATT_SUCCESS)
    }

    @Test
    fun peerListenerFailure_doesNotPreventResponseOrLaterDelivery() {
        val session = startSession()
        ready(session)
        var deliveries = 0
        server.onBytesReceivedFromPeer = { _, _ ->
            deliveries++
            if (deliveries == 1) throw IllegalStateException("Listener failed")
        }

        write(session, 1)
        write(session, 2)
        assertEquals(2, deliveries)
        expectResponse(session, 1, BluetoothGatt.GATT_SUCCESS)
        expectResponse(session, 2, BluetoothGatt.GATT_SUCCESS)
    }

    @Test
    fun responseFailure_doesNotEscapeOrBlockLaterWrites() {
        val session = startSession()
        ready(session)
        var deliveries = 0
        server.onBytesReceivedFromPeer = { _, _ -> deliveries++ }

        `when`(session.gatt.sendResponse(device, 1, BluetoothGatt.GATT_SUCCESS, 0, null))
            .thenThrow(SecurityException("Permission revoked"))
        `when`(session.gatt.sendResponse(device, 2, BluetoothGatt.GATT_SUCCESS, 0, null))
            .thenReturn(true)

        write(session, 1)
        write(session, 2)
        assertEquals(2, deliveries)
        expectResponse(session, 1, BluetoothGatt.GATT_SUCCESS)
        expectResponse(session, 2, BluetoothGatt.GATT_SUCCESS)
    }

    @Test
    fun writeWithoutResponseRequest_deliversWithoutSendingResponse() {
        val session = startSession()
        ready(session)
        var deliveries = 0
        server.onBytesReceivedFromPeer = { _, _ -> deliveries++ }
        write(session, 1, responseNeeded = false)

        assertEquals(1, deliveries)
        assertFalse(mockingDetails(session.gatt).invocations.any { it.method.name == "sendResponse" })
    }

    @Test
    fun stopDuringPeerDelivery_preventsResponseAndLaterDelivery() {
        val session = startSession()
        ready(session)
        var deliveries = 0
        server.onBytesReceivedFromPeer = { _, _ ->
            deliveries++
            server.stopServer()
        }

        write(session, 1)
        write(session, 2)
        assertEquals(1, deliveries)
        verify(session.gatt).close()
        assertFalse(mockingDetails(session.gatt).invocations.any { it.method.name == "sendResponse" })
    }
}