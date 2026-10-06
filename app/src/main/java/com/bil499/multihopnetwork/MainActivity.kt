package com.bil499.multihopnetwork

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.bil499.multihopnetwork.ble.AndroidBleTransport

class MainActivity : ComponentActivity() {

    /*
     * Android üzerindeki gerçek BLE işlemlerini gerçekleştiren sınıf.
     *
     * Activity doğrudan Bluetooth API'leriyle uğraşmak yerine
     * advertising ve scanning işlemlerini bu sınıfa gönderir.
     */
    private lateinit var bleTransport: AndroidBleTransport


    /*
     * Android'in çalışma zamanında istediği Bluetooth izinlerinin
     * sonucunu burada alıyoruz.
     *
     * Kullanıcı gerekli izinlerden herhangi birini reddederse
     * BLE işlemleri düzgün çalışmayabilir.
     */
    private val bluetoothPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->

            val allGranted =
                permissions.values.all { it }

            if (!allGranted) {
                println("BLE permissions denied")
            }
        }


    /*
     * Activity ilk oluşturulduğunda çalışan fonksiyon.
     *
     * Burada:
     * 1. BLE sınıfı oluşturulur.
     * 2. Gerekli izinler istenir.
     * 3. Test için üç buton oluşturulur.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        /*
         * AndroidBleTransport nesnesini oluşturuyoruz.
         * Bundan sonra BLE işlemlerini bu nesne üzerinden yapacağız.
         */
        bleTransport =
            AndroidBleTransport(this)

        /*
         * BLE işlemleri için gereken Android izinlerini kullanıcıdan iste.
         */
        requestBluetoothPermissions()


        /*
         * Şimdilik basit bir test arayüzü kullanıyoruz.
         *
         * Projenin bu aşamasında amacımız güzel bir kullanıcı
         * arayüzü yapmak değil, BLE fonksiyonlarını gerçek
         * cihazlarda kolayca test edebilmek.
         */
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 100, 50, 50)
        }


        /*
         * Bu butona basıldığında cihaz BLE advertisement
         * yayınlamaya başlar.
         *
         * Diğer cihazlar scanning yaparak bu cihazı keşfedebilir.
         */
        val advertiseButton = Button(this).apply {

            text = "START ADVERTISING"

            setOnClickListener {
                bleTransport.startAdvertising()
            }
        }


        /*
         * Bu butona basıldığında cihaz çevrede
         * bizim Service UUID'mizi yayınlayan BLE cihazlarını arar.
         */
        val scanButton = Button(this).apply {

            text = "START SCANNING"

            setOnClickListener {
                bleTransport.startScanning()
            }
        }


        /*
         * Aktif scanning ve advertising işlemlerinin
         * ikisini de durdurur.
         */
        val stopButton = Button(this).apply {

            text = "STOP BLE"

            setOnClickListener {
                bleTransport.stopScanning()
                bleTransport.stopAdvertising()
            }
        }


        /*
         * Oluşturduğumuz butonları ekrana ekliyoruz.
         */
        layout.addView(advertiseButton)
        layout.addView(scanButton)
        layout.addView(stopButton)

        setContentView(layout)
    }


    /*
     * Android sürümüne göre gerekli Bluetooth izinlerini ister.
     *
     * Android 12 (API 31) ve üzerinde:
     * - BLUETOOTH_SCAN
     * - BLUETOOTH_ADVERTISE
     * - BLUETOOTH_CONNECT
     *
     * Eski Android sürümlerinde BLE scanning için
     * konum izni kullanılır.
     */
    private fun requestBluetoothPermissions() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            bluetoothPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            )

        } else {

            bluetoothPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            )
        }
    }


    /*
     * Activity kapatılırken açık kalan BLE işlemlerini durduruyoruz.
     *
     * Böylece uygulama kapandıktan sonra gereksiz yere
     * scanning veya advertising devam etmez.
     */
    override fun onDestroy() {
        super.onDestroy()

        bleTransport.stopScanning()
        bleTransport.stopAdvertising()
    }
}