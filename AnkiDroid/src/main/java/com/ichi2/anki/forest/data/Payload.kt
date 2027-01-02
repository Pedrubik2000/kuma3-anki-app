// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: payload.py, phone_data.py, scope.py, state.py, heatmap_look.py

package com.ichi2.anki.forest.data

import com.ichi2.anki.forest.ForestConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import timber.log.Timber
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Payload {
    const val VERSION = 1

    const val SCHEDULE_DAYS = 14

    const val PHONE_MAX_WIDTH = 1200

    const val CALENDAR_DUE_DAYS = 800

    const val NEW_TREE_GLOW_DAYS = 7

    private val WEEK_START_DAYS = mapOf("monday" to 1, "sunday" to 0, "saturday" to 6)

    private fun date(iso: String): LocalDate? =
        try {
            LocalDate.parse(iso)
        } catch (_: Exception) {
            null
        }

    private fun weekStartDay(
        config: ForestConfig,
        system: Int,
    ): Int = WEEK_START_DAYS[config.calendarWeekStart] ?: system

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    fun build(
        db: ForestDb,
        dayCutoff: Long,
        today: Int,
        now: LocalDateTime,
        zone: ZoneId,
        config: ForestConfig,
        words: I18n,
        cacheDir: File? = null,
        settled: Boolean = true,
        yearLog: YearLogStore? = null,
        instant: InstantReviews? = null,
    ): Map<String, Any?> {
        val days = AnkiDays(dayCutoff, zone)
        val ankiToday = days.date(0)
        val nowTs = now.atZone(zone).toEpochSecond() + now.nano / 1e9
        val excluded = StudyLog.phoneDecks(db)
        val skip = StudyLog.phoneCards(db)
        val begin = date(config.ignoreBefore)?.let { days.start(minOf(it, ankiToday)) }

        val countsFrom = if (config.keepEarlierTrees && begin != null) days.ago(begin.toDouble()) else null
        val keep = countsFrom != null
        val reader = StudyReader(db, days, excluded, skip, begin?.let { it * 1000 } ?: 0L, config.keepSuspended, cacheDir, keep, instant)
        val rows = reader.loadRows()
        val built = ForestData.buildForest(rows, days, today, nowTs, countsFrom)
        val planted = built.trees.map { it.date to it.n }
        val firstWeek = built.trees.isNotEmpty() && built.trees[0].ago < NEW_TREE_GLOW_DAYS
        val first = begin?.let { days.ago(it.toDouble()) }
        val natureDays = if (first == null) built.reviewDays else built.reviewDays.filter { it <= first }.toSet()
        val startKey = if (begin != null) config.ignoreBefore + (if (keep) " kept" else "") else null
        val state = ForestState(cacheDir?.let { File(it, "state.json") })
        val nature =
            Nature.apply(
                built,
                Events.natureLevel(config.nature),
                natureDays,
                reader,
                days,
                today,
                settled,
                state,
                startKey,
                ForestState.parse(config.natureCustom),
            )
        var forest = nature.forest
        val extras = nature.extras
        val allTrees = forest.trees
        val annAll = Milestones.anniversaries(allTrees.map { it.date }, ankiToday)
        forest = ForestData.mergeOld(forest)
        val mergedCount = allTrees.size - forest.trees.size
        var ann = annAll.filter { it >= mergedCount }.map { it - mergedCount }
        if (firstWeek && allTrees.isNotEmpty() && allTrees.last().ago == 0) ann = listOf(allTrees.size - 1)

        val presets = words.presets
        val look = presets.look(config.scenery, config.skyClock, now.toLocalDate())
        val mood = Scene.chooseMood(presets, look, now, zone)
        val heatmap = presets.heatmapLook(mood["special"] as String, now.toLocalDate())
        val evs = Scene.events(forest.stats, ankiToday)
        if (yearLog != null &&
            forest.stats.todayReviews != 0L
        ) {
            runCatching { YearLog.record(yearLog, presets, look, ankiToday, now.toLocalDate()) }
        }

        val freeRuns = reader.freeDays()
        val free = freeRuns.flatMap { (older, newer) -> newer..older }.toSet()
        val weekStart = weekStartDay(config, config.systemWeekStart)

        fun daysOff(
            reviewDays: Set<Int>,
            freeDays: Set<Int>,
        ): Set<Int> {
            val perWeek = 7 - (if (config.streakWeek in listOf(7, 6, 5)) config.streakWeek else 7)
            val chosen = date(config.streakWeekSince)
            if (perWeek == 0 || chosen == null) return emptySet()
            val ago = ForestData.daysBetween(chosen, ankiToday)
            return if (ago >= 0) ForestData.daysOff(reviewDays, freeDays, perWeek, ago, ankiToday, weekStart) else emptySet()
        }

        val size = linkedMapOf("width" to "forest", "fill" to "more")
        val own = forest.dayReviews
        var dayReviews = own
        var dayTime: Map<Int, Long>? = forest.dayTime
        var forestStart: String? = null
        if (begin != null && !keep) {
            forestStart = days.date(((dayCutoff - 1 - begin) / StudyLog.DAY_SECS).toInt()).toString()
            val record = reader.dayCounts(0L)
            dayReviews = record.reviews
            dayTime = record.ms.mapValues { it.value / 1000 }
        }
        val oldest = dayReviews.keys.maxOrNull() ?: 0
        val dayCounts = (oldest downTo 0).map { dayReviews[it] ?: 0L }
        val seconds = dayTime ?: reader.dayCounts(0L).ms.mapValues { it.value / 1000 }
        val answerTimes = reader.answerTimes()
        val gone = reader.deletedCards()
        val calendar =
            linkedMapOf<String, Any?>(
                "view" to "timeline",
                "shadeBy" to "reviews",
                "weekStart" to weekStart,
                "start" to days.date(oldest).toString(),
                "days" to dayCounts,
                "due" to reader.due(today, CALENDAR_DUE_DAYS),
                "planted" to allTrees.map { listOf(it.ago, it.n) },
                "animals" to
                    Milestones.forPage(
                        Milestones.animalDays(
                            forest.visitors,
                            allTrees.map { it.ago },
                            allTrees.firstOrNull { it.gap != null }?.ago,
                            own,
                            today,
                        ),
                        words,
                    ),
                "time" to (oldest downTo 0).map { seconds[it] ?: 0L },
                "answerTime" to (oldest downTo 0).map { ago -> answerTimes[ago]?.let { pyRound(it, 1) } },
                "ponds" to
                    allTrees.filter { it.gap != null && it.gapFrom != null && it.gapTo != null }.map { listOf(it.gapFrom, it.gapTo) },
                "forestStart" to forestStart,
                "hiddenBefore" to null,
                "countsFrom" to countsFrom?.let { days.date(it).toString() },
                "streakFromStart" to config.streakFromStart,
                "marks" to Marks.importantDays(db),
                "gone" to
                    gone
                        .filter { it.key <= oldest }
                        .map { (ago, v) -> listOf(ago, v.first, v.second) }
                        .sortedWith(compareBy({ it[0] }, { it[1] }, { it[2] })),
                "free" to freeRuns.filter { it[1] <= oldest }.map { it.toList() },
                "daysOff" to
                    daysOff(
                        (if (forestStart != null && config.streakFromStart) own else dayReviews).filterValues { it != 0L }.keys,
                        free,
                    ).sorted(),
                "browse" to false,
                "look" to heatmap,
                "size" to size,
            )

        val fromStart = begin != null && config.streakFromStart
        val streakDays =
            when {
                begin == null -> forest.reviewDays
                countsFrom != null -> if (fromStart) forest.reviewDays.filter { it <= countsFrom }.toSet() else forest.reviewDays
                fromStart -> forest.reviewDays
                else -> dayReviews.keys
            }
        val (streak, longest) = ForestData.streaks(streakDays, free + daysOff(streakDays, free))
        val streakWeek = if (config.streakWeek in listOf(7, 6, 5)) config.streakWeek else 7
        val recap =
            runCatching {
                Recap.forPage(
                    forest.visitors,
                    allTrees.map { it.ago },
                    allTrees.firstOrNull { it.gap != null }?.ago,
                    planted,
                    own,
                    dayReviews,
                    seconds,
                    ankiToday,
                    today,
                    days::date,
                    free,
                    daysOff(own.keys, free),
                    weekStart,
                    { cal -> cal + mapOf("look" to heatmap, "size" to size) },
                    { year -> DeckFirsts.finished(db, days, year, excluded) },
                    state,
                    words,
                )
            }.onFailure { Timber.w(it, "Memory Forest: could not work out the year's recap") }.getOrNull()
        val stats = LinkedHashMap(forest.stats.withStreaks(streak, longest).toMap()).apply { put("streak_week", streakWeek) }

        val journal =
            Nature.newsLine(extras, words).ifEmpty {
                Journal.journal(
                    forest.stats,
                    allTrees,
                    forest.visitors,
                    mood["time"] as String,
                    mood["weather"] as String,
                    ankiToday,
                    annAll,
                    evs,
                    extras["stagnation"] as Double,
                    words,
                )
            }

        val (schedule, parts) = schedule(presets, look, now, zone, words)

        return linkedMapOf<String, Any?>(
            "trees" to forest.trees.map { it.toMap() },
            "stats" to stats,
            "visitors" to Milestones.forPage(forest.visitors, words),
            "anniversaries" to ann,
            "mood" to mood,
            "journal" to journal,
            "events" to evs,
            "merged" to forest.merged?.toMap(),
            "forestSeed" to forest.forestSeed,
            "dayNumber" to ankiToday.toEpochDay() + Presets.ORDINAL_OF_EPOCH,
            "testForest" to false,
            "animations" to true,
            "tooltips" to true,
            "i18n" to words.pageStrings(),
            "zoom" to false,
            "maxWidth" to PHONE_MAX_WIDTH,
            "layout" to linkedMapOf("first" to "forest"),
            "credit" to false,
            "environmentName" to words.scenery("env", mood["environment"] as String),
            "inAnki" to false,
            "showForest" to true,
            "calendar" to calendar,
            "recap" to recap,
            "v" to VERSION,
            "script" to "",
            "parts" to parts,
            "updated" to now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")),
            "days" to schedule,
            "sun" to linkedMapOf("rise" to Scene.DEFAULT_SUNRISE, "set" to Scene.DEFAULT_SUNSET, "twilight" to Scene.TWILIGHT_MINUTES),
        ).apply {
            putAll(extras)
            putAll(presets.sceneName(look, now.toLocalDate(), words))
        }
    }

    fun schedule(
        presets: Presets,
        look: Look,
        now: LocalDateTime,
        zone: ZoneId,
        words: I18n,
    ): Pair<List<Map<String, Any?>>, Map<String, String>> {
        val sync = now.toLocalDate()
        val sceneDays = (0 until SCHEDULE_DAYS).map { sync.plusDays(it.toLong()) }
        val moods = sceneDays.map { Scene.chooseMood(presets, look, it.atTime(12, 0), zone) }
        val looks = moods.map { presets.heatmapLook(it["special"] as String, sync) }
        val heatmap = presets.heatmapLook(Scene.chooseMood(presets, look, now, zone)["special"] as String, sync)
        val days =
            sceneDays.indices.map { i ->
                linkedMapOf<String, Any?>(
                    "date" to sceneDays[i].toString(),
                    "dayNumber" to sceneDays[i].toEpochDay() + Presets.ORDINAL_OF_EPOCH,
                    "mood" to moods[i],
                ).apply {
                    putAll(presets.sceneName(look, sceneDays[i], words))
                    if (looks[i] != heatmap) put("look", looks[i])
                }
            }
        val parts = (presets.sceneryFiles(moods) + (listOf(heatmap) + looks).flatMap { presets.lookFiles(it) }).distinct()
        return days to parts.associateWith { it }
    }

    fun toJson(v: Any?): JsonElement =
        when (v) {
            null -> JsonNull
            is JsonElement -> v
            is Boolean -> JsonPrimitive(v)
            is Number -> JsonPrimitive(if ((v is Double && !v.isFinite()) || (v is Float && !v.isFinite())) 0 else v)
            is String -> JsonPrimitive(v)
            is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
            is Iterable<*> -> JsonArray(v.map { toJson(it) })
            is IntArray -> JsonArray(v.map { JsonPrimitive(it) })
            else -> error("not JSON: ${v::class}")
        }
}
