package com.bil499.multihopnetwork.routing

import android.os.SystemClock
import com.bil499.multihopnetwork.neighbor.NeighborDirectory
import com.bil499.multihopnetwork.neighbor.NeighborListener
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class RoutingManager(
    private val myId: Int,
    private val neighbors: NeighborDirectory,
    private val executor: ScheduledExecutorService,
    private val now: () -> Long = {
        SystemClock.elapsedRealtime()
    }
) : NeighborListener {

    companion object {
        const val ROUTE_LIFETIME_MS = 30_000L
        const val CLEANUP_INTERVAL_MS = 5_000L

        private const val TAG = "MultiHopRoute"
    }

    private val routes = mutableMapOf<Int, RouteEntry>()

    private var cleanupTask : ScheduledFuture<*>? = null

    private var listenerRegistered = false
    private var running = false

    //learn()

    private fun isValidNodeId(nodeId: Int): Boolean {
        return nodeId != 0 && nodeId != -1
    }

    private fun isExpired(
        route : RouteEntry,
        currentTime: Long
    ): Boolean {
        return currentTime - route.updateAt >= ROUTE_LIFETIME_MS
    }

    private fun cleanupExpiredRoutes() {

        val currentTime = now()
        val iterator = routes.entries.iterator()

        while (iterator.hasNext()) {

            val route = iterator.next().value

            if (isExpired(route, currentTime)) {
                iterator.remove()
            }
        }

    }

    fun learn(
        destination: Int,
        nextHop: Int,
        hopCount: Int
    ) {
        //1. Gelen routing bilgisini doğrula.
        if (destination == myId || nextHop == myId) return

        if (!isValidNodeId(destination)) return
        if (!isValidNodeId(nextHop)) return

        if (hopCount <= 0 ) return
        if (!neighbors.isActive(nextHop)) return

        //2. Mevcut zamanı ve varsa eski yolu al.
        val currentTime = now()
        val existing = routes[destination]

        //3. Yeni yolun kabuol edilip edilmeyeciğini belirle.
        val shouldUpdate = when {
            existing == null -> true

            isExpired(existing, currentTime) -> true

            !neighbors.isActive(existing.nextHop) -> true

            hopCount < existing.hopCount -> true

            nextHop == existing.nextHop -> true

            else -> false
        }

        //4. Yeni bilgiyi routing tablosuna kaydet.
        if (shouldUpdate) {
            routes[destination] = RouteEntry(
                destination = destination,
                nextHop = nextHop,
                hopCount = hopCount,
                updateAt = currentTime
            )

        }
    }

    // yol seçme algoritması

    fun nextHopFor(destination: Int): Int? {

        //1. Geçersiz hedefleri reddet.
        if(!isValidNodeId(destination)) return null
        if(destination == myId) return null

        //2. Doğrudan bağlantı her zaman öncelikli.
        if (neighbors.isActive(destination)) {
            return destination
        }

        //3. Öğrenilmiş yolu bul.
        val route = routes[destination] ?: return null

        //4. Yolun geçerliliğini kontrol et.
        if (
            isExpired(route, now()) ||
            !neighbors.isActive(route.nextHop)
        ) {
            routes.remove(destination)
            return null
        }

        //5. Geçerli next hop bilgisini döndür.
        return route.nextHop

    }

    //yol geçersizleştirme

    override fun onNeighborLost(nodeId: Int) {

        val iterator = routes.entries.iterator()

        while (iterator.hasNext()) {

            val route = iterator.next().value

            if (
                route.nextHop == nodeId ||
                route.destination == nodeId
            ) {
                iterator.remove()
            }
        }
    }

    fun start() {

        //Birden fazla zamanlayıcı oluşturulmasını engelle.
        if (running) return

        //Komşu kaybı bildirimlerine abone ol.
        if (!listenerRegistered) {
            neighbors.addListener(this)
            listenerRegistered = true
        }

        running = true

        //Routing tablosunu her 5 saniyede bir temizle.
        cleanupTask = executor.scheduleWithFixedDelay(
            {cleanupExpiredRoutes() },
            CLEANUP_INTERVAL_MS,
            CLEANUP_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )

    }

    fun stop() {

        running = false

        cleanupTask?.cancel(false)
        cleanupTask = null

        routes.clear()
    }

    fun snapshot(): List<RouteEntry> {

        val currentTime = now()

        return routes.values.filter { route ->

            !isExpired(route, currentTime) && neighbors.isActive(route.nextHop)
        }.sortedBy {it.destination}
    }

    fun knownDestinations(): List<Int> {

        val directDestinations = neighbors
            .activeNeighbors()
            .map {it.nodeId}

        val learnedDestinations = snapshot()
            .map {it.destination}

        return (directDestinations + learnedDestinations)
            .filter { it != myId && isValidNodeId(it)}
            .distinct()
            .sorted()
    }

}