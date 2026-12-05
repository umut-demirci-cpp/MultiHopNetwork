package com.bil499.multihopnetwork.ble

import android.bluetooth.BluetoothDevice

interface BleTransport {

    /*
     * BLE üzerinden cihazımızın yayın yapmasını başlatır.
     */
    @Deprecated("Use startAdvertising(nodeId)")
    fun startAdvertising()

    /*
    * Cihazın kendi Node ID bilgisini
    * Scan Response içerisinde yayınlar.
    */
    fun startAdvertising(nodeId: Int)

    /*
     * BLE yayınını durdurur.
     */
    fun stopAdvertising()

    /*
     * Çevredeki BLE cihazlarını aramaya başlar.
     */
    fun startScanning()

    /*
     * BLE taramasını durdurur.
     */
    fun stopScanning()

    /**
     * Starts the GATT Server asynchronously.
     *
     * onResult(true): GATT Service is ready.
     * onResult(false): GATT Server startup failed.
     *
     * Stopping the server cancels a pending startup.
     */
    fun startGattServer(onResult: (Boolean) -> Unit = {})

    /*
     * GATT Server'ı kapatır.
     */
    fun stopGattServer()

    /*
     * Yakındaki BLE cihazı keşfedildiğinde
     * cihaz bilgisini ve RSSI değerini bildirir.
     *
     * BluetoothDevice:
     * Keşfedilen cihaz.
     *
     * Int:
     * RSSI değeri (dBm).
     *
     * Neighbor Discovery modülü bu callback'i
     * komşu tablosunu güncellemek için kullanabilir.
     */
    @Deprecated("Use onPeerDiscovered")
    var onDeviceFoundWithRssi:
            ((BluetoothDevice, Int) -> Unit)?


    /*
     * BLE taramasında Node ID'si okunabilen
     * cihazları Neighbor Discovery'ye bildirir.
     *
     * address: Cihazın BLE adresi
     * rssi: Sinyal gücü (dBm)
     * nodeId: Cihazın ağ üzerindeki kimliği
     *
     * Node ID, Scan Response içinden okunur.
     */
    var onPeerDiscovered:
            ((address: String, rssi: Int, nodeId: Int) -> Unit)?

    /*
    * Keşfedilen BLE cihazına GATT bağlantısı başlatır.
    *
    * Bağlantı asenkron gerçekleşir.
    * Bu fonksiyonun çağrılması bağlantının
    * hemen kurulduğu anlamına gelmez.
    */
    @Deprecated("Use connect(address)")
    fun connect(device: BluetoothDevice)

    /*
     * BLE adresini kullanarak bağlantı başlatır.
     *
     * Neighbor Discovery sadece adresi bilir.
     * BluetoothDevice nesnesiyle BLE katmanı ilgilenir.
     */
    fun connect(address: String)

    /**
     * Cancels pending connection attempts and closes
     * all active GATT client connections.
     */
    fun disconnectAll()

    /*
     * Yalnızca belirtilen BLE cihazının
     * GATT Client bağlantısını kapatır.
     *
     * Diğer cihazların bağlantıları korunur.
     */
    fun disconnect(address: String)

    /*
     * Karşı cihaza ham byte verisi gönderir.
     *
     * Paketlerin oluşturulması ve yorumlanması
     * BLE katmanının sorumluluğunda değildir.
     */
    @Deprecated("Use sendBytesTo(address, data)")
    fun sendBytes(data: ByteArray)

    /*
     * Belirtilen BLE cihazına ham veri gönderir.
     *
     * true:
     * Veri cihazın FIFO kuyruğuna kabul edildi.
     *
     * false:
     * Veri kuyruğa kabul edilmedi.
     *
     * true, karşı cihazın veriyi teslim aldığı anlamına gelmez.
     */
    fun sendBytesTo(
        deviceAddress: String,
        data: ByteArray
    ): Boolean

    /*
     * Belirli bir BLE cihazına tek GATT Write
     * işleminde gönderilebilecek maksimum byte
     * sayısını döndürür.
     *
     * Örnek:
     * MTU = 517 -> 514 byte
     * MTU = 247 -> 244 byte
     * MTU = 23  -> 20 byte
     *
     * Cihaz READY değilse null döndürür.
     */
    fun getMaxWriteSize(deviceAddress: String): Int?

    /*
     * BLE üzerinden veri alındığında çağrılır.
     *
     * Diğer modüller bu callback üzerinden
     * gelen verilere erişebilir.
     */
    @Deprecated("Use onBytesReceivedFromPeer")
    var onBytesReceived: ((ByteArray) -> Unit)?

    /*
     * BLE üzerinden gelen ham veriyi,
     * gönderen cihazın adresiyle birlikte bildirir.
     *
     * String: Gönderen cihazın BLE adresi.
     * ByteArray: Gelen ham veri.
     *
     * Neighbor Discovery ve Forwarding modülleri
     * hangi komşudan veri geldiğini öğrenebilir.
     */
    var onBytesReceivedFromPeer:
            ((String, ByteArray) -> Unit)?


    /*
    * GATT bağlantı durumunu diğer modüllere bildirir.
    *
    * true  = bağlantı kuruldu
    * false = bağlantı kesildi veya hata oluştu
    */
    @Deprecated("Use onPeerStateChanged")
    var onConnectionChanged: ((Boolean) -> Unit)?

    /*
     * Belirli bir BLE cihazının bağlantı durumunu bildirir.
     *
     * String:
     * Cihazın Bluetooth adresi.
     *
     * BleConnectionState:
     * CONNECTED, READY veya DISCONNECTED.
     *
     * Neighbor Discovery modülü bu callback'i
     * komşuların bağlantı durumunu takip etmek için kullanır.
     */
    var onPeerStateChanged:
            ((String, BleConnectionState) -> Unit)?


    /*
    * BLE bağlantısının ayrıntılı durumunu
    * diğer modüllere bildirir.
    *
    * DISCONNECTED
    * CONNECTING
    * CONNECTED
    * READY
    */
    @Deprecated("Use onPeerStateChanged")
    var onStateChanged: ((BleConnectionState) -> Unit)?
}