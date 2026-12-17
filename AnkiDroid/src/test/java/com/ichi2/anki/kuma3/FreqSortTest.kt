// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.RobolectricTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FreqSortTest : RobolectricTest() {
    @Test
    fun readsTheFirstNumberOutsideTags() {
        assertEquals(312L, FreqSort.number("<ul style=\"x: 9\"><li>JPDB: 312</li><li>BCCWJ: 5</li></ul>"))
        assertEquals(9999999L, FreqSort.number("9999999"))
        assertNull(FreqSort.number(""))
        assertNull(FreqSort.number("<b>none</b>"))
        assertEquals(1234L, FreqSort.number("1,234 / 12"))
    }

    @Test
    fun quotesNamesForSearch() {
        assertEquals("\"deck:a\\_b\\*\"", FreqSort.quote("deck", "a_b*"))
    }

    @Test
    fun sortsPickedNewCardsByTheField() {
        val rare = addBasicNote("rare", "500")
        val empty = addBasicNote("empty", "")
        val common = addBasicNote("common", "<li>JPDB: 20</li>")
        val unknown = addBasicNote("unknown", "9999999")
        FreqSort.decks = setOf(1L)
        FreqSort.field = "back"
        assertEquals(4, FreqSort.sort(col))
        assertEquals(listOf(0, 1, 2, 3), listOf(common, rare, unknown, empty).map { it.firstCard().due })
        assertEquals(0, FreqSort.sort(col, onlyIfChanged = true))
        assertEquals(4, FreqSort.sort(col))
        assertEquals(listOf(0, 1, 2, 3), listOf(common, rare, unknown, empty).map { it.firstCard().due })
        addBasicNote("new", "1")
        assertEquals(5, FreqSort.sort(col, onlyIfChanged = true))
    }

    @Test
    fun skipsTagsAndUnpickedDecks() {
        val tagged = addBasicNote("leech", "1").apply { addTag("leech") }
        col.updateNote(tagged)
        val kept = addBasicNote("kept", "2")
        FreqSort.decks = setOf(1L)
        FreqSort.skipTags = setOf("leech")
        assertEquals(1, FreqSort.sort(col))
        assertEquals(listOf(kept.id), col.findNotes(FreqSort.search(col)!!))
        FreqSort.decks = emptySet()
        assertEquals(0, FreqSort.sort(col))
    }
}
