package me.khanamir.lifeos.status

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme

/**
 * Battery buddy over every app: your character sits in the status-bar row, just left of Android's own battery
 * icons (you set how far from the right edge). Android doesn't let apps draw *on* its status bar, so the buddy is a
 * small see-through window placed in that row; touches pass straight through it.
 *
 * To save battery it moves for a few seconds when something changes (screen on, plugged in or out, a new 10%)
 * and otherwise holds still. It hides when an app goes full screen (videos, games). Needs "Display over other apps".
 * Hosted by the notification listener, which Android keeps running.
 */
object BuddyOverlay {
    private var view: BuddyView? = null

    fun allowed(ctx: Context) = Settings.canDrawOverlays(ctx)

    /** Adds, updates or removes the buddy to match the settings. Safe to call often. */
    fun sync(ctx: Context) {
        val p = Prefs.get(ctx)
        val want = p.buddyEverywhere && p.statusBuddy.isNotBlank() && allowed(ctx)
        val wm = ctx.getSystemService(WindowManager::class.java) ?: return
        if (!want) { view?.let { v -> try { wm.removeView(v) } catch (_: Exception) {}; v.release() }; view = null; return }
        val v = view ?: BuddyView(ctx.applicationContext).also { view = it }
        val lp = params(ctx, p)
        try { if (v.parent == null) wm.addView(v, lp) else wm.updateViewLayout(v, lp) } catch (_: Exception) { view = null }
        v.reload()
    }

    private fun params(ctx: Context, p: Prefs): WindowManager.LayoutParams {
        val sb = statusBarHeight(ctx)
        val w = if (p.statusBuddy.startsWith("peek:")) (sb * 1.6f).toInt() else sb
        return WindowManager.LayoutParams(w, sb, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.END
            x = Theme.dpi(p.buddyOffset); y = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "LIFE.OS battery buddy"
        }
    }

    @Suppress("DiscouragedApi", "InternalInsetResource")
    private fun statusBarHeight(ctx: Context): Int {
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) ctx.resources.getDimensionPixelSize(id) else Theme.dpi(28)
    }

    private class BuddyView(ctx: Context) : View(ctx) {
        private var d: Drawable? = null; private var key = ""
        private var level = -1; private var charging = false
        private val stop = Runnable { (d as? AnimatedImageDrawable)?.stop() }
        private val batt = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == Intent.ACTION_SCREEN_ON) { wake(); return }
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                val changed = ch != charging || l / 10 != level / 10
                level = l; charging = ch
                if (changed) { reload(); wake() }
            }
        }
        init {
            val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(Intent.ACTION_SCREEN_ON) }
            context.registerReceiver(batt, f)
            // Hide while an app is full screen (status bar hidden).
            setOnApplyWindowInsetsListener { v, ins ->
                val showBar = if (Build.VERSION.SDK_INT >= 30) ins.isVisible(WindowInsets.Type.statusBars()) else true
                v.visibility = if (showBar) VISIBLE else INVISIBLE
                ins
            }
        }
        fun release() { try { context.unregisterReceiver(batt) } catch (_: Exception) {}; removeCallbacks(stop); (d as? AnimatedImageDrawable)?.stop(); d = null }

        private var peek: Peekers.Kind? = null
        private var animUntil = 0L
        fun reload() {
            val id = Prefs.get(context).statusBuddy; if (id.isBlank()) return
            // Peeking buddies are drawn, not decoded: Android's own battery icon covers their lower half.
            if (id.startsWith("peek:")) { peek = Peekers.kind(id.removePrefix("peek:")); (d as? AnimatedImageDrawable)?.stop(); d = null; key = id; wake(); return }
            peek = null
            val low = level in 0..15 && !charging
            fun has(n: String) = resources.getIdentifier("pal_${id}_$n", "raw", context.packageName) != 0
            val clip = when { low && has("sit") -> "sit"; charging && has("wave") -> "wave"; charging && has("run") -> "run"; else -> "idle" }
            val k = "$id/$clip"; if (k == key) return
            val rid = resources.getIdentifier("pal_${id}_$clip", "raw", context.packageName); if (rid == 0) return
            (d as? AnimatedImageDrawable)?.stop()
            d = try {
                val px = Theme.dpi(56)
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, rid)) { dec, _, _ -> dec.setTargetSize(px, px) }
                    .also { (it as? AnimatedImageDrawable)?.let { a -> a.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE; a.callback = this } }
            } catch (e: Exception) { null }
            key = k; wake()
        }
        /** Moves for a few seconds, then holds still to save battery. */
        fun wake() { (d as? AnimatedImageDrawable)?.start(); removeCallbacks(stop); postDelayed(stop, 6000); animUntil = System.currentTimeMillis() + 6000; invalidate() }
        override fun verifyDrawable(who: Drawable) = who === d || super.verifyDrawable(who)
        private val br = android.graphics.RectF()
        override fun onDraw(c: Canvas) {
            peek?.let { k ->
                // Where Android's battery icon sits in this window: centred, a little wider than tall.
                val bh = height * 0.42f; val bw = bh * 1.9f
                br.set(width / 2f - bw / 2, height / 2f - bh / 2 + height * 0.08f, width / 2f + bw / 2, height / 2f + bh / 2 + height * 0.08f)
                val mood = when { charging -> 1; level in 0..15 -> 2; else -> 0 }
                Peekers.behind(c, k, br, (System.nanoTime() % 3_600_000_000_000L) / 1e9f, mood)
                if (System.currentTimeMillis() < animUntil) postInvalidateDelayed(80)
                return
            }
            d?.let { it.setBounds(0, 0, width, height); it.draw(c) }
        }
    }
}
