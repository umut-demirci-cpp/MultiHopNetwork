package com.bil499.multihopnetwork.ble

import android.Manifest
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.ActivityCompat
import com.bil499.multihopnetwork.ble.BleProtocolIds.SERVICE_UUID
import com.bil499.multihopnetwork.ble.BleProtocolIds.CHARACTERISTIC_UUID
import java.util.ArrayDeque
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Owns the FIFO, retry and watchdog for exactly one GATT connection.
 * All operations and scheduled tasks use the connection owner's network thread.
 * The owner validates GATT identity and closes the peer on terminal failure.
 */
internal class GattWriteQueue(
    private val context: Context,
    private val executor: ScheduledExecutorService,
    private val address: String,
    private val readyGatt: () -> BluetoothGatt?,
    private val isCurrent: (BluetoothGatt) -> Boolean,
    private val onFailure: () -> Unit
) {
    private val writeQueue = ArrayDeque<ByteArray>()
    private val writeLock = Any()
    private var writeInProgress = false
    private var writeTimeout: ScheduledFuture<*>? = null
    private var writeRetryTask: ScheduledFuture<*>? = null
    private var writeRetryCount = 0

    private companion object {
        const val MAX_PENDING_WRITES = 100
        const val WRITE_TIMEOUT_MS = 5_000L
        const val WRITE_RETRY_INITIAL_DELAY_MS = 100L
        const val MAX_WRITE_RETRIES = 3
        const val LEGACY_WRITE_REJECTED = -1
    }

    /** True means the packet was accepted into the queue, not delivered. */
    fun enqueue(data: ByteArray): Boolean {
        synchronized(writeLock) {
            if (writeQueue.size >= MAX_PENDING_WRITES) {
                Log.e("MultiHopBLE", "GATT peer write queue is full: $address")
                return false
            }
            writeQueue.addLast(data.copyOf())
        }
        Log.d("MultiHopBLE", "GATT message queued for $address: ${data.size} bytes")
        startNextWrite()
        return true
    }

    /** The connection owner has already checked GATT identity and characteristic UUID. */
    fun onWriteCompleted(status: Int) {
        synchronized(writeLock) {
            if (!writeInProgress) return
            writeTimeout?.cancel(false)
            writeTimeout = null
            writeInProgress = false
        }
        if (status == BluetoothGatt.GATT_SUCCESS) {
            Log.d("MultiHopBLE", "GATT message written successfully")
        } else {
            Log.e("MultiHopBLE", "GATT message write failed: $status")
        }
        startNextWrite()
    }

    /**
     * Retries a write that was not accepted by Android.
     * The packet remains at the head of the FIFO queue.
     */
    private fun scheduleWriteRetry(
        gatt: BluetoothGatt
    ) {
        if (writeRetryCount >= MAX_WRITE_RETRIES) {
            Log.e(
                "MultiHopBLE",
                "GATT write retry limit reached: ${address}"
            )

            onFailure()
            return
        }

        val delay = WRITE_RETRY_INITIAL_DELAY_MS *
                (1L shl writeRetryCount)

        writeRetryCount++

        synchronized(writeLock) {
            writeInProgress = false
        }

        Log.w(
            "MultiHopBLE",
            "Retrying GATT write for ${address} " +
                    "in ${delay}ms " +
                    "(${writeRetryCount}/$MAX_WRITE_RETRIES)"
        )

        try {
            writeRetryTask = executor.schedule(
                Runnable {
                    writeRetryTask = null

                    if (!isCurrent(gatt)) {
                        return@Runnable
                    }

                    startNextWrite()
                },
                delay,
                TimeUnit.MILLISECONDS
            )
        } catch (e: RejectedExecutionException) {
            Log.w(
                "MultiHopBLE",
                "Cannot schedule GATT write retry",
                e
            )

            onFailure()
        }
    }

    /**
     * Starts a watchdog for an accepted GATT write operation.
     *
     * A timed-out GATT connection is closed because a late
     * callback cannot be safely matched to a subsequent write.
     */
    private fun startWriteTimeout(
        gatt: BluetoothGatt
    ) {
        writeTimeout?.cancel(false)

        writeTimeout = executor.schedule(
            Runnable {

                // Ignore operations belonging to removed connections.
                if (!isCurrent(gatt)) {
                    return@Runnable
                }

                val stillWriting = synchronized(writeLock) {
                    writeInProgress
                }

                if (!stillWriting) {
                    return@Runnable
                }

                Log.w(
                    "MultiHopBLE",
                    "GATT write timed out: ${address}"
                )

                onFailure()
            },
            WRITE_TIMEOUT_MS,
            TimeUnit.MILLISECONDS
        )
    }

    private fun startNextWrite() {

        val gatt = readyGatt() ?: return

        val data = synchronized(writeLock) {

            // Do not start another write while waiting for
            // a callback or a scheduled retry.
            if (writeInProgress ||
                writeRetryTask != null ||
                writeQueue.isEmpty()
            ) {
                return
            }

            // Keep the packet queued until Android accepts it.
            val nextPacket = writeQueue.peekFirst()
                ?: return

            writeInProgress = true

            nextPacket
        }

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e("MultiHopBLE", "Bluetooth permission missing")

            onFailure()
            return
        }

        val result = try {

            val characteristic = gatt
                .getService(SERVICE_UUID)
                ?.getCharacteristic(CHARACTERISTIC_UUID)

            if (characteristic == null) {
                Log.e(
                    "MultiHopBLE",
                    "GATT characteristic not found"
                )

                onFailure()
                return
            }

            if (android.os.Build.VERSION.SDK_INT >= 33) {

                gatt.writeCharacteristic(
                    characteristic,
                    data,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                )

            } else {

                @Suppress("DEPRECATION")
                characteristic.value = data

                characteristic.writeType =
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

                @Suppress("DEPRECATION")
                val started =
                    gatt.writeCharacteristic(characteristic)

                if (started) {
                    BluetoothStatusCodes.SUCCESS
                } else {
                    LEGACY_WRITE_REJECTED
                }
            }

        } catch (e: SecurityException) {
            Log.e(
                "MultiHopBLE",
                "GATT write permission denied",
                e
            )

            onFailure()
            return

        } catch (e: Exception) {
            Log.e(
                "MultiHopBLE",
                "GATT write could not start",
                e
            )

            onFailure()
            return
        }

        when (result) {

            BluetoothStatusCodes.SUCCESS -> {

                synchronized(writeLock) {
                    // Android accepted the write.
                    writeQueue.removeFirst()
                    writeRetryCount = 0
                }

                try {
                    startWriteTimeout(gatt)
                } catch (e: RejectedExecutionException) {
                    onFailure()
                    return
                }

                Log.d(
                    "MultiHopBLE",
                    "GATT peer write requested: " +
                            "${address}, ${data.size} bytes"
                )
            }

            BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY,
            LEGACY_WRITE_REJECTED -> {

                scheduleWriteRetry(gatt)
            }

            else -> {

                Log.e(
                    "MultiHopBLE",
                    "GATT write rejected: " +
                            "${address}, status=$result"
                )

                onFailure()
            }
        }
    }

    /** Cancels pending tasks and discards packets for this connection. */
    fun clear() {

        synchronized(writeLock) {

            writeTimeout?.cancel(false)
            writeTimeout = null

            writeRetryTask?.cancel(false)
            writeRetryTask = null

            writeRetryCount = 0

            Log.d(
                "MultiHopBLE",
                "Clearing peer write queue: " +
                        "${address}, " +
                        "${writeQueue.size} pending messages"
            )

            writeQueue.clear()
            writeInProgress = false
        }
    }

}