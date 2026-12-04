// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: numeric.py

package com.ichi2.anki.forest.data

import java.math.BigDecimal
import java.math.RoundingMode

/** Python's `statistics.median`: the middle value, or the mean of the two middle ones. */
internal fun median(values: List<Double>): Double {
    val v = values.sorted()
    val mid = v.size / 2
    return if (v.size % 2 == 1) v[mid] else (v[mid - 1] + v[mid]) / 2
}

/** Python 3.12's `sum()` of floats: Neumaier's compensated sum, so the last digits agree with the add-on's. */
internal fun pySum(values: List<Double>): Double {
    var sum = 0.0
    var c = 0.0
    for (x in values) {
        val t = sum + x
        c += if (Math.abs(sum) >= Math.abs(x)) (sum - t) + x else (x - t) + sum
        sum = t
    }
    return if (c != 0.0 && c.isFinite()) sum + c else sum
}

/** Python's `round(x, digits)`: the exact binary value, half to even (not `Math.round`). */
internal fun pyRound(
    x: Double,
    digits: Int,
): Double = if (x.isFinite()) BigDecimal(x).setScale(digits, RoundingMode.HALF_EVEN).toDouble() else x
