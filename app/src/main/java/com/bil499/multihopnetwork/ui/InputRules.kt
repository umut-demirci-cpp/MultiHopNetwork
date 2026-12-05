package com.bil499.multihopnetwork.ui

import com.bil499.multihopnetwork.node.NodeIdentity
import com.bil499.multihopnetwork.protocol.Packet

/*
 * Ekrandaki giriş kutularının kuralları.
 *
 * Android'e bağımlı değildir; unit test ile denenebilir
 * ve hem test ekranı hem de asıl UI tarafından kullanılabilir.
 */
object InputRules {

    private val HEX_ID = Regex("^[0-9A-Fa-f]{8}$")

    // Birden fazla ID girilirken kullanılabilecek ayırıcılar.
    private val SEPARATORS = Regex("[,;\\s]+")

    /*
     * Elle girilen 8 haneli hex ID'yi Int'e çevirir.
     *
     * Geçersiz biçim, 00000000 (atanmamış), FFFFFFFF (broadcast)
     * ve kendi ID'miz için null döner.
     */
    fun parseNodeId(text: String, myId: Int): Int? {

        val trimmed = text.trim()

        if (!HEX_ID.matches(trimmed)) {
            return null
        }

        val id = java.lang.Long.parseLong(trimmed, 16).toInt()

        return if (NodeIdentity.isValid(id) && id != myId) id else null
    }

    /*
     * Virgül, noktalı virgül veya boşlukla ayrılmış ID listesini çevirir.
     *
     * Boş metin boş küme verir. Listede tek bir geçersiz ID bile
     * varsa null döner; böylece yazım hatası sessizce yutulmaz.
     */
    fun parseNodeIdList(text: String, myId: Int): Set<Int>? {

        val parts = text.trim()
            .split(SEPARATORS)
            .filter { it.isNotEmpty() }

        val ids = mutableSetOf<Int>()

        for (part in parts) {
            ids.add(parseNodeId(part, myId) ?: return null)
        }

        return ids
    }

    // Mesajın UTF-8 byte sayısı. Türkçe harfler 2 byte tutar.
    fun messageByteCount(text: String): Int =
        text.toByteArray(Charsets.UTF_8).size

    // Mesaj boş değil ve şifreleme sonrası pakete sığıyor mu?
    fun isMessageValid(text: String): Boolean =
        text.isNotBlank() && messageByteCount(text) <= Packet.MAX_TEXT_SIZE
}
