package com.bil499.multihopnetwork.neighbor

import com.bil499.multihopnetwork.protocol.Packet

/*
 * Forwarding ve Routing'in komşu tablosundan istediği her şey.
 *
 * Bu modüller NeighborManager'ı doğrudan değil bu arayüzü kullanır.
 * Böylece testlerde sahte bir komşu tablosu verilebilir.
 *
 * Bütün fonksiyonlar ağ iş parçacığından çağrılmalıdır.
 */
interface NeighborDirectory {

    // Komşu şu anda ACTIVE mi?
    fun isActive(nodeId: Int): Boolean

    // ACTIVE komşuların kopyaları, nodeId sırasıyla.
    fun activeNeighbors(): List<Neighbor>

    // Bir BLE adresinin hangi komşuya ait olduğu.
    // sendAddress veya receiveAddress eşleşir. Bilinmiyorsa null.
    fun nodeIdOf(address: String): Int?

    // Komşuya paket göndermek için kullanılacak adres.
    // Yalnız ACTIVE komşu için döner, diğerleri için null.
    fun sendAddressOf(nodeId: Int): String?

    // Forwarding, gelen bir HELLO paketini buraya verir.
    fun onHelloReceived(packet: Packet, fromAddress: String)

    fun addListener(listener: NeighborListener)
}
