package com.bil499.multihopnetwork.neighbor

import com.bil499.multihopnetwork.ble.BleConnectionState
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.protocol.PacketType
import com.bil499.multihopnetwork.testing.FakeBleTransport
import com.bil499.multihopnetwork.testing.ManualScheduledExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

class NeighborManagerTest {

    private val myId = 0x0A0A0A0A
    private val ignoredId = 0x0E0E0E0E

    // Komşu B: taramada görülen ve HELLO'nun geldiği adresler farklı.
    private val b = 0x0B0B0B0B
    private val bOut = "AA:00:00:00:00:0B"
    private val bIn = "BB:00:00:00:00:0B"

    private val c = 0x0C0C0C0C
    private val cOut = "AA:00:00:00:00:0C"

    private lateinit var transport: FakeBleTransport
    private lateinit var executor: ManualScheduledExecutor
    private lateinit var events: MutableList<String>
    private lateinit var manager: NeighborManager

    @Before
    fun setUp() {
        transport = FakeBleTransport()
        executor = ManualScheduledExecutor()
        events = mutableListOf()

        manager = NeighborManager(
            myId = myId,
            transport = transport,
            executor = executor,
            ignoredNodeIds = setOf(ignoredId),
            now = { executor.now },
            random = Random(499),
            log = {}
        )

        manager.addListener(object : NeighborListener {
            override fun onNeighborAdded(neighbor: Neighbor) {
                events.add("added ${Packet.idToHex(neighbor.nodeId)}")
            }

            override fun onNeighborUpdated(neighbor: Neighbor) {
                events.add("updated ${Packet.idToHex(neighbor.nodeId)}")
            }

            override fun onNeighborLost(nodeId: Int) {
                events.add("lost ${Packet.idToHex(nodeId)}")
            }
        })
    }

    private fun hello(from: Int) = Packet.hello(from)

    private fun stateOf(nodeId: Int): NeighborState? =
        manager.snapshot().firstOrNull { it.nodeId == nodeId }?.state

    // B'yi keşfet, bağlantıyı READY yap, HELLO al: B ACTIVE olur.
    private fun makeBActive() {
        manager.onPeerDiscovered(bOut, -60, b)
        manager.onPeerStateChanged(bOut, BleConnectionState.READY)
        manager.onHelloReceived(hello(b), bIn)
    }

    // --- Keşif ---

    @Test
    fun discovery_createsEntryAndConnects() {
        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(NeighborState.DISCOVERED, stateOf(b))
        assertEquals(listOf(bOut), transport.connects)
        assertTrue(events.isEmpty())
    }

    @Test
    fun discovery_ignoresOwnInvalidAndFilteredIds() {
        manager.onPeerDiscovered("AA:01", -60, myId)
        manager.onPeerDiscovered("AA:02", -60, 0)
        manager.onPeerDiscovered("AA:03", -60, Packet.BROADCAST_ID)
        manager.onPeerDiscovered("AA:04", -60, ignoredId)

        assertTrue(manager.snapshot().isEmpty())
        assertTrue(transport.connects.isEmpty())
    }

    @Test
    fun repeatedDiscovery_doesNotDuplicateOrReconnect() {
        repeat(5) { manager.onPeerDiscovered(bOut, -60, b) }

        assertEquals(1, manager.snapshot().size)
        assertEquals(listOf(bOut), transport.connects)
    }

    @Test
    fun rssi_isExponentiallyAveraged() {
        manager.onPeerDiscovered(bOut, -60, b)
        manager.onPeerDiscovered(bOut, -80, b)

        // 0,3 x (-80) + 0,7 x (-60) = -66
        assertEquals(-66, manager.snapshot().single().rssi)
    }

    // --- Bağlantı ve HELLO ---

    @Test
    fun ready_sendsHelloImmediately_andBecomesConnected() {
        manager.onPeerDiscovered(bOut, -60, b)
        manager.onPeerStateChanged(bOut, BleConnectionState.READY)

        assertEquals(NeighborState.CONNECTED, stateOf(b))

        val sent = transport.packetsSentTo(bOut).single()
        assertEquals(PacketType.HELLO, sent.type)
        assertEquals(myId, sent.source)
        assertEquals(1, sent.ttl)
    }

    @Test
    fun helloAfterReady_makesActive_andMapsBothAddresses() {
        makeBActive()

        assertEquals(NeighborState.ACTIVE, stateOf(b))
        assertTrue(manager.isActive(b))
        assertEquals(listOf("added 0B0B0B0B"), events)
        assertEquals(bOut, manager.sendAddressOf(b))
        assertEquals(b, manager.nodeIdOf(bOut))
        assertEquals(b, manager.nodeIdOf(bIn))
        assertEquals(listOf(b), manager.activeNeighbors().map { it.nodeId })
    }

    @Test
    fun helloBeforeReady_waitsForLink() {
        manager.onHelloReceived(hello(b), bIn)

        // HELLO geldi ama ona giden bağlantımız yok: gönderemeyiz.
        assertEquals(NeighborState.DISCOVERED, stateOf(b))
        assertFalse(manager.isActive(b))
        assertNull(manager.sendAddressOf(b))

        manager.onPeerDiscovered(bOut, -60, b)
        manager.onPeerStateChanged(bOut, BleConnectionState.READY)

        assertEquals(NeighborState.ACTIVE, stateOf(b))
        assertEquals(listOf("added 0B0B0B0B"), events)
    }

    @Test
    fun hello_ignoresOwnFilteredAndNonHelloPackets() {
        manager.onHelloReceived(hello(myId), "X1")
        manager.onHelloReceived(hello(ignoredId), "X2")
        manager.onHelloReceived(Packet.data(b, myId, "hi"), "X3")

        assertTrue(manager.snapshot().isEmpty())
        assertNull(manager.nodeIdOf("X2"))
    }

    @Test
    fun stateChange_forUnknownAddress_isIgnored() {
        manager.onPeerStateChanged("FF:FF", BleConnectionState.READY)

        assertTrue(manager.snapshot().isEmpty())
        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun sendAddressOf_isNullUntilActive() {
        manager.onPeerDiscovered(bOut, -60, b)
        assertNull(manager.sendAddressOf(b))

        manager.onPeerStateChanged(bOut, BleConnectionState.READY)
        assertNull(manager.sendAddressOf(b))

        manager.onHelloReceived(hello(b), bIn)
        assertEquals(bOut, manager.sendAddressOf(b))
    }

    // --- Zamanlayıcılar ---

    @Test
    fun helloTimer_sendsAboutEveryThreeSeconds_onlyToReadyLinks() {
        manager.start()
        manager.onPeerDiscovered(bOut, -60, b)
        manager.onPeerStateChanged(bOut, BleConnectionState.READY)
        manager.onPeerDiscovered(cOut, -60, c)

        executor.advanceBy(10_000)

        // 1 anında + 10 sn'de 2,5-3,5 sn aralıklarla 2-4 tur.
        val toB = transport.packetsSentTo(bOut).size
        assertTrue("HELLO count to B: $toB", toB in 3..5)
        assertTrue(transport.packetsSentTo(cOut).isEmpty())
    }

    @Test
    fun noHelloForTenSeconds_becomesInactive_andNotifiesLost() {
        manager.start()
        makeBActive()

        executor.advanceBy(9_000)
        assertEquals(NeighborState.ACTIVE, stateOf(b))

        executor.advanceBy(1_000)
        assertEquals(NeighborState.INACTIVE, stateOf(b))
        assertFalse(manager.isActive(b))
        assertNull(manager.sendAddressOf(b))
        assertEquals(listOf("added 0B0B0B0B", "lost 0B0B0B0B"), events)
    }

    @Test
    fun inactiveNeighbor_returnsWithNewHello() {
        manager.start()
        makeBActive()
        executor.advanceBy(12_000)
        assertEquals(NeighborState.INACTIVE, stateOf(b))

        manager.onHelloReceived(hello(b), bIn)

        assertEquals(NeighborState.ACTIVE, stateOf(b))
        assertEquals(
            listOf("added 0B0B0B0B", "lost 0B0B0B0B", "added 0B0B0B0B"),
            events
        )
    }

    @Test
    fun noNewsForThirtySeconds_removesEntry_andDisconnects() {
        manager.start()
        makeBActive()

        executor.advanceBy(29_000)
        assertEquals(NeighborState.INACTIVE, stateOf(b))

        executor.advanceBy(1_000)
        assertTrue(manager.snapshot().isEmpty())
        assertNull(manager.nodeIdOf(bOut))
        assertTrue(bOut in transport.disconnects)

        // "Kayboldu" bir kez bildirilir.
        assertEquals(listOf("added 0B0B0B0B", "lost 0B0B0B0B"), events)
    }

    @Test
    fun removedNeighbor_comesBackAsNew() {
        manager.start()
        makeBActive()
        executor.advanceBy(30_000)
        assertTrue(manager.snapshot().isEmpty())

        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(NeighborState.DISCOVERED, stateOf(b))
        assertEquals(listOf(bOut, bOut), transport.connects)
    }


    @Test
    fun disconnect_marksInactive_andReconnectsAfterBackoff() {
        makeBActive()

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.DISCONNECTED
        )

        assertEquals(
            NeighborState.INACTIVE,
            stateOf(b)
        )

        assertEquals(
            listOf("added 0B0B0B0B", "lost 0B0B0B0B"),
            events
        )

        // Reconnection must be blocked during backoff.
        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            listOf(bOut),
            transport.connects
        )

        // Wait until the backoff and maximum jitter expire.
        executor.advanceBy(1_500L)

        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            listOf(bOut, bOut),
            transport.connects
        )
    }


    @Test
    fun connectionNotReadyInFifteenSeconds_isClosed_andRetriedAfterBackoff() {

        manager.start()

        manager.onPeerDiscovered(bOut, -60, b)

        executor.advanceBy(14_000L)

        assertTrue(transport.disconnects.isEmpty())

        executor.advanceBy(1_000L)

        assertEquals(
            listOf(bOut),
            transport.disconnects
        )

        // Retry must be blocked immediately after timeout.
        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            listOf(bOut),
            transport.connects
        )

        // Wait for the retry backoff to expire.
        executor.advanceBy(1_500L)

        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            listOf(bOut, bOut),
            transport.connects
        )
    }

    @Test
    fun silentLink_isClosedOnce_whileScansKeepEntry() {
        manager.start()
        makeBActive()

        // Taramalar devam ediyor ama HELLO gelmiyor.
        repeat(6) {
            executor.advanceBy(5_000)
            manager.onPeerDiscovered(bOut, -60, b)
        }

        // 30. saniyede bağlantı kapatıldı; satır taramalar sayesinde duruyor.
        assertEquals(listOf(bOut), transport.disconnects)
        assertEquals(NeighborState.INACTIVE, stateOf(b))
    }


    @Test
    fun reconnectAfterSilence_isNotClosedAgainRightAway() {

        manager.start()

        makeBActive()

        repeat(6) {
            executor.advanceBy(5_000L)
            manager.onPeerDiscovered(bOut, -60, b)
        }

        assertEquals(1, transport.disconnects.size)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.DISCONNECTED
        )

        // Reconnection must wait for backoff.
        executor.advanceBy(1_500L)

        manager.onPeerDiscovered(bOut, -60, b)

        // Verify that a new connection was actually requested.
        assertEquals(
            listOf(bOut, bOut),
            transport.connects
        )

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.READY
        )

        executor.advanceBy(5_000L)

        assertEquals(1, transport.disconnects.size)
    }

    // --- Bildirimler ---

    @Test
    fun rssiChange_notifiesUpdate_atMostOncePerSecond() {
        makeBActive()

        executor.advanceBy(1_000)
        manager.onPeerDiscovered(bOut, -90, b)
        manager.onPeerDiscovered(bOut, -90, b)

        assertEquals(listOf("added 0B0B0B0B", "updated 0B0B0B0B"), events)
    }

    @Test
    fun smallRssiChange_doesNotNotify() {
        makeBActive()

        executor.advanceBy(1_000)
        manager.onPeerDiscovered(bOut, -64, b)

        // -60'tan -61,2'ye: 3 dBm'den az.
        assertEquals(listOf("added 0B0B0B0B"), events)
    }

    // --- Adreslerin yeniden kullanılması ---

    @Test
    fun addressTakenByNewIdentity_movesToNewEntry() {
        manager.onPeerDiscovered(bOut, -60, b)

        // Aynı telefon uygulamayı yeniden yükledi ve yeni bir ID aldı.
        val newId = 0x0D0D0D0D
        manager.onPeerDiscovered(bOut, -60, newId)

        assertEquals(newId, manager.nodeIdOf(bOut))
        assertNull(manager.snapshot().first { it.nodeId == b }.sendAddress)
    }

    // --- Başlatma ve durdurma ---

    @Test
    fun stop_notifiesLost_disconnects_andCancelsTimers() {
        manager.start()
        makeBActive()

        manager.stop()

        assertEquals(listOf("added 0B0B0B0B", "lost 0B0B0B0B"), events)
        assertEquals(listOf(bOut), transport.disconnects)
        assertTrue(manager.snapshot().isEmpty())
        assertEquals(0, executor.pendingTaskCount)

        val sentBefore = transport.sent.size
        executor.advanceBy(10_000)
        assertEquals(sentBefore, transport.sent.size)
    }

    @Test
    fun activeNeighbors_areSortedByNodeId() {
        manager.onPeerDiscovered(cOut, -60, c)
        manager.onPeerStateChanged(cOut, BleConnectionState.READY)
        manager.onHelloReceived(hello(c), "BB:0C")
        makeBActive()

        assertEquals(listOf(b, c), manager.activeNeighbors().map { it.nodeId })
    }


    @Test
    fun queuedConnection_doesNotTimeOutWhileWaiting() {

        manager.start()

        manager.onPeerDiscovered(bOut, -60, b)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.QUEUED
        )

        executor.advanceBy(10_000L)

        // Cihaz hâlâ menzilimizde.
        manager.onPeerDiscovered(bOut, -60, b)

        executor.advanceBy(10_000L)

        assertTrue(transport.disconnects.isEmpty())

        // Tekrarlanan scan yeni bağlantı isteği oluşturmamalı.
        assertEquals(listOf(bOut), transport.connects)
    }


    @Test
    fun queuedConnection_timeoutStartsWhenConnecting() {

        manager.start()

        manager.onPeerDiscovered(bOut, -60, b)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.QUEUED
        )

        executor.advanceBy(20_000L)

        manager.onPeerDiscovered(bOut, -60, b)

        assertTrue(transport.disconnects.isEmpty())

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.CONNECTING
        )

        executor.advanceBy(14_000L)

        assertTrue(transport.disconnects.isEmpty())

        executor.advanceBy(1_000L)

        assertEquals(listOf(bOut), transport.disconnects)
    }


    @Test
    fun queuedConnection_isCancelledWhenNeighborExpires() {

        manager.start()

        manager.onPeerDiscovered(bOut, -60, b)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.QUEUED
        )

        executor.advanceBy(29_000L)

        assertTrue(transport.disconnects.isEmpty())

        executor.advanceBy(1_000L)

        assertEquals(listOf(bOut), transport.disconnects)

        assertTrue(manager.snapshot().isEmpty())
    }


    @Test
    fun queuedConnection_canRetryAfterDisconnect() {

        manager.start()

        manager.onPeerDiscovered(bOut, -60, b)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.QUEUED
        )

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.DISCONNECTED
        )

        executor.advanceBy(1_500L)

        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            listOf(bOut, bOut),
            transport.connects
        )
    }


    @Test
    fun retryBackoff_increasesAndIsCapped() {

        manager.onPeerDiscovered(bOut, -60, b)

        val delays = listOf(
            1_000L,
            2_000L,
            4_000L,
            8_000L,
            16_000L,
            16_000L
        )

        for (delay in delays) {

            manager.onPeerStateChanged(
                bOut,
                BleConnectionState.DISCONNECTED
            )

            val previousCount = transport.connects.size

            executor.advanceBy(delay - 1)

            manager.onPeerDiscovered(bOut, -60, b)

            assertEquals(
                previousCount,
                transport.connects.size
            )

            // Wait until the maximum jitter has expired.
            executor.advanceBy(501L)

            manager.onPeerDiscovered(bOut, -60, b)

            assertEquals(
                previousCount + 1,
                transport.connects.size
            )
        }
    }


    @Test
    fun retryBackoff_isIndependentForEachNeighbor() {

        manager.onPeerDiscovered(bOut, -60, b)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.DISCONNECTED
        )

        // B is still waiting for its retry delay.
        repeat(10) {
            manager.onPeerDiscovered(bOut, -60, b)
        }

        // C should still be able to request a connection.
        manager.onPeerDiscovered(cOut, -60, c)

        assertEquals(
            listOf(bOut, cOut),
            transport.connects
        )
    }


    @Test
    fun successfulConnection_resetsRetryBackoff() {

        manager.onPeerDiscovered(bOut, -60, b)

        repeat(2) { attempt ->

            manager.onPeerStateChanged(
                bOut,
                BleConnectionState.DISCONNECTED
            )

            val delay =
                (1_000L shl attempt) + 500L

            executor.advanceBy(delay)

            manager.onPeerDiscovered(bOut, -60, b)
        }

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.READY
        )

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.DISCONNECTED
        )

        val previousCount = transport.connects.size

        executor.advanceBy(999L)

        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            previousCount,
            transport.connects.size
        )

        executor.advanceBy(501L)

        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            previousCount + 1,
            transport.connects.size
        )
    }


    @Test
    fun duplicateDisconnect_doesNotIncreaseBackoff() {

        manager.onPeerDiscovered(bOut, -60, b)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.DISCONNECTED
        )

        executor.advanceBy(750L)

        manager.onPeerStateChanged(
            bOut,
            BleConnectionState.DISCONNECTED
        )

        executor.advanceBy(750L)

        manager.onPeerDiscovered(bOut, -60, b)

        assertEquals(
            listOf(bOut, bOut),
            transport.connects
        )
    }
}
