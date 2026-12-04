// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: study_log.py

package com.ichi2.anki.forest.data

import timber.log.Timber
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.max

/** One row of a result, read column by column (nothing is kept between rows). Integers are Long. */
interface ForestRow {
    val size: Int

    fun long(i: Int): Long

    fun double(i: Int): Double

    fun string(i: Int): String?

    fun isNull(i: Int): Boolean

    fun any(i: Int): Any?
}

/** What the forest reads the collection through: the SQL of the add-on, run as is (SQLite). */
interface ForestDb {
    /** Which collection this is, so what is kept between builds is never another one's. */
    val id: Any get() = this

    /** Runs [sql] and hands each row to [row], as it is read: big results are never held as a list. */
    fun query(
        sql: String,
        vararg args: Any,
        row: (ForestRow) -> Unit,
    )
}

/** A small result, as a list of rows of values (long, double, string or null). */
internal fun ForestDb.all(
    sql: String,
    vararg args: Any,
): List<Array<Any?>> {
    val out = ArrayList<Array<Any?>>()
    query(sql, *args) { r -> out.add(Array(r.size) { r.any(it) }) }
    return out
}

internal fun ForestDb.scalar(
    sql: String,
    vararg args: Any,
): Any? = all(sql, *args).firstOrNull()?.get(0)

internal fun Any?.long(): Long = (this as Number).toLong()

internal fun Any?.int(): Int = (this as Number).toInt()

/** One card as the forest reads it: only the numbers it needs of the FSRS data (stability, decay), not the JSON. */
class CardRow(
    val cid: Long,
    val type: Int,
    val queue: Int,
    val ivl: Int,
    val stability: Double?,
    val decay: Double,
) {
    companion object {
        fun of(
            cid: Long,
            type: Int,
            queue: Int,
            ivl: Int,
            data: String,
        ) = CardRow(cid, type, queue, ivl, Memory.stability(data), Memory.decay(data))
    }
}

/** Each card's first and last counted review (ms): the past ones kept from before today, with today's added on top. */
class FirstLast(
    private val past: Map<Long, Pair<Long, Long>>,
    private val today: Map<Long, Pair<Long, Long>> = emptyMap(),
) {
    operator fun get(cid: Long): Pair<Long, Long>? {
        val a = past[cid]
        val b = today[cid] ?: return a
        return if (a == null) b else minOf(a.first, b.first) to maxOf(a.second, b.second)
    }

    /** The cards whose last review was at or after [ms]. */
    fun lastSince(ms: Long): Set<Long> {
        val out = HashSet<Long>()
        for ((cid, v) in past) if ((today[cid] ?: v).let { maxOf(v.second, it.second) } >= ms) out.add(cid)
        for ((cid, v) in today) if (v.second >= ms) out.add(cid)
        return out
    }

    companion object {
        fun of(map: Map<Long, Pair<Long, Long>>) = FirstLast(map)
    }
}

/** Everything the forest needs from the database, already fetched. */
class Rows(
    val cards: List<CardRow>,
    /** cid -> (first review ms, last review ms) */
    val firstLast: FirstLast,
    /** cids lapsed within [StudyLog.LAPSE_WINDOW_DAYS] */
    val recentLapses: Set<Long>,
    /** days_ago values that had at least one review */
    val reviewDays: Set<Int>,
    val totalReviews: Long,
    val todayReviews: Long,
    /** cids of active cards tagged leech (suspended ones too) */
    val leeches: Set<Long> = emptySet(),
    /** days_ago -> how many reviews that day */
    val dayReviews: Map<Int, Long> = emptyMap(),
    /** days_ago -> seconds those reviews took */
    val dayTime: Map<Int, Long> = emptyMap(),
)

/** Anki days: the collection's day ends at [cutoff] (epoch seconds), in the phone's [zone]. */
class AnkiDays(
    val cutoff: Long,
    val zone: ZoneId,
) {
    /** 0 for today's Anki day, 1 for yesterday, ... (respects the rollover hour). */
    fun ago(tsSeconds: Double): Int = floor((cutoff - 1 - tsSeconds) / StudyLog.DAY_SECS).toInt()

    /** Calendar date of an Anki day (the day that ends at the matching cutoff). */
    fun date(days: Int): LocalDate =
        Instant
            .ofEpochSecond(cutoff - days * StudyLog.DAY_SECS - StudyLog.DAY_SECS / 2)
            .atZone(zone)
            .toLocalDate()

    /** When the Anki day on this calendar date began: at the rollover hour, not midnight. */
    fun start(date: LocalDate): Long {
        val days = ChronoUnit.DAYS.between(date, date(0))
        return cutoff - (days + 1) * StudyLog.DAY_SECS
    }
}

/**
 * What only changes when the day does, kept between builds (the add-on's ReviewLog / AnswerTimes idea, and
 * HeatmapData.earlierDays's): the days before today are read once; each build then reads only today's reviews.
 * One key at a time: a different collection, day, card count, past review log or setting reads everything afresh.
 */
object ForestCache {
    private var key: Any? = null
    private val kept = HashMap<String, Any>()

    @Synchronized
    fun clear() {
        key = null
        kept.clear()
    }

    @Synchronized
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> past(
        key: Any,
        name: String,
        read: () -> T,
    ): T {
        if (key != this.key) {
            kept.clear()
            this.key = key
        }
        return kept.getOrPut(name, read) as T
    }
}

/** What is read from a collection: its cards and review log, and the Anki days. */
object StudyLog {
    const val DAY_SECS = 86400L
    const val LAPSE_WINDOW_DAYS = 7

    /** Revlog types 0-3 are real study (learn, review, relearn, filtered); 4+ are manual reschedules and resets. */
    const val STUDY_TYPES = "(0, 1, 2, 3)"

    /** Any answer that counts as a review: on the heatmap, in the review counts and the streak. */
    const val ANSWERED = "ease > 0 and type in $STUDY_TYPES"

    /**
     * An answer in a filtered deck that doesn't reschedule (a preview) learns nothing and moves no due
     * date: it plants and dates no tree. The v3 scheduler logs it as type 3 with factor 0, or a negative lastIvl.
     */
    fun preview(r: String = ""): String = "(${r}type = 3 and (${r}lastIvl < 0 or ${r}factor = 0))"

    val PREVIEW = preview()

    /** An answer that can plant or date a tree. */
    val TREE_ANSWER = "$ANSWERED and not $PREVIEW"

    /** The same, on the review log as r. */
    val TREE_ANSWER_R = "r.ease > 0 and r.type in $STUDY_TYPES and not ${preview("r.")}"

    /** Where a borrowed card stands in its home deck (cards as c). */
    const val HOME_DUE = "case when c.odid != 0 and c.odue != 0 then c.odue else c.due end"

    /** Which cards are due at all (a new card has no due day). */
    const val HAS_DUE_DAY = "c.type != 0 and c.queue in (2, 3, 4)"

    /** A due this big is a timestamp: a learning step, due by the clock, so today. */
    const val TIMESTAMP = 1_000_000_000L

    /** Only cards studied within this many days count as a leech. */
    const val ACTIVE_DAYS = 60

    /** A leech whose interval has grown to this many days is cured. */
    const val CURED_IVL = 21

    /**
     * SQL to add to a query's conditions for the decks and cards that count: (one for a query on cards as c,
     * one for a query on the review log). Only excluded decks and skipped cards in stage 1 (no deck forests).
     */
    fun filters(
        excluded: Set<Long>,
        skip: Set<Long>,
    ): Pair<String, String> {
        val out = excluded.joinToString(",")
        val cids = skip.joinToString(",")
        // a card borrowed by a filtered deck has its home deck in odid, which is what Anki's own deck: search follows
        val home = "coalesce(nullif(c.odid, 0), c.did)"
        val inDecks =
            (if (out.isNotEmpty()) " and $home not in ($out)" else "") +
                (if (cids.isNotEmpty()) " and c.id not in ($cids)" else "")
        val only =
            (if (out.isNotEmpty()) " and cid not in (select id from cards c where $home in ($out))" else "") +
                (if (cids.isNotEmpty()) " and cid not in ($cids)" else "")
        return inDecks to only
    }

    /**
     * The add-on's own deck: never study. Found by name; the backend registers the `unicase` collation the
     * name column is declared with, plain SQLite does not (the query then fails: logged, and none is left out).
     */
    fun phoneDecks(db: ForestDb): Set<Long> =
        quietly("the add-on's deck") { db.all("select id from decks where name = 'Memory Forest'").map { it[0].long() }.toSet() }

    /**
     * The cards of the note type "Memory Forest" now in the collection (the note that took the forest to a phone):
     * looking at the forest is not studying. ponytail: the add-on also remembers, per profile, the cards of a note
     * deleted or replaced since (their reviews stay in the log); kuma3 cannot, so those reviews count as the reviews
     * of deleted cards, as a user's own do. Upgrade: keep the ids in kuma3's preferences.
     */
    fun phoneCards(db: ForestDb): Set<Long> =
        quietly("the add-on's note cards") {
            db
                .all(
                    "select c.id from cards c join notes n on n.id = c.nid join notetypes t on t.id = n.mid where t.name = 'Memory Forest'",
                ).map { it[0].long() }
                .toSet()
        }

    private fun quietly(
        what: String,
        read: () -> Set<Long>,
    ): Set<Long> =
        try {
            read()
        } catch (e: Exception) {
            Timber.w(e, "Memory Forest: could not read %s: none left out", what)
            emptySet()
        }
}

/**
 * Reads what the forest counts, for one choice of what to leave out: the whole collection but the [excluded] decks
 * and the [skip] cards, nothing before [sinceMs] (0: all), suspended cards kept or not.
 *
 * The statements are the add-on's (study_log.py), cut in two where it pays: the days before today, kept between
 * builds in [ForestCache] (keyed by collection, day, card count and the past review log's last id and size), and
 * today's, read each time. Where a statement differs from the Python's it says so; the results are the same.
 */
class StudyReader(
    private val db: ForestDb,
    private val days: AnkiDays,
    private val excluded: Set<Long>,
    private val skip: Set<Long>,
    private val sinceMs: Long,
    private val suspended: Boolean,
) {
    private val cutoff = days.cutoff
    private val cutoffMs = cutoff * 1000
    private val todayMs = (cutoff - StudyLog.DAY_SECS) * 1000
    private val inDecks: String
    private val only: String

    init {
        val f = StudyLog.filters(excluded, skip)
        inDecks = f.first
        only = f.second
    }

    private val key: Any by lazy {
        // the past review log's newest id and size: a sync that brings in or takes out old reviews changes one of them.
        // (`count() where id < ?` walks 4M rows in 500 ms: the whole count, less today's rows, takes 30)
        val newestPast = db.scalar("select max(id) from revlog where id < ?", todayMs)
        val total = db.scalar("select count() from revlog").long()
        val pastCount = total - db.scalar("select count() from revlog where id >= ?", todayMs).long()
        listOf(db.id, cutoff, db.scalar("select count() from cards"), newestPast, pastCount, excluded, skip, sinceMs, suspended)
    }

    private fun <T : Any> past(
        name: String,
        read: () -> T,
    ): T = ForestCache.past(key, name, read)

    private fun sinceSql(ms: Long) = if (ms != 0L) " and id >= $ms" else ""

    /** The days' review counts and the ms they took (days ago -> n, ms), from [since] ms (0: all), as one statement reads both. */
    class Counts(
        val reviews: Map<Int, Long>,
        val ms: Map<Int, Long>,
    )

    private fun readCounts(
        range: String,
        since: Long,
        vararg args: Any,
    ): Counts {
        val reviews = HashMap<Int, Long>()
        val ms = HashMap<Int, Long>()
        db.query(
            "select (? - 1 - id / 1000) / ${StudyLog.DAY_SECS}, count(), sum(time) from revlog " +
                "where ${StudyLog.ANSWERED} and $range$only${sinceSql(since)} group by 1",
            cutoff,
            *args,
        ) { r ->
            reviews[r.long(0).toInt()] = r.long(1)
            ms[r.long(0).toInt()] = r.long(2)
        }
        return Counts(reviews, ms)
    }

    /** Review counts and times by day, from [since] ms (0: all); [newest] bounds today's rows (the log is read up to it). */
    fun dayCounts(
        since: Long,
        newest: Long = Long.MAX_VALUE,
    ): Counts {
        val old = past("counts:$since") { readCounts("id < ?", since, todayMs) }
        val now = readCounts("id >= ? and id < ? and id <= ?", since, todayMs, cutoffMs, newest)
        return Counts(old.reviews + now.reviews, old.ms + now.ms)
    }

    private fun readFirstLast(
        range: String,
        vararg args: Any,
    ): Map<Long, Pair<Long, Long>> {
        val out = HashMap<Long, Pair<Long, Long>>()
        // Not by the cid index: walking the whole table in order is about twice as fast (the add-on's measure)
        db.query(
            "select cid, min(id), max(id) from revlog not indexed where ${StudyLog.TREE_ANSWER} and $range$only group by cid",
            *args,
        ) { r -> out[r.long(0)] = r.long(1) to r.long(2) }
        return out
    }

    /**
     * Fetch the rows: cards and the review log. With [sinceMs] no card first studied before it counts (its
     * tree would stand before the forest begins).
     */
    fun loadRows(): Rows {
        val cards = ArrayList<CardRow>()
        db.query(
            "select c.id, c.type, c.queue, c.ivl, c.data from cards c " +
                "where c.type != 0${if (suspended) "" else " and c.queue != -1"}$inDecks",
        ) { r -> cards.add(CardRow.of(r.long(0), r.long(1).toInt(), r.long(2).toInt(), r.long(3).toInt(), r.string(4) ?: "")) }
        val newest = (db.scalar("select max(id) from revlog") as Number?)?.toLong() ?: 0L
        // up to `newest` only: a review made meanwhile is added next time, not counted twice
        val firstLast =
            FirstLast(
                past("firstLast") { readFirstLast("id < ?", todayMs) },
                readFirstLast("id >= ? and id <= ?", todayMs, newest),
            )
        val counts = dayCounts(sinceMs, newest)
        val dayReviews = counts.reviews
        val kept = if (sinceMs != 0L) cards.filter { (firstLast[it.cid]?.first ?: it.cid) >= sinceMs } else cards
        val lapseSinceMs = (cutoff - StudyLog.LAPSE_WINDOW_DAYS * StudyLog.DAY_SECS) * 1000
        val recentLapses =
            db
                // (Python: without `not indexed`: the planner scans ix_revlog_cid, 300 ms on 4M rows; by the id range it takes 0)
                .all(
                    "select distinct cid from revlog not indexed where type = 1 and ease = 1 and id > ?$only${sinceSql(sinceMs)}",
                    lapseSinceMs,
                ).map { it[0].long() }
                .toSet()
        // leeches only count among cards studied lately
        val activeMs = (cutoff - StudyLog.ACTIVE_DAYS * StudyLog.DAY_SECS) * 1000
        val leeches =
            db
                .all(
                    "select c.id from cards c join notes n on n.id = c.nid where lower(n.tags) like '% leech %' " +
                        "and c.ivl < ${StudyLog.CURED_IVL}$inDecks",
                ).map { it[0].long() }
                .toSet() intersect firstLast.lastSince(activeMs)
        return Rows(
            cards = kept,
            firstLast = firstLast,
            recentLapses = recentLapses,
            reviewDays = dayReviews.keys,
            totalReviews = dayReviews.values.sum(),
            todayReviews = dayReviews[0] ?: 0L,
            leeches = leeches,
            dayReviews = dayReviews,
            dayTime = counts.ms.mapValues { it.value / 1000 },
        )
    }

    private fun readAnswerTimes(
        range: String,
        vararg args: Any,
    ): Map<Int, Double> {
        val answers =
            "select (? - 1 - id / 1000) / ${StudyLog.DAY_SECS} as ago, time from revlog where ${StudyLog.ANSWERED} and $range$only"
        val ranked =
            "select ago, time, row_number() over (partition by ago order by time) as r, " +
                "count() over (partition by ago) as n from ($answers)"
        val out = HashMap<Int, Double>()
        db.query("select ago, avg(time) from ($ranked) where r in ((n + 1) / 2, (n + 2) / 2) group by ago", cutoff, *args) { r ->
            out[r.long(0).toInt()] = r.double(1) / 1000
        }
        return out
    }

    /** {days ago: median seconds} per answer (Pace); the database takes each day's median: the past days once, today's each time. */
    fun answerTimes(): Map<Int, Double> =
        past("answerTimes") { readAnswerTimes("id < ?", todayMs) } + readAnswerTimes("id >= ? and id < ?", todayMs, cutoffMs)

    /** {days ago: (cards reviewed that day since deleted, cards it reviewed)}, for the days with any deleted. */
    fun deletedCards(): Map<Int, Pair<Int, Int>> =
        past("deleted") {
            val out = HashMap<Int, Pair<Int, Int>>()
            db.query(
                "select (? - 1 - id / 1000) / ${StudyLog.DAY_SECS}, " +
                    "count(distinct case when cid not in (select id from cards) then cid end) as gone, " +
                    "count(distinct cid) from revlog where ${StudyLog.ANSWERED} and id < ?$only group by 1 having gone > 0",
                cutoff,
                cutoffMs,
            ) { r -> out[r.long(0).toInt()] = r.long(1).toInt() to r.long(2).toInt() }
            out
        }

    /**
     * The days with no review and nothing due, as [oldest, newest] runs of `ago`, the oldest run first: days
     * a streak passes over. Worked out from the review log alone: each answer sets when its card falls due, and
     * the card is due from then until its next answer, or on to today while it is in learning or review. A card
     * suspended, buried or deleted since is due until the next day studied.
     *
     * The Python reads the whole log, today's answers too, at every build. Here the past is read once a day (as the
     * Python's own `remembered` keeps it) and today's answers only do two things to it: end a card's span at day 1
     * instead of day 0, and make day 0 a studied day. So today's runs are the past's, with day 0 taken out if today
     * has a review.
     */
    fun freeDays(): List<IntArray> {
        val runs = past("free") { readFreeDays() }
        val studiedToday =
            db
                .scalar("select exists (select 1 from revlog where ${StudyLog.ANSWERED} and id >= ? and id < ?$only)", todayMs, cutoffMs)
                .long() == 1L
        if (!studiedToday) return runs
        return runs.mapNotNull { (older, newer) ->
            if (newer != 0) {
                intArrayOf(older, newer)
            } else if (older == 0) {
                null
            } else {
                intArrayOf(older, 1)
            }
        }
    }

    @Suppress("LongMethod")
    private fun readFreeDays(): List<IntArray> {
        // each answer's day, the day it set the card due on, and the card's next answer's day (all as days ago)
        val day = "(($cutoff - 1 - id / 1000) / ${StudyLog.DAY_SECS})"
        val spans =
            "select cid, $day as d, case when ivl > 0 then $day - ivl " +
                "when ivl < 0 then ($cutoff - 1 - id / 1000 + ivl) / ${StudyLog.DAY_SECS} end as due_on, " +
                "lead($day) over (partition by cid order by id) as next from revlog not indexed " +
                "where id < $todayMs and not ${StudyLog.PREVIEW}$only"
        val oldest =
            db
                .scalar("select max($day) from revlog where id < ? and not ${StudyLog.PREVIEW}$only", todayMs)
                ?.int() ?: return emptyList()
        val studied =
            db
                .all("select distinct $day from revlog where ${StudyLog.ANSWERED} and id < ?$only", todayMs)
                .map { it[0].int() }
                .toSet()
        val ranges =
            "select min(due_on, $oldest) as older, case when next is not null then next + 1 " +
                "when cid in (select id from cards where queue in (1, 2, 3)) then 0 else -1 end as newer from ($spans) " +
                "where due_on is not null"
        val due = IntArray(oldest + 2)
        val after = studied.sorted()
        for (row in db.all("select older, newer, count() from ($ranges) where older >= max(newer, 0) group by 1, 2")) {
            val older = row[0].int()
            var newer = row[1].int()
            val n = row[2].int()
            if (newer < 0) { // due until the first day studied on or after its due day
                val at = after.binarySearch(older).let { if (it >= 0) it + 1 else -it - 1 } // bisect_right
                newer = if (at > 0) after[at - 1] + 1 else 0
                if (newer > older) continue
            }
            due[newer] += n
            due[older + 1] -= n
        }
        val runs = ArrayList<IntArray>()
        var level = 0
        for (d in 0..oldest) {
            level += due[d]
            if (d !in studied && level <= 0) {
                if (runs.isNotEmpty() && runs.last()[0] == d - 1) runs.last()[0] = d else runs.add(intArrayOf(d, d))
            }
        }
        return runs.reversed()
    }

    /** How many cards fall due on each of the [count] days from today (today first); overdue and learning count as today's. */
    fun due(
        today: Int,
        count: Int,
    ): List<Int> {
        val out = IntArray(count)
        val sql =
            "select c.queue, ${StudyLog.HOME_DUE}, count() from cards c where c.type != 0 and c.queue in (1, 2, 3, 4)$inDecks group by 1, 2"
        db.query(sql) { r ->
            val due = r.long(1)
            // learning is due by the clock: today
            val ahead = if (r.long(0) == 1L || due >= StudyLog.TIMESTAMP) 0 else max(0L, due - today).toInt()
            if (ahead < count) out[ahead] += r.long(2).toInt()
        }
        return out.toList()
    }

    /** (how many reviews are overdue, the review counts of the days studied among the [back] before today). */
    fun backlog(
        today: Int,
        back: Int,
    ): Pair<Int, List<Int>> {
        val overdue =
            db.scalar("select count() from cards c where ${StudyLog.HAS_DUE_DAY} and (${StudyLog.HOME_DUE}) < ?$inDecks", today)?.int() ?: 0
        val counts =
            db
                .all(
                    "select (? - 1 - id / 1000) / ${StudyLog.DAY_SECS}, count() from revlog " +
                        "where ${StudyLog.ANSWERED} and id >= ? and id < ?$only group by 1",
                    cutoff,
                    (cutoff - (back + 1) * StudyLog.DAY_SECS) * 1000,
                    (cutoff - StudyLog.DAY_SECS) * 1000,
                ).map { it[1].int() }
        return overdue to counts
    }

    /** The leeches cured within the last [back] days and still cured, by the day of the tree each belongs to: {ago: how many}. */
    fun cured(back: Int): Map<Int, Int> {
        val since = (cutoff - back * StudyLog.DAY_SECS) * 1000
        val out = HashMap<Int, Int>()
        db.query(
            "select c.id, (select min(r.id) from revlog r where r.cid = c.id and ${StudyLog.TREE_ANSWER_R}) " +
                "from cards c join notes n on n.id = c.nid " +
                "where lower(n.tags) like '% leech %' and c.queue != -1 and c.ivl >= ${StudyLog.CURED_IVL}$inDecks " +
                "and exists (select 1 from revlog r where r.cid = c.id and r.ivl >= ${StudyLog.CURED_IVL} " +
                "and r.lastIvl < ${StudyLog.CURED_IVL} and r.id >= ?)",
            since,
        ) { r ->
            if (!r.isNull(1)) {
                val ago = days.ago(r.long(1) / 1000.0)
                if (ago >= 0) out[ago] = (out[ago] ?: 0) + 1
            }
        }
        return out
    }
}
