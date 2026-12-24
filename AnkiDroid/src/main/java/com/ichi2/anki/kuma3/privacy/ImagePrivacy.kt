// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki.kuma3.privacy

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.ichi2.anki.R
import com.ichi2.anki.common.utils.android.showThemedToast
import org.json.JSONObject
import java.io.ByteArrayOutputStream

object ImagePrivacy {
    private const val PREFS = "kuma3_image_privacy"
    private const val KEY = "mode"
    private const val COVER = "cover"

    enum class Mode(val label: Int) {
        OFF(R.string.full_screen_off),
        BLUR(R.string.kuma3_privacy_blur),
        HIDE(R.string.kuma3_privacy_hide),
    }

    fun mode(context: Context): Mode {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        return Mode.entries.firstOrNull { it.name == name } ?: Mode.OFF
    }

    fun isActive(context: Context): Boolean = mode(context) != Mode.OFF

    private fun cover(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(COVER, "") ?: ""

    fun modeScript(context: Context): String {
        val current = mode(context)
        val image = if (current == Mode.HIDE) cover(context) else ""
        return "window.kuma3PrivacySetMode && window.kuma3PrivacySetMode('${current.name.lowercase()}', ${JSONObject.quote(image)});"
    }

    fun saveCover(context: Context, uri: Uri): Boolean =
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            require(bounds.outWidth > 0 && bounds.outHeight > 0)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 768) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: error("Unable to decode cover")
            val output = ByteArrayOutputStream()
            try {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output))
            } finally {
                bitmap.recycle()
            }
            val data = "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(COVER, data).apply()
            true
        } catch (_: Exception) {
            showThemedToast(context, R.string.kuma3_privacy_cover_error, true)
            false
        }

    private fun dialog(context: Context, title: Int) =
        AlertDialog.Builder(context)
            .setIcon(R.drawable.ic_kuma3_image_privacy)
            .setTitle(title)
            .setNegativeButton(android.R.string.cancel, null)

    fun addMenuItem(context: Context, menu: Menu, onPickCover: () -> Unit, onChanged: () -> Unit) {
        val item = menu.add(
            Menu.NONE,
            R.id.action_kuma3_image_privacy,
            Menu.NONE,
            context.getString(R.string.kuma3_privacy_title),
        )
        item.setIcon(R.drawable.ic_kuma3_image_privacy)
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        fun refresh() {
            val current = mode(context)
            item.title = context.getString(R.string.kuma3_privacy_status, context.getString(current.label))
            item.icon?.mutate()?.alpha = if (current == Mode.OFF) 145 else 255
        }
        refresh()
        item.setOnMenuItemClickListener {
            val options = Mode.entries
            val picker = dialog(context, R.string.kuma3_privacy_title)
            val hint = TextView(picker.context).apply {
                val inset = (24 * resources.displayMetrics.density).toInt()
                setPaddingRelative(inset, inset / 3, inset, inset / 3)
                setText(R.string.kuma3_privacy_reveal)
            }
            picker
                .setView(hint)
                .setSingleChoiceItems(options.map { context.getString(it.label) }.toTypedArray(), options.indexOf(mode(context))) { dialog, index ->
                    val selected = options[index]
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, selected.name).apply()
                    onChanged()
                    refresh()
                    dialog.dismiss()
                }
                .setNeutralButton(R.string.kuma3_privacy_cover_options) { _, _ ->
                    dialog(context, R.string.kuma3_privacy_cover_options)
                        .setItems(arrayOf(context.getString(R.string.kuma3_privacy_choose_cover), context.getString(R.string.kuma3_privacy_black_cover))) { _, choice ->
                            if (choice == 0) {
                                dialog(context, R.string.kuma3_privacy_choose_cover)
                                    .setMessage(R.string.kuma3_privacy_warning)
                                    .setPositiveButton(R.string.kuma3_privacy_pick) { _, _ -> onPickCover() }
                                    .show()
                            } else {
                                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(COVER).apply()
                                onChanged()
                            }
                        }
                        .show()
                }
                .show()
            true
        }
    }

    fun decorate(html: String, context: Context): String {
        if (!html.contains("</head>", ignoreCase = true)) return html
        val index = html.indexOf("</head>", ignoreCase = true)
        return html.substring(0, index) + head(context) + html.substring(index)
    }

    private fun head(context: Context): String = """
        <style id="kuma3-image-privacy">
          html[data-kuma3-privacy="blur"] img,
          html[data-kuma3-privacy="hide"] img {
            transition: none !important;
          }
          html[data-kuma3-privacy="blur"] img:not([data-kuma3-revealed]) {
            filter: blur(28px) !important;
            cursor: pointer !important;
          }
          html[data-kuma3-privacy="hide"] img:not([data-kuma3-revealed]) {
            filter: brightness(0) !important;
            box-shadow: inset 0 0 0 9999px #000 !important;
            background-color: #222 !important;
            cursor: pointer !important;
          }
          html[data-kuma3-privacy="hide"][data-kuma3-cover] img:not([data-kuma3-revealed]) {
            content: var(--kuma3-cover) !important;
            object-fit: contain !important;
            filter: none !important;
            box-shadow: none !important;
            background-color: #000 !important;
          }
        </style>
        <script>
        (function() {
          'use strict';
          var root = document.documentElement;
          if (document.currentScript) document.currentScript.remove();
          if (window.kuma3PrivacySetMode) return;
          var selector = 'kiku-host-anki';
          var rules = document.getElementById('kuma3-image-privacy').textContent
            .replace(/html(\[data-kuma3-privacy[^ ]*) img/g, ':host-context(html$1) img');
          function installKikuStyle() {
            document.querySelectorAll(selector).forEach(function(host) {
              var shadow = host.shadowRoot;
              if (!shadow || shadow.getElementById('kuma3-image-privacy')) return;
              var style = document.createElement('style');
              style.id = 'kuma3-image-privacy';
              style.textContent = rules;
              shadow.appendChild(style);
            });
          }
          if (window.customElements) {
            customElements.whenDefined(selector).then(function() {
              installKikuStyle();
              new MutationObserver(installKikuStyle).observe(root, {childList: true, subtree: true});
            });
          }
          function resetImages(scope) {
            scope.querySelectorAll('[data-kuma3-revealed]').forEach(function(img) {
              img.removeAttribute('data-kuma3-revealed');
            });
          }
          window.kuma3PrivacySetMode = function(mode, cover) {
            root.setAttribute('data-kuma3-privacy', mode);
            if (cover) {
              root.style.setProperty('--kuma3-cover', 'url("' + cover + '")');
              root.setAttribute('data-kuma3-cover', '');
            } else {
              root.style.removeProperty('--kuma3-cover');
              root.removeAttribute('data-kuma3-cover');
            }
            resetImages(document);
            document.querySelectorAll(selector).forEach(function(host) {
              if (host.shadowRoot) resetImages(host.shadowRoot);
            });
          };
          ${modeScript(context)}
          document.addEventListener('click', function(event) {
            var target = event.composedPath ? event.composedPath()[0] : event.target;
            if (!(target instanceof Element)) return;
            var img = target.closest('img');
            if (!img || root.getAttribute('data-kuma3-privacy') === 'off'
                || img.hasAttribute('data-kuma3-revealed')) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            img.setAttribute('data-kuma3-revealed', '');
          }, true);
        })();
        </script>
        """.trimIndent()
}
