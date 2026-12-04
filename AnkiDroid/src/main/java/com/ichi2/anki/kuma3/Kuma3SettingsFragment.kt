// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import android.app.DatePickerDialog
import android.content.DialogInterface
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.ichi2.anki.BuildConfig
import com.ichi2.anki.R
import com.ichi2.anki.RwkvOffline
import com.ichi2.anki.forest.ForestPayload
import com.ichi2.anki.leaderboard.Leaderboard
import com.ichi2.anki.preferences.SettingsFragment
import com.ichi2.anki.preferences.requirePreference

/** Settings > kuma3: the switches of [Kuma3Settings]. */
class Kuma3SettingsFragment : SettingsFragment() {
    override val preferenceResource: Int
        get() = R.xml.preferences_kuma3
    override val analyticsScreenNameConstant: String
        get() = "prefs.kuma3"

    override fun initSubscreen() {
        // the leaderboard's default depends on the sign-in: show the value in effect
        requirePreference<SwitchPreferenceCompat>(R.string.kuma3_leaderboard_key).apply {
            isChecked = Kuma3Settings.leaderboard
            summary =
                if (Leaderboard.isSignedIn) {
                    getString(R.string.kuma3_pref_leaderboard_signed_in, Leaderboard.username)
                } else {
                    getString(R.string.kuma3_pref_leaderboard_signed_out)
                }
        }
        // the backend rebuilds the RWKV state for the new model or precision right away
        for (key in listOf(R.string.kuma3_rwkv_model_key, R.string.kuma3_rwkv_single_model_key, R.string.kuma3_rwkv_precision_key)) {
            requirePreference<Preference>(key).setOnPreferenceChangeListener { _, _ ->
                view?.post { RwkvOffline.prepareAfterOpen(requireContext().applicationContext, now = true) }
                true
            }
        }
        // the add-on's sceneries on offer today (a seasonal one only in its week), in the words its page uses
        // the summary says what the chosen level costs (a dialog message would hide the list of levels)
        requirePreference<ListPreference>(R.string.kuma3_forest_nature_key).summaryProvider =
            Preference.SummaryProvider<ListPreference> { pref ->
                val i = pref.findIndexOfValue(pref.value).coerceAtLeast(0)
                "${pref.entries[i]}\n${resources.getStringArray(R.array.kuma3_forest_nature_notes)[i]}"
            }
        requirePreference<ListPreference>(R.string.kuma3_forest_scenery_key).apply {
            // ponytail: reads the forest's locale file here, on the main thread (once per opening of this screen)
            val rows =
                runCatching {
                    ForestPayload.sceneryOptions(
                        java.time.LocalDate.now(),
                        if (java.util.Locale
                                .getDefault()
                                .language == "es"
                        ) {
                            "es"
                        } else {
                            "en"
                        },
                    )
                }.getOrDefault(emptyList())
            isVisible = rows.isNotEmpty() // (a broken scenery file: the forest draws nothing either)
            entries = rows.map { it.second }.toTypedArray()
            entryValues = rows.map { it.first }.toTypedArray()
            // nothing chosen yet, or a seasonal one whose week is over: the default (the first row), as the forest draws it
            if (rows.isNotEmpty() && rows.none { it.first == value }) value = rows.first().first
        }
        requirePreference<Preference>(R.string.kuma3_forest_from_key).apply {
            // (a value that is not a date counts as none, as the forest reads it)
            fun from() = runCatching { java.time.LocalDate.parse(Kuma3Settings.forestFrom.orEmpty()) }.getOrNull()

            fun showFrom() {
                val day = from()
                summary =
                    if (day == null) {
                        getString(R.string.kuma3_pref_forest_everything)
                    } else {
                        val format =
                            java.time.format.DateTimeFormatter
                                .ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                        getString(R.string.kuma3_pref_forest_from_summary, day.format(format))
                    }
            }
            showFrom()
            setOnPreferenceClickListener {
                val day = from() ?: java.time.LocalDate.now()
                DatePickerDialog(
                    requireContext(),
                    { _, year, month, dayOfMonth ->
                        Kuma3Settings.forestFrom =
                            java.time.LocalDate
                                .of(year, month + 1, dayOfMonth)
                                .toString()
                        showFrom()
                    },
                    day.year,
                    day.monthValue - 1,
                    day.dayOfMonth,
                ).apply {
                    datePicker.maxDate =
                        com.ichi2.anki.common.time.TimeManager.time
                            .intTimeMS()
                    setButton(DialogInterface.BUTTON_NEUTRAL, getString(R.string.kuma3_pref_forest_everything_button)) { _, _ ->
                        Kuma3Settings.forestFrom = ""
                        showFrom()
                    }
                }.show()
                true
            }
        }
        requirePreference<Preference>(R.string.kuma3_update_now_key).apply {
            val built =
                java.text.DateFormat
                    .getDateInstance()
                    .format(java.util.Date(BuildConfig.BUILD_TIME))
            summary = getString(R.string.kuma3_pref_update_now_summary, BuildConfig.GIT_COMMIT_HASH.take(10), built)
            if (Kuma3Update.available) {
                setOnPreferenceClickListener {
                    Kuma3Update.check(requireActivity())
                    true
                }
            } else {
                summary = getString(R.string.kuma3_pref_update_debug, summary)
                isEnabled = false
            }
        }
        requirePreference<SwitchPreferenceCompat>(R.string.kuma3_update_check_key).isEnabled = Kuma3Update.available
    }
}
