// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.kuma3.FrameAdapter
import com.ichi2.anki.kuma3.Kuma3Settings
import com.ichi2.anki.kuma3.quietly
import com.ichi2.anki.utils.ext.launchCollectionInLifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class LeaderboardFooter(
    private val deckPicker: DeckPicker,
) : FrameAdapter() {
    private var board: Leaderboard.Board? = null
    private var league: LeagueBoard? = null
    private var leagueName = "Delta"
    private var people = emptyMap<String, Leaderboard.Row>()
    private var reading: Job? = null
    private var list: RecyclerView? = null
    private var listWidth = 0

    private val onListLayout =
        View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (view.width != listWidth) {
                listWidth = view.width
                @Suppress("NotifyDataSetChanged")
                view.post { notifyDataSetChanged() }
            }
        }

    private val onPrefsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> read(redraw = true, waitMs = 150) }

    init {
        Leaderboard.prefs.registerOnSharedPreferenceChangeListener(onPrefsChanged)
        with(deckPicker) { viewModel.flowOfDecksReloaded.launchCollectionInLifecycleScope { read(redraw = false) } }
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        list = recyclerView
        listWidth = recyclerView.width
        recyclerView.addOnLayoutChangeListener(onListLayout)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        recyclerView.removeOnLayoutChangeListener(onListLayout)
        list = null
    }

    private var pendingRedraw = false

    private fun read(
        redraw: Boolean,
        waitMs: Long = 0,
    ) {
        pendingRedraw = pendingRedraw || redraw
        reading?.cancel()
        reading =
            deckPicker.lifecycleScope.launch {
                delay(waitMs)
                val forced = pendingRedraw
                pendingRedraw = false
                readBoard(forced)
            }
    }

    private suspend fun readBoard(redraw: Boolean = false) {
        val previous = board
        val previousLeague = league
        var freshLeague: LeagueBoard? = null
        var freshName = leagueName
        var freshPeople = emptyMap<String, Leaderboard.Row>()
        val fresh =
            quietly("leaderboard") {
                withContext(Dispatchers.Default) {
                    val snap = if (Leaderboard.isSignedIn && Kuma3Settings.leaderboard) Boards.snapshot() else null
                    if (snap != null && Leaderboard.homeScope == "league") {
                        freshName = snap.myLeague
                        freshLeague = snap.league(snap.myLeague)
                        freshPeople = snap.everyone()
                        Leaderboard.Board(emptyList(), snap.updatedMillis, 0)
                    } else {
                        snap?.board(Leaderboard.homeScope, Leaderboard.sort)
                    }
                }
            }
        if (!redraw && withContext(Dispatchers.Default) { fresh == previous && freshLeague == previousLeague }) return
        board = fresh
        league = freshLeague
        leagueName = freshName
        people = freshPeople
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    override fun getItemCount() = if (board == null) 0 else 1

    override fun onBindViewHolder(
        holder: FrameAdapter.Holder,
        position: Int,
    ) {
        val board = board ?: return
        val context = holder.frame.context
        val margin = context.dp(12)
        val accent = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorAccent, 0xFF0288D1.toInt())
        val stamp = board.updatedMillis.takeIf { it > 0 }?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
        val title =
            TextView(context).apply {
                text =
                    "${if (league != null) {
                        context.getString(
                            R.string.kuma3_lb_league_of,
                            leagueName,
                        )
                    } else {
                        scopeLabel(context, Leaderboard.homeScope)
                    }} ▾"
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setOnClickListener { deckPicker.chooseHomeScope() }
            }
        val synced =
            TextView(context).apply {
                textSize = 12f
                alpha = 0.7f
                text = stamp?.let { context.getString(R.string.kuma3_lb_synced, it) }
            }
        val sync =
            ImageView(context).apply {
                setImageResource(R.drawable.ic_sync)
                setColorFilter(MaterialColors.getColor(context, androidx.appcompat.R.attr.colorControlNormal, Color.GRAY))
                setOnClickListener { deckPicker.refreshLeaderboard() }
            }
        val open =
            TextView(context).apply {
                text = "${context.getString(R.string.kuma3_lb_open).uppercase()} ›"
                textSize = 14f
                setTextColor(accent)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, margin, 0, margin / 2)
                setOnClickListener { showLeaderboard(deckPicker) }
            }
        val table =
            league?.let { lb ->
                leagueTable(context, leagueName, LeagueBoard(Leaderboard.homeWindow(lb.rows) { it.me }, lb.total), people)
            }
                ?: peopleTable(context, Leaderboard.homeRows(board), board.total, Leaderboard.sort)
        holder.frame.removeAllViews()
        holder.frame.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(margin, margin * 2, margin, margin)
                addView(
                    LinearLayout(context).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(synced)
                        addView(sync, LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply { marginStart = context.dp(8) })
                    },
                )
                addView(tableView(context, table) { showLeaderboard(deckPicker) })
                addView(
                    open,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        gravity =
                            Gravity.END
                    },
                )
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }
}
