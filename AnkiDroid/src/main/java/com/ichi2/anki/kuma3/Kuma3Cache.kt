// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki.kuma3

import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.common.time.TimeManager
import kotlinx.coroutines.CancellationException
import timber.log.Timber

object Kuma3Cache {
    private class Entry(
        val key: List<Long?>,
        val madeAt: Long,
        val value: Any?,
    )

    private val entries = HashMap<String, Entry>()

    private suspend fun fingerprint(): List<Long> = withCol { listOf(db.queryLongScalar("select mod from col"), sched.today.toLong()) }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> get(
        name: String,
        maxAgeMs: Long = Long.MAX_VALUE,
        also: Long? = null,
        load: suspend () -> T,
    ): T {
        val key = fingerprint() + also
        val now = TimeManager.time.intTimeMS()
        synchronized(entries) { entries[name] }
            ?.takeIf { it.key == key && now - it.madeAt < maxAgeMs }
            ?.let { return it.value as T }
        val value = load()
        synchronized(entries) { entries[name] = Entry(key, now, value) }
        return value
    }
}

suspend fun <T> quietly(
    what: String,
    block: suspend () -> T,
): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "%s unavailable", what)
        null
    }
