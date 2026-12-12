// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import com.ichi2.anki.AnkiDroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import timber.log.Timber
import java.io.File
import java.util.concurrent.Executors

internal object LeaderboardIcons {
    private const val DICT = LeaderboardApi.ROOT + "shige_api/get_user_icons/"
    private const val IMAGES = LeaderboardApi.ROOT + "static/user_icons/"

    private val context get() = AnkiDroidApp.instance
    private val dictFile get() = File(context.noBackupFilesDir, "leaderboard_icons.json")
    private val directory get() = File(context.cacheDir, "lb_icons")
    private val memory = LruCache<String, Bitmap>(150)
    private val scope = CoroutineScope(SupervisorJob() + Executors.newFixedThreadPool(4).asCoroutineDispatcher())

    @Volatile
    private var names: Map<String, String>? = null

    private fun files(): Map<String, String> =
        names ?: runCatching {
            JSONObject(dictFile.readText()).let { json -> json.keys().asSequence().associateWith { json.getString(it) } }
        }.getOrDefault(emptyMap()).also { names = it }

    fun refresh() {
        runCatching {
            val reply = JSONTokener(LeaderboardServer.get(DICT, 30)).nextValue()
            val pairs =
                when (reply) {
                    is JSONObject -> reply.keys().asSequence().associateWith { reply.getString(it) }
                    is JSONArray ->
                        (0 until reply.length()).associate {
                            reply.getJSONArray(it).let { pair ->
                                pair.getString(0) to
                                    pair.getString(1)
                            }
                        }
                    else -> emptyMap()
                }
            dictFile.writeText(JSONObject(pairs).toString())
            names = pairs
            directory.listFiles()?.filter { it.nameWithoutExtension !in pairs.values }?.forEach { it.delete() }
        }.onFailure { Timber.w(it, "leaderboard icons unavailable") }
    }

    fun clear() {
        names = emptyMap()
        memory.evictAll()
        dictFile.delete()
        directory.deleteRecursively()
    }

    fun bind(
        view: ImageView,
        name: String,
        onLoaded: () -> Unit,
    ) {
        view.tag = name
        val ready = names
        ready?.get(name)?.let { file ->
            memory.get(file)?.let {
                view.setImageBitmap(it)
                onLoaded()
                return
            }
        }
        if (ready != null && ready[name] == null) return
        scope.launch {
            val file = files()[name] ?: return@launch
            val bitmap = memory.get(file) ?: load(file) ?: return@launch
            withContext(Dispatchers.Main) {
                if (view.tag == name) {
                    view.setImageBitmap(bitmap)
                    onLoaded()
                }
            }
        }
    }

    private fun load(file: String): Bitmap? =
        runCatching {
            val cached = File(directory.apply { mkdirs() }, "$file.png")
            if (!cached.exists()) cached.writeBytes(LeaderboardServer.bytes("$IMAGES$file.png"))
            BitmapFactory.decodeFile(cached.path)?.also { memory.put(file, it) }
        }.getOrNull()
}
