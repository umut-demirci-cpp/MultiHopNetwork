package com.bil499.multihopnetwork.neighbor

/*
 * Komşu tablosundaki değişiklikleri dinlemek için.
 *
 * Bütün fonksiyonlar ağ iş parçacığında çağrılır.
 * Dinleyici yalnız ilgilendiği fonksiyonu yazar.
 */
interface NeighborListener {

    // Komşu ACTIVE oldu. Artık ona paket gönderilebilir.
    fun onNeighborAdded(neighbor: Neighbor) {}

    // ACTIVE bir komşunun RSSI ortalaması 3 dBm'den fazla
    // veya adresi değişti. Komşu başına saniyede en fazla bir kez.
    fun onNeighborUpdated(neighbor: Neighbor) {}

    // Komşu ACTIVE olmaktan çıktı. Ona giden yollar geçersiz.
    fun onNeighborLost(nodeId: Int) {}
}
