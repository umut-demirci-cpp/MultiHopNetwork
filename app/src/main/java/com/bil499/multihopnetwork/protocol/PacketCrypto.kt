package com.bil499.multihopnetwork.protocol

import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * DATA paketlerinin içeriğini (payload) şifreler ve çözer.
 *
 * Yöntem: AES-256-GCM
 * - Gizlilik: Aradaki relay cihazlar mesajı okuyamaz.
 * - Bütünlük: Mesaj veya header'ın değişmeyen alanları yolda
 *   değiştirilirse çözme başarısız olur (null döner).
 *
 * Anahtar: Tüm cihazların bildiği ortak ağ anahtarı.
 * Uygulamamızı kullanmayan biri BLE trafiğini dinlese bile
 * mesajları okuyamaz.
 *
 * Şifreli payload'ın yapısı:
 *
 * | Kısım         | Boyut       | Anlamı                                    |
 * |---------------|-------------|-------------------------------------------|
 * | nonce         | 12 byte     | Her mesaja özel rastgele sayı             |
 * | şifreli metin | metin kadar | Kilitli mesaj                             |
 * | tag           | 16 byte     | "Bu mesaj değiştirilmedi" kanıtı          |
 *
 * Toplam ek yük: 28 byte. Bu yüzden en uzun metin 224 - 28 = 196 byte.
 *
 * GÜVENLİK NOTU (rapor için):
 * Ağ anahtarı uygulamanın kodunda bulunduğundan, uygulamaya sahip
 * herkes mesajları çözebilir. Bu, demo seviyesinde bir korumadır.
 * Cihaz başına ayrı anahtar (ör. Diffie-Hellman anahtar takası)
 * bu sürümün kapsamı dışındadır.
 */
object PacketCrypto {

    // Nonce (IV) boyutu. GCM için önerilen değer 12 byte'tır.
    const val NONCE_SIZE = 12

    // Doğrulama etiketinin (tag) boyutu: 128 bit = 16 byte.
    const val TAG_SIZE = 16

    // Şifrelemenin payload'a eklediği toplam byte sayısı.
    const val OVERHEAD = NONCE_SIZE + TAG_SIZE

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_SIZE_BITS = TAG_SIZE * 8

    // Ağ anahtarının üretildiği parola.
    // Değiştirilirse eski sürümdeki cihazlarla haberleşme kesilir.
    private const val NETWORK_PASSPHRASE = "NetworkHoppidik-BIL499-v1"

    /*
     * Ortak ağ anahtarı (256 bit).
     * Parolanın SHA-256 özetinden üretilir.
     */
    val NETWORK_KEY: SecretKey = keyFromPassphrase(NETWORK_PASSPHRASE)

    // Rastgele nonce üretmek için güvenli rastgele sayı üreteci.
    private val secureRandom = SecureRandom()

    /*
     * Bir paroladan 256 bitlik AES anahtarı üretir.
     */
    fun keyFromPassphrase(passphrase: String): SecretKey {
        val hash = MessageDigest
            .getInstance("SHA-256")
            .digest(passphrase.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(hash, "AES")
    }

    /*
     * Veriyi şifreler.
     *
     * plaintext:      şifrelenecek veri (örneğin UTF-8 metin)
     * associatedData: şifrelenmeyen ama "mühürlenen" veri
     *                 (header'ın değişmeyen alanları)
     * key:            kullanılacak anahtar (varsayılan: ağ anahtarı)
     *
     * Dönen değer: nonce + şifreli metin + tag
     */
    fun encrypt(
        plaintext: ByteArray,
        associatedData: ByteArray,
        key: SecretKey = NETWORK_KEY
    ): ByteArray {

        // Her şifrelemede yeni bir rastgele nonce.
        val nonce = ByteArray(NONCE_SIZE)
        secureRandom.nextBytes(nonce)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_SIZE_BITS, nonce))
        cipher.updateAAD(associatedData)

        // Java, şifreli metnin sonuna tag'i kendisi ekler.
        val ciphertextAndTag = cipher.doFinal(plaintext)

        return nonce + ciphertextAndTag
    }

    /*
     * Şifreli veriyi çözer.
     *
     * Veri yolda değiştirildiyse, mühürlenen alanlar tutmuyorsa
     * veya anahtar yanlışsa null döner. Uygulama çökmez.
     */
    fun decrypt(
        sealed: ByteArray,
        associatedData: ByteArray,
        key: SecretKey = NETWORK_KEY
    ): ByteArray? {

        // Nonce ve tag'i bile taşımayacak kadar kısa veri geçersizdir.
        if (sealed.size < OVERHEAD) return null

        val nonce = sealed.copyOfRange(0, NONCE_SIZE)
        val ciphertextAndTag = sealed.copyOfRange(NONCE_SIZE, sealed.size)

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_SIZE_BITS, nonce))
            cipher.updateAAD(associatedData)
            cipher.doFinal(ciphertextAndTag)
        } catch (e: GeneralSecurityException) {
            // AEADBadTagException dahil: değiştirilmiş veri veya yanlış anahtar.
            null
        }
    }
}