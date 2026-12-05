package com.bil499.multihopnetwork.ui

import com.bil499.multihopnetwork.protocol.Packet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InputRulesTest {

    private val myId = 0x0A0A0A0A

    @Test
    fun parseNodeId_acceptsEightHexDigits_inAnyCase() {
        assertEquals(0x0B0B0B0B, InputRules.parseNodeId("0B0B0B0B", myId))
        assertEquals(0x7F3A91C2, InputRules.parseNodeId("7f3a91c2", myId))
        assertEquals(0x0C0C0C0C, InputRules.parseNodeId("  0C0C0C0C ", myId))
    }

    @Test
    fun parseNodeId_handlesIdsAboveSignedRange() {
        // 0x80000000 ve üstü Int'te negatiftir.
        assertEquals(Int.MIN_VALUE, InputRules.parseNodeId("80000000", myId))
        assertEquals(-2, InputRules.parseNodeId("FFFFFFFE", myId))
    }

    @Test
    fun parseNodeId_rejectsWrongFormat() {
        assertNull(InputRules.parseNodeId("", myId))
        assertNull(InputRules.parseNodeId("0B0B0B0", myId))
        assertNull(InputRules.parseNodeId("0B0B0B0B0", myId))
        assertNull(InputRules.parseNodeId("0B0B0G0B", myId))
        assertNull(InputRules.parseNodeId("0x0B0B0B", myId))
    }

    @Test
    fun parseNodeId_rejectsReservedAndOwnIds() {
        assertNull(InputRules.parseNodeId("00000000", myId))
        assertNull(InputRules.parseNodeId("FFFFFFFF", myId))
        assertNull(InputRules.parseNodeId("0A0A0A0A", myId))
    }

    @Test
    fun parseNodeIdList_acceptsCommonSeparators() {
        assertEquals(
            setOf(0x0B0B0B0B, 0x0C0C0C0C, 0x0D0D0D0D),
            InputRules.parseNodeIdList("0B0B0B0B, 0C0C0C0C;0D0D0D0D", myId)
        )
        assertEquals(
            setOf(0x0B0B0B0B, 0x0C0C0C0C),
            InputRules.parseNodeIdList(" 0b0b0b0b \n 0c0c0c0c ", myId)
        )
    }

    @Test
    fun parseNodeIdList_emptyTextMeansNoFilter() {
        assertEquals(emptySet<Int>(), InputRules.parseNodeIdList("", myId))
        assertEquals(emptySet<Int>(), InputRules.parseNodeIdList("   ", myId))
    }

    @Test
    fun parseNodeIdList_rejectsWholeListIfOneIdIsInvalid() {
        assertNull(InputRules.parseNodeIdList("0B0B0B0B, XYZ", myId))
        assertNull(InputRules.parseNodeIdList("0B0B0B0B, 0A0A0A0A", myId))
    }

    @Test
    fun messageByteCount_countsTurkishLettersAsTwoBytes() {
        assertEquals(5, InputRules.messageByteCount("Selam"))
        assertEquals(10, InputRules.messageByteCount("şğüöç"))
    }

    @Test
    fun isMessageValid_enforcesEncryptedSizeLimit() {
        assertFalse(InputRules.isMessageValid(""))
        assertFalse(InputRules.isMessageValid("   "))
        assertTrue(InputRules.isMessageValid("Merhaba"))
        assertTrue(InputRules.isMessageValid("a".repeat(Packet.MAX_TEXT_SIZE)))
        assertFalse(InputRules.isMessageValid("a".repeat(Packet.MAX_TEXT_SIZE + 1)))

        // 98 "ş" = 196 byte sığar, 99 "ş" = 198 byte sığmaz.
        assertTrue(InputRules.isMessageValid("ş".repeat(98)))
        assertFalse(InputRules.isMessageValid("ş".repeat(99)))
    }
}
