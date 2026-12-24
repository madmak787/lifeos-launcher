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

/**
 * Loading placeholder: grey bars shaped like the content that's coming, with a soft light sweeping across.
 * It sweeps only while on screen; when the real content arrives the caller simply replaces it.
 */
class Skeleton(ctx: Context, private val rows: Int = 4, private val withThumb: Boolean = true) : View(ctx) {
    private val p = Theme.p
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val start = System.nanoTime()
    init { contentDescription = "Loading" }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Theme.dpi(rows * 84 + 8))
    override fun onDraw(c: Canvas) {
        val t = ((System.nanoTime() - start) / 1e9f) % 1.4f / 1.4f
        val w = width.toFloat()
        val sweepX = -w * 0.4f + t * w * 1.8f
        fill.shader = android.graphics.LinearGradient(sweepX - w * 0.25f, 0f, sweepX + w * 0.25f, 0f,
            intArrayOf(p.surface2, p.surface3, p.surface2), floatArrayOf(0f, 0.5f, 1f), android.graphics.Shader.TileMode.CLAMP)
        for (i in 0 until rows) {
            val y = Theme.dp(8) + i * Theme.dp(84); var x = 0f
            if (withThumb) { c.drawRoundRect(0f, y, Theme.dp(64), y + Theme.dp(64), Theme.dp(12), Theme.dp(12), fill); x = Theme.dp(78) }
            val r = Theme.dp(6)
            c.drawRoundRect(x, y + Theme.dp(4), w - Theme.dp(24), y + Theme.dp(18), r, r, fill)
            c.drawRoundRect(x, y + Theme.dp(26), w * (0.55f + 0.1f * (i % 3)), y + Theme.dp(40), r, r, fill)
            c.drawRoundRect(x, y + Theme.dp(48), w * 0.38f, y + Theme.dp(58), r, r, fill)
        }
        fill.shader = null
        if (isShown) postInvalidateOnAnimation()
    }
}

/** A heart that fills with liquid from the bottom when liked, with a little slosh, and drains when unliked. */
class LiquidHeart(ctx: Context, on: Boolean, private val toggle: () -> Boolean) : View(ctx) {
    private val p = Theme.p
    private var level = if (on) 1f else 0f; private var target = level; private var phase = 0f; private var slosh = 0f; private var last = 0L
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = android.graphics.Path(); private val wave = android.graphics.Path()
    init { isClickable = true; contentDescription = "Favourite"; setOnClickListener { target = if (toggle()) 1f else 0f; slosh = 1f; last = 0L
        performHapticFeedback(if (target > 0) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
        animate().scaleX(1.18f).scaleY(1.18f).setDuration(110).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(Theme.EASE).start() }.start()
        postInvalidateOnAnimation() } }
    override fun onDraw(c: Canvas) {
        val now = System.nanoTime(); val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
        level += (target - level) * (1 - exp(-dt * 7f)); phase += dt * 9f; slosh = (slosh - dt * 1.4f).coerceAtLeast(0f)
        val s = minOf(width, height) * 0.42f; val cx = width / 2f; val cy = height / 2f + s * 0.08f
        path.reset()
        path.moveTo(cx, cy + s * 0.85f)
        path.cubicTo(cx - s * 1.25f, cy + s * 0.05f, cx - s * 0.85f, cy - s * 1.05f, cx, cy - s * 0.45f)
        path.cubicTo(cx + s * 0.85f, cy - s * 1.05f, cx + s * 1.25f, cy + s * 0.05f, cx, cy + s * 0.85f)
        path.close()
        if (level > 0.01f) {
            c.save(); c.clipPath(path)
            val top = cy + s * 0.85f - (s * 1.75f) * level
            wave.reset(); wave.moveTo(cx - s * 1.3f, cy + s)
            var x = cx - s * 1.3f
            while (x <= cx + s * 1.3f) { wave.lineTo(x, top + kotlin.math.sin(x / (s * 0.35f) + phase) * s * 0.10f * slosh); x += s * 0.1f }
            wave.lineTo(cx + s * 1.3f, cy + s); wave.close()
            fill.style = Paint.Style.FILL; fill.color = p.accent; c.drawPath(wave, fill)
            c.restore()
        }
        fill.style = Paint.Style.STROKE; fill.strokeWidth = Theme.dp(1.8f); fill.color = if (level > 0.5f) p.accent else p.text3; c.drawPath(path, fill)
        if (abs(target - level) > 0.005f || slosh > 0f) postInvalidateOnAnimation()
    }
}

/**
 * A button that turns into a spinner while its job runs and then into a tick (or a cross on failure), then back.
 * [work] gets a callback to call with true/false when done (from any thread).
 */
class ProgressButton(ctx: Context, private val label: String, private val work: (done: (Boolean) -> Unit) -> Unit) : View(ctx) {
    private val p = Theme.p
    private var state = 0          // 0 idle, 1 running, 2 ok, 3 failed
    private var morph = 0f; private var spin = 0f; private var last = 0L
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Theme.text(p.onAccent, 15f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    init { isClickable = true; contentDescription = label; setOnClickListener { if (state == 0) { state = 1; last = 0L; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); postInvalidateOnAnimation()
        work { ok -> post { state = if (ok) 2 else 3; performHapticFeedback(if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT); postInvalidateOnAnimation()
            postDelayed({ state = 0; postInvalidateOnAnimation() }, 1300) } } } } }
    override fun onDraw(c: Canvas) {
        val now = System.nanoTime(); val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
        val want = if (state == 0) 0f else 1f
        morph += (want - morph) * (1 - exp(-dt * 14f)); spin += dt * 360f
        val w = width.toFloat(); val h = height.toFloat(); val cw = w - (w - h) * morph
        val l = (w - cw) / 2
        fill.style = Paint.Style.FILL; fill.color = when (state) { 3 -> p.danger; else -> p.accent }
        c.drawRoundRect(l, 0f, l + cw, h, h / 2, h / 2, fill)
        if (morph < 0.4f) { txt.alpha = ((1 - morph / 0.4f) * 255).toInt(); val f = txt.fontMetrics; c.drawText(label, w / 2, h / 2 - (f.ascent + f.descent) / 2, txt) }
        val r = h * 0.26f
        fill.style = Paint.Style.STROKE; fill.strokeWidth = Theme.dp(2.2f); fill.color = p.onAccent; fill.strokeCap = Paint.Cap.ROUND
        when {
            state == 1 && morph > 0.7f -> c.drawArc(w / 2 - r, h / 2 - r, w / 2 + r, h / 2 + r, spin, 270f, false, fill)
            state == 2 -> { c.drawLine(w / 2 - r * 0.8f, h / 2, w / 2 - r * 0.2f, h / 2 + r * 0.6f, fill); c.drawLine(w / 2 - r * 0.2f, h / 2 + r * 0.6f, w / 2 + r * 0.9f, h / 2 - r * 0.6f, fill) }
            state == 3 -> { c.drawLine(w / 2 - r * 0.6f, h / 2 - r * 0.6f, w / 2 + r * 0.6f, h / 2 + r * 0.6f, fill); c.drawLine(w / 2 + r * 0.6f, h / 2 - r * 0.6f, w / 2 - r * 0.6f, h / 2 + r * 0.6f, fill) }
        }
        if (state == 1 || abs(want - morph) > 0.01f) postInvalidateOnAnimation()
    }
}

object Magnet {
    /**
     * Magnetic press: while a finger is on [v], it leans a few dp toward the finger and shrinks slightly; it springs
     * back on release. Clicks still go through.
     */
    fun attach(v: View, pull: Float = Theme.dp(5)) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val dx = ((e.x - view.width / 2f) / (view.width / 2f)).coerceIn(-1f, 1f); val dy = ((e.y - view.height / 2f) / (view.height / 2f)).coerceIn(-1f, 1f)
                    view.animate().translationX(dx * pull).translationY(dy * pull * 0.6f).scaleX(0.97f).scaleY(0.97f).setDuration(80).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
            }
            false
        }
    }
}
