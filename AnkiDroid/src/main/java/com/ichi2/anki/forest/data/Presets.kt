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

data class Season(
    val first: LocalDate,
    val from: Int,
    val to: Int,
)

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

    fun look() = Look(environment, landscape, landmark, weather, time)
}

data class Look(
    val environment: String,
    val landscape: String,
    val landmark: String,
    val weather: String,
    val timeOfDay: String,
)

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

    private val looks: JsonObject = scenery.getValue("looks").jsonObject
    private val seasonLooks: JsonObject = scenery.getValue("seasonLooks").jsonObject

    private val files: Set<String> =
        scenery
            .getValue("files")
            .jsonArray
            .map { it.jsonPrimitive.content }
            .toSet()

    fun homeTime(environment: String): String = all.firstOrNull { it.environment == environment }?.time ?: "day"

    fun unlocked(
        preset: Preset,
        date: LocalDate,
    ): Boolean {
        val s = preset.season ?: return true
        return date >= s.first && (date.monthValue * 100 + date.dayOfMonth) in s.from..s.to
    }

    fun available(date: LocalDate): List<Preset> = all.filter { unlocked(it, date) }

    fun surpriseTurns(date: LocalDate): List<Preset> = available(date).filter { it.environment != DAILY }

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

    fun look(
        scenery: String,
        skyClock: Boolean,
        date: LocalDate,
    ): Look {
        val spec = byKey[scenery]?.takeIf { unlocked(it, date) } ?: all[0]
        return spec.look().let { if (skyClock) it.copy(timeOfDay = "auto") else it }
    }

    fun match(look: Look): String = all.firstOrNull { it.look() == look || it.look().copy(timeOfDay = "auto") == look }?.key ?: CUSTOM

    fun heatmapLook(
        environment: String,
        date: LocalDate,
    ): JsonElement {
        val inWeek = all.any { it.environment == environment && it.season != null && unlocked(it, date) }
        return (if (inWeek) seasonLooks[environment] else null) ?: looks[environment] ?: looks.getValue("natural")
    }

    fun sceneryFiles(moods: List<Map<String, Any?>>): List<String> =
        moods
            .flatMap { m -> listOf("envs/${m["special"]}.js", "landscapes/${m["landscape"]}.js", "landmarks/${m["landmark"]}.js") }
            .filter { it in files }
            .distinct()

    fun lookFiles(look: JsonElement): List<String> =
        ((look as? JsonObject)?.get("files")?.jsonArray ?: emptyList()).map { it.jsonPrimitive.content }

    fun options(
        date: LocalDate,
        words: I18n,
    ): List<Triple<String, String, String>> = available(date).map { Triple(it.key, words.t(it.name), words.t("${it.name}.note")) }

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

        const val ORDINAL_OF_EPOCH = 719163L

        private fun ordinal(d: LocalDate) = (d.toEpochDay() + ORDINAL_OF_EPOCH).toInt()

        private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

        private fun JsonObject.md(k: String) = getValue(k).jsonArray.let { it[0].jsonPrimitive.int * 100 + it[1].jsonPrimitive.int }
    }
}
