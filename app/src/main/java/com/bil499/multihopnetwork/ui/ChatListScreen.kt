package com.bil499.multihopnetwork.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * Ana ekran: sohbetler listesi. Her satırda kişinin ismi, son mesaj,
 * saat, okunmamış sayısı ve çevrimiçi noktası. Sağ altta "Kişi ekle".
 */
@Composable
fun ChatListScreen(
    state: MeshUiState,
    actions: MeshActions,
    onOpenDebug: () -> Unit,
    topBarTrailing: @Composable () -> Unit = {},
    header: @Composable () -> Unit = { NetworkBanner(state, actions) }
) {
    var adding by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = { MainTopBar(onOpenDebug, topBarTrailing) },
        floatingActionButton = {
            if (!state.permissionsMissing) {
                ExtendedFloatingActionButton(
                    onClick = { adding = true },
                    icon = { Text("+", style = MaterialTheme.typography.titleLarge) },
                    text = { Text("Kişi ekle") }
                )
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.permissionsMissing) {
                PermissionScreen(actions.onRequestPermissions)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    item { header() }

                    if (state.devices.isEmpty()) {
                        item { EmptyChats() }
                    }

                    items(state.chatList, key = { it.id }) { device ->
                        ChatRow(
                            device = device,
                            showDetails = state.showDebugDetails,
                            onClick = { actions.onSelectConversation(device.id) }
                        )
                        HorizontalDivider(Modifier.padding(start = 80.dp))
                    }
                }
            }
        }
    }

    if (adding) {
        AddContactDialog(
            myHex = state.myHex,
            onAdd = { id, name ->
                val error = actions.onAddContact(id, name)
                if (error == null) adding = false
                error
            },
            onDismiss = { adding = false }
        )
    }
}

/*
 * Listenin üstündeki kısa bilgi: kaç kişi çevrimiçi ve bu telefonun
 * ID'si (kişi eklerken karşı tarafa söylenecek numara).
 */
@Composable
fun NetworkBanner(state: MeshUiState, actions: MeshActions) {

    val online = state.devices.count { it.reachable }

    if (!state.bluetoothOn) {
        OfflineCard(
            title = "Bluetooth kapalı",
            text = "Hoppidik telefonlar arasında Bluetooth ile çalışır. " +
                    "Açınca ağa kendiliğinden bağlanırsın.",
            button = "Bluetooth'u aç",
            onClick = actions.onEnableBluetooth
        )
    } else if (!state.networkEnabled) {
        OfflineCard(
            title = "Ağdan ayrıldın",
            text = "Şu an mesaj alamaz ve gönderemezsin; başkalarının mesajlarını " +
                    "da iletmezsin.",
            button = "Ağa bağlan",
            onClick = { actions.onSetNetworkEnabled(true) }
        )
    }

    // Kart görünüyorsa durum zaten orada yazıyor.
    val cardShown = !state.bluetoothOn || !state.networkEnabled

    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        if (!cardShown) {
            Text(
                text = when {
                    state.offlineReason != null -> state.offlineReason!!
                    online == 0 -> "Yakında kimse yok"
                    else -> "$online kişi çevrimiçi"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = "Senin ID'n: ${state.myHex}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun OfflineCard(title: String, text: String, button: String, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onClick) { Text(button) }
        }
    }
}

@Composable
private fun ChatRow(device: DeviceUi, showDetails: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(device)
        Spacer(Modifier.width(16.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = device.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (device.unread > 0) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val preview = device.lastMessage?.let { (if (device.lastMessageOutgoing) "Sen: " else "") + it }
            Text(
                text = when {
                    showDetails -> device.statusLabel()
                    preview != null -> preview
                    else -> device.presenceLabel()
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (device.unread > 0) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End) {
            device.lastMessageTime?.let {
                Text(
                    formatShortClock(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            UnreadBadge(device.unread)
        }
    }
}

@Composable
private fun EmptyChats() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Henüz kimse yok",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Uygulaması açık olan yakındaki telefonlar burada kendiliğinden görünür. " +
                    "Uzaktaki birini ID'siyle eklemek için 'Kişi ekle'ye dokun.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/*
 * Rehbere kişi ekleme: telefon numarası kaydetmek gibi, karşı tarafın
 * 8 haneli ID'si ve bir isim. Hata varsa pencere açık kalır ve
 * hata kutunun altında yazar.
 */
@Composable
fun AddContactDialog(
    myHex: String,
    onAdd: (id: String, name: String) -> String?,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var id by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kişi ekle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(AliasBook.MAX_LENGTH); error = null },
                    label = { Text("İsim") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                )
                OutlinedTextField(
                    value = id,
                    onValueChange = { id = it.filter { c -> !c.isWhitespace() }.uppercase().take(8); error = null },
                    label = { Text("ID (8 haneli)") },
                    placeholder = { Text("ör. 0B0B0B0B") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = {
                        Text(error ?: "Karşı tarafın ID'si, onun uygulamasında listenin üstünde yazar. Seninki: $myHex")
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { error = onAdd(id, name) }) { Text("Ekle") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Vazgeç") }
        }
    )
}
