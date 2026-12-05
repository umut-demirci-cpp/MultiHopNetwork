package com.bil499.multihopnetwork.ble

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.ActivityCompat
import com.bil499.multihopnetwork.ble.BleProtocolIds.SERVICE_UUID
import com.bil499.multihopnetwork.ble.BleProtocolIds.CHARACTERISTIC_UUID
import android.bluetooth.BluetoothGattCharacteristic
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Owns connection scheduling, GATT identity, connection state and MTU.
 * Mutations and Android callback processing run on the owning network thread.
 * Read-only diagnostics retain their original synchronization.
 */
internal class GattConnectionManager(
    private val context: Context,
    private val executor: ScheduledExecutorService
) {

    // The client is created on the MeshNode network thread.
    private val networkThread = Thread.currentThread()

    /**
     * Ensures that mutable BLE state is accessed only
     * from the owning network thread.
     */
    private fun checkNetworkThread() {
        check(Thread.currentThread() === networkThread) {
            "BleGattClient must be accessed from its network thread. " +
                    "Expected: ${networkThread.name}, " +
                    "Actual: ${Thread.currentThread().name}"
        }
    }

    /*
     * Tek bir BLE cihazına ait GATT bağlantı bilgilerini tutar.
     *
     * Çoklu bağlantı desteğinde her cihaz için
     * ayrı bir PeerConnection nesnesi oluşturacağız.
     */
    private inner class PeerConnection(

        // Bağlandığımız fiziksel BLE cihazı.
        val device: BluetoothDevice,
        val attempt: ConnectionScheduler.Attempt

    ) {

        // Bu cihaza ait GATT bağlantısı.
        var gatt: BluetoothGatt? = null

        // Bu cihazın bağlantı durumu.
        var state = BleConnectionState.CONNECTING

        var connectionTimeout: ScheduledFuture<*>? = null
        var awaitingMtu = false

        // Bu bağlantıya ait MTU değeri.
        var mtu = 23

        val writes = GattWriteQueue(
            context = context,
            executor = executor,
            address = device.address,
            readyGatt = { readyGatt(this) },
            isCurrent = { findPeerConnection(it) === this },
            onFailure = { closePeer(this) }
        )
    }


    /*
     * Birden fazla BLE cihazının bağlantı bilgilerini saklar.
     *
     * Key (String):
     * BLE cihazının adresi.
     *
     * Value (PeerConnection):
     * O cihaza ait GATT bağlantısı, MTU,
     * bağlantı durumu ve mesaj kuyruğu.
     *
     * Örneğin:
     * connections["AA:BB:CC:DD:EE:FF"] = peer
     */
    private val connections = mutableMapOf<String, PeerConnection>()

    /*
     * GATT callback'leri farklı thread'lerden gelebilir.
     *
     * connections haritasına aynı anda erişilmesi
     * sorun oluşturabileceği için bu kilidi kullanacağız.
     *
     * İleride haritaya ekleme, silme ve okuma
     * işlemlerini synchronized ile koruyacağız.
     */
    private val connectionsLock = Any()


    private val scheduler = ConnectionScheduler()
    private val queuedDevices = mutableMapOf<String, BluetoothDevice>()

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
    }

    private fun findPeerConnection(gatt: BluetoothGatt): PeerConnection? =
        synchronized(connectionsLock) {
            connections.values.firstOrNull { it.gatt === gatt }
        }


    private fun postGattEvent(action: () -> Unit) {

        try {

            executor.execute {

                checkNetworkThread()

                action()
            }

        } catch (e: RejectedExecutionException) {

            Log.d(
                "MultiHopBLE",
                "GATT event ignored: network executor closed"
            )
        }
    }

    private fun refreshOverallState() {
        val state = synchronized(connectionsLock) {
            when {
                connections.values.any { it.state == BleConnectionState.READY } ->
                    BleConnectionState.READY
                connections.values.any { it.state == BleConnectionState.CONNECTED } ->
                    BleConnectionState.CONNECTED
                connections.values.any { it.state == BleConnectionState.CONNECTING } ->
                    BleConnectionState.CONNECTING
                scheduler.pendingCount > 0 -> BleConnectionState.QUEUED
                else -> BleConnectionState.DISCONNECTED
            }
        }
        updateState(state)
    }

    private fun finishAttempt(peer: PeerConnection) {
        peer.connectionTimeout?.cancel(false)
        peer.connectionTimeout = null
        if (scheduler.finish(peer.attempt)) {
            // Defer the pump: a batch of disconnects (e.g. NeighborManager.stop)
            // can finish cancelling pending requests before a new attempt starts.
            postGattEvent { startNextConnection() }
        }
    }

    private fun markReady(peer: PeerConnection, mtu: Int) {
        synchronized(connectionsLock) {
            if (connections[peer.device.address] !== peer ||
                peer.state != BleConnectionState.CONNECTED
            ) return
            peer.mtu = mtu
            peer.awaitingMtu = false
            peer.state = BleConnectionState.READY
        }
        finishAttempt(peer)
        refreshOverallState()
        Log.d("MultiHopBLE", "Peer READY: ${peer.device.address}, MTU: $mtu")
        onPeerStateChanged?.invoke(peer.device.address, BleConnectionState.READY)
    }

    private fun closeGatt(gatt: BluetoothGatt, disconnectFirst: Boolean) {
        if (disconnectFirst) {
            try {
                gatt.disconnect()
            } catch (e: SecurityException) {
                Log.w("MultiHopBLE", "GATT disconnect permission denied", e)
            } catch (e: Exception) {
                Log.w("MultiHopBLE", "GATT disconnect failed", e)
            }
        }
        try {
            gatt.close()
        } catch (e: SecurityException) {
            Log.w("MultiHopBLE", "GATT close permission denied", e)
        } catch (e: Exception) {
            Log.w("MultiHopBLE", "GATT close failed", e)
        }
    }

    private fun closePeer(peer: PeerConnection, disconnectFirst: Boolean = true) {
        val address = peer.device.address
        val gatt = synchronized(connectionsLock) {
            if (connections[address] !== peer) return
            connections.remove(address)
            peer.state = BleConnectionState.DISCONNECTED
            val oldGatt = peer.gatt
            peer.gatt = null
            oldGatt
        }
        peer.writes.clear()
        gatt?.let { closeGatt(it, disconnectFirst) }
        finishAttempt(peer)
        refreshOverallState()
        onPeerStateChanged?.invoke(address, BleConnectionState.DISCONNECTED)
    }

    /*
     * Belirli bir BLE cihazının bağlantı durumunu bildirir.
     *
     * String:
     * Bağlanan veya bağlantısı kopan cihazın BLE adresi.
     *
     * BleConnectionState:
     * QUEUED, CONNECTING, CONNECTED, READY veya DISCONNECTED.
     *
     * Neighbor Discovery bu callback sayesinde
     * hangi komşunun durumunun değiştiğini anlayabilir.
     */
    @Volatile
    var onPeerStateChanged:
            ((String, BleConnectionState) -> Unit)? = null

    /*
     * Bağlantının mevcut durumunu saklar.
     */
    @Volatile
    var connectionState = BleConnectionState.DISCONNECTED
        private set

    /*
     * Updates the aggregate diagnostic connection state.
     */
    private fun updateState(newState: BleConnectionState) {

        if (connectionState == newState) {
            return
        }

        connectionState = newState

        Log.d(
            "MultiHopBLE",
            "GATT state changed: $newState"
        )

    }

    // Android may deliver callbacks before connectGatt() returns. Posting them
    // to the network executor lets the current connection task register its GATT
    // object first, and serializes state changes with connect/disconnect calls.
    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            postGattEvent { handleConnectionState(gatt, status, newState) }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            postGattEvent { handleServicesDiscovered(gatt, status) }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            postGattEvent { handleMtuChanged(gatt, mtu, status) }
        }


        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            postGattEvent {

                val peer = findPeerConnection(gatt)
                    ?: return@postGattEvent

                if (characteristic.uuid != CHARACTERISTIC_UUID) {
                    return@postGattEvent
                }
                peer.writes.onWriteCompleted(status)
            }
        }
    }

    private fun handleConnectionState(gatt: BluetoothGatt, status: Int, newState: Int) {
        val peer = findPeerConnection(gatt) ?: return
        val address = peer.device.address
        if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
            Log.d("MultiHopBLE", "GATT connection ended: $address, status=$status")
            closePeer(peer, disconnectFirst = newState != BluetoothProfile.STATE_DISCONNECTED)
            return
        }
        if (newState != BluetoothProfile.STATE_CONNECTED ||
            peer.state != BleConnectionState.CONNECTING
        ) return

        synchronized(connectionsLock) { peer.state = BleConnectionState.CONNECTED }
        refreshOverallState()
        onPeerStateChanged?.invoke(address, BleConnectionState.CONNECTED)
        try {
            if (!gatt.discoverServices()) {
                Log.e("MultiHopBLE", "GATT service discovery could not start: $address")
                closePeer(peer)
            }
        } catch (e: SecurityException) {
            Log.e("MultiHopBLE", "Service discovery permission denied", e)
            closePeer(peer)
        } catch (e: Exception) {
            Log.e("MultiHopBLE", "Service discovery failed", e)
            closePeer(peer)
        }
    }

    private fun handleServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        val peer = findPeerConnection(gatt) ?: return
        if (peer.state != BleConnectionState.CONNECTED || peer.awaitingMtu) return
        if (status != BluetoothGatt.GATT_SUCCESS ||
            gatt.getService(SERVICE_UUID)?.getCharacteristic(CHARACTERISTIC_UUID) == null
        ) {
            Log.e("MultiHopBLE", "MultiHop service/characteristic discovery failed: $status")
            closePeer(peer)
            return
        }
        peer.awaitingMtu = true
        try {
            if (!gatt.requestMtu(247)) {
                Log.w("MultiHopBLE", "MTU request could not start, using default MTU")
                markReady(peer, 23)
            }
        } catch (e: SecurityException) {
            Log.e("MultiHopBLE", "MTU request permission denied", e)
            closePeer(peer)
        } catch (e: Exception) {
            Log.e("MultiHopBLE", "MTU request failed", e)
            closePeer(peer)
        }
    }

    private fun handleMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        val peer = findPeerConnection(gatt) ?: return
        if (peer.state == BleConnectionState.READY) {
            // A later MTU update must not finish another peer's attempt.
            if (status == BluetoothGatt.GATT_SUCCESS) {
                synchronized(connectionsLock) { peer.mtu = mtu.coerceAtLeast(23) }
            }
            return
        }
        if (!peer.awaitingMtu || peer.state != BleConnectionState.CONNECTED) return
        markReady(peer, if (status == BluetoothGatt.GATT_SUCCESS) mtu.coerceAtLeast(23) else 23)
    }

    /** Enqueue once; the network executor owns scheduler state. */
    fun connect(device: BluetoothDevice) {
        checkNetworkThread()

        val address = device.address
        val existing = synchronized(connectionsLock) { connections[address] }
        if (existing != null) {
            onPeerStateChanged?.invoke(address, existing.state)
            return
        }
        if (!scheduler.enqueue(address)) {
            onPeerStateChanged?.invoke(address, BleConnectionState.QUEUED)
            return
        }
        queuedDevices[address] = device
        Log.d("MultiHopBLE", "Peer QUEUED: $address, pending=${scheduler.pendingCount}")
        onPeerStateChanged?.invoke(address, BleConnectionState.QUEUED)
        refreshOverallState()
        startNextConnection()
    }

    private fun startNextConnection() {
        val attempt = scheduler.takeNext() ?: return
        val address = attempt.address
        val device = queuedDevices.remove(address)
        if (device == null) {
            scheduler.finish(attempt)
            postGattEvent { startNextConnection() }
            refreshOverallState()
            onPeerStateChanged?.invoke(address, BleConnectionState.DISCONNECTED)
            return
        }
        val peer = PeerConnection(device, attempt)
        synchronized(connectionsLock) { connections[address] = peer }
        refreshOverallState()
        onPeerStateChanged?.invoke(address, BleConnectionState.CONNECTING)
        Log.d("MultiHopBLE", "Peer CONNECTING: $address")

        try {
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED
            ) {
                Log.e("MultiHopBLE", "BLUETOOTH_CONNECT permission missing")
                closePeer(peer)
                return
            }
            peer.connectionTimeout = executor.schedule(Runnable {
                if (scheduler.activeAttempt === attempt) {
                    Log.w("MultiHopBLE", "GATT connection timed out: $address")
                    closePeer(peer)
                }
            }, CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) {
                Log.e("MultiHopBLE", "connectGatt returned null: $address")
                closePeer(peer)
                return
            }
            synchronized(connectionsLock) {
                peer.gatt = gatt
            }
            Log.d("MultiHopBLE", "GATT connection requested: $address")
        } catch (e: Exception) {
            Log.e("MultiHopBLE", "GATT connection could not start: $address", e)
            closePeer(peer)
        }
    }

    /*
     * BLE üzerinden ham byte verisi gönderir.
     *
     * PacketCodec tarafından oluşturulan paketler
     * bu fonksiyona ByteArray olarak verilebilir.
     *
     * BLE katmanı paketin içeriğini yorumlamaz.
     * Yalnızca karşı cihaza taşır.
     */


    /*
     * Belirtilen BLE cihazına tek bir GATT Write
     * işleminde gönderilebilecek maksimum
     * ByteArray boyutunu döndürür.
     *
     * Örnek:
     * MTU 517 ise -> 514 byte
     * MTU 247 ise -> 244 byte
     * MTU 23 ise -> 20 byte
     *
     * Cihaz bağlı değilse veya READY değilse
     * null döndürür.
     */
    fun getMaxWriteSize(deviceAddress: String): Int? {

        /*
         * connections haritasına farklı thread'lerden
         * erişilebildiği için synchronized kullanıyoruz.
         */
        return synchronized(connectionsLock) {

            val peer = connections[deviceAddress]

            if (peer?.state == BleConnectionState.READY) {

                // ATT Write başlığı için 3 byte çıkarılır.
                peer.mtu - 3

            } else {

                // Cihaz bilinmiyor veya henüz hazır değil.
                null
            }
        }
    }


    /*
     * Belirtilen BLE cihazına ham ByteArray gönderir.
     *
     * deviceAddress:
     * Mesajın gönderileceği BLE cihazının adresi.
     *
     * data:
     * Gönderilecek ham veri.
     *
     * Bu fonksiyon paketin içeriğini yorumlamaz.
     * Yalnızca doğru cihazın GATT kuyruğuna ekler.
     */
    fun sendBytesTo(
        deviceAddress: String,
        data: ByteArray
    ): Boolean {
        checkNetworkThread()

        // Boş veri gönderilmesini engelle.
        if (data.isEmpty()) {
            Log.e(
                "MultiHopBLE",
                "Cannot send empty message"
            )
            return false
        }

        /*
         * Hedef cihazın PeerConnection kaydını bul.
         *
         * Her cihaz connections haritasında
         * kendi Bluetooth adresiyle saklanıyor.
         */
        val peer = synchronized(connectionsLock) {
            connections[deviceAddress]
        }

        if (peer == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: Unknown peer $deviceAddress"
            )
            return false
        }

        /*
         * Hedef cihaz hâlâ kayıtlı mı?
         * Bağlantısı veri göndermeye hazır mı?
         *
         * MTU değerini de aynı kilit altında okuyoruz.
         */
        val peerMtu = synchronized(connectionsLock) {

            if (
                connections[deviceAddress] === peer &&
                peer.state == BleConnectionState.READY
            ) {
                peer.mtu
            } else {
                null
            }
        }

        if (peerMtu == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: Peer $deviceAddress is not READY"
            )
            return false
        }

        /*
         * GATT Write için kullanılabilecek
         * maksimum veri boyutunu hesapla.
         *
         * 3 byte ATT başlığına ayrılır.
         */
        val maxPayload = peerMtu - 3

        if (data.size > maxPayload) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: ${data.size} exceeds peer limit $maxPayload"
            )
            return false
        }

        return peer.writes.enqueue(data)
    }

    /** Returns the current ready GATT or closes a peer with a missing GATT. */
    private fun readyGatt(peer: PeerConnection): BluetoothGatt? {
        val gatt = synchronized(connectionsLock) {
            if (connections[peer.device.address] !== peer ||
                peer.state != BleConnectionState.READY
            ) return null
            peer.gatt
        }
        if (gatt == null) {
            Log.e("MultiHopBLE", "Peer GATT connection missing")
            closePeer(peer)
        }
        return gatt
    }

    /*
     * Yalnızca belirtilen BLE cihazının
     * GATT Client bağlantısını kapatır.
     *
     * Diğer cihazların bağlantıları ve mesaj
     * kuyrukları korunur.
     */
    fun disconnect(deviceAddress: String) {
        checkNetworkThread()

        if (scheduler.cancelPending(deviceAddress)) {
            queuedDevices.remove(deviceAddress)
            refreshOverallState()
            onPeerStateChanged?.invoke(deviceAddress, BleConnectionState.DISCONNECTED)
            return
        }
        val peer = synchronized(connectionsLock) { connections[deviceAddress] } ?: return
        closePeer(peer)
    }

    /** Cancel all queued attempts before closing connections. */
    fun disconnectAll() {
        checkNetworkThread()

        val queuedAddresses = queuedDevices.keys.toList()
        scheduler.reset()
        queuedDevices.clear()
        val peers = synchronized(connectionsLock) { connections.values.toList() }
        peers.forEach { closePeer(it) }
        queuedAddresses.forEach { address ->
            onPeerStateChanged?.invoke(address, BleConnectionState.DISCONNECTED)
        }
        refreshOverallState()
    }
}