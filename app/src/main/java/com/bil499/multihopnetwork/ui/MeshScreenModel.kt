package com.bil499.multihopnetwork.ui

import com.bil499.multihopnetwork.MeshConfig
import com.bil499.multihopnetwork.MeshSnapshot
import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.neighbor.NeighborState
import com.bil499.multihopnetwork.protocol.Packet

/*
 * Ekranın beyni.
 *
 * MeshNode'dan saniyede bir gelen MeshSnapshot'ı ekranın çizdiği
 * MeshUiState'e çevirir; kullanıcının işlemlerini (mesaj, isim,
 * demo filtresi) uygular.
 *
 * Android'e bağımlı değildir: ağ, bildirim ve saat dışarıdan verilir;
 * bu yüzden unit test ile denenebilir.
 *
 * Bütün fonksiyonlar ana iş parçacığından çağrılmalıdır.
 */
class MeshScreenModel(
    private val myId: Int,
    private val aliasBook: AliasBook,
    private val network: NetworkControl,
    private val notify: (String) -> Unit,
    private val elapsedNow: () -> Long,
    private val wallNow: () -> Long
) {

    // MeshNode'un modele açılan kısmı.
    interface NetworkControl {
        fun start(config: MeshConfig)
        fun stop()
        fun send(destination: Int, text: String)
    }

    var onStateChanged: ((MeshUiState) -> Unit)? = null

    var state: MeshUiState = MeshUiState.initial(
        myId,
        Packet.idToHex(myId),
        aliasBook.aliasOf(myId)
    )
        private set

    private var latestSnapshot: MeshSnapshot? = null
    private var permissionsGranted = false

    // İzin sorusu en az bir kez cevaplandı mı.
    private var permissionsAsked = false

    /*
     * Bu çalıştırmada görülen bütün cihazlar. Yok sayılan bir cihaz
     * komşu tablosuna hiç girmediği için burada ayrıca tutulur.
     */
    private val knownDevices = mutableSetOf<Int>()

    /*
     * Mesaj geçmişi. Ağ yeniden başlatılınca MeshNode kendi listelerini
     * sıfırlar; sohbetler kaybolmasın diye burada birikir.
     */
    private val outgoing = linkedMapOf<Int, OutgoingEntry>()
    private val received = linkedMapOf<String, ReceivedEntry>()
    private val unread = mutableMapOf<Int, Int>()

    private var selectedId: Int? = null
    private var conversationVisible = false
    private var showDebugDetails = false

    private var appliedFilter = emptySet<Int>()
    private val pendingFilter = mutableSetOf<Int>()
    private var restartPending = false
    private var lastRestartAt: Long? = null

    private data class OutgoingEntry(
        val packetId: Int,
        val destination: Int,
        val text: String,
        val status: DeliveryStatus,
        val wallTime: Long
    )

    private data class ReceivedEntry(
        val key: String,
        val source: Int,
        val text: String,
        val hops: Int,
        val wallTime: Long
    )

    init {
        knownDevices.addAll(aliasBook.namedIds())
        knownDevices.remove(myId)
        publish()
    }

    // --- Ağdan gelenler ---

    fun onPermissionsResult(granted: Boolean) {
        permissionsAsked = true
        permissionsGranted = granted
        if (granted) {
            network.start(MeshConfig(ignoredNodeIds = appliedFilter))
        }
        publish()
    }

    fun onSnapshot(snapshot: MeshSnapshot) {

        latestSnapshot = snapshot

        // Filtre için durdurulan ağ durdu: yeni ayarla başlat.
        if (restartPending && !snapshot.running) {
            restartPending = false
            network.start(MeshConfig(ignoredNodeIds = appliedFilter))
        }

        knownDevices.addAll(snapshot.neighbors.map { it.nodeId })
        knownDevices.addAll(snapshot.knownDestinations)
        knownDevices.addAll(snapshot.routes.map { it.destination })
        knownDevices.addAll(snapshot.received.map { it.source })
        knownDevices.addAll(snapshot.outgoing.map { it.destination })
        knownDevices.remove(myId)

        mergeMessages(snapshot)
        publish()
    }

    private fun mergeMessages(snapshot: MeshSnapshot) {

        val now = wallNow()

        for (message in snapshot.outgoing) {
            val old = outgoing[message.packetId]
            outgoing[message.packetId] = OutgoingEntry(
                packetId = message.packetId,
                destination = message.destination,
                text = message.text,
                status = message.status,
                wallTime = old?.wallTime ?: now
            )
        }

        for (message in snapshot.received) {

            // receivedAt aynı çalıştırmada tektir; kaynakla birlikte anahtar.
            val key = "${message.source}:${message.receivedAt}"
            if (key in received) continue

            /*
             * Paketteki hopCount yolda kaç kez aktarıldığını sayar
             * (doğrudan gelen pakette 0). Ekranda her yerde bağlantı
             * sayısı (hop) gösterildiği için 1 ekliyoruz.
             */
            val hops = message.hopCount + 1
            received[key] = ReceivedEntry(key, message.source, message.text, hops, now)

            val beingRead = conversationVisible && selectedId == message.source
            if (!beingRead) {
                unread[message.source] = (unread[message.source] ?: 0) + 1
            }
        }
    }

    // --- Kullanıcı işlemleri ---

    fun selectConversation(id: Int?) {
        selectedId = id
        if (id != null && conversationVisible) unread.remove(id)
        publish()
    }

    // Mesajlar sekmesi görünür olunca açık sohbetin okunmamışları silinir.
    fun setConversationVisible(visible: Boolean) {
        conversationVisible = visible
        val id = selectedId
        if (visible && id != null) unread.remove(id)
        publish()
    }

    /*
     * Açık sohbete mesaj gönderir. Başarılıysa true döner;
     * ekran o zaman yazı kutusunu temizler.
     */
    fun send(text: String): Boolean {

        val destination = selectedId ?: run {
            notify("Önce bir cihaz seç")
            return false
        }

        return sendTo(destination, text)
    }

    /*
     * Belirli bir cihaza mesaj gönderir (Debug'daki test gönderimi de
     * bunu kullanır). Başarılıysa true döner.
     */
    fun sendTo(destination: Int, text: String): Boolean {

        if (!InputRules.isMessageValid(text)) {
            notify("Mesaj boş olamaz ve en fazla ${Packet.MAX_TEXT_SIZE} byte olabilir")
            return false
        }

        if (latestSnapshot?.running != true) {
            notify("Ağ çalışmıyor")
            return false
        }

        network.send(destination, text.trim())
        return true
    }

    fun setAlias(id: Int, text: String) {
        aliasBook.set(id, text)
        publish()
    }

    /*
     * Rehbere elle kişi ekler: telefon numarasını kaydetmek gibi.
     * Cihaz hiç görülmemiş olsa da listeye girer; mesaj gönderilirse
     * ağa taşırılarak ulaştırılmaya çalışılır.
     *
     * Başarılıysa null, değilse kullanıcıya gösterilecek hata döner.
     */
    fun addContact(idText: String, name: String): String? {

        val id = InputRules.parseNodeId(idText, myId)
            ?: return if (idText.trim().equals(Packet.idToHex(myId), ignoreCase = true)) {
                "Bu, bu telefonun kendi ID'si"
            } else {
                "ID 8 haneli olmalı ve yalnız 0-9, A-F içermeli (ör. 0B0B0B0B)"
            }

        val alias = AliasBook.normalize(name) ?: return "İsim boş olamaz"

        aliasBook.set(id, alias)
        knownDevices.add(id)
        publish()
        return null
    }

    /*
     * Kişiyi rehberden siler. Cihaz o an ağda görünüyorsa
     * ID'siyle listede kalmaya devam eder.
     */
    fun removeContact(id: Int) {

        aliasBook.set(id, "")

        val inNetwork = latestSnapshot?.let { snapshot ->
            snapshot.neighbors.any { it.nodeId == id } || snapshot.routes.any { it.destination == id }
        } ?: false

        val hasMessages = outgoing.values.any { it.destination == id } ||
                received.values.any { it.source == id }

        if (!inNetwork && !hasMessages) {
            knownDevices.remove(id)
            if (selectedId == id) selectedId = null
        }

        publish()
    }

    fun setDebugDetails(enabled: Boolean) {
        showDebugDetails = enabled
        publish()
    }

    fun setIgnored(id: Int, ignored: Boolean) {
        if (ignored) pendingFilter.add(id) else pendingFilter.remove(id)
        publish()
    }

    fun applyFilter() {

        val wanted = pendingFilter.toSet()
        val running = latestSnapshot?.running == true

        if (wanted == appliedFilter && running) {
            notify("Filtre zaten uygulanmış")
            return
        }

        val now = elapsedNow()
        val last = lastRestartAt
        if (last != null && now - last < MIN_RESTART_INTERVAL_MS) {
            val waitSeconds = (MIN_RESTART_INTERVAL_MS - (now - last)) / 1000 + 1
            notify("Çok sık yeniden başlatma: $waitSeconds sn sonra tekrar dene")
            return
        }

        appliedFilter = wanted

        if (!permissionsGranted) {
            publish()
            return
        }

        lastRestartAt = now

        if (running) {
            // Ağ durunca onSnapshot yeni ayarla yeniden başlatır.
            restartPending = true
            network.stop()
            notify("Ağ yeni filtreyle yeniden başlatılıyor")
        } else {
            network.start(MeshConfig(ignoredNodeIds = appliedFilter))
        }

        publish()
    }

    fun clearFilter() {
        pendingFilter.clear()
        applyFilter()
    }

    // --- Ekran durumunun kurulması ---

    private fun publish() {
        state = buildState()
        onStateChanged?.invoke(state)
    }

    private fun buildState(): MeshUiState {

        val snapshot = latestSnapshot
        val neighbors = snapshot?.neighbors.orEmpty()
        val routes = snapshot?.routes.orEmpty()

        /*
         * Yok sayılan cihazlar komşu tablosuna girmez; isim verilen (elle
         * eklenen) cihazlar hiç görülmemiş olabilir. Hepsi listede kalsın.
         */
        knownDevices.addAll(appliedFilter)
        knownDevices.addAll(pendingFilter)
        knownDevices.addAll(aliasBook.namedIds())
        knownDevices.remove(myId)

        // Her cihazın son mesajı (sohbet listesindeki önizleme için).
        val lastSent = outgoing.values.groupBy { it.destination }.mapValues { it.value.last() }
        val lastGot = received.values.groupBy { it.source }.mapValues { it.value.last() }

        val devices = knownDevices.map { id ->

            val sent = lastSent[id]
            val got = lastGot[id]
            val lastIsOutgoing = sent != null && (got == null || sent.wallTime >= got.wallTime)

            val neighbor = neighbors.firstOrNull { it.nodeId == id }
            val route = routes.firstOrNull { it.destination == id && it.nextHop != id }

            val kind = when {
                neighbor?.state == NeighborState.ACTIVE -> DeviceKind.NEIGHBOR
                route != null -> DeviceKind.REMOTE
                neighbor != null -> DeviceKind.NEIGHBOR
                else -> DeviceKind.OFFLINE
            }

            DeviceUi(
                id = id,
                hex = Packet.idToHex(id),
                alias = aliasBook.aliasOf(id),
                kind = kind,
                neighborState = neighbor?.state,
                rssi = neighbor?.rssi,
                hops = if (kind == DeviceKind.REMOTE) route?.hopCount else null,
                viaId = if (kind == DeviceKind.REMOTE) route?.nextHop else null,
                viaName = if (kind == DeviceKind.REMOTE) route?.nextHop?.let { nameOf(it) } else null,
                ignored = id in appliedFilter,
                ignoredPending = id in pendingFilter,
                unread = unread[id] ?: 0,
                lastMessage = if (lastIsOutgoing) sent?.text else got?.text,
                lastMessageOutgoing = lastIsOutgoing,
                lastMessageTime = if (lastIsOutgoing) sent?.wallTime else got?.wallTime
            )
        }.sortedWith(
            compareBy<DeviceUi>(
                { deviceOrder(it) },
                { it.name.lowercase() }
            )
        )

        val selected = selectedId

        val allMessages = (
                outgoing.values.map {
                    ChatMessage("o${it.packetId}", it.destination, true, it.text, it.status, null, it.wallTime)
                } + received.values.map {
                    ChatMessage("i${it.key}", it.source, false, it.text, null, it.hops, it.wallTime)
                }
                ).sortedBy { it.wallTime }

        val conversation = if (selected == null) emptyList() else {
            allMessages.filter { it.peerId == selected }
        }

        val alias = aliasBook.aliasOf(myId)

        return MeshUiState(
            myId = myId,
            myName = alias ?: Packet.idToHex(myId),
            myHex = Packet.idToHex(myId),
            myAlias = alias,
            permissionsMissing = permissionsAsked && !permissionsGranted,
            running = snapshot?.running == true,
            devices = devices,
            selectedId = selected,
            conversation = conversation,
            totalUnread = unread.values.sum(),
            allMessages = allMessages.reversed(),
            showDebugDetails = showDebugDetails,
            appliedFilter = appliedFilter,
            pendingFilter = pendingFilter.toSet(),
            rawNeighbors = neighbors,
            routes = routes,
            sentCount = outgoing.size,
            deliveredCount = outgoing.values.count { it.status == DeliveryStatus.DELIVERED },
            failedCount = outgoing.values.count { it.status == DeliveryStatus.FAILED },
            receivedCount = received.size
        )
    }

    private fun nameOf(id: Int): String = aliasBook.aliasOf(id) ?: Packet.idToHex(id)

    private fun deviceOrder(device: DeviceUi): Int = when {
        device.neighborState == NeighborState.ACTIVE -> 0
        device.kind == DeviceKind.REMOTE -> 1
        device.kind == DeviceKind.NEIGHBOR -> 2
        else -> 3
    }

    companion object {

        // İki yeniden başlatma arasındaki en kısa süre. Android taramayı
        // 30 sn'de en fazla 5 kez başlatmaya izin verir.
        const val MIN_RESTART_INTERVAL_MS = 10_000L
    }
}
