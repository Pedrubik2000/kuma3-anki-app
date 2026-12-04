// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: forest_data.py

package com.ichi2.anki.forest.data

import java.security.MessageDigest
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One tree: the cards first studied on one Anki day. Optional fields are only sent when set. */
class Tree(
    val day: Int,
    val ago: Int,
    val date: String,
    val n: Int,
    val stage: Int,
    val health: Int,
    val size: Int,
    val kind: Int,
    val seed: Int,
    val remembered: Double,
    val strength: Double,
    val struggling: Int,
    /** False when "% remembered" is a guess, not a forgetting curve. */
    val measured: Boolean,
) {
    /** Cards remembered three weeks and more (the animals' milestones add it up; the page never reads it). */
    var mature = 0
    var suspended: Int? = null
    var leeches: Int? = null
    var gap: Int? = null
    var gapFrom: String? = null
    var gapTo: String? = null
    var big: Int? = null
    var cured: Int? = null

    /** Wild's fire: 1 while the tree blazes, less each day studied; [smoke] 1 on the day before. */
    var burn: Double? = null
    var smoke: Int? = null

    fun copy(): Tree =
        Tree(day, ago, date, n, stage, health, size, kind, seed, remembered, strength, struggling, measured).also {
            it.mature = mature
            it.suspended = suspended
            it.leeches = leeches
            it.gap = gap
            it.gapFrom = gapFrom
            it.gapTo = gapTo
            it.big = big
            it.cured = cured
            it.burn = burn
            it.smoke = smoke
        }

    /** The tree as the add-on holds it (`forPage` false) or as the page is sent it (`day` and `mature` left out). */
    fun toMap(forPage: Boolean = true): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        if (!forPage) m["day"] = day
        m["ago"] = ago
        m["date"] = date
        m["n"] = n
        m["stage"] = stage
        m["size"] = size
        m["health"] = health
        m["kind"] = kind
        m["seed"] = seed
        m["remembered"] = remembered
        m["strength"] = strength
        m["struggling"] = struggling
        m["measured"] = measured
        if (!forPage) m["mature"] = mature
        suspended?.let { m["suspended"] = it }
        leeches?.let { m["leeches"] = it }
        gap?.let { m["gap"] = it }
        gapFrom?.let { m["gap_from"] = it }
        gapTo?.let { m["gap_to"] = it }
        big?.let { m["big"] = it }
        cured?.let { m["cured"] = it }
        burn?.let { m["burn"] = it }
        smoke?.let { m["smoke"] = it }
        return m
    }
}

/** The numbers the page shows. */
data class Stats(
    val trees: Int,
    val cards: Int,
    val ancient: Int,
    val old: Int,
    val young: Int,
    val yellowing: Int,
    val streak: Int,
    val longestStreak: Int,
    val reviews: Long,
    val todayReviews: Long,
    val forestAge: Int,
    val oldestDate: String?,
    val plantedToday: Boolean,
    val todayCards: Int,
    val ponds: Int,
    val matureCards: Int,
) {
    fun withStreaks(
        streak: Int,
        longest: Int,
    ) = copy(streak = streak, longestStreak = longest)

    fun toMap(): Map<String, Any?> =
        linkedMapOf(
            "trees" to trees,
            "cards" to cards,
            "ancient" to ancient,
            "old" to old,
            "young" to young,
            "yellowing" to yellowing,
            "streak" to streak,
            "longest_streak" to longestStreak,
            "reviews" to reviews,
            "today_reviews" to todayReviews,
            "forest_age" to forestAge,
            "oldest_date" to oldestDate,
            "planted_today" to plantedToday,
            "today_cards" to todayCards,
            "ponds" to ponds,
            "mature_cards" to matureCards,
        )
}

/** The oldest trees folded into one summary: the deep forest at the back. */
class Merged(
    val count: Int,
    val cards: Int,
    val ancient: Int,
    val ponds: Int,
    val fromDate: String,
    val toDate: String,
    val fromAgo: Int,
    val toAgo: Int,
) {
    fun toMap(): Map<String, Any?> =
        linkedMapOf(
            "count" to count,
            "cards" to cards,
            "ancient" to ancient,
            "ponds" to ponds,
            "from_date" to fromDate,
            "to_date" to toDate,
            "from_ago" to fromAgo,
            "to_ago" to toAgo,
        )
}

/** The forest built from the rows: trees (oldest first), the numbers, the animals, and the days it was read from. */
class Forest(
    val trees: List<Tree>,
    val stats: Stats,
    val visitors: List<Map<String, Any?>>,
    val forestSeed: Int,
    val reviewDays: Set<Int>,
    val dayReviews: Map<Int, Long>,
    val dayTime: Map<Int, Long>,
    val merged: Merged? = null,
) {
    fun withTrees(
        trees: List<Tree>,
        visitors: List<Map<String, Any?>> = this.visitors,
    ) = Forest(trees, stats, visitors, forestSeed, reviewDays, dayReviews, dayTime, merged)
}

/** Turns a collection's cards and review log into forest trees. */
object ForestData {
    const val MATURE_DAYS = 21
    const val OLD_DAYS = 180
    const val ANCIENT_DAYS = 365
    const val SEEDLING = 0
    const val SAPLING = 1
    const val YOUNG = 2
    const val MATURE = 3
    const val OLD = 4
    const val ANCIENT = 5

    /** A day whose cards are mostly still in their first learning steps stays a sapling. */
    const val SAPLING_LEARNING_SHARE = 0.5

    /** Cards a day needs for a medium, then a large crown. */
    val CROWN_SIZE_CARDS = intArrayOf(15, 40)

    /** About a third of the trees are conifers, picked by each day's seed. */
    const val PINE_PERCENT = 34

    /** Share of struggling cards that makes health 1, 2, 3. */
    val HEALTH_THRESHOLDS = doubleArrayOf(0.12, 0.25, 0.45)

    /** Forgetting is part of learning new cards, so trees only yellow once they have matured. */
    const val HEALTH_MIN_STAGE = MATURE

    /** A break has to be this long to be worth marking: a week away is a pond, a long weekend is not. */
    const val BREAK_DAYS = 7

    /** A break makes a pond only while the forest has this many trees for each of its ponds (one at least). */
    const val TREES_PER_POND = 20

    /** Trees drawn one by one; older ones become the deep forest at the back. */
    const val MAX_INDIVIDUAL_TREES = 730

    private fun seed(day: Int): Int {
        val d = MessageDigest.getInstance("SHA-1").digest("anki-forest-$day".toByteArray())
        val v = d.take(4).fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
        return v and 0x7FFFFFFF
    }

    /** One tree, however the numbers were arrived at. */
    fun makeTree(
        day: Int,
        ago: Int,
        date: String,
        n: Int,
        stage: Int,
        health: Int,
        remembered: Double,
        strength: Double,
        struggling: Int,
        measured: Boolean = true,
    ): Tree {
        val seed = seed(day)
        val size =
            when {
                n < CROWN_SIZE_CARDS[0] -> 0
                n < CROWN_SIZE_CARDS[1] -> 1
                else -> 2
            }
        return Tree(
            day = day,
            ago = ago,
            date = date,
            n = n,
            stage = stage,
            health = health,
            size = size,
            kind = if (seed % 100 < PINE_PERCENT) 1 else 0,
            seed = seed,
            remembered = pyRound(remembered, 3),
            strength = pyRound(strength, 1),
            struggling = struggling,
            measured = measured,
        )
    }

    fun makeForest(
        trees: List<Tree>,
        streak: Int,
        longest: Int,
        reviews: Long,
        todayReviews: Long,
    ): Forest {
        val last = trees.lastOrNull()
        val plantedToday = last != null && last.ago == 0
        val stats =
            Stats(
                trees = trees.size,
                cards = trees.sumOf { it.n },
                ancient = trees.count { it.stage == ANCIENT },
                old = trees.count { it.stage == OLD },
                young = trees.count { it.stage == YOUNG },
                yellowing = trees.count { it.health > 0 },
                streak = streak,
                longestStreak = longest,
                reviews = reviews,
                todayReviews = todayReviews,
                forestAge = trees.firstOrNull()?.ago ?: 0,
                oldestDate = trees.firstOrNull()?.date,
                plantedToday = plantedToday,
                todayCards = if (plantedToday) last.n else 0,
                ponds = trees.count { it.gap != null },
                matureCards = trees.sumOf { it.mature },
            )
        return Forest(trees, stats, Milestones.visitors(stats), trees.firstOrNull()?.seed ?: 0, emptySet(), emptyMap(), emptyMap())
    }

    /** [forest] with only [trees] standing (after an asteroid): its stats and animals counted again from them, its streak from [reviewDays], its reviews [reviews]. */
    fun rebuild(
        forest: Forest,
        trees: List<Tree>,
        reviewDays: Set<Int>,
        reviews: Long,
    ): Forest {
        val (streak, longest) = streaks(reviewDays)
        val made = makeForest(trees, streak, longest, reviews, forest.stats.todayReviews)
        return Forest(
            made.trees,
            made.stats,
            made.visitors,
            made.forestSeed,
            forest.reviewDays,
            forest.dayReviews,
            forest.dayTime,
            forest.merged,
        )
    }

    private fun stage(
        strengths: List<Double>,
        learningShare: Double,
        isToday: Boolean,
    ): Int {
        if (isToday) return SEEDLING
        if (strengths.isEmpty() || learningShare > SAPLING_LEARNING_SHARE) return SAPLING
        val m = median(strengths)
        return when {
            m >= ANCIENT_DAYS -> ANCIENT
            m >= OLD_DAYS -> OLD
            m >= MATURE_DAYS -> MATURE
            else -> YOUNG
        }
    }

    private fun health(strugglingShare: Double): Int = HEALTH_THRESHOLDS.count { strugglingShare >= it }

    /**
     * (current streak, longest streak), in days studied. A streak survives until today ends, and over [free]
     * days (no review, nothing due), which it passes without growing.
     */
    fun streaks(
        reviewDays: Set<Int>,
        free: Set<Int> = emptySet(),
    ): Pair<Int, Int> {
        if (reviewDays.isEmpty()) return 0 to 0
        var current = 0
        var d = 0
        while (d in reviewDays || d in free || d == 0) { // (today may not be studied yet)
            if (d in reviewDays) current++
            d++
        }
        var longest = 0
        var run = 0
        for (day in reviewDays.max() downTo 0) {
            run =
                when {
                    day in reviewDays -> run + 1
                    day in free -> run
                    else -> 0
                }
            longest = maxOf(longest, run)
        }
        return current to longest
    }

    /**
     * The missed days (as `ago`) a streak of 6 or 5 days a week passes over as it does a day with nothing due: in
     * each week (starting on [weekStart], as the page counts days: Sunday 0), the first [perWeek] days with cards
     * due and no review, from the day this was chosen ([since], days ago), or the first review if later, to
     * yesterday. Today is never one.
     */
    fun daysOff(
        reviewDays: Set<Int>,
        free: Set<Int>,
        perWeek: Int,
        since: Int?,
        today: LocalDate,
        weekStart: Int,
    ): Set<Int> {
        if (perWeek == 0 || since == null || reviewDays.isEmpty()) return emptySet()
        val used = HashMap<Long, Int>()
        val out = LinkedHashSet<Int>()
        for (d in minOf(since, reviewDays.max()) downTo 1) { // oldest first: a week's first misses are its days off
            if (d in reviewDays || d in free) continue
            val day = today.minusDays(d.toLong())
            val weekday = day.dayOfWeek.value - 1 // Monday 0, as Python's
            val week = day.minusDays(Math.floorMod((weekday + 1) % 7 - weekStart, 7).toLong()).toEpochDay()
            if ((used[week] ?: 0) < perWeek) {
                used[week] = (used[week] ?: 0) + 1
                out.add(d)
            }
        }
        return out
    }

    /**
     * (days_ago of the day that ended the break, length) for each stretch of at least BREAK_DAYS days without
     * reviews, oldest first. A break still in progress is ignored. With [countsFrom] (days ago) only the days from
     * then on count.
     */
    fun breaks(
        reviewDays: Set<Int>,
        oldest: Int,
        countsFrom: Int? = null,
    ): List<Pair<Int, Int>> {
        val from = if (countsFrom != null) minOf(oldest, countsFrom) else oldest
        val out = ArrayList<Pair<Int, Int>>()
        var gap = 0
        for (d in from downTo 0) {
            if (d in reviewDays) {
                if (gap >= BREAK_DAYS) out.add(d to gap)
                gap = 0
            } else {
                gap++
            }
        }
        return out
    }

    /**
     * Mark each break on the first tree planted after it: its `gap` (days away) and the dates it ran. Breaks with
     * no tree between them, or only one, were one spell away: they make one pond, as long as all the days away.
     */
    private fun ponds(
        trees: List<Tree>,
        breaks: List<Pair<Int, Int>>,
        dateOf: (Int) -> String,
    ) {
        // [index of the tree after it, days away, days_ago it began, days_ago it ended]
        val ponds = ArrayList<IntArray>()
        for ((resumed, length) in breaks) {
            val i = trees.indexOfFirst { it.ago <= resumed }.let { if (it < 0) trees.size else it }
            if (ponds.isNotEmpty() && i <= ponds.last()[0] + 1) {
                ponds.last()[1] += length
                ponds.last()[3] = resumed + 1
            } else {
                ponds.add(intArrayOf(i, length, resumed + length, resumed + 1))
            }
        }
        // Oldest first, each by the trees planted before it, so that what comes later never changes it.
        var kept = 0
        for ((i, days, began, ended) in ponds) {
            if (kept >= maxOf(1, i / TREES_PER_POND)) continue
            kept++
            val tree = trees[minOf(i, trees.size - 1)]
            tree.gap = days
            tree.gapFrom = dateOf(began)
            tree.gapTo = dateOf(ended)
        }
    }

    /** Copies of [trees] with their ponds marked afresh from [reviewDays] (a deck's own forest has the main forest's breaks). */
    fun withPonds(
        trees: List<Tree>,
        reviewDays: Set<Int>,
        dateOf: (Int) -> String,
        countsFrom: Int? = null,
    ): List<Tree> {
        val out =
            trees.map {
                it.copy().apply {
                    gap = null
                    gapFrom = null
                    gapTo = null
                }
            }
        if (out.isNotEmpty()) ponds(out, breaks(reviewDays, out[0].ago, countsFrom), dateOf)
        return out
    }

    private class Cohort {
        var n = 0
        var learning = 0
        val strengths = ArrayList<Double>()
        var struggling = 0
        val r = ArrayList<Double>()
        var suspended = 0
    }

    /**
     * Group cards into daily trees and compute everything the renderer shows. [today] is the scheduler's day
     * number; trees are keyed by absolute day number so their seed and position never change. [nowTs] is the
     * clock (epoch seconds) the forgetting curves run to. With [countsFrom] (days ago) the ponds are only the
     * breaks from then on.
     */
    fun buildForest(
        rows: Rows,
        days: AnkiDays,
        today: Int,
        nowTs: Double,
        countsFrom: Int? = null,
    ): Forest {
        val cohorts = HashMap<Int, Cohort>()
        for (card in rows.cards) {
            val firstLast = rows.firstLast[card.cid]
            val firstMs = firstLast?.first ?: card.cid
            val d = days.ago(firstMs / 1000.0)
            if (d < 0) continue
            val c = cohorts.getOrPut(d) { Cohort() }
            c.n++
            val stab = card.stability
            if (card.type == 1) { // still in initial learning
                c.learning++
            } else {
                c.strengths.add(stab ?: maxOf(card.ivl, 0).toDouble())
            }
            // a suspended card keeps its place in the tree as it stood when it was suspended: it can neither struggle nor slip
            if (card.queue == -1) {
                c.suspended++
                continue
            }
            if (card.type == 3 || card.cid in rows.recentLapses) c.struggling++
            if (stab != null && firstLast != null) {
                val elapsed = maxOf(0.0, (nowTs - firstLast.second / 1000.0) / StudyLog.DAY_SECS)
                c.r.add(Memory.retrievability(stab, elapsed, card.decay))
            }
        }
        // which day's tree each leech belongs to (a suspended leech is not among the cards above, so go by its first review)
        val leeches = HashMap<Int, Int>()
        for (cid in rows.leeches) {
            val d = days.ago((rows.firstLast[cid]?.first ?: cid) / 1000.0)
            if (d >= 0) leeches[d] = (leeches[d] ?: 0) + 1
        }
        val trees = ArrayList<Tree>()
        for (d in cohorts.keys.sortedDescending()) { // oldest first
            val c = cohorts.getValue(d)
            val n = c.n
            // health and recall are about the cards still being studied; suspended ones only hold the tree's size and stage
            val active = n - c.suspended
            val stage = stage(c.strengths, c.learning.toDouble() / n, d == 0)
            val health = if (active != 0 && stage >= HEALTH_MIN_STAGE) health(c.struggling.toDouble() / active) else 0
            val strength = if (c.strengths.isNotEmpty()) pyRound(median(c.strengths), 1) else 0.0
            val measured = active != 0 && c.r.size >= active / 2.0 // most of the day's cards have a forgetting curve
            val remembered =
                if (c.r.isNotEmpty()) {
                    pySum(c.r) / c.r.size
                } else if (active != 0) {
                    1 - c.struggling.toDouble() / active
                } else {
                    1.0
                }
            val t = makeTree(today - d, d, days.date(d).toString(), n, stage, health, remembered, strength, c.struggling, measured)
            t.mature = c.strengths.count { it >= MATURE_DAYS }
            if (c.suspended != 0) t.suspended = c.suspended
            leeches[d]?.let { t.leeches = it }
            trees.add(t)
        }
        if (trees.isNotEmpty()) ponds(trees, breaks(rows.reviewDays, trees[0].ago, countsFrom)) { days.date(it).toString() }
        val (current, longest) = streaks(rows.reviewDays)
        val made = makeForest(trees, current, longest, rows.totalReviews, rows.todayReviews)
        return Forest(made.trees, made.stats, made.visitors, made.forestSeed, rows.reviewDays, rows.dayReviews, rows.dayTime)
    }

    /**
     * Fold everything older than the newest [limit] trees into one summary: the deep forest at the back, so a
     * ten-year forest costs the same to draw as a one-year one. The stats line still counts every tree.
     */
    fun mergeOld(
        forest: Forest,
        limit: Int = MAX_INDIVIDUAL_TREES,
    ): Forest {
        val trees = forest.trees
        if (trees.size <= limit) return forest
        val old = trees.subList(0, trees.size - limit)
        val merged =
            Merged(
                old.size,
                old.sumOf { it.n },
                old.count { it.stage == ANCIENT },
                old.count { it.gap != null },
                old.first().date,
                old.last().date,
                old.first().ago,
                old.last().ago,
            )
        return Forest(
            trees.subList(trees.size - limit, trees.size),
            forest.stats,
            forest.visitors,
            forest.forestSeed,
            forest.reviewDays,
            forest.dayReviews,
            forest.dayTime,
            merged,
        )
    }

    /** Days between two dates, as Python's `(a - b).days`. */
    internal fun daysBetween(
        from: LocalDate,
        to: LocalDate,
    ): Int = ChronoUnit.DAYS.between(from, to).toInt()
}
