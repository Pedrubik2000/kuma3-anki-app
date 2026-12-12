// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import com.ichi2.anki.R
import java.util.Locale

internal val LEAGUES = listOf("Alpha", "Beta", "Gamma", "Delta")

private fun number(value: Int) = String.format(Locale.US, "%,d", value)

private fun clock(minutes: Double) = String.format(Locale.US, "%02d:%02d", minutes.toInt() / 60, minutes.toInt() % 60)

internal fun shieldPath(
    league: String?,
    rank: Int,
    total: Int,
) = league?.let {
    String.format(Locale.US, "league_shields/%s_%02d.png", it.lowercase(Locale.US), SHIELD_NUMBER.getValue(grade(rank, total).first))
}

internal fun peopleTable(
    context: Context,
    rows: List<Leaderboard.Row>,
    total: Int,
    sort: Sort,
): Table {
    val showMedals = Leaderboard.showMedals
    val columns =
        listOfNotNull(
            when (sort) {
                Sort.Month -> context.getString(R.string.kuma3_lb_past_31_days) to 72
                Sort.Retention -> context.getString(R.string.kuma3_lb_retention_short) to 60
                else -> null
            },
            context.getString(R.string.kuma3_lb_reviews) to 52,
            context.getString(R.string.kuma3_lb_time) to 52,
            context.getString(R.string.kuma3_lb_streak) to 58,
        )
    val lines =
        rows.map { row ->
            Line(
                name = row.displayName(showMedals),
                values =
                    listOfNotNull(
                        when (sort) {
                            Sort.Month -> number(row.month)
                            Sort.Retention -> String.format(Locale.US, "%.1f%%", row.retention)
                            else -> null
                        },
                        number(row.reviews),
                        clock(row.minutes),
                        "${number(row.streak)} d",
                    ),
                key = row.name,
                rank = row.rank.toString(),
                avatar = true,
                online = row.online,
                shield = shieldPath(row.league, row.rank, total),
                flag = Leaderboard.countries[row.country]?.flag,
                me = row.me,
                first = row.active && row.rank == 1,
                dim = !row.active,
            )
        }
    return Table(context.getString(R.string.kuma3_lb_user), columns, lines, flagColumn = true, shields = rows.any { it.league != null })
}

internal fun countryTable(
    context: Context,
    rows: List<CountryRow>,
): Table =
    Table(
        context.getString(R.string.kuma3_lb_country),
        listOf(
            context.getString(R.string.kuma3_lb_users) to 52,
            context.getString(R.string.kuma3_lb_reviews) to 72,
            context.getString(R.string.kuma3_lb_per_user) to 64,
        ),
        rows.map { row ->
            val country = Leaderboard.countries[row.code]
            Line(
                name = country?.name ?: row.code,
                values = listOf(number(row.users), number(row.reviews), number(row.reviews / row.users)),
                rank = row.rank.toString(),
                flag = country?.flag,
                me = row.mine,
                first = row.rank == 1,
            )
        },
    )

private const val PROMOTION = 0x3343A047
private const val RELEGATION = 0x33E53935
private const val STAY = 0x1F808080

internal fun leagueTable(
    context: Context,
    league: String,
    board: LeagueBoard,
    people: Map<String, Leaderboard.Row>,
): Table {
    val rows = board.rows
    val index = LEAGUES.indexOf(league)
    val edge = board.total * 20 / 100

    fun zone(rank: Int) =
        when {
            index > 0 && rank <= edge -> 0
            index < LEAGUES.lastIndex && rank > board.total - edge -> 2
            else -> 1
        }
    val lines = ArrayList<Line>()
    var current = -1
    for (row in rows) {
        val zone = zone(row.rank)
        if (zone != current) {
            current = zone
            lines +=
                when (zone) {
                    0 -> Line(context.getString(R.string.kuma3_lb_promotion, edge, LEAGUES[index - 1]), tint = PROMOTION)
                    2 -> Line(context.getString(R.string.kuma3_lb_relegation, edge, LEAGUES[index + 1]), tint = RELEGATION)
                    else -> Line(context.getString(R.string.kuma3_lb_stay, league), tint = STAY)
                }
        }
        val person = people[row.name]
        lines +=
            Line(
                name = row.name,
                values = listOf(number(row.xp), String.format(Locale.US, "%.0f%%", row.retention)),
                key = row.name,
                rank = row.rank.toString(),
                avatar = true,
                online = person?.online == true,
                flag = person?.let { Leaderboard.countries[it.country] }?.flag,
                me = row.me,
                first = row.rank == 1,
            )
    }
    return Table(
        context.getString(R.string.kuma3_lb_user),
        listOf(context.getString(R.string.kuma3_lb_xp) to 64, context.getString(R.string.kuma3_lb_retention_short) to 60),
        lines,
    )
}
