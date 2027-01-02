// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki.kuma3

import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import com.ichi2.anki.R
import com.ichi2.anki.RwkvOffline
import com.ichi2.anki.libanki.Collection
import timber.log.Timber

object RwkvWait {
    fun decks(col: Collection): Set<Long> {
        val status =
            try {
                col.backend.rwkvOfflineInstantPassStep(restart = false, statusOnly = true)
            } catch (e: Exception) {
                Timber.w(e, "RWKV status not read for the deck list")
                return emptySet()
            }
        if (status.available || status.buildError.isNotEmpty() || RwkvOffline.gaveUp) return emptySet()
        return instantDecks(col)
    }

    /** The decks whose own preset uses RWKV-Instant, without their parents. */
    fun ownInstantDecks(col: Collection): Set<Long> {
        val instantByConfig = HashMap<Long, Boolean>()
        return col.decks
            .allNamesAndIds(skipEmptyDefault = false, includeFiltered = false)
            .map { it.id }
            .filterTo(HashSet()) { deck ->
                val config = col.decks.get(deck, default = false)?.conf ?: return@filterTo false
                instantByConfig.getOrPut(config) {
                    col.backend
                        .getDeckConfig(config)
                        .config.rwkvReviewInstantOrderEnabled
                }
            }
    }

    fun instantDecks(col: Collection): Set<Long> =
        try {
            val names = col.decks.allNamesAndIds(skipEmptyDefault = false, includeFiltered = false)
            val idByName = names.associate { it.name to it.id }
            val instantByConfig = HashMap<Long, Boolean>()
            val waiting = HashSet<Long>()
            for (deck in names) {
                val config = col.decks.get(deck.id, default = false)?.conf ?: continue
                val instant =
                    instantByConfig.getOrPut(config) {
                        col.backend
                            .getDeckConfig(config)
                            .config.rwkvReviewInstantOrderEnabled
                    }
                if (!instant) continue
                var name = deck.name
                while (true) {
                    idByName[name]?.let(waiting::add)
                    val cut = name.lastIndexOf("::")
                    if (cut < 0) break
                    name = name.substring(0, cut)
                }
            }
            waiting
        } catch (e: Exception) {
            Timber.w(e, "RWKV-Instant decks not read for the deck list")
            emptySet()
        }

    class Banner : FrameAdapter() {
        var shown = false
            set(value) {
                if (field == value) return
                field = value
                if (value) notifyItemInserted(0) else notifyItemRemoved(0)
            }

        override fun getItemCount() = if (shown) 1 else 0

        override fun onBindViewHolder(
            holder: FrameAdapter.Holder,
            position: Int,
        ) {
            val c = holder.frame.context
            val primary = MaterialColors.getColor(holder.frame, androidx.appcompat.R.attr.colorPrimary)
            holder.frame.removeAllViews()
            holder.frame.addView(
                LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundColor(ColorUtils.setAlphaComponent(primary, 0x26))
                    val pad = HomeList.px(c, 16f)
                    setPadding(pad, HomeList.px(c, 12f), pad, HomeList.px(c, 12f))
                    addView(
                        ProgressBar(c).apply { isIndeterminate = true },
                        LinearLayout.LayoutParams(HomeList.px(c, 28f), HomeList.px(c, 28f)).apply {
                            marginEnd = HomeList.px(c, 16f)
                        },
                    )
                    addView(
                        LinearLayout(c).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(
                                TextView(c).apply {
                                    textSize = 15f
                                    setTypeface(typeface, Typeface.BOLD)
                                    setText(R.string.kuma3_rwkv_wait_title)
                                },
                            )
                            addView(
                                TextView(c).apply {
                                    textSize = 14f
                                    setText(R.string.kuma3_rwkv_wait_text)
                                },
                            )
                        },
                    )
                },
            )
        }
    }
}
