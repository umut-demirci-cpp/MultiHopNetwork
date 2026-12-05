package com.bil499.multihopnetwork.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.ui.theme.StatusColors

enum class DebugTab(val title: String) {
    MAP("Harita"),
    LINKS("Bağlantılar"),
    MESSAGES("Mesajlar"),
    TEST("Test"),
    DEMO("Demo")
}

/*
 * Debug penceresi: müşterinin görmediği her şey burada.
 * Harita, komşu ve yol tabloları, bütün mesajların teslim/hop
 * bilgisi, ID ile doğrudan gönderme ve demo modu (yok sayma).
 */
@Composable
fun DebugDialog(
    state: MeshUiState,
    actions: MeshActions,
    initialTab: DebugTab,
    onOpenChat: (Int) -> Unit,
    onClose: () -> Unit
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(Modifier.fillMaxSize()) {
            DebugScreen(state, actions, initialTab, onOpenChat, onClose)
        }
    }
}

@Composable
fun DebugScreen(
    state: MeshUiState,
    actions: MeshActions,
    initialTab: DebugTab,
    onOpenChat: (Int) -> Unit,
    onClose: () -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var renamingSelf by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        DebugHeader(state, actions, onRename = { renamingSelf = true }, onClose = onClose)

        PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 8.dp) {
            DebugTab.entries.forEach { t ->
                Tab(
                    selected = tab == t,
                    onClick = { tab = t },
                    text = { Text(t.title) }
                )
            }
        }

        Box(Modifier.weight(1f)) {
            when (tab) {
                DebugTab.MAP -> MapTab(state, onOpenChat)
                DebugTab.LINKS -> LinksTab(state)
                DebugTab.MESSAGES -> MessagesTab(state)
                DebugTab.TEST -> TestTab(state, actions)
                DebugTab.DEMO -> DemoTab(state, actions)
            }
        }
    }

    if (renamingSelf) {
        RenameDialog(
            title = "Bu telefonun ismi",
            initial = state.myAlias ?: "",
            onConfirm = {
                actions.onSetAlias(state.myId, it)
                renamingSelf = false
            },
            onDismiss = { renamingSelf = false }
        )
    }
}

@Composable
private fun DebugHeader(
    state: MeshUiState,
    actions: MeshActions,
    onRename: () -> Unit,
    onClose: () -> Unit
) {
    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Debug",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClose) { Text("Kapat") }
        }

        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            ),
            modifier = Modifier.padding(end = 8.dp)
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Bu telefon · ${state.myName}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            "ID ${state.myHex}",
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    TextButton(onClick = onRename) { Text("İsim ver") }
                }
                Text(
                    text = (state.offlineReason ?: "Ağ çalışıyor") +
                            " · ${state.activeNeighborCount} komşu · ${state.remoteCount} uzak",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Bluetooth " + if (state.bluetoothOn) "açık" else "kapalı",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.bluetoothOn) {
                        TextButton(onClick = actions.onOpenBluetoothSettings) {
                            Text("Bluetooth ayarları")
                        }
                    } else {
                        TextButton(onClick = actions.onEnableBluetooth) { Text("Aç") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Ağa bağlı",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = state.networkEnabled,
                        onCheckedChange = actions.onSetNetworkEnabled
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Sohbette teknik detayları göster",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = state.showDebugDetails,
                        onCheckedChange = actions.onSetDebugDetails
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
    }
}

// --- Bağlantılar: komşu ve yol tabloları ---

@Composable
private fun LinksTab(state: MeshUiState) {

    val now = SystemClock.elapsedRealtime()
    fun nameOf(id: Int) = state.device(id)?.name ?: Packet.idToHex(id)

    TabColumn {
        Section("Komşular (1 hop)") {
            if (state.rawNeighbors.isEmpty()) Mono("(boş)")
            state.rawNeighbors.forEachIndexed { index, n ->
                if (index > 0) HorizontalDivider()
                val device = state.device(n.nodeId)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        nameOf(n.nodeId),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    SignalBars(n.rssi)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        n.rssi?.let { "$it dBm" } ?: "– dBm",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (device != null) StatusPill(device.statusLabel(), device.statusColor())
                val hello = n.lastHelloAt?.let { "${(now - it) / 1000} sn önce" } ?: "–"
                Mono(
                    "${Packet.idToHex(n.nodeId)}  ${n.state}\n" +
                            "bağlantı: ${if (n.linkReady) "hazır" else "yok"}   son HELLO: $hello\n" +
                            "gönder: ${n.sendAddress ?: "–"}\n" +
                            "al:     ${n.receiveAddress ?: "–"}"
                )
            }
        }

        Section("Yol tablosu") {
            if (state.routes.isEmpty()) Mono("(boş)")
            state.routes.forEachIndexed { index, r ->
                if (index > 0) HorizontalDivider()
                Text(
                    "${nameOf(r.destination)} → ${nameOf(r.nextHop)} üzerinden",
                    fontWeight = FontWeight.SemiBold
                )
                Mono(
                    "${Packet.idToHex(r.destination)} -> ${Packet.idToHex(r.nextHop)}  " +
                            "${r.hopCount} hop  (${(now - r.updateAt) / 1000} sn önce)"
                )
            }
        }
    }
}

// --- Mesajlar: sayaçlar ve bütün mesajlar ---

@Composable
private fun MessagesTab(state: MeshUiState) {
    TabColumn {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Gönderilen", state.sentCount, Modifier.weight(1f))
            StatCard("Teslim", state.deliveredCount, Modifier.weight(1f))
            StatCard("Başarısız", state.failedCount, Modifier.weight(1f))
            StatCard("Gelen", state.receivedCount, Modifier.weight(1f))
        }

        Section("Gelen / giden mesajlar") {
            if (state.allMessages.isEmpty()) Mono("(henüz mesaj yok)")
            state.allMessages.forEachIndexed { index, m ->
                if (index > 0) HorizontalDivider()
                val peer = state.device(m.peerId)?.name ?: Packet.idToHex(m.peerId)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (m.outgoing) "→ $peer" else "← $peer",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        formatClock(m.wallTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(m.text, style = MaterialTheme.typography.bodyMedium)
                if (m.outgoing) {
                    DeliveryTicks(m.status, withText = true)
                } else {
                    val hops = m.hops ?: 1
                    Text(
                        if (hops <= 1) "1 hop · doğrudan" else "$hops hop",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hops <= 1) StatusColors.Active else StatusColors.Remote,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// --- Test: hedef seçip doğrudan gönderme ---

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TestTab(state: MeshUiState, actions: MeshActions) {

    var target by rememberSaveable { mutableStateOf<Int?>(null) }
    var manualId by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }

    val manualTarget = InputRules.parseNodeId(manualId, state.myId)
    val destination = if (manualId.isNotBlank()) manualTarget else target
    val lastStatus = state.allMessages.firstOrNull { it.outgoing }

    TabColumn {
        Text(
            "Bir hedef seç (ya da ID yaz) ve mesaj gönder. Rehberde olmasa da gider; " +
                    "teslim durumu aşağıda ve Mesajlar sekmesinde görünür.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Section("Hedef") {
            if (state.devices.isEmpty()) Mono("(görülen cihaz yok)")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.devices.forEach { d ->
                    FilterChip(
                        selected = manualId.isBlank() && target == d.id,
                        onClick = { target = d.id; manualId = "" },
                        label = { Text(d.name) },
                        leadingIcon = { Text("●", color = d.statusColor()) }
                    )
                }
            }
            OutlinedTextField(
                value = manualId,
                onValueChange = { manualId = it.filter { c -> !c.isWhitespace() }.uppercase().take(8) },
                label = { Text("ya da ID (8 haneli)") },
                singleLine = true,
                isError = manualId.isNotBlank() && manualTarget == null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Section("Mesaj") {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Test mesajı") },
                supportingText = {
                    Text("${InputRules.messageByteCount(text)} / ${Packet.MAX_TEXT_SIZE} byte")
                },
                isError = text.isNotEmpty() && !InputRules.isMessageValid(text),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val dest = destination ?: return@Button
                    if (actions.onSendTo(dest, text)) text = ""
                },
                enabled = state.running && destination != null && InputRules.isMessageValid(text)
            ) {
                Text(
                    destination?.let { "${state.device(it)?.name ?: Packet.idToHex(it)} hedefine gönder" }
                        ?: "Hedef seç"
                )
            }
            lastStatus?.let { m ->
                val peer = state.device(m.peerId)?.name ?: Packet.idToHex(m.peerId)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Son gönderilen → $peer: ",
                        style = MaterialTheme.typography.bodySmall
                    )
                    DeliveryTicks(m.status, withText = true)
                }
            }
        }
    }
}

// --- Demo: yok sayma filtresi ---

@Composable
private fun DemoTab(state: MeshUiState, actions: MeshActions) {
    TabColumn {
        Section("Demo modu") {
            Text(
                "Aynı odadaki telefonlarla multi-hop bir ağ kurmak için cihazlarda 'Yok say'ı " +
                        "aç ve Uygula'ya bas. Filtre iki telefonda da kurulmalı: A, C'yi yok " +
                        "sayıyorsa C de A'yı yok saymalı.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val applied = state.appliedFilter
                .map { id -> state.device(id)?.name ?: Packet.idToHex(id) }
                .sorted()

            if (applied.isEmpty()) {
                StatusPill("Filtre yok", StatusColors.Active)
            } else {
                StatusPill("Yok sayılıyor: ${applied.joinToString(", ")}", StatusColors.Ignored)
            }

            if (state.filterDirty) {
                Text(
                    "Uygulanmamış değişiklik var.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusColors.Connecting,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = actions.onApplyFilter, enabled = state.filterDirty) {
                    Text("Uygula")
                }
                OutlinedButton(
                    onClick = actions.onClearFilter,
                    enabled = state.appliedFilter.isNotEmpty() || state.pendingFilter.isNotEmpty()
                ) { Text("Filtreyi temizle") }
            }
        }

        Section("Cihazlar") {
            if (state.devices.isEmpty()) Mono("(görülen cihaz yok)")
            state.devices.forEachIndexed { index, d ->
                if (index > 0) HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${d.hex} · ${d.statusLabel()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Yok say",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (d.ignoredPending) StatusColors.Ignored
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = d.ignoredPending,
                        onCheckedChange = { actions.onSetIgnored(d.id, it) }
                    )
                }
            }
        }
    }
}

// --- Ortak parçalar ---

@Composable
private fun TabColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        content()
    }
}

@Composable
private fun StatCard(label: String, value: Int, modifier: Modifier) {
    Card(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                value.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun Mono(text: String) {
    Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}
