// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import com.ichi2.anki.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

enum class Sort(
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
        friends: Set<String>,
    ) = when {
        scope == "friends" -> row.me || row.name in friends
        scope == "country" -> row.country.isNotEmpty() && row.country == Leaderboard.country
        scope.startsWith("group:") ->
            scope.removePrefix("group:").replace(" ", "").let { wanted -> row.groups.any { it.replace(" ", "") == wanted } }
        else -> true
    }

    fun board(
        scope: String,
        sort: Sort = Leaderboard.sort,
    ): Leaderboard.Board {
        val friends = Leaderboard.friends
        val pool = people.filter { matches(scope, it, friends) }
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
        val hidden = Leaderboard.hidden
        return Leaderboard.Board(ranked.filter { it.me || it.name !in hidden }, updatedMillis, ranked.size)
    }

    private fun quiet(row: Leaderboard.Row) = row.copy(reviews = 0, minutes = 0.0, streak = 0, month = 0, retention = 0.0, active = false)

    fun person(name: String): Leaderboard.Row? =
        people.firstOrNull { it.name == name }?.let {
            if (it.lastSync > since) it.copy(active = true, online = it.lastSync > dayStart) else quiet(it)
        }

    fun everyone() = people.map { it.copy(online = it.lastSync > dayStart) }.associateBy { it.name }

    fun countries(): List<CountryRow> =
        people
            .filter { it.lastSync > since && it.country.isNotEmpty() }
            .groupBy { it.country }
            .map { (code, list) -> Triple(code, list.size, list.sumOf { it.reviews }) }
            .sortedByDescending { it.third }
            .mapIndexed { index, (code, users, reviews) -> CountryRow(index + 1, code, users, reviews, code == Leaderboard.country) }

    fun league(name: String): LeagueBoard {
        val ranked =
            leagues
                .filter { it.league == name && it.xp != 0 }
                .mapIndexed { index, row -> LeagueRow(index + 1, row.name, row.xp, row.retention, row.league, row.me) }
        val hidden = Leaderboard.hidden
        return LeagueBoard(ranked.filter { it.me || it.name !in hidden }, ranked.size)
    }
}

internal object Boards {
    @Volatile
    private var memo: Pair<String, Snapshot>? = null

    suspend fun snapshot(): Snapshot? =
        withContext(Dispatchers.Default) {
            val dayStart = dayStart(LocalDateTime.now(), Leaderboard.newDayHour)
            val key =
                listOf(Leaderboard.username, Leaderboard.cacheFile.lastModified(), Leaderboard.updatedMillis, dayStart).joinToString("|")
            memo?.takeIf { it.first == key }?.let { return@withContext it.second }
            read(dayStart)?.also { memo = key to it }
        }

    private fun read(dayStart: LocalDateTime): Snapshot? {
        val reply =
            try {
                JSONArray(Leaderboard.cacheFile.readText())
            } catch (e: Exception) {
                Leaderboard.cacheFile.delete()
                return null
            }
        val me = Leaderboard.username
        val leagues = ArrayList<LeagueRow>()
        val leagueOf = HashMap<String, String>()
        val medals = HashMap<String, Triple<Int, Int, Int>>()
        val leagueItems = reply.optJSONArray(1) ?: JSONArray()
        for (i in 0 until leagueItems.length()) {
            val item = leagueItems.optJSONArray(i) ?: continue
            val name = item.optString(0).substringBefore(" |")
            val league = if (item.isNull(5)) "" else item.optString(5)
            if (league.isNotEmpty()) leagueOf[name] = league
            leagues += LeagueRow(0, name, item.optInt(1), item.optDouble(4, 0.0), league, name == me)
            val history = if (item.isNull(6)) null else runCatching { JSONObject(item.optString(6)) }.getOrNull()
            val won = history?.let { Triple(it.optInt("gold"), it.optInt("silver"), it.optInt("bronze")) }
            if (won != null && won.first + won.second + won.third > 0) medals[name] = won
        }
        val users = reply.optJSONArray(0) ?: JSONArray()
        val people = ArrayList<Leaderboard.Row>()
        for (i in 0 until users.length()) {
            val item = users.optJSONArray(i) ?: continue
            val name = item.optString(0).substringBefore(" |")
            val groups = mutableListOf<String>()
            if (!item.isNull(6) && item.optString(6).isNotEmpty()) groups += item.optString(6)
            if (!item.isNull(9)) {
                runCatching { JSONArray(item.optString(9)).let { extra -> repeat(extra.length()) { groups += extra.getString(it) } } }
            }
            val synced = runCatching { LocalDateTime.parse(item.optString(4).replace(' ', 'T')) }.getOrNull() ?: continue
            val won = medals[name]
            people +=
                Leaderboard.Row(
                    rank = 0,
                    name = name,
                    reviews = item.optInt(2),
                    minutes = item.optDouble(3, 0.0),
                    streak = item.optInt(1),
                    month = item.optInt(5),
                    retention = item.optDouble(8, 0.0),
                    country =
                        if (item.isNull(7)) {
                            ""
                        } else {
                            item
                                .optString(7)
                                .replace(" ", "")
                                .takeUnless { it == "Country" }
                                .orEmpty()
                        },
                    league = leagueOf[name],
                    me = name == me,
                    active = true,
                    gold = won?.first ?: 0,
                    silver = won?.second ?: 0,
                    bronze = won?.third ?: 0,
                    groups = groups,
                    lastSync = synced,
                )
        }
        return Snapshot(people, leagues, dayStart, Leaderboard.updatedMillis).also { Leaderboard.myLeague = it.myLeague }
    }
}
