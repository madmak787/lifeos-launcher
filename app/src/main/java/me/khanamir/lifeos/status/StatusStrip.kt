package me.khanamir.lifeos.status

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.feed.Signal
import me.khanamir.lifeos.feed.Live
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * LIFE.OS status bar, shown when Android's own bar is hidden: time, notification app icons,
 * network type, battery. Pull it down to open the system shade.
 * Network state uses ACCESS_NETWORK_STATE (normal permission); it reads only the connection type.
 */
class StatusStrip(ctx: Context, private val onPull: () -> Unit, private val onLive: (Signal) -> Unit = {}) : View(ctx) {
    // Live pill in the middle: a call, ringing alarm or running timer, so you can get back to it from the home screen
    // (with Android's own status bar hidden, its call chip isn't there).
    private val pillR = android.graphics.RectF(); private var pillFor: Signal? = null
    private val pillT = Theme.text(0xFF000000.toInt(), 13f, Type.semibold, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val pillBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val batR = android.graphics.RectF(); private val batFill = android.graphics.RectF()
    private val batStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(1.3f) }
    private val batNum = Theme.text(0xFFFFFFFF.toInt(), 9.5f, Type.semibold, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private fun clock(ms: Long): String { val t = (ms / 1000).coerceAtLeast(0); val h = t / 3600; val m = t / 60 % 60; val sec = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec) }
    private val fg = 0xFFFFFFFF.toInt()
    private val tp = Theme.text(fg, 14f, Type.semibold, tabular = true).apply { setShadowLayer(Theme.dp(2), 0f, 0f, 0x80000000.toInt()) }
    private val bp = Theme.text(fg, 13f, Type.medium, tabular = true).apply { textAlign = Paint.Align.RIGHT; setShadowLayer(Theme.dp(2), 0f, 0f, 0x80000000.toInt()) }
    private var battery = -1; private var charging = false
    private var wifi = false; private var cell = false
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var downY = 0f

    private val batt = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            battery = if (l >= 0) l * 100 / s.coerceAtLeast(1) else -1
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            invalidate()
        }
    }
    private val tick = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = invalidate() }
    private val net = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) { main.post { readNet() } }
        override fun onLost(n: Network) { main.post { readNet() } }
    }
    private val sig: () -> Unit = { invalidate() }

    private fun readNet() {
        val caps = try { cm?.getNetworkCapabilities(cm.activeNetwork) } catch (e: Exception) { null }
        wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        cell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        invalidate()
    }

    // Battery buddy: a character beside the battery that reacts to it (resting when low, waving or lively while
    // charging, otherwise idling). Decoded small, only while the bar is on screen.
    private var buddy: android.graphics.drawable.Drawable? = null; private var buddyKey = ""
    private fun buddyClip(id: String): String {
        val low = battery in 0..15 && !charging
        val res = resources; val pkg = context.packageName
        fun has(n: String) = res.getIdentifier("pal_${id}_$n", "raw", pkg) != 0
        return when { low && has("sit") -> "sit"; charging && has("wave") -> "wave"; charging && has("run") -> "run"; else -> "idle" }
    }
    private fun loadBuddy() {
        val id = me.khanamir.lifeos.data.Prefs.get(context).statusBuddy
        if (id.isBlank() || id.startsWith("peek:")) { (buddy as? android.graphics.drawable.AnimatedImageDrawable)?.stop(); buddy = null; buddyKey = ""; return }
        val clip = buddyClip(id); val key = "$id/$clip"
        if (key == buddyKey) return
        val rid = resources.getIdentifier("pal_${id}_$clip", "raw", context.packageName); if (rid == 0) return
        (buddy as? android.graphics.drawable.AnimatedImageDrawable)?.stop()
        buddy = try {
            val px = (height.takeIf { it > 0 } ?: Theme.dpi(32)) * 2
            android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(resources, rid)) { d, _, _ -> d.setTargetSize(px, px) }
                .also { d -> (d as? android.graphics.drawable.AnimatedImageDrawable)?.let { it.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE; it.callback = this; it.start() } }
        } catch (e: Exception) { null }
        buddyKey = key
    }
    override fun verifyDrawable(who: android.graphics.drawable.Drawable) = who === buddy || super.verifyDrawable(who)
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        (buddy as? android.graphics.drawable.AnimatedImageDrawable)?.let { if (isVisible) it.start() else it.stop() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.registerReceiver(batt, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val f = IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(tick, f, Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(tick, f)
        try { cm?.registerDefaultNetworkCallback(net) } catch (_: Exception) {}
        SignalService.addListener(sig)
        readNet()
    }

    override fun onDetachedFromWindow() {
        try { context.unregisterReceiver(batt); context.unregisterReceiver(tick) } catch (_: Exception) {}
        try { cm?.unregisterNetworkCallback(net) } catch (_: Exception) {}
        SignalService.removeListener(sig)
        (buddy as? android.graphics.drawable.AnimatedImageDrawable)?.stop(); buddy = null; buddyKey = ""
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val cy = height / 2f
        val lv = SignalService.live(); pillFor = lv
        if (lv != null) {   // where the pill goes, so the app icons can stop before it
            val w0 = (pillT.measureText(lv.title) + Theme.dp(110)).coerceAtMost(width * 0.42f + Theme.dp(26))
            pillR.set(width / 2f - w0 / 2, 0f, width / 2f + w0 / 2, height.toFloat())
        }
        val time = LocalTime.now().format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"))
        val f = tp.fontMetrics
        var x = paddingLeft.toFloat()
        c.drawText(time, x, cy - (f.ascent + f.descent) / 2, tp)
        x += tp.measureText(time) + Theme.dp(10)
        // notification app icons (up to 4)
        val repo = AppRepository.get(context)
        SignalService.signals.map { it.pkg }.distinct().take(4).forEach { pkg ->
            repo.findByPackage(pkg)?.let { e ->
                val s = Theme.dpi(14)
                if (lv != null && x + s > pillR.left - Theme.dp(6)) return@forEach   // leave room for the live pill
                val bmp = repo.icon(e, s)
                c.drawBitmap(bmp, x, cy - s / 2f, null); x += s + Theme.dp(6)
            }
        }
        // Live pill.
        if (lv != null) {
            val now = System.currentTimeMillis()
            val label = when (lv.live) {
                Live.CALL_IN -> "Incoming · " + lv.title.ifBlank { "call" }
                Live.ALARM -> "Alarm · " + lv.title.ifBlank { "ringing" }
                Live.CALL_ON -> lv.title.ifBlank { "Call" } + " · " + clock(now - (if (lv.chrono > 0) lv.chrono else lv.time))
                else -> if (lv.chrono > 0) clock(if (lv.countDown) lv.chrono - now else now - lv.chrono) else lv.title.ifBlank { "Timer" }
            }
            val ringing = lv.live == Live.CALL_IN || lv.live == Live.ALARM
            val col = when (lv.live) { Live.CALL_IN, Live.CALL_ON -> 0xFF2FBF71.toInt(); Live.ALARM -> 0xFFFFB020.toInt(); else -> Theme.p.accent }
            var text = label; val maxW = width * 0.42f
            if (pillT.measureText(text) > maxW) text = text.take(pillT.breakText(text, true, maxW - pillT.measureText("…"), null).coerceAtLeast(1)) + "…"
            val w = pillT.measureText(text) + Theme.dp(26); val ph = (height * 0.72f).coerceAtMost(Theme.dp(24))
            pillR.set(width / 2f - w / 2, cy - ph / 2, width / 2f + w / 2, cy + ph / 2)
            val pulse = if (ringing) 0.75f + 0.25f * kotlin.math.sin(android.os.SystemClock.uptimeMillis() / 160f) else 1f
            pillBg.color = Theme.withAlpha(col, pulse)
            c.drawRoundRect(pillR, ph / 2, ph / 2, pillBg)
            c.drawText(text, pillR.centerX(), cy - (pillT.fontMetrics.ascent + pillT.fontMetrics.descent) / 2, pillT)
            contentDescription = "$label. Tap to open"
            if (isShown) { if (ringing) postInvalidateDelayed(50) else postInvalidateDelayed(1000) }
        } else contentDescription = if (battery >= 0) "Battery $battery%" + (if (charging) ", charging" else "") else null
        var r = (width - paddingRight).toFloat()
        if (battery >= 0) {
            // Battery filled as far as the charge, with the percentage written inside it; a bolt while charging.
            if (charging) { Glyphs.draw(c, Glyphs.BOLT, r - Theme.dp(6), cy, Theme.dp(13), 0xFF3DBE6B.toInt()); r -= Theme.dp(14) }
            val bw = Theme.dp(30); val bh = Theme.dp(14)
            val peek = me.khanamir.lifeos.data.Prefs.get(context).statusBuddy.removePrefix("peek:").let { id -> if (me.khanamir.lifeos.data.Prefs.get(context).statusBuddy.startsWith("peek:")) Peekers.kind(id) else null }
            // A peeking buddy needs room above the battery for its head, so the battery sits a little lower.
            val by = if (peek != null) cy + minOf(Theme.dp(6), height * 0.16f) else cy
            batR.set(r - bw - Theme.dp(3), by - bh / 2, r - Theme.dp(3), by + bh / 2)
            val mood = when { charging -> 1; battery in 0..15 -> 2; else -> 0 }
            val tt = (System.nanoTime() % 3_600_000_000_000L) / 1e9f
            if (peek != null) {
                Peekers.behind(c, peek, batR, tt, mood)
                // The battery is solid when someone hides behind it.
                c.drawRoundRect(batR, Theme.dp(4), Theme.dp(4), Theme.fill(0xFF181A20.toInt()))
                if (isShown) postInvalidateDelayed(80)
            }
            batStroke.color = fg; c.drawRoundRect(batR, Theme.dp(4), Theme.dp(4), batStroke)
            c.drawRoundRect(batR.right + Theme.dp(1), by - Theme.dp(2.5f), batR.right + Theme.dp(3), by + Theme.dp(2.5f), Theme.dp(1), Theme.dp(1), Theme.fill(fg))
            val col = when { charging -> 0xFF3DBE6B.toInt(); battery <= 15 -> 0xFFE5484D.toInt(); else -> fg }
            val ins = Theme.dp(2)
            batFill.set(batR.left + ins, batR.top + ins, batR.left + ins + (batR.width() - ins * 2) * (battery.coerceIn(0, 100) / 100f), batR.bottom - ins)
            if (batFill.width() > 0.5f) c.drawRoundRect(batFill, Theme.dp(2.5f), Theme.dp(2.5f), Theme.fill(col))
            val t = "$battery"; val ty = by - (batNum.fontMetrics.ascent + batNum.fontMetrics.descent) / 2
            c.save(); c.clipRect(batFill); batNum.color = if (Theme.luminance(col) > 0.5) 0xFF101114.toInt() else 0xFFFFFFFF.toInt(); c.drawText(t, batR.centerX(), ty, batNum); c.restore()
            c.save(); c.clipRect(batFill.right, batR.top, batR.right, batR.bottom); batNum.color = fg; c.drawText(t, batR.centerX(), ty, batNum); c.restore()
            if (peek != null) Peekers.front(c, peek, batR, tt, mood)
            r = batR.left - Theme.dp(8)
            if (peek == null) loadBuddy()
            buddy?.let { d ->
                // The buddy stands just left of the battery, as tall as the bar.
                val sz = height.toFloat(); val l = r - sz + Theme.dp(4)
                d.setBounds(l.toInt(), 0, (l + sz).toInt(), height); d.draw(c)
                r = l - Theme.dp(4)
            }
        }
        if (wifi) { Glyphs.draw(c, Glyphs.WIFI, r - Theme.dp(9), cy, Theme.dp(16), fg); r -= Theme.dp(22) }
        if (cell) { Glyphs.draw(c, Glyphs.CELL, r - Theme.dp(9), cy, Theme.dp(16), fg) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> downY = e.y
            MotionEvent.ACTION_UP -> {
                val lv = pillFor
                val tap = e.y - downY <= Theme.dp(12) && e.eventTime - e.downTime < 400
                if (lv != null && tap && e.x >= pillR.left - Theme.dp(10) && e.x <= pillR.right + Theme.dp(10)) { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); onLive(lv) }
                else if (e.y - downY > Theme.dp(12) || e.eventTime - e.downTime < 250) onPull()
            }
        }
        return true
    }
}
