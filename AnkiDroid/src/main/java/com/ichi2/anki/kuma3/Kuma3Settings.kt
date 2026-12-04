// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import com.ichi2.anki.R
import com.ichi2.anki.leaderboard.Leaderboard
import com.ichi2.anki.settings.Prefs

/**
 * The switches of Settings > kuma3 (res/xml/preferences_kuma3.xml, [Kuma3SettingsFragment]): which
 * of kuma3's extras are on. Each extra reads its switch here; the keys are in res/values/kuma3.xml.
 */
object Kuma3Settings {
    /** Memory Forest below the decks (com.ichi2.anki.forest); while it is on, the classic heatmap row is not shown. */
    val forest by Prefs.booleanPref(R.string.kuma3_forest_key, true)

    /** Memory Forest: study before this ISO date is not counted; empty: everything counts. */
    var forestFrom by Prefs.stringPref(R.string.kuma3_forest_from_key, "")

    /** Memory Forest: the scenery, a preset key of the add-on ("daily": a different one each day); empty: its default. */
    val forestScenery: String get() = Prefs.getString(R.string.kuma3_forest_scenery_key, "").orEmpty()

    /** Memory Forest: what a day without reviews costs: "peaceful", "wild" or "merciless". */
    val forestNature: String get() = Prefs.getString(R.string.kuma3_forest_nature_key, "peaceful").orEmpty()

    /** Memory Forest: Customize Nature, the add-on's `nature_custom` as JSON (only what differs from the level's own); empty: none. */
    val forestNatureCustom: String get() = Prefs.getString(R.string.kuma3_forest_nature_custom_key, "").orEmpty()

    /** Memory Forest: the hour of the scene follows the clock instead of being the scenery's own. */
    val forestSkyClock by Prefs.booleanPref(R.string.kuma3_forest_sky_clock_key, false)

    /** Memory Forest: the trees from before the "count from" date stay; only the ponds, animals and counts start there. */
    val forestKeepTrees by Prefs.booleanPref(R.string.kuma3_forest_keep_trees_key, false)

    /** Memory Forest: 7, 6 or 5 study days a week. */
    val forestWeek: Int get() = Prefs.getString(R.string.kuma3_forest_week_key, "7")?.toIntOrNull() ?: 7

    /** Memory Forest: the streak starts on the "count from" date instead of running on over it. */
    val forestStreakFromStart by Prefs.booleanPref(R.string.kuma3_forest_streak_start_key, false)

    /** The review heatmap below the decks. */
    val heatmap by Prefs.booleanPref(R.string.kuma3_heatmap_key, true)

    /** The time answered today on each deck row. */
    val deckTimes by Prefs.booleanPref(R.string.kuma3_deck_times_key, true)

    /**
     * The leaderboard: its board below the decks, its menu item and its uploads. Off for new
     * users (it talks to a third-party server); on by default for someone already signed in.
     */
    val leaderboard: Boolean get() = Prefs.getBoolean(R.string.kuma3_leaderboard_key, Leaderboard.isSignedIn)

    /** The RWKV forecast (due / near / safe, due soon) under "Studied … today". */
    val rwkvForecast by Prefs.booleanPref(R.string.kuma3_rwkv_forecast_key, true)

    /** The RWKV forecast's dot graph above its counts. */
    val rwkvForecastGraph by Prefs.booleanPref(R.string.kuma3_rwkv_forecast_graph_key, true)

    /** The Lofi button in the deck list's and the reviewer's top bar (com.ichi2.anki.kuma3.lofi). */
    val lofi by Prefs.booleanPref(R.string.kuma3_lofi_key, true)

    /** The Show answer bar fades out over the answer buttons (AbstractFlashcardViewer); off, they appear at once. */
    val answerFade by Prefs.booleanPref(R.string.kuma3_answer_fade_key, true)

    // The "Rebuilding RWKV" switch (R.string.kuma3_rwkv_toast_key), the RWKV model
    // (R.string.kuma3_rwkv_model_key) and its state precision (R.string.kuma3_rwkv_precision_key)
    // are read by anki-common's RwkvOffline.
}
