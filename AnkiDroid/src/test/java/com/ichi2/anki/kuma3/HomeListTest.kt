// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeListTest {
    private val decks = listOf("a" to 3, "b" to 0, "c" to 1, "d" to 0)

    private fun visible(
        open: Boolean = false,
        searching: Boolean = false,
        list: List<Pair<String, Int>> = decks,
    ) = visible(list, open, searching) { it.second }

    @Test
    fun foldsDecksWithNothingDue() {
        assertEquals(listOf(decks[0], decks[2]) to 2, visible())
    }

    @Test
    fun openShowsEverythingButStillCountsTheDoneOnes() {
        assertEquals(decks to 2, visible(open = true))
    }

    @Test
    fun searchingNeverFolds() {
        assertEquals(decks to 0, visible(searching = true))
    }

    @Test
    fun nothingDueOrNothingDoneShowsAll() {
        val none = decks.map { it.first to 0 }
        assertEquals(none to 0, visible(list = none))
        val all = decks.map { it.first to 1 }
        assertEquals(all to 0, visible(list = all))
    }
}
