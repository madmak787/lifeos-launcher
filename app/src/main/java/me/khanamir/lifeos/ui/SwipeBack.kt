package me.khanamir.lifeos.ui

import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs
import kotlin.math.sign

/**
 * One swipe-to-close behaviour for every full-screen panel (App Library, Media, Discover, reader, job view).
 * Call [dispatch] from the panel's dispatchTouchEvent. It:
 *  - follows the finger 1:1 and closes on a short drag (20% of the width) or a quick flick;
 *  - takes the gesture even if it started on a list or a button (children get a cancel);
 *  - steps aside when what's under the finger can itself scroll that way (carousels, chips),
 *    and on web pages only takes swipes that start near the edge.
 * dir = +1 closes with a swipe to the right, -1 to the left. onOpposite (optional) fires on a swipe the other way.
 */
class SwipeBack(private val v: View, private val dir: Int, private val onClose: () -> Unit, private val onOpposite: (() -> Unit)? = null) {
    companion object {
        /**
         * Views that drag sideways themselves (seek bars, split bars). Kept in a weak set, not a view tag:
         * Android only accepts tag keys declared in the app's resources and throws for any other number.
         */
        private val excluded: MutableSet<View> = java.util.Collections.newSetFromMap(java.util.WeakHashMap())
        fun exclude(view: View) { excluded.add(view) }
        internal fun isExcluded(view: View) = view in excluded
    }
    private var downX = 0f; private var downY = 0f; private var startX = 0f
    private var state = 0          // 0 undecided, 1 closing, -1 opposite, 2 not ours
    private var vt: VelocityTracker? = null
    private val touch = Theme.dp(10)
    var enabled: () -> Boolean = { true }

    fun dispatch(e: MotionEvent, sup: (MotionEvent) -> Boolean): Boolean {
        if (!enabled()) return sup(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; startX = e.x; state = 0
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
                return sup(e)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (state == 0) state = 2
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dx = e.rawX - downX; val dy = e.rawY - downY
                if (state == 0) {
                    if (abs(dy) > touch && abs(dy) > abs(dx)) state = 2
                    else if (abs(dx) > touch && abs(dx) > abs(dy) * 1.2f) {
                        val way = sign(dx).toInt()
                        state = when {
                            blockedByChild(e.x, e.y, -way) -> 2
                            way == dir -> 1
                            way == -dir && onOpposite != null -> -1
                            else -> 2
                        }
                        if (state == 1 || state == -1) {
                            val c = MotionEvent.obtain(e); c.action = MotionEvent.ACTION_CANCEL; sup(c); c.recycle()
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            downX = e.rawX - sign(dx) * touch   // no jump: start following from here
                        }
                    }
                }
                if (state == 1) { v.translationX = if (dir > 0) (e.rawX - downX).coerceAtLeast(0f) else (e.rawX - downX).coerceAtMost(0f); return true }
                if (state == -1) { v.translationX = (e.rawX - downX) / 3f; return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.addMovement(e); vt?.computeCurrentVelocity(1000); val vx = vt?.xVelocity ?: 0f
                vt?.recycle(); vt = null
                val s = state; state = 0
                if (s == 1) {
                    val far = abs(v.translationX) > v.width * 0.2f
                    val fling = vx * dir > Theme.dp(700)
                    val back = vx * dir < -Theme.dp(500)
                    if (e.actionMasked == MotionEvent.ACTION_UP && (far || fling) && !back) onClose()
                    else v.animate().translationX(0f).setDuration(200).setInterpolator(Theme.EASE).start()
                    return true
                }
                if (s == -1) {
                    val go = e.actionMasked == MotionEvent.ACTION_UP && (abs(e.rawX - downX) > Theme.dp(60) || abs(vx) > Theme.dp(700))
                    v.animate().translationX(0f).setDuration(180).setInterpolator(Theme.EASE).start()
                    if (go) onOpposite?.invoke()
                    return true
                }
            }
        }
        return if (state == 1 || state == -1) true else sup(e)
    }

    /** True if a child under (x, y) can scroll horizontally in [direction], or it's a web page and the swipe began away from the edge. */
    private fun blockedByChild(x: Float, y: Float, direction: Int): Boolean {
        val group = v as? ViewGroup ?: return false
        val r = Rect(); val loc = IntArray(2); val me = IntArray(2); v.getLocationOnScreen(me)
        fun walk(g: ViewGroup): Boolean {
            for (i in g.childCount - 1 downTo 0) {
                val c = g.getChildAt(i)
                if (c.visibility != View.VISIBLE || c.alpha < 0.05f) continue
                c.getLocationOnScreen(loc); r.set(loc[0] - me[0], loc[1] - me[1], loc[0] - me[0] + c.width, loc[1] - me[1] + c.height)
                if (!r.contains(x.toInt(), y.toInt())) continue
                if (isExcluded(c)) return true
                if (c is WebView) { val edge = Theme.dp(36); return !(startX < edge || startX > v.width - edge) || c.canScrollHorizontally(direction) }
                if (c.canScrollHorizontally(direction)) return true
                if (c is ViewGroup && walk(c)) return true
            }
            return false
        }
        return walk(group)
    }
}
