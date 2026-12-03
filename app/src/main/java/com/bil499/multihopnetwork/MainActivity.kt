package com.bil499.multihopnetwork

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.ui.InputRules

/*
 * GEÇİCİ TEST EKRANI.
 *
 * Fiziksel testlerde kullanılır; asıl UI hazır olunca kaldırılacak.
 *
 * - Hedef seçerek (listeden veya elle ID girerek) mesaj gönderme
 * - Komşular, yollar, giden ve gelen mesajların okunabilir listesi
 * - Demo filtresi: aynı odadaki cihazlarla çok atlamalı zincir kurmak
 *   için belirli ID'leri yok sayma (iki tarafta da kurulmalı)
 */
class MainActivity : ComponentActivity() {

    /*
     * Bütün ağ modüllerini yöneten MeshNode.
     *
     * Activity BLE nesnelerini doğrudan
     * oluşturmaz ve yönetmez.
     */
    private lateinit var meshNode: MeshNode

    private lateinit var headerText: TextView
    private lateinit var filterInput: EditText
    private lateinit var destinationSpinner: Spinner
    private lateinit var destinationAdapter: ArrayAdapter<String>
    private lateinit var manualIdInput: EditText
    private lateinit var messageInput: EditText
    private lateinit var byteCountText: TextView
    private lateinit var sendButton: Button
    private lateinit var neighborsText: TextView
    private lateinit var routesText: TextView
    private lateinit var outgoingText: TextView
    private lateinit var receivedText: TextView

    // MeshNode'dan alınan en güncel ağ durumu.
    private var latestSnapshot: MeshSnapshot? = null

    // Listedeki hedeflerin ID'leri, açılır listeyle aynı sırada.
    private var destinationIds: List<Int> = emptyList()

    // Ağın başlatılacağı veya yeniden başlatılacağı ayar.
    private var currentConfig = MeshConfig()

    // Filtre uygulanınca ağ durur; durduğu bildirilince yeniden başlar.
    private var restartPending = false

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
            text = "Benim ID'm: ${Packet.idToHex(meshNode.myId)}\nBaşlatılıyor..."
        }

        filterInput = EditText(this).apply {
            hint = "Yok sayılacak ID'ler (ör. 0A0A0A0A, 0C0C0C0C)"
            inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            typeface = Typeface.MONOSPACE
        }

        val applyFilterButton = Button(this).apply {
            text = "Filtreyi uygula (ağı yeniden başlatır)"
            setOnClickListener { applyFilter() }
        }

        destinationAdapter = ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            mutableListOf()
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        destinationSpinner = Spinner(this).apply {
            adapter = destinationAdapter
        }

        manualIdInput = EditText(this).apply {
            hint = "veya hedef ID'yi elle gir (8 hex)"
            inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            typeface = Typeface.MONOSPACE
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

            addView(sectionTitle("Demo filtresi"))
            addView(filterInput)
            addView(applyFilterButton)

            addView(sectionTitle("Mesaj gönder"))
            addView(destinationSpinner)
            addView(manualIdInput)
            addView(messageInput)
            addView(byteCountText)
            addView(sendButton)

            addView(sectionTitle("Komşular"))
            addView(neighborsText)

            addView(sectionTitle("Yollar"))
            addView(routesText)

            addView(sectionTitle("Giden mesajlar"))
            addView(outgoingText)

            addView(sectionTitle("Gelen mesajlar"))
            addView(receivedText)
        }

        return ScrollView(this).apply { addView(content) }
    }

    private fun sectionTitle(title: String) = TextView(this).apply {
        text = title
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, 40, 0, 8)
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

        val filter = currentConfig.ignoredNodeIds
            .joinToString(", ") { Packet.idToHex(it) }
            .ifEmpty { "yok" }

        headerText.text =
            "Benim ID'm: ${Packet.idToHex(snapshot.myId)}\n" +
                    "Ağ: ${if (snapshot.running) "çalışıyor" else "durdu"}   " +
                    "Filtre: $filter"

        updateDestinations(snapshot.knownDestinations)
        sendButton.isEnabled = snapshot.running

        val now = SystemClock.elapsedRealtime()

        neighborsText.text = snapshot.neighbors
            .joinToString("\n") { n ->
                val rssi = n.rssi?.let { "$it dBm" } ?: "–"
                val hello = n.lastHelloAt?.let { "${secondsAgo(now, it)} sn önce" } ?: "–"
                "${Packet.idToHex(n.nodeId)}  ${n.state}  RSSI $rssi  HELLO $hello"
            }
            .ifEmpty { "(komşu yok)" }

        routesText.text = snapshot.routes
            .joinToString("\n") { r ->
                "${Packet.idToHex(r.destination)} -> ${Packet.idToHex(r.nextHop)} " +
                        "üzerinden, ${r.hopCount} atlama (${secondsAgo(now, r.updateAt)} sn önce)"
            }
            .ifEmpty { "(yol yok)" }

        outgoingText.text = snapshot.outgoing
            .sortedByDescending { it.sentAt }
            .take(10)
            .joinToString("\n") { m ->
                "-> ${Packet.idToHex(m.destination)}: \"${m.text}\"  ${statusText(m.status)}"
            }
            .ifEmpty { "(gönderilen mesaj yok)" }

        receivedText.text = snapshot.received
            .sortedByDescending { it.receivedAt }
            .take(10)
            .joinToString("\n") { m ->
                val via = if (m.hopCount == 0) "doğrudan" else "${m.hopCount} aktarımla"
                "<- ${Packet.idToHex(m.source)}: \"${m.text}\"  ($via, " +
                        "${secondsAgo(now, m.receivedAt)} sn önce)"
            }
            .ifEmpty { "(gelen mesaj yok)" }
    }

    /*
     * Açılır listeyi günceller. Liste değişmediyse dokunmaz;
     * değiştiyse kullanıcının seçtiği hedefi korumaya çalışır.
     */
    private fun updateDestinations(ids: List<Int>) {

        if (ids == destinationIds) {
            return
        }

        val selectedId = destinationIds
            .getOrNull(destinationSpinner.selectedItemPosition)

        destinationIds = ids
        destinationAdapter.clear()
        destinationAdapter.addAll(ids.map { Packet.idToHex(it) })
        destinationAdapter.notifyDataSetChanged()

        val index = selectedId?.let { ids.indexOf(it) } ?: -1
        if (index >= 0) {
            destinationSpinner.setSelection(index)
        }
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

        val myId = meshNode.myId
        val manual = manualIdInput.text.toString().trim()

        /*
         * Elle ID girildiyse o kullanılır (menzil dışındaki
         * bir cihaza göndermek için). Girilmediyse listeden seçilen.
         */
        val destination = if (manual.isNotEmpty()) {
            InputRules.parseNodeId(manual, myId) ?: run {
                toast("Geçersiz ID: 8 hex karakter, 00000000/FFFFFFFF ve kendi ID'n olamaz")
                return
            }
        } else {
            destinationIds.getOrNull(destinationSpinner.selectedItemPosition) ?: run {
                toast("Hedef yok: listeden seç veya ID'yi elle gir")
                return
            }
        }

        val text = messageInput.text.toString()

        if (!InputRules.isMessageValid(text)) {
            toast("Mesaj boş olamaz ve en fazla ${Packet.MAX_TEXT_SIZE} byte olabilir")
            return
        }

        meshNode.sendMessage(destination, text)
        toast("${Packet.idToHex(destination)} hedefine gönderildi")
    }

    private fun applyFilter() {

        val ignored = InputRules.parseNodeIdList(
            filterInput.text.toString(),
            meshNode.myId
        ) ?: run {
            toast("Filtrede geçersiz ID var: her biri 8 hex karakter olmalı")
            return
        }

        currentConfig = MeshConfig(ignoredNodeIds = ignored)

        if (!permissionsGranted) {
            toast("Filtre kaydedildi; izinler verilince uygulanacak")
            return
        }

        val running = latestSnapshot?.running == true

        if (running) {
            // Ağ durunca onSnapshot yeni ayarla yeniden başlatır.
            restartPending = true
            meshNode.stop()
            toast("Ağ yeni filtreyle yeniden başlatılıyor")
        } else {
            startMeshNetwork()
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
}
