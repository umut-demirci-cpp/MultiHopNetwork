package com.bil499.multihopnetwork

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.bil499.multihopnetwork.ui.MeshActions
import com.bil499.multihopnetwork.ui.MeshApp
import com.bil499.multihopnetwork.ui.theme.MultiHopNetworkTheme

/*
 * Uygulamanın tek ekranı.
 *
 * Ağ ve ekran modeli MeshViewModel'de yaşar; Activity yalnız ekranı
 * çizer ve Android'e ait işleri (izinler) yapar. Ekran döndürülünce
 * Activity yeniden oluşturulur ama ViewModel ve ağ olduğu gibi kalır.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MeshViewModel by viewModels()

    private val bluetoothPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            viewModel.model.onPermissionsResult(hasBluetoothPermissions())
        }

    // Sistem "Bluetooth açılsın mı?" penceresi kapanınca durumu yenile.
    private val enableBluetoothLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) {
            viewModel.refreshBluetooth()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val model = viewModel.model

        val actions = MeshActions(
            onSelectConversation = model::selectConversation,
            onConversationVisible = model::setConversationVisible,
            onSend = model::send,
            onSendTo = model::sendTo,
            onSetAlias = model::setAlias,
            onAddContact = model::addContact,
            onRemoveContact = model::removeContact,
            onSetIgnored = model::setIgnored,
            onApplyFilter = model::applyFilter,
            onClearFilter = model::clearFilter,
            onSetDebugDetails = model::setDebugDetails,
            onRequestPermissions = ::requestBluetoothPermissions,
            onSetNetworkEnabled = model::setNetworkEnabled,
            onEnableBluetooth = ::enableBluetooth,
            onOpenBluetoothSettings = ::openBluetoothSettings
        )

        setContent {
            MultiHopNetworkTheme {
                MeshApp(viewModel.uiState, actions)
            }
        }

        // Döndürmeden sonra izinler zaten sorulmuş; yeniden sorulmaz.
        if (savedInstanceState == null) {
            requestBluetoothPermissions()
        }
    }

    override fun onResume() {
        super.onResume()
        // Ayarlardan dönüldüyse Bluetooth değişmiş olabilir.
        viewModel.refreshBluetooth()
    }

    // --- Bluetooth ---

    /*
     * Android 13'ten beri uygulamalar Bluetooth'u kendi açıp kapatamaz;
     * sistemden kullanıcıya "açılsın mı?" diye sormasını isteriz.
     */
    private fun enableBluetooth() {
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions()
            return
        }
        try {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (_: SecurityException) {
            openBluetoothSettings()
        } catch (_: ActivityNotFoundException) {
            openBluetoothSettings()
        }
    }

    // Kapatmak için sistemin Bluetooth ayarları açılır.
    private fun openBluetoothSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Bluetooth ayarları açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    // --- İzinler ---

    private fun requiredBluetoothPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun hasBluetoothPermissions(): Boolean {
        return requiredBluetoothPermissions().all { permission ->
            checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestBluetoothPermissions() {
        if (hasBluetoothPermissions()) {
            viewModel.model.onPermissionsResult(true)
        } else {
            bluetoothPermissionLauncher.launch(requiredBluetoothPermissions())
        }
    }
}
