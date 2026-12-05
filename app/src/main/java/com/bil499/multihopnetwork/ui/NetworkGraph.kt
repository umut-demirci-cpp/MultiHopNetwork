package com.bil499.multihopnetwork.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bil499.multihopnetwork.neighbor.NeighborState
import com.bil499.multihopnetwork.ui.theme.StatusColors
import kotlin.math.hypot
import kotlin.math.min

/*
 * Debug penceresinin Harita sekmesi: bu telefon ortada, komşular iç
 * halkada, uzaktaki cihazlar ulaşıldıkları komşunun arkasında.
 * Bir cihaza dokununca onunla sohbet açılır.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapTab(state: MeshUiState, onOpenChat: (Int) -> Unit) {

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(Modifier.fillMaxWidth()) {
            NetworkGraph(
                state = state,
                onNodeTap = onOpenChat,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .padding(8.dp)
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill("${state.activeNeighborCount} komşu", StatusColors.Active)
            StatusPill("${state.remoteCount} uzak cihaz", StatusColors.Remote)
            if (state.appliedFilter.isNotEmpty()) {
                StatusPill(
                    "Demo modu: ${state.appliedFilter.size} cihaz yok sayılıyor",
                    StatusColors.Ignored
                )
            }
        }

        if (state.devices.isNotEmpty()) {
            Text(
                "Cihazlar",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Card(Modifier.fillMaxWidth()) {
                state.devices.forEachIndexed { index, device ->
                    if (index > 0) HorizontalDivider()
                    DeviceRow(device, onClick = { onOpenChat(device.id) })
                }
            }
        }

        Text(
            text = if (state.devices.none { it.kind != DeviceKind.OFFLINE }) {
                "Yakındaki telefonlar aranıyor. Diğer telefonlarda da uygulamanın açık " +
                        "olduğundan emin olun."
            } else {
                "Düz çizgi: doğrudan bağlantı. Mavi çizgi: mesajların o cihaza ulaştığı yol. " +
                        "Bir cihaza dokunarak onunla mesajlaşın."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/*
 * Haritanın altındaki cihaz satırı: durum noktası, isim, durum yazısı.
 * Dokununca sohbet açılır.
 */
@Composable
private fun DeviceRow(device: DeviceUi, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("●", color = device.statusColor())
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(device.name, fontWeight = FontWeight.SemiBold)
            Text(
                text = device.statusLabel() + if (device.ignored) " · yok sayılıyor" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        UnreadBadge(device.unread)
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            SignalBars(device.rssi)
            device.rssi?.let {
                Text(
                    "$it dBm",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun NetworkGraph(
    state: MeshUiState,
    onNodeTap: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = remember(state.myId, state.devices) {
        NetworkLayout.compute(state.myId, state.devices)
    }
    val devicesById = remember(state.devices) { state.devices.associateBy { it.id } }

    val measurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme

    // Merkezden yayılan radar halkası: ağın canlı olduğunu gösterir.
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse"
    )

    Canvas(
        modifier = modifier.pointerInput(layout) {
            detectTapGestures { tap ->
                val center = Offset(size.width / 2f, size.height / 2f)
                val scale = min(size.width, size.height) / 2f * GRAPH_SCALE
                val hitRadius = NODE_RADIUS.toPx() * 1.6f

                layout.positions
                    .filterKeys { it != state.myId }
                    .minByOrNull { (_, p) ->
                        hypot(center.x + p.x * scale - tap.x, center.y + p.y * scale - tap.y)
                    }
                    ?.takeIf { (_, p) ->
                        hypot(center.x + p.x * scale - tap.x, center.y + p.y * scale - tap.y) <= hitRadius
                    }
                    ?.let { (id, _) -> onNodeTap(id) }
            }
        }
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val scale = min(size.width, size.height) / 2f * GRAPH_SCALE
        val nodeRadius = NODE_RADIUS.toPx()

        fun at(p: NetworkLayout.Point) = Offset(center.x + p.x * scale, center.y + p.y * scale)

        // Halkalar.
        val ringEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 10f))
        for (radius in listOf(NetworkLayout.INNER_RADIUS, NetworkLayout.OUTER_RADIUS)) {
            drawCircle(
                color = colors.outlineVariant,
                radius = radius * scale,
                center = center,
                style = Stroke(width = 1.dp.toPx(), pathEffect = ringEffect)
            )
        }

        // Radar halkası.
        drawCircle(
            color = colors.primary.copy(alpha = 0.35f * (1f - pulse)),
            radius = nodeRadius + pulse * NetworkLayout.INNER_RADIUS * scale,
            center = center,
            style = Stroke(width = 2.dp.toPx())
        )

        // Bağlantılar.
        val weakEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
        for (edge in layout.edges) {
            val from = layout.positions[edge.fromId] ?: continue
            val to = layout.positions[edge.toId] ?: continue

            val (color, width, effect) = when (edge.kind) {
                NetworkLayout.EdgeKind.NEIGHBOR_ACTIVE -> Triple(StatusColors.Active, 3.dp, null)
                NetworkLayout.EdgeKind.NEIGHBOR_WEAK -> Triple(StatusColors.Silent, 2.dp, weakEffect)
                NetworkLayout.EdgeKind.ROUTE -> Triple(StatusColors.Remote, 3.dp, null)
            }

            drawLine(
                color = color.copy(alpha = 0.8f),
                start = at(from),
                end = at(to),
                strokeWidth = width.toPx(),
                pathEffect = effect
            )
        }

        // Cihazlar.
        for ((id, p) in layout.positions) {
            if (id == state.myId) continue
            val device = devicesById[id] ?: continue
            drawDevice(device, at(p), nodeRadius, measurer, colors.onSurface, colors.surface)
        }

        // Bu telefon en üstte.
        drawCircle(colors.primary, nodeRadius * 1.25f, center)
        drawCenteredText(
            measurer, "BEN", center,
            TextStyle(color = colors.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        )
        drawCenteredText(
            measurer, shorten(state.myName), center + Offset(0f, nodeRadius * 1.25f + 12.dp.toPx()),
            TextStyle(color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

private fun DrawScope.drawDevice(
    device: DeviceUi,
    center: Offset,
    radius: Float,
    measurer: TextMeasurer,
    textColor: Color,
    background: Color
) {
    val color = device.statusColor()
    val faded = device.neighborState != NeighborState.ACTIVE && device.kind != DeviceKind.REMOTE

    drawCircle(background, radius, center)
    drawCircle(color.copy(alpha = if (faded) 0.25f else 0.85f), radius, center)

    // Yok sayılan cihaz kırmızı halkayla.
    if (device.ignored) {
        drawCircle(
            color = StatusColors.Ignored,
            radius = radius + 3.dp.toPx(),
            center = center,
            style = Stroke(width = 2.dp.toPx())
        )
    }

    // Dairenin içinde ismin ilk harfi.
    drawCenteredText(
        measurer, device.name.take(1).uppercase(), center,
        TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    )

    // Altında isim ve uzak cihazlar için hop sayısı.
    val below = center + Offset(0f, radius + 12.dp.toPx())
    drawCenteredText(
        measurer, shorten(device.name), below,
        TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    )

    if (device.kind == DeviceKind.REMOTE && device.hops != null) {
        drawCenteredText(
            measurer, "${device.hops} hop", below + Offset(0f, 15.dp.toPx()),
            TextStyle(color = StatusColors.Remote, fontSize = 11.sp)
        )
    }

    // Okunmamış mesaj noktası.
    if (device.unread > 0) {
        drawCircle(
            color = StatusColors.Ignored,
            radius = 5.dp.toPx(),
            center = center + Offset(radius * 0.75f, -radius * 0.75f)
        )
    }
}

private fun DrawScope.drawCenteredText(
    measurer: TextMeasurer,
    text: String,
    center: Offset,
    style: TextStyle
) {
    val result = measurer.measure(text, style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    drawText(
        result,
        topLeft = Offset(
            center.x - result.size.width / 2f,
            center.y - result.size.height / 2f
        )
    )
}

private fun shorten(name: String) = if (name.length > 12) name.take(11) + "…" else name

// Haritanın kenarda etiketlere yer bırakacak ölçeği.
private const val GRAPH_SCALE = 0.82f

private val NODE_RADIUS = 20.dp
