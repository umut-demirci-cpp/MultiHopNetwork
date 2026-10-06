package com.bil499.multihopnetwork

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.bil499.multihopnetwork.ble.AndroidBleTransport

class MainActivity : ComponentActivity() {

    private lateinit var bleTransport: AndroidBleTransport

    private val bluetoothPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->

            val allGranted = permissions.values.all { it }

            if (!allGranted) {
                println("BLE permissions denied")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        bleTransport = AndroidBleTransport(this)

        requestBluetoothPermissions()

        // Basit test ekranı
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 100, 50, 50)
        }

        val advertiseButton = Button(this).apply {
            text = "START ADVERTISING"

            setOnClickListener {
                bleTransport.startAdvertising()
            }
        }

        val scanButton = Button(this).apply {
            text = "START SCANNING"

            setOnClickListener {
                bleTransport.startScanning()
            }
        }

        val stopButton = Button(this).apply {
            text = "STOP BLE"

            setOnClickListener {
                bleTransport.stopScanning()
                bleTransport.stopAdvertising()
            }
        }

        layout.addView(advertiseButton)
        layout.addView(scanButton)
        layout.addView(stopButton)

        setContentView(layout)
    }

    private fun requestBluetoothPermissions() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            bluetoothPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            )

        } else {

            bluetoothPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()

        bleTransport.stopScanning()
        bleTransport.stopAdvertising()
    }
}