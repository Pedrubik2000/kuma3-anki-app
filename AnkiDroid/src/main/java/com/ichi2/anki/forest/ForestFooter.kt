// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import android.annotation.SuppressLint
import android.app.Dialog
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

class ForestFooter(
    private val deckPicker: DeckPicker,
) : FrameAdapter() {
    private var payload: String? = null
    private var trees = 0
    private var webView: WebView? = null

    private var marks = emptyList<Mark>()
    private var column: LinearLayout? = null
    private var markRow: View? = null

    private var loaded: String? = null
    private var heightPx = 0

    private var loadedSlot = 0L

    private fun slot() = TimeManager.time.intTimeMS() / 1_800_000

    init {
        with(deckPicker) { viewModel.flowOfDecksReloaded.launchCollectionInLifecycleScope { reload() } }
        deckPicker.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> webView?.onPause()
                    Lifecycle.Event.ON_RESUME -> {
                        webView?.onResume()
                        val moves = Kuma3Settings.forestSkyClock || Kuma3Settings.forestScenery == "daily"
                        if (moves && loaded != null && slot() != loadedSlot) webView?.let { load(it) }
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        recap?.dismiss()
                        webView?.destroy()
                    }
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
            val instant = ForestPayload.instantReviews()
            val json =
                Kuma3Cache.get("forest:$config:${ForestPayload.settled()}", also = instant?.let { it.due?.size?.toLong() ?: -1L }) {
                    ForestPayload.build(config, instant = instant)
                }
            show(json.takeIf { it.length > 2 })
        } ?: show(null)
    }

    private fun show(json: String?) {
        if (json == payload) return
        val hadRow = payload != null
        payload = json
        trees = json?.let { JSONObject(it).optJSONObject("stats")?.optInt("trees") } ?: 0
        marks = json?.let { MarkedDays.fromPayload(it) }.orEmpty()
        bindRow()
        if (json == null) heightPx = 0
        if (hadRow == (json != null)) {
            webView?.let { load(it) }
        } else {
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }
    }

    private fun bindRow() {
        val column = column ?: return
        markRow?.let { column.removeView(it) }
        markRow = MarkedDays.row(deckPicker, marks, ::edit)?.also { column.addView(it) }
    }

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

    private fun change(edit: (String?) -> String) =
        deckPicker.launchCatchingTask {
            val json = edit(MarkedDays.read())
            MarkedDays.write(json)
            marks = MarkedDays.fromJson(json)
            bindRow()
            reload()
        }

    private var recap: Dialog? = null

    private fun openRecap() {
        val json = payload ?: return
        if (recap?.isShowing == true || deckPicker.isFinishing || deckPicker.isDestroyed) return
        recap =
            ForestRecap.open(deckPicker, page("recap.html", json)) { year, how, early ->
                deckPicker.launchCatchingTask { ForestPayload.answerRecap(year, how, early) }
            }
    }

    private fun load(view: WebView) {
        val json = payload ?: return
        view.loadDataWithBaseURL("file:///android_asset/memory_forest/", page("page.html", json), "text/html", "utf-8", null)
        loaded = json
        loadedSlot = slot()
    }

    private fun page(
        asset: String,
        json: String,
    ): String {
        val night = Themes.currentTheme !is DayTheme
        val still = Settings.Global.getFloat(deckPicker.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val data = json.replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026")
        val title = JSONObject(json).optString("kumaRecapTitle")
        return deckPicker.assets
            .open("memory_forest/$asset")
            .bufferedReader()
            .use { it.readText() }
            .replace("__THEME__", if (night) "night_mode" else "")
            .replace("__ANIMATE__", (!still).toString())
            .replace("__LINK__", MarkedDays.linkColor())
            .replace("__MARK__", JSONObject.quote(deckPicker.getString(R.string.kuma3_marks_add)).replace("<", "\\u003c"))
            .replace("__RECAP__", if (title.isEmpty()) "null" else JSONObject.quote(title).replace("<", "\\u003c"))
            .replace("__DATA__", data)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView =
        WebView(deckPicker).apply {
            setBackgroundColor(0)
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isNestedScrollingEnabled = true
            with(settings) {
                javaScriptEnabled = true
                blockNetworkLoads = true
                allowFileAccess = false
                allowContentAccess = false
            }
            webViewClient =
                object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ) = true
                }
            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun height(cssPx: Int) {
                        this@apply.post { setHeight(this@apply, cssPx) }
                    }

                    @JavascriptInterface
                    fun mark() {
                        this@apply.post { edit(null) }
                    }

                    @JavascriptInterface
                    fun recap() {
                        this@apply.post { openRecap() }
                    }
                },
                "KumaForest",
            )
        }

    private fun setHeight(
        view: WebView,
        cssPx: Int,
    ) {
        val px = maxOf(1, (cssPx * view.resources.displayMetrics.density).toInt())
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
