package me.khanamir.lifeos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import kotlin.math.abs
import kotlin.math.exp


/**
 * Small moving controls that make LIFE.OS feel physical, all drawn by hand and animated only while they move:
 *  - [SquashSwitch]: the knob stretches as it travels and squashes when it lands.
 *  - [HoldButton]: hold to confirm; a fill runs across while you hold and drains back if you let go early.
 *  - [PillTabs]: the selected pill glides to the tab you tap; the label under your finger leans toward it.
 * One easing (Theme.EASE feel), no loops, nothing runs when nothing moves.
 */
class SquashSwitch(ctx: Context, on: Boolean) : View(ctx) {
    private var pos = if (on) 1f else 0f          // 0 off … 1 on
    private var target = pos
    private var vel = 0f
    private var last = 0L
    private var done: (() -> Unit)? = null
    private val p = Theme.p
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(Theme.dpi(46), Theme.dpi(28))

    /** Slides to [on], then calls [after] once it has landed (so a screen rebuild doesn't cut the motion short). */
    fun flip(on: Boolean, after: () -> Unit) {
        target = if (on) 1f else 0f; done = after; last = 0L
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime(); val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
        // A light spring: quick, with a tiny overshoot so the knob lands with a squash.
        val k = 420f; val d = 26f
        vel += ((target - pos) * k - vel * d) * dt; pos += vel * dt
        val moving = abs(target - pos) > 0.002f || abs(vel) > 0.02f
        if (!moving) { pos = target; vel = 0f }
        val w = width.toFloat(); val h = height.toFloat(); val t = pos.coerceIn(0f, 1f)
        fill.color = blend(p.surface3, p.accent, t)
        r.set(0f, 0f, w, h); c.drawRoundRect(r, h / 2, h / 2, fill)
        // Knob: stretched along the track in proportion to speed, squashed by overshoot at the ends.
        val kr = h / 2 - Theme.dp(3)
        val stretch = (abs(vel) * 0.06f).coerceAtMost(0.45f)
        val over = when { pos > 1f -> pos - 1f; pos < 0f -> -pos; else -> 0f }
        val kw = kr * (1 + stretch - over * 2.2f); val kh = kr * (1 - stretch * 0.35f + over * 1.6f)
        val cx = Theme.dp(3) + kr + (w - 2 * Theme.dp(3) - 2 * kr) * pos.coerceIn(-0.08f, 1.08f)
        fill.color = 0x33000000; c.drawOval(cx - kw, h / 2 - kh + Theme.dp(1.2f), cx + kw, h / 2 + kh + Theme.dp(1.2f), fill)
        fill.color = 0xFFFFFFFF.toInt(); c.drawOval(cx - kw, h / 2 - kh, cx + kw, h / 2 + kh, fill)
        if (moving) postInvalidateOnAnimation() else done?.let { done = null; post(it) }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((a shr s and 255) + ((b shr s and 255) - (a shr s and 255)) * t).toInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
}

/** Hold to confirm: for actions that can't be undone. A tap alone explains itself instead of doing anything. */
class HoldButton(ctx: Context, private val label: String, private val holdMs: Long = 900, private val onHint: () -> Unit, private val action: () -> Unit) : View(ctx) {
    private val p = Theme.p
    private var prog = 0f; private var holding = false; private var last = 0L; private var fired = false
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Theme.text(p.onAccent, 15f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()
    init { isClickable = true; contentDescription = "$label. Press and hold" }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { holding = true; fired = false; last = 0L; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); postInvalidateOnAnimation() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (holding && !fired && prog < 0.15f && e.actionMasked == MotionEvent.ACTION_UP) onHint(); holding = false; last = 0L; postInvalidateOnAnimation() }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime(); val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
        if (holding && !fired) prog += dt * 1000f / holdMs else if (!fired) prog -= dt * 2.6f
        prog = prog.coerceIn(0f, 1f)
        if (holding && !fired && prog >= 1f) { fired = true; performHapticFeedback(HapticFeedbackConstants.CONFIRM); post(action) }
        val w = width.toFloat(); val h = height.toFloat()
        r.set(0f, 0f, w, h)
        fill.color = Theme.withAlpha(p.danger, 0.22f); c.drawRoundRect(r, h / 2, h / 2, fill)
        c.save(); c.clipRect(0f, 0f, w * prog, h)
        fill.color = p.danger; c.drawRoundRect(r, h / 2, h / 2, fill)
        c.restore()
        txt.color = if (prog > 0.5f) 0xFFFFFFFF.toInt() else p.danger
        val f = txt.fontMetrics
        c.drawText(if (fired) "Done" else if (holding) "Keep holding…" else label, w / 2, h / 2 - (f.ascent + f.descent) / 2, txt)
        if ((holding && !fired) || (!holding && prog > 0f)) postInvalidateOnAnimation()
    }
}

/**
 * A row of tabs with one pill that glides to the chosen tab. While a finger rests on a tab, its label leans a
 * little toward the finger (magnetic). Scrolls sideways when the tabs don't fit (inside a HorizontalScrollView).
 */
class PillTabs(ctx: Context, private val onPick: (String) -> Unit) : View(ctx) {
    private val p = Theme.p
    private var names = listOf<String>(); private var sel = 0
    private val xs = ArrayList<Float>(); private val ws = ArrayList<Float>()
    private var pillX = -1f; private var pillW = 0f; private var last = 0L
    private var touchI = -1; private var touchX = 0f; private var lean = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Theme.text(p.text1, 14f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    private val gap = Theme.dp(8); private val pad = Theme.dp(16)

    fun set(n: List<String>, selected: String) {
        names = n; sel = n.indexOf(selected).coerceAtLeast(0)
        xs.clear(); ws.clear(); var x = 0f
        for (s in n) { val w = txt.measureText(s) + pad * 2; xs += x; ws += w; x += w + gap }
        if (pillX < 0 || pillX > x) { pillX = xs.getOrElse(sel) { 0f }; pillW = ws.getOrElse(sel) { 0f } }
        requestLayout(); invalidate()
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((xs.lastOrNull()?.plus(ws.last()) ?: 0f).toInt() + Theme.dpi(2), Theme.dpi(44))

    override fun onDraw(c: Canvas) {
        if (names.isEmpty()) return
        val now = System.nanoTime(); val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
        val e = 1f - exp(-dt * 16f)
        val tx = xs[sel]; val tw = ws[sel]
        pillX += (tx - pillX) * e; pillW += (tw - pillW) * e
        val leanT = if (touchI >= 0) ((touchX - (xs[touchI] + ws[touchI] / 2)) / ws[touchI]).coerceIn(-0.5f, 0.5f) * Theme.dp(6) else 0f
        lean += (leanT - lean) * e
        val top = Theme.dp(8); val h = Theme.dp(36)
        for (i in names.indices) { fill.color = p.surface2; c.drawRoundRect(xs[i], top, xs[i] + ws[i], top + h, h / 2, h / 2, fill) }
        // The pill stretches a little toward where it's going while it glides.
        val stretch = abs(tx - pillX).coerceAtMost(Theme.dp(18)) * 0.5f
        val l = pillX - (if (tx < pillX) stretch else 0f); val r = pillX + pillW + (if (tx > pillX) stretch else 0f)
        fill.color = p.accent; c.drawRoundRect(l, top, r, top + h, h / 2, h / 2, fill)
        val f = txt.fontMetrics
        for (i in names.indices) {
            val cx = xs[i] + ws[i] / 2 + (if (i == touchI) lean else 0f)
            // Label colour follows how much of the pill covers it, so it changes as the pill passes.
            val cover = ((minOf(r, xs[i] + ws[i]) - maxOf(l, xs[i])) / ws[i]).coerceIn(0f, 1f)
            txt.color = if (cover > 0.5f) p.onAccent else p.text1
            c.drawText(names[i], cx, top + h / 2 - (f.ascent + f.descent) / 2, txt)
        }
        if (abs(tx - pillX) > 0.5f || abs(tw - pillW) > 0.5f || abs(leanT - lean) > 0.2f) postInvalidateOnAnimation()
    }

    private fun at(x: Float) = xs.indices.firstOrNull { x >= xs[it] - gap / 2 && x <= xs[it] + ws[it] + gap / 2 } ?: -1
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { touchI = at(e.x); touchX = e.x; last = 0L; parent?.requestDisallowInterceptTouchEvent(false); invalidate() }
            MotionEvent.ACTION_MOVE -> { touchX = e.x; invalidate() }
            MotionEvent.ACTION_UP -> { val i = at(e.x); if (i >= 0 && i == touchI && i != sel) { sel = i; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); onPick(names[i]) }; touchI = -1; last = 0L; invalidate() }
            MotionEvent.ACTION_CANCEL -> { touchI = -1; invalidate() }
        }
        return true
    }
}
