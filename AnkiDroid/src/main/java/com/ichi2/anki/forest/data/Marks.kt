// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: marks.py

package com.ichi2.anki.forest.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

/**
 * The days marked as important on the study heatmap (an exam, say), kept in the collection's own config (so they sync):
 * [withMark] and [without] make the value to store; the app layer (forest/MarkedDays.kt) writes it.
 *
 * ponytail: a date is read as `2026-10-21` only (Python's `date.fromisoformat` takes a few other ISO spellings too).
 */
object Marks {
    /** The collection config key (synced). */
    const val KEY = "memoryForestImportantDays"

    /** The icons a mark can wear (calendar/marks.js draws them), the first the one a mark starts with. */
    val ICONS = listOf("pin", "exam", "trip", "birthday", "star", "heart", "done", "sick")

    /** The characters a mark's name keeps. */
    const val NAME_MAX = 40

    /** marks.important_days: the marked days, oldest first, each {"day", "icon", "name"}; none if the collection can't say. */
    fun importantDays(db: ForestDb): List<Map<String, Any?>> {
        var text: String? = null
        try {
            // (the config table holds each value as a JSON blob: `cast` gives the text, which Android's cursor cannot read from a blob)
            db.query("select cast(val as text) from config where key = '$KEY'") { r -> text = r.string(0) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // (the build was cancelled: not "no marks")
        } catch (_: Exception) {
            return emptyList()
        }
        return parse(text)
    }

    /** The list a config value holds, as [importantDays] gives it: a bare date is a plain pin, what cannot be read is left out. */
    fun parse(json: String?): List<Map<String, Any?>> {
        val days =
            try {
                json?.let { Json.parseToJsonElement(it) } as? JsonArray
            } catch (_: Exception) {
                null
            } ?: return emptyList()
        val out = HashMap<String, Map<String, Any?>>()
        for (d in days) {
            val mark = mark(d) ?: continue
            out[mark["day"] as String] = mark
        }
        return out.keys.sorted().map { out.getValue(it) }
    }

    /**
     * marks.set_mark: the config value after marking [day] (an ISO date): the cleaned old marks without that day, then the new one
     * last, as the add-on stores it (compact JSON, keys day, icon, name). The collection's own Rust re-writes it the same way.
     */
    fun withMark(
        json: String?,
        day: String,
        icon: String = ICONS[0],
        name: String = "",
    ): String {
        require(isDate(JsonPrimitive(day))) { "not a date: $day" }
        val mark = linkedMapOf("day" to day, "icon" to (if (icon in ICONS) icon else ICONS[0]), "name" to clean(JsonPrimitive(name)))
        return encode(parse(json).filter { it["day"] != day } + mark)
    }

    /** marks.unmark: the config value without [day]'s mark (the others cleaned, as the add-on does). */
    fun without(
        json: String?,
        day: String,
    ): String = encode(parse(json).filter { it["day"] != day })

    private fun encode(marks: List<Map<String, Any?>>): String =
        JsonArray(marks.map { m -> JsonObject(m.mapValues { JsonPrimitive(it.value as String) }) }).toString()

    /** marks._mark: a kept mark as important_days gives it, or null for one it can't read. */
    private fun mark(d: JsonElement): Map<String, Any?>? {
        if (d is JsonPrimitive) return if (isDate(d)) linkedMapOf("day" to d.content, "icon" to ICONS[0], "name" to "") else null
        if (d !is JsonObject) return null
        val day = d["day"] as? JsonPrimitive
        if (day == null || !isDate(day)) return null
        val icon = (d["icon"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        return linkedMapOf(
            "day" to day.content,
            "icon" to (if (icon in ICONS) icon else ICONS[0]),
            "name" to clean(d["name"]),
        )
    }

    /** marks._clean: a name as kept: one line, trimmed, no longer than [NAME_MAX]. */
    private fun clean(name: Any?): String {
        val text = (name as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return ""
        val line = text.split(Regex("[\\s\\p{Z}]+")).filter { it.isNotEmpty() }.joinToString(" ")
        return if (line.codePointCount(0, line.length) <= NAME_MAX) line else line.substring(0, line.offsetByCodePoints(0, NAME_MAX))
    }

    private fun isDate(p: JsonPrimitive): Boolean =
        p.isString &&
            try {
                LocalDate.parse(p.content)
                true
            } catch (_: Exception) {
                false
            }
}
