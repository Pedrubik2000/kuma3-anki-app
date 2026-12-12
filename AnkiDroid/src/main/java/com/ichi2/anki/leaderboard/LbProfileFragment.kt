// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.ichi2.anki.R
import com.ichi2.imagecropper.ImageCropper
import com.ichi2.imagecropper.ImageCropperLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class LbProfileFragment : LbScreen() {
    override val title = R.string.kuma3_lb_profile

    private var bio: String? = null
    private var loadError: String? = null

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { crop(it) } }

    private val cropper =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data
                    ?.let { IntentCompat.getParcelableExtra(it, ImageCropper.CROP_IMAGE_RESULT, ImageCropper.CropResultData::class.java) }
                    ?.uriPath
                    ?.let { upload(it) }
            }
        }

    private fun crop(uri: Uri) = cropper.launch(ImageCropperLauncher.ImageUri(uri).getIntent(requireContext()))

    private fun upload(path: String) {
        call(R.string.kuma3_lb_icon_uploaded) {
            LeaderboardApi.uploadIcon(iconPng(path))
            LeaderboardIcons.refresh()
        }
    }

    private fun iconPng(path: String): ByteArray {
        val source = checkNotNull(BitmapFactory.decodeFile(path)) { "unreadable image" }
        val side = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, ICON_SIZE, ICON_SIZE, true)
        val icon = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(icon).drawCircle(ICON_SIZE / 2f, ICON_SIZE / 2f, ICON_SIZE / 2f, paint)
        return ByteArrayOutputStream().also { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    override fun build(context: Context) {
        val text = bio
        if (text == null) {
            viewLifecycleOwner.lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { LeaderboardApi.getBio() } }
                bio = result.getOrDefault("")
                loadError =
                    result
                        .exceptionOrNull()
                        ?.message
                        .orEmpty()
                        .ifEmpty { null }
                if (isAdded) rebuild()
            }
            return
        }
        val field = field(context, R.string.kuma3_lb_bio, text = text)
        field.counterMaxLength = BIO_LIMIT
        field.isCounterEnabled = true
        field.editText?.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            filters = arrayOf(InputFilter.LengthFilter(BIO_LIMIT))
        }
        val preview = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        viewLifecycleOwner.lifecycleScope.launch {
            val (me, total) =
                withContext(Dispatchers.Default) {
                    val snap = Boards.snapshot() ?: return@withContext null to 0
                    val board = snap.board(Leaderboard.homeScope.takeUnless { it == "league" } ?: "global")
                    (board.rows.firstOrNull { it.me } ?: snap.person(Leaderboard.username)) to board.total
                }
            if (me == null || !isAdded) return@launch
            val table = peopleTable(context, listOf(me), total, Leaderboard.sort)
            preview.addView(sectionLabel(context, getString(R.string.kuma3_lb_preview)))
            preview.addView(lineView(context, table, table.lines.first(), null))
        }
        val avatar = avatarView(context, Leaderboard.username, false, 96).apply { setOnClickListener { picker.launch("image/*") } }
        content.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(20))
                addView(avatar)
                addView(
                    TextView(context).apply {
                        this.text = Leaderboard.username
                        textSize = 20f
                        setTypeface(typeface, Typeface.BOLD)
                    },
                )
                addView(
                    TextView(context).apply {
                        this.text = getString(R.string.kuma3_lb_pick_picture)
                        alpha = 0.7f
                        textSize = 13f
                    },
                )
                addView(field)
                loadError?.let { error ->
                    addView(
                        TextView(context).apply {
                            this.text = error
                            textSize = 13f
                        },
                    )
                    addView(
                        MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                            setText(R.string.kuma3_lb_retry)
                            setOnClickListener {
                                bio = null
                                rebuild()
                            }
                        },
                    )
                }
                addView(preview, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
                addView(
                    MaterialButton(context).apply {
                        setText(R.string.kuma3_lb_save)
                        isEnabled = loadError == null
                        setOnClickListener {
                            val typed = field.editText?.text.toString()
                            call(R.string.kuma3_lb_saved) {
                                LeaderboardApi.setBio(typed)
                                bio = typed
                            }
                        }
                    },
                    LinearLayout.LayoutParams(-1, context.dp(48)).apply { topMargin = context.dp(20) },
                )
            },
        )
    }

    private companion object {
        const val ICON_SIZE = 64
        const val BIO_LIMIT = 280
    }
}
