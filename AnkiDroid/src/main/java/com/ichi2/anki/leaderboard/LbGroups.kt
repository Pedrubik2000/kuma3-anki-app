// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.ichi2.anki.R
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.snackbar.showSnackbar
import com.ichi2.anki.withProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun normal(name: String) = name.replace(" ", "")

internal fun groupIcon(
    context: Context,
    name: String,
): View =
    TextView(context).apply {
        text = name.firstOrNull()?.uppercase() ?: "?"
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        background =
            GradientDrawable().apply {
                cornerRadius = context.dp(10).toFloat()
                setColor(avatarColor(name))
            }
        layoutParams = LinearLayout.LayoutParams(context.dp(40), context.dp(40)).apply { marginEnd = context.dp(14) }
    }

private fun groupRow(
    context: Context,
    name: String,
    subtitle: String?,
    trailing: View?,
    onClick: () -> Unit,
) = rowView(context, name, subtitle, trailing, onClick = onClick).apply { addView(groupIcon(context, name), 0) }

private fun smallButton(
    context: Context,
    label: Int,
    onClick: () -> Unit,
) = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
    setText(label)
    setOnClickListener { onClick() }
}

class LbGroupsFragment : LbScreen() {
    override val title = R.string.kuma3_lb_groups

    private var everything: List<String> = emptyList()
    private var query = ""
    private lateinit var results: LinearLayout
    private var mine: View? = null
    private var loading: Job? = null

    override fun signature(): Any = Leaderboard.groups

    override fun build(context: Context) {
        val search = field(context, R.string.kuma3_lb_search_groups, text = query)
        search.editText?.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable?) {
                    query = s.toString().trim()
                    showResults(requireContext())
                }
            },
        )
        content.addView(form(context, search))
        results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(results)
        mine = null
        loading?.cancel()
        loading =
            viewLifecycleOwner.lifecycleScope.launch {
                val counts = withContext(Dispatchers.Default) { memberCounts() }
                if (!isAdded) return@launch
                val mine = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                this@LbGroupsFragment.mine = mine
                mine.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE
                mine.addView(sectionLabel(context, getString(R.string.kuma3_lb_my_groups)))
                Leaderboard.groups.forEach { group ->
                    val members = counts[normal(group)] ?: 0
                    mine.addView(
                        groupRow(context, group, resources.getQuantityString(R.plurals.kuma3_lb_members, members, members), null) {
                            open(LbGroupFragment::class, Bundle().apply { putString("group", group) })
                        },
                    )
                }
                mine.addView(
                    smallButton(context, R.string.kuma3_lb_create_group) { createGroup() },
                    LinearLayout.LayoutParams(-2, -2).apply { setMargins(context.dp(16), context.dp(12), 0, 0) },
                )
                content.addView(mine)
            }
        if (everything.isNotEmpty()) {
            showResults(context)
            return
        }
        requireActivity().launchCatchingTask {
            everything = withContext(Dispatchers.IO) { LeaderboardApi.allGroups() }
            if (isAdded) showResults(context)
        }
    }

    private suspend fun memberCounts() =
        Boards
            .snapshot()
            ?.people
            .orEmpty()
            .flatMap { it.groups }
            .groupingBy { normal(it) }
            .eachCount()

    private fun showResults(context: Context) {
        results.removeAllViews()
        mine?.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE
        if (query.isEmpty()) return
        val found = everything.filter { it.contains(query, ignoreCase = true) }
        results.addView(sectionLabel(context, resources.getQuantityString(R.plurals.kuma3_lb_groups_found, found.size, found.size)))
        found.take(50).forEach { group ->
            val joined = group in Leaderboard.groups
            val trailing = if (joined) null else smallButton(context, R.string.kuma3_lb_join) { join(group) }
            results.addView(
                groupRow(context, group, if (joined) getString(R.string.kuma3_lb_joined) else null, trailing) { if (!joined) join(group) },
            )
        }
    }

    private fun join(group: String) {
        val context = requireContext()
        val password = field(context, R.string.kuma3_lb_group_password, password = true)
        requireActivity().ask(
            R.string.kuma3_lb_join_title,
            getString(R.string.kuma3_lb_join_message, group),
            form(context, password),
            R.string.kuma3_lb_join,
        ) {
            call(R.string.kuma3_lb_joined) { LeaderboardApi.joinGroup(group, password.editText?.text.toString()) }
        }
    }

    private fun createGroup() {
        val context = requireContext()
        val name = field(context, R.string.kuma3_lb_group_name)
        val password = field(context, R.string.kuma3_lb_group_password_optional, password = true)
        val repeat = field(context, R.string.kuma3_lb_repeat_password, password = true)
        requireActivity().ask(
            R.string.kuma3_lb_create_group,
            getString(R.string.kuma3_lb_create_group_note),
            form(context, name, password, repeat),
            R.string.kuma3_lb_create,
        ) {
            val chosen = password.editText?.text.toString()
            if (chosen != repeat.editText?.text.toString()) {
                requireActivity().showSnackbar(R.string.kuma3_lb_passwords_differ)
            } else {
                call(R.string.kuma3_lb_group_created) { LeaderboardApi.createGroup(name.value, chosen) }
            }
        }
    }
}

class LbGroupFragment : LbScreen() {
    private val group get() = requireArguments().getString("group").orEmpty()
    override val titleText get() = arguments?.getString("group")

    private var loading: Job? = null

    override fun signature(): Any = Leaderboard.groups

    override fun build(context: Context) {
        loading?.cancel()
        loading =
            viewLifecycleOwner.lifecycleScope.launch {
                val members =
                    withContext(Dispatchers.Default) {
                        Boards
                            .snapshot()
                            ?.everyone()
                            ?.values
                            .orEmpty()
                            .filter { person ->
                                person.groups.any { normal(it) == normal(group) }
                            }.sortedBy { it.name.lowercase() }
                    }
                if (!isAdded) return@launch
                content.addView(
                    LinearLayout(context).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(8))
                        addView(groupIcon(context, group))
                        addView(
                            LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                addView(
                                    TextView(context).apply {
                                        text = group
                                        textSize = 20f
                                        setTypeface(typeface, Typeface.BOLD)
                                    },
                                )
                                addView(
                                    TextView(context).apply {
                                        text = resources.getQuantityString(R.plurals.kuma3_lb_members, members.size, members.size)
                                        alpha = 0.7f
                                    },
                                )
                            },
                        )
                    },
                )
                content.addView(
                    rowView(
                        context,
                        getString(R.string.kuma3_lb_change_group_password),
                        getString(R.string.kuma3_lb_change_group_password_sub),
                    ) {
                        changePassword()
                    },
                )
                content.addView(
                    rowView(context, getString(R.string.kuma3_lb_add_admin), getString(R.string.kuma3_lb_add_admin_sub)) { addAdmin() },
                )
                content.addView(sectionLabel(context, getString(R.string.kuma3_lb_members_title)))
                members.forEach { content.addView(personRow(context, it.name, null, it.online)) }
                val red = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.RED)
                content.addView(rowView(context, getString(R.string.kuma3_lb_leave_group), titleColor = red) { leave() })
            }
    }

    private fun changePassword() {
        val context = requireContext()
        val old = field(context, R.string.kuma3_lb_old_password, password = true)
        val new = field(context, R.string.kuma3_lb_new_password, password = true)
        val repeat = field(context, R.string.kuma3_lb_repeat_password, password = true)
        requireActivity().ask(
            R.string.kuma3_lb_change_group_password,
            null,
            form(context, old, new, repeat),
            R.string.kuma3_lb_change,
        ) {
            val chosen = new.editText?.text.toString()
            if (chosen != repeat.editText?.text.toString()) {
                requireActivity().showSnackbar(R.string.kuma3_lb_passwords_differ)
            } else {
                call(R.string.kuma3_lb_group_updated) { LeaderboardApi.manageGroup(group, old.editText?.text.toString(), chosen, "") }
            }
        }
    }

    private fun addAdmin() {
        val context = requireContext()
        val name = field(context, R.string.kuma3_lb_username_hint)
        requireActivity().ask(R.string.kuma3_lb_add_admin, null, form(context, name), R.string.kuma3_lb_add) {
            call(R.string.kuma3_lb_group_updated) { LeaderboardApi.manageGroup(group, "", "", name.value) }
        }
    }

    private fun leave() {
        val activity = requireActivity()
        activity.ask(R.string.kuma3_lb_leave_group, getString(R.string.kuma3_lb_leave_message, group), null, R.string.kuma3_lb_leave) {
            activity.launchCatchingTask {
                activity.withProgress(
                    getString(R.string.kuma3_lb_loading),
                ) { withContext(Dispatchers.IO) { LeaderboardApi.leaveGroup(group) } }
                LeaderboardFooter.refresh()
                activity.finish()
            }
        }
    }
}
