package com.bil499.multihopnetwork.ble

/** Only the data-send operation needed by forwarding. */
interface PeerPacketSender {
    /** True means queued for writing, not delivered to the remote device. */
    fun sendBytesTo(deviceAddress: String, data: ByteArray): Boolean
}

/** Peer operations required by neighbor discovery and link management. */
interface PeerLinkTransport : PeerPacketSender {
    fun connect(address: String)
    fun disconnect(address: String)
}

/** Full BLE transport used by the mesh lifecycle coordinator. */
interface BleTransport : PeerLinkTransport {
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

    /** Cancels queued connection attempts and closes all outgoing connections. */
    fun disconnectAll()

    /** Maximum single-write payload in bytes, or null if the peer is not ready. */
    fun getMaxWriteSize(deviceAddress: String): Int?
}
