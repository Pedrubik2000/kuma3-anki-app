// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import androidx.test.ext.junit.runners.AndroidJUnit4
import anki.deck_config.UpdateDeckConfigsRequest
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.forest.data.ForestCache
import com.ichi2.anki.forest.data.InstantReviews
import com.ichi2.anki.kuma3.RwkvWait
import com.ichi2.anki.libanki.DeckId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstantReviewsTest : RobolectricTest() {
    private fun card(
        id: Long,
        deck: DeckId,
        due: Int,
        queue: Int = 2,
        type: Int = 2,
        home: DeckId = 0,
    ) = col.db.execute(
        "insert into cards (id, nid, did, ord, mod, usn, type, queue, due, ivl, factor, reps, lapses, left, odue, odid, flags, data) " +
            "values (?, 1, ?, 0, 0, 0, ?, ?, ?, 10, 2500, 1, 0, 0, ?, ?, 0, '{}')",
        id,
        deck,
        type,
        queue,
        if (home == 0L) due else 0,
        if (home == 0L) 0 else due,
        home,
    )

    private fun backlog(
        key: String,
        instant: InstantReviews?,
    ): String {
        ForestCache.clear()
        // the default nature, peaceful, never shows tumbleweeds
        val config = ForestConfig(nature = "merciless")
        val json = ForestPayload.json(col, config, ForestTestSupport::locale, instant = instant)
        return Json
            .parseToJsonElement(json)
            .jsonObject["backlog"]!!
            .jsonObject[key]!!
            .jsonPrimitive.content
    }

    private fun overdue(instant: InstantReviews?): Int = backlog("overdue", instant).toInt()

    private fun tumbleweeds(instant: InstantReviews?): Boolean = backlog("hell", instant).toDouble() > 0

    @Test
    fun instantDecksCountTheCardsBelowTheirTargetAndTheOthersKeepTheirDates() {
        val today = col.sched.today
        val instantDeck = col.decks.id("instant")
        val datedDeck = col.decks.id("dated")
        for (id in 1L..5L) card(id, instantDeck, today - 3)
        card(6, instantDeck, today + 40)
        card(7, instantDeck, today - 1, queue = 3, type = 3)
        card(8, datedDeck, today - 2)
        card(9, datedDeck, today + 2)
        card(10, datedDeck, today - 2, home = instantDeck)
        card(11, datedDeck, today - 2, queue = 4, home = instantDeck)

        assertEquals("by date", 9, overdue(null))
        // a late date no longer counts (1 to 5), a low recall does even before its date (6);
        // learning (7) and the other deck (8) keep their dates; cards in a filtered deck (10, 11) follow
        // their home deck and count once
        val due = mapOf(6L to instantDeck, 8L to datedDeck, 10L to instantDeck)
        assertEquals(4, overdue(InstantReviews(setOf(instantDeck), due)))
        assertEquals("nothing to review", 2, overdue(InstantReviews(setOf(instantDeck), emptyMap())))
    }

    @Test
    fun noTumbleweedsFromTheDatesWhileRwkvIsLoading() {
        val deck = col.decks.id("instant")
        for (id in 1L..100L) card(id, deck, col.sched.today - 3)

        assertTrue("by date", tumbleweeds(null))
        assertFalse("loading", tumbleweeds(InstantReviews(setOf(deck), null)))
        assertFalse("few to review", tumbleweeds(InstantReviews(setOf(deck), (1L..5L).associateWith { deck })))
        assertTrue("many to review", tumbleweeds(InstantReviews(setOf(deck), (1L..100L).associateWith { deck })))
    }

    @Test
    fun leftOutDecksAndCardsAreNotCounted() {
        val reviews = InstantReviews(setOf(1, 2), mapOf(10L to 1L, 11L to 1L, 12L to 2L, 13L to 3L))
        assertEquals(3, reviews.count(emptySet(), emptySet()))
        assertEquals(1, reviews.count(setOf(2), setOf(11)))
    }

    @Test
    fun onlyADecksOwnPresetMakesItAnInstantDeck() {
        val parent = col.decks.id("parent")
        val child = col.decks.id("parent::child")
        assertEquals(emptySet<DeckId>(), RwkvWait.ownInstantDecks(col))

        val preset =
            col.decks
                .getDeckConfigsForUpdate(child)
                .defaults
                .toBuilder()
                .setId(0)
                .setName("instant")
        // without RWKV-Curve (rwkvReviewEnabled), which RWKV-Instant does not need
        preset.setConfig(preset.config.toBuilder().setRwkvReviewInstantOrderEnabled(true))
        col.decks.updateDeckConfigs(
            UpdateDeckConfigsRequest
                .newBuilder()
                .setTargetDeckId(child)
                .addConfigs(preset)
                .build(),
        )
        assertEquals(setOf(child), RwkvWait.ownInstantDecks(col))
    }
}
