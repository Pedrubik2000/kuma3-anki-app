// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: events.py

package com.ichi2.anki.forest.data

/**
 * What the way you study does to the forest besides the trees themselves: only what Nature "peaceful" brings
 * (flowers on big days, a songbird for a cured leech, the backlog's numbers). The asteroid, fire and the tall grass
 * (Wild, Merciless) are not ported.
 */
object Events {
    /** A big learning day: at least BIG_DAY_JUMP times, and BIG_DAY_MORE cards more than, the most of the BIG_DAY_WINDOW days before it. */
    const val BIG_DAY_WINDOW = 14
    const val BIG_DAY_JUMP = 1.25
    const val BIG_DAY_MORE = 2
    const val BIG_DAY_HISTORY = 7

    /** Review hell: more overdue reviews than REVIEW_HELL_TIMES your usual day's, and more than REVIEW_HELL_MIN. */
    const val REVIEW_HELL_TIMES = 2
    const val REVIEW_HELL_MIN = 30
    const val REVIEW_HELL_USUAL_DAYS = 30

    /** A cured leech's songbird sits on its tree this many days. */
    const val CURED_DAYS = 7

    /** Peaceful's days missed before an asteroid would strike (Merciless's own rule): sent to the page as is. */
    const val STRIKE_AFTER = 1

    /** Marks each tree whose day was a big jump in new cards with `big`: what it beat, the most in the two weeks before. */
    fun markBigDays(trees: List<Tree>) {
        val oldestFirst = trees.zipWithNext().all { (a, b) -> a.ago > b.ago }
        for ((i, t) in trees.withIndex()) {
            t.big = null
            if (i < BIG_DAY_HISTORY) continue
            // the days before a tree are the few just before it in the list: found walking back from it
            val window =
                if (oldestFirst) {
                    trees.subList(0, i).asReversed().takeWhile { it.ago <= t.ago + BIG_DAY_WINDOW }
                } else {
                    trees.subList(0, i).filter { t.ago < it.ago && it.ago <= t.ago + BIG_DAY_WINDOW }
                }
            val best = window.maxOfOrNull { it.n } ?: 0
            if (best != 0 && t.n >= best * BIG_DAY_JUMP && t.n >= best + BIG_DAY_MORE) t.big = best
        }
    }

    /** Your usual day's reviews: the median of the counts of the days you studied. */
    fun usualReviews(dayCounts: List<Int>): Double {
        val counts = dayCounts.filter { it > 0 }
        return if (counts.isEmpty()) 0.0 else median(counts.map { it.toDouble() })
    }

    /** 0, or how deep in review hell (up to 1) this many overdue reviews put you. */
    fun reviewHell(
        overdue: Int,
        usual: Double,
    ): Double {
        val limit = maxOf(REVIEW_HELL_MIN.toDouble(), REVIEW_HELL_TIMES * usual)
        return if (overdue <= limit) 0.0 else minOf(1.0, overdue / limit - 1)
    }
}
