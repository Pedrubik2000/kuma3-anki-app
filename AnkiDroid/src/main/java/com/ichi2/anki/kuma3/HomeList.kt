// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki.kuma3

import android.content.Context
import android.text.method.LinkMovementMethod
import android.widget.TextView
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.deckpicker.DisplayDeckNode
import com.ichi2.anki.widgets.DeckAdapter

object HomeList {
    private var done: Done? = null
    private var today: Today? = null
    private var banner: RwkvWait.Banner? = null

    fun rwkvWaiting(shown: Boolean) {
        banner?.shown = shown
    }

    var searching = false
        set(v) {
            if (field == v) return
            field = v
            done?.resubmit()
        }

    fun adapter(
        picker: DeckPicker,
        decks: DeckAdapter,
        footers: List<RecyclerView.Adapter<*>>,
    ): RecyclerView.Adapter<*> {
        done = null
        today = null
        banner = null
        searching = false
        val d = Done(decks).also { done = it }
        val t = Today().also { today = it }
        val b = RwkvWait.Banner().also { banner = it }
        picker.deckPickerBinding.decks.itemAnimator =
            DefaultItemAnimator().apply {
                addDuration = 0
                removeDuration = 0
                moveDuration = 0
                changeDuration = 0
            }
        return ConcatAdapter(listOf(b, decks, d, t) + footers)
    }

    fun submit(
        decks: DeckAdapter,
        data: List<DisplayDeckNode>,
        hasSubDecks: Boolean,
    ) {
        val d = done
        if (d == null || d.decks !== decks) return decks.submit(data, hasSubDecks)
        d.last = data
        d.hasSubDecks = hasSubDecks
        d.resubmit()
    }

    fun summary(text: CharSequence) {
        today?.let {
            it.text = text
            @Suppress("NotifyDataSetChanged")
            it.notifyDataSetChanged()
        }
    }

    fun px(
        context: Context,
        dp: Float,
    ) = (dp * context.resources.displayMetrics.density + 0.5f).toInt()

    private fun due(n: DisplayDeckNode) = n.newCount + n.lrnCount + n.revCount

    private class Done(
        val decks: DeckAdapter,
    ) : FrameAdapter() {
        var last: List<DisplayDeckNode> = emptyList()
        var hasSubDecks = false
        private var open = false
        private var hidden = 0

        fun resubmit() {
            val (shown, count) = visible(last, open, searching || !Kuma3Settings.foldDone) { due(it) }
            val was = hidden
            hidden = count
            decks.submit(shown, hasSubDecks)
            if ((was > 0) != (hidden > 0)) {
                @Suppress("NotifyDataSetChanged")
                notifyDataSetChanged()
            } else if (hidden > 0) {
                notifyItemChanged(0)
            }
        }

        override fun getItemCount() = if (hidden > 0) 1 else 0

        override fun onBindViewHolder(
            holder: FrameAdapter.Holder,
            position: Int,
        ) {
            val c = holder.frame.context
            holder.frame.removeAllViews()
            holder.frame.addView(
                TextView(c).apply {
                    textSize = 14f
                    text =
                        c.resources.getQuantityString(
                            if (open) R.plurals.kuma3_decks_done_hide else R.plurals.kuma3_decks_done,
                            hidden,
                            hidden,
                        )
                    alpha = 0.7f
                    setPadding(px(c, 16f), px(c, 10f), px(c, 16f), px(c, 10f))
                    setOnClickListener {
                        open = !open
                        resubmit()
                    }
                },
            )
        }
    }

    private class Today : FrameAdapter() {
        var text: CharSequence = ""

        override fun getItemCount() = if (text.isEmpty()) 0 else 1

        override fun onBindViewHolder(
            holder: FrameAdapter.Holder,
            position: Int,
        ) {
            val c = holder.frame.context
            holder.frame.removeAllViews()
            holder.frame.addView(
                TextView(c).apply {
                    textSize = 14f
                    text = this@Today.text
                    movementMethod = LinkMovementMethod.getInstance()
                    setPadding(px(c, 10f), px(c, 4f), px(c, 10f), px(c, 6f))
                },
            )
        }
    }
}

internal fun <T> visible(
    decks: List<T>,
    open: Boolean,
    searching: Boolean,
    due: (T) -> Int,
): Pair<List<T>, Int> {
    val waiting = decks.filter { due(it) > 0 }
    val hidden = if (searching || waiting.isEmpty()) 0 else decks.size - waiting.size
    return (if (open || hidden == 0) decks else waiting) to hidden
}
