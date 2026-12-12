// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.color.MaterialColors

internal class Line(
    val name: String,
    val values: List<String> = emptyList(),
    val key: String? = null,
    val rank: String = "",
    val avatar: Boolean = false,
    val online: Boolean = false,
    val shield: String? = null,
    val flag: String? = null,
    val me: Boolean = false,
    val first: Boolean = false,
    val dim: Boolean = false,
    val tint: Int? = null,
)

internal class Table(
    val nameHeader: String,
    val columns: List<Pair<String, Int>>,
    val lines: List<Line>,
    val flagColumn: Boolean = false,
    val shields: Boolean = false,
)

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

internal fun tableView(
    context: Context,
    table: Table,
    onClick: (String) -> Unit,
): View =
    LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = divider()
        addView(headerView(context, table))
        table.lines.forEach { addView(lineView(context, table, it, onClick)) }
    }

internal fun divider() =
    GradientDrawable().apply {
        setColor(0x1F808080)
        setSize(1, 1)
    }

internal fun headerView(
    context: Context,
    table: Table,
): View =
    LinearLayout(context).apply {
        setPadding(context.dp(8), context.dp(6), context.dp(8), context.dp(6))
        addView(cell(context, "#  ${table.nameHeader}", 0, 12f, Gravity.START).apply { alpha = 0.7f }, weighted())
        table.columns.forEach { (label, width) -> addView(cell(context, label, width, 12f, Gravity.END).apply { alpha = 0.7f }) }
        if (table.flagColumn) addView(View(context), LinearLayout.LayoutParams(context.dp(28), 1))
    }

internal fun lineView(
    context: Context,
    table: Table,
    line: Line,
    onClick: ((String) -> Unit)?,
): View =
    LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(38)
        setPadding(context.dp(8), 0, context.dp(8), 0)
        if (line.tint != null) {
            setBackgroundColor(line.tint)
            addView(cell(context, line.name, 0, 13f, Gravity.START).apply { setTypeface(typeface, Typeface.BOLD) }, weighted())
            return@apply
        }
        setBackgroundColor(rowColor(line))
        if (line.dim) alpha = 0.55f
        val ink = if (line.first) Color.BLACK else null
        if (table.shields) {
            addView(
                picture(context, line.shield)?.let { icon(context, it, 24, 22) }
                    ?: View(context).apply { layoutParams = LinearLayout.LayoutParams(context.dp(24), 1) },
            )
        }
        addView(cell(context, line.rank, 26, 14f, Gravity.END).apply { ink?.let { c -> setTextColor(c) } })
        if (line.avatar) addView(avatarView(context, line.name.substringBefore(" |"), line.online), margin(context, 8, 0))
        val flag = picture(context, line.flag?.let { "country/$it" })?.let { icon(context, it, 22, 15) }
        if (!line.avatar && !table.flagColumn && flag != null) addView(flag, margin(context, 8, 0, 22, 15))
        addView(
            cell(context, line.name, 0, 14f, Gravity.START).apply {
                ink?.let { c -> setTextColor(c) }
                if (line.me) setTypeface(typeface, Typeface.BOLD)
            },
            weighted().apply { marginStart = context.dp(8) },
        )
        if (line.avatar && !table.flagColumn && flag != null) addView(flag, margin(context, 6, 0, 22, 15))
        line.values.forEachIndexed { i, value ->
            addView(
                cell(context, value, table.columns[i].second, 14f, Gravity.END).apply {
                    ink?.let { c -> setTextColor(c) }
                    if (line.me) setTypeface(typeface, Typeface.BOLD)
                },
            )
        }
        if (table.flagColumn) {
            addView(flag ?: View(context), LinearLayout.LayoutParams(context.dp(28), context.dp(15)).apply { marginStart = context.dp(6) })
        }
        if (line.key != null && onClick != null) {
            isClickable = true
            val ripple = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            foreground = context.getDrawable(ripple.resourceId)
            setOnClickListener { onClick(line.key) }
        }
    }

private fun weighted() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

private fun margin(
    context: Context,
    start: Int,
    end: Int,
    width: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
    height: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
) = LinearLayout.LayoutParams(if (width > 0) context.dp(width) else width, if (height > 0) context.dp(height) else height).apply {
    marginStart = context.dp(start)
    marginEnd = context.dp(end)
}

private fun cell(
    context: Context,
    value: String,
    width: Int,
    size: Float,
    gravity: Int,
) = TextView(context).apply {
    text = value
    textSize = size
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    this.gravity = gravity or Gravity.CENTER_VERTICAL
    if (width > 0) layoutParams = LinearLayout.LayoutParams(context.dp(width), ViewGroup.LayoutParams.WRAP_CONTENT)
}

private fun icon(
    context: Context,
    drawable: BitmapDrawable,
    width: Int,
    height: Int,
) = ImageView(context).apply {
    setImageDrawable(drawable)
    scaleType = ImageView.ScaleType.FIT_CENTER
    layoutParams = LinearLayout.LayoutParams(context.dp(width), context.dp(height))
}

private val AVATARS =
    longArrayOf(0xFF5C6BC0, 0xFFEC407A, 0xFF43A047, 0xFF26A69A, 0xFFEF6C00, 0xFF7E57C2, 0xFF8D6E63, 0xFF1E88E5).map {
        it.toInt()
    }

internal fun avatarColor(name: String) = AVATARS[Math.floorMod(name.hashCode(), AVATARS.size)]

internal fun avatarView(
    context: Context,
    name: String,
    online: Boolean,
    size: Int = 28,
): View =
    FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(context.dp(size), context.dp(size))
        val letter =
            TextView(context).apply {
                text = name.firstOrNull()?.uppercase() ?: "?"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                textSize = size * 0.42f
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(avatarColor(name))
                    }
            }
        addView(letter, FrameLayout.LayoutParams(context.dp(size), context.dp(size)))
        val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        addView(picture, FrameLayout.LayoutParams(context.dp(size), context.dp(size)))
        LeaderboardIcons.bind(picture, name) { letter.visibility = View.INVISIBLE }
        if (online) {
            val dot = context.dp(maxOf(9, size / 4))
            addView(
                View(context).apply {
                    background =
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(0xFF43A047.toInt())
                            setStroke(
                                context.dp(2),
                                MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE),
                            )
                        }
                },
                FrameLayout.LayoutParams(dot, dot, Gravity.END or Gravity.BOTTOM),
            )
        }
    }

private fun rowColor(line: Line) =
    when {
        line.first -> GOLD
        line.me -> MINE
        else -> Color.TRANSPARENT
    }

private const val GOLD = 0xFFFFD700.toInt()
private const val MINE = 0x33808080

internal val SHIELD_NUMBER = mapOf(10 to 12, 20 to 11, 30 to 10, 40 to 9, 50 to 8, 60 to 7, 70 to 6, 80 to 5, 90 to 2, 100 to 1)

private val pictures = HashMap<String, Bitmap?>()

internal fun picture(
    context: Context,
    path: String?,
): BitmapDrawable? {
    if (path == null) return null
    val bitmap =
        pictures.getOrPut(path) {
            runCatching { context.assets.open("leaderboard/$path").use { BitmapFactory.decodeStream(it) } }.getOrNull()
        } ?: return null
    return BitmapDrawable(context.resources, bitmap)
}

internal fun grade(
    position: Int,
    total: Int,
): Pair<Int, String> {
    val letters =
        mapOf(
            10 to "A+",
            20 to "A",
            30 to "B+",
            40 to "B",
            50 to "C+",
            60 to "C",
            70 to "D+",
            80 to "D",
            90 to "E",
            100 to "F",
        )
    val number = position.coerceIn(1, maxOf(1, total))
    val fifth = total * 20 / 100
    val band =
        when {
            total <= 10 -> number * 10
            number <= fifth -> if (number > fifth / 2) 20 else 10
            number <= total - fifth -> {
                val step = (total - fifth * 2) / 6
                when {
                    number <= fifth + step -> 30
                    number <= fifth + step * 2 -> 40
                    number <= fifth + step * 3 -> 50
                    number <= fifth + step * 4 -> 60
                    number <= fifth + step * 5 -> 70
                    else -> 80
                }
            }
            number <= total - fifth / 2 -> 90
            else -> 100
        }
    return band to letters.getValue(band)
}
