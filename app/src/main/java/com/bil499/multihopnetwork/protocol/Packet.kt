package com.bil499.multihopnetwork.protocol

data class Packet(
    val packetId: String,
    val source: String,
    val destination: String,
    val ttl: Int,
    val payload: String
)
