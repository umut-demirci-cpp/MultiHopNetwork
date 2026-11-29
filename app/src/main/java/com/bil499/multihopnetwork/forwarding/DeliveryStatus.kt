package com.bil499.multihopnetwork.forwarding

/*
 * Giden bir DATA mesajının teslimat durumu.
 *
 * SENDING:   Mesaj ağa verildi, hedeften ACK bekleniyor.
 * DELIVERED: Hedeften ACK ulaştı, teslimat doğrulandı.
 * FAILED:    15 saniye içinde ACK gelmedi.
 */
enum class DeliveryStatus {
    SENDING,
    DELIVERED,
    FAILED
}

/*
 * Gönderilen bir mesajın ekranda gösterilecek değişmez kopyası.
 *
 * ForwardingManager kendi tablosunu dışarı vermez;
 * MeshSnapshot aracılığıyla ekrana bu kopyalar aktarılır.
 */
data class OutgoingMessage(
    val packetId: Int,
    val destination: Int,
    val text: String,
    val status: DeliveryStatus,
    val sentAt: Long
)