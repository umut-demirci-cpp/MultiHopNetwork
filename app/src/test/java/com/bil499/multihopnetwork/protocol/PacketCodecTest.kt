package com.bil499.multihopnetwork.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/*
 * Packet ve PacketCodec için unit testler.
 *
 * Bu testler telefon gerektirmez; bilgisayarda saniyeler içinde çalışır.
 */
class PacketCodecTest {

    // Testlerde kullanılan örnek cihaz kimlikleri.
    private val idA = 0x0A0A0A0A
    private val idB = 0x0B0B0B0B

    // Testlerde tekrar tekrar kullanılan geçerli bir DATA paketinin byte'ları.
    private fun validDataBytes(): ByteArray =
        PacketCodec.serialize(Packet.data(idA, idB, "Merhaba"))

    // ---------------------------------------------------------------
    // 1) serialize -> deserialize aynı paketi vermeli (her tür için)
    // ---------------------------------------------------------------

    @Test
    fun data_roundTrip_returnsSamePacket() {
        val original = Packet.data(idA, idB, "Merhaba ağ! ğüşıöç")
        val decoded = PacketCodec.deserialize(PacketCodec.serialize(original))
        assertEquals(original, decoded)
        assertEquals("Merhaba ağ! ğüşıöç", decoded!!.messageText())
    }

    @Test
    fun hello_roundTrip_returnsSamePacket() {
        val original = Packet.hello(idA)
        val decoded = PacketCodec.deserialize(PacketCodec.serialize(original))
        assertEquals(original, decoded)
    }

    @Test
    fun ack_roundTrip_returnsSamePacket() {
        val original = Packet.ack(idB, idA, ackedPacketId = 12345)
        val decoded = PacketCodec.deserialize(PacketCodec.serialize(original))
        assertEquals(original, decoded)
        assertEquals(12345, decoded!!.ackedPacketId())
    }

    @Test
    fun emptyData_roundTrip_returnsSamePacket() {
        val original = Packet.data(idA, idB, "")
        val decoded = PacketCodec.deserialize(PacketCodec.serialize(original))
        assertEquals(original, decoded)
    }

    @Test
    fun maxSizeData_is244Bytes_andRoundTrips() {
        // Şifreleme 28 byte eklediği için en uzun metin MAX_TEXT_SIZE (196) byte'tır.
        val text = "x".repeat(Packet.MAX_TEXT_SIZE)
        val original = Packet.data(idA, idB, text)
        val bytes = PacketCodec.serialize(original)
        assertEquals(Packet.MAX_PACKET_SIZE, bytes.size)
        assertEquals(original, PacketCodec.deserialize(bytes))
    }

    // ---------------------------------------------------------------
    // 2) Paket boyutları dokümandaki tabloyla uyumlu olmalı
    // ---------------------------------------------------------------

    @Test
    fun hello_hasCorrectFields_andIs20Bytes() {
        val hello = Packet.hello(idA)
        assertEquals(PacketType.HELLO, hello.type)
        assertEquals(idA, hello.source)
        assertEquals(Packet.BROADCAST_ID, hello.destination)
        assertEquals(1, hello.ttl)
        assertEquals(0, hello.payload.size)
        assertEquals(20, PacketCodec.serialize(hello).size)
    }

    @Test
    fun data_hasDefaultTtl5() {
        val data = Packet.data(idA, idB, "Merhaba")
        assertEquals(PacketType.DATA, data.type)
        assertEquals(5, data.ttl)
        assertEquals(0, data.hopCount)
    }

    @Test
    fun ack_hasCorrectFields_andIs24Bytes() {
        val ack = Packet.ack(idB, idA, ackedPacketId = 777)
        assertEquals(PacketType.ACK, ack.type)
        assertEquals(idB, ack.source)
        assertEquals(idA, ack.destination)
        assertEquals(5, ack.ttl)
        assertEquals(4, ack.payload.size)
        assertEquals(24, PacketCodec.serialize(ack).size)
    }

    @Test
    fun ack_payloadIsBigEndianPacketId() {
        val ack = Packet.ack(idB, idA, ackedPacketId = 0x01020304)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), ack.payload)
    }

    @Test
    fun ack_hasItsOwnNewPacketId() {
        val data = Packet.data(idA, idB, "Merhaba")
        val ack = Packet.ack(idB, idA, data.packetId)
        // ACK'nin kendi ID'si, onayladığı DATA'nın ID'sinden farklı olmalı.
        assertNotEquals(data.packetId, ack.packetId)
        assertEquals(data.packetId, ack.ackedPacketId())
    }

    // ---------------------------------------------------------------
    // 3) Bozuk veya yabancı veri null vermeli
    // ---------------------------------------------------------------

    @Test
    fun emptyBytes_returnsNull() {
        assertNull(PacketCodec.deserialize(ByteArray(0)))
    }

    @Test
    fun tooShortBytes_returnsNull() {
        assertNull(PacketCodec.deserialize(ByteArray(Packet.HEADER_SIZE - 1)))
    }

    @Test
    fun tooLargeBytes_returnsNull() {
        assertNull(PacketCodec.deserialize(ByteArray(Packet.MAX_PACKET_SIZE + 1)))
    }

    @Test
    fun plainHelloText_returnsNull() {
        assertNull(PacketCodec.deserialize("Hello".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun wrongVersion_returnsNull() {
        val bytes = validDataBytes()
        bytes[0] = 9
        assertNull(PacketCodec.deserialize(bytes))
    }

    @Test
    fun unknownType_returnsNull() {
        val bytes = validDataBytes()
        bytes[1] = 99
        assertNull(PacketCodec.deserialize(bytes))
    }

    @Test
    fun missingPayloadByte_returnsNull() {
        val bytes = validDataBytes()
        assertNull(PacketCodec.deserialize(bytes.copyOf(bytes.size - 1)))
    }

    @Test
    fun extraPayloadByte_returnsNull() {
        val bytes = validDataBytes()
        assertNull(PacketCodec.deserialize(bytes.copyOf(bytes.size + 1)))
    }

    @Test
    fun invalidFragmentIndex_returnsNull() {
        val bytes = validDataBytes()
        bytes[16] = 1 // fragmentIndex
        assertNull(PacketCodec.deserialize(bytes))
    }

    @Test
    fun invalidFragmentCount_returnsNull() {
        val bytes = validDataBytes()
        bytes[17] = 2 // fragmentCount
        assertNull(PacketCodec.deserialize(bytes))
    }

    // ---------------------------------------------------------------
    // 4) Packet kuralları
    // ---------------------------------------------------------------

    @Test
    fun data_textLongerThanMaxTextSize_throws() {
        val tooLong = "x".repeat(Packet.MAX_TEXT_SIZE + 1)
        assertThrows(IllegalArgumentException::class.java) {
            Packet.data(idA, idB, tooLong)
        }
    }

    @Test
    fun data_turkishTextCountsUtf8Bytes() {
        // "ğ" UTF-8'de 2 byte'tır: 98 tane "ğ" = 196 byte (sığar), 99 tane = 198 byte (sığmaz).
        Packet.data(idA, idB, "ğ".repeat(98))
        assertThrows(IllegalArgumentException::class.java) {
            Packet.data(idA, idB, "ğ".repeat(99))
        }
    }

    // ---------------------------------------------------------------
    // 5) key, forwarded(), ackedPacketId()
    // ---------------------------------------------------------------

    @Test
    fun key_isSourceAndPacketId() {
        val data = Packet.data(idA, idB, "Merhaba")
        assertEquals(PacketKey(idA, data.packetId), data.key)
    }

    @Test
    fun key_isSameAfterForwarding() {
        // Aynı paketin aktarılmış kopyası aynı anahtara sahip olmalı,
        // yoksa tekrar engelleme çalışmaz.
        val data = Packet.data(idA, idB, "Merhaba")
        assertEquals(data.key, data.forwarded().key)
    }

    @Test
    fun forwarded_decrementsTtl_andIncrementsHopCount() {
        val data = Packet.data(idA, idB, "Merhaba")
        val fwd = data.forwarded()
        assertEquals(data.ttl - 1, fwd.ttl)
        assertEquals(data.hopCount + 1, fwd.hopCount)
        // Diğer her şey aynı kalmalı.
        assertEquals(data.type, fwd.type)
        assertEquals(data.packetId, fwd.packetId)
        assertEquals(data.source, fwd.source)
        assertEquals(data.destination, fwd.destination)
        assertArrayEquals(data.payload, fwd.payload)
    }

    @Test
    fun forwarded_twice_worksCumulatively() {
        val fwd = Packet.data(idA, idB, "Merhaba").forwarded().forwarded()
        assertEquals(3, fwd.ttl)
        assertEquals(2, fwd.hopCount)
    }

    @Test
    fun forwarded_withTtlZero_throws() {
        val dead = Packet(PacketType.DATA, 1, idA, idB, ttl = 0)
        assertThrows(IllegalStateException::class.java) {
            dead.forwarded()
        }
    }

    @Test
    fun forwarded_survivesSerializeRoundTrip() {
        val fwd = Packet.data(idA, idB, "Merhaba").forwarded()
        assertEquals(fwd, PacketCodec.deserialize(PacketCodec.serialize(fwd)))
    }

    @Test
    fun ackedPacketId_onData_returnsNull() {
        assertNull(Packet.data(idA, idB, "1234").ackedPacketId())
    }

    @Test
    fun ackedPacketId_onHello_returnsNull() {
        assertNull(Packet.hello(idA).ackedPacketId())
    }

    @Test
    fun ackedPacketId_withWrongPayloadSize_returnsNull() {
        val badAck = Packet(PacketType.ACK, 1, idB, idA, payload = byteArrayOf(1, 2, 3))
        assertNull(badAck.ackedPacketId())
    }

    @Test
    fun ackedPacketId_worksForNegativeIds() {
        val ack = Packet.ack(idB, idA, ackedPacketId = -42)
        assertEquals(-42, ack.ackedPacketId())
    }

    @Test
    fun idToHex_formatsAs8UppercaseHexDigits() {
        assertEquals("0A0B0C0D", Packet.idToHex(0x0A0B0C0D))
        assertEquals("FFFFFFFF", Packet.idToHex(Packet.BROADCAST_ID))
    }
}