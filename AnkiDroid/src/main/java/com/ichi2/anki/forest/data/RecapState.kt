// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.8.0 (c) 2026 Barak Levy, MIT licence: recap.py (answered, answer, entry, forget)

package com.ichi2.anki.forest.data

object RecapState {
    const val OPENED = "opened"
    const val DISMISSED = "dismissed"
    const val EARLY = ":early"

    private fun kept(state: Map<String, Any?>): MutableMap<String, Any?> =
        @Suppress("UNCHECKED_CAST")
        LinkedHashMap((state["recap"] as? Map<String, Any?>) ?: emptyMap())

    fun answered(
        state: ForestState,
        year: Int,
    ): String = (state.load()["recap"] as? Map<*, *>)?.get(year.toString()) as? String ?: ""

    fun answer(
        state: ForestState,
        year: Int,
        how: String,
        early: Boolean = false,
    ) {
        val s = state.load()
        val rec = kept(s)
        val was = rec[year.toString()]
        if (was != OPENED && !(early && was == OPENED + EARLY)) rec[year.toString()] = how + (if (early) EARLY else "")
        s["recap"] = rec
        state.save(s)
    }

    fun entry(
        state: ForestState,
        year: Int,
        offered: Int?,
        early: Boolean,
    ): String {
        if (offered != year) return "none"
        val was = answered(state, year)
        return if (was.isEmpty() || (was.endsWith(EARLY) && !early)) "card" else "link"
    }

    fun forget(
        state: ForestState,
        year: Int? = null,
    ) {
        val s = state.load()
        val rec = if (year == null) LinkedHashMap() else kept(s).also { it.remove(year.toString()) }
        s["recap"] = rec
        state.save(s)
    }
}
