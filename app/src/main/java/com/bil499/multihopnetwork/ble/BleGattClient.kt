package com.bil499.multihopnetwork.ble

import android.bluetooth.BluetoothDevice
import android.content.Context
import java.util.concurrent.ScheduledExecutorService

/** Public address-based client facade. The connection manager owns all GATT state. */
class BleGattClient(
    context: Context,
    executor: ScheduledExecutorService
) {
    private val connections = GattConnectionManager(context, executor)

    var onPeerStateChanged: ((String, BleConnectionState) -> Unit)?
        get() = connections.onPeerStateChanged
        set(value) { connections.onPeerStateChanged = value }

    val connectionState: BleConnectionState
        get() = connections.connectionState

    fun connect(device: BluetoothDevice) = connections.connect(device)
    fun disconnect(deviceAddress: String) = connections.disconnect(deviceAddress)
    fun disconnectAll() = connections.disconnectAll()

    fun sendBytesTo(deviceAddress: String, data: ByteArray): Boolean =
        connections.sendBytesTo(deviceAddress, data)

    fun getMaxWriteSize(deviceAddress: String): Int? =
        connections.getMaxWriteSize(deviceAddress)
}