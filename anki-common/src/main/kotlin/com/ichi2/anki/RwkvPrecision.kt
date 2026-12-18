// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki

import android.content.SharedPreferences

object RwkvPrecision {
    private const val KEY = "kuma3_rwkv_precision"
    private const val MOVED = "kuma3_rwkv_precision_lowrank"
    private const val DEFAULT = "compact_lowrank"

    fun state(prefs: SharedPreferences): String {
        if (!prefs.getBoolean(MOVED, false)) {
            val editor = prefs.edit()
            if (prefs.getString(KEY, null) in setOf("int8", "int4")) editor.remove(KEY)
            editor.putBoolean(MOVED, true).apply()
        }
        return when (val value = prefs.getString(KEY, null) ?: DEFAULT) {
            "f32", DEFAULT -> value
            "int8" -> ""
            else -> DEFAULT
        }
    }
}
