// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal object Achievements {
    fun isMilestone(streak: Int): Boolean {
        val digits = streak.toString()
        return streak != 0 &&
            (
                streak % 100 == 0 || streak % 365 == 0 || streak in
                    listOf(
                        7,
                        31,
                        60,
                    ) || (digits.length >= 3 && digits.all { it == digits[0] })
            )
    }

    private fun tree(streak: Int) =
        when {
            streak >= 365 -> "🌲"
            streak >= 100 -> "🌳"
            streak >= 60 -> "🪴"
            streak >= 31 -> "🌿"
            else -> "🌱"
        }

    private fun lines(
        activity: FragmentActivity,
        streak: Int,
    ) = listOfNotNull(
        activity.getString(R.string.kuma3_lb_streak_title, streak),
        if (streak % 365 == 0) activity.resources.getQuantityString(R.plurals.kuma3_lb_streak_years, streak / 365, streak / 365) else null,
        activity.getString(R.string.kuma3_lb_streak_keep, Leaderboard.username),
    )

    fun check(activity: FragmentActivity) {
        val streak = Leaderboard.streak
        if (activity.isFinishing || !isMilestone(streak) || streak == Leaderboard.milestone) return
        Leaderboard.milestone = streak
        val view =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(activity.dp(24), activity.dp(24), activity.dp(24), activity.dp(8))
                addView(
                    TextView(activity).apply {
                        text = tree(streak)
                        textSize = 72f
                        gravity = Gravity.CENTER
                    },
                )
                lines(activity, streak).forEachIndexed { index, line ->
                    addView(
                        TextView(activity).apply {
                            text = line
                            gravity = Gravity.CENTER
                            textSize = if (index == 0) 22f else 15f
                            if (index == 0) setTypeface(typeface, Typeface.BOLD)
                        },
                    )
                }
            }
        AlertDialog
            .Builder(activity)
            .setView(view)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.kuma3_lb_share_picture) { _, _ -> share(activity, streak) }
            .show()
    }

    private fun share(
        activity: FragmentActivity,
        streak: Int,
    ) {
        activity.lifecycleScope.launch {
            val uri = withContext(Dispatchers.Default) { render(activity, streak) }
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(Intent.createChooser(send, activity.getString(R.string.kuma3_lb_share_picture)))
        }
    }

    private fun render(
        activity: FragmentActivity,
        streak: Int,
    ): Uri {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        fun draw(
            text: String,
            size: Float,
            y: Float,
            bold: Boolean = false,
        ) = canvas.drawText(
            text,
            SIZE / 2f,
            y,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                textAlign = Paint.Align.CENTER
                color = Color.BLACK
                if (bold) typeface = Typeface.DEFAULT_BOLD
            },
        )
        draw(tree(streak), 360f, 460f)
        lines(activity, streak).forEachIndexed { index, line ->
            draw(
                line,
                if (index ==
                    0
                ) {
                    88f
                } else {
                    48f
                },
                650f + index * 90f,
                bold = index == 0,
            )
        }
        draw("kuma3 · Anki Leaderboard", 40f, 1020f)
        val file = File(activity.cacheDir, "lb_streak.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(activity, "${activity.packageName}.apkgfileprovider", file)
    }

    private const val SIZE = 1080
}
