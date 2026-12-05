package com.bil499.multihopnetwork.routing

import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.Executors

class RoutingManagerTest {
    private val A = 101
    private val B = 102
    private val C = 103
    private val D = 104

    private var fakeTime = 0L

    private lateinit var neighbors: FakeNeighborDirectory
    private lateinit var routing: RoutingManager

    private val executor = Executors.newSingleThreadScheduledExecutor()

    @Before
    fun setUp() {

        fakeTime = 0L

        neighbors = FakeNeighborDirectory()

        neighbors.activate(B)
        neighbors.activate(C)

        routing = RoutingManager(
            myId = A,
            neighbors = neighbors,
            executor = executor,
            now = { fakeTime }
        )
    }

    @After
    fun tearDown() {
        routing.stop()
        executor.shutdownNow()
    }

    @Test
    fun learnsNewRoute() {

        routing.learn(D,B, 2)

        assertEquals(B, routing.nextHopFor(D))
        assertEquals(2, routing.snapshot().single().hopCount)
    }

    @Test
    fun prefersShorterRoute() {

        routing.learn(D, B, 4)
        routing.learn(D, C, 2)

        assertEquals(C, routing.nextHopFor(D))
    }

    @Test
    fun preservesEqualCostRoute() {

        routing.learn(D, B, 2)
        routing.learn(D, C, 2)

        assertEquals(B, routing.nextHopFor(D))
    }

    @Test
    fun rejectsLongerAlternativeRoute() {

        routing.learn(D, B, 2)
        routing.learn(D, C, 4)

        assertEquals(B, routing.nextHopFor(D))
    }

    @Test
    fun refreshesRouteFromSameNextHop() {

        routing.learn(D, B, 2)

        fakeTime = 10_000L

        routing.learn(D, B, 3)

        val route = routing.snapshot().single()

        assertEquals(3, route.hopCount)
        assertEquals(10_000L, route.updateAt)
    }

    @Test
    fun routeExpiresAfterThirtySeconds() {

        routing.learn(D, B, 2)

        fakeTime = 29_999L

        assertEquals(B, routing.nextHopFor(D))

        fakeTime = 30_000L

        assertNull(routing.nextHopFor(D))
    }

    @Test
    fun expiredRouteCanBeReplacedByLongerRoute() {

        routing.learn(D, B, 2)

        fakeTime = 30_000L

        routing.learn(D, C, 4)

        assertEquals(C, routing.nextHopFor(D))
    }

    @Test
    fun inactiveNextHopIsRejected() {

        routing.learn(D, B, 2)

        neighbors.deactivate(B)

        assertNull(routing.nextHopFor(D))
    }

    @Test
    fun removesRoutesAfterNeighborLoss() {

        neighbors.addListener(routing)

        routing.learn(D, B, 2)
        routing.learn(105, B, 3)
        routing.learn(106, C, 2)

        neighbors.deactivate(B)

        val destinations = routing.snapshot()
            .map { it.destination }

        assertFalse(destinations.contains(D))
        assertFalse(destinations.contains(105))
        assertTrue(destinations.contains(106))
    }

    @Test
    fun prefersDirectNeighbor() {

        routing.learn(D, B, 2)

        neighbors.activate(D)

        assertEquals(D, routing.nextHopFor(D))
    }

    @Test
    fun rejectsInvalidNodeIds() {

        routing.learn(0, B, 1)
        routing.learn(-1, B, 1)
        routing.learn(A, B, 1)
        routing.learn(D, 0, 1)

        assertTrue(routing.snapshot().isEmpty())
    }

    @Test
    fun rejectsNonPositiveHopCount() {

        routing.learn(D, B, 0)
        routing.learn(D, B, -1)

        assertTrue(routing.snapshot().isEmpty())
    }

    @Test
    fun returnsNullForUnknownDestination() {

        assertNull(routing.nextHopFor(D))
    }
}