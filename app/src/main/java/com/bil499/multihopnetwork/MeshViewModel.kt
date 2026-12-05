package com.bil499.multihopnetwork

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.bil499.multihopnetwork.ui.MeshScreenModel
import com.bil499.multihopnetwork.ui.MeshUiState

/*
 * Ağı ve ekran modelini ekran döndürmelerinden korur.
 *
 * Android ekran döndürülünce Activity'yi yok edip yeniden oluşturur;
 * ViewModel ise yaşamaya devam eder. Bu yüzden ağ (MeshNode), sohbet
 * geçmişi, açık sohbet ve demo filtresi döndürmede sıfırlanmaz.
 *
 * Uygulama tamamen kapatılınca ViewModel de temizlenir ve ağ durdurulur.
 *
 * Telefonun Bluetooth'u da burada izlenir: kapanınca ağ durdurulur,
 * açılınca yeniden başlatılır.
 */
class MeshViewModel(application: Application) : AndroidViewModel(application) {

    private val meshNode = MeshNode(application)

    val model = MeshScreenModel(
        myId = meshNode.myId,
        aliasBook = AliasStore.load(application),
        network = object : MeshScreenModel.NetworkControl {
            override fun start(config: MeshConfig) = meshNode.start(config)
            override fun stop() = meshNode.stop()
            override fun send(destination: Int, text: String) =
                meshNode.sendMessage(destination, text)
        },
        notify = { Toast.makeText(application, it, Toast.LENGTH_SHORT).show() },
        elapsedNow = { SystemClock.elapsedRealtime() },
        wallNow = { System.currentTimeMillis() }
    )

    // Compose bu değer değişince ekranı yeniden çizer.
    var uiState: MeshUiState by mutableStateOf(model.state)
        private set

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> model.onBluetoothChanged(true)
                // Kapanmaya başlarken durdur: bağlantılar düzgün kapatılsın.
                BluetoothAdapter.STATE_TURNING_OFF,
                BluetoothAdapter.STATE_OFF -> model.onBluetoothChanged(false)
            }
        }
    }

    init {
        model.onStateChanged = { uiState = it }
        meshNode.observe { snapshot -> model.onSnapshot(snapshot) }

        refreshBluetooth()
        ContextCompat.registerReceiver(
            application,
            bluetoothReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    // Bluetooth'un şu anki durumunu modele bildirir (ör. ayarlardan dönünce).
    fun refreshBluetooth() {
        val adapter = getApplication<Application>()
            .getSystemService(BluetoothManager::class.java)
            ?.adapter
        model.onBluetoothChanged(adapter?.isEnabled == true)
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(bluetoothReceiver)
        meshNode.clearObserver()
        meshNode.stop()
    }
}
