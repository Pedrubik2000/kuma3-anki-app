// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: events_state.py (apply, keep_calm, the journal's news lines)

package com.ichi2.anki.forest.data

/**
 * The events on the add-on's side (events_state.apply): the forest after Nature has had its say, and what the page needs
 * to show it. Nature is read afresh from the days studied each time; only what has been shown is remembered, in [ForestState].
 * With Customize ([Events.rules]: the level's own marks and numbers, changed) and without the settings dialog's preview (everything shown is remembered).
 */
object Nature {
    private const val STRIKE_KEY = "strike"

    class Result(
        val forest: Forest,
        /** What the page is sent besides the forest: nature, craters, strike, doom, fire, strikeAfter, stagnation, backlog, marks. */
        val extras: Map<String, Any?>,
    )

    /**
     * [forest] after Nature and the other events. [natureDays] are the days studied that Nature goes by, [today] the
     * scheduler's day number, [settled] whether the review log is all there (a sync has finished, or none is made), [start]
     * the forest's start date key for the animals ("2024-06-15", plus " kept" when its earlier trees stay), or null.
     */
    @Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
    fun apply(
        forest: Forest,
        level: String,
        natureDays: Set<Int>,
        reader: StudyReader,
        days: AnkiDays,
        today: Int,
        settled: Boolean,
        state: ForestState,
        start: String?,
        custom: Any? = null,
    ): Result {
        val rules = Events.rules(level, custom)
        val st = state.load()
        val ago = { n: Int -> days.date(n).toString() }
        val save = { state.save(st) }

        fun lastShown(kind: String): String? {
            val shown = st["shown"] as? Map<*, *>
            val seen = if (kind == STRIKE_KEY) st["strike_seen"] else null
            return listOf(shown?.get(kind), seen).filterIsInstance<String>().filter { it.firstOrNull()?.isDigit() == true }.maxOrNull()
        }

        fun rememberShown(
            kind: String,
            day: String,
        ) {
            val shown = (st["shown"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
            if (shown[kind] != day) {
                st["shown"] = shown + (kind to day)
                save()
            }
        }

        // smoke, fire or doom show once the days they go by are sure (settled); before that only if they showed so already
        fun shows(
            kind: String,
            day: String,
        ): Boolean {
            if (!settled) return lastShown(kind) == day
            rememberShown(kind, day)
            return true
        }

        fun seen(key: String): Boolean {
            val seen = st["strike_seen"] as? String ?: return false
            return if (seen.firstOrNull()?.isDigit() == true && key.firstOrNull()?.isDigit() == true) key <= seen else key == seen
        }

        // the day the strike rule last changed: a strike from before it is no news (the forest just starts from its crater)
        fun strikeRuleSince(
            level: String,
            after: Int,
        ): String? {
            val rule = if (level == "merciless") "merciless:$after" else level
            val kept = st["strike_rule"] as? Map<*, *>
            if (kept != null && kept["rule"] == rule) return kept["since"] as? String
            val since = if (kept == null) null else ago(0) // (the first look: nothing changed yet)
            st["strike_rule"] = mapOf("rule" to rule, "since" to since)
            save()
            return since
        }

        val extras =
            linkedMapOf<String, Any?>(
                "nature" to level,
                "craters" to emptyList<Any>(),
                "strike" to null,
                "doom" to null,
                "fire" to null,
                "strikeAfter" to rules["strike_after"],
            )
        var f = forest
        var struck: Int? = null
        val strikeSince = strikeRuleSince(level, rules["strike_after"] as Int)
        if (level == "merciless") {
            val after = rules["strike_after"] as Int
            // until the review log is all there, any strike newer than the last one shown is held: a day studied on another device looks missed
            val hold =
                if (settled) {
                    emptySet()
                } else {
                    val last = lastShown(STRIKE_KEY)
                    Events.strikes(natureDays, after).filter { last == null || ago(it) > last }.toSet()
                }
            val out = Events.merciless(f.trees, natureDays, hold, after)
            if (out.hits.isNotEmpty() && settled) rememberShown(STRIKE_KEY, ago(out.hits.last()))
            out.latest?.let { latest ->
                val key = ago(latest.ago)
                val news = latest.ago <= Events.STRIKE_NEWS_DAYS && (strikeSince == null || key >= strikeSince)
                // The phone cannot say a strike was seen (phone_data: fresh is always false), but kuma3 can: the first time a strike
                // that is news goes into a payload (settled) it is remembered as seen, and it is `told` for the rest of that day.
                if (news && settled && !seen(key)) {
                    st["strike_seen"] = key
                    st["strike_seen_day"] = today
                    save()
                }
                val told = news && (st["strike_seen_day"] as? Number)?.toInt() == today
                val strike = linkedMapOf<String, Any?>("date" to key, "lost" to latest.lost)
                if (news) { // the phone cannot ask for the forest a strike took, so it comes along while the strike is news
                    val before = ForestData.mergeOld(ForestData.makeForest(latest.before, 0, 0, 0L, 0L))
                    strike["before"] = before.trees.map { it.toMap(false) }
                    strike["merged"] = before.merged?.toMap()
                }
                strike["seen"] = key
                strike["fresh"] = false
                strike["news"] = news
                strike["told"] = told
                extras["craters"] =
                    out.craters.map { linkedMapOf("ago" to it.ago, "lost" to it.lost, "streak" to it.streak, "date" to ago(it.ago)) }
                extras["strike"] = strike
            }
            if (out.hits.isNotEmpty()) {
                // the forest now: only what grew since, its streak, reviews and animals counted from there
                val hit = out.hits.last()
                struck = today - hit
                val reviews =
                    f.dayReviews
                        .filterKeys { it < hit }
                        .values
                        .sum()
                f = ForestData.rebuild(f, out.trees, f.reviewDays.filter { it < hit }.toSet(), reviews)
            }
            // tonight's asteroid, only once it is sure no review today is still on its way
            if (out.doom != null && shows("doom", ago(0))) extras["doom"] = out.doom
        } else if (level == "wild") {
            val (trees, fire) =
                Events.setFire(
                    f.trees,
                    natureDays,
                    ForestData.MAX_INDIVIDUAL_TREES,
                    rules["fire_from"] as Int,
                    rules["fire_heal"] as Int,
                )
            // smoke or a fire, only once the days it goes by are sure (the day it goes out is good news: that may come any time)
            val kind =
                if (fire != null && fire["smoke"] != 0) {
                    "smoke"
                } else if (fire != null && fire["trees"] != 0) {
                    "fire"
                } else {
                    null
                }
            if (kind == null || shows(kind, ago(fire!!["began"] as Int))) {
                f = f.withTrees(trees)
                extras["fire"] = fire
            }
        }

        // every animal that has come, remembered per forest (the whole of it, or the one since each asteroid, per start date)
        var key = if (struck == null) "all" else struck.toString()
        if (start != null) key = "from $start $key"
        val every = (st["animals"] as? Map<*, *>)?.takeIf { m -> m.values.all { it is Map<*, *> } } ?: emptyMap<Any?, Any?>()
        val known = every[key] as? Map<*, *>
        val first = known == null
        val kept = LinkedHashMap<String, Int?>()
        known?.forEach { (k, v) -> if (v == null || v is Int) kept[k.toString()] = (v as? Number)?.toInt() }
        val arrived = Milestones.arrivals(f.stats, kept, if (first) null else today)
        if (arrived != every[key]) {
            st["animals"] = every.entries.associate { it.key.toString() to it.value } + (key to arrived)
            save()
        }
        f = f.withTrees(f.trees, Milestones.visitors(f.stats, arrived, today))

        Events.markBigDays(f.trees)
        var stagnation = Events.stagnation(f.trees, f.reviewDays, rules["grass_after"] as Int)
        if (stagnation != 0.0 && !reader.hasNewCards()) stagnation = 0.0 // every card learned: reviewing alone is what is left to do
        val (overdue, counts) = reader.backlog(today, Events.REVIEW_HELL_USUAL_DAYS)
        val usual = Events.usualReviews(counts)
        val hell = Events.reviewHell(overdue, usual)
        val dayOf = { k: String -> (st[k] as? Number)?.takeIf { it.toDouble() == Math.floor(it.toDouble()) }?.toInt() }
        val cleared = Events.backlogCleared(overdue, today, dayOf("hell_day"), dayOf("backlog_cleared"))
        var changed = false
        for ((k, on) in listOf("hell_day" to (hell > 0), "backlog_cleared" to cleared)) {
            if (on && st[k] != today) {
                st[k] = today
                changed = true
            }
        }
        if (hell != 0.0 && st["hell_level"] != pyRound(hell, 3)) {
            st["hell_level"] = pyRound(hell, 3)
            changed = true
        }
        if (changed) save()
        var backlog =
            linkedMapOf<String, Any?>(
                "overdue" to overdue,
                "usual" to Math.rint(usual).toInt(),
                "hell" to pyRound(hell, 3),
                "cleared" to cleared,
            )
        if (cleared) {
            val level2 = (st["hell_level"] as? Number)?.toDouble()
            backlog["was"] = if (level2 != null && level2 > 0 && level2 <= 1) level2 else 0.5
        }
        for ((d, n) in reader.cured(Events.CURED_DAYS)) f.trees.firstOrNull { it.ago == d }?.cured = n

        // keep_calm: the bad habits' marks that are off are taken out (all three on Peaceful)
        val on = Events.marks(rules)
        if (on["crows"] != true) f = f.withTrees(Events.calmTrees(f.trees))
        if (on["grass"] != true) stagnation = 0.0
        if (on["tumbleweeds"] != true) {
            // none roll, and none blow away the day it is cleared: the journal says so plainly
            if (cleared) extras["cleared_quietly"] = true
            backlog =
                LinkedHashMap(backlog).also {
                    it["hell"] = 0.0
                    it["cleared"] = false
                }
        }
        extras["stagnation"] = stagnation
        extras["backlog"] = backlog
        extras["marks"] = on
        return Result(f, extras)
    }

    /** The journal's line for what the events brought today, if anything: an asteroid's strike, a fire, or a backlog cleared. */
    fun newsLine(
        extras: Map<String, Any?>,
        words: I18n,
    ): String {
        @Suppress("UNCHECKED_CAST")
        val strike = extras["strike"] as? Map<String, Any?>
        if (strike != null && strike["news"] == true && strike["told"] == true) {
            val lost = strike["lost"] as Int
            return words.tn("events.an_asteroid_took_your_forest_of", lost, mapOf("trees" to lost))
        }
        @Suppress("UNCHECKED_CAST")
        val fire = extras["fire"] as? Map<String, Any?>
        if (fire != null) {
            if (fire["smoke"] != 0) return words.tn("events.smoke_is_rising_from_your_forest_n", (fire["from"] as Int) - 1)
            if (fire["out"] == true) return words.t("events.the_last_of_the_fire_is")
            if (fire["news"] == true) {
                val n = fire["trees"] as Int
                return words.tn("events.a_fire_broke_out_while_you", n, mapOf("trees" to n, "days" to (fire["heal"] as Int)))
            }
        }
        @Suppress("UNCHECKED_CAST")
        val backlog = extras["backlog"] as? Map<String, Any?>
        if (backlog != null && backlog["cleared"] == true) return words.t("events.you_cleared_your_overdue_reviews_the")
        if (extras["cleared_quietly"] == true) return words.t("events.you_cleared_your_overdue_reviews")
        return ""
    }
}
