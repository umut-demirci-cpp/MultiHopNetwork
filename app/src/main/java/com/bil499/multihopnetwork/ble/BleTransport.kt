package com.bil499.multihopnetwork.ble

/** Address-based BLE transport used by the mesh network modules. */
interface BleTransport {
    fun startAdvertising(nodeId: Int)
    fun stopAdvertising()
    fun startScanning()
    fun stopScanning()

    /** Reports service registration success or failure. Stopping cancels startup. */
    fun startGattServer(onResult: (Boolean) -> Unit = {})
    fun stopGattServer()

    var onPeerDiscovered: ((address: String, rssi: Int, nodeId: Int) -> Unit)?
    var onPeerStateChanged: ((String, BleConnectionState) -> Unit)?
    var onBytesReceivedFromPeer: ((String, ByteArray) -> Unit)?

    /** Requests an asynchronous connection to the specified peer. */
    fun connect(address: String)
    fun disconnect(address: String)

    /** Cancels queued connection attempts and closes all outgoing connections. */
    fun disconnectAll()

    /** True means queued for writing, not delivered to the remote device. */
    fun sendBytesTo(deviceAddress: String, data: ByteArray): Boolean

    /** Maximum single-write payload in bytes, or null if the peer is not ready. */
    fun getMaxWriteSize(deviceAddress: String): Int?
}
