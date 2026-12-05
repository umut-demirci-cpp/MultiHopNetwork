package com.bil499.multihopnetwork.ui

import com.bil499.multihopnetwork.neighbor.NeighborState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * Ağ haritasının yerleşimi.
 *
 * Bu telefon merkezde; komşular iç halkada eşit aralıkla;
 * uzaktaki cihazlar dış halkada, ulaşıldıkları komşunun hizasında.
 * Görünmeyen cihazlar haritaya konmaz.
 *
 * Koordinatlar merkezi (0, 0) olan birim kare içindedir (-1..1);
 * çizim bunları ekran boyutuna ölçekler.
 */
object NetworkLayout {

    const val INNER_RADIUS = 0.42f
    const val OUTER_RADIUS = 0.90f

    // Aynı komşu üzerinden ulaşılan uzak cihazlar arasındaki açı.
    private const val REMOTE_SPREAD = PI / 5

    data class Point(val x: Float, val y: Float)

    enum class EdgeKind { NEIGHBOR_ACTIVE, NEIGHBOR_WEAK, ROUTE }

    data class Edge(val fromId: Int, val toId: Int, val kind: EdgeKind)

    data class Layout(
        // Cihaz ID -> konum. Bu telefonun kendisi myId ile (0, 0).
        val positions: Map<Int, Point>,
        val edges: List<Edge>
    )

    fun compute(myId: Int, devices: List<DeviceUi>): Layout {

        val positions = mutableMapOf(myId to Point(0f, 0f))
        val edges = mutableListOf<Edge>()

        val neighbors = devices.filter { it.kind == DeviceKind.NEIGHBOR }
        val angles = mutableMapOf<Int, Double>()

        neighbors.forEachIndexed { index, device ->
            /*
             * Saat yönünde eşit aralık. Başlangıç açısı yarım aralık
             * kaydırılır: böylece hiçbir komşu tam merkezin üstünde veya
             * altında kalmaz ve isimler (dairelerin altında) çakışmaz.
             * 2 komşu: sağ ve sol; 4 komşu: dört çapraz.
             */
            val angle = -PI / 2 + PI / neighbors.size + 2 * PI * index / neighbors.size
            angles[device.id] = angle
            positions[device.id] = polar(INNER_RADIUS, angle)

            val kind = if (device.neighborState == NeighborState.ACTIVE) {
                EdgeKind.NEIGHBOR_ACTIVE
            } else {
                EdgeKind.NEIGHBOR_WEAK
            }
            edges.add(Edge(myId, device.id, kind))
        }

        val remotes = devices.filter { it.kind == DeviceKind.REMOTE }
        val byVia = remotes.groupBy { it.viaId }

        // Komşusu haritada olmayan uzaklar için kalan yerler.
        val orphans = remotes.filter { it.viaId == null || it.viaId !in angles }

        for ((viaId, group) in byVia) {
            val base = angles[viaId] ?: continue

            group.forEachIndexed { index, device ->
                // Komşunun hizasında, birden fazlaysa iki yana açılarak.
                val offset = (index - (group.size - 1) / 2.0) * REMOTE_SPREAD
                positions[device.id] = polar(OUTER_RADIUS, base + offset)
                edges.add(Edge(viaId!!, device.id, EdgeKind.ROUTE))
            }
        }

        orphans.forEachIndexed { index, device ->
            val angle = PI / 2 + 2 * PI * index / orphans.size
            positions[device.id] = polar(OUTER_RADIUS, angle)
        }

        return Layout(positions, edges)
    }

    private fun polar(radius: Float, angle: Double) =
        Point((radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat())
}
