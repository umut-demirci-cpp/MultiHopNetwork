package com.bil499.multihopnetwork

import android.content.Context
import android.os.Handler
import android.util.Log
import com.bil499.multihopnetwork.ble.AndroidBleTransport
import com.bil499.multihopnetwork.ble.BleConnectionState
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.protocol.PacketCodec
import com.bil499.multihopnetwork.testing.ManualScheduledExecutor
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Answers
import org.mockito.MockedStatic
import org.mockito.Mockito.*
import java.util.ArrayDeque
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Exercises the real MeshNode and network managers with a simulated BLE transport. */
@Suppress("DEPRECATION", "UNCHECKED_CAST")
class MeshNodeLifecycleTest {
    private class Session {
        val clock = ManualScheduledExecutor()
        val executor = object : ScheduledExecutorService by clock {
            override fun execute(command: Runnable) {
                if (clock.isShutdown()) throw RejectedExecutionException("Session closed")
                clock.schedule(command, 0L, TimeUnit.MILLISECONDS)
            }
        }
        val events = mutableListOf<String>()
        var startup: ((Boolean) -> Unit)? = null
        var discovery: ((String, Int, Int) -> Unit)? = null
        var receive: ((String, ByteArray) -> Unit)? = null
        var peerState: ((String, BleConnectionState) -> Unit)? = null
        var failScanning = false
        val transport = mock(AndroidBleTransport::class.java) { call ->
            when (call.method.name) {
                "setOnPeerDiscovered" -> {
                    discovery = call.arguments[0] as? ((String, Int, Int) -> Unit)
                    null
                }
                "setOnBytesReceivedFromPeer" -> {
                    receive = call.arguments[0] as? ((String, ByteArray) -> Unit)
                    null
                }
                "setOnPeerStateChanged" -> {
                    peerState = call.arguments[0] as? ((String, BleConnectionState) -> Unit)
                    null
                }
                "sendBytesTo" -> { events.add("send:${call.arguments[0]}"); true }
                "getMaxWriteSize" -> 244
                "startGattServer" -> {
                    events.add("startGattServer")
                    startup = call.getArgument<(Boolean) -> Unit>(0)
                    null
                }
                "startAdvertising" -> { events.add("startAdvertising"); null }
                "startScanning" -> {
                    events.add("startScanning")
                    if (failScanning) throw IllegalStateException("Simulated scan failure")
                    null
                }
                "stopScanning", "stopAdvertising", "stopGattServer" -> {
                    events.add(call.method.name); null
                }
                "connect" -> { events.add("connect:${call.arguments[0]}"); null }
                "disconnectAll" -> {
                    events.add("disconnectAll")
                    null
                }

                "disconnect" -> {
                    events.add("disconnect:${call.arguments[0]}")
                    null
                }
                else -> Answers.RETURNS_DEFAULTS.answer(call)
            }
        }
        fun drain() = clock.advanceBy(0L)
        fun ready() { checkNotNull(startup)(true); drain() }
    }

    private val sessions = mutableListOf<Session>()
    private val uiJobs = ArrayDeque<Runnable>()
    private val snapshots = mutableListOf<MeshSnapshot>()
    private lateinit var node: MeshNode
    private var logMock: MockedStatic<Log>? = null

    @Before
    fun setUp() {
        logMock = mockStatic(Log::class.java)
        val context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(context)
        val handler = mock(Handler::class.java) { call ->
            if (call.method.name == "post") {
                uiJobs.addLast(call.getArgument<Runnable>(0))
                true
            } else Answers.RETURNS_DEFAULTS.answer(call)
        }
        node = MeshNode(
            context = context,
            myId = 1,
            mainHandler = handler,
            executorFactory = { Session().also { sessions.add(it) }.executor },
            bleTransportFactory = { executor ->
                sessions.single { it.executor === executor }.transport
            },
            now = { sessions.lastOrNull()?.clock?.now ?: 0L }
        )
        node.observe { snapshots.add(it) }
    }

    @After
    fun tearDown() {
        try {
            if (::node.isInitialized) node.stop()
            sessions.filterNot { it.clock.isShutdown() }.forEach { it.drain() }
        } finally {
            sessions.forEach { it.clock.shutdownNow() }
            uiJobs.clear()
            logMock?.close()
        }
    }

    private fun start(): Session {
        node.start(MeshConfig())
        return sessions.last().also { it.drain() }
    }

    private fun drainUi() {
        while (uiJobs.isNotEmpty()) uiJobs.removeFirst().run()
    }

    private fun assertCleaned(session: Session) {
        assertTrue(session.clock.isShutdown())
        assertEquals(0, session.clock.pendingTaskCount)
        assertNull(session.discovery)
        assertNull(session.receive)
        assertNull(session.peerState)
        assertEquals(1, session.events.count { it == "disconnectAll" })
        assertEquals(1, session.events.count { it == "stopGattServer" })
    }

    @Test
    fun startup_waitsForGattAndDuplicateStartIsIgnored() {
        val session = start()
        node.start(MeshConfig())
        assertEquals(1, sessions.size)
        assertEquals(listOf("startGattServer"), session.events)
        checkNotNull(session.discovery)("B", -60, 2)
        checkNotNull(session.receive)("B", PacketCodec.serialize(Packet.hello(2)))
        session.drain()
        drainUi()
        assertTrue(snapshots.isEmpty())
        assertFalse(session.events.any { it.startsWith("connect:") })

        session.ready()
        drainUi()
        assertEquals(listOf("startGattServer", "startAdvertising", "startScanning"), session.events)
        assertTrue(snapshots.last().running)
        assertTrue(snapshots.last().neighbors.isEmpty())

        checkNotNull(session.discovery)("B", -60, 2)
        session.drain()
        assertTrue(session.events.contains("connect:B"))
    }

    @Test
    fun stopBeforeInitialization_doesNotCreateBleResources() {
        node.start(MeshConfig())
        val session = sessions.single()
        node.stop()
        node.stop()
        session.drain()
        drainUi()
        assertTrue(session.events.isEmpty())
        assertTrue(session.clock.isShutdown())
        assertEquals(0, session.clock.pendingTaskCount)
        assertFalse(snapshots.last().running)
    }

    @Test
    fun stopWhileWaitingForGatt_ignoresLateSuccess() {
        val session = start()
        val lateResult = checkNotNull(session.startup)
        node.stop()
        session.drain()
        lateResult(true)
        session.drain()
        drainUi()
        assertCleaned(session)
        assertFalse(session.events.contains("startAdvertising"))
        assertFalse(session.events.contains("startScanning"))
        assertFalse(snapshots.last().running)
    }

    @Test
    fun gattFailure_cleansSessionAndAllowsRestart() {
        val session = start()
        checkNotNull(session.startup)(false)
        session.drain()
        drainUi()
        assertCleaned(session)
        assertFalse(session.events.contains("startAdvertising"))
        assertFalse(snapshots.last().running)
        val retry = start()
        retry.ready()
        drainUi()
        assertEquals(2, sessions.size)
        assertTrue(snapshots.last().running)
    }

    @Test
    fun gattTimeout_cleansSessionAtFifteenSeconds() {
        val session = start()
        session.clock.advanceBy(14_999L)
        assertFalse(session.clock.isShutdown())
        session.clock.advanceBy(1L)
        drainUi()
        assertCleaned(session)
        assertFalse(session.events.contains("startScanning"))
        assertFalse(snapshots.last().running)
    }

    @Test
    fun asynchronousStartupException_cleansPartiallyStartedResources() {
        val session = start()
        session.failScanning = true
        session.ready()
        drainUi()
        assertCleaned(session)
        assertTrue(session.events.contains("startAdvertising"))
        assertTrue(session.events.contains("stopAdvertising"))
        assertTrue(session.events.contains("stopScanning"))
        assertFalse(snapshots.last().running)
    }

    @Test
    fun restart_ignoresOldCallbacksAndOldSnapshots() {
        val old = start()
        old.ready()
        val lateDiscovery = checkNotNull(old.discovery)
        val lateReceive = checkNotNull(old.receive)
        val lateStartup = checkNotNull(old.startup)
        lateDiscovery("B", -60, 2)
        old.drain()
        node.stop()
        old.drain()
        assertCleaned(old)
        assertTrue(old.events.indexOf("disconnectAll") < old.events.indexOf("disconnect:B"))

        // Old RUNNING and STOPPED snapshots have not been delivered yet.
        val current = start()
        lateStartup(true)
        lateDiscovery("OLD", -60, 3)
        lateReceive("OLD", PacketCodec.serialize(Packet.hello(3)))
        old.drain()
        current.drain()
        drainUi()
        assertTrue(snapshots.isEmpty())
        current.ready()
        drainUi()
        assertTrue(snapshots.last().running)
        assertTrue(snapshots.last().neighbors.isEmpty())
        checkNotNull(current.discovery)("NEW", -60, 4)
        current.drain()
        assertTrue(current.events.contains("connect:NEW"))
        assertFalse(current.events.contains("connect:OLD"))
        assertFalse(old.events.contains("connect:OLD"))
    }

    @Test
    fun queuedDiscoveryAndSend_areIgnoredAfterStopRequested() {
        val session = start()
        session.ready()
        // Establish an ACTIVE peer so a queued DATA message would really
        // reach the transport if the shutdown guard were missing.
        checkNotNull(session.discovery)("B", -60, 2)
        session.drain()
        session.executor.execute {
            checkNotNull(session.peerState)("B", BleConnectionState.READY)
        }
        checkNotNull(session.receive)("B", PacketCodec.serialize(Packet.hello(2)))
        session.drain()
        session.clock.advanceBy(1_000L)
        drainUi()
        assertTrue(snapshots.last().knownDestinations.contains(2))
        val writesBeforeStop = session.events.count { it.startsWith("send:") }
        checkNotNull(session.discovery)("C", -60, 3)
        node.sendMessage(2, "queued")
        node.stop()
        session.drain()
        drainUi()
        assertCleaned(session)
        assertFalse(session.events.contains("connect:C"))
        assertEquals(writesBeforeStop, session.events.count { it.startsWith("send:") })
        assertFalse(snapshots.last().running)
    }

    @Test
    fun sendMessage_isAllowedOnlyWhenReady() {
        val session = start()
        node.sendMessage(2, "too early")
        session.drain()
        session.ready()
        drainUi()
        assertTrue(snapshots.last().outgoing.isEmpty())
        node.sendMessage(2, "ready")
        session.drain()
        session.clock.advanceBy(1_000L)
        drainUi()
        assertEquals(listOf("ready"), snapshots.last().outgoing.map { it.text })
        node.stop()
        session.drain()
        node.sendMessage(2, "too late")
        assertEquals(0, session.clock.pendingTaskCount)
    }
}