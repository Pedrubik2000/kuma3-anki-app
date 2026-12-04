// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: study_log.py (its ReviewLog / AnswerTimes caches, kept in a file)

package com.ichi2.anki.forest.data

import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * What decides whether a kept [PastState] is still the same question: the file's format and the add-on's version,
 * the collection's creation time, and what is left out or started after. Days are absolute day numbers (the day
 * cutoff's `floorDiv(86400)` less the days ago), so they stay right as the days go by.
 */
data class PastKey(
    val format: Int,
    val addon: String,
    val crt: Long,
    /** the schema-modified time: a full sync download keeps the path and `crt` but changes it */
    val scm: Long,
    val sinceMs: Long,
    val excluded: Set<Long>,
    val skip: Set<Long>,
)

/**
 * What the free-days runs are worked out from, as absolute days: each card's answers set when it falls due and the
 * card is due until its next answer (study_log.load_free_days). The ranges of the answers that have a next one are
 * final and counted in [ranges] (key: [PastStore.pack] of their older and newer day); the last answer of each card
 * still waits for its next, in [last] (cid -> the day it set the card due on). [studied] are the days with a
 * review and [oldest] the day of the first answer (null: no answers).
 */
class FreeBase(
    val oldest: Int?,
    val studied: HashSet<Int>,
    val ranges: HashMap<Long, Int>,
    val last: HashMap<Long, Int>,
)

/**
 * The free-days runs worked out at [cutoff] for the cards in learning or review ([cards] of them, their ids adding up to
 * [idSum]): as days ago then, so only good that day. Kept in memory only; it is cheap to put together again.
 */
class FreeState(
    val cutoff: Long,
    val cards: Long,
    val idSum: Long,
    val runs: List<IntArray>,
)

/**
 * Everything computed from the days before the day of [cutoff] (the review log before `(cutoff - 86400) * 1000`):
 * read once, kept in memory and in a file, and extended a day at a time (see [StudyReader]). Valid while the
 * review log before that moment is untouched: [newest] and [count] are its last id and size when this was made.
 */
class PastState(
    val key: PastKey,
    val cutoff: Long,
    val newest: Long,
    val count: Long,
    /** cid -> (first, last) review id */
    val firstLast: HashMap<Long, Pair<Long, Long>>,
    /** absolute day -> (reviews, ms), from the key's start date */
    val counts: HashMap<Int, LongArray>,
    /** the same from the very first review, only kept when the key has a start date */
    val record: HashMap<Int, LongArray>?,
    /** absolute day -> median seconds an answer took */
    val answers: HashMap<Int, Double>,
    /** the cards of the log that are gone (what the `deleted` days were worked out for) */
    var gone: Set<Long>,
    /** absolute day -> (cards since deleted, cards reviewed) */
    var deleted: HashMap<Int, IntArray>,
    val freeBase: FreeBase,
    var free: FreeState? = null,
)

/** The file a [PastState] is kept in: a stream of numbers, written whole to a temporary file and moved into place. */
object PastStore {
    const val FORMAT = 3

    /** No day in a file is further from the file's own day than this (273 years): a value outside it is a damaged file. */
    const val MAX_DAYS = 100_000
    const val ADDON = "1.7.0"
    private const val MAGIC = 0x4B464F52 // "KFOR"
    private const val DAY_SECS = 86400L

    /** The file of a collection (by its path) in [dir]. */
    fun fileFor(
        dir: File,
        path: String,
    ): File {
        val hash =
            MessageDigest
                .getInstance("SHA-1")
                .digest(path.toByteArray())
                .take(8)
                .joinToString("") { "%02x".format(it) }
        return File(dir, "forest-$hash.bin")
    }

    fun write(
        file: File,
        s: PastState,
    ) {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            DataOutputStream(BufferedOutputStream(tmp.outputStream(), 1 shl 16)).use { o ->
                o.writeInt(MAGIC)
                o.writeInt(s.key.format)
                o.writeUTF(s.key.addon)
                o.writeLong(s.key.crt)
                o.writeLong(s.key.scm)
                o.writeLong(s.key.sinceMs)
                longs(o, s.key.excluded)
                longs(o, s.key.skip)
                o.writeLong(s.cutoff)
                o.writeLong(s.newest)
                o.writeLong(s.count)
                o.writeInt(s.firstLast.size)
                for ((cid, v) in s.firstLast) {
                    o.writeLong(cid)
                    o.writeLong(v.first)
                    o.writeLong(v.second)
                }
                counts(o, s.counts)
                o.writeBoolean(s.record != null)
                s.record?.let { counts(o, it) }
                o.writeInt(s.answers.size)
                for ((day, v) in s.answers) {
                    o.writeInt(day)
                    o.writeDouble(v)
                }
                longs(o, s.gone)
                o.writeInt(s.deleted.size)
                for ((day, v) in s.deleted) {
                    o.writeInt(day)
                    o.writeInt(v[0])
                    o.writeInt(v[1])
                }
                val fb = s.freeBase
                o.writeBoolean(fb.oldest != null)
                o.writeInt(fb.oldest ?: 0)
                o.writeInt(fb.studied.size)
                for (day in fb.studied.sorted()) o.writeInt(day)
                o.writeInt(fb.ranges.size)
                for ((k, n) in fb.ranges) {
                    o.writeLong(k)
                    o.writeInt(n)
                }
                o.writeInt(fb.last.size)
                for ((cid, due) in fb.last) {
                    o.writeLong(cid)
                    o.writeInt(due)
                }
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            // the files of other collection paths (an old profile, a moved collection) and of an interrupted write are no use
            file.parentFile?.listFiles()?.forEach { other ->
                if (other != file && other.name.startsWith("forest-") && (other.name.endsWith(".bin") || other.name.endsWith(".tmp"))) {
                    other.delete()
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Memory Forest: could not keep the past days in %s", file)
            File(file.path + ".tmp").delete()
        }
    }

    /** The state in [file], or null where there is none or it cannot be read (logged, never thrown): every value is checked. */
    @Suppress("LongMethod")
    fun read(file: File): PastState? {
        if (!file.isFile) return null
        return try {
            val size = file.length()
            DataInputStream(BufferedInputStream(file.inputStream(), 1 shl 16)).use { i ->
                // a count that cannot fit the file is a foreign or broken file: refuse it before allocating anything
                fun count(each: Int): Int = i.readInt().also { require(it >= 0 && it.toLong() * each <= size) { "count $it" } }
                require(i.readInt() == MAGIC) { "not a forest file" }
                val format = i.readInt()
                require(format == FORMAT) { "format $format" }
                val addon = i.readUTF()
                val crt = i.readLong()
                val scm = i.readLong()
                val sinceMs = i.readLong()
                require(crt >= 0 && scm >= 0 && sinceMs >= 0) { "key" }
                val key = PastKey(format, addon, crt, scm, sinceMs, readLongs(i, ::count), readLongs(i, ::count))
                val cutoff = i.readLong()
                require(cutoff > 0) { "cutoff $cutoff" }
                val base = cutoff.floorDiv(DAY_SECS)

                // a day (absolute) of the file: within MAX_DAYS before its own day, and not after the day before it (or `ahead` more)
                fun day(
                    v: Int,
                    ahead: Int = -1,
                ): Int = v.also { require(v.toLong() in (base - MAX_DAYS)..(base + ahead)) { "day $v" } }
                val newest = i.readLong()
                val total = i.readLong()
                require(newest >= 0 && total >= 0) { "stamp" }
                val firstLast = HashMap<Long, Pair<Long, Long>>()
                repeat(count(24)) {
                    val cid = i.readLong()
                    val first = i.readLong()
                    val last = i.readLong()
                    require(cid > 0 && first > 0 && last >= first) { "card $cid" }
                    firstLast[cid] = first to last
                }
                val counts = readCounts(i, ::count, ::day)
                val record = if (i.readBoolean()) readCounts(i, ::count, ::day) else null
                val answers = HashMap<Int, Double>()
                repeat(count(12)) {
                    val d = day(i.readInt())
                    val v = i.readDouble()
                    require(v.isFinite() && v >= 0) { "answer time $v" }
                    answers[d] = v
                }
                val gone = readLongs(i, ::count)
                val deleted = HashMap<Int, IntArray>()
                repeat(count(12)) {
                    val d = day(i.readInt())
                    val a = i.readInt()
                    val b = i.readInt()
                    require(a >= 0 && b >= a) { "deleted $a of $b" }
                    deleted[d] = intArrayOf(a, b)
                }
                val hasOldest = i.readBoolean()
                val oldestDay = i.readInt()
                if (hasOldest) day(oldestDay)
                val studied = HashSet<Int>()
                repeat(count(4)) { studied.add(day(i.readInt())) }
                val ranges = HashMap<Long, Int>()
                repeat(count(12)) {
                    val k = i.readLong()
                    val n = i.readInt()
                    val older = day((k shr 32).toInt(), MAX_DAYS)
                    val newer = day((k and 0xffffffffL).toInt(), MAX_DAYS)
                    require(older <= newer && n >= 1) { "range $older-$newer" }
                    ranges[k] = n
                }
                val last = HashMap<Long, Int>()
                repeat(count(12)) {
                    val cid = i.readLong()
                    require(cid > 0) { "card $cid" }
                    last[cid] = day(i.readInt(), MAX_DAYS)
                }
                require(i.read() == -1) { "trailing bytes" }
                PastState(
                    key,
                    cutoff,
                    newest,
                    total,
                    firstLast,
                    counts,
                    record,
                    answers,
                    gone,
                    deleted,
                    FreeBase(if (hasOldest) oldestDay else null, studied, ranges, last),
                )
            }
        } catch (e: Exception) {
            Timber.w(e, "Memory Forest: ignoring the file of past days %s", file)
            null
        }
    }

    /** A range of the free-days (its older and newer absolute days) as the one key it is counted under. */
    fun pack(
        older: Int,
        newer: Int,
    ): Long = (older.toLong() shl 32) or (newer.toLong() and 0xffffffffL)

    private fun longs(
        o: DataOutputStream,
        set: Set<Long>,
    ) {
        o.writeInt(set.size)
        for (v in set.sorted()) o.writeLong(v)
    }

    private fun readLongs(
        i: DataInputStream,
        count: (Int) -> Int,
    ): Set<Long> {
        val n = count(8)
        val out = HashSet<Long>()
        repeat(n) { out.add(i.readLong().also { id -> require(id > 0) { "id $id" } }) }
        return out
    }

    private fun counts(
        o: DataOutputStream,
        m: Map<Int, LongArray>,
    ) {
        o.writeInt(m.size)
        for ((day, v) in m) {
            o.writeInt(day)
            o.writeLong(v[0])
            o.writeLong(v[1])
        }
    }

    private fun readCounts(
        i: DataInputStream,
        count: (Int) -> Int,
        day: (Int, Int) -> Int,
    ): HashMap<Int, LongArray> {
        val out = HashMap<Int, LongArray>()
        repeat(count(20)) {
            val d = day(i.readInt(), -1)
            val n = i.readLong()
            val ms = i.readLong()
            require(n >= 0 && ms >= 0) { "counts $n, $ms" }
            out[d] = longArrayOf(n, ms)
        }
        return out
    }
}
