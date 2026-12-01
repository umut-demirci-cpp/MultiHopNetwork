package com.bil499.multihopnetwork.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.SecretKey
import kotlin.random.Random

/*
 * Bir paketi ağ genelinde benzersiz şekilde tanımlayan anahtar.
 *
 * Forwarding, tekrar engelleme önbelleğinde bu anahtarı kullanır:
 * aynı (source, packetId) ikilisi ikinci kez gelirse paket atılır.
 */
data class PacketKey(
    val source: Int,
    val packetId: Int
)

/*
 * Ağda dolaşan tek bir paketi temsil eder.
 *
 * Kargo benzetmesiyle:
 * - Header alanları (type, ttl, source, destination...) kutunun etiketi
 * - payload kutunun içindeki asıl mesaj
 *
 * Bu sınıf sadece verinin ŞEKLİNİ tanımlar.
 * ByteArray'e çevirme işini PacketCodec yapar.
 *
 * Paket türleri ve alanları:
 *
 * | Tür   | source           | destination       | ttl | payload                                   | Boyut           |
 * |-------|------------------|-------------------|-----|-------------------------------------------|-----------------|
 * | HELLO | Gönderenin ID'si | BROADCAST_ID      | 1   | Boş                                       | 20 byte         |
 * | DATA  | Mesajı yazan     | Hedef cihaz       | 5   | ŞİFRELİ UTF-8 metin (en fazla 196 byte)   | 20 + 28 + metin |
 * | ACK   | DATA'yı alan     | DATA'nın source'u | 5   | Onaylanan DATA'nın packetId'si            | 24 byte         |
 *
 * DATA mesajları AES-GCM ile şifrelenir (bkz. PacketCrypto):
 * - Gönderirken: Packet.data(...) metni otomatik şifreler.
 * - Alırken:     packet.messageText() şifreyi çözer; null ise paket atılmalıdır.
 */
data class Packet(

    // Paketin türü: DATA, HELLO veya ACK.
    val type: PacketType,

    // Paketin takip numarası. Her yeni paket için rastgele üretilir.
    val packetId: Int,

    // Gönderen cihazın 4 byte'lık kimliği.
    val source: Int,

    // Hedef cihazın 4 byte'lık kimliği. BROADCAST_ID ise herkese gider.
    val destination: Int,

    // Kalan atlama hakkı. Her relay 1 azaltır.
    val ttl: Int = DEFAULT_TTL,

    // Paketin şimdiye kadar kaç cihazdan geçtiği.
    val hopCount: Int = 0,

    // Parçalama bu sürümde kullanılmaz: her zaman 0.
    val fragmentIndex: Int = 0,

    // Parçalama bu sürümde kullanılmaz: her zaman 1.
    val fragmentCount: Int = 1,

    // Asıl içerik. DATA'da şifreli metin, ACK'de onaylanan ID, HELLO'da boş.
    val payload: ByteArray = ByteArray(0)
) {

    /*
     * Paket oluşturulurken kuralları kontrol eder.
     *
     * Kurallara uymayan bir paket oluşturulmaya çalışılırsa
     * IllegalArgumentException fırlatılır. Böylece hatalı paket
     * hiç oluşmaz ve hata gönderen tarafta hemen fark edilir.
     */
    init {
        require(ttl in 0..255) { "ttl 0-255 arasında olmalı: $ttl" }
        require(hopCount in 0..255) { "hopCount 0-255 arasında olmalı: $hopCount" }
        require(fragmentIndex == 0 && fragmentCount == 1) {
            "Parçalama kullanılmıyor: fragmentIndex 0, fragmentCount 1 olmalı " +
                    "($fragmentIndex/$fragmentCount)"
        }
        require(payload.size <= MAX_PAYLOAD_SIZE) {
            "payload en fazla $MAX_PAYLOAD_SIZE byte olabilir: ${payload.size}"
        }
    }

    /*
     * Tekrar engelleme anahtarı: (source, packetId).
     */
    val key: PacketKey
        get() = PacketKey(source, packetId)

    /*
     * Bir sonraki cihaza aktarılacak kopyayı üretir:
     * ttl 1 azalır, hopCount 1 artar, diğer her şey aynı kalır.
     *
     * Payload (şifreli metin) olduğu gibi kopyalanır; relay şifreyi çözmez.
     *
     * ttl 1'den küçükse paket aktarılamaz: IllegalStateException.
     */
    fun forwarded(): Packet {
        check(ttl >= 1) { "ttl 1'den küçük paket aktarılamaz: $ttl" }
        return copy(ttl = ttl - 1, hopCount = hopCount + 1)
    }

    /*
     * DATA paketinin şifreli metnini çözer.
     *
     * Şu durumlarda null döner ve paket ATILMALIDIR:
     * - Paket DATA değilse
     * - Metin veya mühürlü header alanları (type, packetId, source,
     *   destination) yolda değiştirildiyse
     * - Paket farklı bir anahtarla şifrelendiyse
     *
     * Örnek (Forwarding, teslim sırasında):
     * val text = packet.messageText() ?: return   // bozuk paket: at
     */
    fun messageText(key: SecretKey = PacketCrypto.NETWORK_KEY): String? {
        if (type != PacketType.DATA) return null
        val plain = PacketCrypto.decrypt(payload, associatedData(), key) ?: return null
        return plain.toString(Charsets.UTF_8)
    }

    /*
     * Bu bir ACK ise, onaylanan DATA paketinin packetId'sini döndürür.
     *
     * Paket ACK değilse veya payload tam 4 byte değilse null döner.
     */
    fun ackedPacketId(): Int? {
        if (type != PacketType.ACK) return null
        if (payload.size != ACK_PAYLOAD_SIZE) return null
        return ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN).getInt()
    }

    /*
     * Payload'ı ham haliyle UTF-8 metin olarak okur.
     *
     * DİKKAT: DATA paketlerinde payload şifreli olduğundan bu fonksiyon
     * anlamsız karakterler döndürür. Mesajı okumak için messageText() kullanın.
     */
    fun payloadAsText(): String = payload.toString(Charsets.UTF_8)

    /*
     * Bu paket herkese mi gönderilmiş?
     */
    fun isBroadcast(): Boolean = destination == BROADCAST_ID

    /*
     * Şifrelemede "mühürlenen" header alanları.
     *
     * Bu alanlar şifrelenmez ama değiştirilirlerse çözme başarısız olur.
     * ttl ve hopCount dahil DEĞİLDİR, çünkü her relay onları değiştirir.
     */
    private fun associatedData(): ByteArray =
        associatedDataFor(type, packetId, source, destination)

    /*
     * Kotlin'de ByteArray'ler içerik yerine referansla karşılaştırılır.
     * İki paketin aynı içeriğe sahip olup olmadığını doğru anlamak için
     * equals ve hashCode'u kendimiz yazıyoruz.
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Packet) return false
        return type == other.type &&
                packetId == other.packetId &&
                source == other.source &&
                destination == other.destination &&
                ttl == other.ttl &&
                hopCount == other.hopCount &&
                fragmentIndex == other.fragmentIndex &&
                fragmentCount == other.fragmentCount &&
                payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = 31 * result + packetId
        result = 31 * result + source
        result = 31 * result + destination
        result = 31 * result + ttl
        result = 31 * result + hopCount
        result = 31 * result + fragmentIndex
        result = 31 * result + fragmentCount
        result = 31 * result + payload.contentHashCode()
        return result
    }

    /*
     * Logcat'te okunaklı görünmesi için.
     * ByteArray normalde "[B@1a2b3c" gibi anlamsız yazdırılır.
     * Şifreli metnin içeriği loglanmaz, sadece boyutu yazılır.
     */
    override fun toString(): String {
        return "Packet(type=$type, id=$packetId, " +
                "src=${idToHex(source)}, dst=${idToHex(destination)}, " +
                "ttl=$ttl, hops=$hopCount, " +
                "payload=${payload.size} bytes)"
    }

    companion object {

        // Paket formatının sürümü. Format değişirse artırılır.
        const val PROTOCOL_VERSION = 1

        // Header'ın sabit boyutu (byte).
        const val HEADER_SIZE = 20

        /*
         * Tek bir BLE yazma işleminde gönderilebilecek en büyük veri.
         *
         * BleGattClient MTU olarak 247 istiyor: 247 - 3 (ATT başlığı) = 244.
         * MTU değeri değişirse SADECE bu satır güncellenir.
         */
        const val MAX_PACKET_SIZE = 244

        // Payload için kalan en büyük alan: 244 - 20 = 224 byte.
        const val MAX_PAYLOAD_SIZE = MAX_PACKET_SIZE - HEADER_SIZE

        /*
         * Kullanıcının yazabileceği en uzun metin (UTF-8 byte).
         * Şifreleme 28 byte ekler: 224 - 28 = 196 byte.
         *
         * Ekran ve Forwarding metin uzunluğunu BU sabitle kontrol etmelidir.
         */
        const val MAX_TEXT_SIZE = MAX_PAYLOAD_SIZE - PacketCrypto.OVERHEAD

        // "Herkese" anlamına gelen hedef kimliği (0xFFFFFFFF).
        const val BROADCAST_ID = -1

        // DATA ve ACK paketlerinin başlangıç TTL değeri.
        const val DEFAULT_TTL = 5

        // HELLO paketlerinin TTL değeri. HELLO asla aktarılmaz.
        const val HELLO_TTL = 1

        // ACK payload'ının boyutu: onaylanan packetId (4 byte).
        const val ACK_PAYLOAD_SIZE = 4

        /*
         * Yeni bir paket için rastgele bir takip numarası üretir.
         */
        fun newPacketId(): Int = Random.nextInt()

        /*
         * Metin mesajı taşıyan, ŞİFRELİ bir DATA paketi oluşturur.
         * Metin UTF-8'de MAX_TEXT_SIZE (196) byte'tan uzunsa
         * IllegalArgumentException fırlatır.
         *
         * Örnek:
         * val packet = Packet.data(myId, targetId, "Merhaba")
         */
        fun data(
            source: Int,
            destination: Int,
            text: String,
            key: SecretKey = PacketCrypto.NETWORK_KEY
        ): Packet {
            val plain = text.toByteArray(Charsets.UTF_8)
            require(plain.size <= MAX_TEXT_SIZE) {
                "Metin en fazla $MAX_TEXT_SIZE byte olabilir: ${plain.size}"
            }

            val packetId = newPacketId()
            val aad = associatedDataFor(PacketType.DATA, packetId, source, destination)

            return Packet(
                type = PacketType.DATA,
                packetId = packetId,
                source = source,
                destination = destination,
                ttl = DEFAULT_TTL,
                payload = PacketCrypto.encrypt(plain, aad, key)
            )
        }

        /*
         * Herkese gönderilen bir HELLO paketi oluşturur.
         * HELLO tek atlamalıdır, yani sadece komşular duyar (ttl = 1).
         *
         * Örnek:
         * val hello = Packet.hello(myId)
         */
        fun hello(source: Int): Packet {
            return Packet(
                type = PacketType.HELLO,
                packetId = newPacketId(),
                source = source,
                destination = BROADCAST_ID,
                ttl = HELLO_TTL
            )
        }

        /*
         * Bir DATA paketini onaylayan ACK paketi oluşturur.
         *
         * source:        DATA'yı alan cihaz (yani biz)
         * destination:   DATA'nın source'u (mesajı gönderen)
         * ackedPacketId: onaylanan DATA'nın packetId'si
         *
         * ACK'nin kendi packetId'si yeni ve rastgeledir; onaylanan
         * paketin ID'si yalnız payload'a yazılır. Böylece tekrar
         * engelleme ACK ile DATA'yı karıştırmaz.
         *
         * Örnek:
         * val ack = Packet.ack(myId, packet.source, packet.packetId)
         */
        fun ack(source: Int, destination: Int, ackedPacketId: Int): Packet {
            val payload = ByteBuffer
                .allocate(ACK_PAYLOAD_SIZE)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(ackedPacketId)
                .array()

            return Packet(
                type = PacketType.ACK,
                packetId = newPacketId(),
                source = source,
                destination = destination,
                ttl = DEFAULT_TTL,
                payload = payload
            )
        }

        /*
         * 4 byte'lık cihaz kimliğini okunaklı hale getirir.
         * Örnek: 305419896 -> "12345678"
         */
        fun idToHex(id: Int): String = "%08X".format(id)

        /*
         * Şifrelemede mühürlenen header alanlarını byte dizisine çevirir:
         * version (1) + type (1) + packetId (4) + source (4) + destination (4) = 14 byte
         */
        private fun associatedDataFor(
            type: PacketType,
            packetId: Int,
            source: Int,
            destination: Int
        ): ByteArray {
            return ByteBuffer
                .allocate(14)
                .order(ByteOrder.BIG_ENDIAN)
                .put(PROTOCOL_VERSION.toByte())
                .put(type.code)
                .putInt(packetId)
                .putInt(source)
                .putInt(destination)
                .array()
        }
    }
}