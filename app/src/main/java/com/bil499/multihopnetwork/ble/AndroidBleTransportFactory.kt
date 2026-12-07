package com.bil499.multihopnetwork.ble

import android.content.Context
import java.util.concurrent.ScheduledExecutorService

/** Creates the Android transport on its owning network thread. */
internal fun createAndroidBleTransport(
    context: Context,
    executor: ScheduledExecutorService
): BleTransport = AndroidBleTransport(context).apply {
    val client = BleGattClient(context, executor)
    val server = BleGattServer(context)
    attachGattClient(client)
    attachGattServer(server)
}