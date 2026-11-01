package com.bil499.multihopnetwork.neighbor

/*
 * Bir komşunun durumu.
 *
 * DISCOVERED: Tarama veya HELLO ile görüldü, ona giden bağlantı yok.
 * CONNECTED:  Ona giden bağlantı READY, henüz (yeni) HELLO yok.
 * ACTIVE:     Bağlantı READY ve son 10 saniyede HELLO alındı.
 *             Forwarding ve Routing yalnız ACTIVE komşuları kullanır.
 * INACTIVE:   Daha önce ACTIVE'di; HELLO kesildi veya bağlantı koptu.
 *
 * 30 saniye haber alınamayan komşu tablodan silinir.
 * Silinen komşu geri gelirse yeni komşu olarak baştan başlar.
 */
enum class NeighborState {
    DISCOVERED,
    CONNECTED,
    ACTIVE,
    INACTIVE
}

/*
 * Komşu tablosunun bir satırının değişmez kopyası.
 *
 * NeighborManager kendi tablosunu dışarı vermez;
 * diğer modüller ve ekran bu kopyaları görür.
 */
data class Neighbor(

    // Komşunun kalıcı kimliği. Tablonun anahtarı.
    val nodeId: Int,

    // Taramada görülen adres. Bağlanıp veri gönderdiğimiz adres.
    val sendAddress: String?,

    // HELLO'nun geldiği adres. Komşunun bize bağlandığı adres.
    // Android adresleri rastgele değiştirebildiği için
    // sendAddress ile aynı olmayabilir.
    val receiveAddress: String?,

    // Taramalardaki sinyal gücünün ortalaması (dBm).
    // Komşu taramada henüz görülmediyse null.
    val rssi: Int?,

    // sendAddress'e giden bağlantı veri göndermeye hazır mı?
    val linkReady: Boolean,

    // Son HELLO zamanı (ms). Hiç HELLO alınmadıysa null.
    val lastHelloAt: Long?,

    // Son tarama sonucu veya HELLO zamanı, hangisi yeniyse (ms).
    val lastSeenAt: Long,

    val state: NeighborState
)
