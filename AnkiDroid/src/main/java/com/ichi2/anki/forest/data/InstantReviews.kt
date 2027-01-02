// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest.data

/**
 * What RWKV-Instant asks for now. It picks review cards by predicted recall and ignores their due dates,
 * so in these decks a past date does not mean a late card.
 *
 * @param decks the decks whose own preset uses RWKV-Instant
 * @param due the cards below their target recall, with their deck; null while RWKV is still loading
 */
class InstantReviews(
    val decks: Set<Long>,
    val due: Map<Long, Long>?,
) {
    fun count(
        excluded: Set<Long>,
        skip: Set<Long>,
    ): Int = due.orEmpty().count { (card, deck) -> deck in decks && deck !in excluded && card !in skip }
}
