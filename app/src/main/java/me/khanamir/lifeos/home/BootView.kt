package me.khanamir.lifeos.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Ui

/** Cold-start boot sequence: wordmark, typed system lines, loading bar. Tap to skip. */
class BootView(ctx: Context, private val lines: List<String>) : View(ctx) {
    private var p = 0f
    private val word = Fx.glowText(Ui.T1, 34f, Fonts.displayBold, 16f, 0.1f).apply { textAlign = Paint.Align.CENTER }
    private val tag = Fx.label(Ui.T3, 11f).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.35f }
    private val mono = Ui.text(Ui.T2, 12f, Fonts.mono)
    private val ok = Ui.text(Ui.accent, 12f, Fonts.monoMedium)
    private val bar = Fx.glowFill(Ui.accent, 8f)
    private val track = Ui.fill(0xFF14201F.toInt())
    private var anim: ValueAnimator? = null

    init { setBackgroundColor(Fx.DEEP); isClickable = true }

    fun run(onDone: () -> Unit) {
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600
            addUpdateListener { p = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { finish(onDone) }
            })
            start()
        }
    }

    private var finished = false
    private fun finish(onDone: () -> Unit) {
        if (finished) return
        finished = true
        animate().alpha(0f).scaleX(1.04f).scaleY(1.04f).setDuration(320).setInterpolator(Ui.EASE).withEndAction {
            (parent as? ViewGroup)?.removeView(this); onDone()
        }.start()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) anim?.end()
        return true
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height * 0.42f
        val wa = (p / 0.25f).coerceIn(0f, 1f)
        word.alpha = (wa * 255).toInt()
        c.drawText("LIFE.OS", cx, cy, word)
        val ww = word.measureText("LIFE.OS") / 2f + Ui.dp(18)
        Ui.brackets(c, RectF(cx - ww, cy - Ui.dp(44), cx + ww, cy + Ui.dp(16)), Ui.withAlpha(Ui.accent, wa), 12f, 2f)
        tag.alpha = (wa * 255).toInt()
        c.drawText("THE ARCHITECTURE OF SUCCESS", cx, cy + Ui.dp(44), tag)

        val left = Ui.dp(40); val right = width - Ui.dp(40)
        val by = cy + Ui.dp(84)
        c.drawRect(left, by, right, by + Ui.dp(3), track)
        val bp = ((p - 0.15f) / 0.8f).coerceIn(0f, 1f)
        c.drawRect(left, by, left + (right - left) * bp, by + Ui.dp(3), bar)

        val shown = (lines.size * ((p - 0.2f) / 0.7f)).toInt().coerceIn(0, lines.size)
        for (i in 0 until shown) {
            val y = by + Ui.dp(32) + i * Ui.dp(20)
            c.drawText("> " + lines[i], left, y, mono)
            c.drawText("OK", right - ok.measureText("OK"), y, ok)
        }
    }
}
