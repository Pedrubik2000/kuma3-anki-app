// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.8.0 (c) 2026 Barak Levy, MIT licence: recap.py

package com.ichi2.anki.forest.data

import java.time.LocalDate

typealias Streak = Triple<Int, LocalDate, LocalDate>

object Recap {
    const val WINDOW_FROM = 1
    const val WINDOW_TO = 15
    const val SHORT_UNDER = 7
    const val FINISHED_LEAST_CARDS = 20
    val NOT_ANIMALS = setOf("cabin", "birdhouse", "mushrooms")

    private class Whole {
        var cards = 0
        var left = 0
        var last: Long? = null
        var cut = false
    }

    private fun upTo(
        parts: List<String>,
        k: Int,
    ) = parts.take(k).joinToString("::")

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    fun finished(
        rows: List<DeckFirst>,
        names: Map<Long, String>,
        year: Int,
        dateOf: (Long) -> LocalDate,
        excluded: Set<Long> = emptySet(),
    ): List<Map<String, Any?>> {
        val whole = LinkedHashMap<String, Whole>()
        for ((did, name) in names) {
            val parts = name.split("::")
            for (k in 1..parts.size) {
                val w = whole.getOrPut(upTo(parts, k)) { Whole() }
                if (did in excluded) w.cut = true
            }
        }
        val own = rows.associateBy { it.did }
        for ((did, r) in own) {
            val parts = (names[did] ?: continue).split("::")
            for (k in 1..parts.size) {
                val w = whole.getValue(upTo(parts, k))
                w.cards += r.cards
                w.left += r.left
                if (r.last != null && r.last != 0L && (w.last == null || r.last > w.last!!)) w.last = r.last
            }
        }
        val done = whole.filter { (_, w) -> w.cards != 0 && w.left == 0 && (w.last ?: 0L) != 0L }.mapValues { dateOf(it.value.last!!) }
        val ids = names.entries.associate { it.value to it.key }
        val kids = HashMap<String, MutableList<String>>()
        for ((n, w) in whole) if ("::" in n && w.cards != 0) kids.getOrPut(n.substringBeforeLast("::")) { ArrayList() }.add(n)

        fun saidWhole(name: String): Boolean {
            val mine = own[ids.getValue(name)]
            val parts = kids[name] ?: emptyList()
            val learnedHere = mine?.last != null && mine.last != 0L && dateOf(mine.last).year == year
            return parts.all { done[it]?.year == year } && !(parts.isNotEmpty() && mine != null && mine.cards != 0 && !learnedHere)
        }
        val out =
            names.values.filter { n ->
                done[n]?.year == year && whole.getValue(n).cards >= FINISHED_LEAST_CARDS && !whole.getValue(n).cut && saidWhole(n)
            }
        val said = out.toSet()
        val kept = out.filter { n -> n.split("::").let { p -> (1 until p.size).none { upTo(p, it) in said } } }
        val tails = HashMap<String, Int>()
        for (n in kept) {
            val parts = n.split("::")
            for (k in 1..parts.size) tails.merge(parts.takeLast(k).joinToString("::"), 1, Int::plus)
        }

        fun short(n: String): String {
            val parts = n.split("::")
            return (1..parts.size).map { parts.takeLast(it).joinToString("::") }.firstOrNull { tails[it] == 1 } ?: n
        }
        return kept
            .sortedWith(compareBy({ done.getValue(it) }, { it }))
            .map {
                linkedMapOf(
                    "name" to short(it),
                    "full" to it,
                    "date" to done.getValue(it).toString(),
                    "cards" to whole.getValue(it).cards,
                )
            }
    }

    fun yearFor(day: LocalDate): Int? =
        when {
            day.monthValue == 12 && day.dayOfMonth >= WINDOW_FROM -> day.year
            day.monthValue == 1 && day.dayOfMonth <= WINDOW_TO -> day.year - 1
            else -> null
        }

    fun runs(
        studied: Set<LocalDate>,
        skip: Set<LocalDate>,
        first: LocalDate,
        last: LocalDate,
    ): List<Streak> {
        val out = ArrayList<Streak>()
        var cur: Streak? = null
        var d = first
        while (d <= last) {
            if (d in studied) {
                cur = if (cur != null) Streak(cur.first + 1, cur.second, d) else Streak(1, d, d)
            } else if (d !in skip && cur != null) {
                out.add(cur)
                cur = null
            }
            d = d.plusDays(1)
        }
        if (cur != null) out.add(cur)
        return out
    }

    private fun gaps(days: List<LocalDate>): List<Triple<LocalDate, LocalDate, Int>> =
        days.zipWithNext().filter { (a, b) -> daysBetween(a, b) > 1 }.map { (a, b) -> Triple(a, b, daysBetween(a, b) - 1) }

    private fun daysBetween(
        a: LocalDate,
        b: LocalDate,
    ): Int = (b.toEpochDay() - a.toEpochDay()).toInt()

    @Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList")
    fun label(
        year: Int,
        studied: List<LocalDate>,
        last: LocalDate,
        firstEver: LocalDate?,
        streak: Streak?,
        skip: Set<LocalDate> = emptySet(),
        off: Set<LocalDate> = emptySet(),
    ): Map<String, Any?> {
        if (studied.isEmpty()) return mapOf("key" to "quiet")
        val away = gaps(studied).filter { g -> g.third - (1..g.third).count { g.first.plusDays(it.toLong()) in skip } >= 14 }
        if (away.isNotEmpty() && streak != null && streak.first >= 30 && streak.third >= last.minusDays(1)) {
            val back = away.last().second
            val span = daysBetween(back, last) + 1
            if (studied.count { it >= back } >= 0.9 * span) return linkedMapOf("key" to "comeback", "month" to back.monthValue - 1)
        }
        if (firstEver != null && firstEver.year == year && daysBetween(firstEver, last) < 90) {
            return linkedMapOf("key" to "new", "date" to firstEver.toString(), "days" to studied.size)
        }
        val seen = studied.toSet()
        val span = daysBetween(studied[0], last) + 1 - off.count { it >= studied[0] && it <= last && it !in seen }
        if (studied.size >= 7 && studied.size >= 0.8 * span) return mapOf("key" to "steady")
        val byWeekday = IntArray(7)
        for (d in studied) byWeekday[d.dayOfWeek.value - 1]++
        if (studied.size >= 12 && byWeekday.sorted().takeLast(3).sum() >= 0.85 * studied.size) return mapOf("key" to "weekly")
        val byMonth = IntArray(12)
        for (d in studied) byMonth[d.monthValue - 1]++
        val top = (0 until 12).maxBy { byMonth[it] }
        if (byMonth[top] >= 7 &&
            byMonth[top] >= studied.size / 3.0
        ) {
            return linkedMapOf("key" to "season", "month" to top, "days" to byMonth[top])
        }
        return mapOf("key" to if (studied.size >= 3) "patient" else "quiet")
    }

    @Suppress("LongMethod", "LongParameterList")
    fun numbers(
        year: Int,
        reviews: Map<LocalDate, Long>,
        seconds: Map<LocalDate, Long>,
        trees: List<Pair<String, Int>>,
        skip: Set<LocalDate>,
        last: LocalDate,
        animals: List<Pair<String, LocalDate>> = emptyList(),
        off: Set<LocalDate> = emptySet(),
    ): LinkedHashMap<String, Any?> {
        val start = LocalDate.of(year, 1, 1)
        val end = minOf(LocalDate.of(year, 12, 31), last)
        val days = reviews.filter { (d, n) -> d >= start && d <= end && n != 0L }
        val studied = days.keys.sorted()
        val grown = trees.filter { it.first >= start.toString() && it.first <= end.toString() }
        val months = LongArray(12)
        val monthDays = IntArray(12)
        for ((d, n) in days) {
            months[d.monthValue - 1] += n
            monthDays[d.monthValue - 1]++
        }
        val bestDay = studied.minWithOrNull(compareBy({ -days.getValue(it) }, { it }))
        val bestMonth = if (studied.isEmpty()) null else (0 until 12).minWith(compareBy({ -months[it] }, { it }))
        val streaks = if (studied.isEmpty()) emptyList() else runs(studied.toSet(), skip, start, end)
        val best = streaks.minWithOrNull(compareBy({ -it.first }, { it.second }))
        val firstEver = reviews.filterValues { it != 0L }.keys.minOrNull()
        return linkedMapOf(
            "year" to year,
            "last" to end.toString(),
            "first" to studied.firstOrNull()?.toString(),
            "studied" to studied.size,
            "reviews" to days.values.sum(),
            "seconds" to seconds.filterKeys { it >= start && it <= end }.values.sum(),
            "newCards" to grown.sumOf { it.second },
            "trees" to grown.size,
            "bestDay" to bestDay?.let { listOf(it.toString(), days.getValue(it)) },
            "bestMonth" to bestMonth?.let { listOf(it, months[it], monthDays[it]) },
            "bestStreak" to best?.let { listOf(it.first, it.second.toString(), it.third.toString()) },
            "months" to months.toList(),
            "short" to (studied.size < SHORT_UNDER),
            "label" to label(year, studied, end, firstEver, streaks.lastOrNull(), skip, off),
            "animals" to
                animals
                    .sortedWith(compareBy({ it.second }, { it.first }))
                    .filter { it.second >= start && it.second <= end && it.first !in NOT_ANIMALS }
                    .map { linkedMapOf("key" to it.first, "date" to it.second.toString()) },
        )
    }

    fun earned(
        visitors: List<Map<String, Any?>>,
        treeAgos: List<Int>,
        firstPondAgo: Int?,
        dayReviews: Map<Int, Long>,
        todayNumber: Int,
        dateOf: (Int) -> LocalDate,
    ): List<Pair<String, LocalDate>> =
        Milestones
            .animalDays(visitors.map { mapOf("key" to it["key"]) }, treeAgos, firstPondAgo, dayReviews, todayNumber)
            .map { (it["key"] as String) to dateOf(it["ago"] as Int) }

    @Suppress("LongMethod", "LongParameterList")
    fun forPage(
        visitors: List<Map<String, Any?>>,
        treeAgos: List<Int>,
        firstPondAgo: Int?,
        planted: List<Pair<String, Int>>,
        own: Map<Int, Long>,
        shown: Map<Int, Long>,
        times: Map<Int, Long>,
        today: LocalDate,
        todayNumber: Int,
        dateOf: (Int) -> LocalDate,
        free: Set<Int>,
        off: Set<Int>,
        weekStart: Int,
        look: (Map<String, Any?>) -> Map<String, Any?>,
        decks: ((Int) -> List<Map<String, Any?>>)?,
        state: ForestState,
        words: I18n,
    ): LinkedHashMap<String, Any?>? {
        val year = yearFor(today) ?: return null
        val reviews = shown.filterValues { it != 0L }.mapKeys { dateOf(it.key) }
        if (reviews.keys.none { it.year == year }) return null
        val seconds = times.mapKeys { dateOf(it.key) }
        val skip = (free + off).map(dateOf).toSet()
        val animals = earned(visitors, treeAgos, firstPondAgo, own, todayNumber, dateOf)
        val out = numbers(year, reviews, seconds, planted, skip, today, animals, off.map(dateOf).toSet())

        @Suppress("UNCHECKED_CAST")
        val found = out.getValue("animals") as List<Map<String, Any?>>
        val named = Milestones.forPage(found.map { mapOf("key" to it["key"]) }, words)
        out["animals"] =
            found.mapIndexed { i, a -> a + mapOf("name" to (named[i]["name"] ?: a["key"]), "came" to (named[i]["came"] ?: "")) }
        val last = LocalDate.parse(out["last"] as String)
        val start = LocalDate.of(year, 1, 1)
        val shift = daysBetween(last, today)
        val span = daysBetween(start, last)
        out["calendar"] =
            look(
                linkedMapOf(
                    "view" to "by_year",
                    "shadeBy" to "reviews",
                    "weekStart" to weekStart,
                    "start" to start.toString(),
                    "days" to (0..span).map { reviews[start.plusDays(it.toLong())] ?: 0L },
                    "due" to emptyList<Any>(),
                    "planted" to emptyList<Any>(),
                    "animals" to emptyList<Any>(),
                    "ponds" to emptyList<Any>(),
                    "marks" to emptyList<Any>(),
                    "gone" to emptyList<Any>(),
                    "browse" to false,
                    "free" to free.sorted().filter { it - shift in 0..span }.map { listOf(it - shift, it - shift) },
                    "daysOff" to off.sorted().map { it - shift }.filter { it in 0..span },
                ),
            )
        out["finished"] = decks?.invoke(year) ?: emptyList<Any>()
        out["early"] = year == today.year
        out["entry"] = RecapState.entry(state, year, year, out["early"] as Boolean)
        return out
    }
}
