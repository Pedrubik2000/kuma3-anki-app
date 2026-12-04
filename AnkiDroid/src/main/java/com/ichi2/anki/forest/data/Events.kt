// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: events.py

package com.ichi2.anki.forest.data

import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.CRC32

/**
 * What the way you study does to the forest besides the trees themselves: the Nature setting (Peaceful, Wild: smoke and
 * fire, Merciless: an asteroid), the big days' flowers, the tall grass, the cured leeches' songbirds and the backlog.
 * Everything is read from the days you studied (`ago`: 0 today, 1 yesterday ...), as the add-on does. Customize ([rules]) changes
 * a level's marks and numbers. Not ported: the debug timeline.
 */
object Events {
    val LEVELS = listOf("peaceful", "wild", "merciless")
    const val DEFAULT_NATURE = "peaceful"

    /** How many days after a strike it is still news. */
    const val STRIKE_NEWS_DAYS = 7

    /** A crater has healed away this many days after its strike. */
    const val CRATER_GONE_DAYS = 400

    /** Wild's fire: breaks out on the FIRE_FROM-th day in a row without reviews, FIRE_PER_DAY of the forest more each day, up to FIRE_MAX. */
    const val FIRE_FROM = 3
    const val FIRE_PER_DAY = 0.05
    const val FIRE_MAX = 0.5

    /** It is out once you have studied on this many days since. */
    const val FIRE_HEAL_DAYS = 7

    /** A big learning day: at least BIG_DAY_JUMP times, and BIG_DAY_MORE cards more than, the most of the BIG_DAY_WINDOW days before it. */
    const val BIG_DAY_WINDOW = 14
    const val BIG_DAY_JUMP = 1.25
    const val BIG_DAY_MORE = 2
    const val BIG_DAY_HISTORY = 7

    /** The grass grows tall after STAGNANT_AFTER days without new cards while you review (some review in the last STAGNANT_REVIEWING days). */
    const val STAGNANT_AFTER = 7
    const val STAGNANT_FULL = 30
    const val STAGNANT_REVIEWING = 3

    /** Review hell: more overdue reviews than REVIEW_HELL_TIMES your usual day's, and more than REVIEW_HELL_MIN. */
    const val REVIEW_HELL_TIMES = 2
    const val REVIEW_HELL_MIN = 30
    const val REVIEW_HELL_USUAL_DAYS = 30

    /** The backlog counts as cleared on the day it reaches nothing, if review hell was on within this many days before. */
    const val BACKLOG_CLEARED_WITHIN = 7

    /** A cured leech's songbird sits on its tree this many days. */
    const val CURED_DAYS = 7

    /** How far back a run of missed days is looked for. */
    const val LOOKBACK_DAYS = 3660

    val MARKS = listOf("crows", "grass", "tumbleweeds")

    /** A setting's value, or the default if it isn't one of the levels. */
    fun natureLevel(value: String?): String = if (value in LEVELS) value!! else DEFAULT_NATURE

    /** Whether this nature keeps the forest to the good things only (Peaceful). */
    fun calm(level: String): Boolean = level == "peaceful"

    /** What a level is: its marks (the bad habits, on unless calm) and its numbers (events.own_rules). */
    fun ownRules(level: String): Map<String, Any> =
        linkedMapOf<String, Any>().apply {
            for (m in MARKS) put(m, !calm(level))
            put("strike_after", 1)
            put("fire_from", FIRE_FROM)
            put("fire_heal", FIRE_HEAL_DAYS)
            put("grass_after", STAGNANT_AFTER)
        }

    /** A number Customize may change: the level it belongs to (null: every level's), its range. */
    class NumberRule(
        val belongs: String?,
        val lo: Int,
        val hi: Int,
    )

    /** events.NUMBERS (the own values are in [ownRules]). */
    val NUMBERS =
        mapOf(
            "strike_after" to NumberRule("merciless", 1, 14), // days missed in a row before the asteroid strikes
            "fire_from" to NumberRule("wild", 2, 14), // the day missed in a row the fire breaks out on
            "fire_heal" to NumberRule("wild", 1, 30), // days of study that put it out
            "grass_after" to NumberRule(null, 3, 60), // days without new cards before the grass grows
        )

    /**
     * The part of [raw] (the config's `nature_custom`, as parsed JSON) that is a real change to [level]: known keys only, marks as
     * booleans, numbers as whole numbers in their range, none that are the level's own anyway or that the level has no use for.
     */
    fun customValues(
        level: String,
        raw: Any?,
    ): Map<String, Any> {
        val own = ownRules(level)
        val out = LinkedHashMap<String, Any>()
        if (raw !is Map<*, *>) return out
        for ((key, value) in raw) {
            if (key in MARKS) {
                if (value is Boolean && value != own[key]) out[key as String] = value
            } else if (key in NUMBERS) {
                val n = NUMBERS.getValue(key as String)
                if ((n.belongs != null && n.belongs != level) || value !is Int || value < n.lo || value > n.hi) continue
                if (value != own[key]) out[key] = value
            }
        }
        return out
    }

    /** The level with its Customize changes ([raw], the config's `nature_custom`) on top. */
    fun rules(
        level: String,
        raw: Any? = null,
    ): Map<String, Any> = ownRules(level) + customValues(level, raw)

    /** The bad habits' marks on and off, for the page. */
    fun marks(r: Map<String, Any>): Map<String, Boolean> = MARKS.associateWith { r[it] == true }

    /** Days in a row without reviews up to now, counting today while it has none yet. */
    fun missedNow(reviewDays: Set<Int>): Int {
        var run = 0
        while (run < LOOKBACK_DAYS && run !in reviewDays) run++
        return run
    }

    /** (oldest missed day, newest missed day) of each run of days without reviews, oldest first; today is left out. */
    private fun runs(
        reviewDays: Set<Int>,
        oldest: Int,
    ): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var start: Int? = null
        for (d in oldest downTo 1) {
            if (d in reviewDays) {
                start?.let { out.add(it to d + 1) }
                start = null
            } else if (start == null) {
                start = d
            }
        }
        start?.let { out.add(it to 1) }
        return out
    }

    /** The days Merciless's asteroid struck, oldest first: the [after]-th day of each run of days without reviews of at least that many. */
    fun strikes(
        reviewDays: Set<Int>,
        after: Int = 1,
    ): List<Int> {
        if (reviewDays.isEmpty()) return emptyList()
        return runs(reviewDays, minOf(reviewDays.max(), LOOKBACK_DAYS)).filter { (s, e) -> s - e + 1 >= after }.map { (s, _) ->
            s -
                (after - 1)
        }
    }

    /** The run of review days that ended just before the break containing [ago]. */
    private fun streakBefore(
        reviewDays: Set<Int>,
        ago: Int,
    ): Int {
        var d = ago
        while (d !in reviewDays && d < LOOKBACK_DAYS) d++
        var run = 0
        while (d + run in reviewDays) run++
        return run
    }

    /** One strike's crater: its day, the trees it took, the streak it ended; [before] is those trees (for replaying the latest). */
    class Crater(
        val ago: Int,
        val lost: Int,
        val streak: Int,
        val before: List<Tree>,
    )

    /** [trees] only those planted since the last strike, [craters] every strike's, [latest] the last, [doom] the asteroid on its way. */
    class Merciless(
        val hits: List<Int>,
        val trees: List<Tree>,
        val craters: List<Crater>,
        val latest: Crater?,
        val doom: Map<String, Int>?,
    )

    /** What strikes on the days in [hits] leave (events._wipe): the craters, the latest, the trees still standing. */
    private fun wipe(
        trees: List<Tree>,
        hits: List<Int>,
        reviewDays: Set<Int>,
    ): Triple<List<Crater>, Crater?, List<Tree>> {
        val craters = ArrayList<Crater>()
        var latest: Crater? = null
        var prev: Int? = null
        for (ago in hits) {
            val p = prev
            val lost = trees.filter { it.ago >= ago && (p == null || it.ago < p) }
            prev = ago
            if (lost.isNotEmpty()) { // nothing had grown since the last one: no crater, nothing to replay
                val c = Crater(ago, lost.size, streakBefore(reviewDays, ago), lost)
                latest = c
                if (ago <= CRATER_GONE_DAYS) craters.add(c)
            }
        }
        val kept = trees.filter { hits.isEmpty() || it.ago < hits.last() }.toMutableList()
        // the break that struck is marked by its crater: no pond for it in the new forest (the add-on drops `gap` only)
        if (hits.isNotEmpty() && kept.isNotEmpty() && (kept[0].gap ?: 0) != 0) kept[0] = kept[0].copy().also { it.gap = null }
        return Triple(craters, latest, kept)
    }

    /** What Merciless does to this forest: a strike for every run of missed days, the forest starting again after the latest. */
    fun merciless(
        trees: List<Tree>,
        reviewDays: Set<Int>,
        hold: Set<Int> = emptySet(),
        after: Int = 1,
    ): Merciless {
        val hits = strikes(reviewDays, after).filter { it !in hold }
        val (craters, latest, kept) = wipe(trees, hits, reviewDays)
        val missed = missedNow(reviewDays)
        val doom =
            if (reviewDays.isNotEmpty() && 0 !in reviewDays && missed in 1..after) {
                linkedMapOf("missed" to missed, "grace" to after, "left" to after - missed)
            } else {
                null
            }
        return Merciless(hits, kept, craters, latest, doom)
    }

    /** Wild's fire as the days studied leave it (events.fire_state). */
    class Fire(
        val share: Double,
        val healed: Int,
        val missed: Int,
        val began: Int?,
        val epoch: Int,
        val out: Boolean,
        val news: Boolean,
    )

    /** Wild's fire as the days studied leave it; null when nothing is burning. */
    fun fireState(
        reviewDays: Set<Int>,
        fireFrom: Int = FIRE_FROM,
        heal: Int = FIRE_HEAL_DAYS,
    ): Fire? {
        if (reviewDays.isEmpty()) return null
        var share = 0.0
        var healed = 0
        var run = 0
        var missed = 0
        var began: Int? = null
        var epoch = 0
        var out = false
        for (d in minOf(reviewDays.max(), LOOKBACK_DAYS) downTo 0) {
            if (d in reviewDays) {
                run = 0
                if (share != 0.0) {
                    healed++
                    if (healed >= heal) {
                        share = 0.0
                        out = d == 0
                    }
                }
            } else if (d != 0) { // (today is not over: it is no day missed yet)
                run++
                out = false
                if (run >= fireFrom) {
                    if (share == 0.0) { // a new fire: the forest that stood when the break began
                        began = d + run - 1
                        epoch = reviewDays.count { it > began }
                        missed = 0
                    }
                    share = minOf(FIRE_MAX, maxOf(share, FIRE_PER_DAY * (run - fireFrom + 1)))
                    healed = 0
                    missed = maxOf(missed, run)
                }
            }
        }
        if (share == 0.0 && !out) return null
        // news on the days you come back to it: until you have studied, and that day itself
        val news = share != 0.0 && (healed == 0 || (healed == 1 && 0 in reviewDays))
        return Fire(share, healed, missed, began, epoch, out, news)
    }

    /** Wild's warning: [began] and [epoch] of the fire that would start if today goes by too. */
    class Smoke(
        val began: Int,
        val epoch: Int,
    )

    /** Wild's warning after fireFrom - 1 days missed in a row, while today has no reviews yet; null when there is nothing to warn of. */
    fun smokeState(
        reviewDays: Set<Int>,
        fireFrom: Int = FIRE_FROM,
        heal: Int = FIRE_HEAL_DAYS,
    ): Smoke? {
        val run = missedNow(reviewDays) - 1 // the days before today, missed in a row
        if (reviewDays.isEmpty() || run != fireFrom - 1 || fireState(reviewDays, fireFrom, heal) != null) return null
        return Smoke(run, reviewDays.count { it > run })
    }

    /** The trees a fire of [share] takes: among those standing when the break began (the newest [limit]), picked by lot, the same every day. */
    private fun fireLot(
        trees: List<Tree>,
        share: Double,
        began: Int,
        epoch: Int,
        limit: Int?,
    ): Set<Tree> {
        val pool = (if (limit != null && limit != 0) trees.takeLast(limit) else trees).filter { it.ago > began }
        val n = if (pool.isEmpty()) 0 else minOf(pool.size, maxOf(1, Math.rint(share * pool.size).toInt()))
        val lot = { t: Tree -> CRC32().also { it.update("fire|${t.seed}|$epoch".toByteArray()) }.value }
        // (sortedBy is stable, as Python's sorted)
        return Collections.newSetFromMap(IdentityHashMap<Tree, Boolean>()).also { it.addAll(pool.sortedBy(lot).take(n)) }
    }

    /**
     * The trees with Wild's fire on them, and what the page says of it (or null): each burning tree copied with `burn`, and
     * the day before one breaks out the trees it will take copied with `smoke`. The trees given are left alone.
     */
    fun setFire(
        trees: List<Tree>,
        reviewDays: Set<Int>,
        limit: Int? = null,
        fireFrom: Int = FIRE_FROM,
        heal: Int = FIRE_HEAL_DAYS,
    ): Pair<List<Tree>, Map<String, Any?>?> {
        val st = fireState(reviewDays, fireFrom, heal)
        if (st == null) {
            val warn = smokeState(reviewDays, fireFrom, heal) ?: return trees to null
            val smoking = fireLot(trees, FIRE_PER_DAY, warn.began, warn.epoch, limit)
            val info =
                linkedMapOf<String, Any?>(
                    "left" to 0,
                    "trees" to 0,
                    "missed" to fireFrom - 1,
                    "began" to warn.began,
                    "out" to false,
                    "news" to false,
                    "smoke" to smoking.size,
                    "from" to fireFrom,
                    "heal" to heal,
                )
            return trees.map { if (it in smoking) it.copy().also { c -> c.smoke = 1 } else it } to info
        }
        val info =
            linkedMapOf<String, Any?>(
                "left" to 0,
                "trees" to 0,
                "missed" to st.missed,
                "began" to st.began,
                "out" to st.out,
                "news" to st.news,
                "smoke" to 0,
                "from" to fireFrom,
                "heal" to heal,
            )
        if (st.share == 0.0) return trees to info
        val burning = fireLot(trees, st.share, st.began!!, st.epoch, limit)
        val burn = pyRound(1 - st.healed.toDouble() / heal, 3)
        info["left"] = heal - st.healed
        info["trees"] = burning.size
        return trees.map { if (it in burning) it.copy().also { c -> c.burn = burn } else it } to info
    }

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

    /** 0, or how tall the grass has grown (up to 1) after weeks without new cards, while you are still reviewing. */
    fun stagnation(
        trees: List<Tree>,
        reviewDays: Set<Int>,
        after: Int = STAGNANT_AFTER,
    ): Double {
        if (trees.isEmpty() || (0 until STAGNANT_REVIEWING).none { it in reviewDays }) return 0.0 // a break, not coasting
        val idle = trees.last().ago
        if (idle < after) return 0.0
        return minOf(1.0, (idle - after + 1).toDouble() / (STAGNANT_FULL - STAGNANT_AFTER + 1))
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

    /** Whether today is the day a backlog was cleared: nothing overdue, review hell on within the week before, and not already cleared since. */
    fun backlogCleared(
        overdue: Int,
        today: Int,
        hellDay: Int?,
        clearedDay: Int?,
    ): Boolean {
        if (clearedDay == today) return true
        return overdue == 0 && hellDay != null && today - hellDay in 0..BACKLOG_CLEARED_WITHIN &&
            (clearedDay == null || clearedDay < hellDay)
    }

    /** The trees without their crows, for Peaceful (a tree with some is copied: the trees given are left alone). */
    fun calmTrees(trees: List<Tree>): List<Tree> =
        trees.map {
            if ((it.leeches ?: 0) !=
                0
            ) {
                it.copy().also { c -> c.leeches = null }
            } else {
                it
            }
        }
}
