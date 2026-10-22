package com.bil499.multihopnetwork.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

object PacketCodec {

    fun serialize(packet: Packet): ByteArray {

        val buffer = ByteBuffer
            .allocate(Packet.HEADER_SIZE + packet.payload.size)
            .order(ByteOrder.BIG_ENDIAN)

        buffer.put(Packet.PROTOCOL_VERSION.toByte())
        buffer.put(packet.type.code)
        buffer.put(packet.ttl.toByte())
        buffer.put(packet.hopCount.toByte())
        buffer.putInt(packet.packetId)
        buffer.putInt(packet.source)
        buffer.putInt(packet.destination)
        buffer.put(packet.fragmentIndex.toByte())
        buffer.put(packet.fragmentCount.toByte())
        buffer.putShort(packet.payload.size.toShort())
        buffer.put(packet.payload)

        return buffer.array()
    }

    fun deserialize(bytes: ByteArray): Packet? {

        if (bytes.size < Packet.HEADER_SIZE) return null
        if (bytes.size > Packet.MAX_PACKET_SIZE) return null

        val buffer = ByteBuffer
            .wrap(bytes)
            .order(ByteOrder.BIG_ENDIAN)

        val version = buffer.get().toInt() and 0xFF
        if (version != Packet.PROTOCOL_VERSION) return null

        val type = PacketType.fromCode(buffer.get()) ?: return null

        val ttl = buffer.get().toInt() and 0xFF
        val hopCount = buffer.get().toInt() and 0xFF
        val packetId = buffer.getInt()
        val source = buffer.getInt()
        val destination = buffer.getInt()
        val fragmentIndex = buffer.get().toInt() and 0xFF
        val fragmentCount = buffer.get().toInt() and 0xFF
        val payloadLength = buffer.getShort().toInt() and 0xFFFF

        if (payloadLength != buffer.remaining()) return null

        val payload = ByteArray(payloadLength)
        buffer.get(payload)

        return try {
            Packet(
                type = type,
                packetId = packetId,
                source = source,
                destination = destination,
                ttl = ttl,
                hopCount = hopCount,
                fragmentIndex = fragmentIndex,
                fragmentCount = fragmentCount,
                payload = payload
            )
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}