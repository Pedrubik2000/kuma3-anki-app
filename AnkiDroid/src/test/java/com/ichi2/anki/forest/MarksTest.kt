// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.data.Marks
import org.junit.Assert.assertEquals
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
}
