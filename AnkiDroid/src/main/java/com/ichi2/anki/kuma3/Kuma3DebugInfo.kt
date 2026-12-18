// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki.kuma3

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.ichi2.anki.BuildConfig
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.RwkvOffline
import kotlinx.coroutines.CancellationException
import java.util.Locale

object Kuma3DebugInfo {
    const val DESKTOP_FORK_BUILD = 124

    fun release(): String =
        when {
            BuildConfig.KUMA3_RELEASE.isEmpty() -> "dev build ${BuildConfig.GIT_COMMIT_HASH.take(8)}"
            "-pre" in BuildConfig.KUMA3_RELEASE -> "kuma3 ${BuildConfig.KUMA3_RELEASE} (test release)"
            else -> "kuma3 ${BuildConfig.KUMA3_RELEASE}"
        }

    suspend fun lines(context: Context): List<Pair<String, String>> {
        val (size, precision, single) = RwkvOffline.settings(context)
        val sizeKeys = context.resources.getStringArray(R.array.kuma3_rwkv_model_values)
        val sizeLabels = context.resources.getStringArray(R.array.kuma3_rwkv_model_labels)
        val sizeLabel = sizeLabels.getOrNull(sizeKeys.indexOf(size))?.substringBefore(" (") ?: size
        val precisionLabel = if (precision == "compact_lowrank") "low-rank" else precision
        val models = context.getString(if (single) R.string.kuma3_debug_one_model else R.string.kuma3_debug_two_models)
        return listOf(
            context.getString(R.string.kuma3_debug_release) to release(),
            context.getString(R.string.kuma3_debug_fork) to context.getString(R.string.kuma3_debug_fork_build, DESKTOP_FORK_BUILD),
            "RWKV" to "$sizeLabel · $precisionLabel · $models",
            context.getString(R.string.kuma3_debug_rwkv_state) to state(context),
            context.getString(R.string.kuma3_debug_device) to device(context),
        )
    }

    suspend fun text(context: Context): String = lines(context).joinToString("\n") { (label, value) -> "$label: $value" }

    private suspend fun state(context: Context): String {
        if (!CollectionManager.isOpenUnsafe()) return context.getString(R.string.kuma3_debug_state_off)
        val status =
            try {
                withCol { backend.rwkvOfflineInstantPassStep(restart = false, statusOnly = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return context.getString(R.string.kuma3_debug_state_error, e.message ?: "")
            }
        return when {
            status.available -> context.getString(R.string.kuma3_debug_state_ready, String.format(Locale.getDefault(), "%,d", status.reviewsAbsorbed))
            status.buildError.isNotEmpty() -> context.getString(R.string.kuma3_debug_state_error, status.buildError)
            status.replayTotal > 0 -> context.getString(R.string.kuma3_debug_state_building, status.replayDone, status.replayTotal)
            else -> context.getString(R.string.kuma3_debug_state_off)
        }
    }

    private fun device(context: Context): String {
        val memory = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val gb = (memory.totalMem + (1L shl 29)) shr 30
        return "Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL} · $gb GB RAM"
    }
}
