// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.AnkiDroidApp
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.kuma3.Kuma3Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

object Leaderboard {
    private const val KEY_USERNAME = "username"
    private const val KEY_TOKEN = "authToken"
    private const val KEY_COUNTRY = "country"
    private const val KEY_GROUPS = "groups"
    private const val KEY_GROUP = "group"
    private const val KEY_SCOPE = "homeScope"
    private const val KEY_SORT = "sort"
    private const val KEY_FRIENDS = "friends"
    private const val KEY_HIDDEN = "hidden"
    private const val KEY_SEASON = "seasonName"
    private const val KEY_SEASON_END = "seasonEnd"
    private const val KEY_NEW_DAY = "newDayHour"
    private const val KEY_UPDATED = "updatedMillis"
    private const val KEY_MAX_USERS = "maxUsers"
    private const val KEY_FOCUS_ON_USER = "focusOnUser"
    private const val KEY_SHOW_MEDALS = "showMedals"
    private const val KEY_UPLOAD_AFTER_REVIEWS = "uploadAfterReviews"
    private const val KEY_STREAK = "streak"
    private const val KEY_LEAGUE = "myLeague"
    private const val KEY_COLUMNS = "columns"
    private const val KEY_MILESTONE = "milestone"

    private const val DEFAULT_NEW_DAY_HOUR = 4

    private val DEFAULT_COLUMNS = setOf("reviews", "time", "streak", "flag")

    const val MAX_HOME_USERS = 100

    private const val UPLOAD_AFTER_REVIEWS_INTERVAL_MILLIS = 60_000L

    data class Row(
        val rank: Int,
        val name: String,
        val reviews: Int,
        val minutes: Double,
        val streak: Int,
        val month: Int,
        val retention: Double,
        val country: String,
        val league: String?,
        val me: Boolean,
        val active: Boolean,
        val gold: Int = 0,
        val silver: Int = 0,
        val bronze: Int = 0,
        val groups: List<String> = emptyList(),
        val lastSync: LocalDateTime = LocalDateTime.MIN,
        val online: Boolean = false,
    ) {
        fun displayName(withMedals: Boolean): String {
            if (!withMedals || gold + silver + bronze == 0) return name

            fun count(n: Int) = if (n == 1) "" else n.toString()
            val medals =
                listOfNotNull(
                    "${count(gold)}🥇".takeIf { gold > 0 },
                    "${count(silver)}🥈".takeIf { silver > 0 },
                    "${count(bronze)}🥉".takeIf { bronze > 0 },
                )
            return "$name | " + medals.joinToString(" ")
        }
    }

    data class Board(
        val rows: List<Row>,
        val updatedMillis: Long,
        val total: Int,
    )

    data class Country(
        val name: String,
        val flag: String?,
    )

    val countries: Map<String, Country> by lazy {
        try {
            val json =
                JSONObject(
                    context.assets
                        .open("leaderboard/countries.json")
                        .bufferedReader()
                        .use { it.readText() },
                )
            json.keys().asSequence().associateWith { key ->
                val entry = json.getJSONObject(key)
                Country(entry.getString("name"), if (entry.isNull("flag")) null else entry.getString("flag"))
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private val context: Context get() = AnkiDroidApp.instance

    internal val prefs: SharedPreferences
        get() = context.getSharedPreferences("leaderboard", Context.MODE_PRIVATE)

    internal val cacheFile: File get() = File(context.noBackupFilesDir, "leaderboard.json")

    val isSignedIn: Boolean
        get() = !prefs.getString(KEY_TOKEN, null).isNullOrEmpty()

    val username: String get() = prefs.getString(KEY_USERNAME, "") ?: ""

    val groups: List<String>
        get() = JSONArray(prefs.getString(KEY_GROUPS, "[]")).let { array -> List(array.length()) { array.getString(it) } }

    var homeScope: String
        get() =
            prefs.getString(KEY_SCOPE, null)
                ?: (prefs.getString(KEY_GROUP, null) ?: groups.firstOrNull())?.let { "group:$it" }
                ?: "global"
        set(value) = prefs.edit { putString(KEY_SCOPE, value) }

    var sort: Sort
        get() = Sort.valueOf(prefs.getString(KEY_SORT, null) ?: Sort.Reviews.name)
        set(value) = prefs.edit { putString(KEY_SORT, value.name) }

    var friends: Set<String>
        get() = prefs.getStringSet(KEY_FRIENDS, null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KEY_FRIENDS, value) }

    var hidden: Set<String>
        get() = prefs.getStringSet(KEY_HIDDEN, null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KEY_HIDDEN, value) }

    val country: String
        get() = (prefs.getString(KEY_COUNTRY, "") ?: "").replace(" ", "").takeUnless { it == "Country" } ?: ""

    val chatUrls: Map<String, String> by lazy {
        runCatching {
            val json =
                JSONObject(
                    context.assets
                        .open("leaderboard/chat_urls.json")
                        .bufferedReader()
                        .use { it.readText() },
                )
            json.keys().asSequence().associateWith { json.getString(it) }
        }.getOrDefault(emptyMap())
    }

    val season: Pair<String, Long>
        get() = (prefs.getString(KEY_SEASON, "") ?: "") to prefs.getLong(KEY_SEASON_END, 0)

    var maxUsers: Int
        get() = prefs.getInt(KEY_MAX_USERS, 5).coerceIn(1, MAX_HOME_USERS)
        set(value) = prefs.edit { putInt(KEY_MAX_USERS, value.coerceIn(1, MAX_HOME_USERS)) }

    var focusOnUser: Boolean
        get() = prefs.getBoolean(KEY_FOCUS_ON_USER, true)
        set(value) = prefs.edit { putBoolean(KEY_FOCUS_ON_USER, value) }

    var showMedals: Boolean
        get() = prefs.getBoolean(KEY_SHOW_MEDALS, true)
        set(value) = prefs.edit { putBoolean(KEY_SHOW_MEDALS, value) }

    var uploadAfterReviews: Boolean
        get() = prefs.getBoolean(KEY_UPLOAD_AFTER_REVIEWS, true)
        set(value) = prefs.edit { putBoolean(KEY_UPLOAD_AFTER_REVIEWS, value) }

    var columns: Set<String>
        get() = prefs.getStringSet(KEY_COLUMNS, null)?.toSet() ?: DEFAULT_COLUMNS
        set(value) = prefs.edit { putStringSet(KEY_COLUMNS, value) }

    var myLeague: String
        get() = prefs.getString(KEY_LEAGUE, null) ?: "Delta"
        set(value) = prefs.edit { putString(KEY_LEAGUE, value) }

    var milestone: Int
        get() = prefs.getInt(KEY_MILESTONE, 0)
        set(value) = prefs.edit { putInt(KEY_MILESTONE, value) }

    val streak: Int get() = prefs.getInt(KEY_STREAK, 0)

    internal val token: String get() = prefs.getString(KEY_TOKEN, "") ?: ""

    internal val newDayHour: Int get() = prefs.getInt(KEY_NEW_DAY, DEFAULT_NEW_DAY_HOUR)

    internal val updatedMillis: Long get() = prefs.getLong(KEY_UPDATED, 0)

    suspend fun signIn(
        username: String,
        password: String,
    ) = withContext(Dispatchers.IO) {
        val reply = LeaderboardServer.post("logIn/", mapOf("username" to username, "pwd" to password))
        val token = LeaderboardApi.token(reply)
        val info = fetchUserInfo(username)
        prefs.edit {
            putString(KEY_USERNAME, username)
            putString(KEY_TOKEN, token)
            remove(KEY_GROUP)
            remove(KEY_SCOPE)
        }
        saveUserInfo(info)
    }

    internal fun startSession(
        username: String,
        token: String,
        keepScope: Boolean = false,
    ) {
        prefs.edit {
            putString(KEY_USERNAME, username)
            putString(KEY_TOKEN, token)
            if (!keepScope) {
                remove(KEY_GROUP)
                remove(KEY_SCOPE)
            }
        }
    }

    internal fun refreshInfo() = saveUserInfo(fetchUserInfo(username))

    private fun fetchUserInfo(username: String) =
        JSONArray(LeaderboardServer.post("getUserinfo/", mapOf("username" to username), totalSeconds = 10))

    private fun saveUserInfo(info: JSONArray) {
        if (info.length() < 2) return
        val joined = info.optJSONArray(1) ?: JSONArray()
        val names = List(joined.length()) { joined.getString(it) }
        prefs.edit {
            putString(KEY_COUNTRY, if (info.isNull(0)) "" else info.optString(0))
            putString(KEY_GROUPS, joined.toString())
            if (prefs.getString(KEY_GROUP, null) !in names) remove(KEY_GROUP)
            val scope = prefs.getString(KEY_SCOPE, null)
            if (scope != null && scope.startsWith("group:") && scope.removePrefix("group:") !in names) remove(KEY_SCOPE)
        }
    }

    fun signOut() {
        prefs.edit {
            for (
            key in
            listOf(
                KEY_USERNAME,
                KEY_TOKEN,
                KEY_COUNTRY,
                KEY_GROUPS,
                KEY_GROUP,
                KEY_SCOPE,
                KEY_UPDATED,
                KEY_FRIENDS,
                KEY_HIDDEN,
                KEY_MILESTONE,
                KEY_STREAK,
                KEY_LEAGUE,
                KEY_COLUMNS,
                KEY_SEASON,
                KEY_SEASON_END,
            )
            ) {
                remove(key)
            }
        }
        cacheFile.delete()
        LeaderboardIcons.clear()
    }

    @SuppressLint("DirectSystemCurrentTimeMillisUsage")
    suspend fun sync() {
        val season = withContext(Dispatchers.IO) { LeaderboardServer.fetchSeason() }
        season?.let {
            prefs.edit {
                putString(KEY_SEASON, it.name)
                putLong(
                    KEY_SEASON_END,
                    it.end
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli(),
                )
            }
        }
        val stats = withCol { computeStats(this, season, newDayHour) }
        withContext(Dispatchers.IO) {
            try {
                saveUserInfo(fetchUserInfo(username))
            } catch (e: Exception) {
                Timber.w(e, "leaderboard user info failed")
            }
            val form =
                mutableMapOf(
                    "username" to username,
                    "streak" to stats.streak.toString(),
                    "cards" to stats.cards.toString(),
                    "time" to decimal(stats.minutes),
                    "syncDate" to timestamp(LocalDateTime.now()),
                    "month" to stats.month.toString(),
                    "country" to (prefs.getString(KEY_COUNTRY, "") ?: "").replace(" ", ""),
                    "retention" to decimal(stats.retention),
                    "authToken" to (prefs.getString(KEY_TOKEN, "") ?: ""),
                    "version" to LeaderboardServer.ADDON_VERSION,
                    "updateLeague" to if (stats.league != null) "True" else "False",
                    "sortby" to sort.wire,
                )
            stats.league?.let {
                form["leagueReviews"] = it.reviews.toString()
                form["leagueTime"] = decimal(it.minutes)
                form["leagueRetention"] = decimal(it.retention)
                form["leagueDaysPercent"] = decimal(it.daysPercent)
            }
            val reply = LeaderboardServer.post("sync/", form)
            JSONArray(reply)
            cacheFile.writeText(reply)
            prefs.edit {
                putLong(KEY_UPDATED, System.currentTimeMillis())
                putInt(KEY_STREAK, stats.streak)
            }
            LeaderboardIcons.refresh()
        }
    }

    fun uploadAfterSync(activity: FragmentActivity) {
        if (!isSignedIn || !Kuma3Settings.leaderboard) return
        upload(activity)
    }

    private var lastReviewUploadMillis = -UPLOAD_AFTER_REVIEWS_INTERVAL_MILLIS

    fun uploadAfterReviews(activity: FragmentActivity) {
        if (!isSignedIn || !uploadAfterReviews || !Kuma3Settings.leaderboard) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastReviewUploadMillis < UPLOAD_AFTER_REVIEWS_INTERVAL_MILLIS) return
        lastReviewUploadMillis = now
        upload(activity)
    }

    private fun upload(activity: FragmentActivity) {
        activity.lifecycleScope.launch {
            try {
                sync()
                LeaderboardFooter.refresh()
                Achievements.check(activity)
            } catch (e: Exception) {
                Timber.w(e, "leaderboard upload failed")
            }
        }
    }

    fun homeRows(board: Board): List<Row> = homeWindow(board.rows) { it.me }

    fun <T> homeWindow(
        rows: List<T>,
        isMe: (T) -> Boolean,
    ): List<T> {
        val max = maxUsers
        if (rows.size <= max) return rows
        val me = rows.indexOfFirst(isMe)
        if (!focusOnUser || me < 0) return rows.take(max)
        val start = (me - max / 2).coerceIn(0, rows.size - max)
        return rows.subList(start, start + max)
    }
}
