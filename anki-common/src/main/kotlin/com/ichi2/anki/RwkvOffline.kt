// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import anki.deck_config.RwkvProfileSettings
import com.ichi2.anki.ankicommon.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.ankiweb.rsdroid.Backend
import timber.log.Timber
import java.io.File
import java.io.IOException

object RwkvOffline {
    private class Model(
        val name: String,
        val asset: String,
        val file: String,
        val bytes: Long,
    )

    private class Size(
        val key: String,
        val desktopKey: String,
        val twoHead: Model,
        val instant: Model,
    )

    private val SIZES =
        listOf(
            Size(
                "big",
                "legacy",
                Model("SM91s2", "rwkv/big.bin", "rwkv-sm91s2.bin", 11_082_637L),
                Model("SM99", "rwkv/big-instant.bin", "rwkv-sm99.bin", 11_082_637L),
            ),
            Size(
                "small",
                "sm72e25",
                Model("SM118", "rwkv/small.bin", "rwkv-sm118.bin", 1_351_553L),
                Model("SM113", "rwkv/small-instant.bin", "rwkv-sm113.bin", 1_351_553L),
            ),
            Size(
                "tiny",
                "tiny",
                Model("SM130", "rwkv/tiny.bin", "rwkv-sm130th.bin", 752_409L),
                Model("SM130", "rwkv/tiny-instant.bin", "rwkv-sm130io.bin", 752_409L),
            ),
        )
    private const val DEFAULT_SIZE = "small"

    class SizeNames(
        val key: String,
        val twoHead: String,
        val instant: String,
        val inUse: Boolean,
    )

    fun sizeNames(context: Context): List<SizeNames> {
        val inUse = size(context)
        return SIZES.map { SizeNames(it.key, it.twoHead.name, it.instant.name, it === inUse) }
    }

    private const val TOAST_AFTER_REPLAYED = 200L

    private const val READY_POLL_MS = 500L

    private const val FIRST_SCREEN_MS = 10_000L
    private const val READY_POLLS = 1200

    const val PROGRESS_NOTIFICATION_ID = 0x6b33
    private const val READY_NOTIFICATION_ID = 0x6b34

    private const val PROGRESS_CHANNEL = "Synchronization"

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var watcher: Job? = null
    private val readyFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val ready: SharedFlow<Unit> = readyFlow

    @Volatile
    var gaveUp = false
        private set

    @Volatile
    var onLoadFailed: ((Context, String) -> Unit)? = null

    private fun loadFailed(
        context: Context,
        reason: String,
    ) {
        Timber.w("RWKV gave up loading: %s", reason)
        gaveUp = true
        readyFlow.tryEmit(Unit)
        val report = onLoadFailed ?: return
        scope.launch {
            try {
                report(context, reason + "\n" + describe(context))
            } catch (e: Exception) {
                Timber.w(e, "RWKV log not saved")
            }
        }
    }

    private fun describe(context: Context): String {
        val memory = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val heap = Runtime.getRuntime()
        return "Model: ${size(context).key}, one model ${singleModel(context)}, precision ${statePrecision(context).ifEmpty { "int8" }}\n" +
            "Memory: ${memory.availMem shr 20} MB free of ${memory.totalMem shr 20} MB (low ${memory.lowMemory}); " +
            "app heap ${(heap.totalMemory() - heap.freeMemory()) shr 20} of ${heap.maxMemory() shr 20} MB"
    }

    fun prepareAfterOpen(
        context: Context,
        now: Boolean = false,
    ) {
        scope.launch {
            if (!now) withTimeoutOrNull(FIRST_SCREEN_MS) { deckListShownFlow.first() }
            CollectionManager.withOpenColOrNull { prepare(context, backend) }
        }
    }

    private val deckListShownFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun deckListShown() {
        deckListShownFlow.tryEmit(Unit)
    }

    private fun prepare(
        context: Context,
        backend: Backend,
    ) {
        gaveUp = false
        try {
            val started = SystemClock.elapsedRealtime()
            Timber.i("RWKV prepare: %s", describe(context))
            val size = size(context)
            val twoHead = installModel(context, size.twoHead)
            val instant = installModel(context, size.instant)
            removeOtherModels(context, setOf(twoHead, instant))
            val replayed =
                backend.rwkvPrepareOffline(
                    modelPath = twoHead.absolutePath,
                    statePrecision = statePrecision(context),
                    modelKind = "sm72",
                    instantModelPath = instant.absolutePath,
                    singleModel = singleModel(context),
                )
            Timber.i("RWKV prepare: replaying %s reviews in the background; %d ms", replayed, SystemClock.elapsedRealtime() - started)
            prepared = true
            val announced = replayed >= TOAST_AFTER_REPLAYED && toastEnabled(context)
            if (announced) {
                showToast(context, context.getString(R.string.kuma3_rwkv_rebuilding, replayed))
            }
            refreshWhenReady(context, replayed, announced)
        } catch (e: Exception) {
            Timber.w(e, "RWKV preparation failed; using the standard scheduler")
            showToast(context, context.getString(R.string.kuma3_rwkv_unavailable))
            loadFailed(context, "prepare failed: ${Log.getStackTraceString(e).take(4000)}")
        }
    }

    fun historyChanged(context: Context) {
        if (prepared && !gaveUp) refreshWhenReady(context, replayed = 0, announced = false)
    }

    fun watchIfIdle(context: Context) {
        if (prepared && !gaveUp && watcher?.isActive != true) refreshWhenReady(context, replayed = 0, announced = false)
    }

    private var prepared = false

    fun watchRebuild(
        context: Context,
        replaying: Long,
    ) = refreshWhenReady(context, replaying, announced = true)

    private fun refreshWhenReady(
        context: Context,
        replayed: Long,
        announced: Boolean,
    ) {
        val previous = watcher
        watcher =
            scope.launch {
                previous?.cancelAndJoin()
                gaveUp = false
                val started = SystemClock.elapsedRealtime()
                val progress = ReplayProgress(context)
                val service = replayed >= TOAST_AFTER_REPLAYED && RwkvRebuildService.start(context)
                try {
                    var polls = 0
                    var lastDone = -1L
                    var stalledPolls = 0
                    while (true) {
                        delay(READY_POLL_MS)
                        val status =
                            try {
                                CollectionManager.withOpenColOrNull {
                                    backend.rwkvOfflineInstantPassStep(restart = false, statusOnly = true)
                                } ?: return@launch
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Timber.w(e, "RWKV status failed; stopped waiting")
                                loadFailed(context, "status failed: ${Log.getStackTraceString(e).take(4000)}")
                                return@launch
                            }
                        if (status.available) {
                            Timber.i("RWKV ready: refreshing the deck counts")
                            readyFlow.tryEmit(Unit)
                            if (announced) {
                                val seconds = (SystemClock.elapsedRealtime() - started + 999) / 1000
                                notifyReady(context, context.getString(R.string.kuma3_rwkv_rebuilt, replayed, seconds))
                            }
                            return@launch
                        }
                        if (status.buildError.isNotEmpty()) {
                            loadFailed(context, "build failed: ${status.buildError} (replay ${status.replayDone}/${status.replayTotal})")
                            return@launch
                        }
                        progress.update(status.replayDone, status.replayTotal)
                        if (status.replayDone == lastDone) stalledPolls++ else stalledPolls = 0
                        lastDone = status.replayDone
                        if (++polls >= READY_POLLS && (status.replayTotal == 0L || stalledPolls >= READY_POLLS)) {
                            Timber.w(
                                "RWKV not ready after %d polls (replay %d/%d); stopped waiting",
                                polls,
                                status.replayDone,
                                status.replayTotal,
                            )
                            loadFailed(context, "not ready after $polls polls (replay ${status.replayDone}/${status.replayTotal})")
                            return@launch
                        }
                    }
                } finally {
                    progress.cancel()
                    if (service) RwkvRebuildService.stop(context)
                }
            }
    }

    private class ReplayProgress(
        private val context: Context,
    ) {
        private val manager = NotificationManagerCompat.from(context)
        private var firstDone = -1L
        private var firstAt = 0L
        private var shownPercent = -1

        @SuppressLint("MissingPermission")
        fun update(
            done: Long,
            total: Long,
        ) {
            if (total == 0L || !canNotify()) return
            val now = SystemClock.elapsedRealtime()
            if (firstDone < 0) {
                firstDone = done
                firstAt = now
            }
            val percent = (done * 100 / total).toInt()
            if (percent == shownPercent) return
            shownPercent = percent
            val rate = (done - firstDone).toDouble() / (now - firstAt).coerceAtLeast(1)
            val left =
                if (done > firstDone) {
                    val minutes = ((total - done) / rate / 60_000).toInt()
                    if (minutes < 1) {
                        context.getString(R.string.kuma3_rwkv_left_under_minute)
                    } else {
                        context.getString(R.string.kuma3_rwkv_left_minutes, minutes)
                    }
                } else {
                    ""
                }
            val notification =
                notification(
                    context,
                    context.getString(R.string.kuma3_rwkv_preparing_percent, percent) + left,
                    context.getString(R.string.kuma3_rwkv_first_start, total),
                ).setProgress(100, percent, false)
                    .setOngoing(true)
                    .setSilent(true)
                    .setOnlyAlertOnce(true)
                    .build()
            manager.notify(PROGRESS_NOTIFICATION_ID, notification)
        }

        fun cancel() {
            if (shownPercent >= 0) manager.cancel(PROGRESS_NOTIFICATION_ID)
        }

        private fun canNotify() = canNotify(context, manager)
    }

    private fun notification(
        context: Context,
        title: String,
        text: String,
    ) = NotificationCompat
        .Builder(context, PROGRESS_CHANNEL)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle(title)
        .setContentText(text)

    fun preparingNotification(context: Context): Notification =
        notification(
            context,
            context.getString(R.string.kuma3_rwkv_preparing),
            context.getString(R.string.kuma3_rwkv_standard_until_done),
        ).setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()

    @SuppressLint("MissingPermission")
    private fun notifyReady(
        context: Context,
        text: String,
    ) {
        val manager = NotificationManagerCompat.from(context)
        val ready = context.getString(R.string.kuma3_rwkv_ready)
        if (!canNotify(context, manager)) return showToast(context, ready)
        val notification = notification(context, ready, text).setAutoCancel(true).build()
        manager.notify(READY_NOTIFICATION_ID, notification)
    }

    private fun canNotify(
        context: Context,
        manager: NotificationManagerCompat,
    ) = manager.areNotificationsEnabled() &&
        (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )

    private fun toastEnabled(context: Context) = kuma3Prefs(context).getBoolean("kuma3_rwkv_toast", true)

    private fun statePrecision(context: Context) =
        kuma3Prefs(context).getString("kuma3_rwkv_precision", null)?.takeIf { it == "f32" || it == "int4" } ?: ""

    private fun size(context: Context): Size {
        val key = kuma3Prefs(context).getString("kuma3_rwkv_model", null)
        return SIZES.firstOrNull { it.key == key } ?: SIZES.first { it.key == DEFAULT_SIZE }
    }

    private fun singleModel(context: Context) = kuma3Prefs(context).getBoolean("kuma3_rwkv_single_model", false)

    fun profileSettings(context: Context): RwkvProfileSettings =
        RwkvProfileSettings
            .newBuilder()
            .setModel(size(context).desktopKey)
            .setStatePrecision(
                when (statePrecision(context)) {
                    "f32" -> "f32"
                    "int4" -> "cards_int4_notes_int8"
                    else -> "int8"
                },
            ).setSingleModel(singleModel(context))
            .build()

    fun saveProfileSettings(
        context: Context,
        settings: RwkvProfileSettings,
    ): Boolean {
        val size = SIZES.firstOrNull { it.desktopKey == settings.model }?.key ?: DEFAULT_SIZE
        if (size == size(context).key && settings.singleModel == singleModel(context)) return false
        kuma3Prefs(context)
            .edit()
            .putString("kuma3_rwkv_model", size)
            .putBoolean("kuma3_rwkv_single_model", settings.singleModel)
            .apply()
        return true
    }

    private fun kuma3Prefs(context: Context) = context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)

    private fun installModel(
        context: Context,
        bundled: Model,
    ): File {
        val dir = File(context.noBackupFilesDir, "rwkv")
        val model = File(dir, bundled.file)
        if (model.length() == bundled.bytes) return model

        dir.mkdirs()
        val tmp = File(dir, "${bundled.file}.tmp")
        context.assets.open(bundled.asset).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        if (tmp.length() != bundled.bytes) throw IOException("unexpected RWKV model size: ${tmp.length()}")
        model.delete()
        if (!tmp.renameTo(model)) throw IOException("could not install the RWKV model")
        return model
    }

    private fun removeOtherModels(
        context: Context,
        keep: Set<File>,
    ) {
        File(context.noBackupFilesDir, "rwkv").listFiles()?.filter { it.isFile && it !in keep }?.forEach { it.delete() }
    }

    @SuppressLint("DirectToastMakeTextUsage")
    private fun showToast(
        context: Context,
        text: String,
    ) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }
}
