// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.forest

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Color
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.forest.data.Marks
import com.ichi2.anki.xp.XpChrome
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
 * The marked days under the Memory Forest heatmap: a row of small buttons and the one dialog that marks, moves or
 * removes a day. Standard Material widgets: under Anki XP, [XpChrome] dresses the buttons and the theme the dialog.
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

    /** A push button at least 48dp tall; XpChrome gives it the XP look when its text is not empty. */
    private fun button(
        context: Context,
        label: String,
        icon: Int?,
        click: () -> Unit,
    ) = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        minHeight = px(context, 48f)
        minimumHeight = px(context, 48f)
        insetTop = 0
        insetBottom = 0
        if (icon != null) {
            setIconResource(icon)
            iconSize = px(context, 18f)
        }
        setOnClickListener { click() }
    }

    /** The row: "Marked days", a button per mark and "+ Mark a day"; scrolls sideways when it does not fit (ponytail: no wrapping). */
    fun row(
        context: Context,
        marks: List<Mark>,
        open: (Mark?) -> Unit,
    ): View {
        val pad = px(context, 10f)
        val add = button(context, context.getString(R.string.kuma3_marks_add), null) { open(null) }
        val bar =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(pad, pad / 2, pad, pad / 2)
            }
        if (marks.isEmpty()) {
            bar.addView(small(context, 12f).apply { setText(R.string.kuma3_marks_empty) }, LinearLayout.LayoutParams(0, -2, 1f))
            bar.addView(add)
            return bar
        }
        bar.addView(
            small(context, 13f).apply { setText(R.string.kuma3_marks_label) },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = pad },
        )
        val today = LocalDate.now()
        for (m in order(marks, today)) {
            val pattern = if (m.day.year == today.year) "d MMM" else "d MMM yyyy"
            val label = DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(m.day)
            val b = button(context, label, DRAWABLES[Marks.ICONS.indexOf(m.icon)]) { open(m) }
            b.contentDescription = m.line()
            bar.addView(b, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(context, 5f) })
        }
        bar.addView(add)
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(bar)
        }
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
    ) {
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
        box.addView(TextInputLayout(activity).apply { addView(date) })

        val names = activity.resources.getStringArray(R.array.kuma3_marks_icon_names)
        val group =
            MaterialButtonToggleGroup(activity).apply {
                isSingleSelection = true
                isSelectionRequired = true
            }
        val ids = Marks.ICONS.indices.map { View.generateViewId() }
        for (i in Marks.ICONS.indices) {
            val b =
                MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    id = ids[i]
                    setIconResource(DRAWABLES[i])
                    iconPadding = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    insetTop = 0
                    insetBottom = 0
                    contentDescription = names[i]
                    if (XpChrome.isOn()) cornerRadius = px(activity, 3f) // XP: square-ish, not the pill ends
                }
            group.addView(b, LinearLayout.LayoutParams(0, px(activity, 48f), 1f))
        }
        group.check(ids[Marks.ICONS.indexOf(old?.icon ?: Marks.ICONS[0])])
        box.addView(group, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 })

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
                    val icon = Marks.ICONS[ids.indexOf(group.checkedButtonId).coerceAtLeast(0)]
                    save(current, Mark(day, icon, name.text.toString()))
                }.setNegativeButton(R.string.dialog_cancel, null)
                .setNeutralButton(R.string.kuma3_marks_remove) { _, _ -> current?.let(remove) }
                .show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).visibility = if (current == null) View.GONE else View.VISIBLE
        chosen = {
            val other = marks.firstOrNull { it.day == day && it.day != current?.day }
            if (other != null) {
                current = other
                group.check(ids[Marks.ICONS.indexOf(other.icon)])
                showName(other.name)
                dialog.setTitle(other.line())
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).visibility = View.VISIBLE
            } else if (current !== old && marks.none { it.day == day }) {
                // a free day again: the mark that was only being looked at stays where it is; back to the one this
                // dialog was opened for (none for "+ Mark a day")
                current = old
                group.check(ids[Marks.ICONS.indexOf(old?.icon ?: Marks.ICONS[0])])
                showName(old?.name.orEmpty())
                dialog.setTitle(old?.line() ?: activity.getString(R.string.kuma3_marks_dialog_title))
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).visibility = if (old == null) View.GONE else View.VISIBLE
            }
        }
        chosen() // "+ Mark a day" opens on today, which may be marked already
    }
}
