// SPDX-License-Identifier: GPL-3.0-or-later
package com.ichi2.anki.xp

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.animation.doOnEnd
import androidx.core.content.res.ResourcesCompat
import com.ichi2.anki.AnkiActivity
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.common.coroutines.applicationScope
import com.ichi2.anki.launchCatchingTask
import com.ichi2.anki.libanki.Card
import com.ichi2.anki.libanki.Decks
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.random.Random

class XpReview private constructor(
    private val activity: AnkiActivity,
    barHost: ViewGroup?,
) {
    private val bar = XpBar(activity)
    private val overlay = activity.findViewById<FrameLayout>(android.R.id.content)
    private val handler = Handler(Looper.getMainLooper())

    private val said =
        TextView(activity).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            alpha = 0.01f
        }
    private var cardId = 0L
    private var deckId = 0L
    private var shown = true
    private var clockOn = false
    private var clockStart = 0L
    private var pausedAt = 0L
    private var questionAt = 0L
    private var thinkMs = 0L
    private var token = 0

    private val tick =
        object : Runnable {
            override fun run() {
                handler.postDelayed(this, 100)
                if (shown || !clockOn || pausedAt != 0L) return
                val limit = XpGame.limit * 1000L
                val before = bar.timeLeft
                val left = (limit - (SystemClock.uptimeMillis() - clockStart)).coerceAtLeast(0)
                bar.setClock(left.toFloat() / limit, true)
                if (left in 1..3000 && (left + 999) / 1000 < (before * limit + 999).toLong() / 1000 && XpGame.combo >= 3) {
                    XpSound.chime(listOf(1200.0), XpSound.Wave.SINE, 0.2)
                }
            }
        }

    init {
        activity.findViewById<android.widget.RelativeLayout>(R.id.top_bar)?.let { top ->
            top.setPadding(0, 0, 0, 0)
            top.background = ResourcesCompat.getDrawable(activity.resources, R.drawable.xp_status, null)
            bar.icons = listOf(R.id.flag_icon, R.id.mark_icon).mapNotNull { activity.findViewById<android.widget.ImageView>(it) }
            top.addView(
                bar,
                android.widget.RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        barHost?.let {
            bar.background = ResourcesCompat.getDrawable(activity.resources, R.drawable.xp_status, null)
            val at = it.indexOfChild(it.findViewById(R.id.web_view_container)).coerceAtLeast(0)
            it.addView(bar, at, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        bar.setOnClickListener { XpWindows.quests(activity) }
        overlay.addView(said, FrameLayout.LayoutParams(1, 1))
        XpGame.startSession()
        activity.launchCatchingTask {
            withCol {
                XpGame.readNotes(this)
                XpGame.pickBoss(this, decks.selected())
            }
            bar.invalidate()
        }
        handler.post(tick)
    }

    fun question(
        card: Card,
        answerShown: Boolean = false,
    ) {
        if (card.id == cardId && !shown) return
        cardId = card.id
        deckId = card.did
        runCatching { activity.supportActionBar?.title = Decks.basename(activity.getColUnsafe.decks.name(card.did)) }
        shown = false
        thinkMs = 0
        questionAt = SystemClock.uptimeMillis()
        val hasAudio = runCatching { card.renderOutput(activity.getColUnsafe).questionAvTags.isNotEmpty() }.getOrDefault(false)
        clockOn = !hasAudio
        clockStart = SystemClock.uptimeMillis()
        bar.setClock(1f, clockOn)
        val t = ++token
        if (hasAudio) handler.postDelayed({ if (t == token) audioDone() }, 5000)
        if (XpGame.firstClock()) {
            balloon(
                activity.getString(R.string.kuma3_xp_speed_bonus),
                activity.getString(R.string.kuma3_xp_speed_bonus_msg, XpGame.limit, XpGame.FAST_POINTS, XpGame.POINTS),
            )
        }
        activity.launchCatchingTask {
            bar.cardsLeft = withCol { sched.counts().count() }
            bar.invalidate()
        }
        if (XpGame.isBoss(deckId, cardId)) {
            balloon(activity.getString(R.string.kuma3_xp_boss_card), activity.getString(R.string.kuma3_xp_boss_card_msg, card.lapses))
        }
        if (answerShown) {
            shown = true
            thinkMs = Long.MAX_VALUE
            bar.setClock(-1f, false)
        }
    }

    fun detach() = handler.removeCallbacksAndMessages(null)

    fun audioDone() {
        if (shown || clockOn) return
        clockOn = true
        clockStart = SystemClock.uptimeMillis()
        bar.setClock(1f, true)
    }

    fun answerShown() {
        if (shown) return
        shown = true
        thinkMs = if (clockOn) SystemClock.uptimeMillis() - clockStart else 0
        bar.setClock(-1f, false)
    }

    fun answered(ease: Int) {
        shown = true
        val idle = SystemClock.uptimeMillis() - questionAt > XpGame.IDLE_MS
        val r = XpGame.score(ease, thinkMs, idle, deckId, cardId)
        XpSound.blip(ease, XpGame.combo)
        XpSound.buzz(activity, ease.toString())
        pointsMult(r.points, r.mult, r.xp)
        comboBroken(r.brokeCombo)
        said.text =
            if (r.brokeCombo >= 3) {
                activity.getString(R.string.kuma3_xp_said_broken, r.brokeCombo, r.xp, XpGame.combo)
            } else {
                activity.getString(R.string.kuma3_xp_said, r.xp, XpGame.combo)
            }
        if (r.multUp) {
            XpSound.chime(listOf(660.0, 880.0))
            shake(XpGame.mult().toInt())
        }
        if (XpGame.combo in XpGame.MILESTONES) XpSound.buzz(activity, "milestone")
        r.wins.forEachIndexed { i, w -> handler.postDelayed({ win(w) }, 250L * i) }
        bar.juice(r.multUp)
    }

    fun pause() {
        if (pausedAt == 0L) pausedAt = SystemClock.uptimeMillis()
        writeNote()
    }

    fun resume() {
        if (pausedAt != 0L) {
            val away = SystemClock.uptimeMillis() - pausedAt
            clockStart += away
            questionAt += away
        }
        pausedAt = 0
    }

    fun finish() {
        handler.removeCallbacksAndMessages(null)
        XpGame.breakCombo()
        XpGame.session?.let { if (it.reps > 0) it.finished = true }
        writeNote()
    }

    private fun writeNote() = applicationScope.launch { runCatching { withCol { XpGame.writeNote(this) } } }

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density + 0.5f).toInt()

    private fun comboBroken(was: Int) {
        if (was < 3) return
        pop(activity.getString(R.string.kuma3_xp_combo_broken, was), Color.rgb(0xff, 0x30, 0x30), 26f)
        XpSound.slide()
        XpSound.buzz(activity, "break")
    }

    private fun win(w: XpGame.Win) {
        balloon(w.title, w.msg)
        when (w.kind) {
            XpGame.WinKind.LEVEL -> XpSound.chime(listOf(523.0, 784.0, 1047.0, 1568.0))
            XpGame.WinKind.TROPHY, XpGame.WinKind.BOSS ->
                XpSound.chime(listOf(659.0, 784.0, 988.0, 1319.0, 1568.0), XpSound.Wave.SQUARE)
            XpGame.WinKind.COMBO -> XpSound.chime(listOf(523.0, 659.0, 784.0, 1047.0, 1319.0), XpSound.Wave.SQUARE)
            XpGame.WinKind.OTHER -> XpSound.chime(listOf(784.0, 988.0, 1175.0))
        }
    }

    private fun bottomOffset(): Int {
        activity.findViewById<View?>(R.id.web_view_container)?.let { card ->
            val c = IntArray(2).also { card.getLocationInWindow(it) }
            val o = IntArray(2).also { overlay.getLocationInWindow(it) }
            return (o[1] + overlay.height - c[1] - card.height).coerceAtLeast(0) + dp(24)
        }
        return (activity.findViewById<View?>(R.id.bottom_area_layout)?.height ?: 0) + dp(24)
    }

    private fun textView(
        text: String,
        color: Int,
        sp: Float,
    ) = TextView(activity).apply {
        this.text = text
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = ResourcesCompat.getFont(activity, R.font.xp_tahoma_bold)
        setShadowLayer(3f, 1.5f, 1.5f, Color.BLACK)
    }

    private fun addOverlay(
        v: View,
        gravity: Int,
        bottom: Int,
    ) = overlay.addView(
        v,
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity).apply {
            bottomMargin =
                bottom
        },
    )

    private fun pop(
        text: String,
        color: Int = GOLD,
        sp: Float = 20f,
    ) {
        val v = textView(text, color, sp).apply { if (color == GOLD) chipBackground(this, NAVY) }
        addOverlay(v, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bottomOffset() + dp(50))
        if (XpBar.calm(activity)) {
            handler.postDelayed({ overlay.removeView(v) }, 1000)
            return
        }
        v
            .animate()
            .translationY(-dp(50).toFloat())
            .alpha(0f)
            .setDuration(900)
            .withEndAction { overlay.removeView(v) }
    }

    private fun pointsMult(
        points: Int,
        mult: Double,
        xp: Int,
    ) {
        fun chip(
            text: String,
            bg: Int,
        ) = textView(text, Color.WHITE, 22f).apply { chipBackground(this, bg) }
        val row =
            LinearLayout(activity).apply {
                gravity = Gravity.CENTER
                clipChildren = false
                clipToPadding = false
            }
        val c = chip("$points", Color.rgb(0x00, 0x70, 0xc0))
        val x = chip("×${if (mult % 1.0 == 0.0) mult.toInt().toString() else "%.1f".format(mult)}", Color.rgb(0xc8, 0x32, 0x28))
        row.addView(c)
        row.addView(
            x,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart =
                    dp(6)
            },
        )
        addOverlay(row, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bottomOffset() + dp(50))
        c.translationX = -dp(60).toFloat()
        x.translationX = dp(60).toFloat()
        c.animate().translationX(0f).setDuration(200)
        x.animate().translationX(0f).setDuration(200)
        handler.postDelayed({
            row.removeAllViews()
            val t =
                textView("+0 XP", GOLD, 28f).apply {
                    chipBackground(this, NAVY)
                    gravity = Gravity.CENTER
                    minWidth = (paint.measureText("+$xp XP") + totalPaddingLeft + totalPaddingRight).toInt() + 1
                }
            row.addView(t)
            ValueAnimator.ofFloat(0f, 1f).setDuration(300).apply {
                addUpdateListener { t.text = "+${Math.round(xp * (1 - Math.pow(1.0 - it.animatedFraction, 3.0)))} XP" }
                start()
            }
            row.scaleX = 1.8f
            row.scaleY = 1.8f
            row
                .animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(400)
        }, 380)
        handler.postDelayed({
            row.animate().translationY(-overlay.height * 0.6f).scaleX(0.5f).scaleY(0.5f).alpha(0f).setDuration(350).withEndAction {
                overlay.removeView(row)
            }
        }, if (XpBar.calm(activity)) 1600 else 950)
    }

    private fun chipBackground(
        v: TextView,
        bg: Int,
    ) {
        v.setPadding(dp(8), dp(1), dp(8), dp(1))
        v.background =
            GradientDrawable().apply {
                setColor(bg)
                cornerRadius = dp(4).toFloat()
                setStroke(dp(2), Color.BLACK)
            }
    }

    fun balloon(
        title: String,
        msg: String,
    ) = Companion.balloon(activity, title, msg, bottomOffset())

    private fun shake(s: Int) {
        if (XpBar.calm(activity)) return
        val target = bar
        ValueAnimator.ofFloat(0f, 1f).setDuration(200L + 80L * s).apply {
            addUpdateListener {
                val k = it.animatedFraction
                val amp = dp(2) * s * (1 - k)
                target.translationX = (amp * cos(k * 9 * PI)).toFloat()
                target.translationY = (amp * 0.5 * cos(k * 7 * PI + 1)).toFloat()
            }
            doOnEndReset(target)
            start()
        }
        val flash = android.graphics.drawable.ColorDrawable(Color.WHITE)
        bar.foreground = flash
        ValueAnimator.ofInt(160, 0).setDuration(250).apply {
            addUpdateListener { flash.alpha = it.animatedValue as Int }
            doOnEnd { bar.foreground = null }
            start()
        }
    }

    private fun ValueAnimator.doOnEndReset(v: View) =
        doOnEnd {
            v.translationX = 0f
            v.translationY = 0f
        }

    companion object {
        private val GOLD = Color.rgb(0xff, 0xd7, 0x00)

        private val NAVY = Color.rgb(0x0f, 0x10, 0x89)

        fun attach(
            activity: AnkiActivity,
            barHost: ViewGroup? = null,
        ): XpReview? {
            if (!XpChrome.isOn()) return null
            XpGame.init(activity)
            return XpReview(activity, barHost)
        }

        fun balloon(
            activity: AnkiActivity,
            title: String,
            msg: String,
            bottom: Int,
        ) {
            val overlay = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
            val d = activity.resources.displayMetrics.density
            val b =
                TextView(activity).apply {
                    text =
                        android.text.SpannableStringBuilder().apply {
                            append(title, android.text.style.StyleSpan(Typeface.BOLD), 0)
                            append("\n")
                            append(msg)
                        }
                    setTextColor(Color.BLACK)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
                    background = ResourcesCompat.getDrawable(resources, R.drawable.xp_tooltip, null)
                    elevation = 6 * d
                    maxWidth = (260 * d).toInt()
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                }
            val stacked =
                (0 until overlay.childCount)
                    .map { overlay.getChildAt(it) }
                    .filter { it.tag == "xp-balloon" }
                    .sumOf { it.height + (6 * d).toInt() }
            b.tag = "xp-balloon"
            overlay.addView(
                b,
                FrameLayout
                    .LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM or Gravity.END,
                    ).apply {
                        bottomMargin = bottom + stacked
                        marginEnd = (10 * d).toInt()
                    },
            )
            b.alpha = 0f
            b.animate().alpha(1f).setDuration(150)
            b.postDelayed({
                b
                    .animate()
                    .alpha(0f)
                    .setDuration(250)
                    .withEndAction { overlay.removeView(b) }
            }, 3500)
        }
    }
}

class XpBar(
    context: Context,
) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = ResourcesCompat.getFont(context, R.font.xp_tahoma)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
        }
    private val bold = Paint(text).apply { typeface = ResourcesCompat.getFont(context, R.font.xp_tahoma_bold) }

    var icons: List<android.widget.ImageView> = emptyList()

    var cardsLeft = -1

    var timeLeft = -1f
        private set
    private var clockRunning = false
    private var juiceAt = 0L
    private var juiceBig = false

    init {
        background = ResourcesCompat.getDrawable(resources, R.drawable.xp_status, null)
    }

    fun setClock(
        left: Float,
        running: Boolean,
    ) {
        timeLeft = left
        clockRunning = running
        invalidate()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val need = (text.fontSpacing * 1.3f + 4 * d + 6 * d).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), maxOf((30 * d).toInt(), need))
    }

    fun juice(big: Boolean) {
        juiceAt = SystemClock.uptimeMillis()
        juiceBig = big
        invalidate()
    }

    @SuppressLint("DrawAllocation")
    override fun onDraw(canvas: Canvas) {
        XpGame.newDay()
        val g = XpGame.g
        val w = width.toFloat()
        val calm = calm(context)
        val toGoal = g.goal - g.reps
        val said =
            (
                if (toGoal >
                    0
                ) {
                    context.getString(R.string.kuma3_xp_bar_said_to_goal, toGoal)
                } else {
                    context.getString(R.string.kuma3_xp_bar_said_goal_met)
                }
            ) +
                (if (cardsLeft >= 0) context.getString(R.string.kuma3_xp_bar_said_left, cardsLeft) else "") +
                context.getString(R.string.kuma3_xp_bar_said_rest, g.streak, XpGame.level(g.xp) + 1, XpGame.combo)
        if (contentDescription != said) contentDescription = said
        val clockH = 4 * d
        val h = height.toFloat()
        if (timeLeft >= 0) {
            paint.shader = null
            paint.color = Color.rgb(0xd8, 0xd5, 0xc8)
            canvas.drawRect(0f, h - clockH, w, h, paint)
            paint.color =
                when {
                    !clockRunning -> Color.rgb(0x3a, 0x5f, 0x9e)
                    timeLeft * XpGame.limit <= 3 -> Color.rgb(0xb0, 0, 0)
                    else -> Color.rgb(0x1e, 0x7b, 0x1e)
                }
            canvas.drawRect(0f, h - clockH, w * (if (clockRunning) timeLeft else 1f), h, paint)
        }
        val cy = (h - clockH) / 2
        val base = cy - (text.ascent() + text.descent()) / 2
        var x = 8 * d

        fun word(
            s: String,
            pt: Paint = text,
            color: Int = Color.BLACK,
        ) {
            pt.color = color
            canvas.drawText(s, x, base, pt)
            x += pt.measureText(s) + 8 * d
        }
        if (toGoal > 0) {
            word(context.getString(R.string.kuma3_xp_bar_to_goal, toGoal), bold)
        } else {
            word(context.getString(R.string.kuma3_xp_bar_goal_met), bold, Color.rgb(0x00, 0x6b, 0x00))
        }
        if (cardsLeft >= 0) word(context.getString(R.string.kuma3_xp_bar_left, cardsLeft))
        word("🔥${g.streak}")
        val lv = XpGame.level(g.xp)
        word("Lv ${lv + 1}", bold)
        val combo = XpGame.combo
        val mult = XpGame.mult()
        val multText = if (combo >= 5) "×${if (mult % 1.0 == 0.0) mult.toInt() else mult} " else ""
        val comboText = context.getString(R.string.kuma3_xp_bar_combo, combo)
        val cp = Paint(if (combo >= 5) bold else text)
        cp.color =
            when {
                combo >= 25 -> Color.rgb(0x80, 0, 0)
                combo >= 10 -> Color.rgb(0x8f, 0x40, 0)
                combo >= 5 -> Color.rgb(0xa0, 0, 0)
                else -> Color.BLACK
            }
        cp.textSize *=
            if (combo >= 25) {
                1.3f
            } else if (combo >= 10) {
                1.15f
            } else {
                1f
            }
        var rx = w - 8 * d
        for (icon in icons.asReversed()) {
            val dr = icon.drawable ?: continue
            if (icon.visibility != View.VISIBLE) continue
            val size = 16 * d
            rx -= size
            dr.setBounds(rx.toInt(), (cy - size / 2).toInt(), (rx + size).toInt(), (cy + size / 2).toInt())
            dr.draw(canvas)
            rx -= 4 * d
        }
        val cw = cp.measureText(multText + comboText)
        val cx = rx - 6 * d - cw
        val k = (SystemClock.uptimeMillis() - juiceAt) / (if (juiceBig) 600f else 450f)
        canvas.save()
        if (k in 0f..1f && !calm) {
            val amp = if (juiceBig) 0.8 else 0.35
            val s = (1 + amp * exp(-4.0 * k) * cos(k * 3 * PI)).toFloat()
            canvas.rotate((if (juiceBig) -10 else -6) * exp(-4.0 * k).toFloat() * cos(k * 3 * PI).toFloat(), cx + cw / 2, cy)
            canvas.scale(s, s, cx + cw / 2, cy)
            postInvalidateOnAnimation()
        }
        if (combo >= 10 && multText.isNotEmpty()) {
            val mw = cp.measureText(multText.trim())
            val flicker = if (calm) 1f else 0.9f + Random.nextFloat() * 0.25f
            val h = (cp.textSize * (1.1f + min(1f, (combo - 10) / 40f) * 0.9f)) * flicker
            paint.shader =
                LinearGradient(
                    0f,
                    base + 4 * d,
                    0f,
                    base + 4 * d - h,
                    intArrayOf(Color.rgb(0xff, 0x40, 0), Color.rgb(0xff, 0xb0, 0), Color.argb(0, 0xff, 0xf6, 0xa0)),
                    null,
                    Shader.TileMode.CLAMP,
                )
            canvas.drawRoundRect(RectF(cx - 3 * d, base + 4 * d - h, cx + mw + 3 * d, base + 4 * d), 4 * d, 4 * d, paint)
            paint.shader = null
            val outline =
                Paint(cp).apply {
                    color = Color.rgb(0x60, 0, 0)
                    style = Paint.Style.STROKE
                    strokeWidth = 3 * d
                    strokeJoin = Paint.Join.ROUND
                }
            canvas.drawText(multText, cx, base, outline)
            canvas.drawText(multText, cx, base, Paint(cp).apply { color = Color.WHITE })
            canvas.drawText(comboText, cx + cp.measureText(multText), base, cp)
            if (!calm) postInvalidateDelayed(80)
        } else {
            canvas.drawText(multText + comboText, cx, base, cp)
        }
        canvas.restore()
        val right = cx - 10 * d
        if (right - x > 30 * d) {
            val lo = XpGame.levelStart(lv)
            val frac = ((g.xp - lo).toFloat() / (100 * (lv + 1))).coerceIn(0f, 1f)
            val top = cy - 6 * d
            val bottom = cy + 6 * d
            paint.color = Color.rgb(0x68, 0x68, 0x68)
            canvas.drawRect(x, top, right, bottom, paint)
            paint.color = Color.WHITE
            canvas.drawRect(x + d, top + d, right - d, bottom - d, paint)
            paint.shader =
                LinearGradient(
                    0f,
                    top,
                    0f,
                    bottom,
                    intArrayOf(Color.rgb(0xa5, 0xc8, 0xff), Color.rgb(0x3a, 0x7c, 0xe8), Color.rgb(0x25, 0x63, 0xd8)),
                    null,
                    Shader.TileMode.CLAMP,
                )
            canvas.drawRect(x + d, top + d, x + d + (right - x - 2 * d) * frac, bottom - d, paint)
            paint.shader = null
        }
    }

    companion object {
        fun calm(context: Context) =
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
    }
}
