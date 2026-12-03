package com.bil499.multihopnetwork

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.ui.AliasBook
import com.bil499.multihopnetwork.ui.InputRules

/*
 * GEÇİCİ TEST EKRANI.
 *
 * Fiziksel testlerde kullanılır; asıl UI hazır olunca kaldırılacak.
 *
 * - Görülen her cihaz listede kalır; hedef listeden seçilir
 * - Cihazlara elle isim verilir; isimler bu telefonda saklanır
 * - Demo filtresi tik kutularıyla: aynı odadaki cihazlarla çok atlamalı
 *   zincir kurmak için belirli cihazları yok sayma (iki tarafta da kurulmalı)
 * - Komşular, yollar, giden ve gelen mesajların okunabilir listesi
 */
class MainActivity : ComponentActivity() {

    /*
     * Bütün ağ modüllerini yöneten MeshNode.
     *
     * Activity BLE nesnelerini doğrudan
     * oluşturmaz ve yönetmez.
     */
    private lateinit var meshNode: MeshNode

    // Cihazlara elle verilen isimler. Telefonda saklanır.
    private lateinit var aliasBook: AliasBook

    private lateinit var headerText: TextView
    private lateinit var aliasList: LinearLayout
    private lateinit var targetList: LinearLayout
    private lateinit var filterList: LinearLayout
    private lateinit var applyFilterButton: Button
    private lateinit var messageInput: EditText
    private lateinit var byteCountText: TextView
    private lateinit var sendButton: Button
    private lateinit var neighborsText: TextView
    private lateinit var routesText: TextView
    private lateinit var outgoingText: TextView
    private lateinit var receivedText: TextView

    // MeshNode'dan alınan en güncel ağ durumu.
    private var latestSnapshot: MeshSnapshot? = null

    /*
     * Bu çalıştırmada görülen bütün cihazlar, hex sırasıyla.
     *
     * Yok sayılan bir cihaz komşu tablosuna hiç girmediği için
     * burada ayrıca tutulur; böylece tiki kaldırılabilir ve
     * çok atlamalı testte hedef olarak seçilebilir.
     */
    private val knownDevices = sortedSetOf(compareBy<Int> { it.toLong() and 0xFFFFFFFFL })

    // Ekrandaki satırların hangi cihazlar için kurulduğu.
    private var renderedDevices: List<Int> = emptyList()

    private val targetButtons = mutableMapOf<Int, RadioButton>()
    private val filterBoxes = mutableMapOf<Int, CheckBox>()

    // Seçili hedef.
    private var selectedTarget: Int? = null

    // Tiklenen ama henüz uygulanmamış filtre.
    private val pendingIgnored = mutableSetOf<Int>()

    // Ağın başlatılacağı veya yeniden başlatılacağı ayar.
    private var currentConfig = MeshConfig()

    // Filtre uygulanınca ağ durur; durduğu bildirilince yeniden başlar.
    private var restartPending = false

    // Son yeniden başlatma zamanı. Android taramayı 30 sn'de
    // en fazla 5 kez başlatmaya izin verir; sık başlatmayı engelliyoruz.
    private var lastRestartAt = 0L

    private var permissionsGranted = false

    /*
     * Bluetooth izinlerinin sonucunu dinler.
     */
    private val bluetoothPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {

            if (hasBluetoothPermissions()) {

                // Gerekli izinler verildiğinde ağı başlat.
                permissionsGranted = true
                startMeshNetwork()

            } else {

                headerText.text = "Bluetooth izinleri verilmedi"

                Log.w(
                    "MultiHopNode",
                    "Bluetooth permissions denied"
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        meshNode = MeshNode(this)
        aliasBook = loadAliases()

        setContentView(buildLayout())

        meshNode.observe { snapshot -> onSnapshot(snapshot) }

        requestBluetoothPermissions()
    }

    override fun onDestroy() {
        meshNode.clearObserver()
        meshNode.stop()
        super.onDestroy()
    }

    // --- Ekranın kurulması ---

    private fun buildLayout(): ScrollView {

        headerText = TextView(this).apply {
            textSize = 18f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            text = "Ben: ${aliasBook.label(meshNode.myId)}\nBaşlatılıyor..."
        }

        targetList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        filterList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        aliasList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        applyFilterButton = Button(this).apply {
            text = "Filtreyi uygula"
            setOnClickListener { applyFilter() }
        }

        val clearFilterButton = Button(this).apply {
            text = "Filtreyi temizle"
            setOnClickListener {
                pendingIgnored.clear()
                filterBoxes.values.forEach { it.isChecked = false }
                applyFilter()
            }
        }

        messageInput = EditText(this).apply {
            hint = "Mesaj"
            setText("Merhaba")
        }

        byteCountText = TextView(this)
        messageInput.doAfterTextChanged { updateByteCount() }
        updateByteCount()

        sendButton = Button(this).apply {
            text = "Gönder"
            isEnabled = false
            setOnClickListener { sendMessage() }
        }

        neighborsText = monospaceText()
        routesText = monospaceText()
        outgoingText = monospaceText()
        receivedText = monospaceText()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 80, 40, 80)

            addView(headerText)

            addView(sectionTitle("Hedef"))
            addView(hintText("Cihazlar görüldükçe listeye eklenir."))
            addView(targetList)
            addView(messageInput)
            addView(byteCountText)
            addView(sendButton)

            addView(sectionTitle("Demo filtresi (yok sayılacaklar)"))
            addView(hintText(
                "Tikle ve 'Uygula'ya bas. Filtre iki telefonda da kurulmalı: " +
                        "A, C'yi yok sayıyorsa C de A'yı yok saymalı."
            ))
            addView(filterList)
            addView(applyFilterButton)
            addView(clearFilterButton)

            addView(sectionTitle("Cihaz isimleri"))
            addView(hintText(
                "Yazdığın isim hemen kaydedilir ve yalnız bu telefonda geçerlidir. " +
                        "Boşaltırsan isim silinir."
            ))
            addView(aliasList)

            addView(sectionTitle("Komşular"))
            addView(neighborsText)

            addView(sectionTitle("Yollar"))
            addView(routesText)

            addView(sectionTitle("Giden mesajlar"))
            addView(outgoingText)

            addView(sectionTitle("Gelen mesajlar"))
            addView(receivedText)
        }

        /*
         * Ağ henüz kimseyi görmeden de kendi isim kutumuz ve
         * daha önce isim verilen cihazlar görünsün.
         */
        knownDevices.addAll(aliasBook.namedIds())
        knownDevices.remove(meshNode.myId)
        rebuildDeviceRows(knownDevices.toList())

        return ScrollView(this).apply { addView(content) }
    }

    private fun sectionTitle(title: String) = TextView(this).apply {
        text = title
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, 40, 0, 8)
    }

    private fun hintText(hint: String) = TextView(this).apply {
        text = hint
        textSize = 12f
    }

    private fun monospaceText() = TextView(this).apply {
        typeface = Typeface.MONOSPACE
        textSize = 13f
    }

    // --- Ağ durumunun ekrana yansıtılması ---

    private fun onSnapshot(snapshot: MeshSnapshot) {

        latestSnapshot = snapshot

        // Filtre için durdurulan ağ durdu: yeni ayarla başlat.
        if (restartPending && !snapshot.running) {
            restartPending = false
            startMeshNetwork()
        }

        rememberDevices(snapshot)
        updateDeviceRows(snapshot)

        val filter = currentConfig.ignoredNodeIds
            .sortedWith(knownDevices.comparator())
            .joinToString(", ") { aliasBook.label(it) }
            .ifEmpty { "yok" }

        headerText.text =
            "Ben: ${aliasBook.label(snapshot.myId)}\n" +
                    "Ağ: ${if (snapshot.running) "çalışıyor" else "durdu"}   " +
                    "Filtre: $filter"

        sendButton.isEnabled = snapshot.running

        val unapplied = pendingIgnored != currentConfig.ignoredNodeIds
        applyFilterButton.text =
            if (unapplied) "Filtreyi uygula (değişiklik var)" else "Filtreyi uygula"

        val now = SystemClock.elapsedRealtime()

        neighborsText.text = snapshot.neighbors
            .joinToString("\n") { n ->
                val rssi = n.rssi?.let { "$it dBm" } ?: "–"
                val hello = n.lastHelloAt?.let { "${secondsAgo(now, it)} sn önce" } ?: "–"
                "${aliasBook.label(n.nodeId)}  ${n.state}  RSSI $rssi  HELLO $hello"
            }
            .ifEmpty { "(komşu yok)" }

        routesText.text = snapshot.routes
            .joinToString("\n") { r ->
                "${aliasBook.label(r.destination)} -> ${aliasBook.label(r.nextHop)} " +
                        "üzerinden, ${r.hopCount} atlama (${secondsAgo(now, r.updateAt)} sn önce)"
            }
            .ifEmpty { "(yol yok)" }

        outgoingText.text = snapshot.outgoing
            .sortedByDescending { it.sentAt }
            .take(10)
            .joinToString("\n") { m ->
                "-> ${aliasBook.label(m.destination)}: \"${m.text}\"  ${statusText(m.status)}"
            }
            .ifEmpty { "(gönderilen mesaj yok)" }

        receivedText.text = snapshot.received
            .sortedByDescending { it.receivedAt }
            .take(10)
            .joinToString("\n") { m ->
                val via = if (m.hopCount == 0) "doğrudan" else "${m.hopCount} aktarımla"
                "<- ${aliasBook.label(m.source)}: \"${m.text}\"  ($via, " +
                        "${secondsAgo(now, m.receivedAt)} sn önce)"
            }
            .ifEmpty { "(gelen mesaj yok)" }
    }

    // Ağda görülen bütün cihaz ID'lerini listeye ekler.
    private fun rememberDevices(snapshot: MeshSnapshot) {
        knownDevices.addAll(snapshot.neighbors.map { it.nodeId })
        knownDevices.addAll(snapshot.knownDestinations)
        knownDevices.addAll(snapshot.routes.map { it.destination })
        knownDevices.addAll(snapshot.received.map { it.source })
        knownDevices.addAll(currentConfig.ignoredNodeIds)
        knownDevices.addAll(aliasBook.namedIds())
        knownDevices.remove(snapshot.myId)
    }

    /*
     * Hedef ve filtre satırlarını günceller.
     *
     * Satırlar yalnız cihaz listesi değişince yeniden kurulur;
     * yoksa her saniye kurulan satırlar kullanıcının dokunuşunu bozardı.
     * Durum yazıları her saniye yenilenir.
     */
    private fun updateDeviceRows(snapshot: MeshSnapshot) {

        val devices = knownDevices.toList()

        if (devices != renderedDevices) {
            rebuildDeviceRows(devices)
        }

        for (id in devices) {
            targetButtons[id]?.text = "${aliasBook.label(id)}  (${deviceStatus(id, snapshot)})"
            filterBoxes[id]?.text = aliasBook.label(id)
        }
    }

    private fun rebuildDeviceRows(devices: List<Int>) {

        renderedDevices = devices
        targetList.removeAllViews()
        filterList.removeAllViews()
        aliasList.removeAllViews()
        targetButtons.clear()
        filterBoxes.clear()

        // İlk satır bu telefonun kendisi.
        for (id in listOf(meshNode.myId) + devices) {
            aliasList.addView(aliasInput(id))
        }

        for (id in devices) {

            val radio = RadioButton(this).apply {
                typeface = Typeface.MONOSPACE
                isChecked = id == selectedTarget
                setOnClickListener { selectTarget(id) }
            }
            targetButtons[id] = radio
            targetList.addView(radio)

            val box = CheckBox(this).apply {
                typeface = Typeface.MONOSPACE
                isChecked = id in pendingIgnored
                setOnClickListener {
                    if (isChecked) pendingIgnored.add(id) else pendingIgnored.remove(id)
                }
            }
            filterBoxes[id] = box
            filterList.addView(box)
        }
    }

    private fun aliasInput(id: Int) = EditText(this).apply {
        val hex = Packet.idToHex(id)
        hint = if (id == meshNode.myId) "$hex (bu telefon) için isim" else "$hex için isim"
        setText(aliasBook.aliasOf(id) ?: "")
        doAfterTextChanged { aliasBook.set(id, it?.toString() ?: "") }
    }

    // Radyo düğmeleri ayrı satırlarda olduğu için tek seçimi elle sağlıyoruz.
    private fun selectTarget(id: Int) {
        selectedTarget = id
        for ((otherId, button) in targetButtons) {
            button.isChecked = otherId == id
        }
    }

    private fun deviceStatus(id: Int, snapshot: MeshSnapshot): String {

        if (id in currentConfig.ignoredNodeIds) {
            return "yok sayılıyor"
        }

        val neighbor = snapshot.neighbors.firstOrNull { it.nodeId == id }
        if (neighbor != null) {
            return neighbor.state.name
        }

        val route = snapshot.routes.firstOrNull { it.destination == id }
        if (route != null) {
            return "${route.hopCount} atlama, ${aliasBook.label(route.nextHop)} üzerinden"
        }

        return "görünmüyor"
    }

    private fun updateByteCount() {
        val used = InputRules.messageByteCount(messageInput.text.toString())
        byteCountText.text = "$used / ${Packet.MAX_TEXT_SIZE} byte"
    }

    private fun statusText(status: DeliveryStatus): String = when (status) {
        DeliveryStatus.SENDING -> "Gönderiliyor..."
        DeliveryStatus.DELIVERED -> "Teslim edildi"
        DeliveryStatus.FAILED -> "Teslim edilemedi"
    }

    private fun secondsAgo(now: Long, then: Long): Long = (now - then) / 1000

    // --- Kullanıcı işlemleri ---

    private fun sendMessage() {

        /*
         * Yok sayılan bir cihaz da hedef olabilir: çok atlamalı testte
         * A, C'yi yok sayar ama C'ye B üzerinden mesaj gönderir.
         */
        val destination = selectedTarget ?: run {
            toast("Önce listeden bir hedef seç")
            return
        }

        val text = messageInput.text.toString()

        if (!InputRules.isMessageValid(text)) {
            toast("Mesaj boş olamaz ve en fazla ${Packet.MAX_TEXT_SIZE} byte olabilir")
            return
        }

        meshNode.sendMessage(destination, text)
        toast("${aliasBook.label(destination)} hedefine gönderildi")
    }

    private fun applyFilter() {

        val ignored = pendingIgnored.toSet()
        val running = latestSnapshot?.running == true

        if (ignored == currentConfig.ignoredNodeIds && running) {
            toast("Filtre zaten uygulanmış")
            return
        }

        val now = SystemClock.elapsedRealtime()
        val waitMs = MIN_RESTART_INTERVAL_MS - (now - lastRestartAt)

        if (lastRestartAt != 0L && waitMs > 0) {
            toast("Çok sık yeniden başlatma: ${waitMs / 1000 + 1} sn sonra tekrar dene")
            return
        }

        currentConfig = MeshConfig(ignoredNodeIds = ignored)

        if (!permissionsGranted) {
            toast("Filtre kaydedildi; izinler verilince uygulanacak")
            return
        }

        lastRestartAt = now

        if (running) {
            // Ağ durunca onSnapshot yeni ayarla yeniden başlatır.
            restartPending = true
            meshNode.stop()
            toast("Ağ yeni filtreyle yeniden başlatılıyor")
        } else {
            startMeshNetwork()
        }
    }

    // --- İsimlerin saklanması ---

    private fun loadAliases(): AliasBook {

        val prefs = getSharedPreferences(ALIAS_PREFS, Context.MODE_PRIVATE)
        val initial = mutableMapOf<Int, String>()

        for ((key, value) in prefs.all) {
            if (!key.startsWith(ALIAS_KEY_PREFIX) || value !is String) continue

            val hex = key.removePrefix(ALIAS_KEY_PREFIX)
            val id = hex.toLongOrNull(16)?.toInt() ?: continue
            initial[id] = value
        }

        return AliasBook(initial) { id, alias ->
            val key = ALIAS_KEY_PREFIX + Packet.idToHex(id)
            val editor = prefs.edit()
            if (alias == null) editor.remove(key) else editor.putString(key, alias)
            editor.apply()
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // --- İzinler ve başlatma ---

    private fun requiredBluetoothPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    private fun hasBluetoothPermissions(): Boolean {
        return requiredBluetoothPermissions().all { permission ->
            checkSelfPermission(permission) ==
                    PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestBluetoothPermissions() {
        if (hasBluetoothPermissions()) {
            permissionsGranted = true
            startMeshNetwork()
        } else {
            bluetoothPermissionLauncher.launch(
                requiredBluetoothPermissions()
            )
        }
    }

    private fun startMeshNetwork() {
        meshNode.start(currentConfig)
    }

    companion object {

        // İki yeniden başlatma arasındaki en kısa süre.
        private const val MIN_RESTART_INTERVAL_MS = 10_000L

        private const val ALIAS_PREFS = "test_screen_aliases"
        private const val ALIAS_KEY_PREFIX = "alias_"
    }
}
