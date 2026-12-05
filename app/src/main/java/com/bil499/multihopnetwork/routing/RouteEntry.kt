package com.bil499.multihopnetwork.routing

data class RouteEntry(
    val destination: Int,
    val nextHop: Int,
    val hopCount: Int,
    val updateAt: Long
)
