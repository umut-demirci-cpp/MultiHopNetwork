package com.bil499.multihopnetwork.node

import com.bil499.multihopnetwork.protocol.Packet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NodeIdentityTest {

    /*
     * Android gerektirmeyen bellek içi depo.
     * Kaç kez yazıldığını da sayar.
     */
    private class FakeStore(
        var storedId: Int? = null,
        private val writeSucceeds: Boolean = true
    ) : NodeIdentity.Store {

        var writeCount = 0

        override fun read(): Int? = storedId

        override fun write(nodeId: Int): Boolean {
            writeCount++
            if (writeSucceeds) {
                storedId = nodeId
            }
            return writeSucceeds
        }
    }

    /*
     * Verilen sayıları sırayla döndüren sahte Random.
     */
    private class SequenceRandom(
        private vararg val values: Int
    ) : Random() {

        private var index = 0

        override fun nextInt(): Int = values[index++]

        override fun nextBits(bitCount: Int): Int = nextInt()
    }

    @Test
    fun isValid_rejectsUnsetAndBroadcast() {
        assertFalse(NodeIdentity.isValid(NodeIdentity.UNSET_ID))
        assertFalse(NodeIdentity.isValid(Packet.BROADCAST_ID))
    }

    @Test
    fun isValid_acceptsOrdinaryIds() {
        assertTrue(NodeIdentity.isValid(1))
        assertTrue(NodeIdentity.isValid(0x7F3A91C2))
        assertTrue(NodeIdentity.isValid(Int.MIN_VALUE))
        assertTrue(NodeIdentity.isValid(Int.MAX_VALUE))
    }

    @Test
    fun generate_skipsInvalidValues() {
        val random = SequenceRandom(0, -1, 0, 42)

        assertEquals(42, NodeIdentity.generate(random))
    }

    @Test
    fun generate_alwaysReturnsValidId() {
        val random = Random(seed = 499)

        repeat(10_000) {
            assertTrue(NodeIdentity.isValid(NodeIdentity.generate(random)))
        }
    }

    @Test
    fun loadOrCreate_createsAndSavesIdWhenStoreIsEmpty() {
        val store = FakeStore()

        val identity = NodeIdentity.loadOrCreate(store, SequenceRandom(1234))

        assertEquals(1234, identity.nodeId)
        assertEquals(1234, store.storedId)
        assertEquals(1, store.writeCount)
    }

    @Test
    fun loadOrCreate_reusesStoredIdWithoutWriting() {
        val store = FakeStore(storedId = 0x7F3A91C2)

        val identity = NodeIdentity.loadOrCreate(store, SequenceRandom(1234))

        assertEquals(0x7F3A91C2, identity.nodeId)
        assertEquals(0, store.writeCount)
    }

    @Test
    fun loadOrCreate_sameStoreGivesSameIdAcrossRestarts() {
        val store = FakeStore()

        val first = NodeIdentity.loadOrCreate(store, Random(seed = 1))
        val second = NodeIdentity.loadOrCreate(store, Random(seed = 2))

        assertEquals(first.nodeId, second.nodeId)
        assertEquals(1, store.writeCount)
    }

    @Test
    fun loadOrCreate_replacesStoredUnsetId() {
        val store = FakeStore(storedId = NodeIdentity.UNSET_ID)

        val identity = NodeIdentity.loadOrCreate(store, SequenceRandom(77))

        assertEquals(77, identity.nodeId)
        assertEquals(77, store.storedId)
    }

    @Test
    fun loadOrCreate_replacesStoredBroadcastId() {
        val store = FakeStore(storedId = Packet.BROADCAST_ID)

        val identity = NodeIdentity.loadOrCreate(store, SequenceRandom(77))

        assertEquals(77, identity.nodeId)
        assertEquals(77, store.storedId)
    }

    @Test
    fun loadOrCreate_returnsValidIdEvenIfSaveFails() {
        val store = FakeStore(writeSucceeds = false)

        val identity = NodeIdentity.loadOrCreate(store, SequenceRandom(55))

        assertEquals(55, identity.nodeId)
        assertNull(store.storedId)
    }

    @Test
    fun nodeIdHex_isEightUppercaseHexDigits() {
        val identity = NodeIdentity.loadOrCreate(FakeStore(storedId = 0x0000ABCD))

        assertEquals("0000ABCD", identity.nodeIdHex)
        assertEquals("NodeIdentity(0000ABCD)", identity.toString())
    }

    @Test
    fun nodeIdHex_handlesNegativeIds() {
        val identity = NodeIdentity.loadOrCreate(FakeStore(storedId = Int.MIN_VALUE))

        assertEquals("80000000", identity.nodeIdHex)
    }
}
