// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.kuma3.FrameAdapter
import com.ichi2.anki.kuma3.Kuma3Settings
import com.ichi2.anki.kuma3.quietly
import com.ichi2.anki.utils.ext.launchCollectionInLifecycleScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.lang.ref.WeakReference

class LeaderboardFooter(
    private val deckPicker: DeckPicker,
) : FrameAdapter() {
    companion object {
        private var current = WeakReference<LeaderboardFooter>(null)

        fun refresh() {
            current.get()?.reload()
        }
    }

    private var board: Leaderboard.Board? = null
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

    init {
        current = WeakReference(this)
        with(deckPicker) { viewModel.flowOfDecksReloaded.launchCollectionInLifecycleScope { readBoard() } }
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

    private fun reload() {
        deckPicker.lifecycleScope.launch { readBoard(redraw = true) }
    }

    private suspend fun readBoard(redraw: Boolean = false) {
        val fresh =
            quietly("leaderboard") {
                if (Leaderboard.isSignedIn && Kuma3Settings.leaderboard) Leaderboard.board() else null
            }
        if (fresh == board && !redraw) return
        board = fresh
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
        val density = context.resources.displayMetrics.density
        val margin = (12 * density).toInt()
        holder.frame.removeAllViews()
        val table =
            try {
                boardTable(context, Leaderboard.homeRows(board), board.rows.size, maxWidth = (list?.width ?: 0) - margin * 2)
            } catch (e: Exception) {
                Timber.w(e, "leaderboard not shown")
                return
            }
        holder.frame.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(margin, margin * 2, margin, margin)
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(
                            TextView(context).apply {
                                text = boardTitle(context, board)
                                textSize = 13f
                                alpha = 0.7f
                                setPadding((8 * density).toInt(), 0, 0, 0)
                            },
                        )
                        addView(table)
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
                setOnClickListener { showLeaderboard(deckPicker) }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }
}
