// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type.displayCutout
import androidx.core.view.WindowInsetsCompat.Type.systemBars
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import com.ichi2.anki.R
import com.ichi2.anki.kuma3.FrameAdapter
import com.ichi2.anki.snackbar.showSnackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import com.ichi2.anki.common.android.R as CommonR

class LeaderboardFragment : Fragment() {
    private var tab = 0
    private val state = ChipState()
    private var snapshot: Snapshot? = null
    private var refreshed = false
    private var drawing: Job? = null

    private lateinit var toolbar: MaterialToolbar
    private lateinit var chips: LinearLayout
    private lateinit var sortChip: Chip
    private lateinit var chatChip: Chip
    private var chatUrl: String? = null
    private lateinit var info: TextView
    private lateinit var note: TextView
    private lateinit var header: FrameLayout
    private val adapter = LinesAdapter { openUser(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scope = Leaderboard.homeScope
        tab = if (Leaderboard.groups.isNotEmpty()) 3 else 0
        state.group = scope.takeIf { it.startsWith("group:") }?.removePrefix("group:") ?: Leaderboard.groups.firstOrNull()
        state.countryChip = if (Leaderboard.country.isNotEmpty()) 1 else 0
        savedInstanceState?.let {
            tab = it.getInt("tab", tab)
            state.group = it.getString("group", state.group)
            state.countryChip = it.getInt("countryChip", state.countryChip)
            state.league = it.getString("league")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
        outState.putString("group", state.group)
        outState.putInt("countryChip", state.countryChip)
        outState.putString("league", state.league)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = inflater.context
        val barColor = MaterialColors.getColor(context, CommonR.attr.appBarColor, Color.BLUE)
        val onBar = MaterialColors.getColor(context, R.attr.actionBarTextColor, Color.WHITE)
        toolbar =
            MaterialToolbar(context).apply {
                setBackgroundColor(barColor)
                title = getString(R.string.kuma3_leaderboard)
                setTitleTextColor(onBar)
                setSubtitleTextColor(onBar)
                setNavigationIcon(R.drawable.ic_baseline_arrow_back_24)
                setNavigationIconTint(onBar)
                setNavigationOnClickListener { requireActivity().finish() }
                menu.add(Menu.NONE, 1, 0, R.string.kuma3_lb_refresh).apply {
                    setIcon(R.drawable.ic_sync)
                    icon?.mutate()?.setTint(onBar)
                    setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
                }
                menu.add(Menu.NONE, 2, 1, R.string.kuma3_lb_settings).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
                setOnMenuItemClickListener {
                    if (it.itemId == 1) refresh() else open(LeaderboardSettingsFragment::class)
                    true
                }
                post { overflowIcon?.setTint(onBar) }
            }
        val tabs =
            TabLayout(context).apply {
                setBackgroundColor(barColor)
                setTabTextColors(Color.argb(180, Color.red(onBar), Color.green(onBar), Color.blue(onBar)), onBar)
                setSelectedTabIndicatorColor(onBar)
                listOf(
                    R.string.kuma3_lb_global,
                    R.string.kuma3_lb_country,
                    R.string.kuma3_lb_friends,
                    R.string.kuma3_lb_groups,
                    R.string.kuma3_lb_league,
                ).forEach { addTab(newTab().setText(getString(it).uppercase())) }
                selectTab(getTabAt(tab))
                addOnTabSelectedListener(
                    object : TabLayout.OnTabSelectedListener {
                        override fun onTabSelected(selected: TabLayout.Tab) {
                            tab = selected.position
                            draw()
                        }

                        override fun onTabUnselected(tab: TabLayout.Tab) = Unit

                        override fun onTabReselected(tab: TabLayout.Tab) = Unit
                    },
                )
            }
        val appBar = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        appBar.addView(toolbar)
        appBar.addView(tabs)
        chips = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        sortChip = Chip(context).apply { setOnClickListener { pickSort(it) } }
        chatChip =
            Chip(context).apply {
                text = getString(R.string.kuma3_lb_chat)
                setOnClickListener { chatUrl?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } }
            }
        val chipRow =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
                addView(
                    HorizontalScrollView(context).apply {
                        isHorizontalScrollBarEnabled = false
                        addView(chips)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(sortChip)
                addView(chatChip)
            }
        info = noteView(12f)
        note = noteView(13f)
        header = FrameLayout(context)
        val list =
            RecyclerView(context).apply {
                layoutManager = LinearLayoutManager(context)
                adapter = this@LeaderboardFragment.adapter
                clipToPadding = false
                addItemDecoration(DividerItemDecoration(context, DividerItemDecoration.VERTICAL).apply { setDrawable(divider()) })
            }
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(appBar)
                addView(chipRow)
                addView(info)
                addView(header)
                addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(note)
            }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(systemBars() or displayCutout())
            appBar.setPadding(bars.left, bars.top, bars.right, 0)
            list.updatePadding(left = bars.left, right = bars.right)
            note.updatePadding(bottom = bars.bottom + context.dp(8))
            insets
        }
        return root
    }

    override fun onResume() {
        super.onResume()
        if (!Leaderboard.isSignedIn) requireActivity().finish()
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        parentFragmentManager.setFragmentResultListener(UserSheet.RESULT, viewLifecycleOwner) { _, result ->
            LeaderboardFooter.refresh()
            reload()
            result.getString("hidden")?.let { hide(it) }
            result
                .getString(
                    "reported",
                )?.let { view.showSnackbar(getString(R.string.kuma3_lb_reported, it), Snackbar.LENGTH_SHORT) }
        }
        reload()
    }

    private fun hide(name: String) {
        requireView().showSnackbar(getString(R.string.kuma3_lb_hidden, name)) {
            setAction(R.string.undo) {
                Leaderboard.hidden -= name
                LeaderboardFooter.refresh()
                reload()
            }
        }
    }

    private fun noteView(size: Float) =
        TextView(requireContext()).apply {
            textSize = size
            alpha = 0.7f
            visibility = View.GONE
            setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
        }

    private fun reload() {
        viewLifecycleOwner.lifecycleScope.launch {
            snapshot = Boards.snapshot()
            if (snapshot != null) {
                draw()
            } else if (!refreshed) {
                refreshed = true
                refresh()
            }
        }
    }

    private fun refresh() = requireActivity().refreshLeaderboard { reload() }

    private fun pickSort(anchor: View) {
        PopupMenu(requireContext(), anchor)
            .apply {
                Sort.entries.forEach { menu.add(Menu.NONE, it.ordinal, it.ordinal, it.label) }
                setOnMenuItemClickListener {
                    Leaderboard.sort = Sort.entries[it.itemId]
                    LeaderboardFooter.refresh()
                    draw()
                    true
                }
            }.show()
    }

    private fun openUser(name: String) = UserSheet.show(parentFragmentManager, name)

    private fun scopeLabel() =
        when (tab) {
            0 -> getString(R.string.kuma3_lb_global)
            1 -> getString(R.string.kuma3_lb_country)
            2 -> getString(R.string.kuma3_lb_friends)
            3 -> state.group ?: getString(R.string.kuma3_lb_groups)
            else -> getString(R.string.kuma3_lb_league)
        }

    private fun draw() {
        val snap = snapshot ?: return
        val context = requireContext()
        val sort = Leaderboard.sort
        val current = tab
        drawing?.cancel()
        drawing =
            viewLifecycleOwner.lifecycleScope.launch {
                val screen = withContext(Dispatchers.Default) { buildScreen(context, snap, current, sort, state) }
                show(snap, screen, sort)
            }
    }

    private fun show(
        snap: Snapshot,
        screen: Screen,
        sort: Sort,
    ) {
        val context = requireContext()
        val stamp = snap.updatedMillis.takeIf { it > 0 }?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
        toolbar.subtitle = if (stamp == null) scopeLabel() else getString(R.string.kuma3_lb_subtitle, scopeLabel(), stamp)
        chips.removeAllViews()
        screen.labels.forEachIndexed { index, label ->
            chips.addView(
                Chip(context).apply {
                    text = label
                    isCheckable = true
                    isChecked = index == screen.selected
                    isCheckedIconVisible = false
                    setOnClickListener {
                        screen.pick(index)
                        draw()
                    }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = context.dp(8)
                },
            )
        }
        sortChip.text = "${getString(sort.label)} ▾"
        sortChip.visibility = if (screen.sort) View.VISIBLE else View.GONE
        chatUrl = screen.chat
        chatChip.visibility = if (screen.chat == null) View.GONE else View.VISIBLE
        info.text = screen.info
        info.visibility = if (screen.info == null) View.GONE else View.VISIBLE
        note.text = screen.note
        note.visibility = if (screen.note == null) View.GONE else View.VISIBLE
        header.removeAllViews()
        header.addView(headerView(context, screen.table))
        adapter.table = screen.table
    }
}

private class LinesAdapter(
    val onClick: (String) -> Unit,
) : FrameAdapter() {
    var table: Table? = null
        set(value) {
            field = value
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

    override fun getItemCount() = table?.lines?.size ?: 0

    override fun onBindViewHolder(
        holder: FrameAdapter.Holder,
        position: Int,
    ) {
        val table = table ?: return
        holder.frame.removeAllViews()
        holder.frame.addView(lineView(holder.frame.context, table, table.lines[position], onClick))
    }
}
