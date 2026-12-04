// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import androidx.core.content.edit
import androidx.preference.CheckBoxPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import com.ichi2.anki.R
import com.ichi2.anki.forest.data.Events
import com.ichi2.anki.forest.data.ForestState
import com.ichi2.anki.forest.data.Payload
import com.ichi2.anki.preferences.SettingsFragment
import com.ichi2.anki.preferences.requirePreference
import com.ichi2.preferences.IncrementerNumberRangePreferenceCompat

/**
 * Settings > kuma3 > Nature > Customize (the add-on's NaturePage): the level's marks and numbers, changed. The rows keep nothing of
 * their own: every change rewrites the one string `kuma3_forest_nature_custom` through [Events.customValues] (only what differs from
 * the level's own), so a row put back to the level's own value leaves it.
 */
class Kuma3NatureFragment : SettingsFragment() {
    override val preferenceResource: Int
        get() = R.xml.preferences_kuma3_nature
    override val analyticsScreenNameConstant: String
        get() = "prefs.kuma3_nature"

    private val level get() = Events.natureLevel(Kuma3Settings.forestNature)

    /** The level as it is now: its own marks and numbers with the changes on top. */
    private fun rules() = Events.rules(level, ForestState.parse(Kuma3Settings.forestNatureCustom))

    private fun number(key: Int) = requirePreference<IncrementerNumberRangePreferenceCompat>(key)

    private fun mark(key: Int) = requirePreference<CheckBoxPreference>(key)

    private fun save(
        name: String,
        value: Any,
    ) {
        val custom = Events.customValues(level, rules() + (name to value))
        val key = getString(R.string.kuma3_forest_nature_custom_key)
        preferenceManager.sharedPreferences?.edit {
            if (custom.isEmpty()) remove(key) else putString(key, Payload.toJson(custom).toString())
        }
        refresh()
    }

    override fun initSubscreen() {
        for ((key, name) in listOf(
            R.string.kuma3_nature_fire_from_key to "fire_from",
            R.string.kuma3_nature_fire_heal_key to "fire_heal",
            R.string.kuma3_nature_strike_after_key to "strike_after",
            R.string.kuma3_nature_grass_after_key to "grass_after",
        )) {
            // (the dialog clamps what is typed to the range; a number put back to the level's own is no change)
            number(key).setOnPreferenceChangeListener { _, v ->
                save(name, v as Int)
                true
            }
        }
        for ((key, name) in listOf(
            R.string.kuma3_nature_crows_key to "crows",
            R.string.kuma3_nature_grass_key to "grass",
            R.string.kuma3_nature_tumbleweeds_key to "tumbleweeds",
        )) {
            mark(key).setOnPreferenceChangeListener { _, v ->
                save(name, v as Boolean)
                true
            }
        }
        requirePreference<Preference>(R.string.kuma3_nature_restart_key).setOnPreferenceClickListener {
            preferenceManager.sharedPreferences?.edit { remove(getString(R.string.kuma3_forest_nature_custom_key)) }
            refresh()
            true
        }
        refresh()
    }

    /** The title, the note, the rows the level shows, their values and summaries, for the values as they are. */
    private fun refresh() {
        val values = resources.getStringArray(R.array.kuma3_forest_nature_values)
        val name = resources.getStringArray(R.array.kuma3_forest_nature_labels)[values.indexOf(level).coerceAtLeast(0)]
        val own = Events.ownRules(level)
        val now = rules()
        val mix = Events.customValues(level, ForestState.parse(Kuma3Settings.forestNatureCustom)).isNotEmpty()
        preferenceScreen.title = getString(if (mix) R.string.kuma3_nature_title_mix else R.string.kuma3_nature_title, name)
        // (the toolbar was titled when the view was made: again now)
        if (view != null) binding.toolbar.title = preferenceScreen.title
        requirePreference<Preference>(R.string.kuma3_nature_note_key).summary =
            getString(if (mix) R.string.kuma3_nature_note_mix else R.string.kuma3_nature_note_own)
        requirePreference<PreferenceCategory>(R.string.kuma3_nature_cost_key).title =
            getString(
                when (level) {
                    "wild" -> R.string.kuma3_nature_fire
                    "merciless" -> R.string.kuma3_nature_asteroid
                    else -> R.string.kuma3_nature_ponds
                },
            )
        requirePreference<Preference>(R.string.kuma3_nature_ponds_key).isVisible = level == "peaceful"
        number(R.string.kuma3_nature_fire_from_key).isVisible = level == "wild"
        number(R.string.kuma3_nature_fire_heal_key).isVisible = level == "wild"
        number(R.string.kuma3_nature_strike_after_key).isVisible = level == "merciless"
        showNumber(
            R.string.kuma3_nature_fire_from_key,
            "fire_from",
            R.plurals.kuma3_nature_days_without_reviews,
            R.string.kuma3_nature_smoke_hint,
            now,
            own,
        )
        showNumber(R.string.kuma3_nature_fire_heal_key, "fire_heal", R.plurals.kuma3_nature_days_of_study, null, now, own)
        showNumber(
            R.string.kuma3_nature_strike_after_key,
            "strike_after",
            R.plurals.kuma3_nature_days_without_reviews,
            R.string.kuma3_nature_asteroid_hint,
            now,
            own,
        )
        showNumber(R.string.kuma3_nature_grass_after_key, "grass_after", R.plurals.kuma3_nature_days_without_new_cards, null, now, own)
        for ((key, name) in listOf(
            R.string.kuma3_nature_crows_key to "crows",
            R.string.kuma3_nature_grass_key to "grass",
            R.string.kuma3_nature_tumbleweeds_key to "tumbleweeds",
        )) {
            mark(key).isChecked = now[name] == true
        }
        requirePreference<Preference>(R.string.kuma3_nature_restart_key).apply {
            title = getString(R.string.kuma3_nature_restart, name)
            isVisible = mix
        }
    }

    /** A number row: its value (and the level's own beside it while it differs), then its hint. */
    private fun showNumber(
        key: Int,
        name: String,
        plural: Int,
        hint: Int?,
        now: Map<String, Any>,
        own: Map<String, Any>,
    ) {
        val n = now.getValue(name) as Int
        val pref = number(key)
        pref.setValue(n)
        var line = resources.getQuantityString(plural, n, n)
        if (n != own[name]) line = getString(R.string.kuma3_nature_changed, line, levelName(), own[name] as Int)
        pref.summary = if (hint == null) line else "$line\n${getString(hint)}"
    }

    private fun levelName(): String {
        val values = resources.getStringArray(R.array.kuma3_forest_nature_values)
        return resources.getStringArray(R.array.kuma3_forest_nature_labels)[values.indexOf(level).coerceAtLeast(0)]
    }
}
