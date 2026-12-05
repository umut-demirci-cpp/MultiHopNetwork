package com.bil499.multihopnetwork

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

internal enum class GattStartupResult {
    READY,
    FAILED,
    TIMEOUT
}

/*
 * GATT Server başlatma sonucunu ve timeout sürecini yönetir.
 *
 * Sonuçlar ortak network executor üzerinde işlenir.
 * Başlatma işlemi yalnızca bir kez tamamlanabilir.
 */
internal fun awaitGattStartup(
    executor: ScheduledExecutorService,
    timeoutMs: Long,
    startServer: ((Boolean) -> Unit) -> Unit,
    postEvent: (() -> Unit) -> Unit,
    onResult: (GattStartupResult) -> Unit
) {
    var completed = false

    val timeout = executor.schedule(
        Runnable {
            postEvent {
                if (!completed) {
                    completed = true
                    onResult(GattStartupResult.TIMEOUT)
                }
            }
        },
        timeoutMs,
        TimeUnit.MILLISECONDS
    )

    try {
        startServer { success ->
            postEvent {
                if (!completed) {
                    completed = true
                    timeout.cancel(false)

                    val result = if (success) {
                        GattStartupResult.READY
                    } else {
                        GattStartupResult.FAILED
                    }

                    onResult(result)
                }
            }
        }
    } catch (e: Exception) {
        timeout.cancel(false)
        throw e
    }
}
