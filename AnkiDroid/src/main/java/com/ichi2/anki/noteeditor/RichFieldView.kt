// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noteeditor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.AbstractFlashcardViewer
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.FieldEditText
import com.ichi2.anki.NoteEditorFragment
import com.ichi2.anki.R
import com.ichi2.anki.common.preferences.sharedPrefs
import com.ichi2.anki.servicelayer.NoteService.convertToHtmlNewline
import com.ichi2.utils.AndroidUiUtils
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import timber.log.Timber
import java.util.UUID

@SuppressLint("SetJavaScriptEnabled")
class RichFieldView(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {
    private lateinit var edit: FieldEditText
    private var ready = false
    private var started = false
    private var fromJs = false
    private var focusOnLoad = false
    var onBlur: (() -> Unit)? = null
    var onRawPaste: (() -> Unit)? = null

    init {
        setBackgroundColor(Color.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = true
        addJavascriptInterface(Bridge(), "Rich")
        webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ) = true

                override fun onPageFinished(
                    view: WebView?,
                    url: String?,
                ) {
                    ready = true
                    push()
                    if (focusOnLoad) evaluateJavascript("e.focus()", null)
                }
            }
    }

    fun attach(edit: FieldEditText) {
        this.edit = edit
        edit.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable?) {
                    if (!fromJs) push()
                }
            },
        )
    }

    fun format(formatter: Toolbar.TextFormatter) {
        evaluateJavascript("selHtml()") { r ->
            val selected = JSONTokener(r).nextValue() as? String ?: ""
            val formatted = formatter.format(selected)
            val back =
                if (selected.isEmpty()) {
                    formatted.result
                        .drop(formatted.selectionEnd)
                        .replace(Regex("<[^>]*>"), "")
                        .length
                } else {
                    0
                }
            evaluateJavascript("ins(${JSONObject.quote(formatted.result)},$back)", null)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (started) return
        val owner = findViewTreeLifecycleOwner() ?: return
        started = true
        owner.lifecycleScope.launch {
            val mediaDir = CollectionManager.withCol { runCatching { media.dir }.onFailure { Timber.w(it) }.getOrNull() }
            val page =
                context.assets
                    .open("kuma3/field_editor.html")
                    .bufferedReader()
                    .use { it.readText() }
                    .replace("__NONCE__", UUID.randomUUID().toString())
            loadDataWithBaseURL(mediaDir?.let { AbstractFlashcardViewer.getMediaBaseUrl(it) }, page, "text/html", "utf-8", null)
        }
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs)
        if (context.sharedPrefs().getBoolean("disableExtendedTextUi", false)) {
            outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        outAttrs.hintLocales = edit.imeHintLocales
        if (edit.isCapitalized) {
            outAttrs.inputType = outAttrs.inputType or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        return connection
    }

    fun focusText(keyboard: Boolean = false) {
        if (keyboard) AndroidUiUtils.setFocusAndOpenKeyboard(this) else requestFocus()
        if (ready) evaluateJavascript("e.focus()", null) else focusOnLoad = true
    }

    private fun push() {
        if (!ready) return
        val html = convertToHtmlNewline(edit.text?.toString() ?: "", NoteEditorFragment.shouldReplaceNewlines())
        val c = edit.currentTextColor
        val color = "rgba(${Color.red(c)},${Color.green(c)},${Color.blue(c)},1)"
        val size = edit.textSize / resources.displayMetrics.density
        evaluateJavascript("setup('$color',$size);setHtml(${JSONObject.quote(html)})", null)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun html(html: String) {
            post {
                fromJs = true
                edit.setText(FieldEditText.convertBrToNewline(html, NoteEditorFragment.shouldReplaceNewlines()))
                fromJs = false
            }
        }

        @JavascriptInterface
        fun blur() {
            post { onBlur?.invoke() }
        }

        @JavascriptInterface
        fun paste() {
            post { onRawPaste?.invoke() }
        }

        @JavascriptInterface
        fun height(css: Float) {
            post {
                layoutParams = layoutParams.apply { height = (css * resources.displayMetrics.density).toInt() }
            }
        }
    }
}

val FieldEditText.richView: RichFieldView?
    get() = (parent as? View)?.findViewById(R.id.rich_view)

fun FieldEditText.focusField(keyboard: Boolean = false) {
    val rich = richView
    if (visibility == View.VISIBLE || rich == null) {
        if (keyboard) focusWithKeyboard() else requestFocus()
    } else {
        rich.focusText(keyboard)
    }
}
