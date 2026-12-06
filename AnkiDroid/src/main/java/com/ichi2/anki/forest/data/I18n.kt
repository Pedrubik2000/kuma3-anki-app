// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: i18n.py

package com.ichi2.anki.forest.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import java.time.LocalDate
import kotlin.math.floor

class I18n(
    val lang: String,
    private val locale: (String) -> String?,
) {
    private fun read(name: String): JsonObject =
        try {
            locale(name)?.let { Json.parseToJsonElement(it) as? JsonObject } ?: JsonObject(emptyMap())
        } catch (_: Exception) {
            JsonObject(emptyMap())
        }

    private fun word(e: JsonElement): Any? =
        when (e) {
            is JsonPrimitive -> if (e.isString) e.content else null
            is JsonObject -> e.mapValues { (it.value as? JsonPrimitive)?.content ?: "" }
            else -> null
        }

    private val scenery: JsonObject = read("scenery")

    val presets: Presets by lazy { Presets(scenery) }

    private val english: Map<String, Any> =
        ((scenery["english"] as? JsonObject)?.mapValues { (it.value as JsonPrimitive).content } ?: emptyMap<String, Any>()) +
            read("en").mapNotNull { (k, v) -> word(v)?.let { k to it } }.toMap()

    private fun base(tag: String) = tag.substringBefore('-').lowercase()

    private val translations: Map<String, Any> by lazy {
        val parts = lang.split("-")
        val out = HashMap<String, Any>()
        for (i in 1..parts.size) {
            val name = parts.take(i).joinToString("-")
            if (name == "en") continue
            for ((k, v) in read(name)) {
                val text = (v as? JsonObject)?.get("text") ?: continue
                word(text)?.let { out[k] = it }
            }
        }
        out
    }

    private val translated: Boolean by lazy { base(lang) == "en" || translations.isNotEmpty() }

    private val table: Map<String, Any> by lazy { english + translations }

    private val formatLang: String get() = if (lang == "en" || !translated) "en-US" else lang

    private val direction: String get() = if (translated && base(lang) in RTL) "rtl" else "ltr"

    private val pluralRule: String
        get() {
            val tag = if (translated) lang else "en"
            return PLURAL_RULE[tag] ?: PLURAL_RULE[base(tag)] ?: "one_other"
        }

    private fun fill(
        text: String,
        values: Map<String, Any>,
    ): String = if (values.isEmpty()) text else PLACEHOLDER.replace(text) { m -> values[m.groupValues[1]]?.toString() ?: m.value }

    @Suppress("UNCHECKED_CAST")
    fun t(
        key: String,
        values: Map<String, Any> = emptyMap(),
    ): String {
        val found = table[key] ?: key
        return fill(if (found is String) found else (found as Map<String, String>)["other"] ?: key, values)
    }

    fun num(n: Long): String {
        val sep = GROUPING[base(formatLang)] ?: ","
        return String.format(java.util.Locale.ROOT, "%,d", n).replace(",", sep)
    }

    fun tn(
        key: String,
        n: Int,
        values: Map<String, Any> = emptyMap(),
    ): String {
        val all = values + ("n" to num(n.toLong()))
        var found: Any = table[key] ?: key
        if (found is Map<*, *>) {
            val own = key in translations
            val rule = if (own) pluralRule else "one_other"
            val count = Math.abs(floor(n + 0.5).toInt())
            val form =
                when (rule) {
                    "zero_one_other" -> if (count == 0 || count == 1) "one" else "other"
                    "other" -> "other"
                    else -> if (count == 1) "one" else "other"
                }
            found = (found[form] as? String)?.takeIf { it.isNotEmpty() } ?: (found["other"] as? String)?.takeIf { it.isNotEmpty() } ?: key
        }
        return fill(found as String, all)
    }

    private fun month(
        m: Int,
        short: Boolean,
    ): String = t(if (short) "month_short.${MONTHS[m - 1].take(3)}" else "month.${MONTHS[m - 1]}")

    fun dayMonthYear(
        d: LocalDate,
        short: Boolean = false,
    ): String = t("date.day_month_year", mapOf("day" to d.dayOfMonth, "month" to month(d.monthValue, short), "year" to d.year))

    fun dayMonth(
        d: LocalDate,
        short: Boolean = false,
    ): String = t("date.day_month", mapOf("day" to d.dayOfMonth, "month" to month(d.monthValue, short)))

    fun scenery(
        kind: String,
        key: String,
    ): String = t("$kind.$key")

    fun pageStrings(): Map<String, Any?> {
        val catalog = read("catalog")
        val web =
            if (catalog.isEmpty()) {
                null
            } else {
                catalog.filterValues { (it as? JsonObject)?.get("web")?.let { w -> (w as? JsonPrimitive)?.boolean == true } == true }.keys
            }
        val words = LinkedHashMap<String, Any?>()
        for ((k, v) in table) if ((web == null || k in web) && v != english[k]) words[k] = v
        return linkedMapOf("lang" to lang, "format" to formatLang, "dir" to direction, "plural" to pluralRule, "strings" to words)
    }

    private companion object {
        val PLACEHOLDER = Regex("\\{(\\w+)\\}")
        val MONTHS =
            listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        val RTL = setOf("ar", "fa", "he", "ug", "ur", "yi")
        val PLURAL_RULE =
            mapOf(
                "fr" to "zero_one_other",
                "pt" to "zero_one_other",
                "ja" to "other",
                "zh" to "other",
                "ko" to "other",
                "pt-PT" to "one_other",
            )
        val GROUPING = mapOf("de" to ".", "es" to ".", "it" to ".", "nl" to ".", "pt" to ".", "fr" to " ", "ru" to " ")
    }
}
