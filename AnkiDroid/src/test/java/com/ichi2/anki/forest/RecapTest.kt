// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.ForestTestSupport.arr
import com.ichi2.anki.forest.ForestTestSupport.int
import com.ichi2.anki.forest.ForestTestSupport.long
import com.ichi2.anki.forest.ForestTestSupport.obj
import com.ichi2.anki.forest.ForestTestSupport.orNull
import com.ichi2.anki.forest.ForestTestSupport.str
import com.ichi2.anki.forest.data.DeckFirst
import com.ichi2.anki.forest.data.ForestState
import com.ichi2.anki.forest.data.I18n
import com.ichi2.anki.forest.data.Payload
import com.ichi2.anki.forest.data.Recap
import com.ichi2.anki.forest.data.RecapState
import com.ichi2.anki.forest.data.Streak
import com.ichi2.anki.forest.data.YearLog
import com.ichi2.anki.forest.data.YearLogStore
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecapTest {
    private val ref = ForestTestSupport.fixture("recap").obj()
    private val diff = ForestTestSupport.Diff()

    private fun dates(e: JsonElement) = e.arr().map { LocalDate.parse(it.str()) }

    private fun datesMap(e: JsonElement) = e.obj().entries.associate { LocalDate.parse(it.key) to it.value.long() }

    private fun intMap(e: JsonElement) = e.obj().entries.associate { it.key.toInt() to it.value.long() }

    private fun same(
        expected: JsonElement,
        actual: Any?,
        path: String,
    ) {
        ForestTestSupport.compare(expected, Payload.toJson(actual), diff, path)
    }

    @Test
    fun yearForEveryDayOfFourYears() {
        for (r in ref["year_for"]!!.arr()) {
            val year = Recap.yearFor(LocalDate.parse(r.arr()[0].str()))
            same(r.arr()[1], year, "year_for ${r.arr()[0]}")
        }
        assertEquals(diff.toString(), 0, diff.different)
        println("recap-test year_for $diff")
    }

    @Test
    fun runsAndLabelsAndNumbersAgree() {
        for ((i, c) in ref["runs"]!!.arr().withIndex()) {
            val o = c.obj()
            val got =
                Recap.runs(
                    dates(o["studied"]!!).toSet(),
                    dates(o["skip"]!!).toSet(),
                    LocalDate.parse(o["first"]!!.str()),
                    LocalDate.parse(o["last"]!!.str()),
                )
            same(o["out"]!!, got.map { listOf(it.first, it.second.toString(), it.third.toString()) }, "runs$i")
        }
        for ((i, c) in ref["label"]!!.arr().withIndex()) {
            val o = c.obj()
            val streak =
                o["streak"]!!.orNull()?.arr()?.let {
                    Streak(
                        it[0].int(),
                        LocalDate.parse(it[1].str()),
                        LocalDate.parse(it[2].str()),
                    )
                }
            val firstEver = o["first_ever"]!!.orNull()?.let { LocalDate.parse(it.str()) }
            val got =
                Recap.label(
                    o["year"]!!.int(),
                    dates(o["studied"]!!),
                    LocalDate.parse(o["last"]!!.str()),
                    firstEver,
                    streak,
                    dates(o["skip"]!!).toSet(),
                    dates(o["off"]!!).toSet(),
                )
            same(o["out"]!!, got, "label$i")
        }
        for ((i, c) in ref["numbers"]!!.arr().withIndex()) {
            val o = c.obj()
            val trees = o["trees"]!!.arr().map { it.obj()["date"]!!.str() to (it.obj()["n"]?.int() ?: 0) }
            val animals = o["animals"]!!.arr().map { it.arr()[0].str() to LocalDate.parse(it.arr()[1].str()) }
            val got =
                Recap.numbers(
                    o["year"]!!.int(),
                    datesMap(o["reviews"]!!),
                    datesMap(o["seconds"]!!),
                    trees,
                    dates(o["skip"]!!).toSet(),
                    LocalDate.parse(o["last"]!!.str()),
                    animals,
                    dates(o["off"]!!).toSet(),
                )
            same(o["out"]!!, got, "numbers$i")
        }
        assertEquals(diff.toString(), 0, diff.different)
        println("recap-test runs/label/numbers $diff")
    }

    @Test
    fun finishedDecksAgree() {
        val epoch = LocalDate.of(2020, 1, 1)
        for ((i, c) in ref["finished"]!!.arr().withIndex()) {
            val o = c.obj()
            val rows =
                o["rows"]!!.arr().map {
                    DeckFirst(
                        it.arr()[0].long(),
                        it.arr()[1].int(),
                        it.arr()[2].int(),
                        it.arr()[3].orNull()?.long(),
                    )
                }
            val names = o["names"]!!.obj().entries.associate { it.key.toLong() to it.value.str() }
            val excluded = o["excluded"]!!.arr().map { it.long() }.toSet()
            val got = Recap.finished(rows, names, o["year"]!!.int(), { ms -> epoch.plusDays(ms / 86_400_000) }, excluded)
            same(o["out"]!!, got, "finished$i")
        }
        assertEquals(diff.toString(), 0, diff.different)
        println("recap-test finished $diff")
    }

    @Test
    fun answersAndEntriesAgree() {
        for ((i, c) in ref["state"]!!.arr().withIndex()) {
            val o = c.obj()
            val file = java.io.File.createTempFile("recap-state", ".json")
            file.delete()
            val state = ForestState(file)
            val start = ForestState.plain(o["start"]!!) as Map<*, *>
            state.save(start.entries.associate { it.key.toString() to it.value })
            for ((j, op) in o["ops"]!!.arr().withIndex()) {
                val a = op.arr()
                if (a[0].str() ==
                    "forget"
                ) {
                    RecapState.forget(state, a[1].orNull()?.int())
                } else {
                    RecapState.answer(
                        state,
                        a[1].int(),
                        a[2].str(),
                        a[3].toString() == "true",
                    )
                }
                val t = o["trace"]!!.arr()[j].obj()
                val years = listOf(2024, 2025, 2026)
                same(t["answered"]!!, years.associate { it.toString() to RecapState.answered(state, it) }, "state$i.$j.answered")
                val entries =
                    listOf(2025, 2026).flatMap { y ->
                        listOf(2025, 2026, null).map { off -> listOf(false, true).map { RecapState.entry(state, y, off, it) } }
                    }
                same(t["entry"]!!, entries, "state$i.$j.entry")
                same(t["recap"]!!, state.load()["recap"], "state$i.$j.recap")
            }
            file.delete()
        }
        assertEquals(diff.toString(), 0, diff.different)
        println("recap-test state $diff")
    }

    @Test
    fun thePageAgrees() {
        val words = I18n("en", ForestTestSupport::locale)
        var nonNull = 0
        for ((i, c) in ref["page"]!!.arr().withIndex()) {
            val o = c.obj()
            val today = LocalDate.parse(o["today"]!!.str())
            val state = ForestState(null)
            val rec = o["state"]!!.orNull()?.let { ForestState.plain(it) }
            if (rec != null) state.save(mapOf("recap" to rec))
            val expected = o["out"]!!
            val got =
                Recap.forPage(
                    o["visitors"]!!.arr().map { it.obj().entries.associate { (k, v) -> k to ForestState.plain(v) } },
                    o["tree_agos"]!!.arr().map { it.int() },
                    o["first_pond"]!!.orNull()?.int(),
                    o["planted"]!!.arr().map { it.arr()[0].str() to it.arr()[1].int() },
                    intMap(o["own"]!!),
                    intMap(o["shown"]!!),
                    intMap(o["times"]!!),
                    today,
                    o["number"]!!.int(),
                    { ago -> today.minusDays(ago.toLong()) },
                    o["free"]!!.arr().map { it.int() }.toSet(),
                    o["off"]!!.arr().map { it.int() }.toSet(),
                    o["week_start"]!!.int(),
                    { cal -> cal + mapOf("look" to "LOOK", "size" to mapOf("width" to "forest", "fill" to "more")) },
                    if (o["decks"]!!.toString() ==
                        "true"
                    ) {
                        ({ y: Int -> listOf(mapOf("name" to "Deck$y", "full" to "Deck", "date" to "$y-05-05", "cards" to 50)) })
                    } else {
                        null
                    },
                    state,
                    words,
                )
            if (expected is JsonNull) assertTrue("page$i", got == null) else nonNull++
            same(expected, got, "page$i")
        }
        assertTrue(nonNull > 50)
        assertEquals(diff.toString(), 0, diff.different)
        println("recap-test page nonNull=$nonNull $diff")
    }

    @Test
    fun theYearLogKeepsTheSceneryAsThePythonDoes() {
        val presets = I18n("en", ForestTestSupport::locale).presets
        for ((i, c) in ref["year_log"]!!.arr().withIndex()) {
            val o = c.obj()
            val day = LocalDate.parse(o["day"]!!.str())
            val shown = LocalDate.parse(o["shown"]!!.str())
            val kept = HashMap<String, Any?>()
            for ((k, v) in o["start"]!!.obj()) kept[k] = ForestState.plain(v)
            val store = YearLogStore({ kept[it] }, { k, v -> kept[k] = ForestState.plain(Payload.toJson(v)) })
            val look = presets.look(o["key"]!!.str(), false, shown)
            same(o["scenery"]!!, YearLog.scenery(presets, look, shown), "year_log$i.scenery")
            for ((j, step) in o["out"]!!.arr().withIndex()) {
                same(step.arr()[0], YearLog.record(store, presets, look, day, shown), "year_log$i.$j.written")
                same(step.arr()[1], kept, "year_log$i.$j.config")
            }
        }
        assertEquals(diff.toString(), 0, diff.different)
        println("recap-test year_log $diff")
    }
}
