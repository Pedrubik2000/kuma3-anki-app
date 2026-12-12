// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.ichi2.anki.R

class LbAccountFragment : LbScreen() {
    override val title = R.string.kuma3_lb_account
    private var signingIn = false

    override fun signature(): Any = Leaderboard.isSignedIn to Leaderboard.username

    override fun build(context: Context) {
        if (Leaderboard.isSignedIn) signedIn(context) else signedOut(context)
    }

    private fun text(
        context: Context,
        value: String,
        size: Float,
        bold: Boolean = false,
    ) = TextView(context).apply {
        text = value
        textSize = size
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun link(
        context: Context,
        label: Int,
        onClick: () -> Unit,
    ) = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
        setText(label)
        setOnClickListener { onClick() }
    }

    private fun signedOut(context: Context) {
        val email = field(context, R.string.kuma3_lb_email)
        val username = field(context, R.string.kuma3_lb_username_hint)
        val password = field(context, R.string.kuma3_lb_password_hint, password = true)
        val box =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(20))
                addView(text(context, getString(if (signingIn) R.string.kuma3_lb_sign_in else R.string.kuma3_lb_create_account), 22f))
                addView(text(context, getString(R.string.kuma3_lb_same_account), 14f).apply { alpha = 0.7f })
                if (!signingIn) addView(email)
                addView(username)
                addView(password)
                addView(
                    MaterialButton(context).apply {
                        setText(if (signingIn) R.string.kuma3_lb_sign_in else R.string.kuma3_lb_create_account)
                        setOnClickListener {
                            if (signingIn) {
                                call(R.string.kuma3_lb_signed_in) {
                                    LeaderboardApi.signIn(username.value, password.editText?.text.toString())
                                    Leaderboard.sync()
                                }
                            } else {
                                call(R.string.kuma3_lb_signed_up) {
                                    LeaderboardApi.signUp(email.value, username.value, password.editText?.text.toString())
                                    Leaderboard.sync()
                                }
                            }
                        }
                    },
                    LinearLayout.LayoutParams(-1, context.dp(48)).apply { topMargin = context.dp(20) },
                )
                addView(
                    LinearLayout(context).apply {
                        addView(
                            link(context, if (signingIn) R.string.kuma3_lb_create_instead else R.string.kuma3_lb_sign_in_instead) {
                                signingIn = !signingIn
                                rebuild()
                            },
                        )
                        addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f))
                        addView(link(context, R.string.kuma3_lb_forgot) { reset() })
                    },
                )
            }
        content.addView(box)
    }

    private fun signedIn(context: Context) {
        val country = Leaderboard.countries[Leaderboard.country]?.name.orEmpty()
        content.addView(
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(16))
                addView(avatarView(context, Leaderboard.username, true, 48))
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(context, Leaderboard.username, 20f, bold = true))
                        if (country.isNotEmpty()) addView(text(context, country, 14f).apply { alpha = 0.7f })
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(14) },
                )
            },
        )
        content.addView(rowView(context, getString(R.string.kuma3_lb_change_username)) { changeUsername() })
        val red = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.RED)
        content.addView(rowView(context, getString(R.string.kuma3_lb_delete_account), titleColor = red) { deleteAccount() })
    }

    private fun reset() {
        val context = requireContext()
        val email = field(context, R.string.kuma3_lb_email)
        val username = field(context, R.string.kuma3_lb_username_hint)
        requireActivity().ask(R.string.kuma3_lb_forgot, null, form(context, email, username), R.string.kuma3_lb_send) {
            call(R.string.kuma3_lb_email_sent) { LeaderboardApi.resetPassword(email.value, username.value) }
        }
    }

    private fun changeUsername() {
        val context = requireContext()
        val name = field(context, R.string.kuma3_lb_new_username)
        val password = field(context, R.string.kuma3_lb_password_hint, password = true)
        requireActivity().ask(
            R.string.kuma3_lb_change_username,
            getString(R.string.kuma3_lb_change_username_warning),
            form(context, name, password),
            R.string.kuma3_lb_change,
        ) {
            call(R.string.kuma3_lb_username_changed) {
                LeaderboardApi.changeUsername(name.value, password.editText?.text.toString())
                Leaderboard.sync()
            }
        }
    }

    private fun deleteAccount() {
        val context = requireContext()
        val password = field(context, R.string.kuma3_lb_password_hint, password = true)
        requireActivity().ask(
            R.string.kuma3_lb_delete_account,
            getString(R.string.kuma3_lb_delete_message, Leaderboard.username),
            form(context, password),
            R.string.kuma3_lb_delete,
        ) {
            call { LeaderboardApi.deleteAccount(password.editText?.text.toString()) }
        }
    }
}
