package com.bil499.multihopnetwork.neighbor

import android.os.SystemClock
import android.util.Log
import com.bil499.multihopnetwork.ble.BleConnectionState
import com.bil499.multihopnetwork.ble.PeerLinkTransport
import com.bil499.multihopnetwork.node.NodeIdentity
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.protocol.PacketCodec
import com.bil499.multihopnetwork.protocol.PacketType
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * Komşu keşfi.
 *
 * Hangi komşulara şu anda güvenle paket gönderilebileceğini belirler,
 * BLE bağlantılarını yönetir ve BLE adresi <-> node ID çevirisini
 * yapan tek yerdir.
 *
 * Bir komşu ancak:
 * - ona giden bağlantımız READY ise ve
 * - son 10 saniyede ondan HELLO almışsak
 * ACTIVE'dir.
 *
 * İŞ PARÇACIĞI KURALI:
 * Bütün fonksiyonlar ve zamanlayıcılar tek ağ iş parçacığında
 * (executor) çalışır. Bu yüzden tabloda kilit kullanılmaz.
 * BLE callback'lerini bu iş parçacığına MeshNode aktarır.
 */
class NeighborManager(
    private val myId: Int,
    private val transport: PeerLinkTransport,
    private val executor: ScheduledExecutorService,
    private val ignoredNodeIds: Set<Int> = emptySet(),
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val random: Random = Random.Default,
    private val log: (String) -> Unit = { Log.d(TAG, it) }
) : NeighborDirectory {

    /*
     * Tablonun bir satırı. Yalnız bu sınıfın içinde değiştirilir.
     * Dışarıya Neighbor kopyası verilir.
     */
    private class Entry(
        val nodeId: Int,
        var lastSeenAt: Long
    ) {
        var sendAddress: String? = null
        var receiveAddress: String? = null

        // Üstel ortalama. Taramada hiç görülmediyse null.
        var rssi: Double? = null

        var linkReady = false

        // Bağlantı READY olduğu an. Takılı bağlantı kontrolü için.
        var linkReadyAt: Long? = null

        // connect() çağrıldı, READY veya DISCONNECTED henüz gelmedi.
        var connectRequestedAt: Long? = null

        // Bağlantı isteği BLE scheduler içerisinde sıra bekliyor.
        var connectionQueued = false

        // Number of consecutive connection failures.
        var consecutiveFailures = 0

        // Earliest time at which another connection may be requested.
        var nextConnectAt = 0L

        var lastHelloAt: Long? = null

        // INACTIVE ile DISCOVERED/CONNECTED'ı ayırmak için.
        var everActive = false

        var state = NeighborState.DISCOVERED

        // Son "eklendi" veya "güncellendi" bildirimindeki değerler.
        var notifiedRssi: Int? = null
        var notifiedSendAddress: String? = null
        var notifiedReceiveAddress: String? = null
        var notifiedAt = 0L
    }

    private val entries = mutableMapOf<Int, Entry>()
    private val listeners = mutableListOf<NeighborListener>()

    private var running = false
    private var helloTask: ScheduledFuture<*>? = null
    private var checkTask: ScheduledFuture<*>? = null

    /*
     * HELLO gönderimini ve tablo kontrolünü başlatır.
     */
    fun start() {

        if (running) {
            return
        }

        running = true
        scheduleNextHello()

        checkTask = executor.scheduleAtFixedRate(
            Runnable { checkTable() },
            CHECK_INTERVAL_MS,
            CHECK_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )

        log("Started, my ID ${Packet.idToHex(myId)}")
    }

    /*
     * Zamanlayıcıları durdurur, bütün bağlantıları kapatır
     * ve tabloyu boşaltır. ACTIVE komşular için
     * "kayboldu" bildirimi yapılır.
     */
    fun stop() {

        if (!running) {
            return
        }

        running = false
        helloTask?.cancel(false)
        checkTask?.cancel(false)
        helloTask = null
        checkTask = null

        for (entry in entries.values.toList()) {

            if (entry.state == NeighborState.ACTIVE) {
                notifyLost(entry.nodeId)
            }

            closeLink(entry)
        }

        entries.clear()
        log("Stopped")
    }

    /*
     * Taramada node ID'si okunabilen bir cihaz bulundu.
     */
    fun onPeerDiscovered(address: String, rssi: Int, nodeId: Int) {

        if (!accepts(nodeId)) {
            return
        }

        val time = now()
        val entry = entryFor(nodeId, time)

        /*
         * Bağlantı varken veya bağlanma sürerken adresi değiştirmiyoruz.
         * Adres değişikliği, bağlantı koptuktan sonraki taramada uygulanır.
         */
        if (entry.sendAddress != address &&
            !entry.linkReady &&
            entry.connectRequestedAt == null
        ) {
            releaseSendAddress(address, except = entry)
            entry.sendAddress = address
        }

        entry.rssi = entry.rssi
            ?.let { RSSI_WEIGHT * rssi + (1 - RSSI_WEIGHT) * it }
            ?: rssi.toDouble()

        entry.lastSeenAt = time

        connectIfNeeded(entry, time)
        updateState(entry, time)
    }

    /*
     * Bizim açtığımız bir bağlantının durumu değişti.
     */

    fun onPeerStateChanged(
        address: String,
        state: BleConnectionState
    ) {

        val entry = entries.values.firstOrNull {
            it.sendAddress == address
        }

        if (entry == null) {
            log("State $state for unknown address $address ignored")
            return
        }

        val time = now()

        when (state) {

            BleConnectionState.QUEUED -> {

                if (!entry.linkReady &&
                    entry.connectRequestedAt != null
                ) {
                    entry.connectionQueued = true
                }

                return
            }

            BleConnectionState.CONNECTING -> {

                if (entry.connectionQueued) {

                    entry.connectionQueued = false

                    // Timeout starts when the actual attempt begins.
                    entry.connectRequestedAt = time
                }

                return
            }

            BleConnectionState.CONNECTED -> return


            BleConnectionState.READY -> {

                entry.linkReady = true
                entry.linkReadyAt = time
                entry.connectRequestedAt = null
                entry.connectionQueued = false

                resetConnectionBackoff(entry)

                // Send HELLO immediately.
                sendHello(address)
            }

            BleConnectionState.DISCONNECTED -> {

                val hadConnection =
                    entry.linkReady ||
                            entry.connectRequestedAt != null

                // Ignore duplicate disconnection notifications.
                if (!hadConnection) {
                    return
                }

                entry.linkReady = false
                entry.linkReadyAt = null
                entry.connectRequestedAt = null
                entry.connectionQueued = false

                recordConnectionFailure(entry, time)
            }
        }

        updateState(entry, time)
    }

    override fun onHelloReceived(packet: Packet, fromAddress: String) {

        if (packet.type != PacketType.HELLO) {
            return
        }

        if (!accepts(packet.source)) {
            return
        }

        val time = now()
        val entry = entryFor(packet.source, time)

        if (entry.receiveAddress != fromAddress) {
            releaseReceiveAddress(fromAddress, except = entry)
            entry.receiveAddress = fromAddress
        }

        entry.lastHelloAt = time
        entry.lastSeenAt = time

        updateState(entry, time)
    }

    override fun isActive(nodeId: Int): Boolean {
        return entries[nodeId]?.state == NeighborState.ACTIVE
    }

    override fun activeNeighbors(): List<Neighbor> {
        return entries.values
            .filter { it.state == NeighborState.ACTIVE }
            .sortedBy { it.nodeId }
            .map { it.toNeighbor() }
    }

    override fun nodeIdOf(address: String): Int? {
        return entries.values.firstOrNull {
            it.sendAddress == address || it.receiveAddress == address
        }?.nodeId
    }

    override fun sendAddressOf(nodeId: Int): String? {
        val entry = entries[nodeId] ?: return null

        return if (entry.state == NeighborState.ACTIVE) {
            entry.sendAddress
        } else {
            null
        }
    }

    override fun addListener(listener: NeighborListener) {
        listeners.add(listener)
    }

    /*
     * Ekran için bütün satırların kopyaları, nodeId sırasıyla.
     */
    fun snapshot(): List<Neighbor> {
        return entries.values
            .sortedBy { it.nodeId }
            .map { it.toNeighbor() }
    }

    /*
     * Bağlantısı READY olan her komşuya bir HELLO gönderir.
     * Normalde zamanlayıcı çağırır; testler doğrudan çağırabilir.
     */
    internal fun sendHelloRound() {
        for (entry in entries.values) {
            val address = entry.sendAddress

            if (entry.linkReady && address != null) {
                sendHello(address)
            }
        }
    }

    /*
     * Zaman aşımlarını uygular. Saniyede bir çağrılır.
     */
    internal fun checkTable() {

        val time = now()

        for (entry in entries.values.toList()) {

            val address = entry.sendAddress

            /*
             * Bağlantı 15 saniyede READY olmadıysa (ör. servis keşfi
             * başarısız) kapat. BLE katmanı kayıtlı bir adrese ikinci kez
             * bağlanmadığı için kapatmazsak bir daha hiç bağlanamayız.
             */

            val requestedAt = entry.connectRequestedAt

            if (requestedAt != null &&
                !entry.connectionQueued &&
                address != null &&
                time - requestedAt >= CONNECT_TIMEOUT_MS
            ) {
                log(
                    "Connection to ${hex(entry)} " +
                            "not READY in time, closing"
                )

                entry.connectRequestedAt = null
                entry.connectionQueued = false

                recordConnectionFailure(entry, time)

                transport.disconnect(address)
            }

            /*
             * Bağlantı READY ama 30 saniyedir HELLO gelmiyor.
             * Bağlantıyı kapatıp bir sonraki taramada yeniden kuruyoruz.
             * DISCONNECTED bildirimini beklemeden kapalı sayıyoruz;
             * yoksa her saniye yeniden disconnect çağrılırdı.
             */
            // Son HELLO veya bağlantının READY olduğu an, hangisi yeniyse.

            val quietSince = listOfNotNull(
                entry.lastHelloAt,
                entry.linkReadyAt
            ).maxOrNull()

            if (entry.linkReady &&
                address != null &&
                quietSince != null &&
                time - quietSince >= REMOVE_TIMEOUT_MS
            ) {
                log("Link to ${hex(entry)} silent, closing")

                entry.linkReady = false
                entry.linkReadyAt = null

                recordConnectionFailure(entry, time)

                transport.disconnect(address)
            }

            // 30 saniyedir hiç haber yok: satırı sil.
            if (time - entry.lastSeenAt >= REMOVE_TIMEOUT_MS) {

                if (entry.state == NeighborState.ACTIVE) {
                    notifyLost(entry.nodeId)
                }

                closeLink(entry)
                entries.remove(entry.nodeId)
                log("Removed ${hex(entry)}")
                continue
            }

            updateState(entry, time)
        }
    }

    private fun scheduleNextHello() {

        val delay = HELLO_INTERVAL_MS +
                random.nextLong(-HELLO_JITTER_MS, HELLO_JITTER_MS + 1)

        helloTask = executor.schedule(
            Runnable {
                if (running) {
                    sendHelloRound()
                    scheduleNextHello()
                }
            },
            delay,
            TimeUnit.MILLISECONDS
        )
    }

    private fun sendHello(address: String) {

        val bytes = PacketCodec.serialize(Packet.hello(myId))

        if (!transport.sendBytesTo(address, bytes)) {
            log("HELLO to $address could not be queued")
        }
    }

    private fun recordConnectionFailure(
        entry: Entry,
        time: Long
    ) {
        entry.consecutiveFailures =
            (entry.consecutiveFailures + 1)
                .coerceAtMost(MAX_FAILURE_COUNT)

        val exponent = entry.consecutiveFailures - 1

        val delay = (
                RETRY_INITIAL_DELAY_MS * (1L shl exponent)
                ).coerceAtMost(RETRY_MAX_DELAY_MS)

        val jitter = random.nextLong(
            0L,
            RETRY_JITTER_MS + 1
        )

        val retryDelay = delay + jitter

        entry.nextConnectAt = time + retryDelay

        log(
            "Retry backoff for ${hex(entry)}: " +
                    "${retryDelay}ms, " +
                    "failure level=${entry.consecutiveFailures}"
        )
    }

    private fun resetConnectionBackoff(entry: Entry) {
        entry.consecutiveFailures = 0
        entry.nextConnectAt = 0L
    }

    /*
     * Bağlantı yoksa ve bağlanma denemesi sürmüyorsa bağlan.
     */


    private fun connectIfNeeded(entry: Entry, time: Long) {

        val address = entry.sendAddress ?: return

        if (entry.linkReady ||
            entry.connectRequestedAt != null
        ) {
            return
        }

        // Do not reconnect before the backoff expires.
        if (time < entry.nextConnectAt) {
            return
        }

        entry.connectionQueued = false
        entry.connectRequestedAt = time

        log("Connecting to ${hex(entry)} at $address")

        transport.connect(address)
    }

    /*
     * Komşunun durumunu yeniden hesaplar ve gerekirse bildirir.
     */
    private fun updateState(entry: Entry, time: Long) {

        val helloFresh = entry.lastHelloAt
            ?.let { time - it < INACTIVE_TIMEOUT_MS }
            ?: false

        val newState = when {
            entry.linkReady && helloFresh -> NeighborState.ACTIVE
            entry.everActive -> NeighborState.INACTIVE
            entry.linkReady -> NeighborState.CONNECTED
            else -> NeighborState.DISCOVERED
        }

        val oldState = entry.state
        entry.state = newState

        if (newState == NeighborState.ACTIVE) {
            entry.everActive = true
        }

        when {
            oldState != NeighborState.ACTIVE && newState == NeighborState.ACTIVE -> {
                log("Neighbor ${hex(entry)} ACTIVE")
                rememberNotified(entry, time)
                val neighbor = entry.toNeighbor()
                listeners.forEach { it.onNeighborAdded(neighbor) }
            }

            oldState == NeighborState.ACTIVE && newState != NeighborState.ACTIVE -> {
                log("Neighbor ${hex(entry)} $newState")
                notifyLost(entry.nodeId)
            }

            newState == NeighborState.ACTIVE && hasNoticeableChange(entry, time) -> {
                rememberNotified(entry, time)
                val neighbor = entry.toNeighbor()
                listeners.forEach { it.onNeighborUpdated(neighbor) }
            }
        }
    }

    private fun hasNoticeableChange(entry: Entry, time: Long): Boolean {

        if (time - entry.notifiedAt < UPDATE_MIN_INTERVAL_MS) {
            return false
        }

        val rssi = entry.rssi?.roundToInt()
        val notifiedRssi = entry.notifiedRssi

        val rssiChanged = when {
            rssi == null -> false
            notifiedRssi == null -> true
            else -> abs(rssi - notifiedRssi) > RSSI_UPDATE_THRESHOLD
        }

        return rssiChanged ||
                entry.sendAddress != entry.notifiedSendAddress ||
                entry.receiveAddress != entry.notifiedReceiveAddress
    }

    private fun rememberNotified(entry: Entry, time: Long) {
        entry.notifiedRssi = entry.rssi?.roundToInt()
        entry.notifiedSendAddress = entry.sendAddress
        entry.notifiedReceiveAddress = entry.receiveAddress
        entry.notifiedAt = time
    }

    private fun notifyLost(nodeId: Int) {
        listeners.forEach { it.onNeighborLost(nodeId) }
    }

    /*
     * Açık veya açılmakta olan bağlantıyı kapatır.
     */


    private fun closeLink(entry: Entry) {

        val address = entry.sendAddress ?: return

        val shouldDisconnect =
            entry.linkReady ||
                    entry.connectRequestedAt != null

        entry.linkReady = false
        entry.linkReadyAt = null
        entry.connectRequestedAt = null
        entry.connectionQueued = false

        if (shouldDisconnect) {
            transport.disconnect(address)
        }
    }

    /*
     * Bir adres artık başka bir node ID'ye ait (ör. uygulama yeniden
     * yüklendi ve telefon yeni bir kimlik aldı). Eski satırdan adresi
     * kaldırıyoruz ki aynı adres iki komşuda birden görünmesin.
     */
    private fun releaseSendAddress(address: String, except: Entry) {

        val time = now()

        for (other in entries.values) {
            if (other !== except && other.sendAddress == address) {
                other.sendAddress = null
                other.linkReady = false
                other.linkReadyAt = null
                other.connectRequestedAt = null
                other.connectionQueued = false

                updateState(other, time)
            }
        }
    }

    private fun releaseReceiveAddress(address: String, except: Entry) {
        for (other in entries.values) {
            if (other !== except && other.receiveAddress == address) {
                other.receiveAddress = null
            }
        }
    }

    private fun accepts(nodeId: Int): Boolean {
        return NodeIdentity.isValid(nodeId) &&
                nodeId != myId &&
                nodeId !in ignoredNodeIds
    }

    private fun entryFor(nodeId: Int, time: Long): Entry {
        return entries.getOrPut(nodeId) {
            log("New neighbor ${Packet.idToHex(nodeId)}")
            Entry(nodeId, time)
        }
    }

    private fun hex(entry: Entry): String = Packet.idToHex(entry.nodeId)

    private fun Entry.toNeighbor(): Neighbor {
        return Neighbor(
            nodeId = nodeId,
            sendAddress = sendAddress,
            receiveAddress = receiveAddress,
            rssi = rssi?.roundToInt(),
            linkReady = linkReady,
            lastHelloAt = lastHelloAt,
            lastSeenAt = lastSeenAt,
            state = state
        )
    }

    companion object {

        private const val TAG = "MultiHopNeighbor"

        const val HELLO_INTERVAL_MS = 3_000L
        const val HELLO_JITTER_MS = 500L

        // Son HELLO'dan bu kadar sonra ACTIVE -> INACTIVE.
        const val INACTIVE_TIMEOUT_MS = 10_000L

        // Son haberden bu kadar sonra satır silinir.
        const val REMOVE_TIMEOUT_MS = 30_000L

        const val CHECK_INTERVAL_MS = 1_000L

        // connect() sonrası READY için beklenen en uzun süre.
        const val CONNECT_TIMEOUT_MS = 15_000L

        // RSSI ortalaması: yeni = 0,3 x ölçüm + 0,7 x eski.
        const val RSSI_WEIGHT = 0.3

        // Bu kadar dBm'den büyük RSSI değişimi "güncellendi" bildirir.
        const val RSSI_UPDATE_THRESHOLD = 3

        const val UPDATE_MIN_INTERVAL_MS = 1_000L

        const val RETRY_INITIAL_DELAY_MS = 1_000L
        const val RETRY_MAX_DELAY_MS = 16_000L
        const val RETRY_JITTER_MS = 500L

        private const val MAX_FAILURE_COUNT = 5
    }
}