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

data class PastKey(
    val format: Int,
    val addon: String,
    val crt: Long,
    val scm: Long,
    val sinceMs: Long,
    val excluded: Set<Long>,
    val skip: Set<Long>,
)

class FreeBase(
    val oldest: Int?,
    val studied: HashSet<Int>,
    val ranges: HashMap<Long, Int>,
    val last: HashMap<Long, Int>,
)

class FreeState(
    val cutoff: Long,
    val cards: Long,
    val idSum: Long,
    val runs: List<IntArray>,
)

class PastState(
    val key: PastKey,
    val cutoff: Long,
    val newest: Long,
    val count: Long,
    val firstLast: HashMap<Long, Pair<Long, Long>>,
    val counts: HashMap<Int, LongArray>,
    val record: HashMap<Int, LongArray>?,
    val answers: HashMap<Int, Double>,
    var gone: Set<Long>,
    var deleted: HashMap<Int, IntArray>,
    val freeBase: FreeBase,
    var free: FreeState? = null,
)

object PastStore {
    const val FORMAT = 3

    const val MAX_DAYS = 100_000
    const val ADDON = "1.7.0"
    private const val MAGIC = 0x4B464F52
    private const val DAY_SECS = 86400L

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

    @Suppress("LongMethod")
    fun read(file: File): PastState? {
        if (!file.isFile) return null
        return try {
            val size = file.length()
            DataInputStream(BufferedInputStream(file.inputStream(), 1 shl 16)).use { i ->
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
