// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import timber.log.Timber
import kotlin.concurrent.thread

object ForestRecap {
    private const val PNG = "data:image/png;base64,"

    @SuppressLint("SetJavaScriptEnabled")
    fun open(
        activity: Activity,
        html: String,
        answered: (year: Int, how: String, early: Boolean) -> Unit,
    ): Dialog {
        val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
        val web =
            WebView(activity).apply {
                setBackgroundColor(0)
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
            }
        web.addJavascriptInterface(
            object {
                @JavascriptInterface
                fun message(text: String) {
                    web.post { handle(activity, web, text, answered) }
                }

                @JavascriptInterface
                fun closed() {
                    web.post { dialog.dismiss() }
                }
            },
            "KumaRecap",
        )
        dialog.setContentView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.5f)
        }
        dialog.setOnDismissListener { web.destroy() }
        web.loadDataWithBaseURL("file:///android_asset/memory_forest/", html, "text/html", "utf-8", null)
        dialog.show()
        return dialog
    }

    private fun handle(
        activity: Activity,
        web: WebView,
        text: String,
        answered: (Int, String, Boolean) -> Unit,
    ) {
        val parts = text.split(":", limit = 5)
        if (parts.size < 4 || parts[1] != "recap") return
        val year = parts[3].toIntOrNull() ?: return
        val rest = parts.getOrNull(4)
        when (parts[2]) {
            "opened", "dismissed" -> answered(year, parts[2], rest == "early")
            "save" -> {
                if (rest == null || !rest.startsWith(PNG)) return
                thread {
                    val name = save(activity, year, rest.substring(PNG.length))
                    val detail = if (name == null) "null" else JSONObject.quote(name)
                    web.post {
                        web.evaluateJavascript(
                            "document.dispatchEvent(new CustomEvent('memory-forest-recap-saved', {detail: $detail}))",
                            null,
                        )
                    }
                }
            }
        }
    }

    private fun save(
        activity: Activity,
        year: Int,
        base64: String,
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val files = activity.contentResolver
        val values =
            ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "memory-forest-$year.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        val uri = files.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            files.openOutputStream(uri)!!.use { it.write(Base64.decode(base64, Base64.DEFAULT)) }
            files.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            files
                .query(
                    uri,
                    arrayOf(MediaStore.Images.Media.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) {
            Timber.w(e, "forest recap: could not save the picture")
            files.delete(uri, null, null)
            null
        }
    }
}
