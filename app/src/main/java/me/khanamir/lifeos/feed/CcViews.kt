package me.khanamir.lifeos.feed

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import kotlin.math.abs

/** Tile grid packing: wide tiles take two cells; a gap left by a wide tile is filled by the next small one. */
object CcLayout {
    fun pack(wide: List<Boolean>, cols: Int = 4): List<List<Int>> {
        val pending = wide.indices.toMutableList(); val rows = ArrayList<List<Int>>()
        while (pending.isNotEmpty()) {
            var cap = cols; val row = ArrayList<Int>()
            val it = pending.iterator()
            while (it.hasNext() && cap > 0) { val i = it.next(); val w = if (wide[i] && cols >= 2) 2 else 1; if (w <= cap) { row.add(i); cap -= w; it.remove() } }
            rows.add(row)
        }
        return rows
    }
}

private val argb = ArgbEvaluator()
private fun mixColor(a: Int, b: Int, t: Float) = argb.evaluate(t.coerceIn(0f, 1f), a, b) as Int

/** Cuts text to fit a width with an ellipsis. */
internal fun fit(t: String, paint: Paint, maxW: Float): String { var s = t; while (paint.measureText(s) > maxW && s.length > 2) s = s.dropLast(2).trimEnd() + "…"; return s }

/**
 * Quick tile, small (icon and short name) or wide (icon, name and state). Switching animates the colour and
 * morphs the shape from a pill (off) to a rounded square (on), like Android 16's expressive tiles.
 */
class CcTile(ctx: Context, val key: String, val glyph: String, val label: String, var short: String, val wide: Boolean) : View(ctx) {
    private val p = Theme.p
    var on = false; private set
    var sub: String? = null; private set
    var dim = false
        set(v) { field = v; alpha = if (v) 0.4f else 1f }
    private var mix = 0f
    private var anim: ValueAnimator? = null
    private val rect = RectF()
    private val name = Theme.text(p.text1, 14f, Type.semibold)
    private val state = Theme.text(p.text2, 12f)
    private val small = Theme.text(p.text2, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER }

    init { isClickable = true; isLongClickable = true }

    fun set(on: Boolean, sub: String?, animate: Boolean) {
        val changed = on != this.on
        this.on = on; this.sub = sub
        contentDescription = label + (sub?.let { ", $it" } ?: if (on) ", on" else "")
        if (!animate || !changed) { anim?.cancel(); mix = if (on) 1f else 0f; invalidate(); return }
        anim?.cancel()
        anim = ValueAnimator.ofFloat(mix, if (on) 1f else 0f).apply {
            duration = 320; interpolator = Theme.EASE; addUpdateListener { mix = it.animatedValue as Float; invalidate() }; start()
        }
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat()
        rect.set(0f, 0f, w, h)
        val off = if (isPressed) p.surface2 else p.surface
        val fillC = mixColor(off, p.accent, mix)
        val rad = Theme.dp(22) + (h / 2 - Theme.dp(22)) * (1 - mix)          // pill when off, rounded square when on
        c.drawRoundRect(rect, rad, rad, Theme.fill(fillC))
        val ink = mixColor(p.text1, p.onAccent, mix)
        if (wide) {
            val cx = Theme.dp(34); val cy = h / 2
            c.drawCircle(cx, cy, Theme.dp(20), Theme.fill(mixColor(p.surface2, Theme.withAlpha(p.onAccent, 0.16f), mix)))
            Glyphs.draw(c, glyph, cx, cy, Theme.dp(20), ink)
            val tx = Theme.dp(64); val maxW = w - tx - Theme.dp(12)
            name.color = ink; state.color = mixColor(p.text2, Theme.withAlpha(p.onAccent, 0.8f), mix)
            val s = sub
            if (s.isNullOrBlank()) c.drawText(fit(label, name, maxW), tx, cy + Theme.dp(5), name)
            else { c.drawText(fit(label, name, maxW), tx, cy - Theme.dp(2), name); c.drawText(fit(s, state, maxW), tx, cy + Theme.dp(15), state) }
        } else {
            Glyphs.draw(c, glyph, w / 2, h * 0.40f, Theme.dp(21), ink)
            small.color = mixColor(p.text2, Theme.withAlpha(p.onAccent, 0.85f), mix)
            c.drawText(fit(short, small, w - Theme.dp(8)), w / 2, h * 0.40f + Theme.dp(25), small)
        }
    }

    override fun setPressed(pr: Boolean) {
        super.setPressed(pr); invalidate()
        animate().scaleX(if (pr) 0.94f else 1f).scaleY(if (pr) 0.94f else 1f).setDuration(if (pr) 90 else 260)
            .setInterpolator(if (pr) Theme.EASE else android.view.animation.OvershootInterpolator(2.5f)).start()
    }
}

/**
 * Connectivity block, after iOS and HyperOS: Wi-Fi, mobile data, Bluetooth and airplane mode as four round
 * toggles in one card (2×2, or one row when there is room). Tap acts; long-press opens the full settings.
 */
class ConnModule(ctx: Context) : View(ctx) {
    class Item(val key: String, val glyph: String, val label: String) { var on = false; var mix = 0f; val hit = RectF() }
    private val p = Theme.p
    val items = listOf(Item("wifi", Glyphs.WIFI, "Wi-Fi"), Item("data", Glyphs.CELL, "Data"), Item("bluetooth", Glyphs.BLUETOOTH, "Bluetooth"), Item("airplane", Glyphs.ARROW, "Airplane"))
    var row = false
    var onTap: ((String) -> Unit)? = null
    var onLong: ((String) -> Unit)? = null
    private var down = -1; private var longFired = false
    private val lbl = Theme.text(p.text2, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    private val longPress = Runnable { if (down >= 0) { longFired = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onLong?.invoke(items[down].key); down = -1; invalidate() } }

    init { isClickable = true; contentDescription = "Connections" }

    fun set(key: String, on: Boolean, animate: Boolean) {
        val it = items.firstOrNull { i -> i.key == key } ?: return
        if (it.on == on && (it.mix == if (on) 1f else 0f)) return
        it.on = on
        if (!animate) { it.mix = if (on) 1f else 0f; invalidate(); return }
        ValueAnimator.ofFloat(it.mix, if (on) 1f else 0f).apply { duration = 320; interpolator = Theme.EASE; addUpdateListener { a -> it.mix = a.animatedValue as Float; invalidate() }; start() }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawRoundRect(0f, 0f, w, h, Theme.r(28f), Theme.r(28f), Theme.fill(p.surface))
        val cols = if (row) 4 else 2; val rows = if (row) 1 else 2
        val cw = w / cols; val ch = h / rows; val r = Theme.dp(25)
        items.forEachIndexed { i, it ->
            val cx = cw * (i % cols) + cw / 2; val cy = ch * (i / cols) + ch / 2 - Theme.dp(8)
            it.hit.set(cx - cw / 2, cy - ch / 2 + Theme.dp(8), cx + cw / 2, cy + ch / 2 + Theme.dp(8))
            val base = if (down == i) p.surface3 else p.surface2
            c.drawCircle(cx, cy, r * (if (down == i) 0.93f else 1f), Theme.fill(mixColor(base, p.accent, it.mix)))
            c.save()
            if (it.key == "airplane") c.rotate(45f, cx, cy)
            Glyphs.draw(c, it.glyph, cx, cy, Theme.dp(21), mixColor(p.text1, p.onAccent, it.mix))
            c.restore()
            c.drawText(it.label, cx, cy + r + Theme.dp(15), lbl)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = items.indexOfFirst { it.hit.contains(e.x, e.y) }; longFired = false; if (down >= 0) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong()); invalidate() }
            MotionEvent.ACTION_MOVE -> if (down >= 0 && !items[down].hit.contains(e.x, e.y)) { removeCallbacks(longPress); down = -1; invalidate() }
            MotionEvent.ACTION_UP -> { removeCallbacks(longPress); if (down >= 0 && !longFired) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); onTap?.invoke(items[down].key) }; down = -1; invalidate() }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); down = -1; invalidate() }
        }
        return true
    }
}

/**
 * Tall slider, filled from the bottom with a handle bar on top (Material 3 Expressive). Drag moves it relative to
 * where you started, so it never jumps. Tapping the icon at the bottom runs [onIcon] (auto brightness, mute).
 * [change] returns false to snap back, e.g. when a permission is needed.
 */
class VSlider(ctx: Context, var glyph: String, val label: String, start: Float, val change: (Float, Boolean) -> Boolean) : View(ctx) {
    private val p = Theme.p
    var f = start.coerceIn(0f, 1f); private set
    var badge: String? = null
        set(v) { field = v; invalidate() }
    var crossed = false
        set(v) { field = v; invalidate() }
    var onIcon: (() -> Unit)? = null
    /** True while a finger is on it, so outside updates (volume keys) don't fight the drag. */
    var touching = false; private set
    private var y0 = 0f; private var f0 = 0f; private var dragging = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val pct = Theme.text(p.text2, 13f, Type.semibold, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val badgeP = Theme.text(p.accent, 11f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
    private val clip = android.graphics.Path()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    init { isClickable = true; contentDescription = label }

    fun setValue(v: Float) { f = v.coerceIn(0f, 1f); invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = Theme.r(28f)
        clip.reset(); clip.addRoundRect(0f, 0f, w, h, r, r, android.graphics.Path.Direction.CW)
        c.save(); c.clipPath(clip)
        c.drawColor(p.surface)
        val minFill = Theme.dp(52)
        val top = h - (minFill + (h - minFill) * f)
        c.drawRect(0f, top, w, h, Theme.fill(p.accent))
        line.color = Theme.withAlpha(p.onAccent, 0.55f); line.strokeWidth = Theme.dp(4)
        c.drawLine(w * 0.32f, top + Theme.dp(10), w * 0.68f, top + Theme.dp(10), line)
        c.restore()
        val iy = h - Theme.dp(26)
        val ink = if (h - iy + Theme.dp(12) <= h - top) p.onAccent else p.text1
        Glyphs.draw(c, glyph, w / 2, iy, Theme.dp(22), ink)
        if (crossed) { line.color = ink; line.strokeWidth = Theme.dp(2.2f); c.drawLine(w / 2 - Theme.dp(11), iy - Theme.dp(11), w / 2 + Theme.dp(11), iy + Theme.dp(11), line) }
        pct.color = if (top < Theme.dp(30)) p.onAccent else p.text2
        c.drawText("${(f * 100).toInt()}%", w / 2, Theme.dp(26), pct)
        badge?.let { b -> badgeP.color = if (top < Theme.dp(46)) p.onAccent else p.accent; c.drawText(b, w / 2, Theme.dp(42), badgeP) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { y0 = e.y; f0 = f; dragging = false; touching = true; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_CANCEL -> touching = false
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.y - y0) > slop) { dragging = true; y0 = e.y }
                if (dragging) { val nf = (f0 - (e.y - y0) / (height * 0.85f)).coerceIn(0f, 1f); if (nf != f && change(nf, false)) { f = nf; invalidate() } }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) { if (change(f, true)) invalidate() }
                else if (e.y > height - Theme.dp(56) && onIcon != null) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); onIcon?.invoke() }
                else { val nf = (1f - (e.y - Theme.dp(26)) / (height - Theme.dp(52))).coerceIn(0f, 1f); if (change(nf, true)) { f = nf; invalidate() } }
                touching = false; performClick()
            }
        }
        return true
    }
}

/** Lays tiles on a fixed grid: every cell the same width, wide tiles span two cells and their gap, so columns line up. */
class TileGrid(ctx: Context) : android.view.ViewGroup(ctx) {
    class Cell(val row: Int, val col: Int, val span: Int)
    var cols = 4
    private val gap = Theme.dpi(10); private val rowH = Theme.dpi(68)
    fun add(v: View, cell: Cell) { v.tag = cell; addView(v) }
    private fun cellW(w: Int) = (w - gap * (cols - 1)) / cols
    override fun onMeasure(wm: Int, hm: Int) {
        val w = MeasureSpec.getSize(wm); val cw = cellW(w); var rows = 0
        for (i in 0 until childCount) { val v = getChildAt(i); val c = v.tag as Cell; rows = maxOf(rows, c.row + 1)
            v.measure(MeasureSpec.makeMeasureSpec(cw * c.span + gap * (c.span - 1), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY)) }
        setMeasuredDimension(w, if (rows == 0) 0 else rows * rowH + (rows - 1) * gap)
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = cellW(r - l)
        for (i in 0 until childCount) { val v = getChildAt(i); val c = v.tag as Cell; val x = c.col * (cw + gap); val y = c.row * (rowH + gap); v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight) }
    }
}

/** Slim horizontal slider with its name and value: used for ring and alarm volume. */
class HSlider(ctx: Context, val glyph: String, val label: String, start: Float, val change: (Float, Boolean) -> Boolean) : View(ctx) {
    private val p = Theme.p
    private var f = start.coerceIn(0f, 1f)
    var touching = false; private set
    private val txt = Theme.text(p.text1, 13f, Type.medium)
    private val pct = Theme.text(p.text2, 12f, tabular = true).apply { textAlign = Paint.Align.RIGHT }
    init { isClickable = true; contentDescription = label }
    fun setValue(v: Float) { f = v.coerceIn(0f, 1f); invalidate() }
    override fun onDraw(c: Canvas) {
        val r = height / 2f
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, Theme.fill(p.surface))
        c.drawRoundRect(0f, 0f, height + (width - height) * f, height.toFloat(), r, r, Theme.fill(p.accentSoft))
        Glyphs.draw(c, glyph, r + Theme.dp(4), r, Theme.dp(18), p.text1)
        c.drawText(label, height + Theme.dp(4), r + Theme.dp(5), txt)
        c.drawText("${(f * 100).toInt()}%", width - Theme.dp(14), r + Theme.dp(4), pct)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { touching = true; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_CANCEL -> touching = false
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val nf = ((e.x - height / 2f) / (width - height).coerceAtLeast(1)).coerceIn(0f, 1f)
                if (change(nf, e.actionMasked == MotionEvent.ACTION_UP)) { f = nf; invalidate() }
                if (e.actionMasked == MotionEvent.ACTION_UP) { touching = false; performClick() }
            }
        }
        return true
    }
}

/** Battery level as a small drawn battery with the percentage beside it. */
class BatteryChip(ctx: Context) : View(ctx) {
    private val p = Theme.p
    private var pct = -1; private var charging = false; private var until = ""
    private val txt = Theme.text(p.text2, 14f, Type.medium, tabular = true)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(1.5f) }
    private val r = RectF(); private val fill = RectF()
    private val num = Theme.text(p.text1, 11.5f, Type.semibold, tabular = true).apply { textAlign = Paint.Align.CENTER }
    init { isClickable = true }
    /** [until] is the spoken estimate, for screen readers (the header shows it on its own line). */
    fun set(pct: Int, charging: Boolean, until: String = "") {
        this.pct = pct; this.charging = charging; this.until = until
        contentDescription = "Battery $pct%" + (if (charging) ", charging" else "") + (if (until.isNotEmpty()) ", $until" else "") + ". Opens battery usage"
        requestLayout(); invalidate()
    }
    private fun label() = if (pct >= 0 && charging && until.isEmpty()) "Charging" else ""
    private val bw get() = Theme.dp(38); private val bh get() = Theme.dp(18)
    override fun onMeasure(wm: Int, hm: Int) {
        val lw = label().let { if (it.isEmpty()) 0f else txt.measureText(it) + Theme.dp(10) }
        setMeasuredDimension((bw + Theme.dp(if (charging) 18 else 6) + lw).toInt() + 2, Theme.dpi(24))
    }
    override fun onDraw(c: Canvas) {
        if (pct < 0) return
        val cy = height / 2f
        // Battery: outline, nub, fill as long as the charge, and the percentage written inside it.
        r.set(Theme.dp(1), cy - bh / 2, Theme.dp(1) + bw, cy + bh / 2)
        stroke.color = p.text2; c.drawRoundRect(r, Theme.dp(5), Theme.dp(5), stroke)
        c.drawRoundRect(r.right + Theme.dp(1.5f), cy - Theme.dp(3.5f), r.right + Theme.dp(4), cy + Theme.dp(3.5f), Theme.dp(1.5f), Theme.dp(1.5f), Theme.fill(p.text2))
        val col = when { charging -> 0xFF3DBE6B.toInt(); pct <= 15 -> 0xFFE5484D.toInt(); else -> p.text1 }
        val inset = Theme.dp(2.5f)
        fill.set(r.left + inset, r.top + inset, r.left + inset + (r.width() - inset * 2) * (pct.coerceIn(0, 100) / 100f), r.bottom - inset)
        if (fill.width() > 0.5f) c.drawRoundRect(fill, Theme.dp(3), Theme.dp(3), Theme.fill(col))
        // Number: dark where it sits on the fill, light on the empty part, so it reads at any level.
        val ty = cy - (num.fontMetrics.ascent + num.fontMetrics.descent) / 2; val t = "$pct"
        c.save(); c.clipRect(fill); num.color = if (Theme.luminance(col) > 0.5) 0xFF101114.toInt() else 0xFFFFFFFF.toInt(); c.drawText(t, r.centerX(), ty, num); c.restore()
        c.save(); c.clipRect(fill.right, r.top, r.right, r.bottom); num.color = p.text1; c.drawText(t, r.centerX(), ty, num); c.restore()
        var x = r.right + Theme.dp(6)
        if (charging) { Glyphs.draw(c, Glyphs.BOLT, x + Theme.dp(6), cy, Theme.dp(14), 0xFF3DBE6B.toInt()); x += Theme.dp(14) }
        val l = label(); if (l.isNotEmpty()) c.drawText(l, x + Theme.dp(4), cy - (txt.fontMetrics.ascent + txt.fontMetrics.descent) / 2, txt)
    }
}

/**
 * A notification row that swipes: right (or far left) to clear, a short swipe left to reveal Snooze and Settings
 * behind it, as on Android and iOS. Only one row is open at a time.
 */
class SwipeReveal(ctx: Context, val clearable: Boolean, child: View, val onDismiss: () -> Unit, val onSnooze: (View) -> Unit, val onSettings: () -> Unit) : FrameLayout(ctx) {
    companion object { var openRow: SwipeReveal? = null }
    private val p = Theme.p
    private val reveal = Theme.dp(if (clearable) 132 else 70)
    private var downX = 0f; private var downY = 0f; private var swiping = false; private var start = 0f
    private var vt: VelocityTracker? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val content: View = child
    private val behind = object : View(ctx) {
        val btn = Theme.dp(46)
        val lab = Theme.text(p.text2, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER }
        val hits = listOf(RectF(), RectF())
        override fun onDraw(c: Canvas) {
            val tx = -content.translationX
            if (tx <= 0f) return
            alpha = (tx / reveal).coerceIn(0f, 1f)
            val cy = height / 2f - Theme.dp(6)
            val slots = if (clearable) listOf(Glyphs.CLOCK to "Snooze", Glyphs.GEAR to "Settings") else listOf(Glyphs.GEAR to "Settings")
            slots.forEachIndexed { i, (g, t) ->
                val cx = width - Theme.dp(36) - (slots.size - 1 - i) * Theme.dp(62)
                c.drawCircle(cx, cy, btn / 2, Theme.fill(p.surface3))
                Glyphs.draw(c, g, cx, cy, Theme.dp(19), p.text1)
                c.drawText(t, cx, cy + btn / 2 + Theme.dp(14), lab)
                hits[i].set(cx - Theme.dp(31), 0f, cx + Theme.dp(31), height.toFloat())
            }
        }
        fun hit(x: Float, y: Float): Int { val n = if (clearable) 2 else 1; for (i in 0 until n) if (hits[i].contains(x, y)) return if (clearable) i else 1; return -1 }
    }

    init {
        addView(behind, LayoutParams(-1, -1))
        addView(content, LayoutParams(-1, -2))
    }

    fun close(animate: Boolean = true) {
        if (openRow == this) openRow = null
        if (animate) content.animate().translationX(0f).setDuration(Theme.FAST + 60).setInterpolator(Theme.EASE).setUpdateListener { behind.invalidate() }.start()
        else { content.translationX = 0f; behind.invalidate() }
    }
    private fun open() {
        if (openRow != this) openRow?.close(); openRow = this
        content.animate().translationX(-reveal).setDuration(Theme.FAST + 80).setInterpolator(Theme.EASE).setUpdateListener { behind.invalidate() }.start()
    }
    fun dismiss(toRight: Boolean) {
        if (openRow == this) openRow = null
        content.animate().translationX(if (toRight) width.toFloat() else -width.toFloat()).alpha(0f).setDuration(Theme.FAST + 40).setInterpolator(Theme.EASE)
            .setUpdateListener { behind.invalidate() }.withEndAction { onDismiss() }.start()
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; swiping = false; start = content.translationX
                if (openRow != null && openRow != this) openRow?.close()
                // An open row takes the whole tap: on a revealed button it acts, on the card it just closes.
                if (content.translationX < -1f) return true
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop * 2 && abs(e.x - downX) > abs(e.y - downY) * 1.5f) { swiping = true; parent.requestDisallowInterceptTouchEvent(true); return true }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (vt == null) vt = VelocityTracker.obtain(); vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; start = content.translationX }
            MotionEvent.ACTION_MOVE -> {
                if (!swiping && abs(e.x - downX) > slop) swiping = true
                if (swiping) {
                    var t = start + (e.x - downX)
                    if (!clearable) t = t.coerceIn(-reveal * 1.3f, 0f)
                    content.translationX = t
                    if (t > 0) content.alpha = 1f - (t / width).coerceAtMost(0.7f) else content.alpha = 1f
                    behind.invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.computeCurrentVelocity(1000); val v = vt?.xVelocity ?: 0f; vt?.recycle(); vt = null
                val t = content.translationX
                if (!swiping && e.actionMasked == MotionEvent.ACTION_UP) {
                    when (behind.hit(e.x, e.y)) { 0 -> { onSnooze(this); close() }; 1 -> { close(); onSettings() }; else -> close() }
                } else when {
                    clearable && (t > width * 0.35f || v > Theme.dp(1400)) -> dismiss(true)
                    clearable && (t < -width * 0.55f || v < -Theme.dp(2200)) -> dismiss(false)
                    t < -reveal * 0.5f || v < -Theme.dp(700) -> open()
                    else -> close()
                }
                content.alpha = if (content.translationX > 0 && clearable) content.alpha else 1f
                swiping = false
            }
        }
        return true
    }
}

/** Empty notifications: a calm check mark instead of a lone line of text. */
class CaughtUp(ctx: Context) : View(ctx) {
    private val p = Theme.p
    private val t1 = Theme.text(p.text1, 16f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
    private val t2 = Theme.text(p.text3, 13f).apply { textAlign = Paint.Align.CENTER }
    init { contentDescription = "You're all caught up" }
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = Theme.dp(44)
        c.drawCircle(cx, cy, Theme.dp(30), Theme.fill(p.surface))
        c.drawCircle(cx, cy, Theme.dp(20), Theme.fill(p.accentSoft))
        Glyphs.draw(c, Glyphs.CHECK, cx, cy, Theme.dp(20), p.accent)
        c.drawText("You're all caught up", cx, cy + Theme.dp(58), t1)
        c.drawText("New notifications will show here", cx, cy + Theme.dp(80), t2)
    }
}
