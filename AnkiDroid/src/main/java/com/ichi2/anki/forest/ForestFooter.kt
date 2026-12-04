// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import android.annotation.SuppressLint
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.common.time.TimeManager
import com.ichi2.anki.kuma3.FrameAdapter
import com.ichi2.anki.kuma3.Kuma3Cache
import com.ichi2.anki.kuma3.Kuma3Settings
import com.ichi2.anki.kuma3.quietly
import com.ichi2.anki.settings.enums.DayTheme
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
                    language = if (Locale.getDefault().language == "es") "es" else "en",
                )
            val json = Kuma3Cache.get("forest:$config") { ForestPayload.build(config) }
            show(json.takeIf { it.length > 2 })
        } ?: show(null)
    }

    private fun show(json: String?) {
        if (json == payload) return
        val hadRow = payload != null
        payload = json
        trees = json?.let { JSONObject(it).optJSONObject("stats")?.optInt("trees") } ?: 0 // the number the page shows
        if (json == null) heightPx = 0
        if (hadRow == (json != null)) {
            // the row stays: the page is built again with the new data, and keeps its height until it says another
            webView?.let { load(it) }
        } else {
            @Suppress("NotifyDataSetChanged") // a single row
            notifyDataSetChanged()
        }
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
        view.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px)
    }

    override fun getItemCount() = if (payload == null) 0 else 1

    override fun onBindViewHolder(
        holder: FrameAdapter.Holder,
        position: Int,
    ) {
        val view = webView ?: createWebView().also { webView = it }
        if (view.parent !== holder.frame) {
            (view.parent as? ViewGroup)?.removeView(view)
            holder.frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, heightPx)))
        }
        view.contentDescription = deckPicker.resources.getQuantityString(R.plurals.kuma3_forest_trees, trees, trees)
        if (loaded != payload) load(view)
    }
}
