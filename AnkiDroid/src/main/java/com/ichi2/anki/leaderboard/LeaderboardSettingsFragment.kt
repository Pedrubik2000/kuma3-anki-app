// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.graphics.Color
import androidx.appcompat.app.AlertDialog
import com.google.android.material.color.MaterialColors
import com.ichi2.anki.R

class LeaderboardSettingsFragment : LbScreen() {
    override val title = R.string.kuma3_lb_settings_title

    override fun signature(): Any =
        listOf(
            Leaderboard.username,
            Leaderboard.groups,
            Leaderboard.friends,
            Leaderboard.hidden,
            Leaderboard.homeScope,
            Leaderboard.maxUsers,
        )

    override fun build(context: Context) {
        val activity = requireActivity()
        val signedIn = Leaderboard.isSignedIn

        fun add(
            title: Int,
            subtitle: String?,
            icon: Int? = null,
            onClick: () -> Unit,
        ) = content.addView(rowView(context, getString(title), subtitle, icon = icon, indent = icon == null, onClick = onClick))
        add(
            R.string.kuma3_lb_account,
            if (signedIn) getString(R.string.kuma3_lb_signed_in_sub, Leaderboard.username) else getString(R.string.kuma3_lb_not_signed_in),
            R.drawable.ic_switch_profile,
        ) { open(LbAccountFragment::class) }
        if (!signedIn) return
        add(
            R.string.kuma3_lb_groups,
            Leaderboard.groups.joinToString(", ").ifEmpty {
                getString(R.string.kuma3_lb_none)
            },
            R.drawable.ic_people_black_24dp,
        ) {
            open(LbGroupsFragment::class)
        }
        add(
            R.string.kuma3_lb_friends,
            getString(R.string.kuma3_lb_friends_hidden, Leaderboard.friends.size, Leaderboard.hidden.size),
            R.drawable.ic_people_black_24dp,
        ) { open(LbFriendsFragment::class) }
        add(
            R.string.kuma3_lb_profile,
            getString(R.string.kuma3_lb_profile_sub),
            R.drawable.ic_mode_edit_white,
        ) { open(LbProfileFragment::class) }
        content.addView(sectionLabel(context, getString(R.string.kuma3_lb_home_box)))
        add(R.string.kuma3_lb_tab_home, scopeLabel(context, Leaderboard.homeScope)) { activity.chooseHomeScope { rebuild() } }
        add(R.string.kuma3_lb_users_shown, Leaderboard.maxUsers.toString()) { activity.askLeaderboardMaxUsers { rebuild() } }
        content.addView(
            switchRow(
                context,
                getString(R.string.kuma3_lb_keep_in_view),
                getString(R.string.kuma3_lb_keep_in_view_sub),
                Leaderboard.focusOnUser,
                indent = true,
            ) {
                Leaderboard.focusOnUser = it
                LeaderboardFooter.refresh()
            },
        )
        content.addView(
            switchRow(context, getString(R.string.kuma3_lb_medals_names), null, Leaderboard.showMedals, indent = true) {
                Leaderboard.showMedals = it
                LeaderboardFooter.refresh()
            },
        )
        add(R.string.kuma3_lb_columns, null) { pickColumns() }
        content.addView(sectionLabel(context, getString(R.string.kuma3_lb_sync)))
        content.addView(
            switchRow(
                context,
                getString(R.string.kuma3_lb_upload_after),
                getString(R.string.kuma3_lb_upload_after_sub),
                Leaderboard.uploadAfterReviews,
                indent = true,
            ) {
                Leaderboard.uploadAfterReviews = it
            },
        )
        val red = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.RED)
        content.addView(
            rowView(
                context,
                getString(R.string.kuma3_lb_sign_out),
                titleColor = red,
                icon = R.drawable.ic_baseline_arrow_back_24,
            ) {
                signOut()
            },
        )
    }

    private fun signOut() {
        Leaderboard.signOut()
        LeaderboardFooter.refresh()
        requireActivity().finish()
    }

    private fun pickColumns() {
        val keys = COLUMNS.map { it.key } + "flag"
        val labels = COLUMNS.map { getString(it.label) } + getString(R.string.kuma3_lb_country)
        val chosen = Leaderboard.columns
        val checked = BooleanArray(keys.size) { keys[it] in chosen }
        AlertDialog
            .Builder(requireContext())
            .setTitle(R.string.kuma3_lb_columns_title)
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, which, on -> checked[which] = on }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                Leaderboard.columns = keys.filterIndexed { i, _ -> checked[i] }.toSet()
                LeaderboardFooter.refresh()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
