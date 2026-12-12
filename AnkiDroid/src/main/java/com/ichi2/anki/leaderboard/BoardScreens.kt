// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.text.format.DateUtils
import com.ichi2.anki.R

internal class ChipState(
    var group: String? = null,
    var countryChip: Int = 0,
    var league: String? = null,
)

internal class Screen(
    val table: Table,
    val labels: List<String> = emptyList(),
    val selected: Int = 0,
    val pick: (Int) -> Unit = {},
    val info: String? = null,
    val note: String? = null,
    val sort: Boolean = true,
    val chat: String? = null,
)

internal fun buildScreen(
    context: Context,
    snap: Snapshot,
    tab: Int,
    sort: Sort,
    state: ChipState,
): Screen =
    when (tab) {
        0 -> snap.board("global").let { Screen(peopleTable(context, it.rows, it.total, sort), chat = Leaderboard.chatUrls["_global"]) }
        1 -> countryScreen(context, snap, sort, state)
        2 ->
            snap.board("friends").let {
                Screen(
                    peopleTable(context, it.rows, it.total, sort),
                    note = context.getString(R.string.kuma3_lb_friends_empty).takeIf { Leaderboard.friends.isEmpty() },
                )
            }
        3 -> groupScreen(context, snap, sort, state)
        else -> leagueScreen(context, snap, state)
    }

private fun groupScreen(
    context: Context,
    snap: Snapshot,
    sort: Sort,
    state: ChipState,
): Screen {
    val groups = Leaderboard.groups
    val board = state.group?.let { snap.board("group:$it") }
    return Screen(
        peopleTable(context, board?.rows.orEmpty(), board?.total ?: 0, sort),
        groups,
        groups.indexOf(state.group),
        { state.group = groups[it] },
        note = context.getString(R.string.kuma3_lb_no_groups).takeIf { groups.isEmpty() },
        chat = state.group?.let { Leaderboard.chatUrls[it] },
    )
}

private fun countryScreen(
    context: Context,
    snap: Snapshot,
    sort: Sort,
    state: ChipState,
): Screen {
    val code = Leaderboard.country
    val own = Leaderboard.countries[code]?.name ?: code
    val labels = listOfNotNull(context.getString(R.string.kuma3_lb_countries), own.takeIf { code.isNotEmpty() })
    if (state.countryChip == 0 || code.isEmpty()) {
        val countries = snap.countries()
        return Screen(
            countryTable(context, countries),
            labels,
            0,
            { state.countryChip = it },
            note = context.getString(R.string.kuma3_lb_countries_footer, countries.size),
            sort = false,
        )
    }
    val board = snap.board("country")
    return Screen(
        peopleTable(context, board.rows, board.total, sort),
        labels,
        1,
        { state.countryChip = it },
        note = context.getString(R.string.kuma3_lb_country_footer, board.rows.size, own, board.rows.count { it.online }),
        chat = Leaderboard.chatUrls[code],
    )
}

private fun leagueScreen(
    context: Context,
    snap: Snapshot,
    state: ChipState,
): Screen {
    val selected = state.league ?: snap.myLeague
    val board = snap.league(selected)
    val (season, end) = Leaderboard.season
    val parts =
        listOfNotNull(
            season.takeIf { it.isNotEmpty() },
            end.takeIf { it > 0 }?.let {
                context.getString(
                    R.string.kuma3_lb_season_ends,
                    DateUtils.formatDateTime(
                        context,
                        it,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
                    ),
                )
            },
            board.rows.firstOrNull { it.me }?.let { context.getString(R.string.kuma3_lb_season_you, it.rank, board.total) },
        )
    return Screen(
        leagueTable(context, selected, board, snap.everyone()),
        LEAGUES,
        LEAGUES.indexOf(selected),
        { state.league = LEAGUES[it] },
        info = parts.joinToString(" · ").takeIf { parts.isNotEmpty() },
        note = context.getString(R.string.kuma3_lb_league_empty).takeIf { board.rows.isEmpty() },
        sort = false,
        chat = Leaderboard.chatUrls[selected],
    )
}
