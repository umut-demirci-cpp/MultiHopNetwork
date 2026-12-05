package com.bil499.multihopnetwork.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.ui.theme.StatusColors

/*
 * Bir kişiyle sohbet: üstte geri, isim ve çevrimiçi durumu; ortada
 * mesaj balonları; altta yazma alanı. Hop sayısı gibi teknik
 * ayrıntılar yalnız Debug'da "teknik detaylar" açıksa görünür.
 */
@Composable
fun ChatScreen(
    state: MeshUiState,
    device: DeviceUi,
    actions: MeshActions,
    onBack: () -> Unit,
    onOpenDebug: () -> Unit
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmingRemove by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        ChatTopBar(
            device = device,
            showDetails = state.showDebugDetails,
            onBack = onBack,
            onRename = { renaming = true },
            onRemove = { confirmingRemove = true },
            onOpenDebug = onOpenDebug
        )

        Messages(
            messages = state.conversation,
            showDetails = state.showDebugDetails,
            reachable = device.reachable,
            modifier = Modifier.weight(1f)
        )

        HorizontalDivider()
        Composer(offlineReason = state.offlineReason, onSend = actions.onSend)
    }

    if (renaming) {
        RenameDialog(
            title = "Kişinin ismi",
            initial = device.alias ?: "",
            onConfirm = {
                actions.onSetAlias(device.id, it)
                renaming = false
            },
            onDismiss = { renaming = false }
        )
    }

    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = { confirmingRemove = false },
            title = { Text("Kişiyi sil") },
            text = {
                Text(
                    "${device.name} rehberden silinsin mi? Yakındaysa listede " +
                            "ID'siyle görünmeye devam eder."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingRemove = false
                    actions.onRemoveContact(device.id)
                }) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemove = false }) { Text("Vazgeç") }
            }
        )
    }
}

@Composable
private fun ChatTopBar(
    device: DeviceUi,
    showDetails: Boolean,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
    onOpenDebug: () -> Unit
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("←", style = MaterialTheme.typography.titleLarge)
            }

            Avatar(device, size = 40.dp)
            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    device.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (showDetails) "${device.hex} · ${device.statusLabel()}"
                    else device.presenceLabel(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (device.reachable) StatusColors.Active
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box {
                TextButton(onClick = { menuOpen = true }) {
                    Text("⋮", style = MaterialTheme.typography.titleLarge)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (device.saved) "İsmi değiştir" else "Rehbere kaydet") },
                        onClick = { menuOpen = false; onRename() }
                    )
                    if (device.saved) {
                        DropdownMenuItem(
                            text = { Text("Kişiyi sil") },
                            onClick = { menuOpen = false; onRemove() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Debug") },
                        onClick = { menuOpen = false; onOpenDebug() }
                    )
                }
            }
        }
    }
}

@Composable
private fun Messages(
    messages: List<ChatMessage>,
    showDetails: Boolean,
    reachable: Boolean,
    modifier: Modifier
) {
    if (messages.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (reachable) "Henüz mesaj yok. İlk mesajı sen gönder."
                else "Bu kişi şu an ulaşılamıyor. Mesajın yine de ağa gönderilir; " +
                        "yolda bir telefon ona ulaşabiliyorsa iletilir.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val listState = rememberLazyListState()

    // Yeni mesaj gelince en alta kaydır.
    LaunchedEffect(messages.size) {
        listState.animateScrollToItem(messages.size - 1)
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(messages, key = { it.key }) { message ->
            Bubble(message, showDetails)
        }
    }
}

@Composable
private fun Bubble(message: ChatMessage, showDetails: Boolean) {

    val colors = MaterialTheme.colorScheme

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.outgoing) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.outgoing) 18.dp else 4.dp,
                bottomEnd = if (message.outgoing) 4.dp else 18.dp
            ),
            color = if (message.outgoing) colors.primaryContainer else colors.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(message.text, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!message.outgoing && showDetails) {
                        val hops = message.hops ?: 1
                        Text(
                            text = "$hops hop",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hops <= 1) StatusColors.Active else StatusColors.Remote,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = formatShortClock(message.wallTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                    if (message.outgoing) {
                        DeliveryTicks(message.status, withText = showDetails)
                    }
                }
            }
        }
    }
}

/*
 * Yazma alanı. Byte sayacı yalnız sınıra yaklaşınca görünür.
 */
@Composable
fun Composer(offlineReason: String?, onSend: (String) -> Boolean) {

    val enabled = offlineReason == null

    var text by rememberSaveable { mutableStateOf("") }
    val bytes = InputRules.messageByteCount(text)
    val tooLong = bytes > Packet.MAX_TEXT_SIZE
    val nearLimit = bytes > Packet.MAX_TEXT_SIZE * 3 / 4

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            enabled = enabled,
            placeholder = { Text(offlineReason ?: "Mesaj yaz") },
            supportingText = if (nearLimit) {
                {
                    Text(
                        "$bytes / ${Packet.MAX_TEXT_SIZE} byte",
                        color = if (tooLong) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else null,
            isError = tooLong,
            maxLines = 4,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = { if (onSend(text)) text = "" },
            enabled = enabled && text.isNotBlank() && !tooLong
        ) {
            Text("Gönder")
        }
    }
}
