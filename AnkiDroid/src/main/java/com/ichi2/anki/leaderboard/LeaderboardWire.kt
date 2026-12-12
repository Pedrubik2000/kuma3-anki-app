// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalDateTime

internal fun normal(name: String) = name.replace(" ", "")

internal fun cleanCountry(raw: String) = normal(raw).takeUnless { it == "Country" }.orEmpty()

private fun JSONArray.str(index: Int) = if (isNull(index)) "" else optString(index)

private fun JSONArray.strings() = List(length()) { getString(it) }

internal fun parseText(reply: String) = JSONTokener(reply).nextValue() as? String ?: ""

internal fun parseNames(reply: String) = JSONArray(reply).strings()

internal fun parseUserInfo(reply: String): UserInfo? {
    val info = JSONArray(reply)
    if (info.length() < 2) return null
    return UserInfo(info.str(0), (info.optJSONArray(1) ?: JSONArray()).strings(), info.str(2), parseMedals(info.str(3)), info.str(4))
}

private fun parseMedals(history: String): List<Triple<Int, String, Int>> {
    val results = runCatching { JSONObject(history).getJSONObject("results") }.getOrNull() ?: return emptyList()
    val leagues = results.optJSONArray("leagues") ?: return emptyList()
    val seasons = results.optJSONArray("seasons") ?: return emptyList()
    val ranks = results.optJSONArray("rank") ?: return emptyList()
    return List(minOf(leagues.length(), seasons.length(), ranks.length())) {
        Triple(seasons.optInt(it), leagues.optString(it), ranks.optInt(it))
    }.filter { it.third in 1..3 }
        .sortedByDescending { it.first }
        .take(4)
}

internal fun parseSeason(reply: String): Season {
    val json = JSONArray(reply)

    fun time(index: Int): LocalDateTime {
        val parts = json.getJSONArray(index)
        return LocalDateTime.of(parts.getInt(0), parts.getInt(1), parts.getInt(2), parts.getInt(3), parts.getInt(4), parts.getInt(5))
    }
    return Season(time(0), time(1), json.str(2))
}

internal fun parseIconNames(reply: String): Map<String, String> =
    when (val json = JSONTokener(reply).nextValue()) {
        is JSONObject -> json.keys().asSequence().associateWith { json.getString(it) }
        is JSONArray -> (0 until json.length()).associate { json.getJSONArray(it).let { pair -> pair.getString(0) to pair.getString(1) } }
        else -> emptyMap()
    }

internal fun parseSync(
    reply: String,
    me: String,
): Pair<List<Leaderboard.Row>, List<LeagueRow>> {
    val json = JSONArray(reply)
    val leagues = ArrayList<LeagueRow>()
    val leagueOf = HashMap<String, String>()
    val medals = HashMap<String, Triple<Int, Int, Int>>()
    val leagueItems = json.optJSONArray(1) ?: JSONArray()
    for (i in 0 until leagueItems.length()) {
        val item = leagueItems.optJSONArray(i) ?: continue
        val name = item.optString(0).substringBefore(" |")
        val league = item.str(5)
        if (league.isNotEmpty()) leagueOf[name] = league
        leagues += LeagueRow(0, name, item.optInt(1), item.optDouble(4, 0.0), league, name == me)
        val history = if (item.isNull(6)) null else runCatching { JSONObject(item.optString(6)) }.getOrNull()
        val won = history?.let { Triple(it.optInt("gold"), it.optInt("silver"), it.optInt("bronze")) }
        if (won != null && won.first + won.second + won.third > 0) medals[name] = won
    }
    val users = json.optJSONArray(0) ?: JSONArray()
    val people = ArrayList<Leaderboard.Row>()
    for (i in 0 until users.length()) {
        val item = users.optJSONArray(i) ?: continue
        val name = item.optString(0).substringBefore(" |")
        val groups = mutableListOf<String>()
        if (item.str(6).isNotEmpty()) groups += item.optString(6)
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
                country = cleanCountry(item.str(7)),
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
    return people to leagues
}
