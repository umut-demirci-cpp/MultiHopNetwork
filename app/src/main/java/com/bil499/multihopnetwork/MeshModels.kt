package com.bil499.multihopnetwork

import com.bil499.multihopnetwork.forwarding.OutgoingMessage
import com.bil499.multihopnetwork.neighbor.Neighbor
import com.bil499.multihopnetwork.routing.RouteEntry

/** Node IDs excluded from direct neighbor discovery during multi-hop demos. */
data class MeshConfig(val ignoredNodeIds: Set<Int> = emptySet())

/** A locally delivered message, with its original source and hop count. */
data class ReceivedMessage(
    val source: Int,
    val text: String,
    val hopCount: Int,
    val receivedAt: Long
)

/** Network state copied on the network thread for display on the UI thread. */
data class MeshSnapshot(
    val myId: Int,
    val running: Boolean,
    val neighbors: List<Neighbor>,
    val routes: List<RouteEntry>,
    val knownDestinations: List<Int>,
    val outgoing: List<OutgoingMessage>,
    val received: List<ReceivedMessage>
)