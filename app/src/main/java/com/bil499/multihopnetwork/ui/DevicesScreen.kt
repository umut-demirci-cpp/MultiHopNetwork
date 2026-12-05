package com.bil499.multihopnetwork.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bil499.multihopnetwork.ui.theme.StatusColors

/*
 * Cihazlar: bu telefonun ismi, demo modu (yok sayma filtresi)
 * ve görülen her cihaz için isim, durum ve sinyal gücü.
 */
@Composable
fun DevicesScreen(
    state: MeshUiState,
    actions: MeshActions,
    onOpenChat: (Int) -> Unit
) {
    // İsmi düzenlenen cihaz; null ise pencere kapalı.
    var renaming by rememberSaveable { mutableStateOf<Int?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SelfCard(state, onRename = { renaming = state.myId }) }
        item { DemoModeCard(state, actions) }

        if (state.devices.isEmpty()) {
            item {
                Text(
                    "Henüz cihaz görülmedi.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        items(state.devices, key = { it.id }) { device ->
            DeviceCard(
                device = device,
                onRename = { renaming = device.id },
                onIgnoredChange = { actions.onSetIgnored(device.id, it) },
                onOpenChat = { onOpenChat(device.id) }
            )
        }
    }

    renaming?.let { id ->
        val current = if (id == state.myId) state.myAlias else state.device(id)?.alias
        RenameDialog(
            title = if (id == state.myId) "Bu telefonun ismi" else "Cihaz ismi",
            initial = current ?: "",
            onConfirm = { text ->
                actions.onSetAlias(id, text)
                renaming = null
            },
            onDismiss = { renaming = null }
        )
    }
}

@Composable
private fun SelfCard(state: MeshUiState, onRename: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Bu telefon", style = MaterialTheme.typography.labelMedium)
                Text(
                    state.myName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    state.myHex,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
            }
            TextButton(onClick = onRename) { Text("İsim ver") }
        }
    }
}

@Composable
private fun DemoModeCard(state: MeshUiState, actions: MeshActions) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Demo modu",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Aynı odadaki telefonlarla çok atlamalı bir ağ kurmak için aşağıdaki " +
                        "cihazlarda 'Yok say'ı aç ve Uygula'ya bas. Filtre iki telefonda da " +
                        "kurulmalı: A, C'yi yok sayıyorsa C de A'yı yok saymalı.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val applied = state.appliedFilter
                .mapNotNull { id -> state.device(id)?.name }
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
                Button(
                    onClick = actions.onApplyFilter,
                    enabled = state.filterDirty
                ) { Text("Uygula") }

                OutlinedButton(
                    onClick = actions.onClearFilter,
                    enabled = state.appliedFilter.isNotEmpty() || state.pendingFilter.isNotEmpty()
                ) { Text("Filtreyi temizle") }
            }
        }
    }
}

@Composable
private fun DeviceCard(
    device: DeviceUi,
    onRename: () -> Unit,
    onIgnoredChange: (Boolean) -> Unit,
    onOpenChat: () -> Unit
) {
    Card(onClick = onOpenChat) {
        Column(Modifier.padding(16.dp)) {

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            device.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.width(8.dp))
                        UnreadBadge(device.unread)
                    }
                    Text(
                        device.hex,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SignalBars(device.rssi)
            }

            Spacer(Modifier.padding(top = 8.dp))
            StatusPill(device.statusLabel(), device.statusColor())

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRename) { Text("İsim ver") }
                Spacer(Modifier.weight(1f))
                Text(
                    "Yok say",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (device.ignoredPending) StatusColors.Ignored
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = device.ignoredPending,
                    onCheckedChange = onIgnoredChange
                )
            }
        }
    }
}

@Composable
private fun RenameDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(AliasBook.MAX_LENGTH) },
                singleLine = true,
                placeholder = { Text("ör. Bilge") },
                supportingText = { Text("Boş bırakırsan isim silinir. Yalnız bu telefonda geçerli.") }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text("Kaydet") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Vazgeç") }
        }
    )
}
