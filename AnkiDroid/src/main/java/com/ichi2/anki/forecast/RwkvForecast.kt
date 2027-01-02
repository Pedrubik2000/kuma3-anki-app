// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forecast

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.recyclerview.widget.RecyclerView
import anki.scheduler.RwkvOfflineForecastResponse
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.browser.toIntent
import com.ichi2.anki.common.destinations.BrowserDestination
import com.ichi2.anki.kuma3.Kuma3Cache
import com.ichi2.anki.kuma3.Kuma3Settings
import com.ichi2.anki.kuma3.quietly
import com.ichi2.anki.utils.ext.launchCollectionInLifecycleScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object RwkvForecast {
    private val OFFSETS = listOf(0L, 3600L, 3 * 3600L, -1L)

    private const val NEAR_MARGIN = 0.03f

    private val DUE = Color.rgb(0xE5, 0x39, 0x35)
    private val NEAR = Color.rgb(0xE6, 0x51, 0x00)
    private val SAFE = Color.rgb(0x43, 0xA0, 0x47)
    private val MINIMUM = Color.rgb(0x1E, 0x88, 0xE5)

    private fun ink(color: Int) =
        if (!(com.ichi2.themes.Themes.currentTheme is com.ichi2.anki.settings.enums.DayTheme)) {
            color
        } else {
            when (color) {
                DUE -> Color.rgb(0xC6, 0x28, 0x28)
                SAFE -> Color.rgb(0x2E, 0x7D, 0x32)
                MINIMUM -> Color.rgb(0x15, 0x65, 0xC0)
                else -> color
            }
        }

    private var forecast: RwkvOfflineForecastResponse? = null
    private var graph: GraphFooter? = null

    fun attach(deckPicker: DeckPicker) {
        deckPicker.deckPickerBinding.reviewSummaryTextView.movementMethod = LinkMovementMethod.getInstance()
        with(deckPicker) {
            viewModel.flowOfDecksReloaded.launchCollectionInLifecycleScope {
                forecast =
                    quietly("RWKV forecast") {
                        if (Kuma3Settings.rwkvForecast) latest() else null
                    }
                show(deckPicker, viewModel.flowOfStudiedTodayStats.value)
            }
        }
    }

    private const val MAX_REVIEW_CARDS = 3000

    private val gate = Mutex()

    private var unscored = true

    /** The text and the forest both ask on a reload: one computes it, the other waits for the result. */
    suspend fun latest(): RwkvOfflineForecastResponse? =
        gate.withLock {
            val maxAgeMs = if (unscored) 0L else 60_000L
            Kuma3Cache.get("forecast", maxAgeMs) { load() }.also { unscored = it == null }
        }

    private suspend fun load(): RwkvOfflineForecastResponse? =
        withCol {
            if (db.queryScalar("select count() from cards where type = 2 and queue >= 0") > MAX_REVIEW_CARDS) {
                return@withCol null
            }
            backend.rwkvOfflineForecast(search = "", offsetsSecs = OFFSETS)
        }?.takeIf { it.available && it.cardsCount > 0 }

    fun show(
        deckPicker: DeckPicker,
        studiedToday: String,
    ) {
        val text = SpannableStringBuilder(studiedToday)
        forecast?.let { text.append("\n").append(forecastText(deckPicker, it)) }
        deckPicker.deckPickerBinding.reviewSummaryTextView.text = text
        com.ichi2.anki.kuma3.HomeList
            .summary(text)
        graph?.show(forecast?.cardsList?.takeIf { Kuma3Settings.rwkvForecastGraph })
    }

    private fun forecastText(
        deckPicker: DeckPicker,
        forecast: RwkvOfflineForecastResponse,
    ): CharSequence {
        val cards = forecast.cardsList

        fun dueAt(i: Int) = cards.filter { it.getRecall(i) < it.targetRetention }.map { it.cardId }
        val now = cards.groupBy(::kindNow)
        val dueNow = dueAt(0).toSet()
        val out = SpannableStringBuilder()

        fun count(
            label: String,
            ids: List<Long>,
            color: Int? = null,
        ) {
            val start = out.length
            out.append(label)
            if (color != null) out.setSpan(ForegroundColorSpan(ink(color)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (ids.isEmpty()) return
            val search = "cid:" + ids.joinToString(",")
            out.setSpan(
                object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        deckPicker.startActivity(BrowserDestination.Search(query = search, allDecks = true).toIntent(deckPicker))
                    }

                    override fun updateDrawState(ds: TextPaint) {
                        ds.isUnderlineText = false
                    }
                },
                start,
                out.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        val due = now[DUE].orEmpty().map { it.cardId }
        val near = now[NEAR].orEmpty().map { it.cardId }
        val safe = now[SAFE].orEmpty().map { it.cardId }
        val minimum = now[MINIMUM].orEmpty().map { it.cardId }
        val waiting = cards.filter { it.waiting }.map { it.cardId }
        val c: android.content.Context = deckPicker
        count(c.getString(R.string.kuma3_forecast_below_target, due.size), due, DUE)
        if (waiting.isNotEmpty()) {
            val waitingIds = waiting.toSet()
            val ready = due.filter { it !in waitingIds }
            out.append(": ")
            count(c.getString(R.string.kuma3_forecast_ready, ready.size), ready)
            out.append(", ")
            count(c.getString(R.string.kuma3_forecast_waiting, waiting.size), waiting)
        }
        out.append("\n")
        if (minimum.isNotEmpty()) {
            count(c.getString(R.string.kuma3_forecast_below_minimum, minimum.size), minimum, MINIMUM)
            out.append(" · ")
        }
        count(c.getString(R.string.kuma3_forecast_close, near.size), near, NEAR)
        out.append(" · ")
        count(c.getString(R.string.kuma3_forecast_safe, safe.size), safe, SAFE)
        out.append("\n")
        out.append(c.getString(R.string.kuma3_forecast_if_you_stop))
        val in1h = dueAt(1).filter { it !in dueNow }
        val in3h = dueAt(2).filter { it !in dueNow }
        val tomorrow = dueAt(3)
        count(c.getString(R.string.kuma3_forecast_in_1h, in1h.size), in1h)
        out.append(" · ")
        count(c.getString(R.string.kuma3_forecast_in_3h, in3h.size), in3h)
        out.append(" · ")
        count(c.getString(R.string.kuma3_forecast_by_tomorrow, tomorrow.size), tomorrow)
        if (forecast.hasRolloverWithMinimum() && forecast.rolloverWithMinimum > tomorrow.size) {
            out.append(c.getString(R.string.kuma3_forecast_with_minimum, forecast.rolloverWithMinimum))
        }
        return out
    }

    fun graphFooter(deckPicker: DeckPicker): RecyclerView.Adapter<*> {
        val footer = GraphFooter()
        graph = footer
        deckPicker.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY && graph === footer) graph = null
            },
        )
        return footer
    }

    private class GraphFooter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var cards: List<RwkvOfflineForecastResponse.Card>? = null

        fun show(cards: List<RwkvOfflineForecastResponse.Card>?) {
            if (cards == this.cards) return
            this.cards = cards
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = if (cards.isNullOrEmpty()) 0 else 1

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): RecyclerView.ViewHolder {
            val density = parent.resources.displayMetrics.density
            val layout =
                LinearLayout(parent.context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    val pad = (16 * density).toInt()
                    setPadding(pad, pad / 2, pad, pad)
                    addView(
                        TextView(context).apply {
                            text = context.getString(R.string.kuma3_forecast_graph_caption)
                            textSize = 12f
                            alpha = 0.7f
                            gravity = android.view.Gravity.CENTER
                        },
                    )
                    addView(
                        GraphView(context),
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                }
            return object : RecyclerView.ViewHolder(layout) {}
        }

        override fun onBindViewHolder(
            holder: RecyclerView.ViewHolder,
            position: Int,
        ) {
            ((holder.itemView as ViewGroup).getChildAt(1) as GraphView).cards = cards.orEmpty()
        }
    }

    private class GraphView(
        context: android.content.Context,
    ) : View(context) {
        var cards: List<RwkvOfflineForecastResponse.Card> = emptyList()
            set(value) {
                field = value
                laidOutFor = 0
                requestLayout()
                invalidate()
            }
        private val density = resources.displayMetrics.density
        private val dot = 5 * density
        private val axis = 12 * density
        private val pad = dot
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color =
                    if (com.ichi2.themes.Themes.currentTheme is com.ichi2.anki.settings.enums.DayTheme) {
                        Color.DKGRAY
                    } else {
                        Color.GRAY
                    }
                textSize = 10 * density
                textAlign = Paint.Align.CENTER
            }
        private var laidOutFor = 0
        private var dots: List<Triple<Float, Float, Int>> = emptyList()
        private var graphHeight = 0f

        private fun x(recall: Float) = pad + (laidOutFor - 2 * pad) * ((recall - AXIS_MIN) / (1 - AXIS_MIN)).coerceIn(0f, 1f)

        private fun layOut(width: Int) {
            if (width == laidOutFor) return
            laidOutFor = width
            val sorted = cards.sortedBy { it.getRecall(0) }
            val bins = sorted.map { ((x(it.getRecall(0)) - pad) / dot).toInt() }
            val tallest =
                bins
                    .groupingBy { it }
                    .eachCount()
                    .values
                    .maxOrNull() ?: 1
            val step = minOf(dot * 1.2f, MAX_HEIGHT_DP * density / maxOf(1, tallest))
            val stacked = HashMap<Int, Int>()
            dots =
                sorted.mapIndexed { i, card ->
                    val n = stacked.merge(bins[i], 1, Int::plus)!!
                    Triple(x(card.getRecall(0)), (n - 1) * step + dot / 2, kindNow(card))
                }
            graphHeight = (tallest - 1) * step + dot + 4 * density
        }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            if (width == 0 || cards.isEmpty()) return setMeasuredDimension(width, 0)
            layOut(width)
            setMeasuredDimension(width, (graphHeight + axis).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            if (width == 0 || cards.isEmpty()) return
            layOut(width)
            val base = graphHeight
            paint.color = Color.argb(40, Color.red(NEAR), Color.green(NEAR), Color.blue(NEAR))
            for (t in cards.map { it.targetRetention }.distinct()) canvas.drawRect(x(t), 0f, x(t + NEAR_MARGIN), base, paint)
            paint.color = Color.GRAY
            paint.strokeWidth = 0.5f * density
            canvas.drawLine(pad, base, width - pad, base, paint)
            for ((cx, h, colour) in dots) {
                paint.color = colour
                canvas.drawCircle(cx, base - h, dot / 2, paint)
            }
            paint.color = DUE
            paint.strokeWidth = 1.5f * density
            for (t in cards.map { it.targetRetention }.distinct()) canvas.drawLine(x(t), 0f, x(t), base, paint)
            for (k in 0..4) {
                val v = AXIS_MIN + (1 - AXIS_MIN) * k / 4
                text.textAlign =
                    when (k) {
                        0 -> Paint.Align.LEFT
                        4 -> Paint.Align.RIGHT
                        else -> Paint.Align.CENTER
                    }
                val at =
                    if (k == 0) {
                        0f
                    } else if (k == 4) {
                        width.toFloat()
                    } else {
                        x(v)
                    }
                canvas.drawText("${Math.round(v * 100)}%", at, base + axis - 2 * dot / 5, text)
            }
        }

        companion object {
            const val AXIS_MIN = 0.6f
            const val MAX_HEIGHT_DP = 60
        }
    }

    private fun kindNow(card: RwkvOfflineForecastResponse.Card): Int {
        val r = card.getRecall(0)
        return when {
            r < card.targetRetention -> DUE
            card.minimumToday -> MINIMUM
            r < card.targetRetention + NEAR_MARGIN -> NEAR
            else -> SAFE
        }
    }
}
