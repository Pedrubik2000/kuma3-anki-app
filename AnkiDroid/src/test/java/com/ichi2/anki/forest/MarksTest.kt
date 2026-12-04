// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.data.Marks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The marked days as marks.important_days cleans them (the expected value is the add-on's own Python's). */
class MarksTest {
    @Test
    fun marksAreCleanedAsTheAddonDoes() {
        val x8 = "x".repeat(8)
        val sixty = "$x8  $x8  $x8  $x8  $x8  $x8  "
        val json =
            """["2026-09-01", {"day":"2026-10-30","icon":"ufo","name":"Exam"}, {"day":"2026-08-15","icon":"trip","name":"$sixty"},
               {"day":"2026-07-04","icon":"exam","name":"Final"}, {"day":"2026-07-04","icon":"star","name":" Final\n  2 "},
               {"day":"nope","icon":"pin"}, 7]"""

        fun m(
            day: String,
            icon: String,
            name: String,
        ) = mapOf("day" to day, "icon" to icon, "name" to name)
        assertEquals(
            listOf(
                m("2026-07-04", "star", "Final 2"),
                m("2026-08-15", "trip", "$x8 $x8 $x8 $x8 xxxx"),
                m("2026-09-01", "pin", ""),
                m("2026-10-30", "pin", "Exam"),
            ),
            Marks.parse(json),
        )
        assertEquals(emptyList<Any>(), Marks.parse("{}"))
        assertEquals(emptyList<Any>(), Marks.parse(null))
    }

    // The expected strings are what the add-on's own marks.py stores (C:\dojo\work\tmp\teresa_forest\coder4_marks_ref.py):
    // compact JSON, keys day, icon, name, the new mark last.
    private val base = """[{"day":"2026-07-04","icon":"star","name":"Final"},{"day":"2026-09-01","icon":"trip","name":""}]"""

    @Test
    fun newMarkOnAnEmptyValue() {
        val out = Marks.withMark(null, "2026-12-12", "exam", "JLPT N2")
        assertEquals("""[{"day":"2026-12-12","icon":"exam","name":"JLPT N2"}]""", out)
        assertEquals(listOf(mapOf("day" to "2026-12-12", "icon" to "exam", "name" to "JLPT N2")), Marks.parse(out))
    }

    @Test
    fun sameDayIsReplacedAndOthersStay() {
        assertEquals(
            """[{"day":"2026-09-01","icon":"trip","name":""},{"day":"2026-07-04","icon":"heart","name":"Moved"}]""",
            Marks.withMark(base, "2026-07-04", "heart", "Moved"),
        )
        assertEquals(
            """[{"day":"2026-07-04","icon":"star","name":"Final"},{"day":"2026-09-01","icon":"trip","name":""},""" +
                """{"day":"2026-01-01","icon":"pin","name":""}]""",
            Marks.withMark(base, "2026-01-01"),
        )
    }

    @Test
    fun unknownIconIsAPin() {
        assertEquals(
            """[{"day":"2026-07-04","icon":"star","name":"Final"},{"day":"2026-09-01","icon":"trip","name":""},""" +
                """{"day":"2026-10-10","icon":"pin","name":"x"}]""",
            Marks.withMark(base, "2026-10-10", "ufo", "x"),
        )
    }

    @Test
    fun longNameIsCleanedAndCut() {
        val x8 = "x".repeat(8)
        val sixty = "$x8  $x8  $x8  $x8  $x8  $x8  "
        assertEquals(
            """[{"day":"2026-10-10","icon":"sick","name":"xxxxxxxx xxxxxxxx xxxxxxxx xxxxxxxx xxxx"}]""",
            Marks.withMark(null, "2026-10-10", "sick", sixty),
        )
    }

    @Test
    fun nonAsciiNameAndSlashStayAsTheyAre() {
        assertEquals(
            """[{"day":"2026-03-08","icon":"birthday","name":"Ana / María"}]""",
            Marks.withMark(null, "2026-03-08", "birthday", "Ana / María"),
        )
    }

    @Test
    fun removingADay() {
        assertEquals("""[{"day":"2026-09-01","icon":"trip","name":""}]""", Marks.without(base, "2026-07-04"))
        // a day that is not there: nothing goes, the rest is still cleaned (a bare date becomes a pin, junk is dropped)
        assertEquals(base, Marks.without(base, "2030-01-01"))
        val junk = """["2026-09-01", 7, {"day":"nope"}]"""
        assertEquals("""[{"day":"2026-09-01","icon":"pin","name":""}]""", Marks.without(junk, "2030-01-01"))
        assertEquals("[]", Marks.without(null, "2030-01-01"))
    }

    @Test
    fun aBadDayIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { Marks.withMark(null, "12/12/2026") }
    }
}
