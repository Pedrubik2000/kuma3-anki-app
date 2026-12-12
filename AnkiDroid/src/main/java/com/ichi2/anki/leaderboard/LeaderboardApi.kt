// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import org.json.JSONArray
import org.json.JSONTokener
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDateTime

internal object LeaderboardApi {
    const val ROOT = "https://shigeyuki.pythonanywhere.com/"

    private fun sha1(password: String) =
        MessageDigest.getInstance("SHA-1").digest(password.toByteArray()).joinToString("") { "%02X".format(it) }

    private fun text(reply: String) = JSONTokener(reply).nextValue() as? String ?: ""

    fun token(reply: String) = text(reply).ifEmpty { throw IOException(reply.take(300).ifBlank { "Leaderboard server sent no token" }) }

    private fun names(reply: String) = JSONArray(reply).let { list -> List(list.length()) { list.getString(it) } }

    private val session: Map<String, String> get() = mapOf("username" to Leaderboard.username, "authToken" to Leaderboard.token)

    private fun refreshAfter(block: () -> Unit) {
        block()
        Leaderboard.refreshInfo()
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

    fun allGroups() = names(LeaderboardServer.get("groups/", 60))

    fun allUsers() = names(LeaderboardServer.get("users/", 60))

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

    fun getBio() = text(LeaderboardServer.post("getBio/", mapOf("username" to Leaderboard.username)))

    fun uploadIcon(png: ByteArray) = LeaderboardServer.upload(ROOT + "shige_api/upload_image/", session, png)
}
