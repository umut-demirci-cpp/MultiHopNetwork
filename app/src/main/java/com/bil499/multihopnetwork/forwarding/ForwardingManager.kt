package com.bil499.multihopnetwork.forwarding

import android.os.SystemClock
import android.util.Log
import com.bil499.multihopnetwork.ble.PeerPacketSender
import com.bil499.multihopnetwork.neighbor.NeighborDirectory
import com.bil499.multihopnetwork.node.NodeIdentity
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.protocol.PacketCodec
import com.bil499.multihopnetwork.protocol.PacketKey
import com.bil499.multihopnetwork.protocol.PacketType
import com.bil499.multihopnetwork.routing.RoutingManager
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/*
 * Paket dağıtma ve aktarma (Forwarding).
 *
 * BLE'den gelen her byte dizisinin girdiği tek kapıdır:
 * - Paketi çözer, HELLO'yu Neighbor Discovery'ye verir,
 * - Routing'e ters yolu öğretir,
 * - Tekrarları atar, hedef kendisiyse şifreyi çözüp teslim eder ve ACK döner,
 * - Başkasına aitse şifreli payload'a dokunmadan Routing'in seçtiği
 *   sonraki adıma iletir; yol yoksa geldiği komşu hariç aktif komşulara taşırır.
 *
 * İŞ PARÇACIĞI KURALI:
 * Bütün fonksiyonlar ve zamanlayıcılar tek ağ iş parçacığında
 * (executor) çalışır. Bu yüzden tabloda kilit kullanılmaz.
 */
class ForwardingManager(
    private val myId: Int,
    private val transport: PeerPacketSender,
    private val neighbors: NeighborDirectory,
    private val routing: RoutingManager,
    private val executor: ScheduledExecutorService,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val log: (String) -> Unit = { Log.d(TAG, it) }
) {

    // Tekrar önbelleği: eklenme sırasıyla (source, packetId) -> görülme zamanı
    private val seenCache = LinkedHashMap<PacketKey, Long>()

    // Gönderdiğimiz mesajların tablosu
    private val outgoing = mutableMapOf<Int, OutgoingMessage>()

    private val listeners = mutableListOf<ForwardingListener>()

    /*
     * MeshNode, onBytesReceivedFromPeer callback'inden ağ iş parçacığında çağırır.
     */
    fun onBytesReceived(fromAddress: String, data: ByteArray) {

        // 1. Paketi çöz; bozuksa at
        val packet = PacketCodec.deserialize(data) ?: return

        // 2. HELLO ise Neighbor Discovery'ye ver ve bitir; asla aktarılmaz
        if (packet.type == PacketType.HELLO) {
            neighbors.onHelloReceived(packet, fromAddress)
            return
        }

        // 3. Gönderen komşunun kimliğini bul; bilinmiyorsa veya filtredeyse at
        val prevHop = neighbors.nodeIdOf(fromAddress)
        if (prevHop == null) {
            log("Ignored packet from unknown/filtered address $fromAddress")
            return
        }

        // 4. Kendi paketimiz geri dönmüşse veya kaynak kimliği geçersizse at
        if (packet.source == myId || !NodeIdentity.isValid(packet.source)) {
            return
        }

        // 5. Broadcast DATA veya ACK bu sürümde desteklenmiyor, at
        if (packet.isBroadcast()) {
            return
        }

        // 6. Yol öğret (tekrar paketler için de yapılır; kararı Routing verir)
        routing.learn(
            destination = packet.source,
            nextHop = prevHop,
            hopCount = packet.hopCount + 1
        )

        // 7. Tekrar önbelleğinde varsa at; yoksa ekle
        if (isSeen(packet.key)) {
            log("Duplicate dropped: ${packet.key}")
            return
        }
        markSeen(packet.key)

        // 8. Hedef kendimizsek teslim et ve bitir
        if (packet.destination == myId) {
            handleLocalDelivery(packet)
            return
        }

        // 9. TTL <= 1 ise paketin ömrü bitmiştir, at
        if (packet.ttl <= 1) {
            log("TTL expired, dropped packet ${packet.packetId}")
            return
        }

        // 10. TTL azaltılmış ve hopCount artırılmış kopyayı geldiği komşu hariç ilet
        // (Şifreli payload olduğu gibi korunur; relay cihaz şifreyi çözmez)
        send(packet.forwarded(), exclude = prevHop)
    }

    /*
     * Ekranın MeshNode üzerinden çağırdığı mesaj gönderme fonksiyonu.
     * Dönen değer oluşturulan DATA paketinin packetId'sidir.
     */
    fun sendMessage(destination: Int, text: String): Int {

        require(NodeIdentity.isValid(destination) && destination != myId) {
            "Invalid destination ID: $destination"
        }

        // AES-GCM şifrelemesi 28 byte ek yük (nonce + tag) getirdiği için
        // düz metin sınırı Packet.MAX_TEXT_SIZE (196 byte) ile kontrol edilir.
        val textBytes = text.toByteArray(Charsets.UTF_8)
        require(textBytes.size <= Packet.MAX_TEXT_SIZE) {
            "Message exceeds ${Packet.MAX_TEXT_SIZE} bytes: ${textBytes.size}"
        }

        // Packet.data() metni otomatik olarak AES-256-GCM ile şifreler
        val packet = Packet.data(myId, destination, text)
        markSeen(packet.key)

        val message = OutgoingMessage(
            packetId = packet.packetId,
            destination = destination,
            text = text,
            status = DeliveryStatus.SENDING,
            sentAt = now()
        )
        outgoing[packet.packetId] = message
        notifyDeliveryStatus(packet.packetId, DeliveryStatus.SENDING)

        // 15 saniye içinde ACK gelmezse FAILED yap
        executor.schedule(
            Runnable { checkAckTimeout(packet.packetId) },
            ACK_TIMEOUT_MS,
            TimeUnit.MILLISECONDS
        )

        send(packet, exclude = null)
        return packet.packetId
    }

    /*
     * Ekran için giden mesajların değişmez kopyası.
     */
    fun outgoingMessages(): List<OutgoingMessage> {
        return outgoing.values.toList()
    }

    fun addListener(listener: ForwardingListener) {
        listeners.add(listener)
    }

    private fun handleLocalDelivery(packet: Packet) {
        when (packet.type) {
            PacketType.DATA -> {
                // AES-GCM şifresini çöz ve header mührünü doğrula.
                // Anahtar yanlışsa veya paket yolda bozulduysa null döner; atılır ve ACK dönülmez.
                val text = packet.messageText()
                if (text == null) {
                    log("Decryption/authentication failed for packet ${packet.packetId}, dropped")
                    return
                }

                log("DATA delivered from ${Packet.idToHex(packet.source)} (hops=${packet.hopCount})")
                listeners.forEach { it.onMessageReceived(packet.source, text, packet.hopCount) }

                // Kaynağa ACK gönder
                val ack = Packet.ack(
                    source = myId,
                    destination = packet.source,
                    ackedPacketId = packet.packetId
                )
                send(ack, exclude = null)
            }

            PacketType.ACK -> {
                val ackedId = packet.ackedPacketId() ?: return
                val current = outgoing[ackedId] ?: return

                if (current.status == DeliveryStatus.SENDING) {
                    outgoing[ackedId] = current.copy(status = DeliveryStatus.DELIVERED)
                    log("ACK received for packet $ackedId -> DELIVERED")
                    notifyDeliveryStatus(ackedId, DeliveryStatus.DELIVERED)
                }
            }

            PacketType.HELLO -> Unit
        }
    }

    /*
     * Tek hat veya taşırma (flooding) ile gönderim kuralı.
     */
    private fun send(packet: Packet, exclude: Int?) {
        val next = routing.nextHopFor(packet.destination)
        val nextAddress = if (next != null) neighbors.sendAddressOf(next) else null

        // Yol var, geldiği komşu değil ve adresi hazır: yalnız o komşuya gönder
        if (next != null && next != exclude && nextAddress != null) {
            val bytes = PacketCodec.serialize(packet)
            if (transport.sendBytesTo(nextAddress, bytes)) {
                log("Unicast packet ${packet.packetId} to ${Packet.idToHex(next)} ($nextAddress)")
                return
            }
        }

        // Yol yoksa, döngü riski varsa (next == exclude) veya gönderilemediyse: taşır
        val bytes = PacketCodec.serialize(packet)
        log("Flooding packet ${packet.packetId} (exclude=${exclude?.let { Packet.idToHex(it) } ?: "none"})")

        for (neighbor in neighbors.activeNeighbors()) {
            if (neighbor.nodeId == exclude) {
                continue
            }

            val address = neighbor.sendAddress ?: continue
            if (!transport.sendBytesTo(address, bytes)) {
                log("Flood send failed to ${Packet.idToHex(neighbor.nodeId)} ($address)")
            }
        }
    }

    private fun checkAckTimeout(packetId: Int) {
        val current = outgoing[packetId] ?: return
        if (current.status == DeliveryStatus.SENDING) {
            outgoing[packetId] = current.copy(status = DeliveryStatus.FAILED)
            log("ACK timeout for packet $packetId -> FAILED")
            notifyDeliveryStatus(packetId, DeliveryStatus.FAILED)
        }
    }

    private fun isSeen(key: PacketKey): Boolean {
        cleanSeenCache()
        return seenCache.containsKey(key)
    }

    private fun markSeen(key: PacketKey) {
        cleanSeenCache()
        if (seenCache.size >= MAX_SEEN_CACHE) {
            val oldest = seenCache.keys.first()
            seenCache.remove(oldest)
        }
        seenCache[key] = now()
    }

    private fun cleanSeenCache() {
        val cutoff = now() - SEEN_TIMEOUT_MS
        val iterator = seenCache.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value <= cutoff) {
                iterator.remove()
            } else {
                break
            }
        }
    }

    private fun notifyDeliveryStatus(packetId: Int, status: DeliveryStatus) {
        listeners.forEach { it.onDeliveryStatusChanged(packetId, status) }
    }

    companion object {
        private const val TAG = "MultiHopFwd"

        const val SEEN_TIMEOUT_MS = 60_000L
        const val MAX_SEEN_CACHE = 512
        const val ACK_TIMEOUT_MS = 15_000L
    }
}