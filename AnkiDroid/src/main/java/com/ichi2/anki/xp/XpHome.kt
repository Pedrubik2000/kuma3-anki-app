// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki.xp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.deckpicker.DisplayDeckNode
import com.ichi2.anki.kuma3.FrameAdapter
import com.ichi2.anki.widgets.DeckAdapter
import com.ichi2.anki.xp.XpChrome.px

object XpHome {
    private var player: Player? = null
    private var done: Done? = null
    private var today: Today? = null

    var searching = false
        set(v) {
            if (field == v) return
            field = v
            done?.resubmit()
        }

    fun adapter(
        picker: DeckPicker,
        decks: DeckAdapter,
        footers: List<Pair<String, RecyclerView.Adapter<*>>>,
    ): RecyclerView.Adapter<*> {
        val d = Done(decks).also { done = it }
        val t = Today().also { today = it }
        picker.deckPickerBinding.decks.itemAnimator =
            DefaultItemAnimator().apply {
                addDuration = 0
                removeDuration = 0
                moveDuration = 0
                changeDuration = 0
            }
        val rest = listOf(picker.getString(R.string.kuma3_xp_today) to t, footers[1], footers[0]) + footers.drop(2)
        if (!XpChrome.isOn()) {
            player = null
            return ConcatAdapter(listOf(decks, d) + rest.map { it.second })
        }
        val p = Player(picker).also { player = it }
        val deckLabel = picker.getString(R.string.kuma3_xp_decks)
        val labels =
            mutableMapOf<RecyclerView.Adapter<*>, String>(
                p to picker.getString(R.string.kuma3_xp_player),
                decks to deckLabel,
                d to deckLabel,
            )
        rest.forEach { labels[it.second] = it.first }
        val concat = ConcatAdapter(listOf(p, decks, d) + rest.map { it.second })
        picker.deckPickerBinding.decks.addItemDecoration(Boxes(picker, concat, labels))
        return concat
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

    fun resume() {
        player?.notifyItemChanged(0)
    }

    private fun due(n: DisplayDeckNode) = n.newCount + n.lrnCount + n.revCount

    private fun text(
        context: Context,
        sp: Float,
    ) = TextView(context).apply {
        textSize = sp
        if (XpChrome.isOn()) {
            setTextColor(Color.BLACK)
            typeface = ResourcesCompat.getFont(context, R.font.xp_tahoma)
        }
    }

    private fun link(
        context: Context,
        label: String,
        open: () -> Unit,
    ) = text(context, 13f).apply {
        text = label
        setTextColor(Color.rgb(0x1d, 0x4f, 0xa8))
        setOnClickListener { open() }
    }

    private class Player(
        val picker: DeckPicker,
    ) : FrameAdapter() {
        override fun getItemCount() = 1

        override fun onBindViewHolder(
            holder: FrameAdapter.Holder,
            position: Int,
        ) {
            val c = holder.frame.context
            XpGame.init(c)
            val g = XpGame.g
            val lv = XpGame.level(g.xp)
            val from = XpGame.levelStart(lv)
            val span = 100 * (lv + 1)
            val quests = XpGame.quests()
            val got = quests.count { it.id in g.today.got }
            val pad = px(c, 10f)
            val top =
                LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        text(c, 16f).apply {
                            text = "Lv ${lv + 1}"
                            typeface = ResourcesCompat.getFont(c, R.font.xp_tahoma_bold)
                        },
                    )
                    addView(
                        Bar(c, (g.xp - from).toFloat() / span),
                        LinearLayout.LayoutParams(0, px(c, 12f), 1f).apply {
                            marginStart = pad
                            marginEnd = pad
                        },
                    )
                    addView(text(c, 13f).apply { text = "${g.xp - from}/$span XP" })
                }
            val bottom =
                LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, pad / 2, 0, 0)
                    addView(
                        text(c, 13f).apply {
                            text =
                                "🔥 ${c.resources.getQuantityString(R.plurals.kuma3_xp_days, g.streak, g.streak)}   " +
                                c.getString(R.string.kuma3_xp_goal_progress, g.reps, g.goal)
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(link(c, c.getString(R.string.kuma3_xp_quests_link, got, quests.size)) { XpWindows.quests(picker) })
                    addView(
                        link(
                            c,
                            c.getString(R.string.kuma3_xp_trophies_link),
                        ) { XpWindows.trophies(picker) }.apply { setPadding(pad, 0, 0, 0) },
                    )
                }
            holder.frame.removeAllViews()
            holder.frame.addView(
                LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(pad, pad / 2, pad, pad / 2)
                    addView(top)
                    addView(bottom)
                },
            )
        }
    }

    private class Bar(
        context: Context,
        val f: Float,
    ) : View(context) {
        private val paint = Paint()

        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.color = Color.rgb(0x31, 0x6a, 0xc5)
            canvas.drawRect(1f, 1f, 1 + (width - 2) * f.coerceIn(0f, 1f), height - 1f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = Color.rgb(0x7f, 0x9d, 0xb9)
            canvas.drawRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, paint)
        }
    }

    private class Done(
        val decks: DeckAdapter,
    ) : FrameAdapter() {
        var last: List<DisplayDeckNode> = emptyList()
        var hasSubDecks = false
        private var open = false
        private var hidden = 0

        fun resubmit() {
            val waiting = last.filter { due(it) > 0 }
            val was = hidden
            hidden = if (searching || waiting.isEmpty()) 0 else last.size - waiting.size
            decks.submit(if (open || hidden == 0) last else waiting, hasSubDecks)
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
                text(c, 14f).apply {
                    text =
                        c.resources.getQuantityString(
                            if (open) R.plurals.kuma3_xp_decks_done_hide else R.plurals.kuma3_xp_decks_done,
                            hidden,
                            hidden,
                        )
                    if (XpChrome.isOn()) setTextColor(Color.rgb(0x59, 0x59, 0x59)) else alpha = 0.7f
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
                text(c, 14f).apply {
                    text = this@Today.text
                    movementMethod =
                        android.text.method.LinkMovementMethod
                            .getInstance()
                    setPadding(px(c, 10f), px(c, 4f), px(c, 10f), px(c, 6f))
                },
            )
        }
    }

    private class Boxes(
        context: Context,
        val concat: ConcatAdapter,
        val labels: Map<RecyclerView.Adapter<*>, String>,
    ) : RecyclerView.ItemDecoration() {
        private val side = px(context, 8f)
        private val head = px(context, 20f)
        private val foot = px(context, 8f)
        private val frame =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = context.resources.displayMetrics.density
                color = Color.rgb(0xd0, 0xd0, 0xbf)
            }
        private val label =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(0x00, 0x46, 0xd5)
                textSize = px(context, 13f).toFloat()
                typeface = ResourcesCompat.getFont(context, R.font.xp_tahoma)
            }
        private val clear = Paint().apply { color = Color.WHITE }

        private fun labelAt(pos: Int): String? =
            if (pos < 0 || pos >= concat.itemCount) null else labels[concat.getWrappedAdapterAndPosition(pos).first]

        override fun getItemOffsets(
            out: Rect,
            view: View,
            parent: RecyclerView,
            state: RecyclerView.State,
        ) {
            val pos = parent.getChildAdapterPosition(view)
            val l = labelAt(pos) ?: return
            out.left = side
            out.right = side
            if (labelAt(pos - 1) != l) out.top = head
            if (labelAt(pos + 1) != l) out.bottom = foot
        }

        override fun onDraw(
            c: Canvas,
            parent: RecyclerView,
            state: RecyclerView.State,
        ) {
            val inset = side / 2f
            var i = 0
            while (i < parent.childCount) {
                val first = parent.getChildAt(i)
                val pos = parent.getChildAdapterPosition(first)
                val l = labelAt(pos)
                if (l == null) {
                    i++
                    continue
                }
                var j = i
                while (j + 1 < parent.childCount && labelAt(parent.getChildAdapterPosition(parent.getChildAt(j + 1))) == l) j++
                val last = parent.getChildAt(j)
                val startsHere = labelAt(pos - 1) != l
                val endsHere = labelAt(parent.getChildAdapterPosition(last) + 1) != l
                val top = if (startsHere) first.top - head / 2f else -side.toFloat()
                val bottom = if (endsHere) last.bottom + foot / 2f else parent.height + side.toFloat()
                c.drawRoundRect(RectF(inset, top, parent.width - inset, bottom), side / 2f, side / 2f, frame)
                if (startsHere) {
                    val x = side * 2f
                    val w = label.measureText(l)
                    c.drawRect(x - 4, top - label.textSize / 2, x + w + 4, top + label.textSize / 2, clear)
                    c.drawText(l, x, top + label.textSize / 3, label)
                }
                i = j + 1
            }
        }
    }
}
