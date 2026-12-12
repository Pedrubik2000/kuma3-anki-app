// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.pages

import android.os.SystemClock
import android.webkit.WebView
import com.ichi2.anki.AnkiDroidApp
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.RwkvOffline
import com.ichi2.anki.common.coroutines.applicationScope
import com.ichi2.anki.common.time.TimeManager
import com.ichi2.anki.libanki.Collection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

object SearchStatsExtended {
    private const val PREFS_KEY = "kuma3_sse_config"
    private const val LANG = "en_GB"
    private const val DAY_SECONDS = 86_400L
    const val WORKER_PATH = "/sse/stats-worker.js"

    suspend fun inject(webView: WebView) {
        val assets = webView.context.assets
        val script =
            withContext(Dispatchers.IO) {
                fun asset(name: String) = assets.open("sse/$name").bufferedReader().use { it.readText() }
                val config = JSONObject(asset("config.json"))
                val saved = AnkiDroidApp.sharedPrefs().getString(PREFS_KEY, null)?.let(::JSONObject)
                saved?.keys()?.forEach { config.put(it, saved.get(it)) }
                val other = withCol { other(this, asset("$LANG.ftl")) }
                "if (!window.kuma3Sse) { window.kuma3Sse = true;" +
                    "window.bridgeCommand = window.bridgeCommand || function () {};" +
                    "const css = ${JSONObject.quote(asset("stats.min.css"))};" +
                    "const SSEconfig = $config;" +
                    "const SSEother = $other;" +
                    asset("stats.min.js") +
                    "\n}"
            }
        webView.evaluateJavascript(script, null)
    }

    private fun other(
        col: Collection,
        ftl: String,
    ): JSONObject {
        val scheduling = col.getPreferences().scheduling
        val configs = JSONObject()
        col.decks.allConfig().forEach { configs.put(it.id.toString(), it.jsonObject) }
        val configIds = JSONObject()
        val decks = JSONObject(col.backend.getAllDecksLegacy().toStringUtf8())
        decks.keys().forEach { configIds.put(it, decks.getJSONObject(it).optLong("conf", 1)) }
        return JSONObject()
            .put("rollover", scheduling.rollover)
            .put("learn_ahead_secs", scheduling.learnAheadSecs)
            .put("selected_deck_id", col.decks.current().id)
            .put("deck_configs", configs)
            .put("deck_config_ids", configIds)
            .put("days_elapsed", col.sched.today)
            .put("stats_worker_url", WORKER_PATH)
            .put("lang", LANG)
            .put("available_langs", JSONArray(listOf(LANG)))
            .put("lang_ftl", ftl)
            .put("fallback_ftl", ftl)
    }

    val methods: Map<String, CollectionBackendInterface> =
        mapOf<String, CollectionBackendInterface>(
            "cardSearch" to { bytes -> JSONArray(findCards(bytes.decodeToString())).toBytes() },
            "cardData" to { bytes -> cardData(longs(JSONArray(bytes.decodeToString()))) },
            "fsrsPresetData" to { bytes -> fsrsPresetData(longs(JSONArray(bytes.decodeToString()))) },
            "revlogs" to { bytes -> revlogs(JSONObject(bytes.decodeToString())) },
            "fsrsReviewRetrievability" to { bytes -> fsrsReviewRetrievability(JSONObject(bytes.decodeToString())) },
            "cacheFsrsReviewRetrievability" to { _ -> """{"stored":0}""".toByteArray() },
            "rwkvReviewRetrievability" to { bytes -> rwkvReviewRetrievability(JSONObject(bytes.decodeToString())) },
            "cancelRwkvMemorisedHistory" to { _ -> """{"cancelled":false,"checkpointed":false}""".toByteArray() },
            "startFsrsCalibration" to { bytes -> calibrationStart(JSONObject(bytes.decodeToString())) },
            "fsrsCalibrationProgress" to { _ -> calibrationStatus(generated = true) },
            "writeConfig" to { bytes -> writeConfig(JSONObject(bytes.decodeToString())) },
            "openLocaleFolder" to { _ -> ByteArray(0) },
        ) +
            listOf(
                "startRwkvMemorisedHistory",
                "rwkvMemorisedHistoryProgress",
                "currentCardDisagreement",
                "currentFsrsModelPredictions",
                "currentFsrs6ModelPredictions",
                "startCurrentRwkvModel",
                "currentRwkvModelProgress",
                "currentRwkvModelPredictions",
                "cancelCurrentRwkvModel",
                "workloadForecastAvailable",
                "startWorkloadForecast",
                "workloadForecastProgress",
                "cancelWorkloadForecast",
                "startRwkvReviewGain",
                "rwkvReviewGainProgress",
                "rwkvReviewGainWindow",
                "cancelRwkvReviewGain",
                "startRwkvStabilityHistory",
                "rwkvStabilityHistoryProgress",
                "cancelRwkvStabilityHistory",
                "startFsrs6Comparison",
                "fsrs6ComparisonProgress",
                "fsrs6ComparisonPredictions",
                "cancelFsrs6Comparison",
                "startRwkvUmPlusModel",
                "rwkvUmPlusModelProgress",
                "rwkvUmPlusModelPredictions",
            ).associateWith<String, CollectionBackendInterface> { { UNAVAILABLE } }

    private val UNAVAILABLE =
        """
        {"phase":"unavailable","status":"unavailable","rwkvStatus":"unavailable","done":true,
        "error":"Not available in kuma3.","available":false,"column":null,"data":[],"rows":[],
        "rwkvScores":[],"total":0,"missingParameters":0}
        """.trimIndent().toByteArray()

    private fun JSONArray.toBytes() = toString().toByteArray()

    private fun longs(array: JSONArray) = List(array.length()) { array.getLong(it) }

    private val CARD_COLUMNS = "id nid did ord mod usn type queue due ivl factor reps lapses left odue odid flags data".split(" ")

    private val REVLOG_COLUMNS = listOf("id", "cid", "ease", "ivl", "lastIvl", "time", "factor", "type")

    private fun Collection.cardData(cids: List<Long>): ByteArray =
        rows(CARD_COLUMNS, cids) { "select ${CARD_COLUMNS.joinToString()} from cards where id in ($it)" }

    private fun Collection.revlogs(request: JSONObject): ByteArray {
        val lower = revlogLowerLimit(request.optInt("day_range"))
        return rows(REVLOG_COLUMNS, longs(request.getJSONArray("cids")), sortByFirst = true) {
            "select ${REVLOG_COLUMNS.joinToString()} from revlog where cid in ($it) and id > $lower"
        }
    }

    private fun Collection.rows(
        columns: List<String>,
        ids: List<Long>,
        sortByFirst: Boolean = false,
        sql: (String) -> String,
    ): ByteArray {
        val rows = mutableListOf<Pair<Long, String>>()
        for (chunk in ids.chunked(10_000)) {
            db.query(sql(chunk.joinToString(","))).use { cursor ->
                while (cursor.moveToNext()) {
                    val row =
                        columns.indices.joinToString(",", "[", "]") { i ->
                            if (columns[i] == "data") JSONObject.quote(cursor.getString(i)) else cursor.getLong(i).toString()
                        }
                    rows.add(cursor.getLong(0) to row)
                }
            }
        }
        if (sortByFirst) rows.sortBy { it.first }
        return buildString {
            append("""{"columns":""").append(JSONArray(columns)).append(""","data":[""")
            rows.joinTo(this, ",") { it.second }
            append("]}")
        }.toByteArray()
    }

    private fun Collection.revlogLowerLimit(dayRange: Int): Long {
        if (dayRange <= 0) return 0
        val rollover = getPreferences().scheduling.rollover
        val today = (TimeManager.time.intTime() - rollover * 3600L) / DAY_SECONDS.toDouble()
        return ((today - dayRange) * DAY_SECONDS * 1000).toLong()
    }

    private fun Collection.fsrsPresetData(cids: List<Long>): ByteArray {
        val presets = JSONArray()
        val byCard = JSONObject()
        for (cards in backend.getFsrsPresetIdsForCards(cids).groupBy({ it.presetId }, { it.cardId }).values) {
            val p = backend.getFsrsPresetForCard(cards.first())
            val preset =
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("fsrsVersion", p.fsrsVersionValue)
                    .put("params", JSONArray(p.paramsList))
                    .put("desiredRetention", p.desiredRetention.toDouble())
                    .put("historicalRetention", p.historicalRetention.toDouble())
                    .put("ignoreRevlogsBeforeDate", p.ignoreRevlogsBeforeDate)
                    .put("fsrsDynamicDesiredRetentionEnabled", p.fsrsDynamicDesiredRetentionEnabled)
                    .put("fsrsDynamicDesiredRetentionParams", JSONArray(p.fsrsDynamicDesiredRetentionParamsList))
                    .put("fsrsDynamicDesiredRetentionWeights", JSONArray(p.fsrsDynamicDesiredRetentionWeightsList))
                    .put("fsrsDynamicDesiredRetentionAvgDrs", JSONArray(p.fsrsDynamicDesiredRetentionAvgDrsList))
                    .put("fsrsDynamicDesiredRetentionFsrsEqWeights", JSONArray(p.fsrsDynamicDesiredRetentionFsrsEqWeightsList))
                    .put("fsrsDynamicDesiredRetentionFsrsEqDrs", JSONArray(p.fsrsDynamicDesiredRetentionFsrsEqDrsList))
                    .put("fsrsDynamicDesiredRetentionMin", p.fsrsDynamicDesiredRetentionMin.toDouble())
                    .put("fsrsDynamicDesiredRetentionMax", p.fsrsDynamicDesiredRetentionMax.toDouble())
            presets.put(preset)
            cards.forEach { byCard.put(it.toString(), presets.length() - 1) }
        }
        val retrievability = JSONObject()
        backend
            .cardMemoryMetrics(cids, includeRetrievability = true)
            .filter { it.hasFsrsRetrievability() && it.fsrsRetrievability.isFinite() }
            .forEach { retrievability.put(it.cardId.toString(), it.fsrsRetrievability.toDouble()) }
        return JSONObject()
            .put("presets", presets)
            .put("cards", byCard)
            .put("retrievability", retrievability)
            .toString()
            .toByteArray()
    }

    private fun Collection.askedReviews(request: JSONObject): List<Long> =
        longs(request.optJSONArray("revlog_ids") ?: JSONArray()).ifEmpty {
            val lower = revlogLowerLimit(request.optInt("day_range"))
            longs(request.optJSONArray("cids") ?: JSONArray()).chunked(10_000).flatMap { chunk ->
                db.queryLongList("select id from revlog where cid in (${chunk.joinToString(",")}) and id > $lower")
            }
        }

    private fun predictions(
        column: String,
        rows: Map<Long, Number>,
    ): ByteArray {
        val data = rows.entries.joinToString(",") { "[${it.key},${it.value}]" }
        return """{"column":${if (rows.isEmpty()) "null" else "\"$column\""},"data":[$data]}""".toByteArray()
    }

    private const val FSRS_TABLE = "search_stats_fsrs_review_retrievability"
    private const val FSRS_CACHE = "retrievability_cache.$FSRS_TABLE"

    internal const val FOLDS_KEY = "kuma3_sse_fsrs_folds"

    private const val CONFIRM_MS = 5 * 60_000L

    private const val FSRS_MS_PER_REVIEW = 0.026
    private const val RWKV_BIG_MS_PER_REVIEW = 0.80
    private const val RWKV_SMALL_MS_PER_REVIEW = 0.12

    @Volatile private var fsrsSince = 0L

    @Volatile private var rwkvSince = 0L

    @Volatile private var rwkvConfirmed = false

    @Volatile private var rwkvOff = false

    @Volatile private var reviewCount = 0L

    @Volatile private var failed = false

    internal fun Collection.fsrsSettings(): Long =
        decks
            .allConfig()
            .joinToString(";") { config ->
                val json = config.jsonObject
                json
                    .keys()
                    .asSequence()
                    .filter { "fsrs" in it.lowercase() || it == "ignoreRevlogsBeforeDate" }
                    .sorted()
                    .joinToString { "$it=${json.get(it)}" }
            }.hashCode()
            .toLong()

    private fun Collection.foldsFresh() = AnkiDroidApp.sharedPrefs().getLong(FOLDS_KEY, 0) == fsrsSettings()

    private fun Collection.fsrsRows(ids: List<Long>): Map<Long, Double> {
        val out = HashMap<Long, Double>()
        for (chunk in ids.chunked(10_000)) {
            db
                .query(
                    """
                    with latest as (
                        select revlog_id, max(updated_at) as updated_at from $FSRS_CACHE
                        where revlog_id in (${chunk.joinToString(",")})
                            and sample_role in ('final_fit','validation_fold','post_optimization')
                        group by revlog_id)
                    select c.revlog_id, c.prediction from $FSRS_CACHE c
                    join latest l on l.revlog_id = c.revlog_id and l.updated_at = c.updated_at
                    where c.sample_role in ('validation_fold','post_optimization')
                    """,
                ).use { cursor -> while (cursor.moveToNext()) out[cursor.getLong(0)] = cursor.getDouble(1) }
        }
        return out
    }

    private fun Collection.fsrsReviewRetrievability(request: JSONObject): ByteArray {
        val ids = askedReviews(request)
        val rows = if (foldsFresh()) fsrsRows(ids) else emptyMap()
        Timber.i("FSRS calibration: %d of %d asked-for reviews", rows.size, ids.size)
        return predictions(FSRS_TABLE, rows)
    }

    private fun Collection.rwkvReviewRetrievability(request: JSONObject): ByteArray {
        val ids = askedReviews(request)
        if (!foldsFresh()) return predictions("rwkv_offline", emptyMap())
        val out = backend.rwkvOfflineCalibration(reviewIds = ids, allReviews = true, checkOnly = true)
        if (!out.available) return predictions("rwkv_offline", emptyMap())
        val fsrs = fsrsRows(ids).keys
        val rows =
            (0 until out.reviewIdsCount)
                .filter { out.getReviewIds(it) in fsrs }
                .associate { out.getReviewIds(it) to out.getPredictions(it) }
        Timber.i("RWKV calibration: %d of %d asked-for reviews", rows.size, ids.size)
        return predictions("rwkv_offline", rows)
    }

    private fun minutes(ms: Double): String {
        val context = AnkiDroidApp.instance
        val min = (ms / 60_000).toInt()
        return if (min < 1) {
            context.getString(R.string.kuma3_cal_under_minute)
        } else {
            context.getString(R.string.kuma3_cal_minutes, min + 1)
        }
    }

    private fun left(
        since: Long,
        done: Long,
        total: Long,
        estimate: Double,
    ): Double {
        if (since == 0L || done <= 0 || total <= 0) return estimate
        val elapsed = (SystemClock.elapsedRealtime() - since).toDouble()
        return elapsed / done * (total - done)
    }

    private fun rwkvMsPerReview() =
        if (AnkiDroidApp.sharedPrefs().getString("kuma3_rwkv_model", "small") != "big") {
            RWKV_SMALL_MS_PER_REVIEW
        } else {
            RWKV_BIG_MS_PER_REVIEW
        }

    private fun status(
        phase: String,
        done: Long = 0,
        total: Long = 0,
        text: String = "",
        button: String = "",
        generated: Boolean = true,
        warning: String? = null,
    ): ByteArray =
        JSONObject()
            .put("phase", phase)
            .put("currentPreset", done)
            .put("totalPresets", total)
            .put("label", text)
            .put("button", button)
            .put("coversRequest", true)
            .put("generated", generated)
            .put("warnings", JSONArray(listOfNotNull(warning)))
            .toString()
            .toByteArray()

    private fun Collection.rwkvRecorded() =
        backend.rwkvOfflineCalibration(reviewIds = emptyList(), allReviews = true, checkOnly = true).available

    private fun Collection.calibrationStatus(generated: Boolean): ByteArray {
        val context = AnkiDroidApp.instance
        val reviews = reviewCount.takeIf { it > 0 } ?: db.queryLongScalar("select count() from revlog").also { reviewCount = it }
        val rwkvEstimate = if (rwkvOff) 0.0 else reviews * rwkvMsPerReview()
        if (failed) return status("failed", warning = context.getString(R.string.kuma3_cal_failed))
        if (fsrsSince != 0L || !foldsFresh()) {
            if (fsrsSince == 0L) startFolds(fsrsSettings())
            val progress = CollectionManager.getBackend().latestProgress()
            val (done, total) =
                progress.computeParams
                    .takeIf { progress.hasComputeParams() }
                    ?.let { it.current.toLong() to it.total.toLong() } ?: (0L to 0L)
            val rwkvLeft = if (rwkvOff || rwkvRecorded()) 0.0 else rwkvEstimate
            val fsrsLeft = left(fsrsSince, done, total, reviews * FSRS_MS_PER_REVIEW)
            return status("running", done, total, context.getString(R.string.kuma3_cal_fsrs, minutes(fsrsLeft + rwkvLeft)))
        }
        if (rwkvOff) return status("ready", generated = generated)
        val rwkv = backend.rwkvOfflineCalibration(reviewIds = emptyList(), allReviews = true, checkOnly = true)
        if (rwkv.available) {
            rwkvSince = 0L
            reviewCount = 0L
            return status("ready", generated = generated)
        }
        if (rwkv.computing) {
            val percent = if (rwkv.replayTotal > 0) rwkv.replayDone * 100 / rwkv.replayTotal else 0
            val text =
                if (rwkvSince != 0L) {
                    val rwkvLeft = left(rwkvSince, rwkv.replayDone, rwkv.replayTotal, rwkvEstimate)
                    context.getString(R.string.kuma3_cal_rwkv, percent, minutes(rwkvLeft))
                } else {
                    context.getString(R.string.kuma3_cal_rwkv_wait, percent)
                }
            return status("running", rwkv.replayDone, rwkv.replayTotal, text)
        }
        if (rwkvSince != 0L) {
            rwkvSince = 0L
            failed = true
            return status("failed", warning = context.getString(R.string.kuma3_cal_failed))
        }
        if (rwkvEstimate > CONFIRM_MS && !rwkvConfirmed) {
            val text = context.getString(R.string.kuma3_cal_confirm, minutes(rwkvEstimate))
            return status("confirm", text = text, button = context.getString(R.string.kuma3_cal_start), generated = generated)
        }
        startRwkv()
        return status("running", 0, reviews, context.getString(R.string.kuma3_cal_rwkv, 0, minutes(rwkvEstimate)))
    }

    private fun Collection.calibrationStart(request: JSONObject): ByteArray {
        if (request.optBoolean("confirm")) rwkvConfirmed = true
        failed = false
        return calibrationStatus(generated = false)
    }

    private fun startFolds(settings: Long) {
        fsrsSince = SystemClock.elapsedRealtime()
        applicationScope.launch(Dispatchers.IO) {
            try {
                val rows = CollectionManager.getBackend().rebuildFsrsReviewRetrievabilityCache()
                Timber.i("FSRS calibration: test folds made, %d rows", rows)
                AnkiDroidApp
                    .sharedPrefs()
                    .edit()
                    .putLong(FOLDS_KEY, settings)
                    .apply()
            } catch (e: Exception) {
                Timber.w(e, "FSRS calibration: test folds failed")
                failed = true
            } finally {
                fsrsSince = 0L
            }
        }
    }

    private fun Collection.startRwkv() {
        val out = backend.rwkvOfflineCalibration(reviewIds = emptyList(), allReviews = true, checkOnly = false)
        if (out.started) {
            rwkvSince = SystemClock.elapsedRealtime()
            RwkvOffline.watchRebuild(AnkiDroidApp.instance, out.replayTotal)
        } else if (!out.computing && !out.available) {
            rwkvOff = true
        }
    }

    private fun writeConfig(request: JSONObject): ByteArray {
        val prefs = AnkiDroidApp.sharedPrefs()
        val saved = prefs.getString(PREFS_KEY, null)?.let(::JSONObject) ?: JSONObject()
        saved.put(request.getString("key"), request.get("value"))
        prefs.edit().putString(PREFS_KEY, saved.toString()).apply()
        return ByteArray(0)
    }
}
