package com.bil499.multihopnetwork.testing

import android.bluetooth.BluetoothDevice
import com.bil499.multihopnetwork.ble.BleConnectionState
import com.bil499.multihopnetwork.ble.BleTransport
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.protocol.PacketCodec

/*
 * Unit testler için sahte BLE katmanı.
 *
 * Hiçbir şey göndermez; yapılan çağrıları kaydeder.
 * Testler bu kayıtlara bakarak modülün BLE'ye ne yaptığını kontrol eder.
 */
@Suppress("OVERRIDE_DEPRECATION")
class FakeBleTransport : BleTransport {

    // connect(address) çağrıları, sırayla.
    val connects = mutableListOf<String>()

    // disconnect(address) çağrıları, sırayla.
    val disconnects = mutableListOf<String>()

    // sendBytesTo çağrıları: (adres, veri).
    val sent = mutableListOf<Pair<String, ByteArray>>()

    // sendBytesTo'nun döndüreceği değer.
    var sendResult = true

    // getMaxWriteSize'ın döndüreceği değer.
    var maxWriteSize: Int? = 244

    // Bir adrese gönderilen ve çözülebilen paketler.
    fun packetsSentTo(address: String): List<Packet> =
        sent.filter { it.first == address }
            .mapNotNull { PacketCodec.deserialize(it.second) }

    override var onPeerDiscovered: ((address: String, rssi: Int, nodeId: Int) -> Unit)? = null
    override var onBytesReceivedFromPeer: ((String, ByteArray) -> Unit)? = null
    override var onPeerStateChanged: ((String, BleConnectionState) -> Unit)? = null

    override fun connect(address: String) {
        connects.add(address)
    }

    override fun disconnect(address: String) {
        disconnects.add(address)
    }

    override fun sendBytesTo(deviceAddress: String, data: ByteArray): Boolean {
        sent.add(deviceAddress to data.copyOf())
        return sendResult
    }

    override fun getMaxWriteSize(deviceAddress: String): Int? = maxWriteSize

    override fun startScanning() {}
    override fun stopScanning() {}
    override fun startGattServer(onResult: (Boolean) -> Unit) {
        onResult(true)
    }
    override fun stopGattServer() {}
    override fun stopAdvertising() {}

    // Eski (deprecated) üyeler: üst katmanlar kullanmaz.
    override fun startAdvertising() {}
    override fun startAdvertising(nodeId: Int) {}
    override var onDeviceFoundWithRssi: ((BluetoothDevice, Int) -> Unit)? = null
    override fun connect(device: BluetoothDevice) {}
    override fun disconnectAll() {}
    override fun sendBytes(data: ByteArray) {}
    override var onBytesReceived: ((ByteArray) -> Unit)? = null
    override var onConnectionChanged: ((Boolean) -> Unit)? = null
    override var onStateChanged: ((BleConnectionState) -> Unit)? = null
}
