package com.bil499.multihopnetwork.protocol

import kotlin.random.Random

data class Packet(

    val type: PacketType,
    val packetId: Int,
    val source: Int,
    val destination: Int,
    val ttl: Int = DEFAULT_TTL,
    val hopCount: Int = 0,
    val fragmentIndex: Int = 0,
    val fragmentCount: Int = 1,
    val payload: ByteArray = ByteArray(0)
) {

    init {
        require(ttl in 0..255) { "ttl 0-255 arasında olmalı: $ttl" }
        require(hopCount in 0..255) { "hopCount 0-255 arasında olmalı: $hopCount" }
        require(fragmentCount in 1..255) { "fragmentCount 1-255 arasında olmalı: $fragmentCount" }
        require(fragmentIndex in 0 until fragmentCount) {
            "fragmentIndex 0 ile ${fragmentCount - 1} arasında olmalı: $fragmentIndex"
        }
        require(payload.size <= MAX_PAYLOAD_SIZE) {
            "payload en fazla $MAX_PAYLOAD_SIZE byte olabilir: ${payload.size}"
        }
    }

    fun payloadAsText(): String = payload.toString(Charsets.UTF_8)
    fun isBroadcast(): Boolean = destination == BROADCAST_ID

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Packet) return false
        return type == other.type &&
                packetId == other.packetId &&
                source == other.source &&
                destination == other.destination &&
                ttl == other.ttl &&
                hopCount == other.hopCount &&
                fragmentIndex == other.fragmentIndex &&
                fragmentCount == other.fragmentCount &&
                payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = 31 * result + packetId
        result = 31 * result + source
        result = 31 * result + destination
        result = 31 * result + ttl
        result = 31 * result + hopCount
        result = 31 * result + fragmentIndex
        result = 31 * result + fragmentCount
        result = 31 * result + payload.contentHashCode()
        return result
    }

    override fun toString(): String {
        return "Packet(type=$type, id=$packetId, " +
                "src=${idToHex(source)}, dst=${idToHex(destination)}, " +
                "ttl=$ttl, hops=$hopCount, " +
                "frag=${fragmentIndex + 1}/$fragmentCount, " +
                "payload=${payload.size} bytes)"
    }
    companion object {
        const val PROTOCOL_VERSION = 1
        const val HEADER_SIZE = 20
        const val MAX_PACKET_SIZE = 244
        const val MAX_PAYLOAD_SIZE = MAX_PACKET_SIZE - HEADER_SIZE
        const val BROADCAST_ID = -1
        const val DEFAULT_TTL = 5

        fun newPacketId(): Int = Random.nextInt()

        fun data(source: Int, destination: Int, text: String): Packet {
            return Packet(
                type = PacketType.DATA,
                packetId = newPacketId(),
                source = source,
                destination = destination,
                payload = text.toByteArray(Charsets.UTF_8)
            )
        }

        fun hello(source: Int): Packet {
            return Packet(
                type = PacketType.HELLO,
                packetId = newPacketId(),
                source = source,
                destination = BROADCAST_ID,
                ttl = 1
            )
        }

        fun idToHex(id: Int): String = "%08X".format(id)
    }
}