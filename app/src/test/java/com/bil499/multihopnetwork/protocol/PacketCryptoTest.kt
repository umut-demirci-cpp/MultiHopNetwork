package com.bil499.multihopnetwork.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/*
 * DATA mesajlarının şifrelenmesi (AES-GCM) için unit testler.
 */
class PacketCryptoTest {

    private val idA = 0x0A0A0A0A
    private val idB = 0x0B0B0B0B

    // ---------------------------------------------------------------
    // 1) Şifrele -> çöz aynı metni vermeli
    // ---------------------------------------------------------------

    @Test
    fun messageText_returnsOriginalText() {
        val packet = Packet.data(idA, idB, "Merhaba ağ! ğüşıöç")
        assertEquals("Merhaba ağ! ğüşıöç", packet.messageText())
    }

    @Test
    fun emptyText_works() {
        val packet = Packet.data(idA, idB, "")
        assertEquals(PacketCrypto.OVERHEAD, packet.payload.size)
        assertEquals("", packet.messageText())
    }

    @Test
    fun messageText_worksAfterSerializeRoundTrip() {
        val packet = Packet.data(idA, idB, "Merhaba")
        val decoded = PacketCodec.deserialize(PacketCodec.serialize(packet))!!
        assertEquals("Merhaba", decoded.messageText())
    }

    @Test
    fun messageText_worksAfterForwardingSeveralTimes() {
        // Relay'ler ttl ve hopCount'u değiştirir; şifre yine çözülebilmeli.
        val packet = Packet.data(idA, idB, "Merhaba").forwarded().forwarded().forwarded()
        assertEquals("Merhaba", packet.messageText())
    }

    @Test
    fun crypto_encryptDecrypt_directly() {
        val aad = byteArrayOf(1, 2, 3)
        val sealed = PacketCrypto.encrypt("gizli".toByteArray(), aad)
        assertEquals("gizli", PacketCrypto.decrypt(sealed, aad)!!.toString(Charsets.UTF_8))
    }

    // ---------------------------------------------------------------
    // 2) Gerçekten şifreli mi?
    // ---------------------------------------------------------------

    @Test
    fun payload_doesNotContainPlainText() {
        val text = "bu bir gizli mesajdir"
        val packet = Packet.data(idA, idB, text)
        assertFalse(packet.payloadAsText().contains(text))
        assertEquals(text.toByteArray().size + PacketCrypto.OVERHEAD, packet.payload.size)
    }

    @Test
    fun sameTextTwice_producesDifferentPayloads() {
        // Her mesajda yeni nonce kullanıldığı için şifreli halleri farklı olmalı.
        val p1 = Packet.data(idA, idB, "Merhaba")
        val p2 = Packet.data(idA, idB, "Merhaba")
        assertFalse(p1.payload.contentEquals(p2.payload))
    }

    // ---------------------------------------------------------------
    // 3) Değiştirilmiş veri reddedilmeli (bütünlük)
    // ---------------------------------------------------------------

    @Test
    fun tamperedCiphertext_returnsNull() {
        val packet = Packet.data(idA, idB, "Merhaba")
        val bad = packet.payload.copyOf()
        bad[PacketCrypto.NONCE_SIZE] = (bad[PacketCrypto.NONCE_SIZE] + 1).toByte()
        assertNull(packet.copy(payload = bad).messageText())
    }

    @Test
    fun tamperedNonce_returnsNull() {
        val packet = Packet.data(idA, idB, "Merhaba")
        val bad = packet.payload.copyOf()
        bad[0] = (bad[0] + 1).toByte()
        assertNull(packet.copy(payload = bad).messageText())
    }

    @Test
    fun tamperedTag_returnsNull() {
        val packet = Packet.data(idA, idB, "Merhaba")
        val bad = packet.payload.copyOf()
        bad[bad.size - 1] = (bad[bad.size - 1] + 1).toByte()
        assertNull(packet.copy(payload = bad).messageText())
    }

    @Test
    fun changedSource_returnsNull() {
        // Sahte gönderen: mesajı başkasından gelmiş gibi göstermek.
        val packet = Packet.data(idA, idB, "Merhaba")
        assertNull(packet.copy(source = 0x0C0C0C0C).messageText())
    }

    @Test
    fun changedDestination_returnsNull() {
        val packet = Packet.data(idA, idB, "Merhaba")
        assertNull(packet.copy(destination = 0x0C0C0C0C).messageText())
    }

    @Test
    fun changedPacketId_returnsNull() {
        val packet = Packet.data(idA, idB, "Merhaba")
        assertNull(packet.copy(packetId = packet.packetId + 1).messageText())
    }

    @Test
    fun wrongKey_returnsNull() {
        val otherKey = PacketCrypto.keyFromPassphrase("baska-bir-ag")
        val packet = Packet.data(idA, idB, "Merhaba", key = otherKey)
        assertNull(packet.messageText())
        assertEquals("Merhaba", packet.messageText(otherKey))
    }

    @Test
    fun tooShortPayload_returnsNull() {
        val packet = Packet(PacketType.DATA, 1, idA, idB, payload = ByteArray(10))
        assertNull(packet.messageText())
    }

    @Test
    fun plainUnencryptedData_returnsNull() {
        // Şifrelenmemiş eski tarz DATA paketi kabul edilmemeli.
        val packet = Packet(PacketType.DATA, 1, idA, idB, payload = "x".repeat(40).toByteArray())
        assertNull(packet.messageText())
    }

    @Test
    fun messageText_onHelloAndAck_returnsNull() {
        assertNull(Packet.hello(idA).messageText())
        assertNull(Packet.ack(idB, idA, 123).messageText())
    }

    // ---------------------------------------------------------------
    // 4) Boyut sınırları
    // ---------------------------------------------------------------

    @Test
    fun maxTextSize_is196() {
        assertEquals(196, Packet.MAX_TEXT_SIZE)
    }

    @Test
    fun maxText_fitsIn244Bytes() {
        val packet = Packet.data(idA, idB, "x".repeat(Packet.MAX_TEXT_SIZE))
        assertEquals(Packet.MAX_PACKET_SIZE, PacketCodec.serialize(packet).size)
        assertEquals("x".repeat(Packet.MAX_TEXT_SIZE), packet.messageText())
    }

    @Test
    fun textOneByteTooLong_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            Packet.data(idA, idB, "x".repeat(Packet.MAX_TEXT_SIZE + 1))
        }
    }
}