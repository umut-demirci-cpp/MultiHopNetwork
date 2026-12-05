package com.bil499.multihopnetwork.ui

import androidx.compose.material3.Surface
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
 * 2 hop uzakta, Dicle'ye şu an ulaşılamıyor. Oğuz yok sayılıyor.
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

    private const val T0 = 1_733_400_000_000

    val devices = listOf(
        device(BILGE, "Bilge", DeviceKind.NEIGHBOR, NeighborState.ACTIVE, rssi = -58)
            .copy(lastMessage = "Toplantı 3'te mi?", lastMessageTime = T0 - 600_000),
        device(UMUT, "Umut", DeviceKind.NEIGHBOR, NeighborState.ACTIVE, rssi = -74, unread = 2)
            .copy(lastMessage = "BLE tarafı hazır 👍", lastMessageTime = T0 + 60_000),
        device(OGUZ, "Oğuz", DeviceKind.REMOTE, hops = 2, viaId = BILGE, viaName = "Bilge", ignored = true)
            .copy(lastMessage = "Harika, multi-hop yol çalışıyor 🎉", lastMessageOutgoing = true, lastMessageTime = T0 + 10_000),
        device(DICLE, "Dicle", DeviceKind.OFFLINE)
    )

    val conversation = listOf(
        ChatMessage("o1", OGUZ, true, "Merhaba Oğuz, beni duyuyor musun?", DeliveryStatus.DELIVERED, null, T0),
        ChatMessage("i1", OGUZ, false, "Evet! Mesajın Bilge üzerinden geldi.", null, 2, T0 + 4_000),
        ChatMessage("o2", OGUZ, true, "Harika, multi-hop yol çalışıyor 🎉", DeliveryStatus.SENDING, null, T0 + 10_000)
    )

    private val others = listOf(
        ChatMessage("i2", BILGE, false, "Toplantı 3'te mi?", null, 1, T0 - 600_000),
        ChatMessage("i3", UMUT, false, "Testleri bitirdim", null, 1, T0 + 50_000),
        ChatMessage("i4", UMUT, false, "BLE tarafı hazır 👍", null, 1, T0 + 60_000)
    )

    // Sohbetler listesi: hiçbir sohbet açık değil.
    val state = MeshUiState(
        myId = NUR,
        myName = "Nur",
        myHex = Packet.idToHex(NUR),
        myAlias = "Nur",
        permissionsMissing = false,
        bluetoothOn = true,
        networkEnabled = true,
        running = true,
        devices = devices,
        selectedId = null,
        conversation = emptyList(),
        totalUnread = 2,
        allMessages = (conversation + others).sortedByDescending { it.wallTime },
        showDebugDetails = false,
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
        receivedCount = 4
    )

    // Oğuz ile sohbet açık.
    val chatState = state.copy(selectedId = OGUZ, conversation = conversation)
}

@Composable
private fun PreviewFrame(content: @Composable () -> Unit) {
    MultiHopNetworkTheme { content() }
}

@Preview(name = "Sohbetler", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatListPreview() = PreviewFrame {
    MeshApp(SampleData.state, MeshActions.None)
}

@Preview(name = "Sohbet", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatPreview() = PreviewFrame {
    MeshApp(SampleData.chatState, MeshActions.None)
}

@Preview(name = "Sohbet (teknik detaylı)", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatDetailsPreview() = PreviewFrame {
    MeshApp(SampleData.chatState.copy(showDebugDetails = true), MeshActions.None)
}

@Preview(name = "Debug · Harita", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun DebugMapPreview() = PreviewFrame {
    Surface { DebugScreen(SampleData.state, MeshActions.None, DebugTab.MAP, {}, {}) }
}

@Preview(name = "Debug · Bağlantılar", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun DebugLinksPreview() = PreviewFrame {
    Surface { DebugScreen(SampleData.state, MeshActions.None, DebugTab.LINKS, {}, {}) }
}

@Preview(name = "Debug · Test", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun DebugTestPreview() = PreviewFrame {
    Surface { DebugScreen(SampleData.state, MeshActions.None, DebugTab.TEST, {}, {}) }
}

@Preview(name = "Boş ağ", showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun EmptyPreview() = PreviewFrame {
    MeshApp(MeshUiState.initial(SampleData.NUR, Packet.idToHex(SampleData.NUR), null), MeshActions.None)
}
