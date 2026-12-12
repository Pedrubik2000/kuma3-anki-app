// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import com.ichi2.anki.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

internal enum class Sort(
    val wire: String,
    val label: Int,
    val value: (Leaderboard.Row) -> Double,
) {
    Reviews("Cards", R.string.kuma3_lb_reviews, { it.reviews.toDouble() }),
    Time("Time_Spend", R.string.kuma3_lb_time, { it.minutes }),
    Streak("Streak", R.string.kuma3_lb_streak, { it.streak.toDouble() }),
    Month("Month", R.string.kuma3_lb_past_31_days, { it.month.toDouble() }),
    Retention("Retention", R.string.kuma3_lb_retention, { it.retention }),
}

internal val LEAGUES = listOf("Alpha", "Beta", "Gamma", "Delta")

internal class Viewer(
    val country: String = Leaderboard.country,
    val friends: Set<String> = Leaderboard.friends,
    val hidden: Set<String> = Leaderboard.hidden,
)

internal data class LeagueRow(
    val rank: Int,
    val name: String,
    val xp: Int,
    val retention: Double,
    val league: String,
    val me: Boolean,
)

internal data class LeagueBoard(
    val rows: List<LeagueRow>,
    val total: Int,
)

internal class CountryRow(
    val rank: Int,
    val code: String,
    val users: Int,
    val reviews: Int,
    val mine: Boolean,
)

internal class Snapshot(
    val people: List<Leaderboard.Row>,
    val leagues: List<LeagueRow>,
    val dayStart: LocalDateTime,
    val updatedMillis: Long,
) {
    private val since: LocalDateTime get() = dayStart.minusDays(1)

    val myLeague: String
        get() =
            leagues.firstOrNull { it.me }?.league?.takeIf { it in LEAGUES }
                ?: people.firstOrNull { it.me }?.league?.takeIf { it in LEAGUES }
                ?: "Delta"

    private fun matches(
        scope: String,
        row: Leaderboard.Row,
        viewer: Viewer,
    ) = when {
        scope == "friends" -> row.me || row.name in viewer.friends
        scope == "country" -> row.country.isNotEmpty() && row.country == viewer.country
        scope.startsWith("group:") -> normal(scope.removePrefix("group:")).let { wanted -> row.groups.any { normal(it) == wanted } }
        else -> true
    }

    fun board(
        scope: String,
        sort: Sort = Leaderboard.sort,
        viewer: Viewer = Viewer(),
    ): Leaderboard.Board {
        val pool = people.filter { matches(scope, it, viewer) }
        val monthAgo = dayStart.minusDays(30)
        val active =
            pool
                .filter { it.lastSync > since }
                .map { it.copy(active = true, online = it.lastSync > dayStart) }
                .sortedByDescending { sort.value(it) }
        val idle =
            if (scope == "global") {
                emptyList()
            } else {
                pool
                    .filter { it.lastSync <= since && (scope == "friends" || it.lastSync > monthAgo) }
                    .sortedByDescending { it.lastSync }
                    .map { quiet(it) }
            }
        val ranked = (active + idle).mapIndexed { index, row -> row.copy(rank = index + 1) }
        return Leaderboard.Board(ranked.filter { it.me || it.name !in viewer.hidden }, updatedMillis, ranked.size)
    }

    private fun quiet(row: Leaderboard.Row) = row.copy(reviews = 0, minutes = 0.0, streak = 0, month = 0, retention = 0.0, active = false)

    fun person(name: String): Leaderboard.Row? =
        people.firstOrNull { it.name == name }?.let {
            if (it.lastSync > since) it.copy(active = true, online = it.lastSync > dayStart) else quiet(it)
        }

    fun everyone() = people.map { it.copy(online = it.lastSync > dayStart) }.associateBy { it.name }

    fun countries(viewer: Viewer = Viewer()): List<CountryRow> =
        people
            .filter { it.lastSync > since && it.country.isNotEmpty() }
            .groupBy { it.country }
            .map { (code, list) -> Triple(code, list.size, list.sumOf { it.reviews }) }
            .sortedByDescending { it.third }
            .mapIndexed { index, (code, users, reviews) -> CountryRow(index + 1, code, users, reviews, code == viewer.country) }

    fun league(
        name: String,
        viewer: Viewer = Viewer(),
    ): LeagueBoard {
        val ranked =
            leagues
                .filter { it.league == name && it.xp != 0 }
                .mapIndexed { index, row -> LeagueRow(index + 1, row.name, row.xp, row.retention, row.league, row.me) }
        return LeagueBoard(ranked.filter { it.me || it.name !in viewer.hidden }, ranked.size)
    }
}

internal object Boards {
    @Volatile
    private var memo: Pair<String, Snapshot>? = null

    suspend fun snapshot(): Snapshot? =
        withContext(Dispatchers.Default) {
            val dayStart = dayStart(LocalDateTime.now(), Leaderboard.rolloverHour)
            val key =
                listOf(Leaderboard.username, Leaderboard.cacheFile.lastModified(), Leaderboard.updatedMillis, dayStart).joinToString("|")
            memo?.takeIf { it.first == key }?.let { return@withContext it.second }
            read(dayStart)?.also { memo = key to it }
        }

    private fun read(dayStart: LocalDateTime): Snapshot? {
        val (people, leagues) =
            try {
                parseSync(Leaderboard.cacheFile.readText(), Leaderboard.username)
            } catch (e: Exception) {
                Leaderboard.cacheFile.delete()
                return null
            }
        return Snapshot(people, leagues, dayStart, Leaderboard.updatedMillis)
    }
}

internal fun zone(
    rank: Int,
    total: Int,
    league: String,
): Int {
    val index = LEAGUES.indexOf(league)
    val edge = total * 20 / 100
    return when {
        index > 0 && rank <= edge -> 0
        index < LEAGUES.lastIndex && rank > total - edge -> 2
        else -> 1
    }
}

internal fun grade(
    position: Int,
    total: Int,
): Pair<Int, String> {
    val letters =
        mapOf(
            10 to "A+",
            20 to "A",
            30 to "B+",
            40 to "B",
            50 to "C+",
            60 to "C",
            70 to "D+",
            80 to "D",
            90 to "E",
            100 to "F",
        )
    val number = position.coerceIn(1, maxOf(1, total))
    val fifth = total * 20 / 100
    val band =
        when {
            total <= 10 -> number * 10
            number <= fifth -> if (number > fifth / 2) 20 else 10
            number <= total - fifth -> {
                val step = (total - fifth * 2) / 6
                when {
                    number <= fifth + step -> 30
                    number <= fifth + step * 2 -> 40
                    number <= fifth + step * 3 -> 50
                    number <= fifth + step * 4 -> 60
                    number <= fifth + step * 5 -> 70
                    else -> 80
                }
            }
            number <= total - fifth / 2 -> 90
            else -> 100
        }
    return band to letters.getValue(band)
}
