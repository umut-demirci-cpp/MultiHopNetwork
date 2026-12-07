package com.bil499.multihopnetwork

import android.util.Log
import com.bil499.multihopnetwork.ble.BleTransport
import com.bil499.multihopnetwork.forwarding.ForwardingListener
import com.bil499.multihopnetwork.forwarding.ForwardingManager
import com.bil499.multihopnetwork.neighbor.NeighborManager
import com.bil499.multihopnetwork.routing.RoutingManager
import java.util.concurrent.ScheduledExecutorService

/** Owns the modules of one session. All methods run on its network executor. */
internal class MeshSessionResources(
    private val myId: Int,
    private val executor: ScheduledExecutorService,
    private val transportFactory: (ScheduledExecutorService) -> BleTransport,
    private val now: () -> Long
) {
    var transport: BleTransport? = null
        private set
    var neighbors: NeighborManager? = null
        private set
    var routing: RoutingManager? = null
        private set
    var forwarding: ForwardingManager? = null
        private set

    fun initialize(config: MeshConfig) {
        // Record each resource as it is created so partial startup can be cleaned up.
        val ble = transportFactory(executor).also { transport = it }
        val neighborManager = NeighborManager(
            myId = myId,
            transport = ble,
            executor = executor,
            ignoredNodeIds = config.ignoredNodeIds,
            now = now
        ).also { neighbors = it }
        val routingManager = RoutingManager(
            myId = myId,
            neighbors = neighborManager,
            executor = executor,
            now = now
        ).also { routing = it }
        forwarding = ForwardingManager(
            myId = myId,
            transport = ble,
            neighbors = neighborManager,
            routing = routingManager,
            executor = executor,
            now = now
        )
    }

    fun attachCallbacks(
        history: ReceivedMessageHistory,
        isReady: () -> Boolean,
        postEvent: (() -> Unit) -> Unit
    ) {
        val ble = checkNotNull(transport)
        val neighborManager = checkNotNull(neighbors)
        val forwardingManager = checkNotNull(forwarding)

        forwardingManager.addListener(object : ForwardingListener {
            override fun onMessageReceived(source: Int, text: String, hopCount: Int) {
                history.add(ReceivedMessage(source, text, hopCount, now()))
                Log.d(TAG, "New message received from $source")
            }
        })

        ble.onPeerDiscovered = { address, rssi, nodeId ->
            postEvent {
                if (isReady()) neighborManager.onPeerDiscovered(address, rssi, nodeId)
            }
        }
        // GATT client state callbacks already run on the network executor.
        ble.onPeerStateChanged = { address, state ->
            if (isReady()) neighborManager.onPeerStateChanged(address, state)
        }
        ble.onBytesReceivedFromPeer = { address, data ->
            val receivedData = data.copyOf()
            postEvent {
                if (isReady()) forwardingManager.onBytesReceived(address, receivedData)
            }
        }
    }

    fun close() {
        try {
            transport?.onPeerDiscovered = null
            transport?.onPeerStateChanged = null
            transport?.onBytesReceivedFromPeer = null

            safeCleanup("Scanning") { transport?.stopScanning() }
            safeCleanup("Advertising") { transport?.stopAdvertising() }
            safeCleanup("Routing") { routing?.stop() }
            // Cancel the entire connection queue before closing individual neighbors.
            safeCleanup("GATT Client") { transport?.disconnectAll() }
            safeCleanup("Neighbor Discovery") { neighbors?.stop() }
            safeCleanup("GATT Server") { transport?.stopGattServer() }
        } finally {
            forwarding = null
            routing = null
            neighbors = null
            transport = null
        }
    }

    private fun safeCleanup(operation: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.e(TAG, "Cleanup failed: $operation", e)
        }
    }

    private companion object {
        const val TAG = "MultiHopNode"
    }
}