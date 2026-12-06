// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.8.0 (c) 2026 Barak Levy, MIT licence: study_log.py (load_deck_firsts), payload.py (_finished_decks)

package com.ichi2.anki.forest.data

import java.time.LocalDate

class DeckFirst(
    val did: Long,
    val cards: Int,
    val left: Int,
    val last: Long?,
)

object DeckFirsts {
    private var kept: Pair<List<Any?>, List<Map<String, Any?>>>? = null

    fun load(
        db: ForestDb,
        excluded: Set<Long>,
        since: Long?,
    ): List<DeckFirst> {
        val inDecks = StudyLog.filters(excluded, emptySet()).first
        val answered = StudyLog.ANSWERED
        val firsts =
            if (since == null) {
                "select cid, min(id) as first from revlog where $answered group by cid"
            } else {
                "select cid, min(id) as first from revlog r where id >= $since and $answered group by cid " +
                    "having not exists (select 1 from revlog o where o.cid = r.cid and o.id < $since and $answered)"
            }
        return db
            .all(
                "select coalesce(nullif(c.odid, 0), c.did), count(), sum(c.type = 0), max(f.first) from cards c " +
                    "left join ($firsts) f on f.cid = c.id " +
                    "where not (c.type = 0 and c.queue = -1)$inDecks group by 1",
            ).map { DeckFirst(it[0].long(), it[1].int(), (it[2] as Number?)?.toInt() ?: 0, (it[3] as Number?)?.toLong()) }
    }

    @Synchronized
    fun finished(
        db: ForestDb,
        days: AnkiDays,
        year: Int,
        excluded: Set<Long>,
    ): List<Map<String, Any?>> {
        val names =
            db
                .all("select id, name from decks where substr(kind, 1, 1) != x'12'")
                .associate { it[0].long() to (it[1] as String).replace("\u001f", "::") }
        val cards = db.all("select did, count(), sum(queue = 0), sum(queue < 0) from cards group by did").map { it.toList() }
        val key = listOf(db.id, year, days.cutoff, cards, names.entries.sortedBy { it.key }.map { it.toPair() }, excluded.sorted())
        kept?.takeIf { it.first == key }?.let { return it.second }
        val start = days.start(LocalDate.of(year, 1, 1)) * 1000
        val dateOf = { ms: Long -> days.date(Math.floorDiv(days.cutoff - 1 - Math.floorDiv(ms, 1000L), StudyLog.DAY_SECS).toInt()) }
        return Recap.finished(load(db, excluded, start), names, year, dateOf, excluded).also { kept = key to it }
    }
}
