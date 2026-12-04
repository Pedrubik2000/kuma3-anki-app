// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.forest.data.ForestCache
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.LocalDateTime

/**
 * ForestPayload.json(col, ...) on the real Rust backend's collection (Robolectric), with a synthetic history put in
 * by SQL (src/test/resources/forest/synthetic.json: cards, notes, review log, the add-on's own deck and note type)
 * against what the add-on's Python makes of the same rows (ref/make_synth.py): the Cursor adapter, the real schema,
 * `col.sched`, and the phone note's deck and cards left out of the study.
 */
@RunWith(AndroidJUnit4::class)
class ForestPayloadSyntheticTest : RobolectricTest() {
    @After
    fun clearMocks() {
        unmockkAll()
    }

    private val synthetic = ForestTestSupport.fixture("synthetic").jsonObject

    private fun insertHistory() {
        val db = col.db
        val phoneDeck = synthetic["phone_deck"]!!.jsonPrimitive.content.toLong()
        val phoneMid = synthetic["phone_mid"]!!.jsonPrimitive.content.toLong()
        db.execute("insert into decks (id, name, mtime_secs, usn, common, kind) values (?, 'Memory Forest', 0, 0, x'', x'')", phoneDeck)
        db.execute("insert into notetypes (id, name, mtime_secs, usn, config) values (?, 'Memory Forest', 0, 0, x'')", phoneMid)
        for (n in synthetic["notes"]!!.jsonArray.map { it.jsonArray }) {
            db.execute(
                "insert into notes (id, guid, mid, mod, usn, tags, flds, sfld, csum, flags, data) " +
                    "values (?, ?, ?, 0, 0, ?, 'x', 'x', 0, 0, '')",
                n[0].jsonPrimitive.content.toLong(),
                "g${n[0].jsonPrimitive.content}",
                n[2].jsonPrimitive.content.toLong(),
                n[1].jsonPrimitive.content,
            )
        }
        for (c in synthetic["cards"]!!.jsonArray.map { it.jsonArray }) {
            val v = c.map { it.jsonPrimitive.content }
            // [cid, nid, did, odid, type, queue, ivl, data, due, odue]
            db.execute(
                "insert into cards (id, nid, did, ord, mod, usn, type, queue, due, ivl, factor, reps, lapses, left, odue, odid, " +
                    "flags, data) " +
                    "values (?, ?, ?, 0, 0, 0, ?, ?, ?, ?, 2500, 0, 0, 0, ?, ?, 0, ?)",
                v[0].toLong(),
                v[1].toLong(),
                v[2].toLong(),
                v[4].toLong(),
                v[5].toLong(),
                v[8].toLong(),
                v[6].toLong(),
                v[9].toLong(),
                v[3].toLong(),
                v[7],
            )
        }
        for (r in synthetic["revlog"]!!.jsonArray.map { it.jsonArray }) {
            val v = r.map { it.jsonPrimitive.content.toLong() }
            // [id, cid, ease, type, ivl, lastIvl, time, factor]
            db.execute(
                "insert into revlog (id, cid, usn, ease, ivl, lastIvl, factor, time, type) values (?, ?, 0, ?, ?, ?, ?, ?, ?)",
                v[0],
                v[1],
                v[2],
                v[4],
                v[5],
                v[7],
                v[6],
                v[3],
            )
        }
    }

    private fun fixedDay() {
        val scheduler = col.sched
        mockkObject(scheduler)
        every { scheduler.dayCutoff } returns synthetic["cutoff"]!!.jsonPrimitive.content.toLong()
        every { scheduler.today } returns synthetic["today"]!!.jsonPrimitive.content.toInt()
    }

    private val clock: Clock
        get() {
            val zone = ForestTestSupport.ZONE
            return Clock.fixed(LocalDateTime.parse(synthetic["now"]!!.jsonPrimitive.content).atZone(zone).toInstant(), zone)
        }

    @Test
    fun payloadMatchesThePythonOnASyntheticHistory() {
        insertHistory()
        fixedDay()
        ForestCache.clear()
        val started = System.nanoTime()
        val json = ForestPayload.json(col, ForestConfig(calendarWeekStart = "monday"), ForestTestSupport::locale, clock)
        println("forest-synthetic: ${(System.nanoTime() - started) / 1_000_000} ms, ${json.length} chars")
        val diff = ForestTestSupport.compare(ForestTestSupport.fixture("synthetic_ref"), Json.parseToJsonElement(json))
        println("forest-synthetic: $diff")
        assertEquals(diff.toString(), 0, diff.different)
        assertTrue(diff.compared > 500)
        // the second build reads only today: the same page
        val again = ForestPayload.json(col, ForestConfig(calendarWeekStart = "monday"), ForestTestSupport::locale, clock)
        assertEquals(0, ForestTestSupport.compare(ForestTestSupport.fixture("synthetic_ref"), Json.parseToJsonElement(again)).different)
        // the phone note's deck and cards never count: 70 cards of the history, 66 of them are cards of the forest
        val stats = Json.parseToJsonElement(json).jsonObject["stats"]!!.jsonObject
        println("forest-synthetic: stats ${stats["trees"]} trees, ${stats["cards"]} cards, reviews ${stats["reviews"]}")
    }

    @Test
    fun theTwoArgumentFormRunsWithTheWordsFromTheAssets() {
        insertHistory()
        fixedDay()
        val page = Json.parseToJsonElement(ForestPayload.json(col, ForestConfig(calendarWeekStart = "monday"))).jsonObject
        assertTrue(page["trees"] is JsonArray)
        assertTrue(page["calendar"] is JsonObject)
        val journal = page["journal"]!!.jsonPrimitive.content
        val env = page["environmentName"]!!.jsonPrimitive.content
        println("forest-synthetic: two-argument form: journal='$journal' env='$env'")
    }
}
