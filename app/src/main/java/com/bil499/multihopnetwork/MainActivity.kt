
package com.bil499.multihopnetwork

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    /*
     * Bütün ağ modüllerini yöneten MeshNode.
     *
     * Activity artık BLE nesnelerini doğrudan
     * oluşturmayacak ve yönetmeyecek.
     */
    private lateinit var meshNode: MeshNode

    // Geçici ağ durum ekranı.
    private lateinit var statusText: TextView

    /*
     * Bluetooth izinlerinin sonucunu dinler.
     */
    private val bluetoothPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {

            if (hasBluetoothPermissions()) {

                // Gerekli izinler verildiğinde ağı başlat.
                startMeshNetwork()

            } else {

                statusText.text = "Bluetooth permissions denied"

                Log.w(
                    "MultiHopNode",
                    "Bluetooth permissions denied"
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // MeshNode nesnesini oluştur.
        meshNode = MeshNode(this)

        // Geçici test ekranını hazırla.
        statusText = TextView(this).apply {

            textSize = 18f

            setPadding(50, 100, 50, 50)

            text = "Node ID: ${meshNode.myId}\nWaiting..."
        }

        setContentView(statusText)

        // MeshNode tarafından gönderilen ağ durumunu dinle.
        meshNode.observe { snapshot ->

            statusText.text = """
                Multi-Hop Network

                Node ID: ${snapshot.myId}

                Running: ${snapshot.running}

                Neighbors: ${snapshot.neighbors.size}

                Routes: ${snapshot.routes.size}

                Known destinations: ${snapshot.knownDestinations.size}

                Outgoing messages: ${snapshot.outgoing.size}

                Received messages: ${snapshot.received.size}
            """.trimIndent()
        }

        // Bluetooth izinlerini kontrol et.
        requestBluetoothPermissions()
    }

    /*
     * Android sürümüne göre gerekli
     * Bluetooth izinlerini belirler.
     */
    private fun requiredBluetoothPermissions(): Array<String> {

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )

        } else {

            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    /*
     * Gerekli izinlerin tamamının
     * verilmiş olup olmadığını kontrol eder.
     */
    private fun hasBluetoothPermissions(): Boolean {

        return requiredBluetoothPermissions().all { permission ->

            checkSelfPermission(permission) ==
                    PackageManager.PERMISSION_GRANTED
        }
    }

    /*
     * İzinler mevcutsa ağı doğrudan başlatır.
     * Değilse kullanıcıdan izin ister.
     */
    private fun requestBluetoothPermissions() {

        if (hasBluetoothPermissions()) {

            startMeshNetwork()

        } else {

            bluetoothPermissionLauncher.launch(
                requiredBluetoothPermissions()
            )
        }
    }

    /*
     * Mesh ağını varsayılan ayarlarla başlatır.
     */
    private fun startMeshNetwork() {

        statusText.text = "Starting Mesh Network..."

        meshNode.start(MeshConfig())
    }

    /*
     * Activity kapatılırken ekran dinleyicisini
     * temizler ve ağı durdurur.
     */
    override fun onDestroy() {

        meshNode.clearObserver()

        meshNode.stop()

        super.onDestroy()
    }
}