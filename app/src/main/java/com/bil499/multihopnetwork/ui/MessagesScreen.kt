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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.ui.theme.StatusColors

/*
 * Sohbet ekranı: üstte cihaz seçimi, ortada mesajlar, altta yazma alanı.
 * Her giden mesajda teslim durumu, her gelen mesajda kaç aktarımla
 * geldiği yazar.
 */
@Composable
fun MessagesScreen(state: MeshUiState, actions: MeshActions) {

    Column(Modifier.fillMaxSize()) {

        DevicePicker(state, actions.onSelectConversation)
        HorizontalDivider()

        val selected = state.selectedId?.let { state.device(it) }

        if (selected == null) {
            EmptyHint(
                if (state.devices.isEmpty()) {
                    "Henüz cihaz görülmedi. Yakındaki telefonlar bulununca burada listelenir."
                } else {
                    "Mesajlaşmak için yukarıdan bir cihaz seç."
                },
                Modifier.weight(1f)
            )
        } else {
            ConversationHeader(selected)
            Conversation(state.conversation, Modifier.weight(1f))
        }

        HorizontalDivider()
        Composer(
            enabled = selected != null && state.running,
            onSend = actions.onSend
        )
    }
}

@Composable
private fun DevicePicker(state: MeshUiState, onSelect: (Int?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(state.devices, key = { it.id }) { device ->
            FilterChip(
                selected = device.id == state.selectedId,
                onClick = { onSelect(device.id) },
                label = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(device.name)
                        UnreadBadge(device.unread)
                    }
                },
                leadingIcon = {
                    StatusDot(device)
                }
            )
        }
    }
}

@Composable
private fun StatusDot(device: DeviceUi) {
    Text("●", color = device.statusColor())
}

@Composable
private fun ConversationHeader(device: DeviceUi) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = device.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        val note = when {
            device.reachable -> device.statusLabel()
            else -> device.statusLabel() + " · mesaj yine de ağa taşırılarak denenir"
        }
        Text(
            text = "${device.hex} · $note",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Conversation(messages: List<ChatMessage>, modifier: Modifier) {

    if (messages.isEmpty()) {
        EmptyHint("Henüz mesaj yok. İlk mesajı sen gönder.", modifier)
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
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(messages, key = { it.key }) { message ->
            MessageBubble(message)
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {

    val colors = MaterialTheme.colorScheme

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (message.outgoing) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (message.outgoing) 16.dp else 4.dp,
                bottomEnd = if (message.outgoing) 4.dp else 16.dp
            ),
            color = if (message.outgoing) colors.primaryContainer else colors.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(message.text, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatClock(message.wallTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                    if (message.outgoing) {
                        DeliveryLabel(message.status)
                    } else {
                        val hops = message.hopCount ?: 0
                        Text(
                            text = if (hops == 0) "doğrudan" else "$hops aktarımla",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hops == 0) StatusColors.Active else StatusColors.Remote,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveryLabel(status: DeliveryStatus?) {
    val (text, color) = when (status) {
        DeliveryStatus.DELIVERED -> "✓✓ Teslim edildi" to StatusColors.Active
        DeliveryStatus.FAILED -> "✗ Teslim edilemedi" to StatusColors.Ignored
        else -> "✓ Gönderiliyor" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun Composer(enabled: Boolean, onSend: (String) -> Boolean) {

    var text by rememberSaveable { mutableStateOf("") }
    val bytes = InputRules.messageByteCount(text)
    val tooLong = bytes > Packet.MAX_TEXT_SIZE

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            enabled = enabled,
            placeholder = { Text("Mesaj yaz") },
            supportingText = {
                Text(
                    "$bytes / ${Packet.MAX_TEXT_SIZE} byte",
                    color = if (tooLong) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            isError = tooLong,
            maxLines = 4,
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

@Composable
private fun EmptyHint(text: String, modifier: Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
