package me.khanamir.lifeos.feed

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs

/**
 * ScrollView with pull-to-refresh: at the very top, a downward drag (clearly more vertical than sideways,
 * so the hero carousel and swipe-back still work) pulls the content down; letting go past the mark refreshes.
 */
class PullScroll(ctx: Context) : ScrollView(ctx) {
    var onPull: (() -> Unit)? = null
    /** 0..1.6 while pulling; -1 when let go without refreshing; -2 when a refresh starts. */
    var onProgress: ((Float) -> Unit)? = null
    var pullable: () -> Boolean = { true }
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val full = Theme.dp(72)
    private var x0 = 0f; private var y0 = 0f; private var pulling = false; private var pull = 0f; private var tracking = false

    private fun startsPull(e: MotionEvent): Boolean {
        val dy = e.y - y0; val dx = abs(e.x - x0)
        return tracking && pullable() && scrollY == 0 && dy > slop && dy > dx * 1.5f
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; pulling = false; tracking = scrollY == 0 }
            MotionEvent.ACTION_MOVE -> if (!pulling && startsPull(e)) { pulling = true; y0 = e.y; parent?.requestDisallowInterceptTouchEvent(true); return true }
        }
        return pulling || super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!pulling) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; tracking = scrollY == 0 }
                MotionEvent.ACTION_MOVE -> if (startsPull(e)) { pulling = true; y0 = e.y; parent?.requestDisallowInterceptTouchEvent(true); return true }
            }
            return super.onTouchEvent(e)
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                pull = ((e.y - y0) * 0.5f).coerceIn(0f, full * 1.6f)
                getChildAt(0)?.translationY = pull
                onProgress?.invoke(pull / full)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val go = e.actionMasked == MotionEvent.ACTION_UP && pull >= full
                pulling = false; tracking = false; pull = 0f
                getChildAt(0)?.animate()?.translationY(0f)?.setDuration(Theme.FAST.toLong() + 80)?.setInterpolator(Theme.EASE)?.start()
                onProgress?.invoke(if (go) -2f else -1f)
                if (go) { performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); onPull?.invoke() }
            }
        }
        return true
    }
}

/** The pull indicator: an arc that fills as you pull, then spins while the refresh runs. */
class PullDot(ctx: Context) : View(ctx) {
    var progress = -1f
        set(v) { field = v; update() }
    var spinning = false
        set(v) { field = v; update() }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(2.5f); strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    init { visibility = INVISIBLE; elevation = Theme.dp(4) }

    private fun update() {
        val show = spinning || progress > 0f
        visibility = if (show) VISIBLE else INVISIBLE
        val pr = if (spinning) 1f else progress.coerceIn(0f, 1f)
        alpha = pr; scaleX = 0.6f + 0.4f * pr; scaleY = scaleX
        translationY = if (spinning) Theme.dp(8) else (progress.coerceIn(0f, 1.6f) * Theme.dp(28))
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val p = Theme.p; val cx = width / 2f; val cy = height / 2f; val r = Theme.dp(18)
        c.drawCircle(cx, cy, r, Theme.fill(p.surface2))
        arc.color = p.accent
        val k = r * 0.52f; box.set(cx - k, cy - k, cx + k, cy + k)
        if (spinning) {
            val a = (SystemClock.uptimeMillis() % 900L) / 900f * 360f
            c.drawArc(box, a, 270f, false, arc); postInvalidateOnAnimation()
        } else c.drawArc(box, -90f, progress.coerceIn(0f, 1f) * 330f, false, arc)
    }
}
