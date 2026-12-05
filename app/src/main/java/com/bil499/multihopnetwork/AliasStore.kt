package com.bil499.multihopnetwork

import android.content.Context
import androidx.core.content.edit
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.ui.AliasBook

/*
 * Cihaz isimlerini (ve elle eklenen kişileri) telefonda saklar.
 * Uygulama kapanıp açılınca kaybolmazlar.
 *
 * Test ekranıyla aynı dosyayı kullanır; daha önce verilen isimler korunur.
 */
object AliasStore {

    private const val PREFS = "test_screen_aliases"
    private const val KEY_PREFIX = "alias_"

    fun load(context: Context): AliasBook {

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val initial = mutableMapOf<Int, String>()

        for ((key, value) in prefs.all) {
            if (!key.startsWith(KEY_PREFIX) || value !is String) continue

            val id = key.removePrefix(KEY_PREFIX).toLongOrNull(16)?.toInt() ?: continue
            initial[id] = value
        }

        return AliasBook(initial) { id, alias ->
            val key = KEY_PREFIX + Packet.idToHex(id)
            prefs.edit {
                if (alias == null) remove(key) else putString(key, alias)
            }
        }
    }
}
