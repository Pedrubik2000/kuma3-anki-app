// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import timber.log.Timber
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDateTime

internal object LeaderboardApi {
    private const val ICONS = LeaderboardServer.ROOT + "shige_api/get_user_icons/"
    private const val IMAGES = LeaderboardServer.ROOT + "static/user_icons/"

    private fun sha1(password: String) =
        MessageDigest.getInstance("SHA-1").digest(password.toByteArray()).joinToString("") { "%02X".format(it) }

    private fun token(reply: String) =
        parseText(reply).ifEmpty { throw IOException(reply.take(300).ifBlank { "Leaderboard server sent no token" }) }

    private val session: Map<String, String> get() = mapOf("username" to Leaderboard.username, "authToken" to Leaderboard.token)

    private fun refreshAfter(block: () -> Unit) {
        block()
        Leaderboard.saveUserInfo(userInfo(Leaderboard.username))
    }

    suspend fun signIn(
        username: String,
        password: String,
    ) = withContext(Dispatchers.IO) {
        val token = token(LeaderboardServer.post("logIn/", mapOf("username" to username, "pwd" to password)))
        val info = userInfo(username)
        Leaderboard.startSession(username, token)
        Leaderboard.saveUserInfo(info)
    }

    fun signUp(
        email: String,
        username: String,
        password: String,
    ) {
        val form =
            mapOf(
                "email" to email,
                "username" to username,
                "pwd" to password,
                "syncDate" to timestamp(LocalDateTime.now()),
                "version" to LeaderboardServer.ADDON_VERSION,
            )
        Leaderboard.startSession(username, token(LeaderboardServer.post("signUp/", form)))
    }

    fun changeUsername(
        newUsername: String,
        password: String,
    ) {
        val form = mapOf("username" to Leaderboard.username, "newUsername" to newUsername, "pwd" to password)
        Leaderboard.startSession(newUsername, token(LeaderboardServer.post("changeUsername/", form)), keepScope = true)
    }

    fun deleteAccount(password: String) {
        LeaderboardServer.post("deleteAccount/", mapOf("username" to Leaderboard.username, "pwd" to password))
        Leaderboard.signOut()
    }

    fun resetPassword(
        email: String,
        username: String,
    ) = LeaderboardServer.post("resetPassword/", mapOf("email" to email, "username" to username))

    fun userInfo(name: String) = parseUserInfo(LeaderboardServer.post("getUserinfo/", mapOf("username" to name), totalSeconds = 10))

    fun report(
        name: String,
        message: String,
    ) = LeaderboardServer.post("reportUser/", mapOf("username" to Leaderboard.username, "reportUser" to name, "message" to message))

    fun season(): Season? =
        try {
            parseSeason(LeaderboardServer.season())
        } catch (e: Exception) {
            Timber.w(e, "leaderboard season unavailable")
            null
        }

    fun sync(
        stats: Stats,
        country: String,
    ): String {
        val form =
            mutableMapOf(
                "username" to Leaderboard.username,
                "streak" to stats.streak.toString(),
                "cards" to stats.cards.toString(),
                "time" to decimal(stats.minutes),
                "syncDate" to timestamp(LocalDateTime.now()),
                "month" to stats.month.toString(),
                "country" to country,
                "retention" to decimal(stats.retention),
                "authToken" to Leaderboard.token,
                "version" to LeaderboardServer.ADDON_VERSION,
                "updateLeague" to if (stats.league != null) "True" else "False",
                "sortby" to Leaderboard.sort.wire,
            )
        stats.league?.let {
            form["leagueReviews"] = it.reviews.toString()
            form["leagueTime"] = decimal(it.minutes)
            form["leagueRetention"] = decimal(it.retention)
            form["leagueDaysPercent"] = decimal(it.daysPercent)
        }
        return LeaderboardServer.post("sync/", form).also { JSONArray(it) }
    }

    fun allGroups() = parseNames(LeaderboardServer.get("groups/", 60))

    fun allUsers() = parseNames(LeaderboardServer.get("users/", 60))

    fun joinGroup(
        group: String,
        password: String,
    ) = refreshAfter {
        val form = session + mapOf("group" to group)
        LeaderboardServer.post("joinGroup/", if (password.isEmpty()) form else form + ("pwd" to sha1(password)))
    }

    fun leaveGroup(group: String) = refreshAfter { LeaderboardServer.post("leaveGroup/", session + mapOf("group" to group)) }

    fun createGroup(
        name: String,
        password: String,
    ) = refreshAfter {
        val form = mapOf("groupName" to name, "username" to Leaderboard.username)
        LeaderboardServer.post("createGroup/", if (password.isEmpty()) form else form + ("pwd" to sha1(password)))
    }

    fun manageGroup(
        group: String,
        oldPassword: String,
        newPassword: String,
        addAdmin: String,
    ) {
        val old = oldPassword.takeIf { it.isNotEmpty() }?.let(::sha1)
        val new = if (newPassword.isEmpty()) old else sha1(newPassword)
        val form = session + mapOf("group" to group, "addAdmin" to addAdmin)
        LeaderboardServer.post("manageGroup/", form + listOfNotNull(old?.let { "oldPwd" to it }, new?.let { "newPwd" to it }))
    }

    fun setBio(status: String) {
        LeaderboardServer.post("setBio/", session + mapOf("status" to status))
    }

    fun getBio() = parseText(LeaderboardServer.post("getBio/", mapOf("username" to Leaderboard.username)))

    fun uploadIcon(png: ByteArray) = LeaderboardServer.upload(LeaderboardServer.ROOT + "shige_api/upload_image/", session, png)

    fun iconNames() = parseIconNames(LeaderboardServer.get(ICONS, 30))

    fun icon(file: String) = LeaderboardServer.bytes("$IMAGES$file.png")
}
