// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.data.FreeBase
import com.ichi2.anki.forest.data.PastKey
import com.ichi2.anki.forest.data.PastState
import com.ichi2.anki.forest.data.PastStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The file the past days are kept in: written whole, read back the same, and refused when it is not that file. */
class PastStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val cutoff = 1_792_648_800L

    /** The file's own day: every day in it is counted from here. */
    private val base = (cutoff / 86_400).toInt()

    private fun key() =
        PastKey(PastStore.FORMAT, PastStore.ADDON, 1_570_438_800L, 1_700_000_000L, 1_700_000_000_000L, setOf(5L, 9L), setOf(77L))

    private fun freeBase(
        oldest: Int? = base - 2000,
        ranges: HashMap<Long, Int> = hashMapOf(PastStore.pack(base - 900, base - 800) to 3),
    ) = FreeBase(oldest, hashSetOf(base - 5, base - 4), ranges, hashMapOf(11L to base + 20))

    private fun sample(
        freeBase: FreeBase = freeBase(),
        counts: HashMap<Int, LongArray> = hashMapOf(base - 5 to longArrayOf(42, 12_345), base - 4 to longArrayOf(7, 800)),
        answers: HashMap<Int, Double> = hashMapOf(base - 5 to 8.5, base - 4 to 0.0),
        firstLast: HashMap<Long, Pair<Long, Long>> = hashMapOf(11L to (100L to 900L), 12L to (200L to 200L)),
    ) = PastState(
        key = key(),
        cutoff = cutoff,
        newest = 1_792_562_399_999L,
        count = 4_173_084L,
        firstLast = firstLast,
        counts = counts,
        record = hashMapOf(base - 40 to longArrayOf(1, 2)),
        answers = answers,
        gone = setOf(31L, 32L),
        deleted = hashMapOf(base - 5 to intArrayOf(1, 20)),
        freeBase = freeBase,
    )

    private fun file() = File(folder.root, "forest").also { it.mkdirs() }.let { File(it, "forest-0123456789abcdef.bin") }

    private fun refused(
        what: String,
        s: PastState,
    ) {
        val f = file()
        PastStore.write(f, s)
        assertNull(what, PastStore.read(f))
    }

    @Test
    fun aStateComesBackAsItWentOut() {
        val f = file()
        PastStore.write(f, sample())
        val back = PastStore.read(f)
        assertNotNull(back)
        val s = sample()
        back!!
        assertEquals(s.key, back.key)
        assertEquals(s.cutoff, back.cutoff)
        assertEquals(s.newest, back.newest)
        assertEquals(s.count, back.count)
        assertEquals(s.firstLast, back.firstLast)
        assertEquals(s.counts.keys, back.counts.keys)
        for ((day, v) in s.counts) assertArrayEquals(v, back.counts[day])
        assertArrayEquals(s.record!![base - 40], back.record!![base - 40])
        assertEquals(s.answers, back.answers)
        assertEquals(s.gone, back.gone)
        assertEquals(base - 2000, back.freeBase.oldest)
        assertEquals(s.freeBase.studied, back.freeBase.studied)
        assertEquals(s.freeBase.ranges, back.freeBase.ranges)
        assertEquals(s.freeBase.last, back.freeBase.last)
        assertArrayEquals(s.deleted[base - 5], back.deleted[base - 5])
        assertNull("the assembled runs are not kept", back.free)
        assertFalse(File(f.path + ".tmp").exists())
    }

    @Test
    fun aStateWithoutARecordOrAnyAnswerComesBackWithout() {
        val f = file()
        val s = sample()
        PastStore.write(
            f,
            PastState(
                s.key,
                s.cutoff,
                s.newest,
                s.count,
                s.firstLast,
                s.counts,
                null,
                s.answers,
                s.gone,
                s.deleted,
                freeBase(oldest = null),
            ),
        )
        val back = PastStore.read(f)!!
        assertNull(back.record)
        assertNull(back.freeBase.oldest)
    }

    @Test
    fun noFileANoStateAndNoCrash() {
        assertNull(PastStore.read(File(folder.root, "none.bin")))
    }

    @Test
    fun aTruncatedFileIsNoState() {
        val f = file()
        PastStore.write(f, sample())
        val bytes = f.readBytes()
        for (cut in listOf(1, 5, bytes.size / 2, bytes.size - 1)) {
            f.writeBytes(bytes.copyOf(bytes.size - cut))
            assertNull("cut $cut", PastStore.read(f))
        }
    }

    @Test
    fun anotherFormatOrAForeignFileIsNoState() {
        val f = file()
        PastStore.write(f, sample())
        val bytes = f.readBytes()
        val other = bytes.copyOf().also { it[7] = 99 } // the format number, after the 4 bytes of magic
        f.writeBytes(other)
        assertNull(PastStore.read(f))
        f.writeBytes(ByteArray(300) { (it * 7).toByte() })
        assertNull(PastStore.read(f))
        f.writeBytes(bytes + byteArrayOf(1))
        assertNull(PastStore.read(f))
        f.writeBytes(ByteArray(0))
        assertNull(PastStore.read(f))
    }

    @Test
    fun aDamagedOldestDayIsNoStateNotAHugeArray() {
        refused("oldest far back", sample(freeBase = freeBase(oldest = -2_000_000_000)))
        refused("oldest far ahead", sample(freeBase = freeBase(oldest = Int.MAX_VALUE)))
        refused("oldest after today", sample(freeBase = freeBase(oldest = base + 3)))
    }

    @Test
    fun aDamagedRangeKeyIsNoState() {
        refused("range far back", sample(freeBase = freeBase(ranges = hashMapOf(PastStore.pack(-200_000, -199_000) to 1))))
        refused("range backwards", sample(freeBase = freeBase(ranges = hashMapOf(PastStore.pack(base - 10, base - 20) to 1))))
        refused("range far ahead", sample(freeBase = freeBase(ranges = hashMapOf(PastStore.pack(base, Int.MAX_VALUE) to 1))))
        refused("range of nothing", sample(freeBase = freeBase(ranges = hashMapOf(PastStore.pack(base - 20, base - 10) to 0))))
    }

    @Test
    fun otherDamagedValuesAreNoState() {
        refused("a day far back", sample(counts = hashMapOf(-200_000 to longArrayOf(1, 1))))
        refused("a day in the future", sample(counts = hashMapOf(base + 5 to longArrayOf(1, 1))))
        refused("a negative count", sample(counts = hashMapOf(base - 5 to longArrayOf(-1, 1))))
        refused("an answer time that is no number", sample(answers = hashMapOf(base - 5 to Double.NaN)))
        refused("a last review before the first", sample(firstLast = hashMapOf(11L to (900L to 100L))))
        refused("a card with no id", sample(firstLast = hashMapOf(0L to (100L to 900L))))
    }

    @Test
    fun aKeyOfAnotherAddonVersionOrCollectionIsNotTheSameKey() {
        val k = key()
        assertNotEquals(k, k.copy(addon = "1.8.0"))
        assertNotEquals(k, k.copy(format = PastStore.FORMAT + 1))
        assertNotEquals(k, k.copy(scm = k.scm + 1))
    }

    @Test
    fun eachCollectionHasItsOwnFile() {
        val dir = folder.root
        assertNotEquals(PastStore.fileFor(dir, "/data/a/collection.anki2"), PastStore.fileFor(dir, "/data/b/collection.anki2"))
        assertEquals(PastStore.fileFor(dir, "/data/a/collection.anki2"), PastStore.fileFor(dir, "/data/a/collection.anki2"))
    }

    @Test
    fun writingKeepsOnlyItsOwnFileInTheFolder() {
        val mine = PastStore.fileFor(folder.root, "/data/a/collection.anki2")
        val old = PastStore.fileFor(folder.root, "/data/old/collection.anki2").also { it.writeText("old") }
        val stale = File(folder.root, "forest-ffff.bin.tmp").also { it.writeText("half") }
        val other = File(folder.root, "notes.txt").also { it.writeText("not ours") }
        PastStore.write(mine, sample())
        assertTrue(mine.isFile)
        assertFalse(old.exists())
        assertFalse(stale.exists())
        assertTrue(other.exists())
    }

    @Test
    fun aFailedWriteLeavesNoTemporaryFile() {
        val dir = File(folder.root, "ro").also { it.mkdirs() }
        val f = File(dir, "forest-1.bin")
        f.mkdirs() // a directory where the file should go: the move fails
        PastStore.write(f, sample())
        assertFalse(File(f.path + ".tmp").exists())
    }
}
