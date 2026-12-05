package com.bil499.multihopnetwork

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.bil499.multihopnetwork.ble.BleTransport
import com.bil499.multihopnetwork.ble.createAndroidBleTransport
import com.bil499.multihopnetwork.node.NodeIdentity
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService

/** Coordinates mesh session startup, shutdown and application-facing operations. */
class MeshNode internal constructor(
    context: Context,
    val myId: Int,
    mainHandler: Handler,
    private val executorFactory: () -> ScheduledExecutorService,
    bleTransportFactory: ((ScheduledExecutorService) -> BleTransport)? = null,
    private val now: () -> Long = { SystemClock.elapsedRealtime() }
) {
    constructor(context: Context) : this(
        context = context,
        myId = NodeIdentity.get(context.applicationContext).nodeId,
        mainHandler = Handler(Looper.getMainLooper()),
        executorFactory = { Executors.newSingleThreadScheduledExecutor() }
    )

    private val appContext = context.applicationContext
    private val transportFactory = bleTransportFactory
        ?: { executor: ScheduledExecutorService -> createAndroidBleTransport(appContext, executor) }
    private val snapshots = MeshSnapshotPublisher(mainHandler)
    private val history = ReceivedMessageHistory()

    // Lifecycle state is visible to both UI and network threads.
    @Volatile private var networkExecutor: ScheduledExecutorService? = null
    @Volatile private var stopping = false
    @Volatile private var networkReady = false
    @Volatile private var networkSessionId = 0L

    // Session modules are accessed only on the network executor.
    private var resources: MeshSessionResources? = null

    private fun isCurrentSession(executor: ScheduledExecutorService): Boolean =
        !stopping && networkExecutor === executor

    private fun isNetworkReady(executor: ScheduledExecutorService): Boolean =
        isCurrentSession(executor) && networkReady

    private fun postBleEvent(executor: ScheduledExecutorService, action: () -> Unit) {
        if (!isCurrentSession(executor)) return
        try {
            executor.execute {
                if (isCurrentSession(executor)) action()
            }
        } catch (e: RejectedExecutionException) {
            Log.d(TAG, "BLE event ignored: Network executor closed")
        }
    }

    @Synchronized
    fun start(config: MeshConfig) {
        if (networkExecutor != null || stopping) return

        val executor = executorFactory()
        networkReady = false
        networkExecutor = executor
        networkSessionId++

        executor.execute {
            if (!isCurrentSession(executor)) return@execute
            try {
                val session = MeshSessionResources(myId, executor, transportFactory, now)
                resources = session
                session.initialize(config)
                history.clear()
                session.attachCallbacks(
                    history = history,
                    isReady = { isNetworkReady(executor) },
                    postEvent = { action -> postBleEvent(executor, action) }
                )
                val ble = checkNotNull(session.transport)
                Log.d(TAG, "Waiting for GATT Server readiness")
                awaitGattStartup(
                    executor = executor,
                    timeoutMs = GATT_STARTUP_TIMEOUT_MS,
                    startServer = { onResult -> ble.startGattServer(onResult) },
                    postEvent = { action -> postBleEvent(executor, action) },
                    onResult = { result ->
                        when (result) {
                            GattStartupResult.READY -> finishNetworkStartup(executor, session)
                            GattStartupResult.FAILED, GattStartupResult.TIMEOUT -> {
                                if (isCurrentSession(executor)) {
                                    Log.e(TAG, "GATT startup unsuccessful: $result")
                                    cleanupNetwork(executor)
                                }
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "Mesh network startup failed", e)
                cleanupNetwork(executor)
            }
        }
    }

    private fun finishNetworkStartup(
        executor: ScheduledExecutorService,
        session: MeshSessionResources
    ) {
        if (!isCurrentSession(executor) || networkReady) return
        try {
            val ble = checkNotNull(session.transport)
            checkNotNull(session.neighbors).start()
            if (!isCurrentSession(executor)) return
            checkNotNull(session.routing).start()
            if (!isCurrentSession(executor)) return
            ble.startAdvertising(myId)
            if (!isCurrentSession(executor)) return
            ble.startScanning()
            if (!isCurrentSession(executor)) return

            networkReady = true
            snapshots.startUpdates(
                executor = executor,
                isCurrent = { isNetworkReady(executor) },
                createSnapshot = { createSnapshot() }
            )
            Log.d(TAG, "Mesh network started")
        } catch (e: Exception) {
            Log.e(TAG, "Mesh network initialization failed", e)
            cleanupNetwork(executor)
        }
    }

    @Synchronized
    fun stop() {
        val executor = networkExecutor ?: return
        if (stopping) return
        stopping = true
        executor.execute { cleanupNetwork(executor) }
    }

    private fun cleanupNetwork(executor: ScheduledExecutorService) {
        if (networkExecutor !== executor) return
        stopping = true
        networkReady = false
        try {
            resources?.close()
        } finally {
            resources = null
            val stoppedSessionId = networkSessionId
            val stoppedSnapshot = createSnapshot()
            synchronized(this) {
                executor.shutdownNow()
                networkExecutor = null
                stopping = false
            }
            // A delayed STOPPED snapshot must not overwrite a newer session.
            snapshots.post(stoppedSnapshot) {
                networkExecutor == null && networkSessionId == stoppedSessionId
            }
            Log.d(TAG, "Mesh network cleaned up")
        }
    }

    fun sendMessage(destination: Int, text: String) {
        val executor = networkExecutor
        if (executor == null || !isNetworkReady(executor)) {
            Log.w(TAG, "Cannot send message: Mesh network is not ready")
            return
        }
        postBleEvent(executor) {
            if (!isNetworkReady(executor)) return@postBleEvent
            val forwarding = resources?.forwarding
            if (forwarding == null) {
                Log.w(TAG, "Cannot send message: Forwarding not initialized")
            } else {
                try {
                    forwarding.sendMessage(destination, text)
                } catch (e: IllegalArgumentException) {
                    Log.e(TAG, "Invalid message: ${e.message}")
                }
            }
        }
    }

    /** Called on the UI thread. */
    fun observe(onUpdate: (MeshSnapshot) -> Unit) = snapshots.observe(onUpdate)

    /** Called on the UI thread. */
    fun clearObserver() = snapshots.clearObserver()

    private fun createSnapshot(): MeshSnapshot = createMeshSnapshot(
        myId = myId,
        running = networkExecutor != null && !stopping && networkReady,
        resources = resources,
        history = history
    )

    private companion object {
        const val TAG = "MultiHopNode"
        const val GATT_STARTUP_TIMEOUT_MS = 15_000L
    }
}