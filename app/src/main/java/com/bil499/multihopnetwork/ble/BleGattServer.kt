package com.bil499.multihopnetwork.ble

import android.Manifest
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.ActivityCompat
import java.util.UUID
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt

class BleGattServer(
    private val context: Context
) {
    @Volatile
    var onBytesReceived: ((ByteArray) -> Unit)? = null

    @Volatile
    var onBytesReceivedFromPeer:
            ((String, ByteArray) -> Unit)? = null

    /*
     * Android'in Bluetooth servisine erişmek için BluetoothManager kullanılır.
     * Bu manager üzerinden GATT Server açacağız.
     */
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager


    /*
     * Advertising ve scanning sırasında kullandığımız Service UUID ile
     * aynı UUID'yi burada da kullanıyoruz.
     *
     * Böylece keşfedilen BLE servisi ile GATT içerisindeki servis
     * aynı projeye ait olur.
     */
    private val SERVICE_UUID =
        UUID.fromString("12345678-1234-1234-1234-123456789abc")


    /*
     * Service içerisinde veri taşımak için ayrı bir Characteristic UUID.
     *
     * Service'i bir klasör gibi düşünürsek Characteristic,
     * o klasör içerisindeki veri alanı gibi düşünülebilir.
     */
    private val CHARACTERISTIC_UUID =
        UUID.fromString("87654321-4321-4321-4321-cba987654321")


    /*
     * Açılan GATT Server'ın referansını burada tutacağız.
     *
     * Server açılmadan önce null'dır.
     */
    private var gattServer: BluetoothGattServer? = null

    private var pendingStartupResult: ((Boolean) -> Unit)? = null

    private var activeServerCallback: BluetoothGattServerCallback? = null

    // True only after the GATT service is successfully added.
    private var serverReady = false

    /**
     * Checks whether a callback and its GATT server
     * still belong to the current server session.
     */
    private fun isCurrentSession(
        source: BluetoothGattServerCallback,
        server: BluetoothGattServer
    ): Boolean {
        return synchronized(this) {
            activeServerCallback === source &&
                    gattServer === server
        }
    }

    /*
     * GATT Server üzerinde gerçekleşen olayları takip eder.
     *
     * Bir servis eklendiğinde Android bize onServiceAdded()
     * fonksiyonu üzerinden işlemin sonucunu bildirir.
     */
    private fun createGattServerCallback(): BluetoothGattServerCallback =
        object : BluetoothGattServerCallback() {

            override fun onServiceAdded(
                status: Int,
                service: BluetoothGattService
            ) {
                if (service.uuid != SERVICE_UUID) {
                    return
                }

                val success = status == BluetoothGatt.GATT_SUCCESS

                if (success) {
                    Log.d(
                        "MultiHopBLE",
                        "GATT Service added successfully: ${service.uuid}"
                    )
                } else {
                    Log.e(
                        "MultiHopBLE",
                        "GATT Service adding failed: $status"
                    )
                }

                completeStartup(this, success)
            }

            /*
            * Başka bir BLE cihazı characteristic'e veri yazmak
            * istediğinde Android bu fonksiyonu çağırır.
            *
            * Örneğin tablet "Hello" mesajını gönderdiğinde
            * bu fonksiyon telefon üzerinde çalışacaktır.
            */

            override fun onCharacteristicWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                characteristic: BluetoothGattCharacteristic,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray
            ) {

                val (server, ready) = synchronized(this@BleGattServer) {

                    if (activeServerCallback !== this) {
                        return
                    }

                    val currentServer = gattServer ?: return

                    currentServer to serverReady
                }

                val validRequest =
                    ready &&
                            characteristic.uuid == CHARACTERISTIC_UUID &&
                            !preparedWrite &&
                            offset == 0

                val status = when {

                    !ready ->
                        BluetoothGatt.GATT_FAILURE

                    !validRequest ->
                        BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED

                    else ->
                        BluetoothGatt.GATT_SUCCESS
                }

                if (validRequest) {

                    val receivedData = value.copyOf()

                    Log.d(
                        "MultiHopBLE",
                        "GATT bytes received: ${receivedData.size} bytes"
                    )

                    // Notify the legacy listener only for the current session.
                    if (isCurrentSession(this, server)) {

                        try {
                            onBytesReceived?.invoke(
                                receivedData.copyOf()
                            )
                        } catch (e: Exception) {
                            Log.e(
                                "MultiHopBLE",
                                "Legacy receive callback failed",
                                e
                            )
                        }
                    }

                    // Check the session again before notifying the peer listener.
                    if (isCurrentSession(this, server)) {

                        try {
                            onBytesReceivedFromPeer?.invoke(
                                device.address,
                                receivedData
                            )
                        } catch (e: Exception) {
                            Log.e(
                                "MultiHopBLE",
                                "Peer receive callback failed",
                                e
                            )
                        }
                    }

                } else {

                    Log.w(
                        "MultiHopBLE",
                        "Rejected GATT write request: status=$status"
                    )
                }

                if (responseNeeded &&
                    isCurrentSession(this, server)
                ) {
                    sendWriteResponse(
                        server,
                        device,
                        requestId,
                        status
                    )
                }
            }
        }

    /**
     * Sends the result of an incoming GATT write request.
     */
    private fun sendWriteResponse(
        server: BluetoothGattServer,
        device: BluetoothDevice,
        requestId: Int,
        status: Int
    ) {

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                "MultiHopBLE",
                "Cannot send GATT response: permission missing"
            )

            return
        }

        try {

            val sent = server.sendResponse(
                device,
                requestId,
                status,
                0,
                null
            )

            if (!sent) {
                Log.w(
                    "MultiHopBLE",
                    "GATT response could not be sent: requestId=$requestId"
                )
            }

        } catch (e: SecurityException) {

            Log.w(
                "MultiHopBLE",
                "GATT response permission denied",
                e
            )

        } catch (e: Exception) {

            Log.e(
                "MultiHopBLE",
                "GATT response failed",
                e
            )
        }
    }

    private fun completeStartup(
        source: BluetoothGattServerCallback,
        success: Boolean
    ) {
        val callback = synchronized(this) {

            // Ignore callbacks from previous server sessions.
            if (activeServerCallback !== source) {
                return
            }

            val result = pendingStartupResult ?: return

            // Complete the startup only once.
            pendingStartupResult = null

            serverReady = success

            if (!success) {
                closeServerLocked()
            }

            result
        }

        callback(success)
    }

    private fun closeServerLocked() {

        serverReady = false

        activeServerCallback = null
        pendingStartupResult = null

        val server = gattServer
        gattServer = null

        try {
            server?.close()
        } catch (e: SecurityException) {
            Log.w(
                "MultiHopBLE",
                "Cannot close GATT Server: permission denied",
                e
            )
        } catch (e: Exception) {
            Log.w(
                "MultiHopBLE",
                "GATT Server close failed",
                e
            )
        }
    }

    /*
     * Bu cihaz üzerinde GATT Server'ı başlatır.
     *
     * Server içerisinde:
     *
     * MultiHop Service
     *      |
     *      └── Data Characteristic
     *
     * yapısını oluşturuyoruz.
     */

    @Synchronized
    fun startServer(onResult: (Boolean) -> Unit = {}) {

        closeServerLocked()

        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(
                "MultiHopBLE",
                "BLUETOOTH_CONNECT permission missing"
            )

            onResult(false)
            return
        }

        val callback = createGattServerCallback()

        activeServerCallback = callback
        pendingStartupResult = onResult

        try {
            val server = bluetoothManager.openGattServer(
                context,
                callback
            )

            if (server == null) {
                Log.e(
                    "MultiHopBLE",
                    "GATT Server could not be opened"
                )

                completeStartup(callback, false)
                return
            }

            gattServer = server

            val service = BluetoothGattService(
                SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY
            )

            val characteristic = BluetoothGattCharacteristic(
                CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                        BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_WRITE or
                        BluetoothGattCharacteristic.PERMISSION_READ
            )

            if (!service.addCharacteristic(characteristic)) {
                Log.e(
                    "MultiHopBLE",
                    "GATT Characteristic could not be added"
                )

                completeStartup(callback, false)
                return
            }

            if (server.addService(service)) {
                Log.d(
                    "MultiHopBLE",
                    "GATT Service adding started"
                )
            } else {
                Log.e(
                    "MultiHopBLE",
                    "GATT Service could not be added"
                )

                completeStartup(callback, false)
            }

        } catch (e: Exception) {
            Log.e(
                "MultiHopBLE",
                "GATT Server startup failed",
                e
            )

            completeStartup(callback, false)
        }
    }

    /*
     * GATT Server'ı kapatır ve kullanılan kaynakları serbest bırakır.
     */
    @Synchronized
    fun stopServer() {

        closeServerLocked()

        Log.d(
            "MultiHopBLE",
            "GATT Server stopped"
        )
    }
}