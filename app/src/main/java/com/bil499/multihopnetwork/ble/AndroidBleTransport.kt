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
import java.util.UUID
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothAdapter

class AndroidBleTransport(
    private val context: Context
) : BleTransport {

    /*
    * GATT Client nesnesi dışarıdan bağlanacak.
    *
    * MainActivity'de zaten oluşturduğumuz
    * BleGattClient nesnesini tekrar oluşturmayacağız.
    */
    var gattClient: BleGattClient? = null

    /*
    * GATT Server nesnesi dışarıdan bağlanır.
    *
    * MainActivity'de oluşturulan mevcut nesneyi
    * kullanacağız. İkinci bir server oluşturmayacağız.
    */
    var gattServer: BleGattServer? = null

    /*
     * Android'in Bluetooth servisine erişmek için BluetoothManager kullanılır.
     * BluetoothAdapter ise cihazın Bluetooth donanımı üzerinden
     * BLE advertising ve scanning işlemlerini yapmamızı sağlar.
     */
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val bluetoothAdapter =
        bluetoothManager.adapter

    /*
     * Projemize ait sabit BLE Service UUID.
     *
     * Advertising yapan cihaz bu UUID'yi yayınlar.
     * Scanning yapan cihaz da sadece bu UUID'yi arar.
     *
     * Böylece çevredeki bütün Bluetooth cihazları yerine
     * bizim uygulamamızı çalıştıran cihazları bulabiliriz.
     */
    private val SERVICE_UUID =
        UUID.fromString("12345678-1234-1234-1234-123456789abc")

    /*
     * Advertising sırasında yayınlanacak Node ID bilgisini
     * taşıyan Scan Response verisi.
     *
     * Eski startAdvertising() çağrısı yapılırsa null kalır.
     */
        private var pendingScanResponse: AdvertiseData? = null

    /*
    * Scanning sırasında bir BLE cihazı bulunduğunda
    * bu callback aracılığıyla diğer sınıflara haber vereceğiz.
    *
    * Şimdilik null çünkü henüz callback'i kullanan
    * bir sınıf tanımlanmadı.
    */
    @Deprecated("Use onPeerDiscovered")
    var onDeviceFound: ((BluetoothDevice) -> Unit)? = null

    /*
     * BLE taramasında bulunan cihazın hem kendisini
     * hem de RSSI (sinyal gücü) değerini bildirir.
     *
     * BluetoothDevice:
     * Bulunan BLE cihazı.
     *
     * Int:
     * RSSI değeri (dBm).
     *
     * Eski onDeviceFound callback'ini koruyoruz.
     * Böylece mevcut bağlantı kodumuz bozulmaz.
     */
    @Deprecated("Use onPeerDiscovered")
    override var onDeviceFoundWithRssi:
            ((BluetoothDevice, Int) -> Unit)? = null

    /*
     * Komşu keşfi için üç temel bilgiyi bildirir:
     *
     * address -> Cihazın BLE adresi
     * rssi    -> Sinyal gücü (dBm)
     * nodeId  -> Cihazın 4 byte'lık ağ kimliği
     *
     * Bu callback ileride Neighbor Discovery
     * modülünün kullanacağı giriş noktasıdır.
     */
    @Volatile
    override var onPeerDiscovered:
            ((String, Int, Int) -> Unit)? = null

    /*
     * BLE advertising işleminin sonucunu takip eden callback.
     *
     * Advertising başarılı başlarsa onStartSuccess,
     * hata oluşursa onStartFailure çağrılır.
     */

    /*
    * BLE üzerinden gelen ham veriyi diğer modüllere
    * iletmek için kullanılacak callback.
    */
    @Deprecated("Use onBytesReceivedFromPeer")
    override var onBytesReceived: ((ByteArray) -> Unit)? = null

    /*
     * Gönderen cihazın adresini ve gelen ham
     * ByteArray verisini üst katmana aktarır.
     *
     * Eski onBytesReceived callback'i korunur.
     */
    @Volatile
    override var onBytesReceivedFromPeer:
            ((String, ByteArray) -> Unit)? = null

    /*
    * GATT bağlantı durumunu dışarı bildiren callback.
    */
    @Deprecated("Use onPeerStateChanged")
    override var onConnectionChanged: ((Boolean) -> Unit)? = null

    /*
     * Her BLE cihazının bağlantı durumu değiştiğinde
     * adresiyle birlikte üst katmana haber verir.
     *
     * Eski onConnectionChanged callback'i korunur.
     */
    override var onPeerStateChanged:
            ((String, BleConnectionState) -> Unit)? = null


    /*
    * Ayrıntılı BLE bağlantı durumunu
    * diğer modüllere aktaracak callback.
    */
    @Deprecated("Use onPeerStateChanged")
    override var onStateChanged: ((BleConnectionState) -> Unit)? = null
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
            * Bulduğumuz BluetoothDevice nesnesini
            * callback üzerinden diğer sınıflara iletiyoruz.
            *
            * Böylece GATT Client bu cihaza bağlanabilecek.
            */
            onDeviceFound?.invoke(result.device)

            // Komşu keşfi için cihazı RSSI değeriyle birlikte bildir.
            onDeviceFoundWithRssi?.invoke(
                result.device,
                result.rssi
            )

            /*
             * Scan Response içerisinde yayınlanan
             * Service Data alanından Node ID'yi oku.
             */
            val nodeIdBytes = result.scanRecord
                ?.getServiceData(ParcelUuid(SERVICE_UUID))

            // Node ID tam olarak 4 byte olmalıdır.
            // Veri eksikse veya hatalıysa yeni callback'i çağırma.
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
                // yeni komşu keşfi callback'ini çalıştırma.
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

        // Hazırladığımız Node ID bilgisini sakla.
        pendingScanResponse = scanResponse

        // Mevcut Advertising mekanizmasını kullan.
        startAdvertising()
    }

    /*
     * Bu cihazın BLE advertisement yayınlamasını başlatır.
     *
     * Diğer cihazlar scanning yaptığında bu yayındaki
     * SERVICE_UUID üzerinden cihazımızı keşfedebilir.
     */
    @Deprecated("Use startAdvertising(nodeId)")
    override fun startAdvertising() {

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

        /*
         * Node ID varsa dört parametreli Advertising kullan.
         * Node ID yoksa eski Advertising davranışını koru.
         */
        val scanResponse = pendingScanResponse

        if (scanResponse != null) {

            // Service UUID normal Advertising paketinde kalır.
            // Node ID ise Scan Response üzerinden yayınlanır.
            advertiser.startAdvertising(
                settings,
                data,
                scanResponse,
                advertiseCallback
            )

        } else {

            // Eski startAdvertising() çağrıları bozulmaz.
            advertiser.startAdvertising(
                settings,
                data,
                advertiseCallback
            )
        }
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

        // Eski Node ID verisinin sonraki yayında kalmasını önle.
        pendingScanResponse = null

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

    /*
    * BLE Transport üzerinden GATT bağlantısı başlatır.
    *
    * Gerçek bağlantı işlemini mevcut
    * BleGattClient nesnesine devreder.
    */
    @Deprecated("Use connect(address)")
    override fun connect(device: BluetoothDevice) {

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

    /*
     * BLE adresi üzerinden bir cihaza bağlanır.
     *
     * Üst katman yalnızca String adres gönderir.
     * BluetoothDevice nesnesini burada oluştururuz.
     *
     * Gerçek bağlantı işlemini mevcut connect(device)
     * fonksiyonuna bırakıyoruz.
     */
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

        // Mevcut bağlantı mekanizmamızı kullan.
        connect(device)
    }

    /*
     * BLE Transport üzerinden mevcut
     * GATT Client bağlantısını kapatır.
     */
    @Deprecated("Use disconnect(address)")
    override fun disconnect() {

        Log.d(
            "MultiHopBLE",
            "Transport disconnect requested"
        )

        gattClient?.disconnect()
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
     * Gelen ham byte verisini GATT Client üzerinden gönderir.
     *
     * BLE Transport katmanı paketin içeriğini yorumlamaz.
     */
    @Deprecated("Use sendBytesTo(address, data)")
    override fun sendBytes(data: ByteArray) {

        val client = gattClient

        if (client == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: GATT Client not attached"
            )
            return
        }

        Log.d(
            "MultiHopBLE",
            "Transport forwarding ${data.size} bytes to GATT Client"
        )

        client.sendBytes(data)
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

    /*
    * GATT Client ile Transport katmanını bağlar.
    *
    * Client bağlantı durumu değiştiğinde
    * Transport üzerinden diğer modüllere haber verir.
    */
    fun attachGattClient(client: BleGattClient) {

        gattClient = client

        client.onConnectionChanged = { connected ->

            Log.d(
                "MultiHopBLE",
                "Transport connection changed: $connected"
            )

            onConnectionChanged?.invoke(connected)
        }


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

        /*
        * GATT Client'ın ayrıntılı bağlantı durumunu
        * Transport katmanına aktarıyoruz.
        */
        client.onStateChanged = { state ->

            Log.d(
                "MultiHopBLE",
                "Transport state changed: $state"
            )

            onStateChanged?.invoke(state)
        }
    }

    /*
    * GATT Server ile Transport katmanını birbirine bağlar.
    *
    * Server'a gelen ham veriler doğrudan
    * BleTransport.onBytesReceived üzerinden iletilir.
    */
    fun attachGattServer(server: BleGattServer) {

        gattServer = server

        server.onBytesReceived = { data ->

            Log.d(
                "MultiHopBLE",
                "Transport received ${data.size} bytes from GATT Server"
            )

            onBytesReceived?.invoke(data)
        }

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