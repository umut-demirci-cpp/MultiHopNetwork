package com.bil499.multihopnetwork

import android.os.Handler
import android.util.Log
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Publishes network-thread snapshots to a UI-thread observer. */
internal class MeshSnapshotPublisher(private val mainHandler: Handler) {
    // Set and read on the UI thread only.
    private var observer: ((MeshSnapshot) -> Unit)? = null

    fun observe(onUpdate: (MeshSnapshot) -> Unit) {
        observer = onUpdate
    }

    fun clearObserver() {
        observer = null
    }

    fun startUpdates(
        executor: ScheduledExecutorService,
        isCurrent: () -> Boolean,
        createSnapshot: () -> MeshSnapshot
    ) {
        executor.scheduleWithFixedDelay(
            {
                try {
                    if (isCurrent()) post(createSnapshot(), isCurrent)
                } catch (e: Exception) {
                    Log.e(TAG, "Snapshot update failed", e)
                }
            },
            0L,
            SNAPSHOT_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )
    }

    fun post(snapshot: MeshSnapshot, isCurrent: () -> Boolean) {
        mainHandler.post {
            if (isCurrent()) observer?.invoke(snapshot)
        }
    }

    private companion object {
        const val TAG = "MultiHopNode"
        const val SNAPSHOT_INTERVAL_MS = 1_000L
    }
}

/** Collects the same table copies and destination ordering as the original MeshNode. */
internal fun createMeshSnapshot(
    myId: Int,
    running: Boolean,
    resources: MeshSessionResources?,
    history: ReceivedMessageHistory
): MeshSnapshot {
    val neighbors = resources?.neighbors?.snapshot()?.toList() ?: emptyList()
    val routes = resources?.routing?.snapshot()?.toList() ?: emptyList()
    val activeNeighborIds = resources?.neighbors?.activeNeighbors()?.map { it.nodeId }
        ?: emptyList()
    val routeDestinations = resources?.routing?.knownDestinations() ?: emptyList()
    val knownDestinations = (activeNeighborIds + routeDestinations)
        .distinct()
        .filter { it != myId }
    val outgoing = resources?.forwarding?.outgoingMessages()?.toList() ?: emptyList()

    return MeshSnapshot(
        myId = myId,
        running = running,
        neighbors = neighbors,
        routes = routes,
        knownDestinations = knownDestinations,
        outgoing = outgoing,
        received = history.snapshot()
    )
}