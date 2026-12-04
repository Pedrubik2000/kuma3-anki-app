// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: journal.py

package com.ichi2.anki.forest.data

import java.time.LocalDate

/** The one line under the forest, on the days there is something to say. */
object Journal {
    /** Counts worth remarking on: a forest passing its hundredth tree is news; its hundred and first is not. */
    val TREE_MILESTONES = setOf(1, 10, 25, 50, 100, 250, 500, 1000, 2000, 5000)
    val STREAK_MILESTONES = setOf(7, 30, 50, 100, 200, 365, 500, 730, 1000)

    /** The weathers that leave the night sky clear. */
    val CLEAR_SKIES = setOf("clear", "after_rain")

    /**
     * One sentence, on the days there is something to say: an animal arrived, a tree turned ancient, an
     * anniversary came round, a milestone was passed - or, failing that, while the grass stands tall.
     */
    @Suppress("LongParameterList", "ReturnCount")
    fun journal(
        stats: Stats,
        trees: List<Tree>,
        visitors: List<Map<String, Any?>>,
        time: String,
        weather: String?,
        today: LocalDate,
        anniversaryIdx: List<Int>,
        evs: List<String>,
        stagnation: Double,
        words: I18n,
    ): String {
        if (trees.isEmpty()) return words.t("journal.study_some_new_cards_and_your")
        for (v in visitors) {
            val id = Milestones.ARRIVED[v["key"]]
            if (v["new"] == true && id != null) return words.t(id)
        }
        // the night sky's events are only drawn on a clear night: not behind clouds
        val starry = time == "night" && weather in CLEAR_SKIES
        if ("harvest_moon" in evs && starry) return words.t("journal.a_harvest_moon_rises_over_your")
        if ("meteor_shower" in evs && starry) return words.t("journal.meteors_are_falling_tonight")
        if ("new_ancient" in evs) {
            return words.t(if (starry) "journal.one_of_your_trees_became_ancient_2" else "journal.one_of_your_trees_became_ancient")
        }
        if (anniversaryIdx.isNotEmpty()) {
            val tree = trees[anniversaryIdx[0]]
            val years = today.year - LocalDate.parse(tree.date).year
            val date = words.dayMonthYear(LocalDate.parse(tree.date), short = true)
            if (years == 1) return words.t("journal.the_tree_you_planted_on_date_2", mapOf("date" to date))
            return words.tn("journal.the_tree_you_planted_on_date", years, mapOf("date" to date))
        }
        // milestones, but only on the day they are reached
        if (stats.plantedToday) {
            if (stats.trees in TREE_MILESTONES) {
                if (stats.trees == 1) {
                    return words.tn("journal.your_first_tree_it_holds_n", stats.todayCards, mapOf("cards" to stats.todayCards))
                }
                return words.tn(
                    "journal.your_count_th_tree_planted_today",
                    stats.todayCards,
                    mapOf("count" to stats.trees, "cards" to stats.todayCards),
                )
            }
            if (stats.streak in STREAK_MILESTONES) {
                return words.tn("journal.days_days_in_a_row_the", stats.streak, mapOf("days" to stats.streak))
            }
        }
        // the tall grass says why it is there for as long as it stands, when there is nothing newer to say
        if (stagnation != 0.0) {
            val days = trees.last().ago
            if (days < 7) return words.tn("journal.the_grass_is_growing_tall_no_new_cards_days", days)
            val weeks = days / 7
            if (weeks < 2) return words.t("journal.the_grass_is_growing_tall_no_2")
            return words.tn("journal.the_grass_is_growing_tall_no", weeks)
        }
        // Nothing happened today that the forest has not already said: saying nothing makes the next line worth reading.
        return ""
    }
}
