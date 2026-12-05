
package com.bil499.multihopnetwork

import android.content.Context
import com.bil499.multihopnetwork.node.NodeIdentity
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import com.bil499.multihopnetwork.ble.AndroidBleTransport
import com.bil499.multihopnetwork.ble.BleTransport
import com.bil499.multihopnetwork.ble.BleGattClient
import com.bil499.multihopnetwork.ble.BleGattServer
import com.bil499.multihopnetwork.neighbor.NeighborManager
import com.bil499.multihopnetwork.routing.RoutingManager
import com.bil499.multihopnetwork.forwarding.ForwardingManager
import android.util.Log
import java.util.concurrent.RejectedExecutionException
import com.bil499.multihopnetwork.forwarding.ForwardingListener
import android.os.SystemClock
import com.bil499.multihopnetwork.neighbor.Neighbor
import com.bil499.multihopnetwork.routing.RouteEntry
import com.bil499.multihopnetwork.forwarding.OutgoingMessage
import android.os.Handler
import android.os.Looper
import java.util.concurrent.TimeUnit

/*
 * Mesh ağının başlangıç ayarlarını tutar.
 *
 * ignoredNodeIds:
 * Multi-Hop demosunda doğrudan iletişim
 * kurmak istemediğimiz cihazların Node ID'leri.
 *
 * Varsayılan olarak hiçbir cihaz yok sayılmaz.
 */
data class MeshConfig(
    val ignoredNodeIds: Set<Int> = emptySet()
)

/*
 * Başka bir cihazdan gelen mesajın
 * ekranda gösterilecek bilgilerini tutar.
 *
 * source: Mesajın orijinal göndericisi.
 * text: Mesajın içeriği.
 * hopCount: Paketin atlama sayısı alanı.
 * receivedAt: Mesajın alınma zamanı.
 */
data class ReceivedMessage(
    val source: Int,
    val text: String,
    val hopCount: Int,
    val receivedAt: Long
)

/*
 * Mesh ağının belirli bir andaki durumunu tutar.
 *
 * Uygulama ekranı diğer ağ modüllerine
 * doğrudan erişmek yerine bu sınıfı kullanır.
 *
 * Böylece bütün ağ bilgileri tek bir
 * veri yapısı üzerinden ekrana aktarılır.
 */
data class MeshSnapshot(

    // Kendi cihazımızın ağ kimliği.
    val myId: Int,

    // Mesh ağının çalışıp çalışmadığı.
    val running: Boolean,

    // Keşfedilen komşu cihazların listesi.
    val neighbors: List<Neighbor>,

    // Öğrenilen yönlendirme tablosu.
    val routes: List<RouteEntry>,

    // Mesaj gönderilebilecek bilinen hedefler.
    val knownDestinations: List<Int>,

    // Gönderilen mesajlar ve teslim durumları.
    val outgoing: List<OutgoingMessage>,

    // Diğer cihazlardan alınan mesajlar.
    val received: List<ReceivedMessage>
)

/*
 * MeshNode, uygulamamızdaki bütün ağ modüllerini
 * birbirine bağlayan merkezi yönetim sınıfıdır.
 *
 * Sorumlulukları:
 *
 * 1. BLE iletişimini yönetmek.
 * 2. Neighbor Discovery modülünü bağlamak.
 * 3. Forwarding modülünü bağlamak.
 * 4. Routing modülünü bağlamak.
 * 5. Ağ iş parçacığını yönetmek.
 * 6. Uygulama ekranına ağ bilgilerini aktarmak.
 *
 * MeshNode kendi içerisinde yönlendirme veya
 * komşu keşfi algoritması gerçekleştirmez.
 * Mevcut modüllerin birlikte çalışmasını sağlar.
 */

class MeshNode internal constructor(
    context: Context,
    val myId: Int,
    private val mainHandler: Handler,
    private val executorFactory: () -> ScheduledExecutorService,
    private val bleTransportFactory:
    ((ScheduledExecutorService) -> BleTransport)? = null,
    private val now: () -> Long = {
        SystemClock.elapsedRealtime()
    }
) {

    constructor(context: Context) : this(
        context = context,
        myId = NodeIdentity.get(context.applicationContext).nodeId,
        mainHandler = Handler(Looper.getMainLooper()),
        executorFactory = {
            Executors.newSingleThreadScheduledExecutor()
        }
    )
    /*
     * Activity yerine Application Context saklıyoruz.
     *
     * Böylece uzun ömürlü ağ nesnelerinin
     * Activity'yi gereksiz yere bellekte tutmasını
     * önlemeyi amaçlıyoruz.
     */
    private val appContext = context.applicationContext

    /*
     * Cihazımızın ağ üzerindeki kalıcı kimliği.
     *
     * NodeIdentity sınıfı Neighbor Discovery
     * modülü tarafından hazırlandı.
     *
     * Yeni bir kimlik sistemi oluşturmuyoruz.
     * Mevcut sınıfı doğrudan kullanıyoruz.
     */

    @Volatile
    private var networkExecutor: ScheduledExecutorService? = null

    /*
     * Ağın kapatılma aşamasında olup olmadığını tutar.
     *
     * true olduğunda yeni BLE olaylarının
     * ağ modüllerine aktarılmasını engelleriz.
     */
    @Volatile
    private var stopping: Boolean = false

    /*
    * Ağın başlatma işlemlerinin tamamlanıp
    * tamamlanmadığını belirtir.
    */
    @Volatile
    private var networkReady: Boolean = false

    /*
     * Her yeni ağ oturumunda artırılır.
     *
     * Önceki ağ oturumundan kalan ekran
     * güncellemelerinin yeni oturumu etkilemesini önler.
     */
    @Volatile
    private var networkSessionId: Long = 0L

    /*
     * MeshNode tarafından yönetilen BLE Transport nesnesi.
     *
     * Advertising, Scanning, bağlantı kurma ve
     * veri gönderme işlemlerini bu nesne üzerinden
     * gerçekleştireceğiz.
     *
     * MeshNode başlatılana kadar null kalacak.
     */
    private var transport: BleTransport? = null

    /*
     * Komşu keşfini yöneten Neighbor Discovery nesnesi.
     *
     * Yakındaki cihazların takibi, HELLO paketleri
     * ve komşuların bağlantı durumları bu modül
     * tarafından yönetilir.
     *
     * MeshNode başlatılana kadar null kalacak.
     */
    private var neighborManager: NeighborManager? = null

    /*
     * Ağdaki cihazlara ulaşmak için kullanılacak
     * yolları yöneten Routing nesnesi.
     *
     * Hangi hedefe hangi komşu üzerinden
     * ulaşılacağını Routing modülü belirler.
     *
     * MeshNode başlatılana kadar null kalacak.
     */
    private var routingManager: RoutingManager? = null

    /*
    * Ağ paketlerinin gönderilmesini, alınmasını
    * ve diğer cihazlara aktarılmasını yöneten
    * Forwarding nesnesi.
    *
    * Flooding, tekrar eden paketlerin engellenmesi
    * ve ACK yönetimi bu modülün sorumluluğundadır.
    *
    * MeshNode başlatılana kadar null kalacak.
    */
    private var forwardingManager: ForwardingManager? = null

    /*
    * Diğer cihazlardan gelen son 50 mesajı saklar.
    *
    * Listeye yalnızca ortak ağ iş parçacığı
    * üzerinden erişilecek.
    */
    private val receivedMessages =
        mutableListOf<ReceivedMessage>()

    /*
     * MeshSnapshot güncellemelerini dinleyecek
     * uygulama ekranının callback fonksiyonu.
     *
     * Henüz bir ekran bağlanmadığı için null.
     * Bu değişkene yalnızca UI thread'inden erişilir.
     */
    private var snapshotObserver: ((MeshSnapshot) -> Unit)? = null

    /*
     * Ağ işlemleri için tek bir iş parçacığı oluşturur.
     *
     * ScheduledExecutorService sayesinde hem normal
     * ağ işlemlerini hem de zamanlanmış görevleri
     * aynı thread üzerinde çalıştırabiliriz.
     */
    private fun createNetworkExecutor(): ScheduledExecutorService {
        return executorFactory()
    }

    /*
     * BLE iletişiminde kullanılacak nesneleri oluşturur
     * ve birbirlerine bağlar.
     *
     * Daha önce MainActivity içerisinde yaptığımız
     * işlemleri artık MeshNode yönetecek.
     */
    private fun createBleTransport(
        executor: ScheduledExecutorService
    ): BleTransport {

        bleTransportFactory?.let {
            return it(executor)
        }

        val bleTransport = AndroidBleTransport(appContext)

        val gattClient = BleGattClient(
            appContext,
            executor
        )

        val gattServer = BleGattServer(appContext)

        bleTransport.attachGattClient(gattClient)

        bleTransport.attachGattServer(gattServer)

        return bleTransport
    }

    /*
     * Neighbor Discovery modülünü oluşturur.
     *
     * Arkadaşımızın hazırladığı NeighborManager
     * sınıfını doğrudan kullanıyoruz.
     *
     * Yeni bir komşu keşfi algoritması yazmıyoruz.
     */
    private fun createNeighborManager(
        bleTransport: BleTransport,
        executor: ScheduledExecutorService,
        ignoredNodeIds: Set<Int>
    ): NeighborManager {

        return NeighborManager(

            // Kendi cihazımızın kalıcı Node ID'si.
            myId = myId,

            // Daha önce hazırladığımız BLE katmanı.
            transport = bleTransport,

            // Bütün ağ modüllerinin kullanacağı ortak thread.
            executor = executor,

            // Demo sırasında yok sayılacak cihazların ID'leri.
            ignoredNodeIds = ignoredNodeIds,

            now = now

        )
    }

    /*
     * Routing modülünü oluşturur.
     *
     * Routing algoritmasını burada yazmıyoruz.
     * Arkadaşımızın hazırladığı RoutingManager
     * sınıfını doğrudan kullanıyoruz.
     */
    private fun createRoutingManager(
        neighbors: NeighborManager,
        executor: ScheduledExecutorService
    ): RoutingManager {

        return RoutingManager(

            // Kendi cihazımızın kalıcı ağ kimliği.
            myId = myId,

            // Aktif komşular hakkında bilgi alabilmek için.
            neighbors = neighbors,

            // Diğer ağ modülleriyle ortak iş parçacığı.
            executor = executor,

            now = now
        )
    }

    /*
     * Forwarding modülünü oluşturur.
     *
     * Arkadaşımızın hazırladığı ForwardingManager
     * sınıfını doğrudan kullanıyoruz.
     *
     * Paket aktarma algoritmasını burada yazmıyoruz.
     * Yalnızca ihtiyaç duyduğu modülleri bağlıyoruz.
     */
    private fun createForwardingManager(
        bleTransport: BleTransport,
        neighbors: NeighborManager,
        routing: RoutingManager,
        executor: ScheduledExecutorService
    ): ForwardingManager {

        return ForwardingManager(

            // Kendi cihazımızın kalıcı ağ kimliği.
            myId = myId,

            // Paketleri BLE üzerinden göndermek için.
            transport = bleTransport,

            // Aktif komşuları ve BLE adreslerini öğrenmek için.
            neighbors = neighbors,

            // Hedefe giden sonraki cihazı belirlemek için.
            routing = routing,

            // Bütün ağ modüllerinin ortak iş parçacığı.
            executor = executor,

            now = now
        )
    }

    /**
     * Checks whether the executor belongs to the current
     * network session and the session is not stopping.
     */
    private fun isCurrentSession(
        executor: ScheduledExecutorService
    ): Boolean {
        return !stopping && networkExecutor === executor
    }

    /**
     * Checks whether the current session can process
     * normal mesh network traffic.
     */
    private fun isNetworkReady(
        executor: ScheduledExecutorService
    ): Boolean {
        return isCurrentSession(executor) && networkReady
    }

    /*
     * BLE callback'lerinden gelen işlemleri
     * güvenli şekilde ağ thread'ine aktarır.
     *
     * Ağ kapanıyorsa veya executor artık
     * kullanılmıyorsa yeni işlem başlatılmaz.
     */

    private fun postBleEvent(
        executor: ScheduledExecutorService,
        action: () -> Unit
    ) {
        if (!isCurrentSession(executor)) {
            return
        }

        try {
            executor.execute {

                if (isCurrentSession(executor)) {
                    action()
                }
            }

        } catch (e: RejectedExecutionException) {

            Log.d(
                "MultiHopNode",
                "BLE event ignored: Network executor closed"
            )
        }
    }

    /*
     * BLE katmanından gelen olayları ilgili
     * ağ modüllerine yönlendirir.
     *
     * BLE callback'leri farklı thread'lerden gelebilir.
     * Bu nedenle bütün işlemleri ortak network executor
     * üzerinden gerçekleştiriyoruz.
     */
    private fun attachBleCallbacks(
        bleTransport: BleTransport,
        neighbors: NeighborManager,
        forwarding: ForwardingManager,
        executor: ScheduledExecutorService
    ) {
        bleTransport.onPeerDiscovered = { address, rssi, nodeId ->

            postBleEvent(executor) {

                if (isNetworkReady(executor)) {
                    neighbors.onPeerDiscovered(
                        address,
                        rssi,
                        nodeId
                    )
                }
            }
        }

        bleTransport.onPeerStateChanged = { address, state ->

            if (isNetworkReady(executor)) {
                neighbors.onPeerStateChanged(
                    address,
                    state
                )
            }
        }

        bleTransport.onBytesReceivedFromPeer = { address, data ->

            val receivedData = data.copyOf()

            postBleEvent(executor) {

                if (isNetworkReady(executor)) {
                    forwarding.onBytesReceived(
                        address,
                        receivedData
                    )
                }
            }
        }
    }

    /*
     * Forwarding modülünden gelen mesajları dinler.
     *
     * Yalnızca hedefi bizim cihazımız olan ve
     * Forwarding tarafından teslim edilen mesajları
     * burada saklarız.
     */
    private fun attachForwardingListener(
        forwarding: ForwardingManager
    ) {

        forwarding.addListener(object : ForwardingListener {

            override fun onMessageReceived(
                source: Int,
                text: String,
                hopCount: Int
            ) {

                // Gelen mesajın bilgilerini oluştur.
                val message = ReceivedMessage(
                    source = source,
                    text = text,
                    hopCount = hopCount,
                    receivedAt = now()
                )

                // Mesajı listeye ekle.
                receivedMessages.add(message)

                // Teknik plana göre yalnızca son 50 mesajı sakla.
                if (receivedMessages.size > 50) {

                    // En eski mesajı kaldır.
                    receivedMessages.removeAt(0)
                }

                Log.d(
                    "MultiHopNode",
                    "New message received from $source"
                )
            }
        })
    }

    /**
     * Completes network initialization after the local
     * GATT service has been successfully registered.
     *
     * Must run on the network executor.
     */
    private fun finishNetworkStartup(
        executor: ScheduledExecutorService,
        ble: BleTransport,
        neighbors: NeighborManager,
        routing: RoutingManager
    ) {
        if (!isCurrentSession(executor) || networkReady) {
            return
        }

        try {
            neighbors.start()

            if (!isCurrentSession(executor)) return

            routing.start()

            if (!isCurrentSession(executor)) return

            ble.startAdvertising(myId)

            if (!isCurrentSession(executor)) return

            ble.startScanning()

            if (!isCurrentSession(executor)) return

            networkReady = true

            startSnapshotUpdates(executor)

            Log.d(
                "MultiHopNode",
                "Mesh network started"
            )

        } catch (e: Exception) {

            Log.e(
                "MultiHopNode",
                "Mesh network initialization failed",
                e
            )

            cleanupNetwork(executor)
        }
    }

    /*
     * Mesh ağını güvenli şekilde başlatır.
     */
    @Synchronized
    fun start(config: MeshConfig) {

        // Ağ çalışıyorsa veya kapanıyorsa tekrar başlatma.
        if (networkExecutor != null || stopping) {
            return
        }

        val executor = createNetworkExecutor()

        networkReady = false
        networkExecutor = executor

        // Yeni bir ağ oturumu başlatılıyor.
        networkSessionId++

        executor.execute {

            // Başlatma sırası gelmeden ağ kapatılmış olabilir.
            if (stopping) {
                return@execute
            }

            try {

                // 1. BLE katmanını oluştur.
                val ble = createBleTransport(executor)
                transport = ble

                // 2. Neighbor Discovery modülünü oluştur.
                val neighbors = createNeighborManager(
                    ble,
                    executor,
                    config.ignoredNodeIds
                )

                neighborManager = neighbors

                // 3. Routing modülünü oluştur.
                val routing = createRoutingManager(
                    neighbors,
                    executor
                )

                routingManager = routing

                // 4. Forwarding modülünü oluştur.
                val forwarding = createForwardingManager(
                    ble,
                    neighbors,
                    routing,
                    executor
                )

                forwardingManager = forwarding

                // 5. Gelen mesaj dinleyicisini bağla.
                receivedMessages.clear()
                attachForwardingListener(forwarding)

                // 6. BLE callback'lerini bağla.
                attachBleCallbacks(
                    ble,
                    neighbors,
                    forwarding,
                    executor
                )

                Log.d(
                    "MultiHopNode",
                    "Waiting for GATT Server readiness"
                )

                awaitGattStartup(
                    executor = executor,
                    timeoutMs = GATT_STARTUP_TIMEOUT_MS,

                    startServer = { onResult ->
                        ble.startGattServer(onResult)
                    },

                    postEvent = { action ->
                        postBleEvent(executor, action)
                    },

                    onResult = { result ->


                        when (result) {

                            GattStartupResult.READY -> {

                                finishNetworkStartup(
                                    executor,
                                    ble,
                                    neighbors,
                                    routing
                                )
                            }

                            GattStartupResult.FAILED,
                            GattStartupResult.TIMEOUT -> {

                                if (isCurrentSession(executor)) {

                                    Log.e(
                                        "MultiHopNode",
                                        "GATT startup unsuccessful: $result"
                                    )

                                    cleanupNetwork(executor)
                                }
                            }
                        }
                    }
                )

            } catch (e: Exception) {

                // Başlatma sırasında oluşan hatayı kaydet.
                Log.e(
                    "MultiHopNode",
                    "Mesh network startup failed",
                    e
                )

                // Yarım kalan ağ oturumunu temizle.
                cleanupNetwork(executor)
            }
        }
    }

    /*
     * Bir kapatma işlemi başarısız olsa bile
     * diğer kapatma işlemlerinin devam etmesini sağlar.
     */
    private fun safeCleanup(
        operation: String,
        action: () -> Unit
    ) {

        try {

            action()

        } catch (e: Exception) {

            Log.e(
                "MultiHopNode",
                "Cleanup failed: $operation",
                e
            )
        }
    }

    /*
     * Ağ modüllerini ve BLE kaynaklarını temizler.
     *
     * Hem normal kapatma sırasında hem de
     * başlatma hatası oluştuğunda kullanılır.
     *
     * Yalnızca network thread'inden çağrılır.
     */
    private fun cleanupNetwork(
        executor: ScheduledExecutorService
    ) {
        // Ignore cleanup requests belonging to old sessions.
        if (networkExecutor !== executor) {
            return
        }

        stopping = true
        networkReady = false


        try {
            // Detach callbacks before closing BLE resources.
            transport?.onPeerDiscovered = null
            transport?.onPeerStateChanged = null
            transport?.onBytesReceivedFromPeer = null

            safeCleanup("Scanning") {
                transport?.stopScanning()
            }

            safeCleanup("Advertising") {
                transport?.stopAdvertising()
            }

            safeCleanup("Routing") {
                routingManager?.stop()
            }

            safeCleanup("GATT Client") {
                transport?.disconnectAll()
            }

            safeCleanup("Neighbor Discovery") {
                neighborManager?.stop()
            }

            safeCleanup("GATT Server") {
                transport?.stopGattServer()
            }
        }
        finally {

            // Kullanılmayacak nesneleri temizle.
            forwardingManager = null
            routingManager = null
            neighborManager = null
            transport = null

            // Kapatılan ağ oturumunun numarasını sakla.
            val stoppedSessionId = networkSessionId

            // Ağın kapatıldığını gösteren son Snapshot.
            val stoppedSnapshot = createSnapshot()

            // Ağ oturumunu tamamen sonlandır.
            synchronized(this) {

                executor.shutdownNow()

                networkExecutor = null
                stopping = false
            }

            // Son ağ durumunu UI thread'ine aktar.
            mainHandler.post {

                // Yeni bir ağ oturumu başladıysa
                // eski kapanış bilgisini ekrana gönderme.
                if (networkExecutor == null &&
                    networkSessionId == stoppedSessionId
                ) {

                    snapshotObserver?.invoke(stoppedSnapshot)
                }
            }

            Log.d(
                "MultiHopNode",
                "Mesh network cleaned up"
            )
        }
    }


    /*
     * Mesh ağının kapatılmasını başlatır.
     */
    @Synchronized
    fun stop() {

        // Ağ çalışmıyorsa işlem yapma.
        val executor = networkExecutor ?: return

        // Kapatma işlemi zaten başladıysa tekrar başlatma.
        if (stopping) {
            return
        }

        stopping = true

        // Temizleme işlemini ortak ağ thread'inde yap.
        executor.execute {

            cleanupNetwork(executor)
        }
    }

    /*
     * Uygulama ekranından gelen mesajı
     * Forwarding modülüne aktarır.
     *
     * destination:
     * Mesajın ulaşacağı cihazın Node ID'si.
     *
     * text:
     * Kullanıcının gönderdiği mesaj.
     *
     * MeshNode paketi kendisi oluşturmaz.
     * Paket oluşturma ve yönlendirme işlemlerini
     * Forwarding modülüne bırakır.
     */
    fun sendMessage(destination: Int, text: String) {

        val executor = networkExecutor

        if (executor == null || !isNetworkReady(executor)) {

            Log.w(
                "MultiHopNode",
                "Cannot send message: Mesh network is not ready"
            )

            return
        }

        // Mesaj gönderme işlemini ortak ağ
        // iş parçacığına aktar.
        postBleEvent(executor) {

            if (!isNetworkReady(executor)) {
                return@postBleEvent
            }

            if (!networkReady) {
                return@postBleEvent
            }

            val forwarding = forwardingManager

            if (forwarding == null) {

                Log.w(
                    "MultiHopNode",
                    "Cannot send message: Forwarding not initialized"
                )

            } else {

                try {

                    // Gerçek gönderim işlemini Forwarding yapar.
                    forwarding.sendMessage(destination, text)

                } catch (e: IllegalArgumentException) {

                    Log.e(
                        "MultiHopNode",
                        "Invalid message: ${e.message}"
                    )
                }
            }
        }
    }

    /*
     * Mesh ağının o anki durumunu oluşturur.
     *
     * Neighbor Discovery, Routing ve Forwarding
     * modüllerinden gerekli bilgileri toplar.
     *
     * Bu fonksiyon yalnızca ortak ağ iş parçacığı
     * üzerinden çağrılmalıdır.
     */
    private fun createSnapshot(): MeshSnapshot {

        // Komşu tablosunun kopyasını al.
        val neighbors = neighborManager
            ?.snapshot()
            ?.toList()
            ?: emptyList()

        // Routing tablosunun kopyasını al.
        val routes = routingManager
            ?.snapshot()
            ?.toList()
            ?: emptyList()

        // Aktif komşuların Node ID'lerini al.
        val activeNeighborIds = neighborManager
            ?.activeNeighbors()
            ?.map { it.nodeId }
            ?: emptyList()

        // Routing modülünün bildiği hedefleri al.
        val routeDestinations = routingManager
            ?.knownDestinations()
            ?: emptyList()

        /*
         * Doğrudan ulaşılabilen komşular ile
         * Routing tarafından bilinen hedefleri birleştir.
         *
         * distinct(): Tekrar eden ID'leri kaldırır.
         * filter(): Kendi ID'mizi hedef listesinden çıkarır.
         */
        val knownDestinations =
            (activeNeighborIds + routeDestinations)
                .distinct()
                .filter { it != myId }

        // Gönderilen mesajları ve teslim durumlarını al.
        val outgoing = forwardingManager
            ?.outgoingMessages()
            ?.toList()
            ?: emptyList()

        // Bütün bilgileri tek bir veri yapısında topla.
        return MeshSnapshot(
            myId = myId,
            running = networkExecutor != null &&
                    !stopping &&
                    networkReady,
            neighbors = neighbors,
            routes = routes,
            knownDestinations = knownDestinations,
            outgoing = outgoing,
            received = receivedMessages.toList()
        )
    }

    /*
     * Uygulama ekranının ağ durumunu
     * takip edebilmesini sağlar.
     *
     * Bu fonksiyon UI thread'inden çağrılmalıdır.
     */
    fun observe(onUpdate: (MeshSnapshot) -> Unit) {

        // Ekranın güncelleme fonksiyonunu sakla.
        snapshotObserver = onUpdate
    }

    /*
     * Uygulama ekranının ağ güncellemelerini
     * dinlemesini durdurur.
     *
     * MainActivity kapatılırken kullanılacaktır.
     * Yalnızca UI thread'inden çağrılmalıdır.
     */
    fun clearObserver() {

        snapshotObserver = null
    }

    /*
     * Ağın güncel durumunu oluşturur
     * ve uygulama ekranına aktarır.
     *
     * Snapshot ağ thread'inde oluşturulur.
     * Ekrana gönderilmesi UI thread'inde yapılır.
     */

    private fun publishSnapshot(
        executor: ScheduledExecutorService
    ) {
        if (!isNetworkReady(executor)) {
            return
        }

        val snapshot = createSnapshot()

        mainHandler.post {

            if (isNetworkReady(executor)) {
                snapshotObserver?.invoke(snapshot)
            }
        }
    }

    /*
     * Ağ durumunun düzenli olarak
     * uygulama ekranına aktarılmasını sağlar.
     *
     * Teknik planımıza göre MeshSnapshot
     * her 1000 milisaniyede bir oluşturulur.
     *
     * Ayrı bir thread oluşturmuyoruz.
     * Mevcut ortak network executor'ı kullanıyoruz.
     */
    private fun startSnapshotUpdates(
        executor: ScheduledExecutorService
    ) {

        executor.scheduleWithFixedDelay(

            {

                try {

                    // Güncel ağ durumunu ekrana aktar.
                    publishSnapshot(executor)

                } catch (e: Exception) {

                    // Bir güncelleme hatası nedeniyle
                    // zamanlayıcının tamamen durmasını engelle.
                    Log.e(
                        "MultiHopNode",
                        "Snapshot update failed",
                        e
                    )
                }
            },

            // İlk güncelleme beklemeden gerçekleştirilsin.
            0L,

            // Güncellemeler arasında 1000 ms bekle.
            1000L,

            // Zaman birimi milisaniye.
            TimeUnit.MILLISECONDS
        )
    }

    companion object {

        private const val GATT_STARTUP_TIMEOUT_MS = 15_000L
    }
}