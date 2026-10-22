package com.bil499.multihopnetwork.protocol

enum class PacketType(val code: Byte) {

    DATA(1),

    HELLO(2),

    ACK(3);

    companion object {
        fun fromCode(code: Byte): PacketType? {
            return entries.firstOrNull { it.code == code }
        }
    }
}