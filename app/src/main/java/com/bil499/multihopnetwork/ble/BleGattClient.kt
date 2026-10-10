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
import java.util.ArrayDeque

class BleGattClient(
    private val context: Context
) {

    /*
     * Tek bir BLE cihazına ait GATT bağlantı bilgilerini tutar.
     *
     * Çoklu bağlantı desteğinde her cihaz için
     * ayrı bir PeerConnection nesnesi oluşturacağız.
     */
    private class PeerConnection(

        // Bağlandığımız fiziksel BLE cihazı.
        val device: BluetoothDevice

    ) {

        // Bu cihaza ait GATT bağlantısı.
        var gatt: BluetoothGatt? = null

        // Bu cihazın bağlantı durumu.
        var state = BleConnectionState.DISCONNECTED

        // Bu bağlantıya ait MTU değeri.
        var mtu = 23

        // Yalnızca bu cihaza gönderilecek mesajlar.
        val writeQueue = ArrayDeque<ByteArray>()

        // Bu cihazda yazma işlemi devam ediyor mu?
        var writeInProgress = false

        // Bu cihazın kuyruğunu koruyan kilit.
        val writeLock = Any()
    }


    /*
     * Birden fazla BLE cihazının bağlantı bilgilerini saklar.
     *
     * Key (String):
     * BLE cihazının adresi.
     *
     * Value (PeerConnection):
     * O cihaza ait GATT bağlantısı, MTU,
     * bağlantı durumu ve mesaj kuyruğu.
     *
     * Örneğin:
     * connections["AA:BB:CC:DD:EE:FF"] = peer
     */
    private val connections = mutableMapOf<String, PeerConnection>()

    /*
     * GATT callback'leri farklı thread'lerden gelebilir.
     *
     * connections haritasına aynı anda erişilmesi
     * sorun oluşturabileceği için bu kilidi kullanacağız.
     *
     * İleride haritaya ekleme, silme ve okuma
     * işlemlerini synchronized ile koruyacağız.
     */
    private val connectionsLock = Any()


    /*
     * Bağlantısı kapanan BLE cihazının
     * PeerConnection kaydını haritadan siler.
     *
     * Yalnızca verilen GATT nesnesine ait
     * kaydı kaldırır.
     *
     * Böylece ileride birden fazla cihaz
     * bağlı olduğunda diğer cihazların
     * kayıtları etkilenmez.
     */
    private fun removePeerConnection(gatt: BluetoothGatt) {

        synchronized(connectionsLock) {

            /*
             * Bağlantısı kapanan GATT nesnesinin
             * hangi cihaza ait olduğunu buluyoruz.
             */
            val peerAddress = connections.entries.firstOrNull {
                it.value.gatt === gatt
            }?.key

            if (peerAddress != null) {

                // Yalnızca ilgili cihazın kaydını sil.
                connections.remove(peerAddress)

                Log.d(
                    "MultiHopBLE",
                    "Peer connection removed: $peerAddress"
                )
            }
        }
    }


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
     * BLE üzerinden gönderilmeyi bekleyen
     * mesajları sakladığımız kuyruk.
     *
     * Mesajlar FIFO mantığıyla gönderilecek:
     * First In, First Out.
     *
     * Yani ilk eklenen mesaj ilk gönderilecek.
     */
    private val writeQueue = ArrayDeque<ByteArray>()

    /*
     * Şu anda bir GATT yazma işleminin
     * devam edip etmediğini takip eder.
     *
     * true:
     * Bir mesaj gönderiliyor, sonucunu bekliyoruz.
     *
     * false:
     * Yeni bir mesaj göndermeye başlayabiliriz.
     */
    private var writeInProgress = false

    /*
     * GATT callback'leri farklı thread'lerden
     * çalışabileceği için kuyruk işlemlerini
     * senkronize etmek amacıyla kullanılır.
     */
    private val writeQueueLock = Any()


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
                 * Eski GATT bağlantısından gecikmiş bir
                 * callback gelip gelmediğini kontrol ediyoruz.
                 *
                 * Yeni bağlantı başlamışsa eski bağlantının
                 * callback'i mevcut bağlantının durumunu
                 * veya mesaj kuyruğunu değiştirmemeli.
                 */
                if (gatt !== bluetoothGatt) {

                    Log.w(
                        "MultiHopBLE",
                        "Ignoring stale GATT connection callback"
                    )

                    /*
                     * Eski bağlantının GATT kaynaklarını
                     * serbest bırakıyoruz.
                     */
                    if (ActivityCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        gatt.close()
                    }

                    return
                }


                /*
                 * status, bağlantı işleminin sonucunu belirtir.
                 * GATT_SUCCESS değilse bir hata oluşmuştur.
                 */
                if (status != BluetoothGatt.GATT_SUCCESS) {

                    clearWriteQueue()

                    // Hata veren bağlantının cihaz kaydını kaldır.
                    removePeerConnection(gatt)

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
                     * Bağlantısı kurulan cihazın PeerConnection
                     * kaydını connections haritasında buluyoruz.
                     *
                     * GATT nesnelerini referansları üzerinden
                     * karşılaştırarak doğru cihazı belirliyoruz.
                     */
                    synchronized(connectionsLock) {

                        val peer = connections.values.firstOrNull {
                            it.gatt === gatt
                        }

                        if (peer != null) {

                            /*
                             * Yalnızca bu cihazın bağlantı
                             * durumunu CONNECTED yapıyoruz.
                             */
                            peer.state = BleConnectionState.CONNECTED

                            Log.d(
                                "MultiHopBLE",
                                "Peer state updated: ${peer.device.address} -> CONNECTED"
                            )

                        } else {

                            Log.w(
                                "MultiHopBLE",
                                "Peer connection not found for connected GATT"
                            )
                        }
                    }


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

                    clearWriteQueue()

                    // Bağlantısı kesilen cihazın kaydını kaldır.
                    removePeerConnection(gatt)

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


                /*
                 * Servis keşfi sonucunun mevcut GATT bağlantısına
                 * ait olup olmadığını kontrol ediyoruz.
                 *
                 * Eski bağlantıdan gecikmiş bir callback geldiyse
                 * yeni bağlantının işlemlerini etkilemesine
                 * izin vermiyoruz.
                 */
                if (gatt !== bluetoothGatt) {

                    Log.w(
                        "MultiHopBLE",
                        "Ignoring stale GATT service discovery callback"
                    )

                    return
                }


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

                /*
                 * MTU sonucunun mevcut bağlantıya ait
                 * olduğunu doğruluyoruz.
                 *
                 * Eski bağlantının MTU callback'i,
                 * yeni bağlantının currentMtu değerini
                 * veya READY durumunu değiştirmemeli.
                 */
                if (gatt !== bluetoothGatt) {

                    Log.w(
                        "MultiHopBLE",
                        "Ignoring stale GATT MTU callback"
                    )

                    return
                }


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
                 * MTU görüşmesi tamamlanan cihazın
                 * PeerConnection kaydını buluyoruz.
                 *
                 * Her BLE bağlantısının MTU değeri
                 * birbirinden farklı olabilir.
                 */
                synchronized(connectionsLock) {

                    val peer = connections.values.firstOrNull {
                        it.gatt === gatt
                    }

                    if (peer != null) {

                        /*
                         * Bu cihaz için belirlenen MTU değerini
                         * kendi bağlantı kaydına yazıyoruz.
                         */
                        peer.mtu = currentMtu

                        /*
                         * Servis keşfi ve MTU işlemi tamamlandığı
                         * için bu bağlantıyı READY yapıyoruz.
                         */
                        peer.state = BleConnectionState.READY

                        Log.d(
                            "MultiHopBLE",
                            "Peer READY: ${peer.device.address}, MTU: ${peer.mtu}"
                        )

                    } else {

                        Log.w(
                            "MultiHopBLE",
                            "Peer connection not found for MTU update"
                        )
                    }
                }


                /*
                 * MTU işlemi tamamlandı.
                 *
                 * BLE bağlantısı artık veri göndermeye hazır.
                 * Burada otomatik test mesajı göndermiyoruz.
                 *
                 * Diğer modüller ihtiyaç duyduklarında
                 * sendBytes() üzerinden veri gönderebilecek.
                 */
                updateState(BleConnectionState.READY)

            }



            /*
             * Bir GATT yazma işlemi tamamlandığında çalışır.
             *
             * Önce mevcut işlemin sonucunu kaydeder,
             * ardından kuyruktaki sıradaki mesajı başlatır.
             */
            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                super.onCharacteristicWrite(gatt, characteristic, status)

                // Eski bağlantıdan gelen callback'i dikkate alma.
                if (gatt !== bluetoothGatt) {
                    Log.w("MultiHopBLE", "Ignoring stale GATT write callback")
                    return
                }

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

                /*
                 * Önceki yazma işlemi tamamlandı.
                 * Başarısız mesajı şimdilik yeniden denemiyoruz.
                 */
                synchronized(writeQueueLock) {
                    writeInProgress = false
                }

                // Kuyrukta başka mesaj varsa göndermeye başla.
                startNextWrite()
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
        * Her yeni GATT bağlantısında MTU değerini
        * varsayılan ATT MTU olan 23 byte'a sıfırla.
        *
        * Yeni bağlantının gerçek MTU değeri
        * onMtuChanged() callback'inde güncellenecek.
        */
        currentMtu = 23

        Log.d(
            "MultiHopBLE",
            "GATT MTU reset to default: $currentMtu"
        )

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


        /*
         * Yeni oluşturulan GATT bağlantısını
         * cihazın adresiyle eşleştirerek saklıyoruz.
         *
         * Şimdilik uygulama tek GATT Client bağlantısı
         * kullandığı için eski harita kayıtlarını siliyoruz.
         *
         * Çoklu bağlantıya geçtiğimizde bu temizleme
         * işlemini kaldıracağız.
         */
        synchronized(connectionsLock) {

            connections.clear()

            /*
             * connectGatt() bir GATT nesnesi oluşturduysa
             * bu cihaz için PeerConnection kaydı oluştur.
             */
            bluetoothGatt?.let { newGatt ->

                val peer = PeerConnection(device).apply {

                    // Bu cihaza ait GATT nesnesi.
                    gatt = newGatt

                    // Bağlantı isteği gönderildi, sonuç bekleniyor.
                    state = BleConnectionState.CONNECTING

                    // Yeni bağlantının başlangıç MTU değeri.
                    mtu = 23
                }

                connections[device.address] = peer

                Log.d(
                    "MultiHopBLE",
                    "Peer connection registered: ${device.address}"
                )
            }
        }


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


    /*
     * BLE üzerinden gönderilecek veriyi kuyruğa ekler.
     *
     * Artık her mesajı doğrudan GATT'a yazmıyoruz.
     * Mesajlar sıraya giriyor ve tek tek gönderiliyor.
     */
    fun sendBytes(data: ByteArray) {

        // Bağlantı hazır değilse mesajı kabul etme.
        if (connectionState != BleConnectionState.READY) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: GATT connection is not READY"
            )
            return
        }

        // Boş mesaj gönderilmesini engelle.
        if (data.isEmpty()) {
            Log.e("MultiHopBLE", "Cannot send empty message")
            return
        }

        // Tek GATT Write kapasitesini aşan veriyi reddet.
        if (data.size > maxWriteSize) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: ${data.size} exceeds $maxWriteSize"
            )
            return
        }

        synchronized(writeQueueLock) {

            // Kuyruğun sınırsız büyümesini engelle.
            if (writeQueue.size >= 100) {
                Log.e("MultiHopBLE", "GATT write queue is full")
                return
            }

            /*
             * Verinin kopyasını saklıyoruz.
             * Böylece çağıran taraf ByteArray'i değiştirse
             * bile kuyruktaki mesaj etkilenmez.
             */
            writeQueue.addLast(data.copyOf())
        }

        Log.d(
            "MultiHopBLE",
            "GATT message queued: ${data.size} bytes"
        )

        // Uygunsa sıradaki yazma işlemini başlat.
        startNextWrite()
    }

    /*
     * Kuyruktan sıradaki mesajı alıp GATT'a gönderir.
     *
     * Önceki yazma tamamlanmadıysa yeni yazma başlatmaz.
     */
    private fun startNextWrite() {

        val data = synchronized(writeQueueLock) {

            if (writeInProgress || writeQueue.isEmpty()) {
                return
            }

            if (connectionState != BleConnectionState.READY) {
                writeQueue.clear()
                return
            }

            writeInProgress = true
            writeQueue.removeFirst()
        }

        val gatt = bluetoothGatt

        if (gatt == null) {
            clearWriteQueue()
            Log.e("MultiHopBLE", "GATT not connected")
            return
        }

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            clearWriteQueue()
            Log.e("MultiHopBLE", "Bluetooth permission missing")
            return
        }

        val service = gatt.getService(SERVICE_UUID)
        val characteristic =
            service?.getCharacteristic(CHARACTERISTIC_UUID)

        if (characteristic == null) {
            clearWriteQueue()
            Log.e("MultiHopBLE", "GATT characteristic not found")
            return
        }

        /*
         * Android sürümüne uygun yöntemle
         * yazma isteğini başlatıyoruz.
         */
        val result = if (android.os.Build.VERSION.SDK_INT >= 33) {

            gatt.writeCharacteristic(
                characteristic,
                data,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            )

        } else {

            @Suppress("DEPRECATION")
            characteristic.value = data

            characteristic.writeType =
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

            @Suppress("DEPRECATION")
            val started = gatt.writeCharacteristic(characteristic)

            if (started) 0 else -1
        }

        if (result == 0) {

            Log.d(
                "MultiHopBLE",
                "GATT byte write requested: ${data.size} bytes"
            )

        } else {

            Log.e(
                "MultiHopBLE",
                "GATT write could not start: $result"
            )

            // İşlem başlamadıysa callback gelmeyebilir.
            // Bu nedenle kuyruğu temizliyoruz.
            clearWriteQueue()
        }
    }

    /*
     * Bekleyen GATT mesajlarını temizler.
     *
     * Bağlantı kesildiğinde kuyrukta kalan
     * eski mesajların yeni bağlantıya
     * taşınmasını engeller.
     */
    private fun clearWriteQueue() {

        synchronized(writeQueueLock) {

            /*
             * Kuyruk temizlenmeden önce
             * kaç mesajın beklediğini Logcat'e yazıyoruz.
             *
             * Bu sayı, henüz gönderilmeye başlanmamış
             * mesajları gösterir.
             */
            Log.d(
                "MultiHopBLE",
                "Clearing GATT write queue: ${writeQueue.size} pending messages"
            )

            /*
             * Kuyrukta bekleyen bütün mesajları siliyoruz.
             */
            writeQueue.clear()

            /*
             * Devam eden yazma işlemi bilgisini
             * sıfırlıyoruz.
             *
             * Yeni bağlantıda eski yazma durumunun
             * kullanılmasını engelliyoruz.
             */
            writeInProgress = false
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

        // Bağlantı kapatılırken bekleyen mesajları temizle.
        clearWriteQueue()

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