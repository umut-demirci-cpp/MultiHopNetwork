package com.bil499.multihopnetwork

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.bil499.multihopnetwork.protocol.Packet
import com.bil499.multihopnetwork.ui.AliasBook
import com.bil499.multihopnetwork.ui.MeshActions
import com.bil499.multihopnetwork.ui.MeshApp
import com.bil499.multihopnetwork.ui.MeshScreenModel
import com.bil499.multihopnetwork.ui.MeshUiState
import com.bil499.multihopnetwork.ui.theme.MultiHopNetworkTheme

/*
 * Uygulamanın tek ekranı.
 *
 * MeshNode ağı çalıştırır; MeshScreenModel onun durumunu ekrana
 * uygun hale getirir; MeshApp (Compose) ekranı çizer.
 * Activity yalnız bunları birbirine bağlar ve izinleri ister.
 */
class MainActivity : ComponentActivity() {

    private lateinit var meshNode: MeshNode
    private lateinit var model: MeshScreenModel

    // Compose bu değer değişince ekranı yeniden çizer.
    private var uiState by mutableStateOf<MeshUiState?>(null)

    private val bluetoothPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            model.onPermissionsResult(hasBluetoothPermissions())
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        meshNode = MeshNode(this)

        model = MeshScreenModel(
            myId = meshNode.myId,
            aliasBook = loadAliases(),
            network = object : MeshScreenModel.NetworkControl {
                override fun start(config: MeshConfig) = meshNode.start(config)
                override fun stop() = meshNode.stop()
                override fun send(destination: Int, text: String) =
                    meshNode.sendMessage(destination, text)
            },
            notify = { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() },
            elapsedNow = { SystemClock.elapsedRealtime() },
            wallNow = { System.currentTimeMillis() }
        )

        model.onStateChanged = { uiState = it }
        uiState = model.state

        meshNode.observe { snapshot -> model.onSnapshot(snapshot) }

        val actions = MeshActions(
            onSelectConversation = model::selectConversation,
            onConversationVisible = model::setConversationVisible,
            onSend = model::send,
            onSetAlias = model::setAlias,
            onSetIgnored = model::setIgnored,
            onApplyFilter = model::applyFilter,
            onClearFilter = model::clearFilter,
            onRequestPermissions = ::requestBluetoothPermissions
        )

        setContent {
            MultiHopNetworkTheme {
                uiState?.let { MeshApp(it, actions) }
            }
        }

        requestBluetoothPermissions()
    }

    override fun onDestroy() {
        meshNode.clearObserver()
        meshNode.stop()
        super.onDestroy()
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
            model.onPermissionsResult(true)
        } else {
            bluetoothPermissionLauncher.launch(requiredBluetoothPermissions())
        }
    }

    // --- İsimlerin saklanması ---

    /*
     * Cihaz isimleri telefonda saklanır; uygulama kapanıp açılınca kaybolmaz.
     * Test ekranıyla aynı dosyayı kullanır, verilen isimler korunur.
     */
    private fun loadAliases(): AliasBook {

        val prefs = getSharedPreferences(ALIAS_PREFS, Context.MODE_PRIVATE)
        val initial = mutableMapOf<Int, String>()

        for ((key, value) in prefs.all) {
            if (!key.startsWith(ALIAS_KEY_PREFIX) || value !is String) continue

            val hex = key.removePrefix(ALIAS_KEY_PREFIX)
            val id = hex.toLongOrNull(16)?.toInt() ?: continue
            initial[id] = value
        }

        return AliasBook(initial) { id, alias ->
            val key = ALIAS_KEY_PREFIX + Packet.idToHex(id)
            prefs.edit {
                if (alias == null) remove(key) else putString(key, alias)
            }
        }
    }

    companion object {
        private const val ALIAS_PREFS = "test_screen_aliases"
        private const val ALIAS_KEY_PREFIX = "alias_"
    }
}
