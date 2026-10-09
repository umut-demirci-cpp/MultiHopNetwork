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

class BleGattClient(
    private val context: Context
) {

    /*
     * GATT Client'ın kurduğu bağlantıyı burada tutuyoruz.
     *
     * Başlangıçta bağlantı olmadığı için null değerindedir.
     */
    private var bluetoothGatt: BluetoothGatt? = null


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

                    /*
                     * Mevcut GATT bağlantısı koptuğunda çalışır.
                     */
                } else if (
                    newState == BluetoothProfile.STATE_DISCONNECTED
                ) {

                    Log.d(
                        "MultiHopBLE",
                        "GATT disconnected"
                    )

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
     * Mevcut GATT bağlantısını sonlandırır.
     *
     * close() Android'in GATT için ayırdığı
     * kaynakların serbest bırakılmasını sağlar.
     */
    fun disconnect() {

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
    }
}