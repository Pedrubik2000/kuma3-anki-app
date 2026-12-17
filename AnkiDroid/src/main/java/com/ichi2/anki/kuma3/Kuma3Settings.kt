// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import android.content.Context
import androidx.core.content.edit
import com.ichi2.anki.InitialActivity
import com.ichi2.anki.R
import com.ichi2.anki.common.preferences.sharedPrefs
import com.ichi2.anki.leaderboard.Leaderboard
import com.ichi2.anki.settings.Prefs

object Kuma3Settings {
    val forest by Prefs.booleanPref(R.string.kuma3_forest_key, false)

    fun keepForestOnUpdate(context: Context) {
        val prefs = context.sharedPrefs()
        val done = context.getString(R.string.kuma3_forest_default_key)
        if (prefs.contains(done)) return
        val forest = context.getString(R.string.kuma3_forest_key)
        prefs.edit {
            if (!prefs.contains(forest) && !InitialActivity.wasFreshInstall(prefs)) putBoolean(forest, true)
            putBoolean(done, true)
        }
    }

    var forestFrom by Prefs.stringPref(R.string.kuma3_forest_from_key, "")

    val forestScenery: String get() = Prefs.getString(R.string.kuma3_forest_scenery_key, "").orEmpty()

    val forestNature: String get() = Prefs.getString(R.string.kuma3_forest_nature_key, "peaceful").orEmpty()

    val forestNatureCustom: String get() = Prefs.getString(R.string.kuma3_forest_nature_custom_key, "").orEmpty()

    val forestSkyClock by Prefs.booleanPref(R.string.kuma3_forest_sky_clock_key, false)

    val forestKeepTrees by Prefs.booleanPref(R.string.kuma3_forest_keep_trees_key, false)

    val forestWeek: Int get() = Prefs.getString(R.string.kuma3_forest_week_key, "7")?.toIntOrNull() ?: 7

    val forestStreakFromStart by Prefs.booleanPref(R.string.kuma3_forest_streak_start_key, false)

    val heatmap by Prefs.booleanPref(R.string.kuma3_heatmap_key, true)

    val foldDone by Prefs.booleanPref(R.string.kuma3_fold_done_key, true)

    val deckTimes by Prefs.booleanPref(R.string.kuma3_deck_times_key, true)

    val leaderboard: Boolean get() = Prefs.getBoolean(R.string.kuma3_leaderboard_key, Leaderboard.isSignedIn)

    val rwkvForecast by Prefs.booleanPref(R.string.kuma3_rwkv_forecast_key, true)

    val rwkvForecastGraph by Prefs.booleanPref(R.string.kuma3_rwkv_forecast_graph_key, true)

    val lofi by Prefs.booleanPref(R.string.kuma3_lofi_key, true)

    val answerFade by Prefs.booleanPref(R.string.kuma3_answer_fade_key, true)
}
