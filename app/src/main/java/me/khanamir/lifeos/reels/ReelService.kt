package me.khanamir.lifeos.reels

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme

/**
 * Reel counter. While Instagram, YouTube, Facebook or another short-video app is open, each swipe to the next
 * full-screen video counts as one reel, and a small pill with the brain and today's count floats at the top.
 *
 * How a reel is recognised (no text is read): a scroll event from a vertical pager that fills most of the screen
 * whose position moves to a new item, or (for apps that don't report positions) a full-screen vertical scroll of
 * at least half the screen. Swipes closer than 450 ms together count once; going back to an earlier reel doesn't count.
 */
class ReelService : AccessibilityService() {
    private var wm: WindowManager? = null
    private var pill: Pill? = null
    private var fg: String? = null
    private var lastIndex = -1; private var lastPkg = ""; private var lastAt = 0L
    private val screen = Rect(); private val box = Rect()

    override fun onServiceConnected() { wm = getSystemService(WindowManager::class.java); Theme.init(this) }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                fg = if (pkg in ReelStore.APPS) pkg else null
                if (fg == null) hidePill() else showPill()
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> if (pkg in ReelStore.APPS) onScroll(e, pkg)
        }
    }

    private fun onScroll(e: AccessibilityEvent, pkg: String) {
        // Only full-screen scrollers: the reel viewers. Feeds and lists are smaller or scroll in small steps.
        val src = try { e.source } catch (_: Exception) { null } ?: return
        try { src.getBoundsInScreen(box) } finally { try { src.recycle() } catch (_: Exception) {} }
        val dm = resources.displayMetrics; screen.set(0, 0, dm.widthPixels, dm.heightPixels)
        if (box.height() < screen.height() * 0.86f || box.width() < screen.width() * 0.9f) return
        val now = System.currentTimeMillis()
        val idx = if (e.toIndex >= 0) e.toIndex else e.fromIndex
        val moved = when {
            idx >= 0 && pkg == lastPkg && lastIndex >= 0 -> idx > lastIndex
            idx >= 0 -> { lastIndex = idx; lastPkg = pkg; false }
            else -> (android.os.Build.VERSION.SDK_INT >= 28 && e.scrollDeltaY > screen.height() / 2)
        }
        if (idx >= 0 && idx > lastIndex) lastIndex = idx
        if (idx >= 0 && idx < lastIndex) lastIndex = idx   // went back: no count, follow along
        if (!moved || now - lastAt < 450) return
        lastAt = now; lastPkg = pkg
        val n = ReelStore.add(this, pkg)
        fg = pkg; showPill(); pill?.update(n)
    }

    private fun showPill() {
        if (!Prefs.get(this).reelPill) return
        val w = wm ?: return
        if (pill == null) {
            val v = Pill(this); pill = v
            val lp = WindowManager.LayoutParams(Theme.dpi(92), Theme.dpi(40), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
            lp.gravity = Gravity.TOP or Gravity.END; lp.x = Theme.dpi(12); lp.y = Theme.dpi(56)
            try { w.addView(v, lp) } catch (_: Exception) { pill = null; return }
        }
        pill?.update(ReelStore.today(this))
    }
    private fun hidePill() { pill?.let { try { wm?.removeView(it) } catch (_: Exception) {} }; pill = null }
    override fun onInterrupt() {}
    override fun onDestroy() { hidePill(); super.onDestroy() }

    /** The floating counter: the brain and today's number on a dark pill; turns warm red past your daily limit. */
    private class Pill(ctx: Context) : View(ctx) {
        private var n = 0; private val start = System.nanoTime(); private var bumpAt = 0L
        private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        private val limit get() = Prefs.get(context).reelLimit
        fun update(count: Int) { if (count != n) bumpAt = System.nanoTime(); n = count; invalidate() }
        override fun onDraw(c: Canvas) {
            val t = (System.nanoTime() - start) / 1e9f; val w = width.toFloat(); val h = height.toFloat()
            val over = n >= limit
            pt.color = if (over) 0xF2C2412E.toInt() else 0xE61E1F25.toInt(); c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, pt)
            BrainArt.draw(c, h / 2 + Theme.dp(2), h / 2, h * 0.36f, ReelStore.tiredness(n, limit), t)
            val b = ((System.nanoTime() - bumpAt) / 1e9f / 0.3f).coerceIn(0f, 1f); val sc = 1f + 0.25f * (1 - b)
            pt.color = 0xFFFFFFFF.toInt(); pt.textSize = Theme.sp(15f) * sc; pt.typeface = me.khanamir.lifeos.theme.Type.semibold; pt.textAlign = Paint.Align.CENTER
            c.drawText("$n", h + (w - h) / 2 - Theme.dp(4), h / 2 + pt.textSize * 0.36f, pt)
            postInvalidateDelayed(if (b < 1f) 16 else 200)
        }
    }
}
