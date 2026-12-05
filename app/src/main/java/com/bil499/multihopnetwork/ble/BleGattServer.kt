package com.bil499.multihopnetwork.ble

import android.Manifest
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.ActivityCompat
import java.util.UUID
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt

class BleGattServer(
    private val context: Context
) {
    /*
    * BLE üzerinden yeni bir veri geldiğinde çalışacak callback.
    *
    * Gelen veriyi ByteArray olarak diğer modüllere iletir.
    * BLE katmanı paketin içeriğini yorumlamaz.
    */
    var onBytesReceived: ((ByteArray) -> Unit)? = null

    /*
     * Gelen BLE verisini, gönderen cihazın
     * Bluetooth adresiyle birlikte bildirir.
     *
     * String:
     * Mesajı gönderen cihazın BLE adresi.
     *
     * ByteArray:
     * Gelen ham veri.
     *
     * Eski onBytesReceived callback'ini koruyoruz.
     * Böylece diğer modüllerin mevcut kodları bozulmaz.
     */
    var onBytesReceivedFromPeer:
            ((String, ByteArray) -> Unit)? = null

    /*
     * Android'in Bluetooth servisine erişmek için BluetoothManager kullanılır.
     * Bu manager üzerinden GATT Server açacağız.
     */
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager


    /*
     * Advertising ve scanning sırasında kullandığımız Service UUID ile
     * aynı UUID'yi burada da kullanıyoruz.
     *
     * Böylece keşfedilen BLE servisi ile GATT içerisindeki servis
     * aynı projeye ait olur.
     */
    private val SERVICE_UUID =
        UUID.fromString("12345678-1234-1234-1234-123456789abc")


    /*
     * Service içerisinde veri taşımak için ayrı bir Characteristic UUID.
     *
     * Service'i bir klasör gibi düşünürsek Characteristic,
     * o klasör içerisindeki veri alanı gibi düşünülebilir.
     */
    private val CHARACTERISTIC_UUID =
        UUID.fromString("87654321-4321-4321-4321-cba987654321")


    /*
     * Açılan GATT Server'ın referansını burada tutacağız.
     *
     * Server açılmadan önce null'dır.
     */
    private var gattServer: BluetoothGattServer? = null


    /*
     * GATT Server üzerinde gerçekleşen olayları takip eder.
     *
     * Bir servis eklendiğinde Android bize onServiceAdded()
     * fonksiyonu üzerinden işlemin sonucunu bildirir.
     */
    private val gattServerCallback =
        object : BluetoothGattServerCallback() {

            override fun onServiceAdded(
                status: Int,
                service: BluetoothGattService
            ) {
                super.onServiceAdded(status, service)

                /*
                 * GATT_SUCCESS, servisin başarıyla
                 * GATT Server'a eklendiğini gösterir.
                 */
                if (status == android.bluetooth.BluetoothGatt.GATT_SUCCESS) {

                    Log.d(
                        "MultiHopBLE",
                        "GATT Service added successfully: ${service.uuid}"
                    )

                } else {

                    Log.e(
                        "MultiHopBLE",
                        "GATT Service adding failed: $status"
                    )
                }
            }

            /*
            * Başka bir BLE cihazı characteristic'e veri yazmak
            * istediğinde Android bu fonksiyonu çağırır.
            *
            * Örneğin tablet "Hello" mesajını gönderdiğinde
            * bu fonksiyon telefon üzerinde çalışacaktır.
            */
            override fun onCharacteristicWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                characteristic: BluetoothGattCharacteristic,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray
            ) {
                super.onCharacteristicWriteRequest(
                    device,
                    requestId,
                    characteristic,
                    preparedWrite,
                    responseNeeded,
                    offset,
                    value
                )

                /*
                 * Şimdilik yalnızca bizim MultiHop characteristic'imize
                 * yapılan normal yazma isteklerini kabul ediyoruz.
                 */
                val validRequest =
                    characteristic.uuid == CHARACTERISTIC_UUID &&
                            !preparedWrite &&
                            offset == 0

                val status = if (validRequest) {
                    BluetoothGatt.GATT_SUCCESS
                } else {
                    BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                }

                if (validRequest) {

                    /*
                     * Gelen ham byte verisini kopyalıyoruz.
                     * Böylece BLE callback'inden bağımsız olarak
                     * diğer modüller bu veriyi kullanabilir.
                     */
                    val receivedData = value.copyOf()

                    Log.d(
                        "MultiHopBLE",
                        "GATT bytes received: ${receivedData.size} bytes"
                    )

                    /*
                     * Eski Hello testini takip edebilmek için
                     * mesajı metin olarak da logluyoruz.
                     *
                     * Gerçek paketlerde bu metin gösterimi
                     * kullanılmayacak.
                     */
                    val message = receivedData.toString(Charsets.UTF_8)

                    Log.d(
                        "MultiHopBLE",
                        "GATT message received: $message"
                    )

                    /*
                     * Gelen byte verisini BLE dışındaki
                     * modüllere bildiriyoruz.
                     */
                    onBytesReceived?.invoke(receivedData)


                    // Gelen veriyi gönderen cihazın adresiyle birlikte bildir.
                    onBytesReceivedFromPeer?.invoke(
                        device.address,
                        receivedData
                    )


                } else {

                    Log.e(
                        "MultiHopBLE",
                        "Unsupported GATT write request"
                    )
                }

                /*
                 * Client cevap bekliyorsa yazma işleminin
                 * sonucunu kendisine bildiriyoruz.
                 */
                if (responseNeeded) {

                    if (ActivityCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {

                        gattServer?.sendResponse(
                            device,
                            requestId,
                            status,
                            0,
                            null
                        )
                    } else {
                        Log.e(
                            "MultiHopBLE",
                            "Cannot send GATT response: permission missing"
                        )
                    }
                }
            }
        }


    /*
     * Bu cihaz üzerinde GATT Server'ı başlatır.
     *
     * Server içerisinde:
     *
     * MultiHop Service
     *      |
     *      └── Data Characteristic
     *
     * yapısını oluşturuyoruz.
     */
    fun startServer() {

        /*
         * Android 12 ve üzerindeki cihazlarda GATT işlemleri için
         * BLUETOOTH_CONNECT izni gerekir.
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
         * GATT Server yeniden başlatılmadan önce
         * eski bir Server nesnesi kalıp kalmadığını
         * kontrol ediyoruz.
         *
         * Bluetooth kapatılıp açıldığında eski
         * GATT Server referansı geçersiz hale
         * gelmiş olabilir.
         *
         * Yeni Server oluşturmadan önce eski
         * nesnenin kaynaklarını serbest bırakıyoruz.
         */
        if (gattServer != null) {

            Log.d(
                "MultiHopBLE",
                "Closing previous GATT Server before restart"
            )

            try {
                gattServer?.close()
            } catch (e: Exception) {
                Log.w(
                    "MultiHopBLE",
                    "Previous GATT Server close failed",
                    e
                )
            } finally {
                gattServer = null
            }
        }


        /*
         * Android üzerinde GATT Server açılır.
         *
         * Server üzerinde gerçekleşen olaylar
         * gattServerCallback'e gönderilir.
         */
        gattServer =
            bluetoothManager.openGattServer(
                context,
                gattServerCallback
            )

        if (gattServer == null) {
            Log.e(
                "MultiHopBLE",
                "GATT Server could not be opened"
            )
            return
        }


        /*
         * Projemize ait primary GATT Service oluşturulur.
         */
        val service =
            BluetoothGattService(
                SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY
            )


        /*
         * Veri göndermek/almak için kullanılacak Characteristic.
         *
         * PROPERTY_WRITE:
         * Client bu alana veri yazabilir.
         *
         * PROPERTY_READ:
         * Client bu alandaki veriyi okuyabilir.
         *
         * PERMISSION_WRITE / READ:
         * Characteristic üzerinde bu işlemlere izin verir.
         */
        val characteristic =
            BluetoothGattCharacteristic(
                CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                        BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_WRITE or
                        BluetoothGattCharacteristic.PERMISSION_READ
            )


        /*
         * Characteristic'i Service'e ekliyoruz.
         */
        service.addCharacteristic(characteristic)


        /*
         * Hazırladığımız Service'i GATT Server'a ekliyoruz.
         */
        val serviceAdded =
            gattServer?.addService(service) ?: false

        if (serviceAdded) {
            Log.d(
                "MultiHopBLE",
                "GATT Service adding started"
            )
        } else {
            Log.e(
                "MultiHopBLE",
                "GATT Service could not be added"
            )
        }
    }


    /*
     * GATT Server'ı kapatır ve kullanılan kaynakları serbest bırakır.
     */
    fun stopServer() {

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        gattServer?.close()
        gattServer = null

        Log.d(
            "MultiHopBLE",
            "GATT Server stopped"
        )
    }
}