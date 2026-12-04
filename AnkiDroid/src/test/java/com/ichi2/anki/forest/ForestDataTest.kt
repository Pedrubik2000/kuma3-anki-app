// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.ForestTestSupport.arr
import com.ichi2.anki.forest.ForestTestSupport.dbl
import com.ichi2.anki.forest.ForestTestSupport.int
import com.ichi2.anki.forest.ForestTestSupport.long
import com.ichi2.anki.forest.ForestTestSupport.obj
import com.ichi2.anki.forest.ForestTestSupport.orNull
import com.ichi2.anki.forest.ForestTestSupport.str
import com.ichi2.anki.forest.data.AnkiDays
import com.ichi2.anki.forest.data.CardRow
import com.ichi2.anki.forest.data.FirstLast
import com.ichi2.anki.forest.data.ForestData
import com.ichi2.anki.forest.data.I18n
import com.ichi2.anki.forest.data.Journal
import com.ichi2.anki.forest.data.Memory
import com.ichi2.anki.forest.data.Milestones
import com.ichi2.anki.forest.data.Payload
import com.ichi2.anki.forest.data.Rows
import com.ichi2.anki.forest.data.Scene
import com.ichi2.anki.forest.data.Stats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The pure functions of the Kotlin port against the add-on's Python (reference vectors made by
 * C:\dojo\work\tmp\teresa_forest\ref\make_ref.py, in src/test/resources/forest/). Every test counts the fields it
 * compared; the totals go to stdout.
 */
class ForestDataTest {
    private val zone = ForestTestSupport.ZONE

    private fun check(
        what: String,
        expected: JsonElement,
        actual: Any?,
    ): Int {
        val diff = ForestTestSupport.compare(expected, Payload.toJson(actual))
        println("forest-test $what: $diff")
        assertEquals("$what: $diff", 0, diff.different)
        assertTrue("$what compared nothing", diff.compared > 0)
        return diff.compared
    }

    @Test
    fun memoryMatchesThePython() {
        val f = ForestTestSupport.fixture("memory").obj()
        val elapsed = f["elapsed"]!!.arr().map { it.dbl() }
        var compared = 0
        for (case in f["cases"]!!.arr().map { it.obj() }) {
            val data = case["data"]!!.str()
            val expected = case["stability"]!!.orNull()?.dbl()
            val actual = Memory.stability(data)
            assertEquals("stability of $data", expected, actual)
            compared++
            case["r"]!!.arr().forEachIndexed { i, r ->
                if (actual != null) {
                    val ours = Memory.retrievability(actual, elapsed[i], data)
                    assertEquals("r of $data at ${elapsed[i]}", r.dbl(), ours, 1e-12)
                    compared++
                }
            }
        }
        println("forest-test memory: compared=$compared different=0")
    }

    private fun rowsOf(j: JsonObject): Rows {
        val cards =
            j["cards"]!!.arr().map { c ->
                c.arr().let { CardRow.of(it[0].long(), it[1].int(), it[2].int(), it[3].int(), it[4].str()) }
            }
        val firstLast = j["first_last"]!!.obj().entries.associate { (k, v) -> k.toLong() to (v.arr()[0].long() to v.arr()[1].long()) }
        return Rows(
            cards,
            FirstLast.of(firstLast),
            j["recent_lapses"]!!.arr().map { it.long() }.toSet(),
            j["review_days"]!!.arr().map { it.int() }.toSet(),
            j["total"]!!.long(),
            j["today"]!!.long(),
            j["leeches"]!!.arr().map { it.long() }.toSet(),
            j["day_reviews"]!!.obj().entries.associate { (k, v) -> k.toInt() to v.long() },
            j["day_time"]!!.obj().entries.associate { (k, v) -> k.toInt() to v.long() },
        )
    }

    @Test
    fun forestIsBuiltLikeThePython() {
        val f = ForestTestSupport.fixture("forest_data").obj()
        val days = AnkiDays(f["cutoff"]!!.long(), zone)
        val today = f["today"]!!.int()
        val nowTs = f["now_ts"]!!.dbl()
        val forests = f["forests"]!!.obj()
        var compared = 0
        for ((name, v) in forests) {
            val j = v.obj()
            val rows = rowsOf((j["rows"]!!.takeIf { it !is JsonNull } ?: forests["friendcol"]!!.obj()["rows"]!!).obj())
            val countsFrom = j["counts_from"]!!.orNull()?.int()
            val built = ForestData.buildForest(rows, days, today, nowTs, countsFrom)
            val expected = j["forest"]!!.obj()
            compared += check("$name trees", expected["trees"]!!, built.trees.map { it.toMap(forPage = false) })
            compared += check("$name stats", expected["stats"]!!, built.stats.toMap())
            compared += check("$name visitors", expected["visitors"]!!, built.visitors)
            assertEquals(expected["forest_seed"]!!.int(), built.forestSeed)
            val merged = ForestData.mergeOld(built, 100)
            val m = j["merged100"]!!.obj()
            compared += check("$name merged", m["merged"]!!, merged.merged?.toMap())
            assertEquals(m["trees"]!!.arr().map { it.int() }, merged.trees.map { it.ago })
        }
        println("forest-test forest_data total compared=$compared")
    }

    @Test
    fun streaksDaysOffAndPondsMatchThePython() {
        val f = ForestTestSupport.fixture("streaks").obj()
        val real = f["real"]!!.arr().map { it.int() }.toSet()
        val free = f["free"]!!.arr().map { it.int() }.toSet()

        fun set(e: JsonElement): Set<Int> =
            when {
                e is JsonPrimitive && e.content == "real" -> real
                e is JsonPrimitive && e.content == "free" -> free
                e is JsonPrimitive && e.content == "recent" -> real.filter { it < 60 }.toSet()
                else -> e.arr().map { it.int() }.toSet()
            }
        var compared = 0
        for (c in f["streaks"]!!.arr().map { it.obj() }) {
            val (current, longest) = ForestData.streaks(set(c["days"]!!), set(c["free"]!!))
            compared += check("streaks ${c["name"]!!.str()}", c["out"]!!, listOf(current, longest))
        }
        for (c in f["days_off"]!!.arr().map { it.obj() }) {
            val out =
                ForestData.daysOff(
                    set(c["days"]!!),
                    set(c["free"]!!),
                    c["per_week"]!!.int(),
                    c["since"]!!.orNull()?.int(),
                    LocalDate.parse(c["today"]!!.str()),
                    c["week_start"]!!.int(),
                )
            val name = "days_off ${c["per_week"]!!.str()}/${c["since"]!!.str()}/${c["week_start"]!!.str()}"
            compared += check(name, c["out"]!!, out.sorted())
        }
        val days = AnkiDays(f["cutoff"]!!.long(), zone)
        val input =
            f["ponds_input"]!!.arr().map { it.obj() }.map {
                ForestData.makeTree(0, it["ago"]!!.int(), it["date"]!!.str(), 1, 1, 0, 1.0, 0.0, 0)
            }
        val reviewDays = f["real"]!!.arr().map { it.int() }.toSet()
        for (c in f["ponds"]!!.arr().map { it.obj() }) {
            val out = ForestData.withPonds(input, reviewDays, { days.date(it).toString() }, c["counts_from"]!!.orNull()?.int())
            val got = out.map { t -> t.toMap().filterKeys { it in setOf("ago", "date", "gap", "gap_from", "gap_to") } }
            compared += check("ponds from ${c["counts_from"]!!}", c["trees"]!!, got)
        }
        val breaks = ForestData.breaks(reviewDays, 3000).map { listOf(it.first, it.second) }
        compared += check("breaks", f["breaks"]!!, breaks)
        println("forest-test streaks total compared=$compared")
    }

    private fun statsOf(j: JsonObject) =
        Stats(
            j["trees"]!!.int(),
            j["cards"]!!.int(),
            j["ancient"]!!.int(),
            j["old"]!!.int(),
            j["young"]!!.int(),
            j["yellowing"]!!.int(),
            j["streak"]!!.int(),
            j["longest_streak"]!!.int(),
            j["reviews"]!!.long(),
            j["today_reviews"]!!.long(),
            j["forest_age"]!!.int(),
            j["oldest_date"]!!.orNull()?.str(),
            (j["planted_today"] as JsonPrimitive).content == "true",
            j["today_cards"]!!.int(),
            j["ponds"]!!.int(),
            j["mature_cards"]!!.int(),
        )

    private fun arrivedOf(j: JsonElement): Map<String, Int?> = j.obj().mapValues { (_, v) -> v.orNull()?.int() }

    @Test
    fun milestonesMatchThePython() {
        val f = ForestTestSupport.fixture("milestones").obj()
        val words = I18n("en", ForestTestSupport::locale)
        val today = f["today"]!!.int()
        var compared = 0
        for (c in f["stats"]!!.arr().map { it.obj() }) {
            val stats = statsOf(c["stats"]!!.obj())
            compared += check("visitors(test)", c["visitors_test"]!!, Milestones.visitors(stats))
            val arrived = Milestones.arrivals(stats, emptyMap(), null)
            compared += check("arrivals", c["arrived"]!!, arrived)
            compared += check("visitors(arrived)", c["visitors_arrived"]!!, Milestones.visitors(stats, arrived, 2000))
            val arrived2 = Milestones.arrivals(stats, mapOf("rabbit" to 1990, "deer" to null), 2000)
            compared += check("arrivals2", c["arrived2"]!!, arrived2)
            compared += check("visitors(arrived2)", c["visitors_arrived2"]!!, Milestones.visitors(stats, arrived2, 2000))
            compared += check("for_page", c["for_page_en"]!!, Milestones.forPage(Milestones.visitors(stats, arrived, 2000), words))
            assertEquals(arrivedOf(c["arrived"]!!), arrived)
        }
        val dates = f["tree_dates"]!!.arr().map { it.str() }
        for (c in f["anniversaries"]!!.arr().map { it.obj() }) {
            val on = LocalDate.parse(c["on"]!!.str())
            compared += check("anniversaries $on", c["out"]!!, Milestones.anniversaries(dates, on))
        }
        val visitors = f["visitors"]!!.arr().map { v -> v.obj().mapValues { (k, e) -> if (k == "day") e.int() else e.str() } }
        val trees = f["trees"]!!.arr().map { it.obj() }
        val dayReviews = f["day_reviews"]!!.obj().entries.associate { (k, v) -> k.toInt() to v.long() }
        for (c in f["animal_days"]!!.arr().map { it.obj() }) {
            val out =
                Milestones.animalDays(
                    visitors,
                    trees.map { it["ago"]!!.int() },
                    trees.firstOrNull { it["gap"]!!.orNull() != null }?.get("ago")?.int(),
                    dayReviews,
                    today,
                    (c["made_up"] as JsonPrimitive).content == "true",
                )
            compared += check("animal_days made_up=${c["made_up"]}", c["out"]!!, out)
        }
        println("forest-test milestones total compared=$compared")
    }

    @Test
    fun sceneMatchesThePython() {
        val f = ForestTestSupport.fixture("scene").obj()
        var compared = 0
        for (c in f["moods"]!!.arr().map { it.obj() }) {
            val at = LocalDateTime.parse(c["when"]!!.str())
            assertEquals(c["moon"]!!.dbl(), Scene.moonPhase(at, zone), 0.0005)
            val presets = I18n("en", ForestTestSupport::locale).presets
            val look = presets.look("", false, at.toLocalDate())
            compared += check("mood ${c["when"]!!.str()}", c["mood"]!!, Scene.chooseMood(presets, look, at, zone))
        }
        for (c in f["events"]!!.arr().map { it.obj() }) {
            val stats = Stats(0, 0, 0, 0, 0, 0, c["streak"]!!.int(), 0, 0, 0, c["age"]!!.int(), null, false, 0, 0, 0)
            val ancient = (c["ancient"] as JsonPrimitive).content == "true"
            compared += check("events", c["out"]!!, Scene.events(stats, LocalDate.parse(c["day"]!!.str()), ancient))
        }
        println("forest-test scene total compared=$compared")
    }

    @Test
    fun journalMatchesThePython() {
        val cases = ForestTestSupport.fixture("journal").arr().map { it.obj() }
        for (c in cases) {
            val forest = c["forest"]!!.obj()
            val trees =
                forest["trees"]!!.arr().map { it.obj() }.map {
                    ForestData.makeTree(0, it["ago"]!!.int(), it["date"]!!.str(), it["n"]!!.int(), 1, 0, 1.0, 0.0, 0)
                }
            val visitors =
                forest["visitors"]!!.arr().map { v ->
                    v.obj().mapValues { (k, e) -> if (k == "new") (e as JsonPrimitive).content == "true" else e.str() }
                }
            val mood = c["mood"]!!.obj()
            val out =
                Journal.journal(
                    statsOf(forest["stats"]!!.obj()),
                    trees,
                    visitors,
                    mood["time"]!!.str(),
                    mood["weather"]!!.str(),
                    LocalDate.parse(c["today"]!!.str()),
                    c["ann"]!!.arr().map { it.int() },
                    c["evs"]!!.arr().map { it.str() },
                    c["stagnation"]!!.dbl(),
                    I18n(c["lang"]!!.str(), ForestTestSupport::locale),
                )
            assertEquals("${c["name"]!!.str()} (${c["lang"]!!.str()})", c["out"]!!.str(), out)
        }
        println("forest-test journal: ${cases.size} lines compared, 0 different")
    }

    @Test
    fun wordsMatchThePython() {
        var compared = 0
        for (c in ForestTestSupport.fixture("i18n").arr().map { it.obj() }) {
            val lang = c["lang"]!!.str()
            val words = I18n(lang, ForestTestSupport::locale)
            val out = c["out"]!!.obj()
            for ((k, v) in out["t"]!!.obj()) {
                assertEquals("$lang t($k)", v.str(), words.t(k))
                compared++
            }
            for (row in out["tn"]!!.arr().map { it.arr() }) {
                val n = row[1].int()
                val values = mapOf("count" to n, "cards" to n, "trees" to n, "date" to "x", "days" to n)
                assertEquals("$lang tn(${row[0].str()}, $n)", row[2].str(), words.tn(row[0].str(), n, values))
                compared++
            }
            val dates = out["day_month_year"]!!.arr().map { it.str() }
            assertEquals(dates[0], words.dayMonthYear(LocalDate.of(2026, 10, 21)))
            assertEquals(dates[1], words.dayMonthYear(LocalDate.of(2024, 2, 29), short = true))
            assertEquals(out["scenery"]!!.str(), words.scenery("env", "natural"))
            compared += check("$lang page_strings", out["page_strings"]!!, words.pageStrings())
        }
        println("forest-test words total compared=$compared")
    }

    @Test
    fun withoutTheCatalogEveryTranslatedWordingGoesToThePage() {
        val with = I18n("es", ForestTestSupport::locale).pageStrings()["strings"] as Map<*, *>
        val without = I18n("es") { if (it == "catalog") null else ForestTestSupport.locale(it) }.pageStrings()["strings"] as Map<*, *>
        assertTrue(without.size > with.size)
        for ((k, v) in with) assertEquals(v, without[k])
    }

    @Test
    fun anEmptyCollectionGivesAQuietForest() {
        val rows = Rows(emptyList(), FirstLast.of(emptyMap()), emptySet(), emptySet(), 0, 0)
        val none = ForestData.buildForest(rows, AnkiDays(1_800_000_000L, zone), 2000, 1.8e9)
        assertTrue(none.trees.isEmpty())
        assertNull(none.stats.oldestDate)
        assertEquals(0 to 0, ForestData.streaks(emptySet()))
        assertEquals(JsonArray(emptyList()), Payload.toJson(none.visitors))
    }
}
