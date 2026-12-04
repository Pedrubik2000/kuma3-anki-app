// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: milestones.py

package com.ichi2.anki.forest.data

import java.time.LocalDate

/** The milestone animals that move into the forest, and the trees whose planting day comes round again. */
object Milestones {
    const val RABBIT_TREES = 50
    const val DEER_STREAK = 30
    const val STAG_STREAK = 100
    const val FOX_REVIEWS = 10_000
    const val CABIN_AGE_DAYS = 365
    const val BEAR_STREAK = 730
    const val SQUIRREL_MATURE = 10_000
    const val EAGLE_MATURE = 25_000

    /** key, and the test that brings it */
    val VISITORS: List<Pair<String, (Stats) -> Boolean>> =
        listOf(
            "rabbit" to { s -> s.trees >= RABBIT_TREES },
            "deer" to { s -> s.longestStreak >= DEER_STREAK },
            "fox" to { s -> s.reviews >= FOX_REVIEWS },
            "owl" to { s -> s.ancient >= 1 },
            "heron" to { s -> s.ponds >= 1 },
            "stag" to { s -> s.longestStreak >= STAG_STREAK },
            "cabin" to { s -> s.forestAge >= CABIN_AGE_DAYS },
            "bear" to { s -> s.longestStreak >= BEAR_STREAK },
            "squirrel" to { s -> s.matureCards >= SQUIRREL_MATURE },
            "eagle" to { s -> s.matureCards >= EAGLE_MATURE },
        )

    /** The journal's line on the day each one comes (word ids). */
    val ARRIVED =
        mapOf(
            "rabbit" to "visitor.a_rabbit_wandered_in_your_forest",
            "deer" to "visitor.a_deer_wandered_in_you_kept",
            "fox" to "visitor.a_fox_wandered_in_you_passed",
            "owl" to "visitor.an_owl_wandered_in_your_first",
            "heron" to "visitor.a_heron_wandered_in_a_pond",
            "stag" to "visitor.a_stag_wandered_in_you_kept",
            "cabin" to "visitor.a_little_cabin_now_stands_at",
            "bear" to "visitor.a_bear_wandered_in_you_kept",
            "squirrel" to "visitor.a_family_of_squirrels_wandered_in",
            "eagle" to "visitor.an_eagle_wandered_in_you_knew",
        )

    /** What the page calls each, over its tooltip. */
    private val NAMES =
        mapOf(
            "rabbit" to "visitor.a_rabbit",
            "deer" to "visitor.a_deer",
            "fox" to "visitor.a_fox",
            "owl" to "visitor.an_owl",
            "heron" to "visitor.a_heron",
            "stag" to "visitor.a_stag",
            "cabin" to "visitor.a_cabin",
            "bear" to "visitor.a_bear",
            "squirrel" to "visitor.a_family_of_squirrels",
            "eagle" to "visitor.an_eagle",
        )

    /** Its tooltip's line: why it is there. */
    private val STAYED =
        mapOf(
            "rabbit" to "visitor.moved_in_when_your_forest_reached",
            "deer" to "visitor.moved_in_when_you_kept_a",
            "fox" to "visitor.moved_in_when_you_passed_10",
            "owl" to "visitor.moved_in_when_your_first_tree",
            "heron" to "visitor.moved_in_when_a_pond_formed",
            "stag" to "visitor.moved_in_when_you_kept_a_2",
            "cabin" to "visitor.built_when_your_forest_turned_one",
            "bear" to "visitor.moved_in_when_you_kept_a_3",
            "squirrel" to "visitor.moved_in_when_you_knew_10",
            "eagle" to "visitor.moved_in_when_you_knew_25",
        )

    /** The heatmap's line on the day it came. */
    private val CAME =
        mapOf(
            "rabbit" to "visitor.a_rabbit_came_your_forest_reached",
            "deer" to "visitor.a_deer_came_you_kept_a",
            "fox" to "visitor.a_fox_came_you_passed_10",
            "owl" to "visitor.an_owl_came_your_first_tree",
            "heron" to "visitor.a_heron_came_a_pond_formed",
            "stag" to "visitor.a_stag_came_you_kept_a",
            "cabin" to "visitor.a_cabin_came_your_forest_turned",
            "bear" to "visitor.a_bear_came_you_kept_a",
            "squirrel" to "visitor.a_family_of_squirrels_came_you",
            "eagle" to "visitor.an_eagle_came_you_knew_25",
        )

    /**
     * Milestone animals that have moved in. Once an animal has come it stays: [arrived] holds every one that has
     * (each new on the day it came, [today]). Without [arrived] the animals are those today's numbers bring.
     */
    fun visitors(
        stats: Stats,
        arrived: Map<String, Int?>? = null,
        today: Int? = null,
    ): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        for ((key, test) in VISITORS) {
            if (arrived != null) {
                if (key in arrived) {
                    out.add(linkedMapOf("key" to key, "new" to (today != null && arrived[key] == today), "day" to arrived[key]))
                }
            } else if (test(stats)) {
                out.add(linkedMapOf("key" to key, "new" to arrivedToday(key, stats)))
            }
        }
        return out
    }

    /** Visitors (or animal_days) as the page shows them: their name, and why they came, in the reader's language. */
    fun forPage(
        animals: List<Map<String, Any?>>,
        words: I18n,
    ): List<Map<String, Any?>> =
        animals.map { a ->
            val key = a["key"]
            if (key in NAMES) {
                LinkedHashMap(a).apply {
                    put("name", words.t(NAMES.getValue(key as String)))
                    put("stayed", words.t(STAYED.getValue(key)))
                    put("came", words.t(CAME.getValue(key)))
                }
            } else {
                a
            }
        }

    /** [known], every animal that has come and the day, with those today's numbers bring added as coming on [today]. */
    fun arrivals(
        stats: Stats,
        known: Map<String, Int?>,
        today: Int?,
    ): Map<String, Int?> {
        val out = LinkedHashMap(known)
        for ((key, test) in VISITORS) if (key !in out && test(stats)) out[key] = today
        return out
    }

    private fun arrivedToday(
        key: String,
        s: Stats,
    ): Boolean =
        when (key) {
            "fox" -> s.reviews - s.todayReviews < FOX_REVIEWS && FOX_REVIEWS <= s.reviews
            "deer" -> s.streak == DEER_STREAK && s.longestStreak == DEER_STREAK
            "stag" -> s.streak == STAG_STREAK && s.longestStreak == STAG_STREAK
            "bear" -> s.streak == BEAR_STREAK && s.longestStreak == BEAR_STREAK
            "cabin" -> s.forestAge == CABIN_AGE_DAYS
            "rabbit" -> s.trees == RABBIT_TREES && s.plantedToday
            else -> false
        }

    /** Indexes of trees planted on this calendar day in an earlier year; a 29 Feb tree has its day on 28 Feb in a year without one. */
    fun anniversaries(
        dates: List<String>,
        on: LocalDate,
    ): List<Int> {
        val leapless = on.monthValue == 2 && on.dayOfMonth == 28 && !on.isLeapYear
        val out = ArrayList<Int>()
        dates.forEachIndexed { i, iso ->
            val d = LocalDate.parse(iso)
            val same = d.monthValue == on.monthValue && d.dayOfMonth == on.dayOfMonth
            if (d.year < on.year && (same || (leapless && d.monthValue == 2 && d.dayOfMonth == 29))) out.add(i)
        }
        return out
    }

    /** The test forest's made-up day for an animal; only [animalDays]'s `madeUp`. */
    const val MADE_UP_AGO = 9
    const val MADE_UP_APART = 13

    /**
     * When each animal in the forest came, as days ago: worked out from the history where its milestone can be (the
     * day a streak reached its length, the 50th tree, the 10,000th review, the first pond, the forest's first
     * birthday); otherwise the day the forest saw it come, if it did. [treeAgos] oldest first; [gapAgos] the `ago`
     * of the first tree with a pond.
     */
    fun animalDays(
        visitors: List<Map<String, Any?>>,
        treeAgos: List<Int>,
        firstPondAgo: Int?,
        dayReviews: Map<Int, Long>,
        today: Int,
        madeUp: Boolean = false,
    ): List<Map<String, Any?>> {
        val studied = dayReviews.filterValues { it != 0L }.keys.sortedDescending() // oldest first
        val streakAt = HashMap<Int, Int>()
        var run = 0
        var last: Int? = null
        for (ago in studied) {
            run = if (last != null && last - ago == 1) run + 1 else 1
            last = ago
            streakAt.putIfAbsent(run, ago)
        }
        var total = 0L
        var passed: Int? = null
        for (ago in dayReviews.keys.sortedDescending()) {
            total += dayReviews.getValue(ago)
            if (passed == null && total >= FOX_REVIEWS) passed = ago
        }
        val birthday = if (treeAgos.isNotEmpty()) treeAgos[0] - CABIN_AGE_DAYS else -1
        val found =
            mapOf(
                "deer" to streakAt[DEER_STREAK],
                "stag" to streakAt[STAG_STREAK],
                "bear" to streakAt[BEAR_STREAK],
                "rabbit" to if (treeAgos.size >= RABBIT_TREES) treeAgos[RABBIT_TREES - 1] else null,
                "fox" to passed,
                "heron" to firstPondAgo,
                "cabin" to if (birthday >= 0) birthday else null,
            )
        val out = ArrayList<Map<String, Any?>>()
        for (v in visitors) {
            val key = v["key"] as String
            var ago: Int? = found[key]
            if (ago == null && v["day"] is Int) ago = today - v["day"] as Int
            if (ago == null && madeUp) ago = MADE_UP_AGO + MADE_UP_APART * VISITORS.indexOfFirst { it.first == key }
            if (ago != null && ago >= 0) out.add(linkedMapOf("key" to key, "ago" to ago))
        }
        return out
    }
}
