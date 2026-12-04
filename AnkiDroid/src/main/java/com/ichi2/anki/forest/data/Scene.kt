// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: scene.py

package com.ichi2.anki.forest.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.floor

/**
 * What the forest looks like at a moment, and the night-sky events tied to the way you study.
 *
 * ponytail: only the add-on's default scene (natural, lake, no landmark, clear, golden hour: config.json's
 * defaults, nothing in ForestConfig changes them), so no presets, live weather or Surprise me daily; port
 * scene.choose_mood and presets.py when kuma3 offers a scenery setting.
 */
object Scene {
    const val SYNODIC_MONTH = 29.530588853

    /** 2000-01-06 18:14 UTC, as epoch seconds. */
    const val KNOWN_NEW_MOON = 947182440L

    /** Meteor showers fall on these streak days, and every year on the night of the Perseids (12 August). */
    val METEOR_SHOWER_STREAKS = setOf(100, 200, 365, 500, 730, 1000)
    const val DAYS_PER_YEAR = 365

    /** The sunrise and sunset the page assumes without live weather (06:30, 19:00), and the twilight either side, in minutes. */
    const val DEFAULT_SUNRISE = "06:30"
    const val DEFAULT_SUNSET = "19:00"
    const val TWILIGHT_MINUTES = 60

    /** 0 = new moon, 0.5 = full moon (a local date and time, read in [zone]). */
    fun moonPhase(
        local: LocalDateTime,
        zone: ZoneId,
    ): Double {
        val at = local.atZone(zone)
        val days = (at.toEpochSecond() - KNOWN_NEW_MOON + at.nano / 1e9) / 86400
        val x = days / SYNODIC_MONTH
        return x - floor(x)
    }

    /** The five look settings resolved for this moment: all fixed in the config, so only the moon moves. */
    fun chooseMood(
        local: LocalDateTime,
        zone: ZoneId,
    ): Map<String, Any?> =
        linkedMapOf(
            "time" to "golden_hour",
            "home" to "golden_hour",
            "clock" to false,
            "weather" to "clear",
            "special" to "natural",
            "wind" to false,
            "environment" to "natural",
            "landscape" to "lake",
            "landmark" to "none",
            "moon" to pyRound(moonPhase(local, zone), 3),
            "source" to "manual",
        )

    /** Night-sky events tied to your study: they only show on clear nights. */
    fun events(
        stats: Stats,
        today: LocalDate,
        newAncient: Boolean = false,
    ): List<String> {
        val out = ArrayList<String>()
        if (stats.streak in METEOR_SHOWER_STREAKS || (today.monthValue == 8 && today.dayOfMonth == 12)) out.add("meteor_shower")
        val age = stats.forestAge
        if (age != 0 && age % DAYS_PER_YEAR == 0) out.add("harvest_moon")
        if (newAncient) out.add("new_ancient")
        return out
    }
}
