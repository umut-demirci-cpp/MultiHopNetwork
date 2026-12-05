package com.bil499.multihopnetwork.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.bil499.multihopnetwork.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/*
 * Ekranın kullanıcı işlemleri. Ekran bunları çağırır,
 * MainActivity bunları MeshScreenModel'e bağlar.
 */
class MeshActions(
    val onSelectConversation: (Int?) -> Unit,
    val onConversationVisible: (Boolean) -> Unit,
    val onSend: (String) -> Boolean,
    val onSendTo: (Int, String) -> Boolean,
    val onSetAlias: (Int, String) -> Unit,
    val onAddContact: (String, String) -> String?,
    val onRemoveContact: (Int) -> Unit,
    val onSetIgnored: (Int, Boolean) -> Unit,
    val onApplyFilter: () -> Unit,
    val onClearFilter: () -> Unit,
    val onSetDebugDetails: (Boolean) -> Unit,
    val onRequestPermissions: () -> Unit,
    val onSetNetworkEnabled: (Boolean) -> Unit,
    val onEnableBluetooth: () -> Unit,
    val onOpenBluetoothSettings: () -> Unit
) {
    companion object {
        // Önizlemeler için hiçbir şey yapmayan işlemler.
        val None = MeshActions(
            {}, {}, { true }, { _, _ -> true }, { _, _ -> }, { _, _ -> null }, {},
            { _, _ -> }, {}, {}, {}, {}, {}, {}, {}
        )
    }
}

/*
 * Uygulamanın tamamı.
 *
 * Müşteri iki ekran görür: sohbetler listesi ve sohbet. Teknik her şey
 * (harita, bağlantılar, hop, dBm, demo modu) sol üstteki Debug
 * düğmesiyle açılan pencerededir.
 */
@Composable
fun MeshApp(
    state: MeshUiState,
    actions: MeshActions,
    startInDebug: Boolean = false,
    initialDebugTab: DebugTab = DebugTab.MAP
) {
    var debugOpen by rememberSaveable { mutableStateOf(startInDebug) }

    val chat = state.selectedId?.let { state.device(it) }

    // Sohbet ekranda görünüyorsa mesajları okunmuş sayılır.
    LaunchedEffect(chat?.id, debugOpen) {
        actions.onConversationVisible(chat != null && !debugOpen)
    }

    // Geri tuşu sohbetten listeye döner.
    BackHandler(enabled = chat != null && !debugOpen) {
        actions.onSelectConversation(null)
    }

    if (chat != null && !state.permissionsMissing) {
        ChatScreen(
            state = state,
            device = chat,
            actions = actions,
            onBack = { actions.onSelectConversation(null) },
            onOpenDebug = { debugOpen = true }
        )
    } else {
        ChatListScreen(
            state = state,
            actions = actions,
            onOpenDebug = { debugOpen = true },
            topBarTrailing = {
                if (!state.permissionsMissing) {
                    NetworkSwitch(state.networkEnabled, actions.onSetNetworkEnabled)
                }
            }
        )
    }

    if (debugOpen) {
        DebugDialog(
            state = state,
            actions = actions,
            initialTab = initialDebugTab,
            onOpenChat = { id ->
                actions.onSelectConversation(id)
                debugOpen = false
            },
            onClose = { debugOpen = false }
        )
    }
}

/*
 * Ana ekranın üst çubuğu: solda Debug, ortada uygulamanın adı,
 * sağda ek düğmeler (Bluetooth).
 */
@Composable
fun MainTopBar(
    onOpenDebug: () -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenDebug,
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Text("Debug")
            }

            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_logo),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.height(28.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Hoppidik",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(Modifier.align(Alignment.CenterEnd)) { trailing() }
        }
    }
}

/*
 * "Ağa bağlan / Ağdan ayrıl" anahtarı. Kapalıyken bu telefon ne
 * mesaj alır ne de başkalarının mesajlarını iletir.
 */
@Composable
fun NetworkSwitch(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Ağ",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(6.dp))
        Switch(checked = enabled, onCheckedChange = onChange)
    }
}

@Composable
fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Bluetooth izni gerekli",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Hoppidik yakındaki telefonları bulmak, onlara bağlanmak ve " +
                    "mesajları iletmek için Bluetooth'u kullanır. İnternet gerekmez.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("İzin ver") }
    }
}
