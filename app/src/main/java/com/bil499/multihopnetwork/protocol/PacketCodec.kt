package com.bil499.multihopnetwork.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Packet <-> ByteArray dönüşümünü yapar.
 *
 * BLE katmanı sadece ByteArray taşıyabilir:
 * - Göndermeden önce: serialize(packet) -> transport.sendBytesTo(address, bytes)
 * - Alınca: onBytesReceivedFromPeer -> deserialize(bytes)
 *
 * Paket formatı (v1), toplam 20 byte header + payload:
 *
 * | Byte  | Alan          | Boyut |
 * |-------|---------------|-------|
 * | 0     | version       | 1     |
 * | 1     | type          | 1     |
 * | 2     | ttl           | 1     |
 * | 3     | hopCount      | 1     |
 * | 4-7   | packetId      | 4     |
 * | 8-11  | source        | 4     |
 * | 12-15 | destination   | 4     |
 * | 16    | fragmentIndex | 1     |  (bu sürümde her zaman 0)
 * | 17    | fragmentCount | 1     |  (bu sürümde her zaman 1)
 * | 18-19 | payloadLength | 2     |
 * | 20... | payload       | değişken |
 *
 * Tüm sayılar big-endian (en anlamlı byte önce) yazılır.
 */
object PacketCodec {

    /*
     * Packet nesnesini BLE ile gönderilebilecek ByteArray'e çevirir.
     *
     * Packet sınıfı zaten payload boyutunu sınırladığı için
     * sonuç hiçbir zaman MAX_PACKET_SIZE'ı geçmez.
     */
    fun serialize(packet: Packet): ByteArray {

        val buffer = ByteBuffer
            .allocate(Packet.HEADER_SIZE + packet.payload.size)
            .order(ByteOrder.BIG_ENDIAN)

        buffer.put(Packet.PROTOCOL_VERSION.toByte())
        buffer.put(packet.type.code)
        buffer.put(packet.ttl.toByte())
        buffer.put(packet.hopCount.toByte())
        buffer.putInt(packet.packetId)
        buffer.putInt(packet.source)
        buffer.putInt(packet.destination)
        buffer.put(packet.fragmentIndex.toByte())
        buffer.put(packet.fragmentCount.toByte())
        buffer.putShort(packet.payload.size.toShort())
        buffer.put(packet.payload)

        return buffer.array()
    }

    /*
     * BLE'den gelen ByteArray'i tekrar Packet nesnesine çevirir.
     *
     * Veri bozuk, eksik veya bizim formatımızda değilse
     * uygulamayı çökertmek yerine null döner.
     * (Örneğin eski test kodundan gelen düz "Hello" metni.)
     */
    fun deserialize(bytes: ByteArray): Packet? {

        // 1) Header'ı okuyabilecek kadar veri var mı?
        if (bytes.size < Packet.HEADER_SIZE) return null

        // 2) BLE'nin taşıyabileceğinden büyük olamaz.
        if (bytes.size > Packet.MAX_PACKET_SIZE) return null

        val buffer = ByteBuffer
            .wrap(bytes)
            .order(ByteOrder.BIG_ENDIAN)

        // 3) Sürüm bizim sürümümüz mü?
        // "and 0xFF": byte'ı 0-255 arası pozitif sayı olarak okur.
        val version = buffer.get().toInt() and 0xFF
        if (version != Packet.PROTOCOL_VERSION) return null

        // 4) Paket türü tanıdığımız bir tür mü?
        val type = PacketType.fromCode(buffer.get()) ?: return null

        val ttl = buffer.get().toInt() and 0xFF
        val hopCount = buffer.get().toInt() and 0xFF
        val packetId = buffer.getInt()
        val source = buffer.getInt()
        val destination = buffer.getInt()
        val fragmentIndex = buffer.get().toInt() and 0xFF
        val fragmentCount = buffer.get().toInt() and 0xFF
        val payloadLength = buffer.getShort().toInt() and 0xFFFF

        // 5) Header'da yazan uzunluk, gerçekte kalan veriyle aynı mı?
        if (payloadLength != buffer.remaining()) return null

        val payload = ByteArray(payloadLength)
        buffer.get(payload)

        // 6) Packet kendi kurallarını kontrol eder (parça alanları vb.).
        // Kural bozuksa exception yerine null dönüyoruz.
        return try {
            Packet(
                type = type,
                packetId = packetId,
                source = source,
                destination = destination,
                ttl = ttl,
                hopCount = hopCount,
                fragmentIndex = fragmentIndex,
                fragmentCount = fragmentCount,
                payload = payload
            )
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
