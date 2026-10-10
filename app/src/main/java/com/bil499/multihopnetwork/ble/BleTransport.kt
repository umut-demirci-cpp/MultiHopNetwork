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
     * BLE üzerinden veri alındığında çağrılır.
     *
     * Diğer modüller bu callback üzerinden
     * gelen verilere erişebilir.
     */
    var onBytesReceived: ((ByteArray) -> Unit)?

    /*
    * GATT bağlantı durumunu diğer modüllere bildirir.
    *
    * true  = bağlantı kuruldu
    * false = bağlantı kesildi veya hata oluştu
    */
    var onConnectionChanged: ((Boolean) -> Unit)?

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