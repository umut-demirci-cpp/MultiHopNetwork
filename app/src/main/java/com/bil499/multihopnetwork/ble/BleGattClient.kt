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
     * Verilen GATT bağlantısına ait
     * PeerConnection nesnesini bulur.
     *
     * İleride mesaj gönderirken doğru cihazın
     * MTU değerini ve mesaj kuyruğunu
     * kullanmak için bu fonksiyondan
     * yararlanacağız.
     */
    private fun findPeerConnection(
        gatt: BluetoothGatt
    ): PeerConnection? {

        /*
         * connections haritası farklı thread'lerden
         * kullanılabildiği için erişimi kilitliyoruz.
         */
        synchronized(connectionsLock) {

            /*
             * GATT nesnesi eşleşen cihazı bul.
             *
             * === referans karşılaştırması yapar.
             * Yani aynı GATT nesnesi olup
             * olmadığını kontrol eder.
             */
            return connections.values.firstOrNull { peer ->
                peer.gatt === gatt
            }
        }
    }


    /*
     * MTU isteği başlatılamazsa ilgili cihazı
     * varsayılan 23 byte MTU ile READY yapar.
     *
     * Diğer BLE cihazlarının bağlantı bilgilerini
     * değiştirmez.
     */
    private fun useDefaultMtu(gatt: BluetoothGatt) {

        val peer = findPeerConnection(gatt)

        if (peer == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot use default MTU: Peer not found"
            )
            return
        }

        /*
         * Yalnızca bu cihazın MTU değerini
         * ve bağlantı durumunu güncelle.
         */
        synchronized(connectionsLock) {

            if (connections[peer.device.address] !== peer) {
                return
            }

            peer.mtu = 23
            peer.state = BleConnectionState.READY
        }

        Log.d(
            "MultiHopBLE",
            "Peer READY with default MTU: ${peer.device.address}, MTU: 23"
        )

        // En az bir cihaz READY olduğu için genel durumu güncelle.
        updateState(BleConnectionState.READY)

        // MTU isteği başlatılamasa da bu cihaz READY oldu.
        onPeerStateChanged?.invoke(
            peer.device.address,
            BleConnectionState.READY
        )
    }


    /*
     * Gelen GATT callback'inin geçerli bir bağlantıya
     * ait olup olmadığını kontrol eder.
     *
     * Çoklu bağlantıda yalnızca son kullanılan
     * bluetoothGatt nesnesine bakmak yeterli değildir.
     *
     * connections haritasında kayıtlı olan diğer
     * cihazların callback'leri de kabul edilmelidir.
     */
    private fun isKnownGatt(gatt: BluetoothGatt): Boolean {

        /*
         * GATT nesnesi kayıtlı cihazlardan birine
         * aitse geçerli bir bağlantıdır.
         */
        if (findPeerConnection(gatt) != null) {
            return true
        }

        /*
         * connectGatt() çağrısı sırasında bağlantı
         * kaydı henüz oluşturulmamış olabilir.
         *
         * Mevcut tek bağlantılı davranışı korumak
         * için bluetoothGatt kontrolünü de tutuyoruz.
         */
        return gatt === bluetoothGatt
    }


    /*
     * Bir BLE cihazının bağlantısı koptuğunda
     * yalnızca o cihazın bilgilerini temizler.
     *
     * Diğer cihazların bağlantılarını ve
     * mesaj kuyruklarını korur.
     */
    private fun handleDisconnectedPeer(gatt: BluetoothGatt) {

        /*
         * Bağlantısı kopan cihazın kaydını bul.
         */
        val peer = findPeerConnection(gatt)

        if (peer != null) {

            // Yalnızca bu cihazın mesaj kuyruğunu temizle.
            clearWriteQueue(peer)

            // Bu cihazın bağlantısının koptuğunu bildir.
            onPeerStateChanged?.invoke(
                peer.device.address,
                BleConnectionState.DISCONNECTED
            )
        }

        // Bağlantısı kopan cihazı haritadan kaldır.
        removePeerConnection(gatt)

        /*
         * Kalan cihazların durumlarına bakarak
         * genel BLE bağlantı durumunu belirle.
         *
         * En az bir READY cihaz varsa sistem
         * hâlâ veri göndermeye hazırdır.
         */
        val overallState = synchronized(connectionsLock) {

            when {

                connections.values.any {
                    it.state == BleConnectionState.READY
                } -> BleConnectionState.READY

                connections.values.any {
                    it.state == BleConnectionState.CONNECTED
                } -> BleConnectionState.CONNECTED

                connections.values.any {
                    it.state == BleConnectionState.CONNECTING
                } -> BleConnectionState.CONNECTING

                else -> BleConnectionState.DISCONNECTED
            }
        }

        // Kalan bağlantılara göre genel durumu güncelle.
        updateState(overallState)

        /*
         * En az bir cihaz bağlıysa true bildir.
         * Yalnızca bağlantı kurulmaya çalışılıyorsa
         * henüz bağlı kabul etmiyoruz.
         */
        val hasConnectedPeer =
            overallState == BleConnectionState.READY ||
                    overallState == BleConnectionState.CONNECTED

        onConnectionChanged?.invoke(hasConnectedPeer)
    }


    /*
    * GATT bağlantı durumu değiştiğinde çalışacak callback.
    *
    * true  = bağlantı kuruldu
    * false = bağlantı kesildi veya kurulamadı
    */
    var onConnectionChanged: ((Boolean) -> Unit)? = null

    /*
     * Belirli bir BLE cihazının bağlantı durumunu bildirir.
     *
     * String:
     * Bağlanan veya bağlantısı kopan cihazın BLE adresi.
     *
     * BleConnectionState:
     * CONNECTING, CONNECTED, READY veya DISCONNECTED.
     *
     * Neighbor Discovery bu callback sayesinde
     * hangi komşunun durumunun değiştiğini anlayabilir.
     */
    var onPeerStateChanged:
            ((String, BleConnectionState) -> Unit)? = null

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
                 * Eski GATT bağlantısından gecikmiş bir
                 * callback gelip gelmediğini kontrol ediyoruz.
                 *
                 * Yeni bağlantı başlamışsa eski bağlantının
                 * callback'i mevcut bağlantının durumunu
                 * veya mesaj kuyruğunu değiştirmemeli.
                 */
                if (!isKnownGatt(gatt)) {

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

                    // Hata veren cihazı temizle, diğer bağlantıları koru.
                    handleDisconnectedPeer(gatt)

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

                            // Bu cihazın bağlandığını üst katmana bildir.
                            onPeerStateChanged?.invoke(
                                peer.device.address,
                                BleConnectionState.CONNECTED
                            )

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
                    // Yalnızca bağlantısı kopan cihazı temizle.
                    handleDisconnectedPeer(gatt)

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
                if (!isKnownGatt(gatt)) {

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

                        // Bu GATT bağlantısını varsayılan MTU ile hazırla.
                        useDefaultMtu(gatt)
                    }

                } else {

                    Log.e(
                        "MultiHopBLE",
                        "Cannot request MTU: BLUETOOTH_CONNECT permission missing"
                    )

                    // İzin eksikliğinde bağlantıyı READY ilan etmiyoruz.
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
                if (!isKnownGatt(gatt)) {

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

                        // Bu cihaz artık veri göndermeye hazır.
                        onPeerStateChanged?.invoke(
                            peer.device.address,
                            BleConnectionState.READY
                        )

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
                if (!isKnownGatt(gatt)) {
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
                 * Yazma işlemi tamamlanan GATT bağlantısının
                 * hangi cihaza ait olduğunu buluyoruz.
                 */
                val peer = findPeerConnection(gatt)

                if (peer == null) {

                    Log.w(
                        "MultiHopBLE",
                        "Peer not found for completed GATT write"
                    )

                    return
                }

                /*
                 * Yalnızca bu cihazın yazma durumunu sıfırla.
                 * Diğer cihazların kuyruklarına dokunma.
                 */
                synchronized(peer.writeLock) {
                    peer.writeInProgress = false
                }

                // Bu cihazın kuyruğundaki sonraki mesajı gönder.
                startNextWrite(peer)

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
         * Aynı BLE cihazına zaten bağlantı kurulmuşsa
         * veya bağlantı kurulmaya çalışılıyorsa
         * ikinci kez GATT bağlantısı başlatmıyoruz.
         *
         * Böylece aynı cihaz için birden fazla
         * gereksiz GATT nesnesi oluşmasını önlüyoruz.
         */
        val alreadyRegistered = synchronized(connectionsLock) {
            connections.containsKey(device.address)
        }

        if (alreadyRegistered) {

            Log.d(
                "MultiHopBLE",
                "Peer already registered, skipping duplicate connection: ${device.address}"
            )

            return
        }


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
     * Mevcut tek bağlantılı kullanım için
     * geriye dönük uyumluluğu korur.
     *
     * Hedef cihaz belirtilmezse son kullanılan
     * GATT bağlantısına mesaj gönderilir.
     */
    fun sendBytes(data: ByteArray) {

        val gatt = bluetoothGatt

        if (gatt == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: No active GATT connection"
            )
            return
        }

        // Son kullanılan GATT bağlantısının cihazını bul.
        val peer = findPeerConnection(gatt)

        if (peer == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: Peer connection not found"
            )
            return
        }

        // Mesajı bu cihazın kuyruğuna yönlendir.
        sendBytesTo(peer.device.address, data)
    }


    /*
     * Belirtilen BLE cihazına tek bir GATT Write
     * işleminde gönderilebilecek maksimum
     * ByteArray boyutunu döndürür.
     *
     * Örnek:
     * MTU 517 ise -> 514 byte
     * MTU 247 ise -> 244 byte
     * MTU 23 ise -> 20 byte
     *
     * Cihaz bağlı değilse veya READY değilse
     * null döndürür.
     */
    fun getMaxWriteSize(deviceAddress: String): Int? {

        /*
         * connections haritasına farklı thread'lerden
         * erişilebildiği için synchronized kullanıyoruz.
         */
        return synchronized(connectionsLock) {

            val peer = connections[deviceAddress]

            if (peer?.state == BleConnectionState.READY) {

                // ATT Write başlığı için 3 byte çıkarılır.
                peer.mtu - 3

            } else {

                // Cihaz bilinmiyor veya henüz hazır değil.
                null
            }
        }
    }


    /*
     * Belirtilen BLE cihazına ham ByteArray gönderir.
     *
     * deviceAddress:
     * Mesajın gönderileceği BLE cihazının adresi.
     *
     * data:
     * Gönderilecek ham veri.
     *
     * Bu fonksiyon paketin içeriğini yorumlamaz.
     * Yalnızca doğru cihazın GATT kuyruğuna ekler.
     */
    fun sendBytesTo(
        deviceAddress: String,
        data: ByteArray
    ): Boolean {

        // Boş veri gönderilmesini engelle.
        if (data.isEmpty()) {
            Log.e(
                "MultiHopBLE",
                "Cannot send empty message"
            )
            return false
        }

        /*
         * Hedef cihazın PeerConnection kaydını bul.
         *
         * Her cihaz connections haritasında
         * kendi Bluetooth adresiyle saklanıyor.
         */
        val peer = synchronized(connectionsLock) {
            connections[deviceAddress]
        }

        if (peer == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: Unknown peer $deviceAddress"
            )
            return false
        }

        /*
         * Hedef cihaz hâlâ kayıtlı mı?
         * Bağlantısı veri göndermeye hazır mı?
         *
         * MTU değerini de aynı kilit altında okuyoruz.
         */
        val peerMtu = synchronized(connectionsLock) {

            if (
                connections[deviceAddress] === peer &&
                peer.state == BleConnectionState.READY
            ) {
                peer.mtu
            } else {
                null
            }
        }

        if (peerMtu == null) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: Peer $deviceAddress is not READY"
            )
            return false
        }

        /*
         * GATT Write için kullanılabilecek
         * maksimum veri boyutunu hesapla.
         *
         * 3 byte ATT başlığına ayrılır.
         */
        val maxPayload = peerMtu - 3

        if (data.size > maxPayload) {
            Log.e(
                "MultiHopBLE",
                "Cannot send bytes: ${data.size} exceeds peer limit $maxPayload"
            )
            return false
        }

        /*
         * Mesajı yalnızca hedef cihazın
         * kendi FIFO kuyruğuna ekle.
         */
        synchronized(peer.writeLock) {

            // Kuyruğun sınırsız büyümesini engelle.
            if (peer.writeQueue.size >= 100) {
                Log.e(
                    "MultiHopBLE",
                    "GATT peer write queue is full: $deviceAddress"
                )
                return false
            }

            // Gönderilecek verinin kopyasını sakla.
            peer.writeQueue.addLast(data.copyOf())
        }

        Log.d(
            "MultiHopBLE",
            "GATT message queued for $deviceAddress: ${data.size} bytes"
        )

        /*
         * Yalnızca hedef cihazın
         * sıradaki GATT Write işlemini başlat.
         */
        startNextWrite(peer)

        // Veri hedef cihazın kuyruğuna kabul edildi.
        return true
    }


    /*
     * Kuyruktan sıradaki mesajı alıp GATT'a gönderir.
     *
     * Önceki yazma tamamlanmadıysa yeni yazma başlatmaz.
     */


    /*
     * Belirtilen BLE cihazının kuyruğundan
     * sıradaki mesajı GATT üzerinden gönderir.
     *
     * Her PeerConnection kendi kuyruğunu
     * ve writeInProgress bilgisini kullanır.
     */
    private fun startNextWrite(peer: PeerConnection) {

        /*
         * Bu cihaz hâlâ kayıtlı mı ve
         * veri göndermeye hazır mı?
         */
        val isPeerReady = synchronized(connectionsLock) {

            connections[peer.device.address] === peer &&
                    peer.state == BleConnectionState.READY
        }


        val data = synchronized(peer.writeLock) {

            // Yazma devam ediyorsa veya kuyruk boşsa bekle.
            if (peer.writeInProgress || peer.writeQueue.isEmpty()) {
                return
            }

            /*
             * Şimdilik tek bağlantılı mevcut READY kontrolünü
             * koruyoruz. Çoklu bağlantı etkinleştirildiğinde
             * bu kontrol cihaz bazlı olacak.
             */
            if (!isPeerReady) {
                peer.writeQueue.clear()
                return
            }

            // Bu cihazda bir yazma işlemi başlıyor.
            peer.writeInProgress = true

            // FIFO: Kuyruğa ilk eklenen mesajı al.
            peer.writeQueue.removeFirst()
        }

        // Mesajın gönderileceği cihazın GATT bağlantısı.
        val gatt = peer.gatt

        if (gatt == null) {
            clearWriteQueue(peer)
            Log.e("MultiHopBLE", "Peer GATT connection missing")
            return
        }

        /*
         * Bu bağlantı hâlâ connections haritasında mı?
         * Silinmiş eski bir bağlantıya veri göndermiyoruz.
         */
        if (findPeerConnection(gatt) !== peer) {
            clearWriteQueue(peer)
            Log.w("MultiHopBLE", "Cannot write to removed peer")
            return
        }

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            clearWriteQueue(peer)
            Log.e("MultiHopBLE", "Bluetooth permission missing")
            return
        }

        val characteristic = gatt
            .getService(SERVICE_UUID)
            ?.getCharacteristic(CHARACTERISTIC_UUID)

        if (characteristic == null) {
            clearWriteQueue(peer)
            Log.e("MultiHopBLE", "GATT characteristic not found")
            return
        }

        /*
         * Android sürümüne uygun GATT Write
         * işlemini başlatıyoruz.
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
                "GATT peer write requested: ${peer.device.address}, ${data.size} bytes"
            )

        } else {

            Log.e(
                "MultiHopBLE",
                "GATT peer write could not start: $result"
            )

            // Başlatılamayan işlem için callback gelmeyebilir.
            clearWriteQueue(peer)
        }
    }


    /*
     * Bekleyen GATT mesajlarını temizler.
     *
     * Bağlantı kesildiğinde kuyrukta kalan
     * eski mesajların yeni bağlantıya
     * taşınmasını engeller.
     */


    /*
     * Yalnızca belirtilen cihazın mesaj kuyruğunu temizler.
     *
     * Bir cihazın bağlantısı kesildiğinde diğer
     * cihazların kuyrukları etkilenmemelidir.
     */
    private fun clearWriteQueue(peer: PeerConnection) {

        synchronized(peer.writeLock) {

            Log.d(
                "MultiHopBLE",
                "Clearing peer write queue: ${peer.device.address}, ${peer.writeQueue.size} pending messages"
            )

            peer.writeQueue.clear()
            peer.writeInProgress = false
        }
    }

    /*
     * Mevcut tek bağlantılı kodla uyumluluğu korur.
     *
     * disconnect() ve bağlantı callback'leri
     * şimdilik bu fonksiyonu kullanmaya devam eder.
     */
    private fun clearWriteQueue() {

        val gatt = bluetoothGatt ?: return
        val peer = findPeerConnection(gatt) ?: return

        clearWriteQueue(peer)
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
     * Yalnızca belirtilen BLE cihazının
     * GATT Client bağlantısını kapatır.
     *
     * Diğer cihazların bağlantıları ve mesaj
     * kuyrukları korunur.
     */
    fun disconnect(deviceAddress: String) {

        /*
         * Android 12 (API 31) ve üzerindeki cihazlarda
         * GATT bağlantısını kapatmak için
         * BLUETOOTH_CONNECT izni gereklidir.
         *
         * İzin yoksa SecurityException oluşmasını
         * önlemek için işlemi başlatmıyoruz.
         */
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {

            Log.e(
                "MultiHopBLE",
                "Cannot disconnect peer: BLUETOOTH_CONNECT permission missing"
            )

            return
        }

        // Belirtilen cihazın bağlantısını bul.
        val peer = synchronized(connectionsLock) {
            connections[deviceAddress]
        }

        // Böyle bir bağlantı yoksa işlem yapma.
        if (peer == null) {

            Log.w(
                "MultiHopBLE",
                "Disconnect ignored: Peer not found: $deviceAddress"
            )

            return
        }

        // Yalnızca bu cihazın bekleyen mesajlarını temizle.
        clearWriteQueue(peer)

        Log.d(
            "MultiHopBLE",
            "Disconnect requested for peer: $deviceAddress"
        )

        // GATT bağlantısını kapatma isteği gönder.
        // DISCONNECTED olayı mevcut GATT callback'inde işlenir.
        peer.gatt?.disconnect()
    }

    /*
     * Aktif bütün GATT Client bağlantılarını kapatır.
     *
     * Çoklu bağlantıda artık yalnızca bluetoothGatt
     * değişkenindeki son cihazı kapatmak yeterli değil.
     *
     * connections haritasındaki bütün cihazların
     * bağlantılarını ayrı ayrı kapatıyoruz.
     */
    fun disconnect() {

        /*
         * Bluetooth bağlantı iznini kontrol et.
         */
        if (ActivityCompat.checkSelfPermission(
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

        /*
         * Bağlı veya bağlanmakta olan cihazların
         * listesinin bir kopyasını alıyoruz.
         *
         * Callback'ler connections haritasını
         * değiştirebileceği için doğrudan harita
         * üzerinde dolaşmıyoruz.
         *
         * Aynı zamanda yeni mesaj gönderilmesini
         * engellemek için durumlarını DISCONNECTED yapıyoruz.
         */
        val peers = synchronized(connectionsLock) {

            connections.values.toList().also { peerList ->

                peerList.forEach { peer ->
                    peer.state = BleConnectionState.DISCONNECTED
                }
            }
        }

        /*
         * Kapatılacak bağlantı yoksa işlem yapma.
         */
        if (peers.isEmpty()) {

            Log.d(
                "MultiHopBLE",
                "No active GATT connections to disconnect"
            )

            return
        }

        /*
         * Her cihazın kuyruğunu temizle ve
         * GATT bağlantısını kapatmayı iste.
         */
        peers.forEach { peer ->

            // Yalnızca bu cihazın mesaj kuyruğunu temizle.
            clearWriteQueue(peer)

            val gatt = peer.gatt

            if (gatt != null) {

                Log.d(
                    "MultiHopBLE",
                    "GATT disconnection requested for ${peer.device.address}"
                )

                // Android bağlantıyı asenkron olarak kapatır.
                gatt.disconnect()
            }
        }
    }

}