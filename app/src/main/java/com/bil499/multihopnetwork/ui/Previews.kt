package com.bil499.multihopnetwork.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.neighbor.Neighbor
import com.bil499.multihopnetwork.neighbor.NeighborState
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.routing.RouteEntry
import com.bil499.multihopnetwork.ui.theme.MultiHopNetworkTheme

/*
 * Önizleme ve ekran görüntüsü testleri için örnek ağ:
 * Nur'un telefonu; Bilge ve Umut komşu, Oğuz Bilge üzerinden
 * 2 atlamada, Dicle'ye şu an ulaşılamıyor. Oğuz yok sayılıyor.
 */
object SampleData {

    const val NUR = 0x0A0A0A0A
    const val BILGE = 0x0B0B0B0B
    const val OGUZ = 0x0C0C0C0C
    const val UMUT = 0x0D0D0D0D
    const val DICLE = 0x0E0E0E0E

    private fun device(
        id: Int,
        alias: String,
        kind: DeviceKind,
        state: NeighborState? = null,
        rssi: Int? = null,
        hops: Int? = null,
        viaId: Int? = null,
        viaName: String? = null,
        ignored: Boolean = false,
        unread: Int = 0
    ) = DeviceUi(
        id, Packet.idToHex(id), alias, kind, state, rssi, hops, viaId, viaName,
        ignored, ignored, unread
    )

    val devices = listOf(
        device(BILGE, "Bilge", DeviceKind.NEIGHBOR, NeighborState.ACTIVE, rssi = -58),
        device(UMUT, "Umut", DeviceKind.NEIGHBOR, NeighborState.ACTIVE, rssi = -74, unread = 2),
        device(OGUZ, "Oğuz", DeviceKind.REMOTE, hops = 2, viaId = BILGE, viaName = "Bilge", ignored = true),
        device(DICLE, "Dicle", DeviceKind.OFFLINE)
    )

    val conversation = listOf(
        ChatMessage("o1", true, "Merhaba Oğuz, beni duyuyor musun?", DeliveryStatus.DELIVERED, null, 1_733_400_000_000),
        ChatMessage("i1", false, "Evet! Mesajın Bilge üzerinden geldi.", null, 1, 1_733_400_004_000),
        ChatMessage("o2", true, "Harika, çok atlamalı yol çalışıyor 🎉", DeliveryStatus.SENDING, null, 1_733_400_010_000)
    )

    val state = MeshUiState(
        myId = NUR,
        myName = "Nur",
        myHex = Packet.idToHex(NUR),
        myAlias = "Nur",
        permissionsMissing = false,
        running = true,
        devices = devices,
        selectedId = OGUZ,
        conversation = conversation,
        totalUnread = 2,
        appliedFilter = setOf(OGUZ),
        pendingFilter = setOf(OGUZ),
        rawNeighbors = listOf(
            Neighbor(BILGE, "AA:00:00:00:00:0B", "CC:00:00:00:00:0B", -58, true, 0L, 0L, NeighborState.ACTIVE),
            Neighbor(UMUT, "AA:00:00:00:00:0D", "CC:00:00:00:00:0D", -74, true, 0L, 0L, NeighborState.ACTIVE)
        ),
        routes = listOf(RouteEntry(OGUZ, BILGE, 2, 0L)),
        sentCount = 2,
        deliveredCount = 1,
        failedCount = 0,
        receivedCount = 3
    )
}

@Composable
private fun PreviewFrame(content: @Composable () -> Unit) {
    MultiHopNetworkTheme { content() }
}

@Preview(name = "Ağ", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun NetworkPreview() = PreviewFrame {
    MeshApp(SampleData.state, MeshActions.None, MeshTab.NETWORK)
}

@Preview(name = "Mesajlar", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun MessagesPreview() = PreviewFrame {
    MeshApp(SampleData.state, MeshActions.None, MeshTab.MESSAGES)
}

@Preview(name = "Cihazlar", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun DevicesPreview() = PreviewFrame {
    MeshApp(SampleData.state, MeshActions.None, MeshTab.DEVICES)
}

@Preview(name = "Geliştirici", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun DeveloperPreview() = PreviewFrame {
    MeshApp(SampleData.state, MeshActions.None, MeshTab.DEVELOPER)
}

@Preview(name = "Boş ağ", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun EmptyPreview() = PreviewFrame {
    MeshApp(MeshUiState.initial(SampleData.NUR, Packet.idToHex(SampleData.NUR), null), MeshActions.None)
}
