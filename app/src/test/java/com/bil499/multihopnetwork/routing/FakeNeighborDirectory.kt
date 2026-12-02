package com.bil499.multihopnetwork.routing

import com.bil499.multihopnetwork.neighbor.Neighbor
import com.bil499.multihopnetwork.neighbor.NeighborDirectory
import com.bil499.multihopnetwork.neighbor.NeighborListener
import com.bil499.multihopnetwork.protocol.Packet

class FakeNeighborDirectory : NeighborDirectory {

    private val activeIds = mutableSetOf<Int>()

    private val listeners = mutableListOf<NeighborListener>()

    fun activate(nodeId: Int) {
        activeIds.add(nodeId)
    }

    fun deactivate(nodeId: Int) {
        if (activeIds.remove(nodeId)) {
            listeners.forEach {
                it.onNeighborLost(nodeId)
            }
        }
    }

    override fun isActive(nodeId: Int): Boolean {
        return nodeId in activeIds
    }

    override fun addListener(listener: NeighborListener) {
        listeners.add(listener)
    }

    override fun activeNeighbors(): List<Neighbor> {
        return emptyList()
    }

    override fun nodeIdOf(address: String): Int? {
        return null
    }

    override fun sendAddressOf(nodeId: Int): String? {
        return null
    }

    override fun onHelloReceived(
        packet: Packet,
        fromAddress: String
    ) {
    }
}