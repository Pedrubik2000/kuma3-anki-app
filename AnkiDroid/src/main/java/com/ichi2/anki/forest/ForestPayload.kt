// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: payload.py, phone_data.py (the data in forest/data/)

package com.ichi2.anki.forest

import android.database.Cursor
import com.ichi2.anki.AnkiDroidApp
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.forest.data.ForestDb
import com.ichi2.anki.forest.data.ForestRow
import com.ichi2.anki.forest.data.I18n
import com.ichi2.anki.forest.data.Payload
import com.ichi2.anki.isLoggedIn
import com.ichi2.anki.libanki.Collection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * The settings of the Memory Forest add-on (its config.json keys) that kuma3 offers; the defaults
 * are the add-on's.
 */
data class ForestConfig(
    /** "ignore_before": an ISO date; study before it is not counted. Empty: everything counts. */
    val ignoreBefore: String = "",
    /** "streak_from_start" */
    val streakFromStart: Boolean = false,
    /** "streak_week": 7, 6 or 5 study days a week */
    val streakWeek: Int = 7,
    /** "streak_week_since": an ISO date, or empty */
    val streakWeekSince: String = "",
    /** "calendar_week_start": "system", "monday", "sunday" or "saturday" */
    val calendarWeekStart: String = "system",
    /** "keep_suspended" */
    val keepSuspended: Boolean = true,
    /** the page's language: "en" or "es" */
    val language: String = "en",
    /** the first day of the week on this phone, as the page counts days (Sunday 0): what "system" means */
    val systemWeekStart: Int = systemWeekStart(),
    /**
     * the scenery: a preset key of the add-on's catalogue ("golden_lake", "misty_valley", "aurora" ... as presets.py's
     * Preset.key), "daily" for "Surprise me daily", "" for the default preset (the first). A seasonal preset out of its
     * week is the default again. The weather is always the preset's (kuma3 has no city and no live weather).
     */
    val scenery: String = "",
    /** "time_of_day": true = "auto", the hour follows the phone's clock; false = the preset's own hour */
    val skyClock: Boolean = false,
    /** "keep_earlier_trees": with [ignoreBefore], the trees from before it stay; only the ponds, animals and counts start there */
    val keepEarlierTrees: Boolean = false,
    /** "nature": "peaceful", "wild" or "merciless" (events.py): what a day without reviews costs the forest */
    val nature: String = "peaceful",
    /** "nature_custom": the level's changes (Customize), as JSON: only what differs from the level's own (events.custom_values); empty: none */
    val natureCustom: String = "",
)

/** The phone's first day of the week, Sunday 0 (Monday 1 ... Saturday 6), as the page counts days. */
private fun systemWeekStart(): Int = WeekFields.of(Locale.getDefault()).firstDayOfWeek.value % 7

/**
 * What the Memory Forest page is drawn from: a port of the add-on's Python (payload.py and the
 * modules it reads), giving the JSON its phone card takes (phone_data.phone_payload).
 */
object ForestPayload {
    /**
     * The page's data for the whole collection, as JSON. Call it with the collection (withCol). The words come
     * from the app's assets, `memory_forest/locales/<name>.json` (the add-on's own files: en, catalog and the language), and the
     * scenery catalogue from `memory_forest/scenery.json` (asked for as "scenery").
     */
    fun json(
        col: Collection,
        config: ForestConfig,
    ): String = json(col, config, ::assetLocale)

    /**
     * The same with the words given: [locale] returns the text of the add-on's `locales/<name>.json` (name "en",
     * "catalog", "scenery" (the catalogue of sceneries), and the config's language such as "es"), or null where there is none;
     * [clock] is "now".
     */
    fun json(
        col: Collection,
        config: ForestConfig,
        locale: (String) -> String?,
        clock: Clock = Clock.systemDefaultZone(),
    ): String = json(ColDb(col), col.sched.dayCutoff, col.sched.today, config, locale, clock)

    /**
     * The page's data for the whole collection, as JSON, without holding the collection: every read takes
     * `withCol` on its own (a statement at a time), and the work between the reads is done on [Dispatchers.Default],
     * so opening a deck or a sync never waits for a whole build. [locale] gives `locales/<name>.json` of the
     * add-on (default: the app's assets); [clock] is "now".
     */
    suspend fun build(
        config: ForestConfig,
        locale: (String) -> String? = ::assetLocale,
        clock: Clock = Clock.systemDefaultZone(),
        cacheDir: File? = File(AnkiDroidApp.instance.noBackupFilesDir, "forest"),
    ): String =
        // one build at a time in the process (a second waits, then finds the past days already extended), each statement
        // on its own turn of the collection, and a cancelled build stops before its next statement
        gate.withLock {
            withContext(Dispatchers.IO) {
                val job = coroutineContext.job
                val (id, day) = withCol { Pair(System.identityHashCode(this) to db.database.path, sched.dayCutoff to sched.today) }
                json(WithColDb(id.first, id.second, job), day.first, day.second, config, locale, clock, cacheDir, settled())
            }
        }

    private val gate = Mutex()

    /**
     * A sync has finished in this app session, or found nothing to do (Sync.kt, SyncWorker, DeckPicker's auto-sync):
     * what was studied on another device is in the review log. Not set by a sync that stopped at the conflict dialog.
     */
    @Volatile
    var syncedThisSession = false

    /**
     * events_state.settled: whether the review log is all there, so a strike, fire or smoke that has not shown yet may come:
     * a sync has finished this session, or this profile does not sync (not logged in to AnkiWeb).
     */
    fun settled(): Boolean = syncedThisSession || !isLoggedIn()

    /** The same over any database that speaks the collection's SQL, with Anki's day [dayCutoff] and [today] given. */
    fun json(
        db: ForestDb,
        dayCutoff: Long,
        today: Int,
        config: ForestConfig,
        locale: (String) -> String?,
        clock: Clock = Clock.systemDefaultZone(),
        cacheDir: File? = null,
        settled: Boolean = true,
    ): String {
        val now = LocalDateTime.now(clock)
        val words = I18n(config.language.ifEmpty { "en" }, locale)
        return Payload.toJson(Payload.build(db, dayCutoff, today, now, clock.zone, config, words, cacheDir, settled)).toString()
    }

    /**
     * The scenery picker's rows for [date]: (key, label, note) of every scenery on offer (a seasonal one only in its week) in
     * the add-on's order, "Surprise me daily" last, in [language] ("en", "es"; the same words the page uses). The key goes
     * in [ForestConfig.scenery]; the default is the first row.
     */
    fun sceneryOptions(
        date: LocalDate,
        language: String,
    ): List<Triple<String, String, String>> = I18n(language.ifEmpty { "en" }, ::assetLocale).let { it.presets.options(date, it) }

    /** `memory_forest/locales/<name>.json`; the sceneries (make_assets.py) are `memory_forest/scenery.json`, asked for as "scenery". */
    private fun assetLocale(name: String): String? =
        try {
            AnkiDroidApp.instance.assets
                .open(if (name == "scenery") "memory_forest/scenery.json" else "memory_forest/locales/$name.json")
                .bufferedReader()
                .use { it.readText() }
        } catch (_: Exception) {
            null
        }

    /** The rows of a cursor, read in place. */
    private class CursorRow(
        private val c: Cursor,
    ) : ForestRow {
        override val size get() = c.columnCount

        override fun long(i: Int) = c.getLong(i)

        override fun double(i: Int) = c.getDouble(i)

        override fun string(i: Int): String? = c.getString(i)

        override fun isNull(i: Int) = c.isNull(i)

        override fun any(i: Int): Any? =
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                Cursor.FIELD_TYPE_STRING -> c.getString(i)
                else -> null
            }
    }

    /** The collection's database, as the pure code reads it (the whole build inside one `withCol`: [json]). */
    private class ColDb(
        private val col: Collection,
    ) : ForestDb {
        override val id: Any = System.identityHashCode(col) to col.db.database.path
        override val path: String? = col.db.database.path

        override fun query(
            sql: String,
            vararg args: Any,
            row: (ForestRow) -> Unit,
        ) {
            col.db.query(sql, *args).use { c ->
                val r = CursorRow(c)
                while (c.moveToNext()) row(r)
            }
        }
    }

    /** The same, a statement at a time: each takes the collection for itself and lets go of it. */
    private class WithColDb(
        hash: Int,
        override val path: String?,
        private val job: Job,
    ) : ForestDb {
        override val id: Any = hash to path

        override fun query(
            sql: String,
            vararg args: Any,
            row: (ForestRow) -> Unit,
        ) {
            // (called on an IO thread, between the pure parts: waits for its turn on the collection's own thread)
            job.ensureActive()
            runBlocking { withCol { ColDb(this).query(sql, *args, row = row) } }
        }
    }
}
