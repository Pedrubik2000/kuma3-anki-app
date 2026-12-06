// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.8.0 (c) 2026 Barak Levy, MIT licence: year_log.py

package com.ichi2.anki.forest.data

import java.time.LocalDate

class YearLogStore(
    val read: (String) -> Any?,
    val write: (String, Map<String, Any?>) -> Unit,
)

object YearLog {
    const val PREFIX = "memoryForestDays."

    fun key(day: LocalDate): String = "%s%04d-%02d".format(PREFIX, day.year, day.monthValue)

    fun scenery(
        presets: Presets,
        look: Look,
        day: LocalDate,
    ): String = presets.match(look).let { if (it == Presets.DAILY) presets.ofTheDay(day).key else it }

    fun record(
        store: YearLogStore,
        presets: Presets,
        look: Look,
        day: LocalDate,
        shown: LocalDate = day,
    ): Boolean {
        val entryKey = key(day)
        val dayKey = day.dayOfMonth.toString()
        val was = month(store, entryKey)[dayKey] ?: emptyMap()
        val now = linkedMapOf<String, Any?>("s" to scenery(presets, look, shown))
        val seen = (was["w"] as? List<*>) ?: emptyList<Any?>()
        if (seen.isNotEmpty()) now["w"] = seen
        if (now == was) return false
        val kept = raw(store, entryKey)
        val old = kept[dayKey] as? Map<*, *>
        kept[dayKey] = LinkedHashMap<String, Any?>().apply { old?.forEach { (k, v) -> put(k.toString(), v) } }.also { it.putAll(now) }
        store.write(entryKey, kept)
        return true
    }

    private fun raw(
        store: YearLogStore,
        entryKey: String,
    ): LinkedHashMap<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        (runCatching { store.read(entryKey) }.getOrNull() as? Map<*, *>)?.forEach { (k, v) -> out[k.toString()] = v }
        return out
    }

    private fun month(
        store: YearLogStore,
        entryKey: String,
    ): Map<String, Map<String, Any?>> {
        val out = LinkedHashMap<String, Map<String, Any?>>()
        for ((d, entry) in raw(store, entryKey)) {
            val n = d.toIntOrNull()
            if (n == null || n !in 1..31 || d.any { !it.isDigit() } || entry !is Map<*, *>) continue
            val s = entry["s"] as? String
            if (s.isNullOrEmpty()) continue
            val clean = linkedMapOf<String, Any?>("s" to s)
            val w = (entry["w"] as? List<*>)?.filterIsInstance<String>()
            if (!w.isNullOrEmpty()) clean["w"] = w
            out[d] = clean
        }
        return out
    }
}
