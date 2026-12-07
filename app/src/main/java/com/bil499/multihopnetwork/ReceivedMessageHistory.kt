package com.bil499.multihopnetwork

/** Bounded message history, accessed only on the network executor. */
internal class ReceivedMessageHistory {
    private val messages = mutableListOf<ReceivedMessage>()

    fun add(message: ReceivedMessage) {
        messages.add(message)
        if (messages.size > MAX_MESSAGES) messages.removeAt(0)
    }

    fun clear() = messages.clear()

    fun snapshot(): List<ReceivedMessage> = messages.toList()

    private companion object {
        const val MAX_MESSAGES = 50
    }
}