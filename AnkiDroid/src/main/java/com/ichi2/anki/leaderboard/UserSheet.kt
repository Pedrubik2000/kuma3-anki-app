// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.ichi2.anki.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Locale

class UserSheet : BottomSheetDialogFragment() {
    companion object {
        const val RESULT = "leaderboard_user"
        private const val NAME = "name"

        internal fun show(
            fm: FragmentManager,
            name: String,
        ) = UserSheet().apply { arguments = Bundle().apply { putString(NAME, name) } }.show(fm, "leaderboard_user")
    }

    private lateinit var body: LinearLayout
    private var row: Leaderboard.Row? = null
    private var info: UserInfo? = null
    private var reporting = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = inflater.context
        body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(20))
            }
        return ScrollView(context).apply { addView(body) }
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        val name = requireArguments().getString(NAME).orEmpty()
        viewLifecycleOwner.lifecycleScope.launch {
            val person = withContext(Dispatchers.Default) { Boards.snapshot()?.person(name) }
            if (person == null) {
                dismiss()
                return@launch
            }
            row = person
            fill()
            info = withContext(Dispatchers.IO) { runCatching { LeaderboardApi.userInfo(name) }.getOrNull() }
            if (!reporting) fill()
        }
    }

    private fun finish(extra: Bundle = Bundle()) {
        parentFragmentManager.setFragmentResult(RESULT, extra)
        dismiss()
    }

    private fun text(
        value: String,
        size: Float,
        bold: Boolean = false,
    ) = TextView(requireContext()).apply {
        text = value
        textSize = size
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun section(label: Int) {
        val context = requireContext()
        body.addView(
            text(getString(label).uppercase(), 12f, bold = true).apply { alpha = 0.7f },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(16)
                bottomMargin = context.dp(8)
            },
        )
    }

    private fun report(person: Leaderboard.Row) {
        val context = requireContext()
        reporting = true
        body.removeAllViews()
        val reason =
            EditText(context).apply {
                hint = getString(R.string.kuma3_lb_report_hint)
                minLines = 3
            }
        val status = text("", 13f)
        body.addView(text(getString(R.string.kuma3_lb_report_title, person.name), 20f, bold = true))
        body.addView(reason)
        body.addView(status)
        body.addView(
            LinearLayout(context).apply {
                gravity = Gravity.END
                addView(
                    smallButton(context, android.R.string.cancel, androidx.appcompat.R.attr.borderlessButtonStyle) {
                        reporting = false
                        fill()
                    },
                )
                addView(
                    smallButton(context, R.string.kuma3_lb_report_send, com.google.android.material.R.attr.materialButtonStyle) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            val error =
                                withContext(Dispatchers.IO) {
                                    runCatching { LeaderboardApi.report(person.name, reason.text.toString()) }.exceptionOrNull()
                                }
                            if (error ==
                                null
                            ) {
                                finish(Bundle().apply { putString("reported", person.name) })
                            } else {
                                status.text =
                                    error.message.orEmpty()
                            }
                        }
                    },
                )
            },
        )
    }

    private fun fill() {
        val person = row ?: return
        val context = requireContext()
        body.removeAllViews()
        val info = info
        val code = cleanCountry(info?.country.orEmpty()).ifEmpty { person.country }
        val country = Leaderboard.countries[code]
        val league = info?.league?.takeIf { it.isNotEmpty() } ?: person.league
        val details =
            listOfNotNull(
                (country?.name ?: code).takeIf { it.isNotEmpty() },
                league?.let { getString(R.string.kuma3_lb_league_of, it) },
            ).joinToString(" · ")
        val last =
            person.lastSync
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val status =
            if (person.online) {
                getString(R.string.kuma3_lb_studied_today)
            } else {
                getString(R.string.kuma3_lb_last_studied, DateUtils.formatDateTime(context, last, DateUtils.FORMAT_SHOW_DATE))
            }
        val who = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        who.addView(text(person.name, 20f, bold = true))
        if (details.isNotEmpty()) {
            who.addView(
                text(details, 14f).apply {
                    alpha = 0.7f
                    picture(context, country?.flag?.let { "country/$it" })?.let {
                        it.setBounds(0, 0, context.dp(20), context.dp(14))
                        setCompoundDrawables(it, null, null, null)
                        compoundDrawablePadding = context.dp(6)
                    }
                },
            )
        }
        who.addView(text(status, 13f).apply { setTextColor(if (person.online) 0xFF43A047.toInt() else currentTextColor) })
        body.addView(
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(avatarView(context, person.name, person.online, 56))
                addView(who, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(14) })
            },
        )
        info?.bio?.takeIf { it.isNotBlank() }?.let { bio ->
            body.addView(text(bio, 14f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
        }
        section(R.string.kuma3_lb_today)
        val stats =
            listOf(
                String.format(Locale.US, "%,d", person.reviews) to R.string.kuma3_lb_reviews,
                String.format(Locale.US, "%02d:%02d", person.minutes.toInt() / 60, person.minutes.toInt() % 60) to R.string.kuma3_lb_time,
                String.format(Locale.US, "%,d d", person.streak) to R.string.kuma3_lb_streak,
                String.format(Locale.US, "%,d", person.month) to R.string.kuma3_lb_past_31_days,
            )
        body.addView(
            LinearLayout(context).apply {
                stats.forEach { (value, label) ->
                    addView(
                        LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            addView(text(value, 16f, bold = true))
                            addView(text(getString(label), 12f).apply { alpha = 0.7f })
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                }
            },
        )
        val groups = info?.groups.orEmpty()
        if (groups.isNotEmpty()) {
            section(R.string.kuma3_lb_groups)
            body.addView(
                ChipGroup(context).apply {
                    groups.forEach { group ->
                        addView(
                            Chip(context).apply {
                                text = group
                                isClickable = false
                            },
                        )
                    }
                },
            )
        }
        info?.medals?.takeIf { it.isNotEmpty() }?.let { won ->
            section(R.string.kuma3_lb_medals_title)
            body.addView(
                LinearLayout(context).apply {
                    won.forEach { (season, name, rank) ->
                        addView(
                            LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER_HORIZONTAL
                                addView(
                                    TextView(context).apply {
                                        text = season.toString()
                                        gravity = Gravity.CENTER
                                        setTextColor(Color.BLACK)
                                        setTypeface(typeface, Typeface.BOLD)
                                        background =
                                            GradientDrawable().apply {
                                                shape = GradientDrawable.OVAL
                                                setColor(MEDALS.getValue(rank))
                                            }
                                    },
                                    LinearLayout.LayoutParams(context.dp(40), context.dp(40)),
                                )
                                addView(text("$name #$rank", 11f).apply { alpha = 0.7f })
                            },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )
                    }
                },
            )
        }
        if (person.me) return
        val friend = person.name in Leaderboard.friends
        body.addView(
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    smallButton(
                        context,
                        if (friend) R.string.kuma3_lb_remove_friend else R.string.kuma3_lb_add_friend,
                        com.google.android.material.R.attr.materialButtonStyle,
                    ) {
                        Leaderboard.friends = if (friend) Leaderboard.friends - person.name else Leaderboard.friends + person.name
                        finish()
                    },
                )
                addView(
                    smallButton(context, R.string.kuma3_lb_hide, com.google.android.material.R.attr.materialButtonOutlinedStyle) {
                        Leaderboard.hidden += person.name
                        finish(Bundle().apply { putString("hidden", person.name) })
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) },
                )
                addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                addView(
                    smallButton(context, R.string.kuma3_lb_report, androidx.appcompat.R.attr.borderlessButtonStyle) {
                        report(person)
                    }.apply {
                        setTextColor(MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.RED))
                    },
                )
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(20) },
        )
    }
}

private val MEDALS = mapOf(1 to 0xFFFFD54F.toInt(), 2 to 0xFFC0C0C0.toInt(), 3 to 0xFFCD8C62.toInt())
