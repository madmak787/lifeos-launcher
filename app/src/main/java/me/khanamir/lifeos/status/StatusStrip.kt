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
class StatusStrip(ctx: Context, private val onPull: () -> Unit) : View(ctx) {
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
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val cy = height / 2f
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
                val bmp = repo.icon(e, s)
                c.drawBitmap(bmp, x, cy - s / 2f, null); x += s + Theme.dp(6)
            }
        }
        var r = (width - paddingRight).toFloat()
        if (battery >= 0) {
            val t = "$battery%"
            c.drawText(t, r, cy - (f.ascent + f.descent) / 2, bp); r -= bp.measureText(t) + Theme.dp(4)
            Glyphs.draw(c, if (charging) Glyphs.BOLT else Glyphs.BATTERY, r - Theme.dp(9), cy, Theme.dp(18), fg); r -= Theme.dp(24)
        }
        if (wifi) { Glyphs.draw(c, Glyphs.WIFI, r - Theme.dp(9), cy, Theme.dp(16), fg); r -= Theme.dp(22) }
        if (cell) { Glyphs.draw(c, Glyphs.CELL, r - Theme.dp(9), cy, Theme.dp(16), fg) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> downY = e.y
            MotionEvent.ACTION_UP -> if (e.y - downY > Theme.dp(12) || e.eventTime - e.downTime < 250) onPull()
        }
        return true
    }
}
