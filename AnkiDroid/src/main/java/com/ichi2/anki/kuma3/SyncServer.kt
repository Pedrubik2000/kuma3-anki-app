// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import android.content.SharedPreferences
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.isVisible
import com.ichi2.anki.CollectionManager.TR
import com.ichi2.anki.R
import com.ichi2.anki.SyncPreferences
import com.ichi2.anki.account.LoginFragment
import com.ichi2.anki.settings.Prefs
import com.ichi2.anki.ui.internationalization.sentenceCase
import com.ichi2.ui.FixedTextView
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The user's own sync server, asked for on the first run by [SyncServerFragment].
 *
 * It is only kept in the settings of Settings > Sync > Custom sync server, so it can be seen,
 * changed and switched off there.
 */
object SyncServer {
    sealed interface Address {
        data class Valid(
            val url: String,
        ) : Address

        data class Invalid(
            @StringRes val reason: Int,
        ) : Address
    }

    private val schemeRegex = Regex("^([a-z][a-z0-9+.-]*):/", RegexOption.IGNORE_CASE)

    /** Checks an address by the same rule as the settings page, and adds `https://` if it has no scheme */
    fun parse(typed: String): Address {
        val text = typed.trim()
        if (text.isEmpty()) return Address.Invalid(R.string.kuma3_sync_server_error_empty)
        val scheme = schemeRegex.find(text)?.run { groupValues[1].lowercase() }
        if (scheme != null && scheme != "https" && scheme != "http") {
            return Address.Invalid(R.string.kuma3_sync_server_error_scheme)
        }
        val url =
            (if (scheme == null) "https://$text" else text).toHttpUrlOrNull()
                ?: return Address.Invalid(R.string.kuma3_sync_server_error_address)
        // the backend drops the last part of a path which doesn't end with a slash
        val withSlash = url.newBuilder().addPathSegment("").build()
        return Address.Valid(withSlash.toString())
    }

    /** The server used instead of AnkiWeb, or `null` */
    val current: String?
        get() = Prefs.customSyncUri?.takeIf { Prefs.isCustomSyncEnabled && it.isNotEmpty() }

    fun use(url: String) =
        edit {
            putString(SyncPreferences.CUSTOM_SYNC_URI, url)
            putBoolean(SyncPreferences.CUSTOM_SYNC_ENABLED, true)
        }

    /** Switches back to AnkiWeb. The address stays in the settings, switched off */
    fun useAnkiWeb() {
        if (Prefs.isCustomSyncEnabled) edit { putBoolean(SyncPreferences.CUSTOM_SYNC_ENABLED, false) }
    }

    private fun edit(change: SharedPreferences.Editor.() -> Unit) =
        Prefs.sharedPrefs.edit {
            change()
            // as the settings page does: this may still point to the previous server
            remove(SyncPreferences.CURRENT_SYNC_URI)
        }
}

/** With an own server, the login screen names it and leaves out what only AnkiWeb has */
fun LoginFragment.showSyncServer() {
    val server = SyncServer.current ?: return
    (requireActivity() as AppCompatActivity).supportActionBar?.title = TR.sentenceCase.logIn
    val view = requireView()
    listOf(
        R.id.reset_password_button,
        R.id.no_account_text,
        R.id.no_account_not_affiliated,
        R.id.sign_up_button,
        R.id.lost_mail_instructions,
    ).forEach { view.findViewById<View>(it).isVisible = false }
    val name =
        FixedTextView(requireContext()).apply {
            id = R.id.kuma3_sync_server
            text = getString(R.string.kuma3_sync_server_login, server)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, resources.getDimensionPixelSize(R.dimen.content_vertical_padding))
        }
    val column = view.findViewById<LinearLayout>(R.id.MyAccountLayout)
    column.addView(name, column.indexOfChild(view.findViewById(R.id.username_layout)))
}
