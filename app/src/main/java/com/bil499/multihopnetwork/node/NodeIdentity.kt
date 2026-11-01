package com.bil499.multihopnetwork.node

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.bil499.multihopnetwork.protocol.Packet
import kotlin.random.Random

// Node ID'nin saklandığı SharedPreferences dosyası ve anahtarı.
private const val PREFS_NAME = "multihop_node_identity"
private const val KEY_NODE_ID = "node_id"

private const val TAG = "MultiHopNode"

/*
 * Bu cihazın ağdaki kalıcı kimliğini (node ID) temsil eder.
 *
 * Node ID, cihazın "kim" olduğunu söyler.
 * BLE adresi ise cihaza şu anda "nasıl" ulaşılacağını söyler
 * ve Android tarafından rastgele değiştirilebilir.
 * Bu yüzden modüller birbirini BLE adresiyle değil,
 * node ID ile tanır.
 *
 * Kullanan modüller:
 * - Neighbor Discovery: HELLO paketinin source alanı
 * - Forwarding: "Bu paket bana mı geldi?" kontrolü
 * - Routing: Hedef ve komşu kimlikleri
 *
 * Kurallar:
 * - 4 byte'tır (Packet.source / Packet.destination ile aynı boyut).
 * - İlk açılışta bir kez rastgele üretilir ve kalıcı saklanır.
 *   Uygulama kapanıp açılınca aynı kalır.
 * - 0 (UNSET_ID) ve -1 (Packet.BROADCAST_ID) hiçbir zaman
 *   bir cihazın kimliği olamaz.
 *
 * Kullanım:
 * val myId = NodeIdentity.get(context).nodeId
 */
class NodeIdentity private constructor(

    // Bu cihazın 4 byte'lık kimliği.
    val nodeId: Int
) {

    /*
     * Kimliğin okunaklı hali.
     * Ekranda ve loglarda göstermek için kullanılır.
     * Örnek: "7F3A91C2"
     */
    val nodeIdHex: String
        get() = Packet.idToHex(nodeId)

    override fun toString(): String = "NodeIdentity($nodeIdHex)"

    /*
     * Node ID'nin kalıcı olarak saklandığı yer.
     *
     * Uygulamada SharedPreferences kullanılır.
     * Unit testlerde Android gerektirmeyen
     * sahte bir depo kullanılabilir.
     */
    interface Store {

        // Kayıtlı node ID'yi döndürür. Kayıt yoksa null.
        fun read(): Int?

        // Node ID'yi kaydeder. Başarılıysa true döner.
        fun write(nodeId: Int): Boolean
    }

    companion object {

        // "Kimlik henüz atanmadı" anlamına gelen değer.
        const val UNSET_ID = 0

        /*
         * Uygulama boyunca tek bir kimlik nesnesi kullanılır.
         *
         * İki modül aynı anda ilk kez get() çağırırsa
         * iki farklı ID üretilmemesi için kilit kullanıyoruz.
         */
        @Volatile
        private var cached: NodeIdentity? = null

        private val lock = Any()

        /*
         * Bu cihazın kimliğini döndürür.
         *
         * İlk çağrıda kayıtlı kimliği okur, yoksa yenisini
         * üretip kaydeder. Sonraki çağrılar aynı nesneyi döndürür.
         */
        fun get(context: Context): NodeIdentity {

            cached?.let { return it }

            synchronized(lock) {

                cached?.let { return it }

                val store = SharedPreferencesStore(
                    context.applicationContext.getSharedPreferences(
                        PREFS_NAME,
                        Context.MODE_PRIVATE
                    )
                )

                val identity = loadOrCreate(store)

                Log.d(
                    TAG,
                    "Node ID: ${identity.nodeIdHex}"
                )

                cached = identity
                return identity
            }
        }

        /*
         * Bir değerin cihaz kimliği olarak kullanılıp
         * kullanılamayacağını kontrol eder.
         */
        fun isValid(nodeId: Int): Boolean {
            return nodeId != UNSET_ID &&
                    nodeId != Packet.BROADCAST_ID
        }

        /*
         * Kayıtlı geçerli bir kimlik varsa onu döndürür.
         *
         * Kayıt yoksa veya kayıtlı değer geçersizse
         * yeni bir kimlik üretir, kaydeder ve döndürür.
         *
         * Android'e bağımlı olmadığı için unit test ile
         * doğrudan test edilebilir.
         */
        internal fun loadOrCreate(
            store: Store,
            random: Random = Random.Default
        ): NodeIdentity {

            val storedId = store.read()

            if (storedId != null && isValid(storedId)) {
                return NodeIdentity(storedId)
            }

            val newId = generate(random)

            /*
             * Kayıt başarısız olsa da bu oturumda kimliği
             * kullanmaya devam ediyoruz. Sadece bir sonraki
             * açılışta farklı bir kimlik üretilebilir.
             * Hata, Store tarafından loglanır.
             */
            store.write(newId)

            return NodeIdentity(newId)
        }

        /*
         * Rastgele ve geçerli bir 4 byte'lık kimlik üretir.
         *
         * 0 veya -1 gelirse tekrar dener.
         * Bunun olasılığı yaklaşık 2 milyarda 1'dir.
         */
        internal fun generate(random: Random = Random.Default): Int {

            while (true) {

                val candidate = random.nextInt()

                if (isValid(candidate)) {
                    return candidate
                }
            }
        }
    }
}

/*
 * Node ID'yi SharedPreferences içinde saklar.
 *
 * SharedPreferences, uygulama silinene kadar
 * cihazda kalıcı olarak tutulan küçük bir anahtar-değer deposudur.
 */
private class SharedPreferencesStore(
    private val prefs: SharedPreferences
) : NodeIdentity.Store {

    override fun read(): Int? {

        if (!prefs.contains(KEY_NODE_ID)) {
            return null
        }

        /*
         * Anahtar başka bir türde kaydedilmişse getInt
         * ClassCastException fırlatır. Bu durumda kaydı
         * yok sayıp yeni kimlik üretilmesini sağlıyoruz.
         */
        return try {
            prefs.getInt(KEY_NODE_ID, NodeIdentity.UNSET_ID)
        } catch (e: ClassCastException) {
            Log.w(
                TAG,
                "Stored node ID has wrong type, ignoring",
                e
            )
            null
        }
    }

    override fun write(nodeId: Int): Boolean {

        /*
         * commit() kaydı hemen diske yazar.
         * Bu işlem sadece ilk açılışta bir kez yapıldığı için
         * apply() yerine güvenli olan commit() kullanıyoruz.
         */
        val saved = prefs.edit()
            .putInt(KEY_NODE_ID, nodeId)
            .commit()

        if (!saved) {
            Log.e(
                TAG,
                "Node ID could not be saved"
            )
        }

        return saved
    }
}
