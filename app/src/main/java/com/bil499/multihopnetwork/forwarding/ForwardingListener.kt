package com.bil499.multihopnetwork.forwarding

/*
 * Forwarding olaylarını dinlemek için kullanılır (MeshNode uygular).
 *
 * Bütün fonksiyonlar ağ iş parçacığında çağrılır.
 * Dinleyici yalnız ilgilendiği fonksiyonu yazar.
 */
interface ForwardingListener {

    // Hedefi bu cihaz olan bir DATA paketi ulaştı.
    fun onMessageReceived(source: Int, text: String, hopCount: Int) {}

    // Gönderdiğimiz bir mesajın teslimat durumu değişti.
    fun onDeliveryStatusChanged(packetId: Int, status: DeliveryStatus) {}
}