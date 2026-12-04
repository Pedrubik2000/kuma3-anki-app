// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.forest.data.ForestCache
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.LocalDateTime

/**
 * The whole payload for a copy of a real collection (friendcol, ~220k reviews) against the one the add-on's Python
 * makes for it at the same fixed "now" (ref/make_ref.py). The collection file is opened with Android's SQLite (the
 * one the app runs the same SQL on), not the Rust backend; the day cutoff and today are given by the reference.
 * Skipped (and says so) where /tmp/forest/friendcol.anki2 or the reference files are missing.
 */
@RunWith(AndroidJUnit4::class)
class ForestPayloadFriendcolTest {
    private val ref = File(System.getenv("FOREST_REF_DIR") ?: "/mnt/c/dojo/work/tmp/teresa_forest/ref")
    private val collection = File(System.getenv("FOREST_COLLECTION") ?: "/tmp/forest/friendcol.anki2")

    /** SQLiteDatabase.rawQuery binds text only: the numbers go into the SQL as they are (all the add-on's arguments are numbers). */
    private class AndroidDb(
        private val db: SQLiteDatabase,
    ) : ListDb() {
        override fun rows(sql: String): List<Array<Any?>> =
            db.rawQuery(sql, null).use { c ->
                val out = ArrayList<Array<Any?>>()
                while (c.moveToNext()) {
                    out.add(
                        Array(c.columnCount) { i ->
                            when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                                android.database.Cursor.FIELD_TYPE_STRING -> c.getString(i)
                                else -> null
                            }
                        },
                    )
                }
                out
            }
    }

    private fun config(
        variant: String,
        language: String,
    ): ForestConfig {
        val consts = Json.parseToJsonElement(File(ref, "friendcol_consts.json").readText()).jsonObject
        val v = consts["variants"]!!.jsonObject[variant]?.jsonObject

        fun text(key: String) = v?.get(key)?.let { it.toString().trim('"') } ?: ""

        return ForestConfig(
            ignoreBefore = text("ignore_before"),
            streakFromStart = text("streak_from_start") == "true",
            streakWeek = text("streak_week").ifEmpty { "7" }.toInt(),
            streakWeekSince = text("streak_week_since"),
            calendarWeekStart = "monday",
            keepSuspended = text("keep_suspended") != "false",
            language = language,
        )
    }

    @Test
    fun payloadMatchesThePythonOnARealCollection() {
        assumeTrue("set FOREST_COLLECTION to run this one (it is heavy)", System.getenv("FOREST_COLLECTION") != null)
        val there = collection.exists() && File(ref, "friendcol_ref.json").exists()
        assumeTrue("no friendcol copy at $collection (run ref/make_ref.py first)", there)
        val consts = Json.parseToJsonElement(File(ref, "friendcol_consts.json").readText()).jsonObject
        val zone = ForestTestSupport.ZONE
        val now = LocalDateTime.parse(consts["nowIso"]!!.toString().trim('"')).atZone(zone).toInstant()
        val clock = Clock.fixed(now, zone)
        val cutoff = consts["dayCutoff"]!!.toString().toLong()
        val today = consts["today"]!!.toString().toInt()
        val db = AndroidDb(SQLiteDatabase.openDatabase(collection.path, null, SQLiteDatabase.OPEN_READONLY))
        var compared = 0
        var different = 0
        val runs =
            listOf(
                Triple("friendcol_ref.json", "", "en"),
                Triple("friendcol_ref_es.json", "", "es"),
                Triple("friendcol_ref_week6.json", "week6", "en"),
                Triple("friendcol_ref_start.json", "start", "en"),
                Triple("friendcol_ref_nosusp.json", "nosusp", "en"),
            )
        for ((file, variant, language) in runs) {
            ForestCache.clear() // the first build of the day: everything is read
            val started = System.nanoTime()
            val json = ForestPayload.json(db, cutoff, today, config(variant, language), ForestTestSupport::locale, clock)
            val took = (System.nanoTime() - started) / 1_000_000
            val diff = ForestTestSupport.compare(Json.parseToJsonElement(File(ref, file).readText()), Json.parseToJsonElement(json))
            println("forest-friendcol $file: $took ms, ${json.length} chars, $diff")
            // and again: only today is read now, the days before it come from the cache
            val again = System.nanoTime()
            val warm = ForestPayload.json(db, cutoff, today, config(variant, language), ForestTestSupport::locale, clock)
            val warmDiff = ForestTestSupport.compare(Json.parseToJsonElement(File(ref, file).readText()), Json.parseToJsonElement(warm))
            println("forest-friendcol $file again: ${(System.nanoTime() - again) / 1_000_000} ms, $warmDiff")
            compared += warmDiff.compared
            different += warmDiff.different
            File(ref, file.replace("friendcol_ref", "kotlin_out")).writeText(json)
            compared += diff.compared
            different += diff.different
        }
        println("forest-friendcol TOTAL fields compared=$compared different=$different")
        assertTrue(compared > 1000)
        assertEquals("fields different", 0, different)
    }
}
