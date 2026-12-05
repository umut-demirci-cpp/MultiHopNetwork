package com.bil499.multihopnetwork.ble

import java.util.UUID

/** Wire identifiers shared by advertising, scanning and both GATT roles. */
internal object BleProtocolIds {
    val SERVICE_UUID: UUID = UUID.fromString("12345678-1234-1234-1234-123456789abc")
    val CHARACTERISTIC_UUID: UUID = UUID.fromString("87654321-4321-4321-4321-cba987654321")
}