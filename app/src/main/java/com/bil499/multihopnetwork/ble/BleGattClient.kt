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
import java.util.UUID
import android.bluetooth.BluetoothGattCharacteristic

class BleGattClient(
    private val context: Context
) {

    /*
    * GATT bağlantı durumu değiştiğinde çalışacak callback.
    *
    * true  = bağlantı kuruldu
    * false = bağlantı kesildi veya kurulamadı
    */
    var onConnectionChanged: ((Boolean) -> Unit)? = null

    /*
    * BLE bağlantısının ayrıntılı durumunu
    * diğer modüllere bildirmek için kullanılır.
    */
    var onStateChanged: ((BleConnectionState) -> Unit)? = null

    /*
     * Bağlantının mevcut durumunu saklar.
     */
    var connectionState = BleConnectionState.DISCONNECTED
        private set

    /*
     * Durumu günceller ve değişiklik olduğunda
     * dinleyicilere haber verir.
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

        onStateChanged?.invoke(newState)
    }

    /*
     * GATT Client'ın kurduğu bağlantıyı burada tutuyoruz.
     *
     * Başlangıçta bağlantı olmadığı için null değerindedir.
     */
    private var bluetoothGatt: BluetoothGatt? = null

    /*
    * Başlangıç ATT MTU değeri 23 byte'tır.
    *
    * Normal GATT Write işleminde 3 byte
    * ATT başlığı için ayrılır.
    */
    private var currentMtu = 23

    /*
     * Tek bir normal GATT Write işleminde
     * taşıyabileceğimiz en büyük veri miktarı.
     */
    private val maxWriteSize: Int
        get() = currentMtu - 3

    /*
    * Telefonun GATT Server üzerinde sunduğu
    * MultiHop servisinin benzersiz kimliği.
    */
    private val SERVICE_UUID =
        UUID.fromString("12345678-1234-1234-1234-123456789abc")

    /*
     * İleride mesaj gönderip almak için
     * kullanacağımız characteristic'in kimliği.
     */
    private val CHARACTERISTIC_UUID =
        UUID.fromString("87654321-4321-4321-4321-cba987654321")


    /*
     * GATT bağlantısında gerçekleşen olayları takip eder.
     *
     * Örneğin:
     * - Bağlantı başarılı oldu mu?
     * - Bağlantı koptu mu?
     * - Bağlantı sırasında hata oluştu mu?
     */
    private val gattCallback =
        object : BluetoothGattCallback() {

            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int
            ) {
                super.onConnectionStateChange(
                    gatt,
                    status,
                    newState
                )

                /*
                 * status, bağlantı işleminin sonucunu belirtir.
                 * GATT_SUCCESS değilse bir hata oluşmuştur.
                 */
                if (status != BluetoothGatt.GATT_SUCCESS) {

                    updateState(BleConnectionState.DISCONNECTED)

                    /*
                    * Bağlantı sırasında hata oluştuğunu bildiriyoruz.
                    */
                    onConnectionChanged?.invoke(false)

                    Log.e(
                        "MultiHopBLE",
                        "GATT connection error: $status"
                    )

                    // GATT bağlantısını kapatmadan önce Bluetooth iznini kontrol et.
                    if (ActivityCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        gatt.close()
                    }

                    if (bluetoothGatt === gatt) {
                        bluetoothGatt = null
                    }

                    return
                }

                /*
                 * Cihazla GATT bağlantısı kurulduğunda çalışır.
                 */
                if (newState == BluetoothProfile.STATE_CONNECTED) {

                    Log.d(
                        "MultiHopBLE",
                        "GATT connected successfully"
                    )

                    updateState(BleConnectionState.CONNECTED)

                    /*
                    * GATT bağlantısının kurulduğunu bildiriyoruz.
                    */
                    onConnectionChanged?.invoke(true)

                    /*
                     * Telefonla bağlantı kuruldu.
                     * Şimdi telefonun sunduğu GATT servislerini arıyoruz.
                     */

                    if (ActivityCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {

                        val discoveryStarted = gatt.discoverServices()

                        if (discoveryStarted) {
                            Log.d(
                                "MultiHopBLE",
                                "GATT service discovery started"
                            )
                        } else {
                            Log.e(
                                "MultiHopBLE",
                                "GATT service discovery could not start"
                            )
                        }
                    }
                } else if (
                    newState == BluetoothProfile.STATE_DISCONNECTED
                ) {

                    Log.d(
                        "MultiHopBLE",
                        "GATT disconnected"
                    )

                    updateState(BleConnectionState.DISCONNECTED)

                    /*
                    * GATT bağlantısının kesildiğini bildiriyoruz.
                    */
                    onConnectionChanged?.invoke(false)

                    // Bağlantı koptuğunda GATT kaynaklarını güvenli şekilde kapat.
                    if (ActivityCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        gatt.close()
                    }

                    if (bluetoothGatt === gatt) {
                        bluetoothGatt = null
                    }
                }
            }
            /*
            * Servis keşfi tamamlandığında Android tarafından çağrılır.
            *
            * Önce MultiHop servisini, ardından mesajlaşma için
            * kullanacağımız characteristic'i kontrol eder.
            */
            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int
            ) {
                super.onServicesDiscovered(gatt, status)

                // Servis keşfinin başarılı olup olmadığını kontrol et.
                if (status != BluetoothGatt.GATT_SUCCESS) {

                    Log.e(
                        "MultiHopBLE",
                        "GATT service discovery failed: $status"
                    )

                    return
                }

                Log.d(
                    "MultiHopBLE",
                    "GATT services discovered successfully"
                )

                // Telefonun MultiHop servisini bulmaya çalış.
                val service = gatt.getService(SERVICE_UUID)

                if (service == null) {

                    Log.e(
                        "MultiHopBLE",
                        "MultiHop service not found"
                    )

                    return
                }

                Log.d(
                    "MultiHopBLE",
                    "MultiHop service found"
                )

                // MultiHop servisinin içindeki characteristic'i bul.
                val characteristic =
                    service.getCharacteristic(CHARACTERISTIC_UUID)

                if (characteristic == null) {

                    Log.e(
                        "MultiHopBLE",
                        "MultiHop characteristic not found"
                    )

                    return
                }

                Log.d(
                    "MultiHopBLE",
                    "MultiHop characteristic found"
                )


                /*
                 * MTU isteği göndermeden önce
                 * Bluetooth bağlantı iznini kontrol ediyoruz.
                 */
                if (
                    ActivityCompat.checkSelfPermission(
                        context,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                ) {

                    /*
                     * 247 byte ATT MTU talep ediyoruz.
                     */
                    val mtuRequested = gatt.requestMtu(247)

                    Log.d(
                        "MultiHopBLE",
                        "GATT MTU request started: $mtuRequested"
                    )

                    if (!mtuRequested) {

                        Log.e(
                            "MultiHopBLE",
                            "MTU request could not start, using default MTU"
                        )

                        currentMtu = 23

                        updateState(BleConnectionState.READY)
                        sendMessage("Hello")
                    }

                } else {

                    Log.e(
                        "MultiHopBLE",
                        "Cannot request MTU: BLUETOOTH_CONNECT permission missing"
                    )

                    currentMtu = 23

                    updateState(BleConnectionState.READY)
                    sendMessage("Hello")
                }
            }


            /*
             * MTU görüşmesi tamamlandığında çalışır.
             */
            override fun onMtuChanged(
                gatt: BluetoothGatt,
                mtu: Int,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {

                    currentMtu = mtu

                    Log.d(
                        "MultiHopBLE",
                        "GATT MTU updated: $currentMtu"
                    )

                } else {

                    /*
                     * MTU görüşmesi başarısız olursa
                     * varsayılan 23 byte değerini kullanıyoruz.
                     */
                    currentMtu = 23

                    Log.e(
                        "MultiHopBLE",
                        "GATT MTU negotiation failed: $status"
                    )
                }

                Log.d(
                    "MultiHopBLE",
                    "Maximum GATT write payload: $maxWriteSize bytes"
                )

                /*
                 * MTU işlemi tamamlandı.
                 * Artık veri gönderimine geçebiliriz.
                 */
                updateState(BleConnectionState.READY)

                // Önceki Hello testimiz devam ediyor.
                sendMessage("Hello")
            }


            /*
            * Characteristic'e yazma işlemi tamamlandığında
            * Android tarafından çağrılır.
            *
            * Böylece mesajın BLE üzerinden yazılıp
            * yazılmadığını kontrol edebiliriz.
            */
            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                super.onCharacteristicWrite(gatt, characteristic, status)

                if (status == BluetoothGatt.GATT_SUCCESS) {

                    Log.d(
                        "MultiHopBLE",
                        "GATT message written successfully"
                    )

                } else {

                    Log.e(
                        "MultiHopBLE",
                        "GATT message write failed: $status"
                    )
                }
            }
        }


    /*
     * Daha önce scanning ile bulduğumuz BLE cihazına
     * GATT bağlantısı kurmayı dener.
     *
     * BluetoothDevice:
     * Bağlanmak istediğimiz fiziksel Android cihazını temsil eder.
     */
    fun connect(device: BluetoothDevice) {

        /*
         * Android 12 ve üzerindeki cihazlarda GATT bağlantısı
         * için BLUETOOTH_CONNECT izni gerekir.
         */
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {

            Log.e(
                "MultiHopBLE",
                "BLUETOOTH_CONNECT permission missing"
            )

            return
        }

        /*
         * Yeni bağlantı kurmadan önce varsa eski
         * GATT bağlantısını kapatıyoruz.
         */
        disconnect()

        /*
        * GATT bağlantısını başlatmadan önce
        * durumumuzu CONNECTING yapıyoruz.
        */
        updateState(BleConnectionState.CONNECTING)

        /*
         * connectGatt() ile hedef BLE cihazına
         * bağlantı isteği gönderiyoruz.
         *
         * autoConnect = false:
         * Bağlantıyı hemen kurmayı dene.
         *
         * TRANSPORT_LE:
         * Bluetooth Low Energy bağlantısı kullan.
         *
         * Bağlantının sonucu daha sonra
         * onConnectionStateChange() ile bildirilecek.
         */
        bluetoothGatt = device.connectGatt(
            context,
            false,
            gattCallback,
            BluetoothDevice.TRANSPORT_LE
        )

        Log.d(
            "MultiHopBLE",
            "GATT connection requested"
        )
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
    fun sendBytes(data: ByteArray) {

        /*
         * Servis keşfi tamamlanmadan veri göndermiyoruz.
        */
        if (connectionState != BleConnectionState.READY) {

            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: GATT connection is not READY"
            )

            return
        }

        /*
        * Henüz paket parçalama desteğimiz yok.
        * Bu nedenle tek GATT Write kapasitesini
        * aşan verileri göndermiyoruz.
        */
        if (data.size > maxWriteSize) {

            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: ${data.size} bytes exceeds " +
                        "maximum $maxWriteSize bytes"
            )

            return
        }

        // Aktif GATT bağlantısını kontrol et.
        val gatt = bluetoothGatt

        if (gatt == null) {
            Log.e("MultiHopBLE", "Cannot send message: GATT not connected")
            return
        }

        // Bluetooth bağlantı iznini kontrol et.
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e("MultiHopBLE", "BLUETOOTH_CONNECT permission missing")
            return
        }

        // Telefonun MultiHop servisini bul.
        val service = gatt.getService(SERVICE_UUID)

        if (service == null) {
            Log.e("MultiHopBLE", "Cannot send message: service not found")
            return
        }

        // Mesaj yazacağımız characteristic'i bul.
        val characteristic =
            service.getCharacteristic(CHARACTERISTIC_UUID)

        if (characteristic == null) {
            Log.e("MultiHopBLE", "Cannot send message: characteristic not found")
            return
        }

        /*
         * Android 13 ve üzerindeki güncel API ile
         * characteristic'e yazma isteği gönder.
         */
        val result = if (android.os.Build.VERSION.SDK_INT >= 33) {

            gatt.writeCharacteristic(
                characteristic,
                data,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            )

        } else {

            // Android 12 ve altındaki cihazlar için eski yöntem.
            @Suppress("DEPRECATION")
            characteristic.value = data

            characteristic.writeType =
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic).let {
                if (it) {
                    0 // Yazma isteği başarıyla başlatıldı.
                } else {
                    -1 // Yazma isteği başlatılamadı.
                }
            }
        }

        if (result == 0) {
            Log.d(
                "MultiHopBLE",
                "GATT byte write requested: ${data.size} bytes"
            )
        } else {
            Log.e("MultiHopBLE", "GATT message write could not start: $result")
        }
    }

    /*
     * Metin mesajlarını göndermek için yardımcı fonksiyon.
     *
    * Metni UTF-8 formatında byte dizisine dönüştürür
    * ve asıl gönderme işlemini sendBytes() fonksiyonuna bırakır.
    *
    * Böylece eski Hello testimiz çalışmaya devam eder.
    */
    fun sendMessage(message: String) {

        val data = message.toByteArray(Charsets.UTF_8)

        sendBytes(data)
    }

    /*
    * Mevcut GATT bağlantısını kapatır.
    *
    * Önce disconnect() çağırıyoruz.
    * GATT nesnesini hemen close() ile kapatmıyoruz.
    *
    * Böylece Android'in bağlantı kesilme
    * callback'ini göndermesine fırsat tanıyoruz.
    */
    fun disconnect() {

        val gatt = bluetoothGatt ?: return

        if (
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(
                "MultiHopBLE",
                "Cannot disconnect: BLUETOOTH_CONNECT permission missing"
            )
            return
        }

        Log.d(
            "MultiHopBLE",
            "GATT disconnection requested"
        )

        gatt.disconnect()
    }
}