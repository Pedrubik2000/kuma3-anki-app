// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type.displayCutout
import androidx.core.view.WindowInsetsCompat.Type.systemBars
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.ichi2.anki.R
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.snackbar.showSnackbar
import com.ichi2.anki.utils.ConfigAwareSingleFragmentActivity
import com.ichi2.anki.withProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.reflect.KClass
import com.ichi2.anki.common.android.R as CommonR

internal fun FragmentActivity.open(
    screen: KClass<out Fragment>,
    args: Bundle? = null,
) = startActivity(ConfigAwareSingleFragmentActivity.getIntent(this, screen, args))

internal fun Fragment.open(
    screen: KClass<out Fragment>,
    args: Bundle? = null,
) = requireActivity().open(screen, args)

internal fun personRow(
    context: Context,
    name: String,
    subtitle: String?,
    online: Boolean = false,
    trailing: View? = null,
    onClick: (() -> Unit)? = null,
): LinearLayout =
    rowView(context, name, subtitle, trailing, onClick = onClick).apply {
        addView(
            avatarView(context, name, online, 36),
            0,
            LinearLayout.LayoutParams(context.dp(36), context.dp(36)).apply {
                marginEnd =
                    context.dp(14)
            },
        )
    }

internal fun rowView(
    context: Context,
    title: String,
    subtitle: String? = null,
    trailing: View? = null,
    titleColor: Int? = null,
    icon: Int? = null,
    indent: Boolean = false,
    onClick: (() -> Unit)? = null,
): LinearLayout =
    LinearLayout(context).apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(56)
        setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(
                    TextView(context).apply {
                        text = title
                        textSize = 16f
                        titleColor?.let { setTextColor(it) }
                    },
                )
                if (subtitle != null) {
                    addView(
                        TextView(context).apply {
                            text = subtitle
                            textSize = 13f
                            alpha = 0.7f
                        },
                    )
                }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        trailing?.let { addView(it) }
        if (icon != null || indent) {
            val tint = titleColor ?: MaterialColors.getColor(context, androidx.appcompat.R.attr.colorControlNormal, Color.GRAY)
            val leading =
                android.widget.ImageView(context).apply {
                    icon?.let {
                        setImageResource(it)
                        setColorFilter(tint)
                    }
                }
            addView(leading, 0, LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply { marginEnd = context.dp(32) })
        }
        if (onClick != null) {
            val ripple = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            foreground = context.getDrawable(ripple.resourceId)
            setOnClickListener { onClick() }
        }
    }

internal fun switchRow(
    context: Context,
    title: String,
    subtitle: String?,
    checked: Boolean,
    indent: Boolean = false,
    onChange: (Boolean) -> Unit,
): LinearLayout {
    val toggle = MaterialSwitch(context).apply { isChecked = checked }
    return rowView(context, title, subtitle, toggle, indent = indent) { toggle.toggle() }.also {
        toggle.setOnCheckedChangeListener {
            _,
            on,
            ->
            onChange(on)
        }
    }
}

internal fun smallButton(
    context: Context,
    label: Int,
    style: Int = com.google.android.material.R.attr.materialButtonOutlinedStyle,
    onClick: () -> Unit,
) = MaterialButton(context, null, style).apply {
    setText(label)
    setOnClickListener { onClick() }
}

internal fun sectionLabel(
    context: Context,
    text: String,
) = TextView(context).apply {
    this.text = text
    textSize = 13f
    setTypeface(typeface, android.graphics.Typeface.BOLD)
    setTextColor(MaterialColors.getColor(context, androidx.appcompat.R.attr.colorAccent, 0xFF0288D1.toInt()))
    setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(4))
}

internal fun field(
    context: Context,
    hint: Int,
    password: Boolean = false,
    text: String = "",
): TextInputLayout =
    TextInputLayout(context).apply {
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        setHint(hint)
        if (password) endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        addView(
            TextInputEditText(context).apply {
                setText(text)
                inputType =
                    android.text.InputType.TYPE_CLASS_TEXT or
                    if (password) android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD else android.text.InputType.TYPE_TEXT_VARIATION_NORMAL
            },
        )
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) }
    }

internal val TextInputLayout.value get() = editText?.text.toString().trim()

internal fun form(
    context: Context,
    vararg views: View,
) = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(context.dp(20), context.dp(8), context.dp(20), 0)
    views.forEach { addView(it) }
}

internal fun FragmentActivity.ask(
    title: Int,
    message: CharSequence?,
    view: View?,
    positive: Int,
    onOk: () -> Unit,
) {
    AlertDialog
        .Builder(this)
        .setTitle(title)
        .setMessage(message)
        .setView(view)
        .setPositiveButton(positive) { _, _ -> onOk() }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

abstract class LbScreen : Fragment() {
    protected open val title: Int = 0
    protected open val titleText: String? get() = null
    protected lateinit var content: LinearLayout
    private var built: Any? = null

    protected abstract fun build(context: Context)

    protected open fun signature(): Any? = null

    protected open fun barAction(context: Context): View? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = inflater.context
        val barColor = MaterialColors.getColor(context, CommonR.attr.appBarColor, Color.BLUE)
        val onBar = MaterialColors.getColor(context, R.attr.actionBarTextColor, Color.WHITE)
        val toolbar =
            MaterialToolbar(context).apply {
                setBackgroundColor(barColor)
                titleText?.let { setTitle(it) } ?: setTitle(this@LbScreen.title)
                setTitleTextColor(onBar)
                setNavigationIcon(R.drawable.ic_baseline_arrow_back_24)
                setNavigationIconTint(onBar)
                setNavigationOnClickListener { requireActivity().finish() }
                barAction(context)?.let {
                    addView(it, androidx.appcompat.widget.Toolbar.LayoutParams(-2, -2, android.view.Gravity.END).apply { marginEnd = context.dp(16) })
                }
            }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply { addView(content) }
        val bar = LinearLayout(context).apply { addView(toolbar, LinearLayout.LayoutParams(-1, -2)) }
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(bar)
                addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(systemBars() or displayCutout())
            bar.setPadding(bars.left, bars.top, bars.right, 0)
            bar.setBackgroundColor(barColor)
            scroll.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
            insets
        }
        return root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        built = signature()
        build(requireContext())
    }

    override fun onResume() {
        super.onResume()
        if (signature() != built) rebuild()
    }

    protected fun rebuild() {
        built = signature()
        content.removeAllViews()
        build(requireContext())
    }

    protected fun call(
        done: Int? = null,
        block: suspend () -> Unit,
    ) {
        val activity = requireActivity()
        activity.launchCatchingTask {
            activity.withProgress(getString(R.string.kuma3_lb_loading)) { withContext(Dispatchers.IO) { block() } }
            done?.let { activity.showSnackbar(it) }
            if (isAdded) rebuild()
        }
    }
}
