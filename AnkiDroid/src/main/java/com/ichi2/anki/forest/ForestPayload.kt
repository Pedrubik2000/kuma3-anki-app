// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: payload.py, phone_data.py (the data in forest/data/)

package com.ichi2.anki.forest

import android.database.Cursor
import com.ichi2.anki.AnkiDroidApp
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.forecast.RwkvForecast
import com.ichi2.anki.forest.data.ForestDb
import com.ichi2.anki.forest.data.ForestRow
import com.ichi2.anki.forest.data.ForestState
import com.ichi2.anki.forest.data.I18n
import com.ichi2.anki.forest.data.InstantReviews
import com.ichi2.anki.forest.data.Payload
import com.ichi2.anki.forest.data.RecapState
import com.ichi2.anki.isLoggedIn
import com.ichi2.anki.kuma3.RwkvWait
import com.ichi2.anki.kuma3.quietly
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

data class ForestConfig(
    val ignoreBefore: String = "",
    val streakFromStart: Boolean = false,
    val streakWeek: Int = 7,
    val streakWeekSince: String = "",
    val calendarWeekStart: String = "system",
    val keepSuspended: Boolean = true,
    val language: String = "en",
    val systemWeekStart: Int = systemWeekStart(),
    val scenery: String = "",
    val skyClock: Boolean = false,
    val keepEarlierTrees: Boolean = false,
    val nature: String = "peaceful",
    val natureCustom: String = "",
)

private fun systemWeekStart(): Int = WeekFields.of(Locale.getDefault()).firstDayOfWeek.value % 7

object ForestPayload {
    fun json(
        col: Collection,
        config: ForestConfig,
    ): String = json(col, config, ::assetLocale)

    fun json(
        col: Collection,
        config: ForestConfig,
        locale: (String) -> String?,
        clock: Clock = Clock.systemDefaultZone(),
        instant: InstantReviews? = null,
    ): String = json(ColDb(col), col.sched.dayCutoff, col.sched.today, config, locale, clock, instant = instant)

    suspend fun build(
        config: ForestConfig,
        locale: (String) -> String? = ::assetLocale,
        clock: Clock = Clock.systemDefaultZone(),
        cacheDir: File? = File(AnkiDroidApp.instance.noBackupFilesDir, "forest"),
        instant: InstantReviews? = null,
    ): String =
        gate.withLock {
            withContext(Dispatchers.IO) {
                val job = coroutineContext.job
                val (id, day) = withCol { Pair(System.identityHashCode(this) to db.database.path, sched.dayCutoff to sched.today) }
                json(WithColDb(id.first, id.second, job), day.first, day.second, config, locale, clock, cacheDir, settled(), instant)
            }
        }

    /** Null without RWKV-Instant decks, or when RWKV cannot score them: then the forest counts by date. */
    suspend fun instantReviews(): InstantReviews? =
        quietly("RWKV-Instant reviews for the forest") {
            val decks = withCol { RwkvWait.ownInstantDecks(this) }
            if (decks.isEmpty()) return@quietly null
            val cards = quietly("RWKV scores for the forest") { RwkvForecast.latest() }?.cardsList
            if (cards == null) {
                val loading = withCol { RwkvWait.decks(this) }.isNotEmpty()
                return@quietly if (loading) InstantReviews(decks, null) else null
            }
            InstantReviews(decks, cards.filter { !it.waiting && it.getRecall(0) < it.targetRetention }.associate { it.cardId to it.deckId })
        }

    private val gate = Mutex()

    @Volatile
    var syncedThisSession = false

    fun settled(): Boolean = syncedThisSession || !isLoggedIn()

    fun json(
        db: ForestDb,
        dayCutoff: Long,
        today: Int,
        config: ForestConfig,
        locale: (String) -> String?,
        clock: Clock = Clock.systemDefaultZone(),
        cacheDir: File? = null,
        settled: Boolean = true,
        instant: InstantReviews? = null,
    ): String {
        val now = LocalDateTime.now(clock)
        val words = I18n(config.language.ifEmpty { "en" }, locale)
        val built = Payload.build(db, dayCutoff, today, now, clock.zone, config, words, cacheDir, settled, instant = instant)
        val year = (built["recap"] as? Map<*, *>)?.get("year")
        val titled = if (year == null) built else built + ("kumaRecapTitle" to words.t("recap.card_title", mapOf("year" to year)))
        return Payload.toJson(titled).toString()
    }

    suspend fun answerRecap(
        year: Int,
        how: String,
        early: Boolean,
    ) = gate.withLock {
        withContext(Dispatchers.IO) {
            RecapState.answer(ForestState(File(File(AnkiDroidApp.instance.noBackupFilesDir, "forest"), "state.json")), year, how, early)
        }
    }

    fun sceneryOptions(
        date: LocalDate,
        language: String,
    ): List<Triple<String, String, String>> = I18n(language.ifEmpty { "en" }, ::assetLocale).let { it.presets.options(date, it) }

    private fun assetLocale(name: String): String? =
        try {
            AnkiDroidApp.instance.assets
                .open(if (name == "scenery") "memory_forest/scenery.json" else "memory_forest/locales/$name.json")
                .bufferedReader()
                .use { it.readText() }
        } catch (_: Exception) {
            null
        }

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
            job.ensureActive()
            runBlocking { withCol { ColDb(this).query(sql, *args, row = row) } }
        }
    }
}
