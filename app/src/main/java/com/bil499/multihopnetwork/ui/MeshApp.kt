package com.bil499.multihopnetwork.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bil499.multihopnetwork.ui.theme.StatusColors

/*
 * Ekranın kullanıcı işlemleri. Ekran bunları çağırır,
 * MainActivity bunları MeshScreenModel'e bağlar.
 */
class MeshActions(
    val onSelectConversation: (Int?) -> Unit,
    val onConversationVisible: (Boolean) -> Unit,
    val onSend: (String) -> Boolean,
    val onSetAlias: (Int, String) -> Unit,
    val onSetIgnored: (Int, Boolean) -> Unit,
    val onApplyFilter: () -> Unit,
    val onClearFilter: () -> Unit,
    val onRequestPermissions: () -> Unit
) {
    companion object {
        // Önizlemeler için hiçbir şey yapmayan işlemler.
        val None = MeshActions({}, {}, { true }, { _, _ -> }, { _, _ -> }, {}, {}, {})
    }
}

enum class MeshTab(val label: String, val glyph: String) {
    NETWORK("Ağ", "◉"),
    MESSAGES("Mesajlar", "✉"),
    DEVICES("Cihazlar", "☰"),
    DEVELOPER("Geliştirici", "⚙")
}

/*
 * Uygulamanın tamamı: üstte kimlik ve ağ durumu,
 * altta sekmeler, ortada seçili sekmenin ekranı.
 */
@Composable
fun MeshApp(
    state: MeshUiState,
    actions: MeshActions,
    initialTab: MeshTab = MeshTab.NETWORK
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }

    // Mesajlar sekmesi açıkken açık sohbetin mesajları okunmuş sayılır.
    LaunchedEffect(tab) {
        actions.onConversationVisible(tab == MeshTab.MESSAGES)
    }

    val openChat: (Int) -> Unit = { id ->
        actions.onSelectConversation(id)
        tab = MeshTab.MESSAGES
    }

    Scaffold(
        topBar = { MeshHeader(state) },
        bottomBar = {
            NavigationBar {
                MeshTab.entries.forEach { item ->
                    val unread = if (item == MeshTab.MESSAGES) state.totalUnread else 0
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = {
                            Box {
                                Text(item.glyph, style = MaterialTheme.typography.titleLarge)
                                UnreadBadge(
                                    unread,
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(start = 18.dp)
                                )
                            }
                        },
                        label = { Text(item.label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
            if (state.permissionsMissing) {
                PermissionScreen(actions.onRequestPermissions)
            } else {
                when (tab) {
                    MeshTab.NETWORK -> NetworkScreen(state, onOpenChat = openChat)
                    MeshTab.MESSAGES -> MessagesScreen(state, actions)
                    MeshTab.DEVICES -> DevicesScreen(state, actions, onOpenChat = openChat)
                    MeshTab.DEVELOPER -> DeveloperScreen(state)
                }
            }
        }
    }
}

/*
 * Üst bilgi: bu telefonun ismi ve ID'si, ağın durumu.
 */
@Composable
private fun MeshHeader(state: MeshUiState) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = state.myName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                // İsim yoksa başlık zaten ID'dir; ikinci kez yazmak yerine yol göster.
                Text(
                    text = if (state.myAlias != null) state.myHex else "İsim vermek için: Cihazlar",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (state.myAlias != null) FontFamily.Monospace else null,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                if (state.running) {
                    StatusPill("Ağ çalışıyor", StatusColors.Active)
                } else {
                    StatusPill("Ağ durdu", StatusColors.Silent)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${state.activeNeighborCount} komşu · ${state.remoteCount} uzak",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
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
            text = "Uygulama yakındaki telefonları bulmak, onlara bağlanmak ve " +
                    "mesajları iletmek için Bluetooth'u kullanır.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("İzin ver") }
    }
}
