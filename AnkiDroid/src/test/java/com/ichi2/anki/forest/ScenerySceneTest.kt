// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.data.I18n
import com.ichi2.anki.forest.data.Scene
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The sceneries (presets.py) and the sky that follows the clock (scene.choose_mood): vectors made by the add-on's own Python. */
class ScenerySceneTest {
    private val presets = I18n("en", ForestTestSupport::locale).presets

    @Test
    fun surpriseMeDailyTakesTurnsAndShiftsWhereASeasonalSceneryComesOrGoes() {
        // 2026-10-24..31 is the pumpkin patch's week and 2026-12-18..25 the frozen market's
        val expected =
            mapOf(
                "2026-10-01" to "lanterns",
                "2026-10-23" to "bamboo",
                "2026-10-24" to "misty_valley",
                "2026-10-25" to "starry_night",
                "2026-10-31" to "golden_lake",
                "2026-11-01" to "misty_valley",
                "2026-12-17" to "bamboo",
                "2026-12-18" to "golden_lake",
                "2026-12-24" to "bamboo",
                "2026-12-25" to "synthwave",
                "2026-12-26" to "golden_lake",
                "2027-10-24" to "bamboo",
                "2027-12-26" to "golden_lake",
                "2028-02-29" to "starry_night",
            )
        for ((date, key) in expected) assertEquals(date, key, presets.ofTheDay(LocalDate.parse(date)).key)
    }

    @Test
    fun theSkyFollowsTheClock() {
        val look = presets.look("", true, LocalDate.of(2026, 10, 22))
        val expected = mapOf("05:45" to "dawn", "07:45" to "day", "12:00" to "day", "17:30" to "golden_hour")
        val later = mapOf("18:30" to "dusk", "20:15" to "night", "23:50" to "night")
        for ((hm, time) in expected + later) {
            val mood = Scene.chooseMood(presets, look, LocalDateTime.parse("2026-10-22T$hm:00"), ForestTestSupport.ZONE)
            assertEquals(hm, time, mood["time"])
            assertEquals(true, mood["clock"])
        }
        // (without the sky setting, the preset's own hour, whatever the clock says)
        val own = presets.look("", false, LocalDate.of(2026, 10, 22))
        val mood = Scene.chooseMood(presets, own, LocalDateTime.parse("2026-10-22T23:50:00"), ForestTestSupport.ZONE)
        assertEquals("golden_hour", mood["time"])
    }
}
