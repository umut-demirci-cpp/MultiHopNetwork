package com.bil499.multihopnetwork

import android.app.Application
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    init {
        model.onStateChanged = { uiState = it }
        meshNode.observe { snapshot -> model.onSnapshot(snapshot) }
    }

    override fun onCleared() {
        meshNode.clearObserver()
        meshNode.stop()
    }
}
