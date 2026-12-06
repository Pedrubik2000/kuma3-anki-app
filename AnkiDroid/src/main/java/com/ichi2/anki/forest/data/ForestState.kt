// SPDX-License-Identifier: GPL-3.0-or-later
// Ported from Memory Forest 1.7.0 (c) 2026 Barak Levy, MIT licence: state.py (load_state, save_state)

package com.ichi2.anki.forest.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import timber.log.Timber
import java.io.File

class ForestState(
    private val file: File? = null,
) {
    private var held: Map<String, Any?>? = null

    fun load(): MutableMap<String, Any?> {
        val json = held ?: file?.takeIf { it.isFile }?.let { read(it) } ?: emptyMap()
        held = json
        return LinkedHashMap(json)
    }

    fun save(state: Map<String, Any?>) {
        held = state
        try {
            file?.let { f ->
                f.parentFile?.mkdirs()
                val tmp = File(f.path + ".tmp")
                tmp.writeText(Payload.toJson(state).toString())
                if (!tmp.renameTo(f)) f.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            Timber.w(e, "Memory Forest: could not keep its state in %s", file)
        }
    }

    private fun read(f: File): Map<String, Any?> =
        try {
            (plain(Json.parseToJsonElement(f.readText())) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
        } catch (e: Exception) {
            Timber.w(e, "Memory Forest: could not read its state in %s", f)
            emptyMap()
        }

    companion object {
        fun parse(text: String): Any? =
            try {
                plain(Json.parseToJsonElement(text))
            } catch (_: Exception) {
                null
            }

        fun plain(e: JsonElement): Any? =
            when (e) {
                is JsonNull -> null
                is JsonObject -> e.mapValues { plain(it.value) }
                is JsonArray -> e.map { plain(it) }
                is JsonPrimitive ->
                    when {
                        e.isString -> e.content
                        e.content == "true" || e.content == "false" -> e.content.toBoolean()
                        else ->
                            e.content.toLongOrNull()?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
                                ?: e.content.toDouble()
                    }
            }
    }
}
