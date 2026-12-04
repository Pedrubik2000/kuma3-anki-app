// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: presets.py (and scene._scene_name of payload.py)

package com.ichi2.anki.forest.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

/** A scenery that is only there for a week of the year: from [first] on, every year between [from] and [to] (month * 100 + day). */
data class Season(
    val first: LocalDate,
    val from: Int,
    val to: Int,
)

/** presets.Preset: a scenery of the add-on's catalogue (its words are the ids `preset.<key>` and `preset.<key>.note`). */
data class Preset(
    val key: String,
    val label: String,
    val note: String,
    val environment: String,
    val landscape: String,
    val landmark: String,
    val weather: String,
    val time: String,
    val season: Season?,
) {
    val name get() = "preset.$key"

    /** presets.Preset.values(): the five look settings of the config this preset sets. */
    fun look() = Look(environment, landscape, landmark, weather, time)
}

/** presets.LOOK: the five look settings of the add-on's config (a value is a real one, "daily", or "auto" for the time of day). */
data class Look(
    val environment: String,
    val landscape: String,
    val landmark: String,
    val weather: String,
    val timeOfDay: String,
)

/**
 * The add-on's scenery catalogue, from `scenery.json` (make_assets.py writes it by running the add-on's own Python):
 * the presets in the dropdown's order, each scenery's home hour, its heatmap look (heatmap_look.page_look, which reads
 * nothing of a mood but its environment) and the scenery files the app ships.
 *
 * ponytail: the free edition only, and no seasons.follow_season (the add-on switching to a seasonal preset by itself
 * in its week), live_weather, the custom five-dropdown look, per-deck scope: a seasonal preset is simply selectable in
 * its week ([unlocked]) and "Surprise me daily" takes it in turn, as presets.of_the_day does.
 */
class Presets(
    scenery: JsonObject,
) {
    val all: List<Preset> =
        scenery.getValue("presets").jsonArray.map { e ->
            val o = e.jsonObject

            fun s(k: String) = o.getValue(k).jsonPrimitive.content
            Preset(
                s("key"),
                s("label"),
                s("note"),
                s("environment"),
                s("landscape"),
                s("landmark"),
                s("weather"),
                s("time"),
                (o["season"] as? JsonObject)?.let { Season(LocalDate.parse(it.str("first")), it.md("from"), it.md("to")) },
            )
        }

    private val byKey = all.associateBy { it.key }
    private val homes: Map<String, String> = scenery.getValue("homes").jsonObject.mapValues { it.value.jsonPrimitive.content }

    /** Each scenery's heatmap look (heatmap_look.page_look) outside every seasonal week, and in its own preset's week where it differs. */
    private val looks: JsonObject = scenery.getValue("looks").jsonObject
    private val seasonLooks: JsonObject = scenery.getValue("seasonLooks").jsonObject

    /** Every scenery and tile-style file the app ships ("envs/aurora.js"), as phone_data.all_scenery. */
    private val files: Set<String> =
        scenery
            .getValue("files")
            .jsonArray
            .map { it.jsonPrimitive.content }
            .toSet()

    /** presets.home_time: the hour a scenery is made for (its preset's), "day" for none. */
    fun homeTime(environment: String): String = all.firstOrNull { it.environment == environment }?.time ?: "day"

    /** presets.unlocked: a seasonal preset is only there in its week, from its first year on. */
    fun unlocked(
        preset: Preset,
        date: LocalDate,
    ): Boolean {
        val s = preset.season ?: return true
        return date >= s.first && (date.monthValue * 100 + date.dayOfMonth) in s.from..s.to
    }

    /** presets.available: the presets offered on [date]. */
    fun available(date: LocalDate): List<Preset> = all.filter { unlocked(it, date) }

    /** presets.surprise_turns: the sceneries Surprise me daily takes turns with, as of [date] (never "daily" itself). */
    fun surpriseTurns(date: LocalDate): List<Preset> = available(date).filter { it.environment != DAILY }

    /** presets._season_changes: the days a seasonal preset came or went (its first day, and the day after its last), up to [date]. */
    private fun seasonChanges(date: LocalDate): List<LocalDate> {
        val days = sortedSetOf<LocalDate>()
        for (p in all) {
            val s = p.season ?: continue
            for (year in s.first.year..date.year) {
                days += LocalDate.of(year, s.from / 100, s.from % 100)
                days += LocalDate.of(year, s.to / 100, s.to % 100).plusDays(1)
            }
        }
        return days.filter { it <= date }
    }

    /**
     * presets.of_the_day: today's scenery for Surprise me daily. The turn follows the date; where a seasonal preset
     * came or went and the new turn would repeat yesterday's scenery, it shifts by one. (surprise_left_out is always empty.)
     */
    fun ofTheDay(date: LocalDate): Preset {
        var shift = 0
        for (day in seasonChanges(date)) {
            val before = surpriseTurns(day.minusDays(1))
            val turn = surpriseTurns(day)
            if (turn == before) continue
            val yesterday = before[(ordinal(day) - 1 + shift) % before.size]
            shift = if (turn[ordinal(day) % turn.size] == yesterday && turn.size > 1) 1 else 0
        }
        val turn = surpriseTurns(date)
        return turn[(ordinal(date) + shift) % turn.size]
    }

    /**
     * The five look settings of the add-on's config for kuma3's two settings: presets.apply([scenery]) over the defaults,
     * with the time of day "auto" when [skyClock]. "" is the default preset, and so is a seasonal preset out of its week
     * (what seasons.follow_season does: a hidden scenery goes back to the first preset) or a key the catalogue lacks.
     */
    fun look(
        scenery: String,
        skyClock: Boolean,
        date: LocalDate,
    ): Look {
        val spec = byKey[scenery]?.takeIf { unlocked(it, date) } ?: all[0]
        return spec.look().let { if (skyClock) it.copy(timeOfDay = "auto") else it }
    }

    /**
     * presets.match: the preset whose five settings these are, or "custom". Not the add-on's: a preset whose hour follows
     * the clock is still that preset here (there it is "custom", with a caption that points to its Customize dialog,
     * which kuma3 does not have).
     */
    fun match(look: Look): String = all.firstOrNull { it.look() == look || it.look().copy(timeOfDay = "auto") == look }?.key ?: CUSTOM

    /**
     * The heatmap's look for a scenery's environment (heatmap_look.page_look), as of [date]: the add-on asks for the
     * look of every day of the schedule on the day it is built, so a seasonal scenery's own tiles (Ice, Pumpkin) show
     * on all of them in its week and on none outside it.
     */
    fun heatmapLook(
        environment: String,
        date: LocalDate,
    ): JsonElement {
        val inWeek = all.any { it.environment == environment && it.season != null && unlocked(it, date) }
        return (if (inWeek) seasonLooks[environment] else null) ?: looks[environment] ?: looks.getValue("natural")
    }

    /** phone_data.scenery: the scenery files (as "envs/aurora.js") the scenes of these moods are drawn with, those the app has. */
    fun sceneryFiles(moods: List<Map<String, Any?>>): List<String> =
        moods
            .flatMap { m -> listOf("envs/${m["special"]}.js", "landscapes/${m["landscape"]}.js", "landmarks/${m["landmark"]}.js") }
            .filter { it in files }
            .distinct()

    /** The tile-style files a heatmap look needs (its "files"). */
    fun lookFiles(look: JsonElement): List<String> =
        ((look as? JsonObject)?.get("files")?.jsonArray ?: emptyList()).map { it.jsonPrimitive.content }

    /**
     * The scenery picker's rows for [date]: (key, label, note) of every preset on offer (a seasonal one only in its
     * week), in the add-on's order, "Surprise me daily" last, in the language of [words].
     */
    fun options(
        date: LocalDate,
        words: I18n,
    ): List<Triple<String, String, String>> = available(date).map { Triple(it.key, words.t(it.name), words.t("${it.name}.note")) }

    /**
     * payload._scene_name: what the caption calls the scene on [date]: the preset's name, today's pick for Surprise me daily,
     * or nothing for the default. (seasons.season_returns, the day a seasonal scenery gives way to the one before it, is
     * ponytail: no record is kept of what it stood in for, so the tip is always "here until".)
     */
    fun sceneName(
        look: Look,
        date: LocalDate,
        words: I18n,
    ): Map<String, String> {
        val key = match(look)
        return when {
            key == all[0].key -> emptyMap()
            key == DAILY ->
                linkedMapOf(
                    "sceneName" to words.t(ofTheDay(date).name),
                    "sceneTip" to words.t("panel.todays_scenery_from_surprise_me_daily"),
                )
            key == CUSTOM ->
                if (look.environment in homes) {
                    linkedMapOf(
                        "sceneName" to words.scenery("env", look.environment),
                        "sceneTip" to words.t("panel.your_own_mix_from_customize_in"),
                    )
                } else {
                    emptyMap()
                }
            else -> {
                val spec = byKey.getValue(key)
                val s = spec.season
                val name = words.t(spec.name)
                if (s == null) {
                    linkedMapOf("sceneName" to name)
                } else {
                    val last = LocalDate.of(date.year, s.to / 100, s.to % 100)
                    val tip = words.t("panel.seasonal_scenery_here_until_date", mapOf("date" to words.dayMonth(last)))
                    linkedMapOf("sceneName" to name, "sceneTip" to tip)
                }
            }
        }
    }

    companion object {
        const val DAILY = "daily"
        const val CUSTOM = "custom"

        /** Python's `date.toordinal()`: the epoch day 0 (1970-01-01) is 719163. */
        const val ORDINAL_OF_EPOCH = 719163L

        private fun ordinal(d: LocalDate) = (d.toEpochDay() + ORDINAL_OF_EPOCH).toInt()

        private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

        /** A season's "from"/"to": [month, day] as month * 100 + day. */
        private fun JsonObject.md(k: String) = getValue(k).jsonArray.let { it[0].jsonPrimitive.int * 100 + it[1].jsonPrimitive.int }
    }
}
