package com.bil499.multihopnetwork.testing

import com.bil499.multihopnetwork.ble.BleConnectionState
import com.bil499.multihopnetwork.ble.PeerPacketSender
import com.bil499.multihopnetwork.forwarding.*
import com.bil499.multihopnetwork.neighbor.NeighborManager
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.routing.RoutingManager
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.math.sqrt
import org.junit.Assert.*

internal data class Condition(val delay: Int = 0, val jitter: Int = 0, val loss: Double = 0.0)
internal data class Sample(val index: Int, val dataMs: Long?, val ackMs: Long?, val status: DeliveryStatus)

internal class NetworkConditionExperiment(private val condition: Condition, seed: Int) {
    private val clock = ManualScheduledExecutor()
    private val random = Random(seed)
    private val ids = listOf(1, 2, 3)
    private val adjacency = mapOf(1 to listOf(2), 2 to listOf(1, 3), 3 to listOf(2))
    private val forwarding = mutableMapOf<Int, ForwardingManager>()
    private val neighbors = mutableMapOf<Int, NeighborManager>()
    private val routes = mutableMapOf<Int, RoutingManager>()
    private val received = mutableMapOf<String, Long>()
    private val confirmed = mutableMapOf<Int, Long>()
    private val sent = mutableListOf<Triple<Int, Int, Long>>()
    var attempts = 0
        private set
    var drops = 0
        private set
    private fun address(id: Int) = "AA:00:00:00:00:0$id"

    init {
        for (id in ids) {
            val directory = NeighborManager(id, FakeBleTransport(), clock, now = { clock.now }, log = {})
            neighbors[id] = directory
            val routing = RoutingManager(id, directory, clock, now = { clock.now })
            routes[id] = routing
            val sender = object : PeerPacketSender {
                override fun sendBytesTo(deviceAddress: String, data: ByteArray): Boolean {
                    val target = adjacency.getValue(id).single { address(it) == deviceAddress }
                    attempts++
                    // True: accepted by transport, even if lost on the simulated link.
                    if (random.nextDouble() < condition.loss) { drops++; return true }
                    val offset = if (condition.jitter == 0) 0 else random.nextInt(-condition.jitter, condition.jitter + 1)
                    val wait = (condition.delay + offset).coerceAtLeast(0).toLong()
                    val bytes = data.copyOf()
                    clock.schedule({
                        forwarding.getValue(target).onBytesReceived(address(id), bytes)
                    }, wait, TimeUnit.MILLISECONDS)
                    return true
                }
            }
            forwarding[id] = ForwardingManager(id, sender, directory, routing, clock, now = { clock.now }, log = {})
            routing.start()
        }
        for (id in ids) for (peer in adjacency.getValue(id)) {
            neighbors.getValue(id).onPeerDiscovered(address(peer), -60, peer)
            neighbors.getValue(id).onPeerStateChanged(address(peer), BleConnectionState.READY)
        }
        refreshHello()
        forwarding.getValue(3).addListener(object : ForwardingListener {
            override fun onMessageReceived(source: Int, text: String, hopCount: Int) {
                assertEquals(1, source)
                assertEquals(1, hopCount) // One relay, two links in this project's header semantics.
                assertNull("Duplicate delivery", received.put(text, clock.now))
            }
        })
        forwarding.getValue(1).addListener(object : ForwardingListener {
            override fun onDeliveryStatusChanged(packetId: Int, status: DeliveryStatus) {
                if (status == DeliveryStatus.DELIVERED) confirmed[packetId] = clock.now
            }
        })
    }

    private fun refreshHello() {
        // Keep the topology fixed: HELLO is intentionally outside the impairment model.
        for (id in ids) for (peer in adjacency.getValue(id)) {
            neighbors.getValue(id).onHelloReceived(Packet.hello(peer), address(peer))
        }
    }

    fun run(count: Int = 100): List<Sample> {
        try {
            val source = forwarding.getValue(1)
            repeat(count) { i ->
                refreshHello()
                val at = clock.now
                val packetId = source.sendMessage(3, "message-$i")
                sent.add(Triple(i, packetId, at))
                clock.advanceBy(250)
            }
            clock.advanceBy(ForwardingManager.ACK_TIMEOUT_MS)
            val statuses = source.outgoingMessages().associateBy { it.packetId }
            assertEquals(count, statuses.size)
            return sent.map { (i, packetId, at) ->
                val status = statuses.getValue(packetId).status
                assertNotEquals(DeliveryStatus.SENDING, status)
                Sample(i, received["message-$i"]?.minus(at), confirmed[packetId]?.minus(at), status)
            }
        } finally {
            routes.values.forEach { it.stop() }
            clock.shutdown()
        }
    }
}

internal fun report(name: String, c: Condition, repeatIndex: Int, samples: List<Sample>, attempts: Int, drops: Int) {
    val data = samples.mapNotNull { it.dataMs }.sorted()
    val ack = samples.mapNotNull { it.ackMs }
    val mean = data.takeIf { it.isNotEmpty() }?.average()
    val sd = mean?.let { m -> sqrt(data.map { (it - m) * (it - m) }.average()) }
    val p95 = data.takeIf { it.isNotEmpty() }?.let { it[kotlin.math.ceil(it.size * .95).toInt() - 1] }
    println("SUMMARY,$name,${c.delay},${c.jitter},${c.loss},$repeatIndex,${samples.size},${data.size},${ack.size},${data.size.toDouble()/samples.size},${ack.size.toDouble()/samples.size},$mean,$sd,$p95,${ack.takeIf { it.isNotEmpty() }?.average()},$attempts,$drops")
    samples.forEach { println("SAMPLE,$name,${c.delay},${c.jitter},${c.loss},$repeatIndex,${it.index},${it.dataMs ?: ""},${it.ackMs ?: ""},${it.status}") }
}
