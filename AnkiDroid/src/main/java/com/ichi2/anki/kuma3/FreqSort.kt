// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.libanki.Collection
import com.ichi2.anki.libanki.Utils
import com.ichi2.anki.settings.Prefs
import com.ichi2.anki.snackbar.showSnackbar
import com.ichi2.anki.withProgress
import timber.log.Timber

object FreqSort {
    private val prefs get() = Prefs.sharedPrefs

    private fun flag(
        key: String,
        default: Boolean,
    ) = prefs.getBoolean(key, default)

    private fun text(key: String) = prefs.getString(key, "").orEmpty()

    private fun ids(key: String) = text(key).split(',').mapNotNull { it.toLongOrNull() }.toSet()

    private fun words(key: String) = text(key).split(' ').filter { it.isNotEmpty() }.toSet()

    var enabled: Boolean
        get() = flag("kuma3_freq", false)
        set(v) = prefs.edit { putBoolean("kuma3_freq", v) }

    var onArrive: Boolean
        get() = flag("kuma3_freq_on_arrive", true)
        set(v) = prefs.edit { putBoolean("kuma3_freq_on_arrive", v) }

    var onOpen: Boolean
        get() = flag("kuma3_freq_on_open", true)
        set(v) = prefs.edit { putBoolean("kuma3_freq_on_open", v) }

    var decks: Set<Long>
        get() = ids("kuma3_freq_decks")
        set(v) = prefs.edit { putString("kuma3_freq_decks", v.joinToString(",")) }

    var onlyTags: Set<String>
        get() = words("kuma3_freq_only_tags")
        set(v) = prefs.edit { putString("kuma3_freq_only_tags", v.joinToString(" ")) }

    var skipTags: Set<String>
        get() = words("kuma3_freq_skip_tags")
        set(v) = prefs.edit { putString("kuma3_freq_skip_tags", v.joinToString(" ")) }

    var field: String
        get() = text("kuma3_freq_field").ifBlank { "FreqSort" }
        set(v) = prefs.edit { putString("kuma3_freq_field", v.trim()) }

    var customSearch: String
        get() = text("kuma3_freq_search")
        set(v) = prefs.edit { putString("kuma3_freq_search", v.trim()) }

    private var lastRun: String
        get() = text("kuma3_freq_last")
        set(v) = prefs.edit { putString("kuma3_freq_last", v) }

    private var opened = false

    fun quote(
        kind: String,
        name: String,
    ) = "\"$kind:" + name.replace(Regex("""([\\"*_])"""), """\\$1""") + "\""

    private fun any(terms: List<String>) = if (terms.size == 1) terms[0] else terms.joinToString(" OR ", "(", ")")

    fun pickerSearch(col: Collection): String? {
        val picked = decks
        val names = col.decks.allNamesAndIds(includeFiltered = false).filter { it.id in picked }.map { quote("deck", it.name) }
        if (names.isEmpty()) return null
        val parts = mutableListOf(any(names))
        if (onlyTags.isNotEmpty()) parts += any(onlyTags.map { quote("tag", it) })
        skipTags.forEach { parts += "-" + quote("tag", it) }
        return parts.joinToString(" ")
    }

    fun search(col: Collection): String? {
        val base = customSearch.ifBlank { pickerSearch(col) } ?: return null
        return "($base) is:new"
    }

    fun number(value: String): Long? =
        Regex("""\d+(,\d{3})*""")
            .find(value.replace(Regex("<[^>]*>"), " "))
            ?.value
            ?.replace(",", "")
            ?.toLongOrNull()

    private class Row(
        val id: Long,
        val due: Long,
        val number: Long?,
    )

    private fun rows(
        col: Collection,
        ids: List<Long>,
    ): List<Row> {
        val name = field
        val index = mutableMapOf<Long, Int>()
        val rows = mutableListOf<Row>()
        for (chunk in ids.chunked(500)) {
            col.db
                .query("select c.id, c.due, n.mid, n.flds from cards c join notes n on n.id = c.nid where c.id in ${Utils.ids2str(chunk.toLongArray())}")
                .use { c ->
                    while (c.moveToNext()) {
                        val mid = c.getLong(2)
                        val at =
                            index.getOrPut(mid) {
                                col.notetypes
                                    .get(mid)
                                    ?.fieldsNames
                                    ?.indexOfFirst { it.equals(name, ignoreCase = true) } ?: -1
                            }
                        val value = if (at < 0) null else c.getString(3).split('\u001f').getOrNull(at)
                        rows += Row(c.getLong(0), c.getLong(1), value?.let(::number))
                    }
                }
        }
        return rows
    }

    private fun noteMod(
        col: Collection,
        ids: List<Long>,
    ) = ids.chunked(500).maxOfOrNull { chunk ->
        col.db.queryLongScalar("select max(n.mod) from cards c join notes n on n.id = c.nid where c.id in ${Utils.ids2str(chunk.toLongArray())}")
    } ?: 0

    private fun signature(
        col: Collection,
        search: String,
        ids: List<Long>,
    ) = "$field|$search|${ids.size}|${ids.maxOrNull()}|${noteMod(col, ids)}"

    fun sort(
        col: Collection,
        onlyIfChanged: Boolean = false,
    ): Int {
        val search = search(col) ?: return 0
        val ids = col.findCards(search)
        val signature = signature(col, search, ids)
        if (onlyIfChanged && signature == lastRun) return 0
        val rows = rows(col, ids)
        val order = rows.sortedWith(compareBy<Row>({ it.number ?: Long.MAX_VALUE }, { it.due }, { it.id })).map { it.id }
        val moved = order != rows.sortedWith(compareBy<Row>({ it.due }, { it.id })).map { it.id }
        if (moved) col.sched.sortCards(order, start = 0)
        lastRun = signature
        Timber.i("kuma3: frequency sort checked %d new cards, moved=%b (field %s)", ids.size, moved, field)
        return ids.size
    }

    fun sortFromMenu(
        activity: FragmentActivity,
        done: () -> Unit = {},
    ) = activity.launchCatchingTask {
        val placed = activity.withProgress { withCol { sort(this) } }
        activity.showSnackbar(activity.resources.getQuantityString(R.plurals.kuma3_freq_sorted, placed, placed))
        done()
    }

    suspend fun auto() {
        val first = !opened
        opened = true
        if (!enabled || !(if (first) onOpen else onArrive)) return
        runCatching { withCol { sort(this, onlyIfChanged = true) } }
            .onFailure { Timber.w(it, "kuma3: frequency sort failed") }
    }
}
