package com.bil499.multihopnetwork.ui

import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.neighbor.Neighbor
import com.bil499.multihopnetwork.neighbor.NeighborState
import com.bil499.multihopnetwork.routing.RouteEntry

/*
 * Ekranın çizdiği her şey. Compose ekranları yalnız bunu okur;
 * ağa doğrudan dokunmaz.
 */
data class MeshUiState(
    val myId: Int,
    val myName: String,
    val myHex: String,
    val myAlias: String?,

    // İzinler verilmedi: ekran açıklama ve tekrar deneme düğmesi gösterir.
    val permissionsMissing: Boolean,

    // Telefonun Bluetooth'u açık mı; kullanıcı ağa bağlı kalmak istiyor mu.
    val bluetoothOn: Boolean,
    val networkEnabled: Boolean,

    val running: Boolean,

    // Komşular önce, sonra uzaktakiler, sonra görünmeyenler.
    val devices: List<DeviceUi>,

    // Açık sohbet ve mesajları (eskiden yeniye).
    val selectedId: Int?,
    val conversation: List<ChatMessage>,
    val totalUnread: Int,

    // Bütün sohbetlerin mesajları, yeniden eskiye (Debug için).
    val allMessages: List<ChatMessage>,

    // Sohbet ekranında hop gibi teknik ayrıntılar da gösterilsin mi.
    val showDebugDetails: Boolean,

    // Demo modu.
    val appliedFilter: Set<Int>,
    val pendingFilter: Set<Int>,

    // Geliştirici paneli için ham tablolar.
    val rawNeighbors: List<Neighbor>,
    val routes: List<RouteEntry>,
    val sentCount: Int,
    val deliveredCount: Int,
    val failedCount: Int,
    val receivedCount: Int
) {
    val filterDirty: Boolean get() = appliedFilter != pendingFilter

    /*
     * Ağ neden çalışmıyor: kullanıcıya gösterilecek kısa açıklama.
     * Ağ çalışıyorsa null.
     */
    val offlineReason: String?
        get() = when {
            running -> null
            !bluetoothOn -> "Bluetooth kapalı"
            !networkEnabled -> "Ağdan ayrıldın"
            else -> "Ağa bağlanılıyor..."
        }

    val activeNeighborCount: Int
        get() = devices.count { it.neighborState == NeighborState.ACTIVE }

    val remoteCount: Int
        get() = devices.count { it.kind == DeviceKind.REMOTE }

    /*
     * Sohbetler listesinin sırası: son mesajı en yeni olan üstte,
     * mesajı olmayanlarda önce ulaşılabilir olanlar, sonra isim sırası.
     */
    val chatList: List<DeviceUi>
        get() = devices.sortedWith(
            compareByDescending<DeviceUi> { it.lastMessageTime ?: Long.MIN_VALUE }
                .thenByDescending { it.reachable }
                .thenBy { it.name.lowercase() }
        )

    fun device(id: Int): DeviceUi? = devices.firstOrNull { it.id == id }

    companion object {

        fun initial(myId: Int, myHex: String, myAlias: String?) = MeshUiState(
            myId = myId,
            myName = myAlias ?: myHex,
            myHex = myHex,
            myAlias = myAlias,
            permissionsMissing = false,
            bluetoothOn = true,
            networkEnabled = true,
            running = false,
            devices = emptyList(),
            selectedId = null,
            conversation = emptyList(),
            totalUnread = 0,
            allMessages = emptyList(),
            showDebugDetails = false,
            appliedFilter = emptySet(),
            pendingFilter = emptySet(),
            rawNeighbors = emptyList(),
            routes = emptyList(),
            sentCount = 0,
            deliveredCount = 0,
            failedCount = 0,
            receivedCount = 0
        )
    }
}

/*
 * Bir cihazın bu telefondan görünüşü.
 *
 * NEIGHBOR: Komşu tablosunda (durumu neighborState'te).
 * REMOTE:   Komşu değil ama ona öğrenilmiş bir yol var.
 * OFFLINE:  Bu çalıştırmada görüldü ama şu an ulaşılamıyor.
 */
enum class DeviceKind { NEIGHBOR, REMOTE, OFFLINE }

data class DeviceUi(
    val id: Int,
    val hex: String,
    val alias: String?,
    val kind: DeviceKind,
    val neighborState: NeighborState?,
    val rssi: Int?,

    // Uzaktaki cihaz için: kaç hop, hangi komşu üzerinden.
    val hops: Int?,
    val viaId: Int?,
    val viaName: String?,

    // Demo modunda yok sayılıyor mu (uygulanan / tiklenen).
    val ignored: Boolean,
    val ignoredPending: Boolean,

    val unread: Int,

    // Kullanıcı bu cihaza isim verdi mi (rehberde kayıtlı mı).
    val saved: Boolean = alias != null,

    // Sohbetler listesindeki önizleme için son mesaj.
    val lastMessage: String? = null,
    val lastMessageOutgoing: Boolean = false,
    val lastMessageTime: Long? = null
) {
    // İsim verilmişse isim, yoksa ID.
    val name: String get() = alias ?: hex

    // Mesaj gönderilebilir mi (yoksa flooding ile şansını dener).
    val reachable: Boolean
        get() = neighborState == NeighborState.ACTIVE || kind == DeviceKind.REMOTE
}

/*
 * Sohbetteki bir mesaj.
 * Giden mesajda status, gelen mesajda hops doludur.
 */
data class ChatMessage(
    val key: String,

    // Sohbetin karşı tarafı: giden mesajda hedef, gelende kaynak.
    val peerId: Int,

    val outgoing: Boolean,
    val text: String,
    val status: DeliveryStatus?,

    /*
     * Gelen mesajın geçtiği bağlantı (hop) sayısı. Doğrudan komşudan
     * gelen mesaj 1 hop; bir aracı üzerinden gelen 2 hop.
     * Haritadaki ve yol tablosundaki hop sayısıyla aynı ölçüdür.
     */
    val hops: Int?,

    // Mesajın ekranda ilk görüldüğü duvar saati (ms).
    val wallTime: Long
)
