package com.bil499.multihopnetwork.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AliasBookTest {

    private val b = 0x0B0B0B0B
    private val c = 0x0C0C0C0C

    @Test
    fun label_showsHexOnly_whenNoAlias() {
        assertEquals("0B0B0B0B", AliasBook().label(b))
    }

    @Test
    fun label_showsAliasAndHex() {
        val book = AliasBook()
        book.set(b, "Bilge")
        assertEquals("Bilge (0B0B0B0B)", book.label(b))
    }

    @Test
    fun label_worksForIdsAboveSignedRange() {
        val book = AliasBook()
        book.set(Int.MIN_VALUE, "Umut")
        assertEquals("Umut (80000000)", book.label(Int.MIN_VALUE))
    }

    @Test
    fun set_normalizesSpacesAndLength() {
        val book = AliasBook()

        book.set(b, "   Bilge   telefonu  ")
        assertEquals("Bilge telefonu", book.aliasOf(b))

        book.set(c, "x".repeat(30))
        assertEquals(AliasBook.MAX_LENGTH, book.aliasOf(c)!!.length)
    }

    @Test
    fun set_withBlankText_removesAlias() {
        val book = AliasBook(initial = mapOf(b to "Bilge"))
        book.set(b, "   ")

        assertNull(book.aliasOf(b))
        assertEquals("0B0B0B0B", book.label(b))
    }

    @Test
    fun set_reportsOnlyRealChanges() {
        val changes = mutableListOf<Pair<Int, String?>>()
        val book = AliasBook { id, alias -> changes.add(id to alias) }

        book.set(b, "Bilge")
        book.set(b, " Bilge ")     // aynı isim
        book.set(c, "")            // zaten yok
        book.set(b, "")            // siliniyor

        assertEquals(listOf(b to "Bilge", b to null), changes)
    }

    @Test
    fun initialAliases_areLoadedAndCleaned() {
        val book = AliasBook(initial = mapOf(b to " Bilge ", c to "   "))

        assertEquals("Bilge", book.aliasOf(b))
        assertNull(book.aliasOf(c))
        assertEquals(setOf(b), book.namedIds())
    }

    @Test
    fun sameAliasForTwoDevices_isStillDistinguishable() {
        val book = AliasBook()
        book.set(b, "Telefon")
        book.set(c, "Telefon")

        assertTrue(book.label(b) != book.label(c))
    }
}
