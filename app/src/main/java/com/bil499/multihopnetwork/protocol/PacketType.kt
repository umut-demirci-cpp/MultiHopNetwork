package com.bil499.multihopnetwork.protocol

/*
 * Ağımızda dolaşabilecek paket türleri.
 *
 * Her türün 1 byte'lık bir kodu vardır.
 * Paket ByteArray'e çevrilirken türün adı değil,
 * bu kod yazılır.
 *
 * Yeni bir tür gerekirse (örneğin routing için)
 * listenin sonuna yeni bir kodla eklenir.
 * Mevcut kodlar DEĞİŞTİRİLMEMELİDİR, aksi halde
 * eski ve yeni sürüm cihazlar birbirini anlayamaz.
 */
enum class PacketType(val code: Byte) {

    // Kullanıcı mesajı taşıyan normal paket.
    DATA(1),

    // "Ben buradayım" duyurusu. Neighbor Discovery kullanır.
    HELLO(2),

    // "Mesajını aldım" onayı. İleride kullanılacak.
    ACK(3);

    companion object {

        /*
         * ByteArray'den okunan kodu tekrar PacketType'a çevirir.
         *
         * Bilinmeyen bir kod gelirse null döner.
         * Böylece bozuk paketler uygulamayı çökertmez.
         */
        fun fromCode(code: Byte): PacketType? {
            return entries.firstOrNull { it.code == code }
        }
    }
}