// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: events.py

package com.ichi2.anki.forest.data

import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.CRC32

object Events {
    val LEVELS = listOf("peaceful", "wild", "merciless")
    const val DEFAULT_NATURE = "peaceful"

    const val STRIKE_NEWS_DAYS = 7

    const val CRATER_GONE_DAYS = 400

    const val FIRE_FROM = 3
    const val FIRE_PER_DAY = 0.05
    const val FIRE_MAX = 0.5

    const val FIRE_HEAL_DAYS = 7

    const val BIG_DAY_WINDOW = 14
    const val BIG_DAY_JUMP = 1.25
    const val BIG_DAY_MORE = 2
    const val BIG_DAY_HISTORY = 7

    const val STAGNANT_AFTER = 7
    const val STAGNANT_FULL = 30
    const val STAGNANT_REVIEWING = 3

    const val REVIEW_HELL_TIMES = 2
    const val REVIEW_HELL_MIN = 30
    const val REVIEW_HELL_USUAL_DAYS = 30

    const val BACKLOG_CLEARED_WITHIN = 7

    const val CURED_DAYS = 7

    const val LOOKBACK_DAYS = 3660

    val MARKS = listOf("crows", "grass", "tumbleweeds")

    fun natureLevel(value: String?): String = if (value in LEVELS) value!! else DEFAULT_NATURE

    fun calm(level: String): Boolean = level == "peaceful"

    fun ownRules(level: String): Map<String, Any> =
        linkedMapOf<String, Any>().apply {
            for (m in MARKS) put(m, !calm(level))
            put("strike_after", 1)
            put("fire_from", FIRE_FROM)
            put("fire_heal", FIRE_HEAL_DAYS)
            put("grass_after", STAGNANT_AFTER)
        }

    class NumberRule(
        val belongs: String?,
        val lo: Int,
        val hi: Int,
    )

    val NUMBERS =
        mapOf(
            "strike_after" to NumberRule("merciless", 1, 14),
            "fire_from" to NumberRule("wild", 1, 14),
            "fire_heal" to NumberRule("wild", 1, 30),
            "grass_after" to NumberRule(null, 3, 60),
        )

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

    fun rules(
        level: String,
        raw: Any? = null,
    ): Map<String, Any> = ownRules(level) + customValues(level, raw)

    fun marks(r: Map<String, Any>): Map<String, Boolean> = MARKS.associateWith { r[it] == true }

    fun missedNow(reviewDays: Set<Int>): Int {
        var run = 0
        while (run < LOOKBACK_DAYS && run !in reviewDays) run++
        return run
    }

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

    class Crater(
        val ago: Int,
        val lost: Int,
        val streak: Int,
        val before: List<Tree>,
    )

    class Merciless(
        val hits: List<Int>,
        val trees: List<Tree>,
        val craters: List<Crater>,
        val latest: Crater?,
        val doom: Map<String, Int>?,
    )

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
            if (lost.isNotEmpty()) {
                val c = Crater(ago, lost.size, streakBefore(reviewDays, ago), lost)
                latest = c
                if (ago <= CRATER_GONE_DAYS) craters.add(c)
            }
        }
        val kept = trees.filter { hits.isEmpty() || it.ago < hits.last() }.toMutableList()
        if (hits.isNotEmpty() && kept.isNotEmpty() && (kept[0].gap ?: 0) != 0) kept[0] = kept[0].copy().also { it.gap = null }
        return Triple(craters, latest, kept)
    }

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

    class Fire(
        val share: Double,
        val healed: Int,
        val missed: Int,
        val began: Int?,
        val epoch: Int,
        val out: Boolean,
        val news: Boolean,
    )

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
            } else if (d != 0) {
                run++
                out = false
                if (run >= fireFrom) {
                    if (share == 0.0) {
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
        val news = share != 0.0 && (healed == 0 || (healed == 1 && 0 in reviewDays))
        return Fire(share, healed, missed, began, epoch, out, news)
    }

    class Smoke(
        val began: Int,
        val epoch: Int,
    )

    fun smokeState(
        reviewDays: Set<Int>,
        fireFrom: Int = FIRE_FROM,
        heal: Int = FIRE_HEAL_DAYS,
    ): Smoke? {
        val run = missedNow(reviewDays) - 1
        if (reviewDays.isEmpty() || run != fireFrom - 1 || fireState(reviewDays, fireFrom, heal) != null) return null
        return Smoke(run, reviewDays.count { it > run })
    }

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
        return Collections.newSetFromMap(IdentityHashMap<Tree, Boolean>()).also { it.addAll(pool.sortedBy(lot).take(n)) }
    }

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

    fun markBigDays(trees: List<Tree>) {
        val oldestFirst = trees.zipWithNext().all { (a, b) -> a.ago > b.ago }
        for ((i, t) in trees.withIndex()) {
            t.big = null
            if (i < BIG_DAY_HISTORY) continue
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

    fun stagnation(
        trees: List<Tree>,
        reviewDays: Set<Int>,
        after: Int = STAGNANT_AFTER,
    ): Double {
        if (trees.isEmpty() || (0 until STAGNANT_REVIEWING).none { it in reviewDays }) return 0.0
        val idle = trees.last().ago
        if (idle < after) return 0.0
        return minOf(1.0, (idle - after + 1).toDouble() / (STAGNANT_FULL - STAGNANT_AFTER + 1))
    }

    fun usualReviews(dayCounts: List<Int>): Double {
        val counts = dayCounts.filter { it > 0 }
        return if (counts.isEmpty()) 0.0 else median(counts.map { it.toDouble() })
    }

    fun reviewHell(
        overdue: Int,
        usual: Double,
    ): Double {
        val limit = maxOf(REVIEW_HELL_MIN.toDouble(), REVIEW_HELL_TIMES * usual)
        return if (overdue <= limit) 0.0 else minOf(1.0, overdue / limit - 1)
    }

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
