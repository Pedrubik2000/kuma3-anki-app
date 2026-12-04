// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.ForestTestSupport.arr
import com.ichi2.anki.forest.ForestTestSupport.dbl
import com.ichi2.anki.forest.ForestTestSupport.int
import com.ichi2.anki.forest.ForestTestSupport.obj
import com.ichi2.anki.forest.data.Events
import com.ichi2.anki.forest.data.ForestState
import com.ichi2.anki.forest.data.Payload
import com.ichi2.anki.forest.data.Tree
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Nature's rules (events.py: strikes, Merciless, fire and smoke, the tall grass, review hell, the backlog, big days, calm trees)
 * against the add-on's own Python on 400 made-up cases (resources/forest/events.json, made by scripts/coder5_ref.py: dense,
 * sparse, weekends off, long breaks, empty, today studied or not).
 */
class EventsTest {
    private val ref = ForestTestSupport.fixture("events").obj()

    private fun orNull(e: JsonElement): Int? = if (e is JsonNull) null else e.jsonPrimitive.content.toInt()

    /** The case's trees: [ago, gap, burn, smoke, big, leeches] rows of the reference, with the seeds and counts. */
    private fun trees(c: JsonElement): List<Tree> {
        val rows = c.obj()["trees"]!!.arr()
        val seeds = c.obj()["seeds"]!!.arr()
        val ns = c.obj()["ns"]!!.arr()
        return rows.mapIndexed { i, r ->
            val ago = r.arr()[0].int()
            Tree(ago, ago, "2026-01-01", ns[i].int(), 0, 0, 0, 0, seeds[i].int(), 0.0, 0.0, 0, true).also {
                it.gap = orNull(r.arr()[1])
                it.leeches = orNull(r.arr()[5])
            }
        }
    }

    private fun dump(trees: List<Tree>): List<List<Any?>> = trees.map { listOf(it.ago, it.gap, it.burn, it.smoke, it.big, it.leeches) }

    private fun fire(f: Events.Fire?): Map<String, Any?>? =
        f?.let {
            mapOf(
                "share" to it.share,
                "healed" to it.healed,
                "missed" to it.missed,
                "began" to it.began,
                "epoch" to it.epoch,
                "out" to it.out,
                "news" to it.news,
            )
        }

    @Test
    fun theRulesAgreeWithTheAddOnOnEveryCase() {
        val diff = ForestTestSupport.Diff()
        for ((i, c) in ref["cases"]!!.arr().withIndex()) {
            val o = c.obj()
            val days = o["days"]!!.arr().map { it.int() }.toSet()
            val after = o["after"]!!.int()
            val fireFrom = o["fire_from"]!!.int()
            val heal = o["heal"]!!.int()
            val limit = orNull(o["limit"]!!)
            val hold = o["hold"]!!.arr().map { it.int() }.toSet()
            val trees = trees(c)
            val out = o["out"]!!.obj()

            val m = Events.merciless(trees, days, hold, after)
            val (fireTrees, info) = Events.setFire(trees, days, limit, fireFrom, heal)
            // (mark_big_days and calm_trees on their own copies of the trees)
            val bigTrees = trees(c).also { Events.markBigDays(it) }
            val expected =
                mapOf(
                    "strikes" to out["strikes"]!!,
                    "merciless" to out["merciless"]!!,
                    "fire_state" to out["fire_state"]!!,
                    "smoke_state" to out["smoke_state"]!!,
                    "set_fire" to out["set_fire"]!!,
                    "stagnation" to out["stagnation"]!!,
                    "big" to out["big"]!!,
                    "calm" to out["calm"]!!,
                    "missed_now" to out["missed_now"]!!,
                )
            val smoke = Events.smokeState(days, fireFrom, heal)
            val actual =
                mapOf(
                    "strikes" to Events.strikes(days, after),
                    "merciless" to
                        mapOf(
                            "hits" to m.hits,
                            "trees" to dump(m.trees),
                            "craters" to m.craters.map { listOf(it.ago, it.lost, it.streak) },
                            "latest" to m.latest?.let { listOf(it.ago, it.lost, it.streak, it.before.map { t -> t.ago }) },
                            "doom" to m.doom,
                        ),
                    "fire_state" to fire(Events.fireState(days, fireFrom, heal)),
                    "smoke_state" to smoke?.let { mapOf("began" to it.began, "epoch" to it.epoch) },
                    "set_fire" to listOf(dump(fireTrees), info),
                    "stagnation" to Events.stagnation(trees, days, o["grass"]!!.int()),
                    "big" to bigTrees.map { listOf(it.ago, it.big) },
                    "calm" to Events.calmTrees(trees).map { listOf(it.ago, it.leeches) },
                    "missed_now" to Events.missedNow(days),
                )
            ForestTestSupport.compare(Payload.toJson(expected), Payload.toJson(actual), diff, "case$i")
            // the trees given are left alone (they may be shared): no burn or smoke on them
            assertEquals("case $i", 0, trees.count { it.burn != null || it.smoke != null })
        }
        println("events-test $diff")
        assertEquals(diff.toString(), 0, diff.different)
    }

    @Test
    fun reviewHellTheBacklogAndTheUsualDayAgree() {
        val diff = ForestTestSupport.Diff()
        for ((i, r) in ref["hell"]!!.arr().withIndex()) {
            val o = r.obj()
            val overdue = o["overdue"]!!.int()
            val today = o["today"]!!.int()
            val cleared = Events.backlogCleared(overdue, today, orNull(o["hell_day"]!!), orNull(o["cleared_day"]!!))
            val hell = Events.reviewHell(overdue, o["usual"]!!.dbl())
            ForestTestSupport.compare(
                Payload.toJson(mapOf("hell" to o["hell"]!!, "cleared" to o["cleared"]!!)),
                Payload.toJson(
                    mapOf("hell" to hell, "cleared" to cleared),
                ),
                diff,
                "hell$i",
            )
        }
        for ((i, r) in ref["usual"]!!.arr().withIndex()) {
            val usual = Events.usualReviews(r.obj()["counts"]!!.arr().map { it.int() })
            ForestTestSupport.compare(r.obj()["usual"]!!, Payload.toJson(usual), diff, "usual$i")
        }
        println("events-test $diff")
        assertEquals(diff.toString(), 0, diff.different)
    }

    @Test
    fun theStateIsKeptInItsFileAndReadBackAsItWas() {
        val file = java.io.File.createTempFile("forest-state", ".json")
        val state =
            mapOf(
                "strike_seen" to "2026-10-02",
                "strike_seen_day" to 4821,
                "hell_level" to 0.5,
                "strike_rule" to mapOf("rule" to "merciless:1", "since" to null),
                "shown" to mapOf("fire" to "2026-10-01"),
                "animals" to mapOf("all" to mapOf("fox" to null, "deer" to 4800)),
            )
        ForestState(file).save(state)
        assertEquals(state, ForestState(file).load())
        file.writeText("{not json")
        assertEquals(emptyMap<String, Any?>(), ForestState(file).load()) // (a damaged file is no state)
        file.delete()
        assertEquals(emptyMap<String, Any?>(), ForestState(null).load()) // (no folder: kept in memory only)
    }

    @Test
    fun customizeKeepsOnlyRealChangesToTheLevel() {
        val diff = ForestTestSupport.Diff()
        for ((i, c) in ref["customs"]!!.arr().withIndex()) {
            val raw = ForestState.plain(c.obj()["raw"]!!)
            for ((level, want) in c.obj()["levels"]!!.obj()) {
                val got =
                    listOf(
                        Events.customValues(level, raw),
                        Events.rules(level, raw),
                        Events.marks(Events.rules(level, raw)),
                    )
                ForestTestSupport.compare(want, Payload.toJson(got), diff, "custom$i.$level")
            }
        }
        println("events-test customs ${ref["customs"]!!.arr().size} $diff")
        assertEquals(diff.toString(), 0, diff.different)
    }

    @Test
    fun theLevelsOwnRulesAndMarks() {
        val diff = ForestTestSupport.Diff()
        for ((level, both) in ref["rules"]!!.obj()) {
            ForestTestSupport.compare(both.arr()[0], Payload.toJson(Events.ownRules(level)), diff, "$level.own")
            ForestTestSupport.compare(both.arr()[1], Payload.toJson(Events.marks(Events.rules(level))), diff, "$level.marks")
        }
        println("events-test $diff")
        assertEquals(diff.toString(), 0, diff.different)
    }
}
