// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: memory.py

package com.ichi2.anki.forest.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.pow

/** How well a card is remembered, from the FSRS memory state in its data blob. */
object Memory {
    /** FSRS-4.5/5's decay, for cards that carry none of their own. */
    const val DEFAULT_DECAY = 0.5

    /** Stability is the number of days until recall falls to this. */
    const val STABILITY_RECALL = 0.9

    private val S_RE = Regex("\"s\"\\s*:\\s*(-?[0-9.]+(?:[eE][-+]?\\d+)?)")
    private val DECAY_RE = Regex("\"decay\"\\s*:\\s*([0-9.]+(?:[eE][-+]?\\d+)?)")

    /** The card's own decay (FSRS-6), or [DEFAULT_DECAY] where it has none or one outside 0..1. */
    fun decay(data: String): Double {
        val decay =
            DECAY_RE
                .find(data)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull() ?: DEFAULT_DECAY
        return if (decay > 0 && decay < 1) decay else DEFAULT_DECAY
    }

    /**
     * How likely this card still is to be recalled, on its own forgetting curve. A last review in the future (a
     * clock set ahead) counts as no time passed: the Python clamps the elapsed days at 0 the same way.
     */
    fun retrievability(
        stability: Double,
        elapsedDays: Double,
        decay: Double,
    ): Double {
        val factor = STABILITY_RECALL.pow(-1.0 / decay) - 1
        return (1 + factor * elapsedDays.coerceAtLeast(0.0) / stability).pow(-decay)
    }

    fun retrievability(
        stability: Double,
        elapsedDays: Double,
        data: String,
    ): Double = retrievability(stability, elapsedDays, decay(data))

    /** FSRS memory stability from a card's data blob, or null. Reads the one key directly (cheap), parses JSON only if that fails. */
    fun stability(data: String): Double? {
        if (data.isEmpty()) return null
        val m = S_RE.find(data)
        if (m != null) return m.groupValues[1].toDoubleOrNull()?.takeIf { it > 0 }
        val s =
            try {
                ((Json.parseToJsonElement(data) as? JsonObject)?.get("s") as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            } catch (_: Exception) {
                null
            }
        return s?.takeIf { it > 0 }
    }
}
