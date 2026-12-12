// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.R
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.withProgress
import kotlinx.coroutines.launch

fun showLeaderboard(activity: FragmentActivity) =
    with(activity) { if (Leaderboard.isSignedIn) open(LeaderboardFragment::class) else open(LbAccountFragment::class) }

internal fun FragmentActivity.refreshLeaderboard(onDone: () -> Unit = {}) {
    launchCatchingTask {
        withProgress(getString(R.string.kuma3_lb_loading)) { Leaderboard.sync() }
        onDone()
    }
}

internal fun FragmentActivity.chooseHomeScope(onDone: () -> Unit = {}) {
    lifecycleScope.launch {
        val league = Boards.snapshot()?.myLeague ?: "Delta"
        val scopes =
            buildList {
                add("global" to getString(R.string.kuma3_lb_global))
                if (Leaderboard.country.isNotEmpty()) {
                    add("country" to getString(R.string.kuma3_lb_scope_country, scopeLabel(this@chooseHomeScope, "country")))
                }
                add("friends" to getString(R.string.kuma3_lb_friends))
                Leaderboard.groups.forEach { add("group:$it" to getString(R.string.kuma3_lb_scope_group, it)) }
                add("league" to getString(R.string.kuma3_lb_scope_league, league))
            }
        AlertDialog
            .Builder(this@chooseHomeScope)
            .setTitle(R.string.kuma3_lb_tab_home)
            .setSingleChoiceItems(
                scopes.map { it.second }.toTypedArray(),
                scopes.indexOfFirst { it.first == Leaderboard.homeScope },
            ) { dialog, which ->
                Leaderboard.homeScope = scopes[which].first
                dialog.dismiss()
                onDone()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

internal fun scopeLabel(
    context: Context,
    scope: String,
) = when {
    scope == "global" -> context.getString(R.string.kuma3_lb_global)
    scope == "friends" -> context.getString(R.string.kuma3_lb_friends)
    scope == "country" -> Leaderboard.countries[Leaderboard.country]?.name ?: Leaderboard.country
    scope == "league" -> context.getString(R.string.kuma3_lb_league)
    else -> scope.removePrefix("group:")
}

internal fun FragmentActivity.askLeaderboardMaxUsers(changed: () -> Unit) {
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
            changed()
        }.setNegativeButton(android.R.string.cancel, null)
        .show()
}
