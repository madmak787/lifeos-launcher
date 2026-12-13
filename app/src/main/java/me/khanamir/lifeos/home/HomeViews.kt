package me.khanamir.lifeos.home

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.OverScroller
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Ui
import kotlin.math.abs

/** App icon + label + notification count. */
class AppIconView(ctx: Context, var entry: AppEntry, private val showLabel: Boolean) : View(ctx) {
    var count = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    var marked = false
        set(v) { field = v; invalidate() }
    private val labelP = Fx.label(Ui.T1, 10f).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.06f }
    private val badgeP = Ui.text(Ui.T1, 10f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.CENTER }

    init {
        isClickable = true; isLongClickable = true; isFocusable = true
        contentDescription = entry.label
    }

    override fun onDraw(c: Canvas) {
        val p = Prefs.get(context)
        val size = Ui.dpi(p.iconSize).coerceAtMost(width - Ui.dpi(8)).coerceAtLeast(Ui.dpi(24))
        val labelH = if (showLabel) Ui.dp(20) else 0f
        val top = ((height - size - labelH) / 2f).coerceAtLeast(0f)
        val left = (width - size) / 2f
        val bmp = AppRepository.get(context).icon(entry, size)
        c.drawBitmap(bmp, left, top, null)
        if (marked || isPressed) Ui.brackets(c, RectF(left - Ui.dp(4), top - Ui.dp(4), left + size + Ui.dp(4), top + size + Ui.dp(4)), Ui.accent, 6f, 2f)
        if (showLabel) {
            var t = entry.label.uppercase()
            val max = width - Ui.dp(4)
            if (labelP.measureText(t) > max) {
                val n = labelP.breakText(t, true, max - labelP.measureText("…"), null)
                t = t.take(n.coerceAtLeast(1)) + "…"
            }
            c.drawText(t, width / 2f, top + size + Ui.dp(16), labelP)
        }
        if (count > 0 && p.showBadges) {
            val s = if (count > 99) "99+" else count.toString()
            val w = badgeP.measureText(s) + Ui.dp(8)
            val h = Ui.dp(16)
            val r = RectF(left + size - w * 0.7f, top - h * 0.3f, left + size - w * 0.7f + w, top - h * 0.3f + h)
            Ui.panel(c, r, Ui.dp(4), Ui.S3, Ui.HAIR_STRONG)
            val f = badgeP.fontMetrics
            c.drawText(s, r.centerX(), r.centerY() - (f.ascent + f.descent) / 2f, badgeP)
        }
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()
        animate().scaleX(if (pressed) 0.95f else 1f).scaleY(if (pressed) 0.95f else 1f)
            .setDuration(Ui.FAST).setInterpolator(Ui.EASE).start()
    }
}

/** Grid of cells holding apps and widgets. */
class CellGrid(ctx: Context, val page: Int, val callbacks: Callbacks) : ViewGroup(ctx) {
    interface Callbacks {
        fun onEmptyLongPress(page: Int, cx: Int, cy: Int)
        fun onEmptyTap(page: Int, cx: Int, cy: Int)
        fun onDoubleTap()
        fun isEditing(): Boolean
    }

    class LP(val item: Item) : ViewGroup.LayoutParams(0, 0)

    var cols = 4; var rows = 7
    val cellW get() = (width - paddingLeft - paddingRight).toFloat() / cols
    val cellH get() = (height - paddingTop - paddingBottom).toFloat() / rows
    var highlight: Item? = null

    private val dot = Ui.fill(Ui.HAIR_STRONG)

    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { cell(e)?.let { callbacks.onEmptyTap(page, it.first, it.second) }; return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { callbacks.onDoubleTap(); return true }
        override fun onLongPress(e: MotionEvent) {
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            val c = cell(e) ?: (0 to 0); callbacks.onEmptyLongPress(page, c.first, c.second)
        }
    })

    init { setWillNotDraw(false); clipChildren = false; clipToPadding = false }

    private fun cell(e: MotionEvent): Pair<Int, Int>? {
        val x = ((e.x - paddingLeft) / cellW).toInt(); val y = ((e.y - paddingTop) / cellH).toInt()
        return if (x in 0 until cols && y in 0 until rows) x to y else null
    }

    fun add(v: View, item: Item) { addView(v, LP(item)) }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec); val h = MeasureSpec.getSize(hSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight).toFloat() / cols
        val ch = (h - paddingTop - paddingBottom).toFloat() / rows
        for (i in 0 until childCount) {
            val v = getChildAt(i); val it = (v.layoutParams as LP).item
            v.measure(MeasureSpec.makeMeasureSpec((cw * it.w).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((ch * it.h).toInt(), MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val v = getChildAt(i); val it = (v.layoutParams as LP).item
            val x = (paddingLeft + cellW * it.x).toInt(); val y = (paddingTop + cellH * it.y).toInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
    }

    override fun onDraw(c: Canvas) {
        if (!callbacks.isEditing()) return
        // Cell corner marks while editing: shows the grid without boxing everything in.
        for (x in 0..cols) for (y in 0..rows) {
            c.drawCircle(paddingLeft + cellW * x, paddingTop + cellH * y, Ui.dp(1.5f), dot)
        }
        highlight?.let {
            val r = RectF(paddingLeft + cellW * it.x, paddingTop + cellH * it.y,
                paddingLeft + cellW * (it.x + it.w), paddingTop + cellH * (it.y + it.h))
            Ui.brackets(c, r, Ui.accent, 10f)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean { gd.onTouchEvent(e); return true }
}

/** Horizontal pager with snapping. Vertical gestures are left to the parent. */
class PagedView(ctx: Context) : ViewGroup(ctx) {
    var current = 0
        private set
    var onPageChanged: ((Int) -> Unit)? = null
    var onScroll: ((Int) -> Unit)? = null
    override fun onScrollChanged(l: Int, t: Int, ol: Int, ot: Int) { super.onScrollChanged(l, t, ol, ot); onScroll?.invoke(l) }
    private val scroller = OverScroller(ctx, Ui.EASE)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val minFling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity * 4
    private var downX = 0f; private var downY = 0f; private var lastX = 0f
    private var dragging = false
    private var vt: VelocityTracker? = null

    override fun onMeasure(w: Int, h: Int) {
        val W = MeasureSpec.getSize(w); val H = MeasureSpec.getSize(h)
        setMeasuredDimension(W, H)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(W, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(H, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) getChildAt(i).layout(i * width, 0, (i + 1) * width, height)
        if (!scroller.isFinished || dragging) return
        scrollTo(current.coerceIn(0, (childCount - 1).coerceAtLeast(0)) * width, 0)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; dragging = false
                if (!scroller.isFinished) { scroller.abortAnimation(); dragging = true }
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dx = abs(e.x - downX); val dy = abs(e.y - downY)
                if (childCount > 1 && dx > slop && dx > dy * 1.2f) { dragging = true; lastX = e.x; parent.requestDisallowInterceptTouchEvent(true) }
            }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (vt == null) vt = VelocityTracker.obtain()
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; lastX = e.x; return true }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop) dragging = true
                if (dragging) {
                    val max = (childCount - 1) * width
                    var nx = scrollX + (lastX - e.x).toInt()
                    if (nx < 0 || nx > max) nx = scrollX + ((lastX - e.x) / 3).toInt()
                    scrollTo(nx, 0)
                }
                lastX = e.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.computeCurrentVelocity(1000)
                val v = vt?.xVelocity ?: 0f
                var target = Math.round(scrollX.toFloat() / width.coerceAtLeast(1))
                if (abs(v) > minFling) target = if (v < 0) current + 1 else current - 1
                snapTo(target)
                vt?.recycle(); vt = null; dragging = false
            }
        }
        return true
    }

    fun snapTo(page: Int, animate: Boolean = true) {
        val p = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val changed = p != current
        current = p
        val dx = p * width - scrollX
        if (animate && width > 0) {
            scroller.startScroll(scrollX, 0, dx, 0, Ui.ENTER.toInt() + 80)
            postInvalidateOnAnimation()
        } else scrollTo(p * width, 0)
        if (changed) onPageChanged?.invoke(p)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) { scrollTo(scroller.currX, 0); postInvalidateOnAnimation() }
    }
}

/** Wraps a hosted Android widget so a long press opens our edit sheet. */
class HostedFrame(ctx: Context, val hostView: AppWidgetHostView, private val onLong: () -> Unit) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f; private var downY = 0f
    private var fired = false
    private val longPress = Runnable { fired = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong() }

    init {
        val m = Ui.dpi(4)
        addView(hostView, LayoutParams(-1, -1).apply { setMargins(m, m, m, m) })
    }

    @Suppress("DEPRECATION")
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val wd = ((w - Ui.dpi(8)) / Ui.density).toInt(); val hd = ((h - Ui.dpi(8)) / Ui.density).toInt()
        if (wd > 0 && hd > 0) try { hostView.updateAppWidgetSize(null, wd, hd, wd, hd) } catch (_: Exception) {}
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { fired = false; downX = e.x; downY = e.y; postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong()) }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return fired
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) fired = false
        return true
    }
}

/** Header: glowing [ LIFE.OS ] wordmark, tagline, live readout and a day-progress line. */
class HudHeader(ctx: Context) : View(ctx) {
    var right: String = ""
        set(v) { if (v != field) { field = v; invalidate() } }
    private val mark = Fx.glowText(Ui.T1, 17f, Fonts.displayBold, 10f, 0.06f)
    private val tagP = Fx.label(Ui.T3, 8f).apply { letterSpacing = 0.3f }
    private val meta = Fx.glowText(Ui.T2, 12f, Fonts.mono, 0f).apply { textAlign = Paint.Align.RIGHT; fontFeatureSettings = "'tnum' 1" }
    private val clock = Fx.glowText(Ui.accent, 14f, Fonts.display, 8f).apply { textAlign = Paint.Align.RIGHT; fontFeatureSettings = "'tnum' 1" }
    private val frame: (Long) -> Unit = { invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Fx.subscribe(frame) }
    override fun onDetachedFromWindow() { Fx.unsubscribe(frame); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cy = height / 2f - Ui.dp(4)
        val word = "LIFE.OS"
        val f = mark.fontMetrics
        val x = paddingLeft + Ui.dp(12)
        c.drawText(word, x, cy - (f.ascent + f.descent) / 2f, mark)
        val w = mark.measureText(word)
        Ui.brackets(c, RectF(paddingLeft.toFloat(), cy - Ui.dp(15), x + w + Ui.dp(12), cy + Ui.dp(15)), Ui.accent, 6f, 1.5f)
        c.drawText("THE ARCHITECTURE OF SUCCESS", paddingLeft.toFloat(), cy + Ui.dp(28), tagP)
        val now = java.time.LocalTime.now()
        val hhmmss = String.format(java.util.Locale.US, "%02d:%02d:%02d", now.hour, now.minute, now.second)
        val rx = (width - paddingRight).toFloat()
        c.drawText(hhmmss, rx, cy + Ui.dp(2), clock)
        c.drawText(right, rx, cy + Ui.dp(20), meta)
        // day progress line under the header
        val dayP = now.toSecondOfDay() / 86400f
        val ly = height - Ui.dp(2)
        c.drawLine(paddingLeft.toFloat(), ly, rx, ly, Ui.stroke(Ui.withAlpha(Ui.accent, 0.15f), 1f))
        c.drawLine(paddingLeft.toFloat(), ly, paddingLeft + (rx - paddingLeft) * dayP, ly, Fx.glowStroke(Ui.accent, 1.5f, 5f))
    }
}

/** Page position as glowing segments plus 01 / 03. */
class PageIndicator(ctx: Context) : View(ctx) {
    var page = 0; set(v) { field = v; invalidate() }
    var count = 1; set(v) { field = v; invalidate() }
    private val cur = Fx.glowText(Ui.accent, 11f, Fonts.monoMedium, 6f).apply { fontFeatureSettings = "'tnum' 1" }
    private val rest = Ui.text(Ui.T3, 11f, Fonts.mono, tabular = true)

    override fun onDraw(c: Canvas) {
        if (count <= 1) return
        val segW = Ui.dp(18); val gap = Ui.dp(6)
        val total = count * segW + (count - 1) * gap
        var x = (width - total) / 2f
        val y = height / 2f
        for (i in 0 until count) {
            val p = if (i == page) Fx.glowStroke(Ui.accent, 2.5f, 6f) else Ui.stroke(Ui.withAlpha(Ui.accent, 0.25f), 2f)
            c.drawLine(x, y, x + segW, y, p); x += segW + gap
        }
        val a = String.format("%02d", page + 1); val b = " / " + String.format("%02d", count)
        val f = cur.fontMetrics
        val tx = (width + total) / 2f + Ui.dp(12)
        c.drawText(a, tx, y - (f.ascent + f.descent) / 2f, cur)
        c.drawText(b, tx + cur.measureText(a), y - (f.ascent + f.descent) / 2f, rest)
    }
}

/** Dock: glowing rail with a holographic pad under each icon. */
class DockView(ctx: Context) : ViewGroup(ctx) {
    private val rail = Fx.glowStroke(Ui.withAlpha(Ui.accent, 0.5f), 1f, 5f)
    private val frame: (Long) -> Unit = { invalidate() }
    init { setWillNotDraw(false) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Fx.subscribe(frame) }
    override fun onDetachedFromWindow() { Fx.unsubscribe(frame); super.onDetachedFromWindow() }
    override fun onMeasure(w: Int, h: Int) {
        val W = MeasureSpec.getSize(w); val H = MeasureSpec.getSize(h)
        setMeasuredDimension(W, H)
        val n = childCount.coerceAtLeast(1)
        val cw = (W - paddingLeft - paddingRight) / n
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(H - Ui.dpi(16), MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val n = childCount.coerceAtLeast(1)
        val cw = (width - paddingLeft - paddingRight) / n
        for (i in 0 until childCount) { val x = paddingLeft + i * cw; getChildAt(i).layout(x, Ui.dpi(6), x + cw, height - Ui.dpi(10)) }
    }
    override fun onDraw(c: Canvas) {
        val l = paddingLeft.toFloat(); val r = (width - paddingRight).toFloat()
        c.drawLine(l + Ui.dp(24), 0.5f, r - Ui.dp(24), 0.5f, rail)
        c.drawLine(l, 0.5f, l + Ui.dp(12), 0.5f, rail); c.drawLine(r - Ui.dp(12), 0.5f, r, 0.5f, rail)
        val n = childCount.coerceAtLeast(1)
        val cw = (r - l) / n
        val t = if (Fx.animate) Fx.t else 0f
        for (i in 0 until childCount) {
            val cx = l + cw * i + cw / 2f
            val py = height - Ui.dp(12)
            val pulse = 0.55f + 0.25f * kotlin.math.sin(t * 2f + i)
            val pad = RectF(cx - Ui.dp(30), py - Ui.dp(5), cx + Ui.dp(30), py + Ui.dp(5))
            c.drawOval(pad, Fx.glowStroke(Ui.withAlpha(Ui.accent, pulse), 1.2f, 8f))
            c.drawOval(RectF(cx - Ui.dp(18), py - Ui.dp(2.5f), cx + Ui.dp(18), py + Ui.dp(2.5f)), Fx.glowFill(Ui.withAlpha(Ui.accent, pulse * 0.5f), 6f))
        }
    }
}

/** Holographic reveal: content is uncovered top-down behind a bright scan line. */
class ScanReveal(private val v: View) {
    var progress = 1f
        private set
    fun start() {
        progress = 0f
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (Fx.animate) 420 else 0
            interpolator = Ui.EASE
            addUpdateListener { progress = it.animatedValue as Float; v.invalidate() }
            start()
        }
    }
    /** Call around super.dispatchDraw. Returns the save count to restore, or -1. */
    fun before(c: Canvas): Int {
        if (progress >= 1f) return -1
        val sc = c.save(); c.clipRect(0f, 0f, v.width.toFloat(), v.height * progress + Ui.dp(2)); return sc
    }
    fun after(c: Canvas, sc: Int) {
        if (sc < 0) return
        c.restoreToCount(sc)
        val y = v.height * progress
        c.drawLine(0f, y, v.width.toFloat(), y, Fx.glowStroke(Ui.accent, 2f, 12f))
    }
}
