// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.leaderboard.LbScreen
import com.ichi2.anki.leaderboard.dp
import com.ichi2.anki.leaderboard.field
import com.ichi2.anki.leaderboard.form
import com.ichi2.anki.leaderboard.rowView
import com.ichi2.anki.leaderboard.sectionLabel
import com.ichi2.anki.leaderboard.switchRow
import com.ichi2.anki.leaderboard.value
import com.ichi2.anki.libanki.Collection
import kotlinx.coroutines.launch

class FreqSortScreen : LbScreen() {
    override val title = R.string.kuma3_freq_title

    private class Deck(
        val id: Long,
        val name: String,
        val newCards: Int,
    ) {
        val depth get() = name.split("::").size - 1
    }

    private class Data(
        val decks: List<Deck>,
        val tags: List<String>,
        val fields: List<String>,
        val pickerSearch: String?,
        val matching: Int,
    )

    private fun load(col: Collection): Data {
        val decks =
            col.decks
                .allNamesAndIds(skipEmptyDefault = true, includeFiltered = false)
                .sortedBy { it.name.lowercase() }
                .map { Deck(it.id, it.name, col.findCards(FreqSort.quote("deck", it.name) + " is:new").size) }
        val fields =
            col.notetypes
                .all()
                .flatMap { it.fieldsNames }
                .plus(FreqSort.field)
                .distinctBy { it.lowercase() }
                .sortedWith(compareBy({ !it.contains("freq", ignoreCase = true) }, { it.lowercase() }))
        return Data(
            decks,
            col.tags.all().sortedBy { it.lowercase() },
            fields,
            FreqSort.pickerSearch(col),
            runCatching { FreqSort.search(col)?.let { col.findCards(it).size } ?: 0 }.getOrDefault(-1),
        )
    }

    override fun barAction(context: Context): View =
        MaterialSwitch(context).apply {
            isChecked = FreqSort.enabled
            contentDescription = getString(R.string.kuma3_freq_switch)
            val bar = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.BLUE)
            val checked = intArrayOf(android.R.attr.state_checked)
            val states = arrayOf(checked, intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(bar, Color.WHITE))
            trackTintList = ColorStateList(states, intArrayOf(Color.WHITE, ColorUtils.setAlphaComponent(Color.BLACK, 70)))
            trackDecorationTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
            setOnCheckedChangeListener { _, on -> FreqSort.enabled = on }
        }

    private var keepY = 0

    private fun refresh() {
        keepY = (content.parent as View).scrollY
        rebuild()
    }

    override fun build(context: Context) {
        viewLifecycleOwner.lifecycleScope.launch {
            val data = withCol { load(this) }
            if (isAdded) show(context, data)
        }
    }

    private fun show(
        context: Context,
        data: Data,
    ) {
        content.removeAllViews()
        content.addView(strip(context, data))
        if (FreqSort.customSearch.isBlank()) {
            content.addView(sectionLabel(context, getString(R.string.kuma3_freq_decks)))
            if (data.decks.isEmpty()) content.addView(rowView(context, getString(R.string.kuma3_freq_no_decks)))
            data.decks.forEach { content.addView(deckRow(context, it, data.decks)) }
            content.addView(sectionLabel(context, getString(R.string.kuma3_freq_tags)))
            content.addView(tagRow(context, R.string.kuma3_freq_only_tags, R.string.kuma3_freq_any_tag, data.tags, FreqSort.onlyTags) { FreqSort.onlyTags = it })
            content.addView(tagRow(context, R.string.kuma3_freq_skip_tags, R.string.kuma3_freq_no_tag, data.tags, FreqSort.skipTags) { FreqSort.skipTags = it })
        } else {
            content.addView(sectionLabel(context, getString(R.string.kuma3_freq_decks)))
            content.addView(rowView(context, getString(R.string.kuma3_freq_custom_active), FreqSort.customSearch))
            content.addView(
                rowView(context, getString(R.string.kuma3_freq_back_to_pickers), titleColor = accent(context)) {
                    FreqSort.customSearch = ""
                    refresh()
                },
            )
        }
        content.addView(sectionLabel(context, getString(R.string.kuma3_freq_when)))
        content.addView(switchRow(context, getString(R.string.kuma3_freq_on_arrive), getString(R.string.kuma3_freq_on_arrive_summary), FreqSort.onArrive) { FreqSort.onArrive = it })
        content.addView(switchRow(context, getString(R.string.kuma3_freq_on_open), null, FreqSort.onOpen) { FreqSort.onOpen = it })
        content.addView(sectionLabel(context, getString(R.string.kuma3_freq_advanced)))
        content.addView(rowView(context, getString(R.string.kuma3_freq_field), getString(R.string.kuma3_freq_field_summary, FreqSort.field)) { pickField(data.fields) })
        val searchText = FreqSort.customSearch.ifBlank { data.pickerSearch.orEmpty() }
        content.addView(rowView(context, getString(R.string.kuma3_freq_search), "$searchText is:new".trim()) { editSearch(searchText) })
        (content.parent as View).post { (content.parent as View).scrollTo(0, keepY) }
    }

    private fun accent(context: Context) = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorAccent, Color.BLUE)

    private fun strip(
        context: Context,
        data: Data,
    ): View {
        val note =
            if (data.matching < 0) {
                getString(R.string.kuma3_freq_search_error)
            } else             if (data.pickerSearch == null && FreqSort.customSearch.isBlank()) {
                getString(R.string.kuma3_freq_pick_a_deck)
            } else {
                resources.getQuantityString(R.plurals.kuma3_freq_match, data.matching, java.text.NumberFormat.getInstance().format(data.matching))
            }
        val button =
            MaterialButton(context, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.kuma3_freq_sort_now)
                setTextColor(accent(context))
                visibility = if (data.matching > 0) View.VISIBLE else View.INVISIBLE
                setOnClickListener { sortNow() }
            }
        return rowView(context, note, trailing = button).apply {
            setBackgroundColor(ColorUtils.setAlphaComponent(MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK), 15))
        }
    }

    private fun deckRow(
        context: Context,
        deck: Deck,
        all: List<Deck>,
    ): View {
        val picked = FreqSort.decks
        val parentPicked = all.any { it.id in picked && deck.name.startsWith(it.name + "::") }
        val box =
            CheckBox(context).apply {
                isChecked = parentPicked || deck.id in picked
                isEnabled = !parentPicked
                isClickable = false
            }
        val count =
            TextView(context).apply {
                text = java.text.NumberFormat.getInstance().format(deck.newCards)
                alpha = 0.7f
            }
        val row =
            LinearLayout(context).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = context.dp(48)
                setPadding(context.dp(8 + 24 * deck.depth), 0, context.dp(16), 0)
                addView(box)
                addView(
                    TextView(context).apply {
                        text = deck.name.substringAfterLast("::")
                        textSize = 16f
                        if (parentPicked) alpha = 0.6f
                    },
                    LinearLayout.LayoutParams(0, -2, 1f),
                )
                addView(count)
            }
        if (!parentPicked) {
            row.setOnClickListener {
                FreqSort.decks = if (deck.id in picked) picked - deck.id else picked + deck.id
                refresh()
            }
        }
        return row
    }

    private fun tagRow(
        context: Context,
        title: Int,
        empty: Int,
        tags: List<String>,
        current: Set<String>,
        save: (Set<String>) -> Unit,
    ): View {
        val summary = if (current.isEmpty()) getString(empty) else current.sorted().joinToString(", ")
        return rowView(context, getString(title), summary) {
            val names = (tags + current).distinct()
            val checked = names.map { it in current }.toBooleanArray()
            AlertDialog
                .Builder(context)
                .setTitle(title)
                .setMultiChoiceItems(names.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    save(names.filterIndexed { i, _ -> checked[i] }.toSet())
                    refresh()
                }.setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun pickField(fields: List<String>) {
        val at = fields.indexOfFirst { it.equals(FreqSort.field, ignoreCase = true) }
        AlertDialog
            .Builder(requireContext())
            .setTitle(R.string.kuma3_freq_field)
            .setSingleChoiceItems(fields.toTypedArray(), at) { dialog, i ->
                FreqSort.field = fields[i]
                dialog.dismiss()
                refresh()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun editSearch(current: String) {
        val input = field(requireContext(), R.string.kuma3_freq_search_hint, text = current)
        AlertDialog
            .Builder(requireContext())
            .setTitle(R.string.kuma3_freq_search)
            .setView(form(requireContext(), input))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                FreqSort.customSearch = if (input.value == current) FreqSort.customSearch else input.value
                refresh()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun sortNow() {
        FreqSort.sortFromMenu(requireActivity()) { if (isAdded) refresh() }
    }
}
