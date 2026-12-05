package com.bil499.multihopnetwork.ble

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelUuid
import android.util.Log
import androidx.core.app.ActivityCompat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.bluetooth.BluetoothAdapter
import com.bil499.multihopnetwork.ble.BleProtocolIds.SERVICE_UUID

class AndroidBleTransport(
    private val context: Context
) : BleTransport {

    private var gattClient: BleGattClient? = null
    private var gattServer: BleGattServer? = null

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val bluetoothAdapter = bluetoothManager.adapter

    @Volatile
    override var onPeerDiscovered: ((String, Int, Int) -> Unit)? = null

    @Volatile
    override var onBytesReceivedFromPeer: ((String, ByteArray) -> Unit)? = null

    // The client dispatches peer state events on the network executor.
    override var onPeerStateChanged: ((String, BleConnectionState) -> Unit)? = null

    private val advertiseCallback = object : AdvertiseCallback() {

        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            super.onStartSuccess(settingsInEffect)

            Log.d(
                "MultiHopBLE",
                "BLE advertising started"
            )
        }

        override fun onStartFailure(errorCode: Int) {
            super.onStartFailure(errorCode)

            Log.e(
                "MultiHopBLE",
                "BLE advertising failed: $errorCode"
            )
        }
    }


    /*
     * BLE scanning sırasında bulunan cihazların sonuçlarını alan callback.
     *
     * Service UUID filtresi sayesinde buraya normalde sadece
     * bizim uygulamamızın Service UUID'sini yayınlayan cihazlar gelir.
     */
    private val scanCallback = object : ScanCallback() {

        override fun onScanResult(
            callbackType: Int,
            result: ScanResult
        ) {
            super.onScanResult(callbackType, result)

            /*
             * Bulunan cihazın Bluetooth adresini ve RSSI değerini yazdırıyoruz.
             *
             * RSSI (Received Signal Strength Indicator), alınan BLE
             * sinyalinin gücü hakkında bilgi verir.
             */
            Log.d(
                "MultiHopBLE",
                "Node found: ${result.device.address}, RSSI: ${result.rssi}"
            )

            /*
             * Scan Response içerisinde yayınlanan
             * Service Data alanından Node ID'yi oku.
             */
            val nodeIdBytes = result.scanRecord
                ?.getServiceData(ParcelUuid(SERVICE_UUID))

            // Node ID tam olarak 4 byte olmalıdır.
            // Veri eksikse veya hatalıysa callback'i çağırma.
            if (nodeIdBytes != null && nodeIdBytes.size == 4) {

                // Big Endian byte dizisini Int değerine dönüştür.
                val nodeId = ByteBuffer
                    .wrap(nodeIdBytes)
                    .order(ByteOrder.BIG_ENDIAN)
                    .int

                Log.d(
                    "MultiHopBLE",
                    "Peer discovered: " +
                            "address=${result.device.address}, " +
                            "RSSI=${result.rssi}, " +
                            "nodeId=${"%08X".format(nodeId)}"
                )

                // Komşu keşfi modülüne bilgileri aktar.
                onPeerDiscovered?.invoke(
                    result.device.address,
                    result.rssi,
                    nodeId
                )

            } else {

                // Node ID yoksa veya 4 byte değilse
                // komşu keşfi callback'ini çalıştırma.
                Log.d(
                    "MultiHopBLE",
                    "Scan result ignored for peer discovery: " +
                            "missing or invalid Node ID"
                )
            }

        }

        override fun onScanFailed(errorCode: Int) {
            super.onScanFailed(errorCode)

            Log.e(
                "MultiHopBLE",
                "BLE scan failed: $errorCode"
            )
        }
    }

    /*
     * Kendi Node ID'mizi BLE Scan Response içerisinde yayınlar.
     *
     * Advertising:
     * Uygulamamıza ait Service UUID'yi duyurur.
     *
     * Scan Response:
     * Aynı Service UUID altında 4 byte Node ID taşır.
     */
    override fun startAdvertising(nodeId: Int) {

        // Node ID'yi Big Endian olarak 4 byte'a dönüştür.
        val nodeIdBytes = ByteBuffer
            .allocate(4)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(nodeId)
            .array()

        // Node ID'nin reklamda taşınacak ek verisi.
        val scanResponse = AdvertiseData.Builder()
            .addServiceData(
                ParcelUuid(SERVICE_UUID),
                nodeIdBytes
            )
            .build()

        Log.d(
            "MultiHopBLE",
            "Advertising with Node ID: " +
                    nodeIdBytes.joinToString(" ") {
                        "%02X".format(it.toInt() and 0xFF)
                    }
        )

        /*
         * Android 12 ve üzerindeki cihazlarda BLE advertising için
         * BLUETOOTH_ADVERTISE izni gerekir.
         *
         * İzin yoksa advertising başlatılmadan fonksiyondan çıkılır.
         */
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_ADVERTISE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(
                "MultiHopBLE",
                "BLUETOOTH_ADVERTISE permission missing"
            )
            return
        }

        val advertiser =
            bluetoothAdapter.bluetoothLeAdvertiser

        /*
         * Bazı cihazlar BLE advertising desteklemeyebilir.
         * Advertiser alınamıyorsa işlemi devam ettirmiyoruz.
         */
        if (advertiser == null) {
            Log.e(
                "MultiHopBLE",
                "BLE advertiser unavailable"
            )
            return
        }

        /*
         * Advertising ayarları.
         *
         * LOW_LATENCY:
         * Daha sık advertising yapılmasını sağlar.
         * Test sırasında cihazların daha hızlı bulunması için kullanıyoruz.
         *
         * connectable = true:
         * Daha sonra GATT bağlantısı kurulabilmesine izin verir.
         */
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(
                AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
            )
            .setConnectable(true)
            .build()

        /*
         * BLE advertisement içerisinde projemizin Service UUID'sini
         * yayınlıyoruz.
         *
         * Cihaz adını eklemiyoruz çünkü advertisement paketinde
         * kullanılabilecek alan sınırlıdır.
         */
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()


        /*
         * Yeni Advertising başlatmadan önce,
         * aynı callback ile başlatılmış eski bir
         * Advertising oturumu varsa durdurmayı deniyoruz.
         *
         * İlk kez Advertising başlatılıyorsa
         * bu işlem mevcut bir oturum olmadığı için
         * herhangi bir yayını durdurmaz.
         *
         * Bluetooth kapatılıp açıldıktan sonra
         * yeniden başlatma işlemini daha güvenli
         * hale getirmek için bu adımı ekliyoruz.
         */
        try {

            advertiser.stopAdvertising(advertiseCallback)

            Log.d(
                "MultiHopBLE",
                "Previous BLE advertising stop requested before restart"
            )

        } catch (e: IllegalStateException) {

            Log.w(
                "MultiHopBLE",
                "Previous BLE advertising could not be stopped",
                e
            )

            return
        }

        // Service UUID is advertised; the Node ID is in the scan response.
        advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback)
    }

    /*
     * Daha önce başlatılmış olan BLE advertising işlemini durdurur.
     */
    override fun stopAdvertising() {

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_ADVERTISE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        bluetoothAdapter.bluetoothLeAdvertiser
            ?.stopAdvertising(advertiseCallback)

        Log.d(
            "MultiHopBLE",
            "BLE advertising stopped"
        )
    }


    /*
     * Çevredeki BLE cihazlarını taramaya başlar.
     *
     * ScanFilter sayesinde bütün BLE cihazlarını değil,
     * sadece bizim SERVICE_UUID değerimizi yayınlayan cihazları arıyoruz.
     */
    override fun startScanning() {

        /*
         * Android 12 ve üzerindeki cihazlarda BLE scanning için
         * BLUETOOTH_SCAN izni gerekir.
         */
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(
                "MultiHopBLE",
                "BLUETOOTH_SCAN permission missing"
            )
            return
        }

        val scanner =
            bluetoothAdapter.bluetoothLeScanner

        /*
         * Bluetooth kapalıysa veya scanner kullanılamıyorsa
         * tarama işlemini başlatamayız.
         */
        if (scanner == null) {
            Log.e(
                "MultiHopBLE",
                "BLE scanner unavailable"
            )
            return
        }

        /*
         * Sadece bizim uygulamamıza ait Service UUID'yi
         * yayınlayan BLE cihazlarını kabul eden filtre.
         */
        val filter = ScanFilter.Builder()
            .setServiceUuid(
                ParcelUuid(SERVICE_UUID)
            )
            .build()

        /*
         * LOW_LATENCY modu test sırasında cihazların
         * mümkün olduğunca hızlı bulunmasını sağlar.
         */
        val settings = ScanSettings.Builder()
            .setScanMode(
                ScanSettings.SCAN_MODE_LOW_LATENCY
            )
            .build()

        scanner.startScan(
            listOf(filter),
            settings,
            scanCallback
        )

        Log.d(
            "MultiHopBLE",
            "BLE scanning started"
        )
    }


    /*
     * Aktif BLE taramasını durdurur.
     */
    override fun stopScanning() {

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        bluetoothAdapter.bluetoothLeScanner
            ?.stopScan(scanCallback)

        Log.d(
            "MultiHopBLE",
            "BLE scanning stopped"
        )
    }

    /*
    * Transport üzerinden GATT Server'ı başlatır.
    */

    override fun startGattServer(onResult: (Boolean) -> Unit) {

        val server = gattServer

        if (server == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot start GATT Server: Server not attached"
            )

            onResult(false)
            return
        }

        Log.d(
            "MultiHopBLE",
            "Transport starting GATT Server"
        )

        server.startServer(onResult)
    }

    /*
     * Transport üzerinden GATT Server'ı durdurur.
     */
    override fun stopGattServer() {

        Log.d(
            "MultiHopBLE",
            "Transport stopping GATT Server"
        )

        gattServer?.stopServer()
    }

    /** Resolves the BLE address and delegates to the GATT client. */
    override fun connect(address: String) {

        // BLE adresi geçerli mi?
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {

            Log.e(
                "MultiHopBLE",
                "Cannot connect: Invalid BLE address: $address"
            )

            return
        }

        // Bluetooth adresinden BluetoothDevice nesnesini al.
        val device = bluetoothAdapter.getRemoteDevice(address)

        Log.d(
            "MultiHopBLE",
            "Connecting to peer address: $address"
        )

        val client = gattClient

        if (client == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot connect: GATT Client not attached"
            )
            return
        }

        Log.d(
            "MultiHopBLE",
            "Transport requesting GATT connection"
        )

        client.connect(device)
    }

    /**
     * Closes all outgoing BLE connections and cancels
     * pending connection attempts.
     */
    override fun disconnectAll() {
        Log.d(
            "MultiHopBLE",
            "Transport disconnect all requested"
        )

        gattClient?.disconnectAll()
    }

    /*
     * Belirtilen BLE adresindeki cihazın
     * GATT Client bağlantısını kapatır.
     *
     * Gerçek kapatma işlemini BleGattClient yapar.
     * Burada yalnızca çağrıyı ilgili sınıfa iletiyoruz.
     */
    override fun disconnect(address: String) {

        // GATT Client oluşturulmuş mu?
        val client = gattClient

        if (client == null) {

            Log.e(
                "MultiHopBLE",
                "Cannot disconnect peer: GATT Client not attached"
            )

            return
        }

        Log.d(
            "MultiHopBLE",
            "Transport disconnect requested for peer: $address"
        )

        // Yalnızca belirtilen cihazın bağlantısını kapat.
        client.disconnect(address)
    }

    /*
     * BLE üzerinden belirli bir cihaza ham veri gönderir.
     *
     * deviceAddress:
     * Mesajın gönderileceği BLE cihazının adresi.
     *
     * data:
     * Gönderilecek ByteArray verisi.
     *
     * Gerçek GATT yazma işlemini BleGattClient yapar.
     */
    override fun sendBytesTo(
        deviceAddress: String,
        data: ByteArray
    ): Boolean {

        val client = gattClient

        if (client == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send to peer: GATT Client not attached"
            )
            return false
        }

        Log.d(
            "MultiHopBLE",
            "Transport sending ${data.size} bytes to $deviceAddress"
        )

        // Veriyi yalnızca bir kez gönder.
        // Kuyruğa kabul edilip edilmediğini döndür.
        return client.sendBytesTo(deviceAddress, data)
    }


    /*
     * Belirtilen cihaz için BLE'nin izin verdiği
     * maksimum GATT Write veri boyutunu döndürür.
     *
     * Bu değer ağ paketinin tamamı için geçerlidir.
     * Packet Format modülü kendi header boyutunu
     * bu değerden çıkarmalıdır.
     *
     * Bağlantı hazır değilse null döndürür.
     */
    override fun getMaxWriteSize(deviceAddress: String): Int? {

        val client = gattClient ?: return null

        return client.getMaxWriteSize(deviceAddress)
    }

    /** Forwards address-specific client connection events. */
    fun attachGattClient(client: BleGattClient) {

        gattClient = client

        /*
         * GATT Client'tan gelen cihaz bazlı bağlantı
         * olayını Transport üzerinden diğer modüllere aktar.
         */
        client.onPeerStateChanged = { address, state ->

            Log.d(
                "MultiHopBLE",
                "Transport peer state: $address -> $state"
            )

            onPeerStateChanged?.invoke(
                address,
                state
            )
        }

    }

    /** Forwards received data together with the sender address. */
    fun attachGattServer(server: BleGattServer) {

        gattServer = server

        /*
         * GATT Server'dan gelen mesajı gönderen
         * cihazın adresiyle birlikte iletiyoruz.
         */
        server.onBytesReceivedFromPeer = { address, data ->

            Log.d(
                "MultiHopBLE",
                "Transport received ${data.size} bytes from peer $address"
            )

            // Veriyi üst katmana gönderen adresiyle aktar.
            onBytesReceivedFromPeer?.invoke(
                address,
                data
            )
        }
    }
}