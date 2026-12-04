// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import android.annotation.SuppressLint
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.material.snackbar.Snackbar
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.common.time.TimeManager
import com.ichi2.anki.forest.data.Marks
import com.ichi2.anki.kuma3.FrameAdapter
import com.ichi2.anki.kuma3.Kuma3Cache
import com.ichi2.anki.kuma3.Kuma3Settings
import com.ichi2.anki.kuma3.quietly
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.settings.enums.DayTheme
import com.ichi2.anki.snackbar.showSnackbar
import com.ichi2.anki.utils.ext.launchCollectionInLifecycleScope
import com.ichi2.themes.Themes
import org.json.JSONObject
import java.util.Locale

/**
 * One row below the decks: Memory Forest by Barak Levy (MIT), the add-on's phone card (assets/memory_forest/)
 * in one WebView, with its study heatmap. It replaces [com.ichi2.anki.heatmap.HeatmapFooter] while
 * [Kuma3Settings.forest] is on. The page is built from page.html and the payload [ForestPayload.json]; the row is
 * as tall as the page says (KumaForest.height), and 0 rows while there is nothing to show.
 */
class ForestFooter(
    private val deckPicker: DeckPicker,
) : FrameAdapter() {
    /** The payload the page was built from; null: nothing to show. */
    private var payload: String? = null
    private var trees = 0
    private var webView: WebView? = null

    /** The marked days of [payload], the row under the page, and the column holding the page and the row. */
    private var marks = emptyList<Mark>()
    private var column: LinearLayout? = null
    private var markRow: View? = null

    /** What the page is built from now, to load it again only when it changed. */
    private var loaded: String? = null
    private var heightPx = 0

    /** The half hour the page was loaded in: the sky's hours turn on half hours (06:30 and 19:00, an hour either side). */
    private var loadedSlot = 0L

    private fun slot() = TimeManager.time.intTimeMS() / 1_800_000

    init {
        with(deckPicker) { viewModel.flowOfDecksReloaded.launchCollectionInLifecycleScope { reload() } }
        deckPicker.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> webView?.onPause() // the page's animations stop (document.hidden)
                    Lifecycle.Event.ON_RESUME -> {
                        webView?.onResume()
                        // the page works out the hour and the day's scenery only when it is laid out
                        val moves = Kuma3Settings.forestSkyClock || Kuma3Settings.forestScenery == "daily"
                        if (moves && loaded != null && slot() != loadedSlot) webView?.let { load(it) }
                    }
                    Lifecycle.Event.ON_DESTROY -> webView?.destroy()
                    else -> {}
                }
            },
        )
    }

    private suspend fun reload() {
        if (!Kuma3Settings.forest) return show(null)
        quietly("forest") {
            val config =
                ForestConfig(
                    ignoreBefore = Kuma3Settings.forestFrom.orEmpty(),
                    streakFromStart = Kuma3Settings.forestStreakFromStart,
                    streakWeek = Kuma3Settings.forestWeek,
                    scenery = Kuma3Settings.forestScenery,
                    skyClock = Kuma3Settings.forestSkyClock,
                    keepEarlierTrees = Kuma3Settings.forestKeepTrees,
                    nature = Kuma3Settings.forestNature,
                    natureCustom = Kuma3Settings.forestNatureCustom,
                    language = if (Locale.getDefault().language == "es") "es" else "en",
                )
            // (settled is in the key: a sync that changed nothing still lets a held strike or fire come)
            val json = Kuma3Cache.get("forest:$config:${ForestPayload.settled()}") { ForestPayload.build(config) }
            show(json.takeIf { it.length > 2 })
        } ?: show(null)
    }

    private fun show(json: String?) {
        if (json == payload) return
        val hadRow = payload != null
        payload = json
        trees = json?.let { JSONObject(it).optJSONObject("stats")?.optInt("trees") } ?: 0 // the number the page shows
        marks = json?.let { MarkedDays.fromPayload(it) }.orEmpty()
        bindRow()
        if (json == null) heightPx = 0
        if (hadRow == (json != null)) {
            // the row stays: the page is built again with the new data, and keeps its height until it says another
            webView?.let { load(it) }
        } else {
            @Suppress("NotifyDataSetChanged") // a single row
            notifyDataSetChanged()
        }
    }

    private fun bindRow() {
        val column = column ?: return
        markRow?.let { column.removeView(it) }
        markRow = MarkedDays.row(deckPicker, marks, ::edit)?.also { column.addView(it) }
    }

    /** The dialog on screen, so a second tap does not open a second one. */
    private var dialog: AlertDialog? = null

    private fun edit(old: Mark?) {
        if (dialog?.isShowing == true || deckPicker.isFinishing || deckPicker.isDestroyed) return
        dialog = MarkedDays.dialog(deckPicker, marks, old, ::save, ::remove)
    }

    private fun save(
        old: Mark?,
        new: Mark,
    ) = change { json ->
        val base = if (old == null) json else Marks.without(json, old.day.toString())
        Marks.withMark(base, new.day.toString(), new.icon, new.name)
    }

    private fun remove(old: Mark) {
        change { Marks.without(it, old.day.toString()) }
        deckPicker.showSnackbar(R.string.kuma3_marks_removed, Snackbar.LENGTH_LONG) {
            setAction(R.string.undo) { change { Marks.withMark(it, old.day.toString(), old.icon, old.name) } }
        }
    }

    /**
     * Writes the marked days [edit] makes from the stored ones, shows them in the row at once, and builds the forest again
     * without the cache (the cache's key sees the row's mtime, in whole seconds: a remove and its undo may share one).
     */
    private fun change(edit: (String?) -> String) =
        deckPicker.launchCatchingTask {
            val json = edit(MarkedDays.read())
            MarkedDays.write(json)
            marks = MarkedDays.fromJson(json)
            bindRow()
            Kuma3Cache.forget("forest:")
            reload()
        }

    /** The page again, with the payload and the theme. */
    private fun load(view: WebView) {
        // ponytail: the page is loaded again for new data (rare: reviews, sync), not told it; upgrade: re-run phone.js on the new data
        val json = payload ?: return
        val night = Themes.currentTheme !is DayTheme
        val still = Settings.Global.getFloat(deckPicker.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val data = json.replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026")
        val html =
            deckPicker.assets
                .open("memory_forest/page.html")
                .bufferedReader()
                .use { it.readText() }
                .replace("__THEME__", if (night) "night_mode" else "")
                .replace("__ANIMATE__", (!still).toString())
                .replace("__LINK__", MarkedDays.linkColor())
                .replace("__MARK__", JSONObject.quote(deckPicker.getString(R.string.kuma3_marks_add)).replace("<", "\\u003c"))
                .replace("__DATA__", data) // last: the data is not ours to look into
        view.loadDataWithBaseURL("file:///android_asset/memory_forest/", html, "text/html", "utf-8", null)
        loaded = json
        loadedSlot = slot()
    }

    @SuppressLint("SetJavaScriptEnabled") // the add-on's page is JavaScript; it is ours and loads nothing from outside
    private fun createWebView(): WebView =
        WebView(deckPicker).apply {
            setBackgroundColor(0) // transparent: the deck list's own background shows through
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isNestedScrollingEnabled = true // vertical drags go on to the deck list
            with(settings) {
                javaScriptEnabled = true
                blockNetworkLoads = true
                allowFileAccess = false // the assets stay reachable (file:///android_asset)
                allowContentAccess = false
            }
            // a link in the page goes nowhere
            webViewClient =
                object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ) = true
                }
            addJavascriptInterface(
                object {
                    /** The page's height in CSS pixels, 0 while it has no forest. */
                    @JavascriptInterface
                    fun height(cssPx: Int) {
                        this@apply.post { setHeight(this@apply, cssPx) }
                    }

                    /** "+ Mark a day", the link on the heatmap's key line, was tapped. */
                    @JavascriptInterface
                    fun mark() {
                        this@apply.post { edit(null) }
                    }
                },
                "KumaForest",
            )
        }

    private fun setHeight(
        view: WebView,
        cssPx: Int,
    ) {
        // never 0: a view with no height may not be drawn, and its page would never say its size
        val px = maxOf(1, (cssPx * view.resources.displayMetrics.density).toInt())
        // a page being loaded again says 0 first: keep the last height, or the deck list jumps after every review
        if (px == heightPx || (cssPx == 0 && heightPx > 1)) return
        heightPx = px
        view.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px)
    }

    override fun getItemCount() = if (payload == null) 0 else 1

    override fun onBindViewHolder(
        holder: FrameAdapter.Holder,
        position: Int,
    ) {
        val view = webView ?: createWebView().also { webView = it }
        val column = column ?: LinearLayout(deckPicker).apply { orientation = LinearLayout.VERTICAL }.also { column = it }
        if (column.parent !== holder.frame) {
            (column.parent as? ViewGroup)?.removeView(column)
            holder.frame.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (view.parent !== column) {
            (view.parent as? ViewGroup)?.removeView(view)
            column.addView(view, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, heightPx)))
        }
        bindRow()
        view.contentDescription = deckPicker.resources.getQuantityString(R.plurals.kuma3_forest_trees, trees, trees)
        if (loaded != payload) load(view)
    }
}
