package com.bil499.multihopnetwork.ui

import com.bil499.multihopnetwork.MeshConfig
import com.bil499.multihopnetwork.MeshSnapshot
import com.bil499.multihopnetwork.ReceivedMessage
import com.bil499.multihopnetwork.forwarding.DeliveryStatus
import com.bil499.multihopnetwork.forwarding.OutgoingMessage
import com.bil499.multihopnetwork.neighbor.Neighbor
import com.bil499.multihopnetwork.neighbor.NeighborState
import com.bil499.multihopnetwork.routing.RouteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class MeshScreenModelTest {

    private val me = 0x0A0A0A0A
    private val b = 0x0B0B0B0B
    private val c = 0x0C0C0C0C
    private val d = 0x0D0D0D0D

    // Ağa yapılan çağrıları kaydeden sahte MeshNode.
    private class FakeNetwork : MeshScreenModel.NetworkControl {
        val starts = mutableListOf<MeshConfig>()
        var stops = 0
        val sent = mutableListOf<Pair<Int, String>>()
        override fun start(config: MeshConfig) { starts.add(config) }
        override fun stop() { stops++ }
        override fun send(destination: Int, text: String) { sent.add(destination to text) }
    }

    private lateinit var network: FakeNetwork
    private lateinit var notes: MutableList<String>
    private lateinit var aliases: AliasBook
    private var elapsed = 0L
    private var wall = 1_000_000L
    private lateinit var model: MeshScreenModel

    @Before
    fun setUp() {
        network = FakeNetwork()
        notes = mutableListOf()
        aliases = AliasBook()
        elapsed = 100_000L
        model = MeshScreenModel(me, aliases, network, { notes.add(it) }, { elapsed }, { wall })
    }

    private fun neighbor(id: Int, state: NeighborState = NeighborState.ACTIVE) = Neighbor(
        nodeId = id, sendAddress = "AA", receiveAddress = "BB", rssi = -60,
        linkReady = true, lastHelloAt = 0L, lastSeenAt = 0L, state = state
    )

    private fun snapshot(
        running: Boolean = true,
        neighbors: List<Neighbor> = emptyList(),
        routes: List<RouteEntry> = emptyList(),
        outgoing: List<OutgoingMessage> = emptyList(),
        received: List<ReceivedMessage> = emptyList()
    ) = MeshSnapshot(
        myId = me,
        running = running,
        neighbors = neighbors,
        routes = routes,
        knownDestinations = neighbors.map { it.nodeId } + routes.map { it.destination },
        outgoing = outgoing,
        received = received
    )

    // --- Cihaz listesi ---

    @Test
    fun devices_areClassifiedAndSorted() {
        aliases.set(b, "Bilge")
        model.onSnapshot(snapshot(
            neighbors = listOf(neighbor(b), neighbor(c, NeighborState.CONNECTED)),
            routes = listOf(RouteEntry(d, b, 2, 0L), RouteEntry(b, b, 1, 0L))
        ))

        val devices = model.state.devices
        assertEquals(listOf(b, d, c), devices.map { it.id })

        assertEquals(DeviceKind.NEIGHBOR, devices[0].kind)
        assertEquals("Bilge", devices[0].name)

        assertEquals(DeviceKind.REMOTE, devices[1].kind)
        assertEquals(2, devices[1].hops)
        assertEquals("Bilge", devices[1].viaName)
        assertTrue(devices[1].reachable)

        assertEquals(DeviceKind.NEIGHBOR, devices[2].kind)
        assertEquals(NeighborState.CONNECTED, devices[2].neighborState)
        assertFalse(devices[2].reachable)

        assertEquals(1, model.state.activeNeighborCount)
        assertEquals(1, model.state.remoteCount)
    }

    @Test
    fun deviceThatDisappears_staysAsOffline() {
        model.onSnapshot(snapshot(neighbors = listOf(neighbor(b))))
        model.onSnapshot(snapshot())

        val device = model.state.device(b)!!
        assertEquals(DeviceKind.OFFLINE, device.kind)
        assertNull(device.neighborState)
    }

    @Test
    fun namedDevices_areListedBeforeTheyAreSeen() {
        val book = AliasBook(mapOf(c to "Oğuz", me to "Nur"))
        val fresh = MeshScreenModel(me, book, network, {}, { elapsed }, { wall })

        assertEquals("Nur", fresh.state.myName)
        assertEquals(listOf(c), fresh.state.devices.map { it.id })
    }

    @Test
    fun namingAnUnseenDevice_addsItToTheList() {
        model.setAlias(d, "Dicle")

        val device = model.state.device(d)!!
        assertEquals("Dicle", device.name)
        assertEquals(DeviceKind.OFFLINE, device.kind)
    }

    @Test
    fun aliasChanges_areShownImmediately() {
        model.onSnapshot(snapshot(neighbors = listOf(neighbor(b))))

        model.setAlias(b, "Bilge")
        model.setAlias(me, "Nur")

        assertEquals("Bilge", model.state.device(b)!!.name)
        assertEquals("Nur", model.state.myName)
    }

    // --- Mesajlar ---

    @Test
    fun conversation_mixesSentAndReceivedInTimeOrder() {
        model.selectConversation(b)

        wall = 1_000L
        model.onSnapshot(snapshot(outgoing = listOf(
            OutgoingMessage(1, b, "Merhaba", DeliveryStatus.SENDING, 0L)
        )))

        wall = 2_000L
        model.onSnapshot(snapshot(
            outgoing = listOf(OutgoingMessage(1, b, "Merhaba", DeliveryStatus.DELIVERED, 0L)),
            received = listOf(ReceivedMessage(b, "Selam", 1, 500L))
        ))

        val chat = model.state.conversation
        assertEquals(listOf("Merhaba", "Selam"), chat.map { it.text })
        assertTrue(chat[0].outgoing)
        assertEquals(DeliveryStatus.DELIVERED, chat[0].status)
        assertEquals(1_000L, chat[0].wallTime)
        // Paket 1 kez aktarılmış: 2 hop.
        assertEquals(2, chat[1].hops)
    }

    @Test
    fun receivedMessage_hopsCountLinksNotRelays() {
        model.selectConversation(b)
        model.onSnapshot(snapshot(received = listOf(
            ReceivedMessage(b, "doğrudan", 0, 1L),
            ReceivedMessage(b, "iki aracı", 2, 2L)
        )))

        assertEquals(listOf(1, 3), model.state.conversation.map { it.hops })
    }

    @Test
    fun messages_surviveNetworkRestart() {
        model.selectConversation(b)
        model.onSnapshot(snapshot(
            outgoing = listOf(OutgoingMessage(1, b, "Merhaba", DeliveryStatus.DELIVERED, 0L)),
            received = listOf(ReceivedMessage(b, "Selam", 0, 500L))
        ))

        // Yeniden başlatılan MeshNode listelerini boşaltır.
        model.onSnapshot(snapshot())

        assertEquals(2, model.state.conversation.size)
        assertEquals(1, model.state.sentCount)
        assertEquals(1, model.state.receivedCount)
    }

    @Test
    fun sameReceivedMessage_isCountedOnce() {
        val message = ReceivedMessage(b, "Selam", 0, 500L)
        model.onSnapshot(snapshot(received = listOf(message)))
        model.onSnapshot(snapshot(received = listOf(message)))

        assertEquals(1, model.state.receivedCount)
        assertEquals(1, model.state.device(b)!!.unread)
    }

    @Test
    fun unread_countsUntilConversationIsViewed() {
        model.onSnapshot(snapshot(received = listOf(ReceivedMessage(b, "1", 0, 1L))))
        assertEquals(1, model.state.totalUnread)

        model.selectConversation(b)
        assertEquals(1, model.state.totalUnread)     // sekme henüz görünmüyor

        model.setConversationVisible(true)
        assertEquals(0, model.state.totalUnread)

        // Okunurken gelen mesaj okunmamış sayılmaz.
        model.onSnapshot(snapshot(received = listOf(ReceivedMessage(b, "2", 0, 2L))))
        assertEquals(0, model.state.totalUnread)

        // Başka cihazdan gelen sayılır.
        model.onSnapshot(snapshot(received = listOf(ReceivedMessage(c, "3", 0, 3L))))
        assertEquals(1, model.state.device(c)!!.unread)
    }

    @Test
    fun send_requiresSelectionValidTextAndRunningNetwork() {
        assertFalse(model.send("Merhaba"))
        assertEquals("Önce bir cihaz seç", notes.last())

        model.selectConversation(b)
        assertFalse(model.send("   "))

        assertFalse(model.send("Merhaba"))
        assertEquals("Ağ çalışmıyor", notes.last())

        model.onSnapshot(snapshot())
        assertTrue(model.send("  Merhaba  "))
        assertEquals(listOf(b to "Merhaba"), network.sent)
    }

    @Test
    fun sendTo_worksWithoutOpenConversation() {
        model.onSnapshot(snapshot())
        assertTrue(model.sendTo(c, "test"))
        assertEquals(listOf(c to "test"), network.sent)
        assertNull(model.state.selectedId)
    }

    @Test
    fun chatList_showsLastMessageAndNewestFirst() {
        aliases.set(b, "Bilge")
        aliases.set(c, "Oğuz")

        wall = 1_000L
        model.onSnapshot(snapshot(received = listOf(ReceivedMessage(b, "eski", 0, 1L))))
        wall = 2_000L
        model.onSnapshot(snapshot(
            received = listOf(ReceivedMessage(b, "eski", 0, 1L)),
            outgoing = listOf(OutgoingMessage(1, c, "yeni", DeliveryStatus.SENDING, 0L))
        ))

        val list = model.state.chatList
        assertEquals(listOf(c, b), list.map { it.id })
        assertEquals("yeni", list[0].lastMessage)
        assertTrue(list[0].lastMessageOutgoing)
        assertEquals(2_000L, list[0].lastMessageTime)
        assertEquals("eski", list[1].lastMessage)
        assertFalse(list[1].lastMessageOutgoing)

        // Debug için bütün mesajlar, yeniden eskiye ve karşı tarafla.
        assertEquals(listOf("yeni" to c, "eski" to b), model.state.allMessages.map { it.text to it.peerId })
    }

    // --- Rehber ---

    @Test
    fun addContact_validatesAndAddsUnseenDevice() {
        assertEquals("ID 8 haneli olmalı ve yalnız 0-9, A-F içermeli (ör. 0B0B0B0B)",
            model.addContact("XYZ", "Dicle"))
        assertEquals("Bu, bu telefonun kendi ID'si", model.addContact("0a0a0a0a", "Ben"))
        assertEquals("İsim boş olamaz", model.addContact("0E0E0E0E", "   "))
        assertTrue(model.state.devices.isEmpty())

        assertNull(model.addContact("0e0e0e0e", " Dicle "))
        val device = model.state.device(0x0E0E0E0E)!!
        assertEquals("Dicle", device.name)
        assertTrue(device.saved)
        assertEquals(DeviceKind.OFFLINE, device.kind)
    }

    @Test
    fun removeContact_keepsDeviceOnlyIfStillRelevant() {
        model.addContact("0C0C0C0C", "Oğuz")
        model.addContact("0B0B0B0B", "Bilge")
        model.onSnapshot(snapshot(neighbors = listOf(neighbor(b))))

        // Hiç görülmemiş ve mesajı olmayan kişi tamamen kalkar.
        model.selectConversation(c)
        model.removeContact(c)
        assertNull(model.state.device(c))
        assertNull(model.state.selectedId)

        // Ağdaki kişi ID'siyle kalır.
        model.removeContact(b)
        val bilge = model.state.device(b)!!
        assertFalse(bilge.saved)
        assertEquals(bilge.hex, bilge.name)
    }

    @Test
    fun debugDetails_flagIsPublished() {
        assertFalse(model.state.showDebugDetails)
        model.setDebugDetails(true)
        assertTrue(model.state.showDebugDetails)
    }

    // --- İzinler ve demo filtresi ---

    @Test
    fun permissions_startNetworkOrShowMissing() {
        assertFalse(model.state.permissionsMissing)

        model.onPermissionsResult(false)
        assertTrue(model.state.permissionsMissing)
        assertTrue(network.starts.isEmpty())

        model.onPermissionsResult(true)
        assertFalse(model.state.permissionsMissing)
        assertEquals(listOf(MeshConfig()), network.starts)
    }

    @Test
    fun filter_restartsNetworkWithNewConfig() {
        model.onPermissionsResult(true)
        model.onSnapshot(snapshot())

        model.setIgnored(c, true)
        assertTrue(model.state.filterDirty)

        model.applyFilter()
        assertEquals(1, network.stops)
        assertEquals(setOf(c), model.state.appliedFilter)
        assertFalse(model.state.filterDirty)

        // Ağ durdu: yeni filtreyle başlatılır.
        model.onSnapshot(snapshot(running = false))
        assertEquals(MeshConfig(setOf(c)), network.starts.last())
        assertTrue(model.state.device(c)!!.ignored)
    }

    @Test
    fun filter_isRateLimited() {
        model.onPermissionsResult(true)
        model.onSnapshot(snapshot())

        model.setIgnored(c, true)
        model.applyFilter()
        model.onSnapshot(snapshot(running = false))
        model.onSnapshot(snapshot())

        elapsed += 5_000L
        model.setIgnored(d, true)
        model.applyFilter()
        assertEquals("Çok sık yeniden başlatma: 6 sn sonra tekrar dene", notes.last())
        assertEquals(setOf(c), model.state.appliedFilter)

        elapsed += 5_000L
        model.applyFilter()
        assertEquals(setOf(c, d), model.state.appliedFilter)
        assertEquals(2, network.stops)
    }

    @Test
    fun applyingSameFilter_isReported() {
        model.onPermissionsResult(true)
        model.onSnapshot(snapshot())

        model.applyFilter()

        assertEquals("Filtre zaten uygulanmış", notes.last())
        assertEquals(0, network.stops)
    }

    @Test
    fun clearFilter_removesAllIgnoredDevices() {
        model.onPermissionsResult(true)
        model.onSnapshot(snapshot())
        model.setIgnored(c, true)
        model.applyFilter()
        model.onSnapshot(snapshot(running = false))

        elapsed += 10_000L
        model.clearFilter()
        model.onSnapshot(snapshot(running = false))

        assertTrue(model.state.appliedFilter.isEmpty())
        assertEquals(MeshConfig(), network.starts.last())
    }

    @Test
    fun filterChosenBeforePermissions_isUsedAtStart() {
        model.setIgnored(c, true)
        model.applyFilter()
        assertTrue(network.starts.isEmpty())

        model.onPermissionsResult(true)
        assertEquals(MeshConfig(setOf(c)), network.starts.single())
    }

    // --- Bluetooth ve "Ağa bağlan" anahtarı ---

    @Test
    fun bluetoothOff_stopsNetworkAndOn_restartsIt() {
        model.onPermissionsResult(true)
        model.onSnapshot(snapshot())

        model.onBluetoothChanged(false)
        assertEquals(1, network.stops)
        model.onSnapshot(snapshot(running = false))
        assertEquals(1, network.starts.size)
        assertEquals("Bluetooth kapalı", model.state.offlineReason)

        model.onBluetoothChanged(true)
        assertEquals(2, network.starts.size)
        model.onSnapshot(snapshot())
        assertNull(model.state.offlineReason)
    }

    @Test
    fun bluetoothOffAtLaunch_waitsBeforeStarting() {
        model.onBluetoothChanged(false)
        model.onPermissionsResult(true)
        assertTrue(network.starts.isEmpty())

        model.onBluetoothChanged(true)
        assertEquals(listOf(MeshConfig()), network.starts)
    }

    @Test
    fun leavingNetwork_stopsAndRejoiningKeepsFilter() {
        model.onPermissionsResult(true)
        model.onSnapshot(snapshot())
        model.setIgnored(c, true)
        model.applyFilter()
        model.onSnapshot(snapshot(running = false))
        model.onSnapshot(snapshot())

        model.setNetworkEnabled(false)
        assertEquals(2, network.stops)
        model.onSnapshot(snapshot(running = false))
        assertEquals("Ağdan ayrıldın", model.state.offlineReason)
        assertFalse(model.state.networkEnabled)
        val startsWhileOff = network.starts.size

        model.setNetworkEnabled(true)
        assertEquals(startsWhileOff + 1, network.starts.size)
        assertEquals(MeshConfig(setOf(c)), network.starts.last())
    }

    @Test
    fun staleRunningSnapshot_doesNotCancelRestart() {
        model.onPermissionsResult(true)
        model.onSnapshot(snapshot())

        model.setIgnored(c, true)
        model.applyFilter()

        // Durdurmadan önce yola çıkmış eski bir "çalışıyor" snapshot'ı.
        model.onSnapshot(snapshot())
        // Ağ kapanırken verilen start yok sayılır; ardından kapanış snapshot'ı gelir.
        model.onSnapshot(snapshot(running = false))
        model.onSnapshot(snapshot(running = false))

        // İlk start kaybolmuş olabilir: ağ çalışırken görülene kadar tekrar denenir.
        assertEquals(2, network.starts.count { it == MeshConfig(setOf(c)) })

        // Ağ çalışınca istek kapanır, sonraki snapshot'lar yeniden başlatmaz.
        model.onSnapshot(snapshot())
        model.onSnapshot(snapshot(running = false))
        assertEquals(2, network.starts.count { it == MeshConfig(setOf(c)) })
    }

    @Test
    fun failingStart_isRetriedOnlyAFewTimes() {
        model.onPermissionsResult(true)
        repeat(10) { model.onSnapshot(snapshot(running = false)) }
        assertEquals(MeshScreenModel.MAX_START_ATTEMPTS, network.starts.size)
    }

    // --- Harita yerleşimi ---

    @Test
    fun layout_placesNeighborsOnInnerRingAndRemotesBehindTheirNeighbor() {
        model.onSnapshot(snapshot(
            neighbors = listOf(neighbor(b), neighbor(c, NeighborState.INACTIVE)),
            routes = listOf(RouteEntry(d, b, 2, 0L))
        ))

        val layout = NetworkLayout.compute(me, model.state.devices)
        val p = layout.positions

        assertEquals(NetworkLayout.Point(0f, 0f), p[me])
        assertEquals(NetworkLayout.INNER_RADIUS, radius(p[b]!!), 0.001f)
        assertEquals(NetworkLayout.INNER_RADIUS, radius(p[c]!!), 0.001f)
        assertEquals(NetworkLayout.OUTER_RADIUS, radius(p[d]!!), 0.001f)

        // D, B'nin arkasında aynı açıda.
        assertEquals(angle(p[b]!!), angle(p[d]!!), 0.001)

        val kinds = layout.edges.associate { (it.fromId to it.toId) to it.kind }
        assertEquals(NetworkLayout.EdgeKind.NEIGHBOR_ACTIVE, kinds[me to b])
        assertEquals(NetworkLayout.EdgeKind.NEIGHBOR_WEAK, kinds[me to c])
        assertEquals(NetworkLayout.EdgeKind.ROUTE, kinds[b to d])
    }

    @Test
    fun layout_spreadsSeveralRemotesAndSkipsOfflineDevices() {
        val e = 0x0E0E0E0E
        model.onSnapshot(snapshot(neighbors = listOf(neighbor(e))))
        model.onSnapshot(snapshot(
            neighbors = listOf(neighbor(b)),
            routes = listOf(RouteEntry(c, b, 2, 0L), RouteEntry(d, b, 2, 0L))
        ))

        val layout = NetworkLayout.compute(me, model.state.devices)

        assertFalse(e in layout.positions)
        assertTrue(abs(angle(layout.positions[c]!!) - angle(layout.positions[d]!!)) > 0.1)
    }

    private fun radius(p: NetworkLayout.Point) = hypot(p.x, p.y)
    private fun angle(p: NetworkLayout.Point) = atan2(p.y.toDouble(), p.x.toDouble())
}
