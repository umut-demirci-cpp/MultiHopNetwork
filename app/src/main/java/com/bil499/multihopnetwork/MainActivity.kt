package com.bil499.multihopnetwork

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.bil499.multihopnetwork.ble.AndroidBleTransport
import com.bil499.multihopnetwork.ble.BleGattServer
import com.bil499.multihopnetwork.ble.BleGattClient
import android.util.Log
import com.bil499.multihopnetwork.ble.BleConnectionState

class MainActivity : ComponentActivity() {

    /*
     * Android üzerindeki gerçek BLE işlemlerini gerçekleştiren sınıf.
     *
     * Activity doğrudan Bluetooth API'leriyle uğraşmak yerine
     * advertising ve scanning işlemlerini bu sınıfa gönderir.
     */
    private lateinit var bleTransport: AndroidBleTransport

    /*
    * Bu nesne telefon veya tablet üzerinde GATT Server açmamızı sağlar.
    * Böylece başka bir BLE cihazı bağlandığında
    * servislerimize erişebilir.
    */
    private lateinit var bleGattServer: BleGattServer

    /*
    * BLE üzerinden başka bir cihazın GATT Server'ına
    * bağlanmamızı sağlayan Client nesnesi.
    */
    private lateinit var bleGattClient: BleGattClient


    /*
     * CONNECT butonuyla başlatılan bağlantı taraması
     * devam ediyor mu?
     *
     * BLE tarama callback'i farklı bir thread'den
     * gelebileceği için Volatile kullanıyoruz.
     */
    @Volatile
    private var connectionRequested = false

    /*
     * Bu tarama oturumunda bağlantı isteği
     * gönderdiğimiz cihazların adresleri.
     *
     * Aynı cihaz tekrar tekrar keşfedilse bile
     * yalnızca bir bağlantı isteği gönderilecek.
     */
    private val connectionAttemptedAddresses =
        mutableSetOf<String>()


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

        bleGattServer =
            BleGattServer(this)

        // GATT Client nesnesini oluştur.
        bleGattClient = BleGattClient(this)

        /*
        * AndroidBleTransport ile mevcut GATT Client
        * nesnesini birbirine bağlıyoruz.
        *
        * Böylece ikinci bir GATT Client oluşturmuyoruz.
        */
        bleTransport.attachGattClient(bleGattClient)

        /*
        * Mevcut GATT Server nesnesini
        * AndroidBleTransport katmanına bağlıyoruz.
        */
        bleTransport.attachGattServer(bleGattServer)

        /*
        * BLE bağlantı durumunu test etmek için
        * Transport callback'ini dinliyoruz.
        */
        bleTransport.onConnectionChanged = { connected ->

            if (connected) {
                Log.d(
                    "MultiHopBLE",
                    "MainActivity: BLE device connected"
                )
            } else {
                Log.d(
                    "MultiHopBLE",
                    "MainActivity: BLE device disconnected"
                )
            }
        }

        /*
        * BLE bağlantısının ayrıntılı durumlarını
        * Transport üzerinden takip ediyoruz.
        */
        bleTransport.onStateChanged = { state ->

            Log.d(
                "MultiHopBLE",
                "MainActivity: BLE state = $state"
            )
        }


        /*
         * BLE taramasında uygun bir cihaz bulunduğunda çalışır.
         *
         * Artık ilk cihazdan sonra taramayı durdurmuyoruz.
         * Böylece başka BLE cihazları da bulunabilir.
         */
        bleTransport.onDeviceFound = { device ->

            if (connectionRequested) {

                /*
                 * Bu cihaz için daha önce bağlantı isteği
                 * gönderip göndermediğimizi kontrol et.
                 *
                 * Set'e ekleme başarılıysa bu cihaz
                 * ilk kez görülmüş demektir.
                 */
                val shouldConnect = synchronized(
                    connectionAttemptedAddresses
                ) {
                    connectionAttemptedAddresses.add(device.address)
                }

                if (shouldConnect) {

                    Log.d(
                        "MultiHopBLE",
                        "Connecting to discovered BLE peer: ${device.address}"
                    )

                    /*
                     * Bulunan cihaza bağlantı isteği gönder.
                     *
                     * Tarama devam ettiği için başka cihazlar
                     * bulunduğunda onlar için de connect()
                     * çağrılabilecek.
                     */
                    bleTransport.connect(device)
                }
            }
        }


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
         * Bu buton cihaz üzerinde GATT Server açar.
         *
         * Server açıldığında MultiHop Service ve
         * veri aktarımı için kullanılacak Characteristic oluşturulur.
         */
        val gattServerButton = Button(this).apply {

            text = "START GATT SERVER"

            setOnClickListener {
                bleTransport.startGattServer()
            }
        }

        /*
        * Bu buton çevredeki MultiHop cihazlarını arar.
        * İlk uygun cihaz bulunduğunda GATT bağlantısı başlatır.
        */
        val connectButton = Button(this).apply {

            text = "CONNECT TO BLE DEVICE"


            setOnClickListener {

                /*
                 * Yeni tarama oturumunda cihazları
                 * yeniden değerlendirebilmek için
                 * önceki deneme listesini temizle.
                 */
                synchronized(connectionAttemptedAddresses) {
                    connectionAttemptedAddresses.clear()
                }

                // Birden fazla cihaz için bağlantı isteğine izin ver.
                connectionRequested = true

                Log.d(
                    "MultiHopBLE",
                    "Multi-peer BLE connection scan started"
                )

                // Uygun BLE cihazlarını taramaya başla.
                bleTransport.startScanning()
            }

        }


        /*
         * GATT Write Queue temizleme testi için
         * oluşturduğumuz geçici buton.
         *
         * Amaç:
         * 1. Bağlantının READY olduğunu kontrol etmek.
         * 2. Arka arkaya 50 mesaj göndermeyi denemek.
         * 3. Hemen bağlantıyı kesmek.
         * 4. Kuyrukta kalan mesajların temizlendiğini
         *    Logcat üzerinden doğrulamak.
         */
        val queueTestButton = Button(this).apply {

            text = "TEST WRITE QUEUE"

            setOnClickListener {

                /*
                 * GATT bağlantısı henüz hazır değilse
                 * testi başlatmıyoruz.
                 */
                if (bleGattClient.connectionState != BleConnectionState.READY) {

                    Log.w(
                        "MultiHopBLE",
                        "QUEUE TEST: GATT connection is not READY"
                    )

                    return@setOnClickListener
                }

                Log.d(
                    "MultiHopBLE",
                    "QUEUE TEST START: Sending 50 messages"
                )

                /*
                 * 50 mesajı arka arkaya gönderme
                 * kuyruğuna eklemeyi deniyoruz.
                 *
                 * Her mesaj ByteArray olarak
                 * BLE Transport katmanına iletilir.
                 */
                repeat(50) { index ->

                    val message = "QueueTest-${index + 1}"

                    bleTransport.sendBytes(
                        message.toByteArray(Charsets.UTF_8)
                    )
                }

                /*
                 * Mesajları kuyruğa ekledikten hemen sonra
                 * bağlantıyı kesiyoruz.
                 *
                 * Böylece bağlantıyı elle kesmek için
                 * beklememiz gerekmiyor.
                 */
                Log.d(
                    "MultiHopBLE",
                    "QUEUE TEST: Disconnecting immediately"
                )

                bleTransport.disconnect()

                Log.d(
                    "MultiHopBLE",
                    "QUEUE TEST: Disconnect requested"
                )
            }
        }

        /*
         * Aktif scanning ve advertising işlemlerinin
         * ikisini de durdurur.
         */
        val stopButton = Button(this).apply {

            text = "STOP BLE"

            setOnClickListener {
                // Tarama ve yayın işlemlerini durdur.
                bleTransport.stopScanning()
                bleTransport.stopAdvertising()

                // GATT bağlantısını ve Server'ı kapat.
                bleTransport.disconnect()
                bleTransport.stopGattServer()

                // Yeni bağlantı denemesine izin ver.
                connectionRequested = false

                synchronized(connectionAttemptedAddresses) {
                    connectionAttemptedAddresses.clear()
                }
            }
        }


        /*
         * Oluşturduğumuz butonları ekrana ekliyoruz.
         */
        layout.addView(advertiseButton)
        layout.addView(scanButton)
        layout.addView(gattServerButton)
        layout.addView(connectButton)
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

        bleTransport.onDeviceFound = null

        bleTransport.stopScanning()
        bleTransport.stopAdvertising()

        bleTransport.disconnect()
        bleTransport.stopGattServer()
    }
}