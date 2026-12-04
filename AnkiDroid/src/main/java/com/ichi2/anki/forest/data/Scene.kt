// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: scene.py

package com.ichi2.anki.forest.data

import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.floor

/**
 * What the forest looks like at a moment, and the night-sky events tied to the way you study.
 *
 * ponytail: no live weather (kuma3 has no city and asks nothing of the network: the weather is always the preset's),
 * so no real sunrise or sunset either (06:30 and 19:00), no custom look, no polar day; see [Presets] for the rest.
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

    /** The weathers (scene.WEATHERS) and times of day (scene.TIMES) a look can name. */
    private val WEATHERS = setOf("clear", "cloudy", "fog", "rain", "storm", "snow", "deep_winter", "after_rain")
    private val TIMES = setOf("dawn", "day", "golden_hour", "dusk", "night")

    /** The weathers that can blow (scene.choose_mood), and the chance of wind on one (scene.WIND_CHANCE). */
    private val WINDY_WEATHERS = setOf("cloudy", "rain", "storm")
    private const val WIND_CHANCE = 0.3

    /** scene._roll: a number in [0, 1) that is the same for a date and a salt, from the first 4 bytes of a SHA-1. */
    fun roll(
        date: LocalDate,
        salt: String,
    ): Double {
        val h = MessageDigest.getInstance("SHA-1").digest("$date|$salt".toByteArray())
        return (h.take(4).fold(0L) { n, b -> n * 256 + (b.toInt() and 0xff) }) / 4294967296.0
    }

    /** scene.time_of_day with the add-on's default sunrise and sunset: dawn, day, golden hour, dusk or night at [now]. */
    fun timeOfDay(now: LocalDateTime): String {
        val rise = now.toLocalDate().atTime(LocalTime.parse(DEFAULT_SUNRISE))
        val set = now.toLocalDate().atTime(LocalTime.parse(DEFAULT_SUNSET))
        val tw = Duration.ofMinutes(TWILIGHT_MINUTES.toLong())

        fun inside(
            from: LocalDateTime,
            to: LocalDateTime,
        ) = !now.isBefore(from) && now.isBefore(to)
        return when {
            inside(rise.minus(tw), rise.plus(tw)) -> "dawn"
            inside(set.minus(tw), set.plus(tw)) -> "dusk"
            inside(set.minus(tw.multipliedBy(2)), set.minus(tw)) -> "golden_hour"
            inside(rise.plus(tw), set.minus(tw)) -> "day"
            else -> "night"
        }
    }

    /**
     * scene.choose_mood without live weather: the five look settings of [look] resolved for this moment, "daily" taking
     * the day's preset ([Presets.ofTheDay]), a time of day that is "auto" following the clock. [local] is a local date
     * and time in [zone].
     */
    fun chooseMood(
        presets: Presets,
        look: Look,
        local: LocalDateTime,
        zone: ZoneId,
    ): Map<String, Any?> {
        val date = local.toLocalDate()
        val today = presets.ofTheDay(date)
        val base = presets.all[0]

        fun setting(
            value: String,
            attr: (Preset) -> String,
        ): String = value.ifEmpty { attr(base) }.let { if (it == Presets.DAILY) attr(today) else it }

        val weatherCfg = setting(look.weather, Preset::weather)
        val timeCfg = setting(look.timeOfDay, Preset::time)
        // ponytail: the scenery, landscape and landmark are always the catalogue's (scene.py falls back to the first
        // preset's for a name it does not know), so that check is left out
        val environment = setting(look.environment, Preset::environment)
        // (scene.preset_weather, where the weather is not one of the real ones, is only reached by "auto": live weather)
        val weather = if (weatherCfg in WEATHERS) weatherCfg else base.weather
        val windy = weather in WINDY_WEATHERS && roll(date, "wind") < WIND_CHANCE
        return linkedMapOf(
            "time" to if (timeCfg in TIMES) timeCfg else timeOfDay(local),
            "home" to presets.homeTime(environment),
            "clock" to (timeCfg !in TIMES),
            "weather" to weather,
            "special" to environment,
            "wind" to windy,
            "environment" to environment,
            "landscape" to setting(look.landscape, Preset::landscape),
            "landmark" to setting(look.landmark, Preset::landmark),
            "moon" to pyRound(moonPhase(local, zone), 3),
            "source" to if (weatherCfg in WEATHERS) "manual" else "preset",
        )
    }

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
