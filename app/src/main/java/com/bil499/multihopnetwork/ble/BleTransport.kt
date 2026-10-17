package com.bil499.multihopnetwork.ble

import android.bluetooth.BluetoothDevice

interface BleTransport {

    /*
     * BLE üzerinden cihazımızın yayın yapmasını başlatır.
     */
    fun startAdvertising()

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

    /*
    * Gelen BLE bağlantılarını kabul edebilmek için
    * GATT Server'ı başlatır.
    */
    fun startGattServer()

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
    var onDeviceFoundWithRssi:
            ((BluetoothDevice, Int) -> Unit)?

    /*
    * Keşfedilen BLE cihazına GATT bağlantısı başlatır.
    *
    * Bağlantı asenkron gerçekleşir.
    * Bu fonksiyonun çağrılması bağlantının
    * hemen kurulduğu anlamına gelmez.
    */
    fun connect(device: BluetoothDevice)

    /*
     * Mevcut GATT Client bağlantısını kapatır.
     */
    fun disconnect()

    /*
     * Karşı cihaza ham byte verisi gönderir.
     *
     * Paketlerin oluşturulması ve yorumlanması
     * BLE katmanının sorumluluğunda değildir.
     */
    fun sendBytes(data: ByteArray)

    /*
     * Ham ByteArray verisini belirli bir BLE cihazına gönderir.
     *
     * deviceAddress:
     * Hedef cihazın Bluetooth adresi.
     *
     * data:
     * Gönderilecek ham ağ paketi.
     *
     * Çoklu bağlantıda mesajın hangi cihaza
     * gönderileceğini belirlemek için kullanılır.
     */
    fun sendBytesTo(
        deviceAddress: String,
        data: ByteArray
    )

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
    var onStateChanged: ((BleConnectionState) -> Unit)?
}