package com.bil499.multihopnetwork.ble

/*
 * BLE bağlantısının hangi aşamada olduğunu
 * belirtmek için kullanılan durumlar.
 */
enum class BleConnectionState {

    // Henüz bağlantı yok.
    DISCONNECTED,

    // Bağlantı isteği sırada bekliyor.
    QUEUED,

    // Bağlantı kurulmaya çalışılıyor.
    CONNECTING,

    // GATT bağlantısı kuruldu, servis keşfi bekleniyor.
    CONNECTED,

    // Servis ve characteristic bulundu, veri aktarımına hazır.
    READY
}
