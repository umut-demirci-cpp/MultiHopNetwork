package com.bil499.multihopnetwork.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bil499.multihopnetwork.protocol.Packet

/*
 * Geliştirici paneli: komşu ve yol tablolarının ham hali,
 * mesaj sayaçları. Demoda soru gelince ve raporda kullanılır.
 */
@Composable
fun DeveloperScreen(state: MeshUiState) {

    val now = SystemClock.elapsedRealtime()
    fun nameOf(id: Int) = state.device(id)?.name ?: Packet.idToHex(id)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Gönderilen", state.sentCount, Modifier.weight(1f))
            StatCard("Teslim", state.deliveredCount, Modifier.weight(1f))
            StatCard("Başarısız", state.failedCount, Modifier.weight(1f))
            StatCard("Gelen", state.receivedCount, Modifier.weight(1f))
        }

        Section("Komşu tablosu") {
            if (state.rawNeighbors.isEmpty()) {
                Mono("(boş)")
            }
            for (n in state.rawNeighbors) {
                val hello = n.lastHelloAt?.let { "${(now - it) / 1000} sn önce" } ?: "–"
                Mono(
                    "${Packet.idToHex(n.nodeId)}  ${n.state}\n" +
                            "  isim: ${nameOf(n.nodeId)}   RSSI: ${n.rssi ?: "–"}   " +
                            "bağlantı: ${if (n.linkReady) "hazır" else "yok"}\n" +
                            "  gönder: ${n.sendAddress ?: "–"}\n" +
                            "  al:     ${n.receiveAddress ?: "–"}\n" +
                            "  son HELLO: $hello"
                )
            }
        }

        Section("Yol tablosu") {
            if (state.routes.isEmpty()) {
                Mono("(boş)")
            }
            for (r in state.routes) {
                Mono(
                    "${Packet.idToHex(r.destination)} -> ${Packet.idToHex(r.nextHop)}  " +
                            "${r.hopCount} atlama  (${(now - r.updateAt) / 1000} sn önce)\n" +
                            "  ${nameOf(r.destination)} -> ${nameOf(r.nextHop)}"
                )
            }
        }

        Section("Bu telefon") {
            Mono(
                "ID: ${state.myHex}\n" +
                        "Ağ: ${if (state.running) "çalışıyor" else "durdu"}\n" +
                        "Yok sayılan: " + state.appliedFilter
                    .joinToString(", ") { Packet.idToHex(it) }
                    .ifEmpty { "yok" }
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: Int, modifier: Modifier) {
    Card(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                value.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun Mono(text: String) {
    Text(
        text,
        fontFamily = FontFamily.Monospace,
        style = MaterialTheme.typography.bodySmall
    )
}
