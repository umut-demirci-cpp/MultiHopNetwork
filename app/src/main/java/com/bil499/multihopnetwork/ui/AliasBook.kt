package com.bil499.multihopnetwork.ui

import com.bil499.multihopnetwork.protocol.Packet

/*
 * Cihazlara elle verilen isimler (alias).
 *
 * İsimler yalnız bu telefonda geçerlidir; ağa gönderilmez.
 * Kaydetme işi dışarıya bırakılır (onChange): ekran isimleri
 * telefonda saklar, testler hiçbir yere kaydetmez.
 */
class AliasBook(
    initial: Map<Int, String> = emptyMap(),
    private val onChange: (nodeId: Int, alias: String?) -> Unit = { _, _ -> }
) {

    private val aliases = initial
        .mapNotNull { (id, text) -> normalize(text)?.let { id to it } }
        .toMap()
        .toMutableMap()

    // Cihazın ismi; verilmemişse null.
    fun aliasOf(nodeId: Int): String? = aliases[nodeId]

    // İsim verilmiş cihazlar.
    fun namedIds(): Set<Int> = aliases.keys.toSet()

    /*
     * Cihaza isim verir. Boş metin ismi siler.
     * İsim değişmediyse onChange çağrılmaz.
     */
    fun set(nodeId: Int, text: String) {

        val alias = normalize(text)

        if (alias == aliases[nodeId]) {
            return
        }

        if (alias == null) {
            aliases.remove(nodeId)
        } else {
            aliases[nodeId] = alias
        }

        onChange(nodeId, alias)
    }

    /*
     * Ekranda gösterilecek etiket.
     * İsim varsa "Bilge (0B0B0B0B)", yoksa yalnız "0B0B0B0B".
     */
    fun label(nodeId: Int): String {
        val hex = Packet.idToHex(nodeId)
        return aliasOf(nodeId)?.let { "$it ($hex)" } ?: hex
    }

    companion object {

        const val MAX_LENGTH = 20

        /*
         * Baştaki/sondaki boşlukları atar, aradaki boşlukları teke
         * indirir ve en fazla MAX_LENGTH karaktere kısaltır.
         * Geriye bir şey kalmazsa null döner.
         */
        fun normalize(text: String): String? {
            val cleaned = text.trim().replace(Regex("\\s+"), " ").take(MAX_LENGTH).trim()
            return cleaned.ifEmpty { null }
        }
    }
}
