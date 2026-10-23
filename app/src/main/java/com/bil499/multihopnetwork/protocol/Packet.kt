package com.bil499.multihopnetwork.protocol

import kotlin.random.Random

/*
 * Ağda dolaşan tek bir paketi temsil eder.
 *
 * Kargo benzetmesiyle:
 * - Header alanları (type, ttl, source, destination...) kutunun etiketi
 * - payload kutunun içindeki asıl mesaj
 *
 * Bu sınıf sadece verinin ŞEKLİNİ tanımlar.
 * ByteArray'e çevirme işini PacketCodec yapar.
 */
data class Packet(

    // Paketin türü: DATA, HELLO veya ACK.
    val type: PacketType,

    // Paketin takip numarası. Aynı mesajın parçaları aynı ID'yi taşır.
    val packetId: Int,

    // Gönderen cihazın 4 byte'lık kimliği.
    val source: Int,

    // Hedef cihazın 4 byte'lık kimliği. BROADCAST_ID ise herkese gider.
    val destination: Int,

    // Kalan atlama hakkı. Her relay 1 azaltır, 0 olunca paket atılır.
    val ttl: Int = DEFAULT_TTL,

    // Paketin şimdiye kadar kaç cihazdan geçtiği.
    val hopCount: Int = 0,

    // Bu parça kaçıncı parça (0'dan başlar). Tek parçalı mesajda 0.
    val fragmentIndex: Int = 0,

    // Mesaj toplam kaç parçadan oluşuyor. Tek parçalı mesajda 1.
    val fragmentCount: Int = 1,

    // Asıl içerik. Metin, boş veya başka bir veri olabilir.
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
        require(fragmentCount in 1..255) { "fragmentCount 1-255 arasında olmalı: $fragmentCount" }
        require(fragmentIndex in 0 until fragmentCount) {
            "fragmentIndex 0 ile ${fragmentCount - 1} arasında olmalı: $fragmentIndex"
        }
        require(payload.size <= MAX_PAYLOAD_SIZE) {
            "payload en fazla $MAX_PAYLOAD_SIZE byte olabilir: ${payload.size}"
        }
    }

    /*
     * Payload'ı UTF-8 metin olarak okur.
     * DATA paketlerinde mesajı göstermek için kullanılır.
     */
    fun payloadAsText(): String = payload.toString(Charsets.UTF_8)

    /*
     * Bu paket herkese mi gönderilmiş?
     */
    fun isBroadcast(): Boolean = destination == BROADCAST_ID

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
     */
    override fun toString(): String {
        return "Packet(type=$type, id=$packetId, " +
                "src=${idToHex(source)}, dst=${idToHex(destination)}, " +
                "ttl=$ttl, hops=$hopCount, " +
                "frag=${fragmentIndex + 1}/$fragmentCount, " +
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

        // "Herkese" anlamına gelen hedef kimliği (0xFFFFFFFF).
        const val BROADCAST_ID = -1

        // Yeni paketlerin başlangıç TTL değeri.
        const val DEFAULT_TTL = 5

        /*
         * Yeni bir paket için rastgele bir takip numarası üretir.
         */
        fun newPacketId(): Int = Random.nextInt()

        /*
         * Metin mesajı taşıyan bir DATA paketi oluşturur.
         *
         * Örnek:
         * val packet = Packet.data(myId, targetId, "Merhaba")
         */
        fun data(source: Int, destination: Int, text: String): Packet {
            return Packet(
                type = PacketType.DATA,
                packetId = newPacketId(),
                source = source,
                destination = destination,
                payload = text.toByteArray(Charsets.UTF_8)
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
                ttl = 1
            )
        }

        /*
         * 4 byte'lık cihaz kimliğini okunaklı hale getirir.
         * Örnek: 305419896 -> "12345678"
         */
        fun idToHex(id: Int): String = "%08X".format(id)
    }
}