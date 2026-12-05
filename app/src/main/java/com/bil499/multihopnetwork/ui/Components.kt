package com.bil499.multihopnetwork.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
