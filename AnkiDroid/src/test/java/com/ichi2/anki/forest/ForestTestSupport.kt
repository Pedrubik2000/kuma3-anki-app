// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import com.ichi2.anki.forest.data.ForestDb
import com.ichi2.anki.forest.data.ForestRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.ZoneId

/** A row held in an array, for databases that hand over whole lists. */
class ArrayRow(
    private val v: Array<Any?>,
) : ForestRow {
    override val size get() = v.size

    override fun long(i: Int) = (v[i] as Number).toLong()

    override fun double(i: Int) = (v[i] as Number).toDouble()

    override fun string(i: Int) = v[i] as String?

    override fun isNull(i: Int) = v[i] == null

    override fun any(i: Int) = v[i]
}

/** A [ForestDb] over something that runs a statement with its numbers written into the SQL (all the add-on's arguments are numbers). */
abstract class ListDb : ForestDb {
    abstract fun rows(sql: String): List<Array<Any?>>

    override fun query(
        sql: String,
        vararg args: Any,
        row: (ForestRow) -> Unit,
    ) {
        var text = sql
        for (a in args) text = text.replaceFirst("?", a.toString())
        for (r in rows(text)) row(ArrayRow(r))
    }
}

/** What the forest tests share: the add-on's reference vectors (src/test/resources/forest/) and a JSON diff. */
object ForestTestSupport {
    /** The zone the reference was made in (make_ref.py). */
    val ZONE: ZoneId = ZoneId.of("America/New_York")

    private fun text(path: String): String =
        ForestTestSupport::class.java.classLoader!!
            .getResourceAsStream("forest/$path")!!
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    fun fixture(name: String): JsonElement = Json.parseToJsonElement(text("$name.json"))

    /** `locales/<name>.json` of the add-on, as the caller of ForestPayload hands it over. */
    fun locale(name: String): String? =
        try {
            text("locales/$name.json")
        } catch (_: Exception) {
            null
        }

    /** What a comparison counted: leaf fields compared, and the ones that differ (the first few, by path). */
    class Diff {
        var compared = 0
        var different = 0
        val first = ArrayList<String>()

        fun note(message: String) {
            different++
            if (first.size < 25) first.add(message)
        }

        override fun toString() = "compared=$compared different=$different ${first.joinToString("; ")}"
    }

    /** Compares [expected] (the add-on's) with [actual] (ours): numbers by value, `ignore` paths skipped. */
    fun compare(
        expected: JsonElement?,
        actual: JsonElement?,
        diff: Diff = Diff(),
        path: String = "$",
        ignore: Set<String> = emptySet(),
    ): Diff {
        if (path in ignore) return diff
        when {
            expected is JsonObject && actual is JsonObject -> {
                for (k in expected.keys + actual.keys) compare(expected[k], actual[k], diff, "$path.$k", ignore)
            }
            expected is JsonArray && actual is JsonArray -> {
                diff.compared++ // (its length)
                if (expected.size != actual.size) diff.note("$path: size ${expected.size} != ${actual.size}")
                for (i in 0 until minOf(expected.size, actual.size)) compare(expected[i], actual[i], diff, "$path[$i]", ignore)
            }
            expected is JsonPrimitive && actual is JsonPrimitive -> {
                diff.compared++
                val same =
                    if (!expected.isString && !actual.isString && expected !is JsonNull && actual !is JsonNull) {
                        val a = expected.content.toDoubleOrNull()
                        val b = actual.content.toDoubleOrNull()
                        if (a != null && b != null) a == b else expected.content == actual.content
                    } else {
                        expected.isString == actual.isString && expected.content == actual.content
                    }
                if (!same) diff.note("$path: ${expected.content} != ${actual.content}")
            }
            else -> {
                diff.compared++
                diff.note("$path: ${expected?.toString()?.take(60)} != ${actual?.toString()?.take(60)}")
            }
        }
        return diff
    }

    fun JsonElement.obj() = jsonObject

    fun JsonElement.arr() = jsonArray

    fun JsonElement.str() = jsonPrimitive.content

    fun JsonElement.int() = jsonPrimitive.content.toInt()

    fun JsonElement.long() = jsonPrimitive.content.toLong()

    fun JsonElement.dbl() = jsonPrimitive.content.toDouble()

    fun JsonElement.orNull() = if (this is JsonNull) null else this
}
