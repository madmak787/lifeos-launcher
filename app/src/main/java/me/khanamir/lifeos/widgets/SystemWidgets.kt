package me.khanamir.lifeos.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Bundle
import android.provider.AlarmClock
import android.widget.RemoteViews
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.standby.StandbyView
import me.khanamir.lifeos.theme.Theme
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.min

/*
 * Real Android widgets, so LIFE.OS looks can live on any home screen, and on the lock screen of phones that
 * accept other apps' widgets there. They refresh every 30 minutes, when the weather updates, and when the
 * battery level changes while LIFE.OS is running.
 */
object SystemWidgets {
    /** Resource ids by name (the layouts are in res/layout). */
    fun res(ctx: Context, name: String, type: String) = ctx.resources.getIdentifier(name, type, ctx.packageName)

    fun refresh(ctx: Context) {
        try {
            val m = AppWidgetManager.getInstance(ctx)
            m.getAppWidgetIds(ComponentName(ctx, SysClockWidget::class.java)).takeIf { it.isNotEmpty() }?.let { SysClockWidget.update(ctx, m, it) }
            m.getAppWidgetIds(ComponentName(ctx, SysGlanceWidget::class.java)).takeIf { it.isNotEmpty() }?.let { SysGlanceWidget.update(ctx, m, it) }
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("sys widgets", e) }
    }

    fun battery(ctx: Context): Pair<Int, Boolean> {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val lvl = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        return lvl to (bm?.isCharging == true)
    }

    fun openApp(ctx: Context, i: Intent, code: Int): PendingIntent =
        PendingIntent.getActivity(ctx, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Listens for battery changes while LIFE.OS runs and refreshes the widgets when the level or charging changes. */
    private var lastBatt = -2; private var lastChg = false
    fun watchBattery(ctx: Context) {
        try {
            val f = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val r = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                    if (l != lastBatt || chg != lastChg) { lastBatt = l; lastChg = chg; refresh(c) }
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else ctx.registerReceiver(r, f)
        } catch (e: Exception) {}
    }
}

class SysClockWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = update(ctx, m, ids)
    companion object {
        fun update(ctx: Context, m: AppWidgetManager, ids: IntArray) {
            val alarm = StandbyView.nextAlarm(ctx)
            val (b, chg) = SystemWidgets.battery(ctx)
            val parts = listOfNotNull(alarm?.let { "⏰ $it" }, if (b >= 0) (if (chg) "⚡ $b%" else "$b%") else null)
            for (id in ids) {
                val v = RemoteViews(ctx.packageName, SystemWidgets.res(ctx, "sys_clock", "layout"))
                v.setTextViewText(SystemWidgets.res(ctx, "line", "id"), parts.joinToString("   ·   "))
                v.setOnClickPendingIntent(SystemWidgets.res(ctx, "root", "id"), SystemWidgets.openApp(ctx, Intent(AlarmClock.ACTION_SHOW_ALARMS), 7301))
                m.updateAppWidget(id, v)
            }
        }
    }
}

class SysGlanceWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = update(ctx, m, ids)
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, o: Bundle) = update(ctx, m, intArrayOf(id))

    companion object {
        fun update(ctx: Context, m: AppWidgetManager, ids: IntArray) {
            Theme.init(ctx)
            for (id in ids) {
                val o = m.getAppWidgetOptions(id)
                val d = ctx.resources.displayMetrics.density
                val wd = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 300).takeIf { it > 0 } ?: 300)
                val hd = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120).takeIf { it > 0 } ?: 120)
                // Keep the bitmap under the widget memory limit.
                val scale = min(d, 1200f / wd)
                val v = RemoteViews(ctx.packageName, SystemWidgets.res(ctx, "sys_glance", "layout"))
                v.setImageViewBitmap(SystemWidgets.res(ctx, "img", "id"), draw(ctx, (wd * scale).toInt(), (hd * scale).toInt(), scale))
                v.setOnClickPendingIntent(SystemWidgets.res(ctx, "root", "id"), SystemWidgets.openApp(ctx, Intent(ctx, me.khanamir.lifeos.LauncherActivity::class.java), 7302))
                m.updateAppWidget(id, v)
            }
        }

        /** A dark glass card: battery ring on the left; weather, alarm and life line on the right. */
        fun draw(ctx: Context, w: Int, h: Int, dp: Float): Bitmap {
            val bmp = Bitmap.createBitmap(w.coerceAtLeast(10), h.coerceAtLeast(10), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val acc = Theme.p.accent
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val r = RectF(dp * 2, dp * 2, w - dp * 2, h - dp * 2)
            val rad = Theme.r(24f) / Theme.dp(1f) * dp
            p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xE6181A22.toInt(), 0xE60C0D12.toInt(), Shader.TileMode.CLAMP)
            c.drawRoundRect(r, rad, rad, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = dp; p.color = 0x22FFFFFF; c.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
            // Battery ring.
            val (b, chg) = SystemWidgets.battery(ctx)
            val ringR = min(h * 0.32f, w * 0.14f); val cx = r.left + dp * 18 + ringR; val cy = h / 2f
            p.style = Paint.Style.STROKE; p.strokeWidth = ringR * 0.16f; p.strokeCap = Paint.Cap.ROUND
            p.color = 0x26FFFFFF; c.drawCircle(cx, cy, ringR, p)
            p.color = if (b in 0..19 && !chg) 0xFFFF6B5B.toInt() else acc
            if (b >= 0) c.drawArc(cx - ringR, cy - ringR, cx + ringR, cy + ringR, -90f, 360f * b / 100f, false, p)
            p.style = Paint.Style.FILL
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; textSize = ringR * 0.55f; typeface = me.khanamir.lifeos.theme.Type.medium }
            c.drawText(if (b >= 0) "$b%" else "--", cx, cy + t.textSize * 0.35f, t)
            t.textSize = ringR * 0.26f; t.color = 0x99FFFFFF.toInt(); c.drawText(if (chg) "Charging" else "Battery", cx, cy + ringR * 0.62f, t)
            // Right column.
            val x = cx + ringR + dp * 20
            val l = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT; typeface = me.khanamir.lifeos.theme.Type.medium }
            val wx = Utility.weather(ctx)
            var y = r.top + h * 0.3f
            if (wx != null) {
                l.color = 0xFFFFFFFF.toInt(); l.textSize = h * 0.2f
                val temp = if (Prefs.get(ctx).useFahrenheit) "${Math.round(wx.temp * 9 / 5 + 32)}°" else "${Math.round(wx.temp)}°"
                c.drawText(temp, x, y, l)
                val tw = l.measureText(temp)
                l.textSize = h * 0.1f; l.color = 0xCCFFFFFF.toInt(); l.typeface = me.khanamir.lifeos.theme.Type.regular
                c.drawText(Utility.describe(wx.code), x + tw + dp * 8, y - h * 0.02f, l)
                y += h * 0.15f
                l.textSize = h * 0.085f; l.color = 0x99FFFFFF.toInt()
                c.drawText(listOfNotNull("H ${Math.round(wx.hi)}°  L ${Math.round(wx.lo)}°", wx.aqi?.let { "AQI $it" }).joinToString("   "), x, y, l)
            } else {
                l.color = 0xFFFFFFFF.toInt(); l.textSize = h * 0.13f
                c.drawText(LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM")), x, y, l)
            }
            y += h * 0.17f
            StandbyView.nextAlarm(ctx)?.let { a -> l.textSize = h * 0.095f; l.color = 0xDDFFFFFF.toInt(); c.drawText("Alarm $a", x, y, l); y += h * 0.15f }
            // Life line.
            val pr = Prefs.get(ctx)
            if (pr.birthEpochDay >= 0) {
                val bd = LocalDate.ofEpochDay(pr.birthEpochDay)
                val total = ChronoUnit.DAYS.between(bd, bd.plusYears(pr.horizonYears.toLong())).toDouble()
                val pct = (ChronoUnit.DAYS.between(bd, LocalDate.now()) / total).coerceIn(0.0, 1.0).toFloat()
                val bw = r.right - dp * 18 - x; val bh = h * 0.035f; val by = min(y, r.bottom - h * 0.12f)
                p.color = 0x26FFFFFF; c.drawRoundRect(x, by, x + bw, by + bh, bh, bh, p)
                p.color = acc; c.drawRoundRect(x, by, x + bw * pct, by + bh, bh, bh, p)
                l.textSize = h * 0.075f; l.color = 0x88FFFFFF.toInt()
                c.drawText(String.format(java.util.Locale.US, "%.1f%% of life lived", pct * 100), x, by + bh + h * 0.09f, l)
            }
            return bmp
        }
    }
}
