// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: study_log.py

package com.ichi2.anki.forest.data

import timber.log.Timber
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.CancellationException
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

    /** Where the collection is on disk, to name the file its past days are kept in; null where there is none. */
    val path: String? get() = null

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
 * The [PastState] of the last build, kept in memory (one collection at a time): the next build of the day, or of the
 * next, extends it. The file it is also kept in is [PastStore]'s.
 */
object ForestCache {
    private var held: Pair<Any, PastState>? = null

    @Synchronized
    fun clear() {
        held = null
    }

    @Synchronized
    fun state(id: Any): PastState? = held?.takeIf { it.first == id }?.second

    @Synchronized
    fun keep(
        id: Any,
        state: PastState,
    ) {
        held = id to state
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
 * and the [skip] cards, nothing before [sinceMs] (0: all), suspended cards kept or not. With [keepEarlier] the trees and
 * the counts from before [sinceMs] stay (the add-on's "Keep the trees from before it": study_log.load_rows with no `since`):
 * only the state's key has the start date, so the file made for it serves both settings, with no rebuild when it is switched
 * (the state holds the counts from the start date and the whole record both).
 *
 * The statements are the add-on's (study_log.py), cut in two where it pays: the days before today, a [PastState]
 * kept in memory and (with a [store] directory) in a file, and today's, read each time. A state made on an earlier
 * day is extended by reading only the days since (a range of ids), so a rebuild costs a few milliseconds and a new day
 * about a day's rows; it is thrown away, and everything read afresh, if the review log before its boundary is no
 * longer the one it was made from (a sync, a deletion), or its key or the day's alignment changed. Where a
 * statement differs from the Python's it says so; the results are the same.
 */
class StudyReader(
    private val db: ForestDb,
    private val days: AnkiDays,
    private val excluded: Set<Long>,
    private val skip: Set<Long>,
    private val sinceMs: Long,
    private val suspended: Boolean,
    private val store: File? = null,
    private val keepEarlier: Boolean = false,
) {
    private val cutoff = days.cutoff
    private val cutoffMs = cutoff * 1000
    private val todayMs = (cutoff - StudyLog.DAY_SECS) * 1000
    private val inDecks: String
    private val only: String

    /** Days ago <-> the absolute day number a [PastState] keeps (the same whatever day it is read on). */
    private val base = cutoff.floorDiv(StudyLog.DAY_SECS)

    init {
        val f = StudyLog.filters(excluded, skip)
        inDecks = f.first
        only = f.second
    }

    private fun absDay(ago: Int) = (base - ago).toInt()

    private fun agoOf(abs: Int) = (base - abs).toInt()

    private val key: PastKey by lazy {

        fun col(field: String): Long =
            try {
                db.scalar("select $field from col").long()
            } catch (e: Exception) {
                Timber.d(e, "Memory Forest: no %s of the collection", field)
                0L
            }
        PastKey(PastStore.FORMAT, PastStore.ADDON, col("crt"), col("scm"), sinceMs, excluded, skip)
    }

    /** The past review log's newest id and size before [boundaryMs]: a sync or a deletion changes one of them. */
    private fun stampOf(boundaryMs: Long): Pair<Long, Long> {
        val newest = db.scalar("select max(id) from revlog where id < ?", boundaryMs)?.long() ?: 0L
        // (`count() where id < ?` walks 4M rows in 500 ms: the whole count, less the rows from then on, takes 30)
        val total = db.scalar("select count() from revlog").long()
        return newest to total - db.scalar("select count() from revlog where id >= ?", boundaryMs).long()
    }

    private fun usable(s: PastState?): Boolean =
        s != null &&
            s.key == key &&
            cutoff >= s.cutoff &&
            (cutoff - s.cutoff) % StudyLog.DAY_SECS == 0L &&
            stampOf((s.cutoff - StudyLog.DAY_SECS) * 1000) == (s.newest to s.count)

    private val state: PastState by lazy { pastState() }

    private fun pastState(): PastState {
        val file = store?.let { dir -> db.path?.let { PastStore.fileFor(dir, it) } }
        var held = ForestCache.state(db.id)
        var from = held?.takeIf { usable(it) }
        if (from == null) {
            // one state in memory at a time: let go of the old one before the file is read or everything is read again
            held = null
            ForestCache.clear()
            if (file != null) from = PastStore.read(file)?.takeIf { usable(it) }
        }
        return try {
            pastStateFrom(from, held, file)
        } catch (e: Throwable) {
            if (from != null) {
                // `from` may be half extended: never keep it; and a file that made a build fail is never read again
                ForestCache.clear()
                if (e !is CancellationException) file?.delete()
            }
            throw e
        }
    }

    private fun pastStateFrom(
        from: PastState?,
        held: PastState?,
        file: File?,
    ): PastState {
        var changed = from == null || from.cutoff != cutoff
        val s =
            when {
                from == null -> fresh()
                from.cutoff == cutoff -> from
                else -> extended(from)
            }
        changed = refreshDeleted(s, from?.cutoff) || changed
        refreshFree(s) // (kept in memory only: no reason to write the file)
        if (s !== held) ForestCache.keep(db.id, s)
        if (changed && file != null) PastStore.write(file, s)
        return s
    }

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
    ): HashMap<Int, LongArray> {
        val out = HashMap<Int, LongArray>()
        db.query(
            "select (? - 1 - id / 1000) / ${StudyLog.DAY_SECS}, count(), sum(time) from revlog " +
                "where ${StudyLog.ANSWERED} and $range$only${sinceSql(since)} group by 1",
            cutoff,
            *args,
        ) { r -> out[absDay(r.long(0).toInt())] = longArrayOf(r.long(1), r.long(2)) }
        return out
    }

    private fun readFirstLast(
        range: String,
        vararg args: Any,
    ): HashMap<Long, Pair<Long, Long>> {
        val out = HashMap<Long, Pair<Long, Long>>()
        // Not by the cid index: walking the whole table in order is about twice as fast (the add-on's measure)
        db.query(
            "select cid, min(id), max(id) from revlog not indexed where ${StudyLog.TREE_ANSWER} and $range$only group by cid",
            *args,
        ) { r -> out[r.long(0)] = r.long(1) to r.long(2) }
        return out
    }

    private fun readAnswerTimes(
        range: String,
        vararg args: Any,
    ): HashMap<Int, Double> {
        val answers =
            "select (? - 1 - id / 1000) / ${StudyLog.DAY_SECS} as ago, time from revlog where ${StudyLog.ANSWERED} and $range$only"
        val ranked =
            "select ago, time, row_number() over (partition by ago order by time) as r, " +
                "count() over (partition by ago) as n from ($answers)"
        val out = HashMap<Int, Double>()
        db.query("select ago, avg(time) from ($ranked) where r in ((n + 1) / 2, (n + 2) / 2) group by ago", cutoff, *args) { r ->
            out[absDay(r.long(0).toInt())] = r.double(1) / 1000
        }
        return out
    }

    private fun readDeleted(
        range: String,
        vararg args: Any,
    ): HashMap<Int, IntArray> {
        val out = HashMap<Int, IntArray>()
        db.query(
            "select (? - 1 - id / 1000) / ${StudyLog.DAY_SECS}, " +
                "count(distinct case when cid not in (select id from cards) then cid end) as gone, " +
                "count(distinct cid) from revlog where ${StudyLog.ANSWERED} and $range$only group by 1 having gone > 0",
            cutoff,
            *args,
        ) { r -> out[absDay(r.long(0).toInt())] = intArrayOf(r.long(1).toInt(), r.long(2).toInt()) }
        return out
    }

    /** Every day before today, read from the review log. */
    private fun fresh(): PastState {
        val stamp = stampOf(todayMs)
        return PastState(
            key = key,
            cutoff = cutoff,
            newest = stamp.first,
            count = stamp.second,
            firstLast = readFirstLast("id < ?", todayMs),
            counts = readCounts("id < ?", sinceMs, todayMs),
            record = if (sinceMs != 0L) readCounts("id < ?", 0L, todayMs) else null,
            answers = readAnswerTimes("id < ?", todayMs),
            gone = emptySet(),
            deleted = HashMap(),
            freeBase = freshFreeBase(),
        )
    }

    /** [from], a state of an earlier day, with the days since read and added: nothing of a past day changes once it is over. */
    private fun extended(from: PastState): PastState {
        // the stamp first: a sync between the stamp and the reads (each its own `withCol`) only makes the next build read it all
        val stamp = stampOf(todayMs)
        val fromMs = (from.cutoff - StudyLog.DAY_SECS) * 1000
        val range = "id >= ? and id < ?"
        for ((cid, v) in readFirstLast(range, fromMs, todayMs)) {
            val old = from.firstLast[cid]
            from.firstLast[cid] = if (old == null) v else minOf(old.first, v.first) to maxOf(old.second, v.second)
        }
        from.counts.putAll(readCounts(range, sinceMs, fromMs, todayMs))
        from.record?.putAll(readCounts(range, 0L, fromMs, todayMs))
        from.answers.putAll(readAnswerTimes(range, fromMs, todayMs))
        extendFreeBase(from.freeBase, fromMs)
        return PastState(
            from.key,
            cutoff,
            stamp.first,
            stamp.second,
            from.firstLast,
            from.counts,
            from.record,
            from.answers,
            from.gone,
            from.deleted,
            from.freeBase,
            from.free,
        )
    }

    /**
     * The days with cards since deleted: read for every day when the cards gone from the collection are not the ones
     * it was made for (`select distinct cid ... not in cards`: 35 ms on 4M reviews), else only for the days since
     * [sinceCutoff] (null: all). True if it changed.
     */
    private fun refreshDeleted(
        s: PastState,
        sinceCutoff: Long?,
    ): Boolean {
        val gone =
            db
                .all("select cid from (select distinct cid from revlog) where cid not in (select id from cards)")
                .map { it[0].long() }
                .toSet()
        if (gone == s.gone && sinceCutoff != null && sinceCutoff == s.cutoff) return false
        if (gone == s.gone && sinceCutoff != null) {
            s.deleted.putAll(readDeleted("id >= ? and id < ?", (sinceCutoff - StudyLog.DAY_SECS) * 1000, todayMs))
        } else {
            s.deleted = readDeleted("id < ?", todayMs)
        }
        s.gone = gone
        return true
    }

    /** The free-days runs of the state's day, put together again only if they are another day's or the cards that are due have changed. */
    private fun refreshFree(s: PastState) {
        // (the ids add up too: one card left and another come is the same count)
        val now = db.all("select count(), coalesce(sum(id % 1000000007), 0) from cards where queue in (1, 2, 3)")[0]
        val liveCount = now[0].long()
        val idSum = now[1].long()
        val kept = s.free
        if (kept != null && kept.cutoff == cutoff && kept.cards == liveCount && kept.idSum == idSum) return
        val live = HashSet<Long>()
        db.query("select id from cards where queue in (1, 2, 3)") { r -> live.add(r.long(0)) }
        s.free = FreeState(cutoff, liveCount, idSum, assembleFree(s.freeBase, live))
    }

    /** Review counts and times by day, from [since] ms (0: all); [newest] bounds today's rows (the log is read up to it). */
    fun dayCounts(
        since: Long,
        newest: Long = Long.MAX_VALUE,
    ): Counts {
        val old = if (since == sinceMs) state.counts else checkNotNull(state.record) { "no record kept" }
        val now = readCounts("id >= ? and id < ? and id <= ?", since, todayMs, cutoffMs, newest)
        val reviews = HashMap<Int, Long>()
        val ms = HashMap<Int, Long>()
        for (m in listOf(old, now)) {
            for ((abs, v) in m) {
                reviews[agoOf(abs)] = v[0]
                ms[agoOf(abs)] = v[1]
            }
        }
        return Counts(reviews, ms)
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
        val firstLast = FirstLast(state.firstLast, readFirstLast("id >= ? and id <= ?", todayMs, newest))
        val from = if (keepEarlier) 0L else sinceMs
        val counts = dayCounts(from, newest)
        val dayReviews = counts.reviews
        val kept = if (from != 0L) cards.filter { (firstLast[it.cid]?.first ?: it.cid) >= sinceMs } else cards
        val lapseSinceMs = (cutoff - StudyLog.LAPSE_WINDOW_DAYS * StudyLog.DAY_SECS) * 1000
        val recentLapses =
            db
                // (Python: without `not indexed`: the planner scans ix_revlog_cid, 300 ms on 4M rows; by the id range it takes 0)
                .all(
                    "select distinct cid from revlog not indexed where type = 1 and ease = 1 and id > ?$only${sinceSql(from)}",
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

    /** {days ago: median seconds} per answer (Pace); the database takes each day's median: the past days once, today's each time. */
    fun answerTimes(): Map<Int, Double> {
        val out = HashMap<Int, Double>()
        for ((abs, v) in state.answers) out[agoOf(abs)] = v
        for ((abs, v) in readAnswerTimes("id >= ? and id < ?", todayMs, cutoffMs)) out[agoOf(abs)] = v
        return out
    }

    /** {days ago: (cards reviewed that day since deleted, cards it reviewed)}, for the days with any deleted. */
    fun deletedCards(): Map<Int, Pair<Int, Int>> {
        val out = HashMap<Int, Pair<Int, Int>>()
        for (m in listOf(state.deleted, readDeleted("id >= ? and id < ?", todayMs, cutoffMs))) {
            for ((abs, v) in m) out[agoOf(abs)] = v[0] to v[1]
        }
        return out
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
        val runs = checkNotNull(state.free).runs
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

    private val day = "(($cutoff - 1 - id / 1000) / ${StudyLog.DAY_SECS})"

    private fun freshFreeBase(): FreeBase {
        // each answer's day, the day it set the card due on, and the card's next answer's day (all as days ago)
        val spans =
            "select cid, $day as d, case when ivl > 0 then $day - ivl " +
                "when ivl < 0 then ($cutoff - 1 - id / 1000 + ivl) / ${StudyLog.DAY_SECS} end as due_on, " +
                "lead($day) over (partition by cid order by id) as next from revlog not indexed " +
                "where id < $todayMs and not ${StudyLog.PREVIEW}$only"
        val oldest = db.scalar("select max($day) from revlog where id < ? and not ${StudyLog.PREVIEW}$only", todayMs)?.int()
        val studied = HashSet<Int>()
        db.query("select distinct $day from revlog where ${StudyLog.ANSWERED} and id < ?$only", todayMs) { r ->
            studied.add(absDay(r.long(0).toInt()))
        }
        val ranges = HashMap<Long, Int>()
        val last = HashMap<Long, Int>()
        // The Python adds each answer's range (due day to the day after the next answer, or on to today) in one statement
        // with `cid in (select id from cards where queue in (1, 2, 3))` for the last answers. Here the ranges of the answers
        // with a next one (final, and only if the due day is not after it) are counted, and the last answer of each card
        // is kept apart, to be put together with the cards that are due now (assembleFree).
        db.query(
            "select lc, a, b, count() from (select case when next is null then cid end as lc, due_on as a, " +
                "case when next is not null then next + 1 end as b from ($spans) " +
                "where due_on is not null and (next is null or due_on >= next + 1)) group by lc, a, b",
        ) { r ->
            if (r.isNull(0)) {
                ranges[PastStore.pack(absDay(r.long(1).toInt()), absDay(r.long(2).toInt()))] = r.long(3).toInt()
            } else {
                last[r.long(0)] = absDay(r.long(1).toInt())
            }
        }
        return FreeBase(oldest?.let { absDay(it) }, studied, ranges, last)
    }

    /** One answer of a card in the days being added: the day it set the card due on, as an absolute day, or null. */
    private class Answer(
        val day: Int,
        val due: Int?,
    )

    /** [fb] with the answers from [fromMs] to today in it: each card's old last answer meets its first new one. */
    private fun extendFreeBase(
        fb: FreeBase,
        fromMs: Long,
    ) {
        db.query("select distinct $day from revlog where ${StudyLog.ANSWERED} and id >= ? and id < ?$only", fromMs, todayMs) { r ->
            fb.studied.add(absDay(r.long(0).toInt()))
        }

        fun add(
            older: Int,
            newer: Int,
        ) {
            val k = PastStore.pack(older, newer)
            fb.ranges[k] = (fb.ranges[k] ?: 0) + 1
        }

        fun flush(
            cid: Long,
            answers: List<Answer>,
        ) {
            val before = fb.last[cid]
            // (a range counts from the due day to the day after the next answer, if the due day is not after it)
            if (before != null && before <= answers[0].day - 1) add(before, answers[0].day - 1)
            for (i in 0 until answers.size - 1) {
                val due = answers[i].due
                if (due != null && due <= answers[i + 1].day - 1) add(due, answers[i + 1].day - 1)
            }
            val due = answers.last().due
            if (due != null) fb.last[cid] = due else fb.last.remove(cid)
        }
        var cid = 0L
        var answers = ArrayList<Answer>()
        db.query(
            "select cid, id, ivl from revlog where id >= ? and id < ? and not ${StudyLog.PREVIEW}$only order by cid, id",
            fromMs,
            todayMs,
        ) { r ->
            if (r.long(0) != cid && answers.isNotEmpty()) {
                flush(cid, answers)
                answers = ArrayList()
            }
            cid = r.long(0)
            val seconds = r.long(1) / 1000
            val dayAgo = (cutoff - 1 - seconds) / StudyLog.DAY_SECS
            val ivl = r.long(2)
            val dueAgo =
                when {
                    ivl > 0 -> dayAgo - ivl
                    ivl < 0 -> (cutoff - 1 - seconds + ivl) / StudyLog.DAY_SECS
                    else -> null
                }
            answers.add(Answer(absDay(dayAgo.toInt()), dueAgo?.let { absDay(it.toInt()) }))
        }
        if (answers.isNotEmpty()) flush(cid, answers)
    }

    /**
     * The days with no review and nothing due, as [oldest, newest] runs of `ago`, the oldest run first: the Python's
     * sweep over what [freshFreeBase] and [extendFreeBase] keep, with [live], the cards in learning or review now.
     */
    private fun assembleFree(
        fb: FreeBase,
        live: Set<Long>,
    ): List<IntArray> {
        val oldestAbs = fb.oldest ?: return emptyList()
        val oldest = agoOf(oldestAbs)
        check(oldest in 0..2 * PastStore.MAX_DAYS) { "the oldest day, $oldest days ago, is not believable" }
        val due = IntArray(oldest + 2)
        for ((k, n) in fb.ranges) {
            due[agoOf((k and 0xffffffffL).toInt())] += n
            due[agoOf((k shr 32).toInt()) + 1] -= n
        }
        val studied = fb.studied.map { agoOf(it) }
        val after = studied.sorted()
        for ((cid, dueAbs) in fb.last) {
            val older = agoOf(dueAbs)
            var newer = if (cid in live) 0 else -1
            if (older < max(newer, 0)) continue
            if (newer < 0) { // due until the first day studied on or after its due day
                val at = after.binarySearch(older).let { if (it >= 0) it + 1 else -it - 1 } // bisect_right
                newer = if (at > 0) after[at - 1] + 1 else 0
                if (newer > older) continue
            }
            due[newer] += 1
            due[older + 1] -= 1
        }
        val studiedSet = studied.toSet()
        val runs = ArrayList<IntArray>()
        var level = 0
        for (d in 0..oldest) {
            level += due[d]
            if (d !in studiedSet && level <= 0) {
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

    /** Whether any new card is left to learn (suspended ones aside): with none, reviewing alone is no stagnation. */
    fun hasNewCards(): Boolean =
        (db.scalar("select exists (select 1 from cards c where c.type = 0 and c.queue != -1$inDecks)")?.long() ?: 0L) != 0L
}
