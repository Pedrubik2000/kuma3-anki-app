// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.ichi2.anki.R
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.snackbar.showSnackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun smallButton(
    context: Context,
    label: Int,
    style: Int,
    onClick: () -> Unit,
) = MaterialButton(context, null, style).apply {
    setText(label)
    setOnClickListener { onClick() }
}

class LbFriendsFragment : LbScreen() {
    override val title = R.string.kuma3_lb_friends

    private var everyone: List<String> = emptyList()
    private var query = ""
    private lateinit var results: LinearLayout
    private var loading: Job? = null

    override fun signature(): Any = listOf(Leaderboard.friends, Leaderboard.hidden)

    override fun build(context: Context) {
        val search = field(context, R.string.kuma3_lb_search_users, text = query)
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
        loading?.cancel()
        loading =
            viewLifecycleOwner.lifecycleScope.launch {
                val people = withContext(Dispatchers.Default) { Boards.snapshot()?.everyone().orEmpty() }
                if (!isAdded) return@launch
                val friends = Leaderboard.friends.sortedBy { it.lowercase() }
                content.addView(sectionLabel(context, getString(R.string.kuma3_lb_friends_count, friends.size)))
                friends.forEach { name ->
                    val person = people[name]
                    val details =
                        listOfNotNull(
                            person?.let { Leaderboard.countries[it.country]?.name },
                            person?.league,
                        ).joinToString(" · ").ifEmpty { null }
                    val remove =
                        TextView(context).apply {
                            text = "✕"
                            textSize = 18f
                            setPadding(context.dp(12), context.dp(8), context.dp(4), context.dp(8))
                            setOnClickListener {
                                Leaderboard.friends -= name
                                LeaderboardFooter.refresh()
                                rebuild()
                            }
                        }
                    content.addView(personRow(context, name, details, person?.online == true, remove))
                }
                content.addView(
                    rowView(context, getString(R.string.kuma3_lb_hidden_people, Leaderboard.hidden.size)) { open(LbHiddenFragment::class) },
                )
            }
        if (everyone.isNotEmpty()) {
            showResults(context)
            return
        }
        requireActivity().launchCatchingTask {
            everyone = withContext(Dispatchers.IO) { LeaderboardApi.allUsers() }
            if (isAdded) showResults(context)
        }
    }

    private fun showResults(context: Context) {
        results.removeAllViews()
        if (query.length < 2) return
        val taken = Leaderboard.friends + Leaderboard.username
        val found = everyone.filter { it !in taken && it.contains(query, ignoreCase = true) }.take(30)
        found.forEach { name ->
            results.addView(
                personRow(
                    context,
                    name,
                    null,
                    trailing =
                        smallButton(context, R.string.kuma3_lb_add, com.google.android.material.R.attr.materialButtonStyle) {
                            Leaderboard.friends += name
                            LeaderboardFooter.refresh()
                            rebuild()
                        },
                ),
            )
        }
    }
}

class LbHiddenFragment : LbScreen() {
    override val title = R.string.kuma3_lb_hidden_screen

    override fun signature(): Any = Leaderboard.hidden

    override fun build(context: Context) {
        content.addView(
            TextView(context).apply {
                text = getString(R.string.kuma3_lb_hidden_note)
                alpha = 0.7f
                textSize = 14f
                setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
            },
        )
        val names = Leaderboard.hidden.sortedBy { it.lowercase() }
        if (names.isEmpty()) content.addView(rowView(context, getString(R.string.kuma3_lb_hidden_none)))
        names.forEach { name ->
            val unhide =
                smallButton(context, R.string.kuma3_lb_unhide, com.google.android.material.R.attr.materialButtonOutlinedStyle) {
                    Leaderboard.hidden -= name
                    LeaderboardFooter.refresh()
                    rebuild()
                    requireActivity().showSnackbar(getString(R.string.kuma3_lb_unhidden, name)) {
                        setAction(R.string.undo) {
                            Leaderboard.hidden += name
                            LeaderboardFooter.refresh()
                            if (isAdded) rebuild()
                        }
                    }
                }
            content.addView(personRow(context, name, null, trailing = unhide))
        }
    }
}
