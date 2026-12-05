package com.bil499.multihopnetwork.ui.theme

import androidx.compose.ui.graphics.Color

// Uygulamanın ana renkleri (açık tema).
val Teal40 = Color(0xFF006A6A)
val TealGrey40 = Color(0xFF4A6363)
val Indigo40 = Color(0xFF4B5C92)

// Uygulamanın ana renkleri (koyu tema).
val Teal80 = Color(0xFF4CDADA)
val TealGrey80 = Color(0xFFB0CCCB)
val Indigo80 = Color(0xFFB4C4FF)

/*
 * Cihaz durumlarının renkleri. Her iki temada da okunur.
 * Demoda anlamları sabit: yeşil komşu, mavi uzak, sarı bağlanıyor,
 * gri ulaşılamıyor, kırmızı yok sayılıyor.
 */
object StatusColors {
    val Active = Color(0xFF2E9E5B)
    val Remote = Color(0xFF3B7DDD)
    val Connecting = Color(0xFFD99A00)
    val Silent = Color(0xFF8A9099)
    val Ignored = Color(0xFFD64545)
}
