// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.forest.data.Marks
import com.ichi2.anki.settings.enums.DayTheme
import com.ichi2.anki.xp.XpChrome
import com.ichi2.themes.Themes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A marked day as the forest row and the dialog show it. */
class Mark(
    val day: LocalDate,
    val icon: String,
    val name: String,
) {
    /** "Sat 12 Dec 2026 · JLPT N2", or the date alone. */
    fun line(): String = MarkedDays.full(day) + if (name.isEmpty()) "" else " · $name"
}

/**
 * The marked days under the Memory Forest heatmap: a chip per mark and the one dialog that marks, moves or removes a
 * day. Under Anki XP, [XpChrome] dresses the chips and the theme the dialog; the icon tiles are painted here.
 */
object MarkedDays {
    /** The vector for each of [Marks.ICONS], in that order. */
    private val DRAWABLES =
        listOf(
            R.drawable.kuma3_mark_pin,
            R.drawable.kuma3_mark_exam,
            R.drawable.kuma3_mark_trip,
            R.drawable.kuma3_mark_birthday,
            R.drawable.kuma3_mark_star,
            R.drawable.kuma3_mark_heart,
            R.drawable.kuma3_mark_done,
            R.drawable.kuma3_mark_sick,
        )

    // mockup A4 "Theme accent, toned" (Plain and Light themes)
    private val INK = Color.rgb(0x1b, 0x1b, 0x1b)
    private val QUIET = Color.rgb(0x45, 0x5a, 0x64) // Cancel, Remove mark
    private val TILE_EDGE = Color.rgb(0xcf, 0xd8, 0xdc)
    private val SEL = Color.rgb(0xe1, 0xf5, 0xfe)
    private val SEL_EDGE = Color.rgb(0x02, 0x88, 0xd1)
    private val SEL_INK = Color.rgb(0x01, 0x57, 0x9b) // the chosen tile's icon and name, Save
    private val CHIP_EDGE = Color.rgb(0x90, 0xa4, 0xae)

    // Anki XP: the selection colour of its lists
    private val XP_SEL = Color.rgb(0x31, 0x6a, 0xc5)
    private val XP_SEL_EDGE = Color.rgb(0x0f, 0x2c, 0x6b)

    /** "Sat 12 Dec 2026", in the device's language. */
    fun full(day: LocalDate): String = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault()).format(day)

    /** The marks a config value holds, as [Marks.parse] reads them. */
    fun fromJson(json: String?): List<Mark> =
        Marks.parse(json).map { Mark(LocalDate.parse(it["day"] as String), it["icon"] as String, it["name"] as String) }

    /** The marks of a forest payload (calendar.marks). */
    fun fromPayload(payload: String): List<Mark> =
        fromJson(JSONObject(payload).optJSONObject("calendar")?.optJSONArray("marks")?.toString())

    /** The marks as the config value holds them now, null when there are none; read fresh, a sync may have changed them. */
    suspend fun read(): String? = withCol { config.get<JsonElement>(Marks.KEY)?.toString() }

    // Config.set -> the backend's set_config_json: the row's mtime and usn change, so the collection syncs it (undoable is off:
    // the Undo of "Mark removed" is ours, the Anki undo stack has no use for it).
    suspend fun write(json: String) = withCol { config.set<JsonElement>(Marks.KEY, Json.parseToJsonElement(json)) }

    /** From [today] on, soonest first, then the past ones, newest first. */
    private fun order(
        marks: List<Mark>,
        today: LocalDate,
    ): List<Mark> {
        val (ahead, past) = marks.partition { !it.day.isBefore(today) }
        return ahead.sortedBy { it.day } + past.sortedByDescending { it.day }
    }

    private fun px(
        context: Context,
        dp: Float,
    ) = XpChrome.px(context, dp)

    private fun small(
        context: Context,
        sp: Float,
    ) = TextView(context).apply {
        textSize = sp
        if (XpChrome.isOn()) {
            setTextColor(Color.BLACK)
            typeface = ResourcesCompat.getFont(context, R.font.xp_tahoma)
        }
    }

    /** Plain and Light: the picked colours (mockup A4): a white dialog, the theme's cyan, deepened, on the chosen tile and Save only. */
    private fun toned() = Themes.currentTheme == DayTheme.LIGHT || Themes.currentTheme == DayTheme.PLAIN

    /** The "+ Mark a day" link's colour in the forest page (CSS): 7.3:1 on white, the night one 9:1 on the dark page. */
    fun linkColor() =
        when {
            XpChrome.isOn() -> "#1D4FA8"
            Themes.currentTheme == DayTheme.EINK -> "#000000"
            Themes.currentTheme !is DayTheme -> "#9CC4E4"
            else -> "#245A85"
        }

    private fun themed(
        context: Context,
        attr: Int,
    ) = MaterialColors.getColor(context, attr, Color.GRAY)

    /** A mark as a chip: 40dp to look at, 48dp to tap (the insets); XpChrome gives it the XP look. */
    private fun chip(
        context: Context,
        label: String,
        icon: Int,
        click: () -> Unit,
    ) = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = px(context, 48f)
        minimumHeight = px(context, 48f)
        insetTop = px(context, 4f)
        insetBottom = px(context, 4f)
        setIconResource(icon)
        iconSize = px(context, 18f)
        if (toned()) {
            cornerRadius = px(context, 8f)
            strokeColor = ColorStateList.valueOf(CHIP_EDGE)
            setTextColor(INK)
            iconTint = ColorStateList.valueOf(INK)
        }
        setOnClickListener { click() }
    }

    /**
     * The marks under the heatmap, one chip each, wrapping; null when there are none ("+ Mark a day" is a link in the
     * forest page, on the heatmap's key line: ForestFooter).
     */
    fun row(
        context: Context,
        marks: List<Mark>,
        open: (Mark?) -> Unit,
    ): View? {
        if (marks.isEmpty()) return null
        val pad = px(context, 10f)
        val today = LocalDate.now()
        return ChipGroup(context).apply {
            setPadding(pad, 0, pad, pad / 2)
            chipSpacingHorizontal = px(context, 6f)
            chipSpacingVertical = 0
            for (m in order(marks, today)) {
                val pattern = if (m.day.year == today.year) "EEE d MMM" else "EEE d MMM yyyy"
                val date = DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(m.day)
                val b =
                    chip(context, date + if (m.name.isEmpty()) "" else " · ${m.name}", DRAWABLES[Marks.ICONS.indexOf(m.icon)]) { open(m) }
                b.contentDescription = m.line()
                addView(b)
            }
        }
    }

    /** An icon tile of the dialog: the icon over its name. [paint] colours it. */
    private fun tile(
        context: Context,
        icon: Int,
        name: String,
    ) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        contentDescription = name
        // pressed and focused feedback over whatever paint() puts behind
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        foreground = ContextCompat.getDrawable(context, ripple.resourceId)
        // one of eight, one chosen: TalkBack reads it as a radio button (isSelected holds the state)
        ViewCompat.setAccessibilityDelegate(
            this,
            object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = RadioButton::class.java.name
                    info.isCheckable = true
                    val on = AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
                    info.setChecked(if (host.isSelected) on else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE)
                    info.isSelected = false
                }
            },
        )
        addView(ImageView(context).apply { setImageResource(icon) }, LinearLayout.LayoutParams(px(context, 24f), px(context, 24f)))
        addView(
            small(context, 12f).apply {
                text = name
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(context, 4f) },
        )
    }

    /** The tile as chosen ([on]) or not: A4's colours on Plain and Light, XP's push button and selection, else the theme's own. */
    private fun paint(
        tile: LinearLayout,
        on: Boolean,
    ) {
        val context = tile.context
        val xp = XpChrome.isOn()
        val ink: Int
        if (xp && !on) {
            tile.background = ContextCompat.getDrawable(context, R.drawable.xp_button_ripple)
            ink = Color.BLACK
        } else {
            val fill: Int
            val edge: Int
            when {
                xp -> {
                    fill = XP_SEL
                    edge = XP_SEL_EDGE
                    ink = Color.WHITE
                }
                toned() -> {
                    fill = if (on) SEL else Color.WHITE
                    edge = if (on) SEL_EDGE else TILE_EDGE
                    ink = if (on) SEL_INK else INK
                }
                on -> {
                    fill = themed(context, com.google.android.material.R.attr.colorSecondaryContainer)
                    edge = themed(context, androidx.appcompat.R.attr.colorPrimary)
                    ink = themed(context, com.google.android.material.R.attr.colorOnSecondaryContainer)
                }
                else -> {
                    fill = Color.TRANSPARENT
                    edge = themed(context, com.google.android.material.R.attr.colorOutline)
                    ink = themed(context, com.google.android.material.R.attr.colorOnSurface)
                }
            }
            val shape =
                GradientDrawable().apply {
                    setColor(fill)
                    setStroke(px(context, 1f), edge)
                    cornerRadius = px(context, if (xp) 3f else 12f).toFloat()
                }
            // (XP: as large as the push buttons beside it, which sit 3dp inside their view)
            tile.background = if (xp) InsetDrawable(shape, px(context, 3f)) else shape
        }
        tile.isSelected = on
        (tile.getChildAt(0) as ImageView).setColorFilter(ink)
        (tile.getChildAt(1) as TextView).setTextColor(ink)
    }

    /**
     * The dialog: a new mark ([old] null) or [old]. [save] gets the mark being looked at and the mark as it now is (its day may
     * have moved); [remove] only for an old one. A day that [marks] already marks (other than the one looked at) turns the
     * dialog into that day's mark, so a save only ever replaces the mark on screen.
     */
    fun dialog(
        activity: Activity,
        marks: List<Mark>,
        old: Mark?,
        save: (Mark?, Mark) -> Unit,
        remove: (Mark) -> Unit,
    ): AlertDialog {
        var day = old?.day ?: LocalDate.now()
        var current = old // the mark on screen: null for a new one
        var chosen: () -> Unit = {} // set below, once the fields and the dialog exist
        val pad = px(activity, 20f)
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        box.setPadding(pad, pad / 2, pad, 0)

        val date =
            TextInputEditText(activity).apply {
                setText(full(day))
                contentDescription = activity.getString(R.string.kuma3_marks_dialog_title) + " " + full(day)
                isFocusable = false // a tap opens the date picker, nothing is typed here
                setOnClickListener {
                    DatePickerDialog(
                        activity,
                        { _, y, m, d ->
                            day = LocalDate.of(y, m + 1, d)
                            setText(full(day))
                            contentDescription = activity.getString(R.string.kuma3_marks_dialog_title) + " " + full(day)
                            chosen()
                        },
                        day.year,
                        day.monthValue - 1,
                        day.dayOfMonth,
                    ).show()
                }
            }
        box.addView(
            TextInputLayout(activity).apply {
                addView(date)
                endIconMode = TextInputLayout.END_ICON_CUSTOM
                setEndIconDrawable(R.drawable.calendar_single_day)
                setEndIconOnClickListener { date.performClick() }
                // the field itself is the button TalkBack reads
                findViewById<View>(com.google.android.material.R.id.text_input_end_icon)?.importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
        )

        // the icons: two rows of four tiles, one chosen
        val names = activity.resources.getStringArray(R.array.kuma3_marks_icon_names)
        val tiles = Marks.ICONS.indices.map { tile(activity, DRAWABLES[it], names[it]) }
        var picked = 0

        fun pick(i: Int) {
            picked = i
            tiles.forEachIndexed { j, t -> paint(t, j == i) }
        }
        val gap = px(activity, 6f)
        for ((n, line) in tiles.chunked(4).withIndex()) {
            val bar = LinearLayout(activity)
            for (t in line) {
                t.setOnClickListener { pick(tiles.indexOf(t)) }
                bar.addView(t, LinearLayout.LayoutParams(0, px(activity, 64f), 1f).apply { if (t !== line.first()) marginStart = gap })
            }
            box.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (n == 0) pad / 2 else gap })
        }
        pick(Marks.ICONS.indexOf(old?.icon ?: Marks.ICONS[0]))

        val name =
            TextInputEditText(activity).apply {
                inputType = InputType.TYPE_CLASS_TEXT
                isSingleLine = true
                filters = arrayOf(InputFilter.LengthFilter(Marks.NAME_MAX))
            }

        // a kept name goes in whole: the filter counts UTF-16 units, the add-on characters (40 emoji are 80 units), and a
        // name cut on show would be stored cut by a save that only changed the icon
        fun showName(text: String) {
            val limit = name.filters
            name.filters = arrayOf()
            name.setText(text)
            name.filters = limit
        }
        showName(old?.name.orEmpty())
        box.addView(
            TextInputLayout(activity)
                .apply {
                    hint = activity.getString(R.string.kuma3_marks_name_hint)
                    isCounterEnabled = true
                    counterMaxLength = Marks.NAME_MAX
                    addView(name)
                },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 },
        )
        box.addView(
            small(activity, 12f).apply { setText(R.string.kuma3_marks_sync) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 },
        )

        val dialog =
            MaterialAlertDialogBuilder(activity)
                .setTitle(old?.line() ?: activity.getString(R.string.kuma3_marks_dialog_title))
                .setView(box)
                .setPositiveButton(R.string.save) { _, _ ->
                    save(current, Mark(day, Marks.ICONS[picked], name.text.toString()))
                }.setNegativeButton(R.string.dialog_cancel, null)
                .setNeutralButton(R.string.kuma3_marks_remove) { _, _ -> current?.let(remove) }
                .show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).visibility = if (current == null) View.GONE else View.VISIBLE
        if (toned()) {
            // white: the window's background again, with the theme's own insets (a tint on the theme's drawable does nothing)
            dialog.window?.let { window ->
                val inset = Rect().also { window.decorView.background?.getPadding(it) }
                val sheet =
                    GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = px(activity, 28f).toFloat()
                    }
                window.setBackgroundDrawable(InsetDrawable(sheet, inset.left, inset.top, inset.right, inset.bottom))
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                setTextColor(SEL_INK)
                setTypeface(typeface, Typeface.BOLD)
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(QUIET)
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(QUIET)
        }
        chosen = {
            val other = marks.firstOrNull { it.day == day && it.day != current?.day }
            if (other != null) {
                current = other
                pick(Marks.ICONS.indexOf(other.icon))
                showName(other.name)
                dialog.setTitle(other.line())
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).visibility = View.VISIBLE
            } else if (current !== old && marks.none { it.day == day }) {
                // a free day again: the mark that was only being looked at stays where it is; back to the one this
                // dialog was opened for (none for "+ Mark a day")
                current = old
                pick(Marks.ICONS.indexOf(old?.icon ?: Marks.ICONS[0]))
                showName(old?.name.orEmpty())
                dialog.setTitle(old?.line() ?: activity.getString(R.string.kuma3_marks_dialog_title))
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).visibility = if (old == null) View.GONE else View.VISIBLE
            }
        }
        chosen() // "+ Mark a day" opens on today, which may be marked already
        return dialog
    }
}
