// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import com.ichi2.anki.R
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.utils.ConfigAwareSingleFragmentActivity
import com.ichi2.anki.withProgress

fun showLeaderboard(activity: FragmentActivity) = with(activity) { if (Leaderboard.isSignedIn) openBoard() else showLeaderboardSignIn() }

private fun FragmentActivity.openBoard() = startActivity(ConfigAwareSingleFragmentActivity.getIntent(this, LeaderboardFragment::class))

internal fun FragmentActivity.refreshLeaderboard(onDone: () -> Unit = {}) {
    launchCatchingTask {
        withProgress(getString(R.string.kuma3_lb_loading)) { Leaderboard.sync() }
        LeaderboardFooter.refresh()
        onDone()
    }
}

private fun FragmentActivity.showLeaderboardSignIn() {
    val padding = (20 * resources.displayMetrics.density).toInt()
    val username = EditText(this).apply { hint = getString(R.string.kuma3_lb_username_hint) }
    val password =
        EditText(this).apply {
            hint = getString(R.string.kuma3_lb_password_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
    val form =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(username)
            addView(password)
        }
    AlertDialog
        .Builder(this)
        .setTitle("Anki Leaderboard")
        .setMessage(R.string.kuma3_lb_sign_in_message)
        .setView(form)
        .setPositiveButton(R.string.kuma3_lb_sign_in) { _, _ ->
            launchCatchingTask {
                withProgress(getString(R.string.kuma3_lb_signing_in)) {
                    Leaderboard.signIn(username.text.toString().trim(), password.text.toString())
                }
                refreshLeaderboard { openBoard() }
            }
        }.setNegativeButton(android.R.string.cancel, null)
        .show()
}

internal fun FragmentActivity.chooseHomeScope() {
    val scopes = mutableListOf("global" to getString(R.string.kuma3_lb_global), "friends" to getString(R.string.kuma3_lb_friends))
    if (Leaderboard.country.isNotEmpty()) scopes += "country" to scopeLabel(this, "country")
    Leaderboard.groups.forEach { scopes += "group:$it" to it }
    AlertDialog
        .Builder(this)
        .setTitle(R.string.kuma3_lb_home_shows)
        .setItems(scopes.map { it.second }.toTypedArray()) { _, which ->
            Leaderboard.homeScope = scopes[which].first
            LeaderboardFooter.refresh()
        }.show()
}

internal fun scopeLabel(
    context: android.content.Context,
    scope: String,
) = when {
    scope == "global" -> context.getString(R.string.kuma3_lb_global)
    scope == "friends" -> context.getString(R.string.kuma3_lb_friends)
    scope == "country" -> Leaderboard.countries[Leaderboard.country]?.name ?: Leaderboard.country
    else -> scope.removePrefix("group:")
}

internal fun FragmentActivity.showLeaderboardOptions(changed: () -> Unit) {
    fun onOff(value: Boolean) = getString(if (value) R.string.kuma3_on else R.string.kuma3_off)
    val items =
        arrayOf(
            getString(R.string.kuma3_lb_users_home, Leaderboard.maxUsers),
            getString(R.string.kuma3_lb_focus, onOff(Leaderboard.focusOnUser)),
            getString(R.string.kuma3_lb_medals, onOff(Leaderboard.showMedals)),
            getString(R.string.kuma3_lb_upload, onOff(Leaderboard.uploadAfterReviews)),
            getString(R.string.kuma3_lb_hidden_people, Leaderboard.hidden.size),
            getString(R.string.kuma3_lb_sign_out),
        )
    AlertDialog
        .Builder(this)
        .setTitle(getString(R.string.kuma3_lb_signed_in_as, Leaderboard.username))
        .setItems(items) { _, which ->
            when (which) {
                0 -> askLeaderboardMaxUsers(changed)
                1 -> Leaderboard.focusOnUser = !Leaderboard.focusOnUser
                2 -> Leaderboard.showMedals = !Leaderboard.showMedals
                3 -> Leaderboard.uploadAfterReviews = !Leaderboard.uploadAfterReviews
                4 -> showHiddenPeople(changed)
                else -> {
                    Leaderboard.signOut()
                    LeaderboardFooter.refresh()
                    finish()
                    return@setItems
                }
            }
            LeaderboardFooter.refresh()
            changed()
            if (which in 1..3) showLeaderboardOptions(changed)
        }.show()
}

private fun FragmentActivity.showHiddenPeople(changed: () -> Unit) {
    val names = Leaderboard.hidden.sorted()
    val dialog = AlertDialog.Builder(this).setTitle(R.string.kuma3_lb_hidden_title)
    if (names.isEmpty()) {
        dialog.setMessage(R.string.kuma3_lb_hidden_none)
    } else {
        dialog.setItems(names.toTypedArray()) { _, which ->
            Leaderboard.hidden -= names[which]
            LeaderboardFooter.refresh()
            changed()
            showHiddenPeople(changed)
        }
    }
    dialog.setNegativeButton(R.string.close, null).show()
}

private fun FragmentActivity.askLeaderboardMaxUsers(changed: () -> Unit) {
    val padding = (20 * resources.displayMetrics.density).toInt()
    val number =
        EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(Leaderboard.maxUsers.toString())
            selectAll()
        }
    AlertDialog
        .Builder(this)
        .setTitle(R.string.kuma3_lb_users_home_title)
        .setMessage(getString(R.string.kuma3_lb_users_home_message, Leaderboard.MAX_HOME_USERS))
        .setView(
            FrameLayout(this).apply {
                setPadding(padding, 0, padding, 0)
                addView(number)
            },
        ).setPositiveButton(android.R.string.ok) { _, _ ->
            number.text
                .toString()
                .toIntOrNull()
                ?.let { Leaderboard.maxUsers = it }
            LeaderboardFooter.refresh()
            showLeaderboardOptions(changed)
        }.setNegativeButton(android.R.string.cancel) { _, _ -> showLeaderboardOptions(changed) }
        .show()
}
