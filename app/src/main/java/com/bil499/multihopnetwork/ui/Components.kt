package com.bil499.multihopnetwork.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.neighbor.NeighborState
import com.bil499.multihopnetwork.ui.theme.StatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Cihazın durum rengi.
fun DeviceUi.statusColor(): Color = when {
    neighborState == NeighborState.ACTIVE -> StatusColors.Active
    kind == DeviceKind.REMOTE -> StatusColors.Remote
    neighborState == NeighborState.CONNECTED ||
            neighborState == NeighborState.DISCOVERED -> StatusColors.Connecting
    else -> StatusColors.Silent
}

// Cihazın durumunu anlatan kısa yazı.
fun DeviceUi.statusLabel(): String = when {
    neighborState == NeighborState.ACTIVE -> "Komşu · 1 hop"
    kind == DeviceKind.REMOTE -> "$hops hop · $viaName üzerinden"
    neighborState == NeighborState.CONNECTED -> "Bağlandı, HELLO bekleniyor"
    neighborState == NeighborState.DISCOVERED -> "Bulundu, bağlanıyor"
    neighborState == NeighborState.INACTIVE -> "Sessiz, HELLO gelmiyor"
    else -> "Şu an ulaşılamıyor"
}

fun formatClock(wallTime: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(wallTime))

fun formatShortClock(wallTime: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(wallTime))

// Müşteriye gösterilen basit durum: teknik ayrıntı yok.
fun DeviceUi.presenceLabel(): String =
    if (reachable) "çevrimiçi" else "ulaşılamıyor"

// Profil dairelerinin renkleri; her cihaz ID'sine göre hep aynı renk.
private val AvatarColors = listOf(
    Color(0xFF00897B), Color(0xFF3949AB), Color(0xFF8E24AA), Color(0xFFD81B60),
    Color(0xFFF4511E), Color(0xFF6D4C41), Color(0xFF546E7A), Color(0xFF7CB342)
)

/*
 * Profil dairesi: ismin ilk harfi, ID'ye göre sabit renk ve
 * sağ altta çevrimiçi (yeşil) / ulaşılamıyor (gri) noktası.
 */
@Composable
fun Avatar(device: DeviceUi, size: Dp = 48.dp, showPresence: Boolean = true) {
    Box(Modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(AvatarColors[Math.floorMod(device.id, AvatarColors.size)]),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = device.name.take(1).uppercase(),
                color = Color.White,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (showPresence) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(size / 4)
                    .clip(CircleShape)
                    .background(if (device.reachable) StatusColors.Active else StatusColors.Silent)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

/*
 * Giden mesajın teslim işareti: ✓ gönderiliyor, ✓✓ teslim edildi,
 * ! iletilemedi. Ayrıntı açıksa yanında yazıyla da belirtilir.
 */
@Composable
fun DeliveryTicks(status: DeliveryStatus?, withText: Boolean) {
    val (mark, word, color) = when (status) {
        DeliveryStatus.DELIVERED -> Triple("✓✓", "Teslim edildi", StatusColors.Active)
        DeliveryStatus.FAILED -> Triple("!", "İletilemedi", StatusColors.Ignored)
        else -> Triple("✓", "Gönderiliyor", MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(
        text = if (withText || status == DeliveryStatus.FAILED) "$mark $word" else mark,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.SemiBold
    )
}

/*
 * İsim verme penceresi. Boş bırakılırsa isim silinir.
 */
@Composable
fun RenameDialog(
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

/*
 * Renkli nokta + yazı. Durumları ve sayıları göstermek için.
 */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/*
 * Sinyal gücü çubukları (4 çubuk). RSSI bilinmiyorsa hepsi soluk.
 * -55 dBm ve üstü güçlü, -90 dBm ve altı çok zayıf kabul edilir.
 */
@Composable
fun SignalBars(rssi: Int?, modifier: Modifier = Modifier) {

    val level = when {
        rssi == null -> 0
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -78 -> 2
        rssi >= -90 -> 1
        else -> 0
    }

    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.outlineVariant

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        for (bar in 1..4) {
            Box(
                Modifier
                    .width(4.dp)
                    .height((4 + bar * 3).dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (bar <= level) on else off)
            )
        }
    }
}

// Okunmamış mesaj sayısı rozeti.
@Composable
fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.error)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            color = MaterialTheme.colorScheme.onError,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}
