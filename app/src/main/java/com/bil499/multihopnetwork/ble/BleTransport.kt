package com.bil499.multihopnetwork.ble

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
}