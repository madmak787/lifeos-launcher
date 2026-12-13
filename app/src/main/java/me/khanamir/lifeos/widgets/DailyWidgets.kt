package me.khanamir.lifeos.widgets

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Glyphs
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Ui
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.Executors

/** Deep-work timer. The countdown is derived from a stored end time, so it survives restarts. */
class FocusWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val bigP = Fx.glowText(Ui.T1, 40f, Fonts.display, 12f).apply { fontFeatureSettings = "'tnum' 1" }
    private val chipP = Ui.text(Ui.T1, 14f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val chips = listOf(25, 50, 90)
    private val chipRects = chips.map { RectF() }
    private val tick = Runnable { invalidate() }

    override fun drawContent(c: Canvas, r: RectF) {
        val s = Focus.state(prefs)
        val now = System.currentTimeMillis()
        if (s.end in 1..now) { Focus.complete(prefs); host.vibrateTick() }
        val running = s.end > now
        val stats = "${Focus.today(prefs)} today · ${Focus.streak(prefs)}-day streak"
        val top = header(c, r, "Deep work", if (running) "${s.minutes} min session" else null)
        val compactW = r.width() < Ui.dp(200)
        bigP.textSize = Ui.sp(if (compactW) 30 else 40)
        if (running) {
            val left = (s.end - now) / 1000
            val t = String.format(Locale.US, "%02d:%02d", left / 60, left % 60)
            val by = capTop(bigP, top + Ui.dp(8))
            c.drawText(t, r.left, by, bigP)
            val total = s.minutes * 60_000.0
            val p = ((total - (s.end - now)) / total).coerceIn(0.0, 1.0)
            val barY = by + Ui.dp(16)
            c.drawRect(r.left, barY, r.right, barY + Ui.dp(4), Ui.fill(Ui.S3))
            c.drawRect(r.left, barY, r.left + (r.width() * p).toFloat(), barY + Ui.dp(4), Fx.glowFill(Ui.accent, 6f))
            c.drawText("Tap to stop", r.left, r.bottom - Ui.dp(2), metaP)
            removeCallbacks(tick); postDelayed(tick, 1000 - (now % 1000))
        } else {
            val by = capTop(bigP, top + Ui.dp(8))
            c.drawText(stats.substringBefore(" ·"), r.left, by, bigP)
            c.drawText(stats.substringAfter("· "), r.left, by + Ui.dp(20), metaP)
            val chipW = if (compactW) (r.width() - Ui.dp(16)) / 3 else Ui.dp(64)
            val chipH = Ui.dp(32)
            val y = r.bottom - chipH
            chips.forEachIndexed { i, m ->
                val x = if (compactW) r.left + i * (chipW + Ui.dp(8)) else r.right - (3 - i) * chipW - (2 - i) * Ui.dp(8)
                chipRects[i].set(x, y, x + chipW, y + chipH)
                Fx.hudPanel(c, chipRects[i], Ui.accent, 0.5f, Fx.GLASS_HI, 6f)
                c.drawText("$m m", chipRects[i].centerX(), baseline(chipP, chipRects[i].centerY()), chipP)
            }
        }
    }

    override fun onTap(x: Float, y: Float) {
        val s = Focus.state(prefs)
        if (s.end > System.currentTimeMillis()) {
            Sheet(host.overlayRoot).title("Stop this session?", "Stopped sessions don't count towards today")
                .item("Stop session", danger = true) { Focus.stop(prefs); invalidate() }
                .item("Keep going") {}
                .show()
            return
        }
        chipRects.forEachIndexed { i, rect -> if (rect.contains(x, y)) { Focus.start(prefs, chips[i]); invalidate(); return } }
    }

    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
}

object Focus {
    class State(val end: Long, val minutes: Int)
    fun state(p: Prefs): State { val o = p.json("focus"); return State(o.optLong("end", 0), o.optInt("min", 50)) }
    fun start(p: Prefs, minutes: Int) {
        val o = p.json("focus"); o.put("end", System.currentTimeMillis() + minutes * 60_000L); o.put("min", minutes); p.setJson("focus", o)
    }
    fun stop(p: Prefs) { val o = p.json("focus"); o.put("end", 0); p.setJson("focus", o) }
    fun complete(p: Prefs) {
        val o = p.json("focus")
        val days = o.optJSONObject("days") ?: JSONObject()
        val today = LocalDate.now().toString()
        days.put(today, days.optInt(today, 0) + 1)
        // keep 120 days
        val keys = days.keys().asSequence().toList().sorted()
        if (keys.size > 120) keys.take(keys.size - 120).forEach { days.remove(it) }
        o.put("days", days); o.put("end", 0); p.setJson("focus", o)
    }
    fun today(p: Prefs) = p.json("focus").optJSONObject("days")?.optInt(LocalDate.now().toString(), 0) ?: 0
    fun streak(p: Prefs): Int {
        val days = p.json("focus").optJSONObject("days") ?: return 0
        var d = LocalDate.now()
        if (days.optInt(d.toString(), 0) == 0) d = d.minusDays(1)
        var n = 0
        while (days.optInt(d.toString(), 0) > 0) { n++; d = d.minusDays(1) }
        return n
    }
}

/** Three things for today. Unfinished items carry over at midnight, finished ones clear. */
class DirectivesWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val textP = Ui.text(Ui.T1, 15f)
    private val doneP = Ui.text(Ui.T3, 15f).apply { flags = flags or Paint.STRIKE_THRU_TEXT_FLAG }
    private val emptyP = Ui.text(Ui.T3, 15f)
    private val rowRects = Array(3) { RectF() }
    private var top = 0f

    private fun load(): JSONArray {
        val o = prefs.json("directives")
        val today = LocalDate.now().toString()
        var arr = o.optJSONArray("items") ?: JSONArray()
        if (o.optString("date") != today) {
            val carried = JSONArray()
            for (i in 0 until arr.length()) {
                val it = arr.getJSONObject(i)
                if (!it.optBoolean("d") && it.optString("t").isNotBlank()) carried.put(JSONObject().put("t", it.optString("t")).put("d", false))
            }
            arr = carried
            o.put("date", today); o.put("items", arr); prefs.setJson("directives", o)
        }
        while (arr.length() < 3) arr.put(JSONObject().put("t", "").put("d", false))
        return arr
    }

    private fun save(arr: JSONArray) {
        val o = prefs.json("directives"); o.put("date", LocalDate.now().toString()); o.put("items", arr); prefs.setJson("directives", o)
    }

    override fun drawContent(c: Canvas, r: RectF) {
        val arr = load()
        val done = (0 until 3).count { arr.getJSONObject(it).optBoolean("d") && arr.getJSONObject(it).optString("t").isNotBlank() }
        val set = (0 until 3).count { arr.getJSONObject(it).optString("t").isNotBlank() }
        top = header(c, r, "Directives", "$done/$set done")
        val rowH = (r.bottom - top) / 3
        for (i in 0 until 3) {
            val o = arr.getJSONObject(i)
            val y = top + rowH * i
            rowRects[i].set(r.left, y, r.right, y + rowH)
            val cy = y + rowH / 2
            val box = RectF(r.left, cy - Ui.dp(9), r.left + Ui.dp(18), cy + Ui.dp(9))
            val t = o.optString("t")
            val d = o.optBoolean("d")
            if (d && t.isNotBlank()) {
                c.drawRoundRect(box, Ui.dp(4), Ui.dp(4), Fx.glowFill(Ui.accent, 6f))
                Glyphs.draw(c, Glyphs.CHECK, box.centerX(), box.centerY(), Ui.dp(16), Ui.ON_ACCENT, 2f)
            } else {
                c.drawRoundRect(box, Ui.dp(4), Ui.dp(4), Fx.glowStroke(Ui.withAlpha(Ui.accent, if (t.isBlank()) 0.3f else 0.7f), 1.25f, 3f))
            }
            val tx = r.left + Ui.dp(30)
            val p = when { t.isBlank() -> emptyP; d -> doneP; else -> textP }
            var s = if (t.isBlank()) "Add a directive" else t
            while (p.measureText(s) > r.right - tx && s.length > 3) s = s.dropLast(2) + "…"
            c.drawText(s, tx, baseline(p, cy), p)
        }
    }

    override fun onTap(x: Float, y: Float) {
        val i = rowRects.indexOfFirst { it.contains(x, y) }
        if (i < 0) return
        val arr = load()
        val o = arr.getJSONObject(i)
        if (x < content.left + Ui.dp(30) && o.optString("t").isNotBlank()) {
            o.put("d", !o.optBoolean("d")); save(arr); host.vibrateTick(); invalidate(); return
        }
        Sheet(host.overlayRoot).title("Directive ${i + 1}", "Leave empty to clear it")
            .input("Ship the login screen", o.optString("t")) { v -> o.put("t", v.trim()); o.put("d", false); save(arr); invalidate() }
            .show()
    }
}

/** 18-week grid for one habit. */
class StreakGridWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val key get() = "streak_${item.id}"
    private val on = Fx.glowFill(Ui.accent, 4f)
    private val off = Ui.fill(0xFF1A2629.toInt())

    private fun days(): MutableSet<Long> {
        val a = prefs.json(key).optJSONArray("days") ?: JSONArray()
        return (0 until a.length()).map { a.getLong(it) }.toMutableSet()
    }
    private fun name() = prefs.json(key).optString("name", "Code")

    override fun drawContent(c: Canvas, r: RectF) {
        val set = days()
        val today = LocalDate.now().toEpochDay()
        var streak = 0
        var d = if (today in set) today else today - 1
        while (d in set) { streak++; d-- }
        val top = header(c, r, name(), "streak $streak · tap to log")
        val gridTop = top + Ui.dp(6)
        val gap = Ui.dp(3)
        val cell = minOf((r.bottom - gridTop - gap * 6) / 7, Ui.dp(12))
        val weeks = ((r.width() + gap) / (cell + gap)).toInt().coerceIn(4, 30)
        // Column = week, last column contains today; rows = Monday..Sunday
        val todayDow = LocalDate.now().dayOfWeek.value - 1
        val gridW = weeks * cell + (weeks - 1) * gap
        val left = r.right - gridW
        for (w in 0 until weeks) for (dow in 0 until 7) {
            val ago = (weeks - 1 - w) * 7L + (todayDow - dow)
            if (ago < 0) continue
            val day = today - ago
            val x = left + w * (cell + gap); val y = gridTop + dow * (cell + gap)
            val rect = RectF(x, y, x + cell, y + cell)
            c.drawRoundRect(rect, Ui.dp(2), Ui.dp(2), if (day in set) on else off)
            if (ago == 0L) Ui.brackets(c, RectF(x - gap, y - gap, x + cell + gap, y + cell + gap), Ui.T1, armDp = 3f, widthDp = 1f)
        }
    }

    override fun onTap(x: Float, y: Float) {
        val set = days(); val t = LocalDate.now().toEpochDay()
        if (!set.add(t)) set.remove(t)
        val cutoff = t - 400
        val o = prefs.json(key); o.put("days", JSONArray(set.filter { it > cutoff }.sorted())); prefs.setJson(key, o)
        host.vibrateTick(); invalidate()
    }

    override fun configActions() = listOf(act("Rename habit") {
        Sheet(host.overlayRoot).title("Habit name").input("Code", name()) { v ->
            if (v.isNotBlank()) { val o = prefs.json(key); o.put("name", v.trim()); prefs.setJson(key, o); invalidate() }
        }.show()
    })
}

/** Device readings that need no permission. */
class TelemetryWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val labelP = Ui.text(Ui.T2, 13f, Fonts.mono)
    private val valueP = Ui.text(Ui.T1, 13f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.RIGHT }

    override fun drawContent(c: Canvas, r: RectF) {
        val rows = readings(context)
        val top = header(c, r, "Telemetry", null)
        val maxRows = ((r.bottom - top) / Ui.dp(20)).toInt().coerceIn(1, rows.size)
        val rowH = (r.bottom - top) / maxRows
        rows.take(maxRows).forEachIndexed { i, (k, v) ->
            val cy = top + rowH * i + rowH / 2
            c.drawText(k, r.left, baseline(labelP, cy), labelP)
            c.drawText(v, r.right, baseline(valueP, cy), valueP)
        }
    }

    override fun onTap(x: Float, y: Float) = host.startSafely(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))

    companion object {
        fun readings(ctx: Context): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (b != null) {
                val lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                out += "Battery" to "${lvl * 100 / sc.coerceAtLeast(1)}%" + if (charging) " · charging" else ""
                val t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                if (t != Int.MIN_VALUE) out += "Temperature" to String.format(Locale.US, "%.1f °C", t / 10f)
            }
            val am = ctx.getSystemService(ActivityManager::class.java)!!
            val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
            out += "Memory free" to "${gb(mi.availMem)} of ${gb(mi.totalMem)} GB"
            val sf = StatFs(Environment.getDataDirectory().path)
            out += "Storage free" to "${gb(sf.availableBytes)} of ${gb(sf.totalBytes)} GB"
            val up = SystemClock.elapsedRealtime() / 60000
            out += "Uptime" to if (up >= 1440) "${up / 1440} d ${(up % 1440) / 60} h" else "${up / 60} h ${up % 60} m"
            return out
        }
        private fun gb(b: Long) = String.format(Locale.US, "%.1f", b / 1_073_741_824.0)
    }
}

/** Scroll apps vs build apps today, from Android usage access (optional). */
class ScrollMeterWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val labelP = Ui.text(Ui.T2, 13f, Fonts.mono)
    private val valueP = Ui.text(Ui.T1, 13f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.RIGHT }

    override fun drawContent(c: Canvas, r: RectF) {
        val repo = AppRepository.get(context)
        if (!repo.hasUsageAccess()) {
            val top = header(c, r, "Scroll meter", null)
            c.drawText("Usage access is off", r.left, top + Ui.dp(24), Ui.text(Ui.T1, 15f))
            c.drawText("Tap to allow it in Android settings", r.left, top + Ui.dp(44), metaP)
            return
        }
        val m = Meter.cached(context) { post { invalidate() } }
        val compact = r.height() < Ui.dp(80)
        val top = if (compact) r.top else header(c, r, "Scroll meter", "today")
        if (m == null) { c.drawText("Reading usage…", r.left, top + Ui.dp(24), metaP); return }
        val max = maxOf(m.scroll, m.build, 60L * 60_000L).toFloat()
        val rows = listOf(Triple("Scroll", m.scroll, Ui.fill(Ui.T2)), Triple("Build", m.build, Ui.fill(Ui.accent)))
        val area = if (compact) r.bottom - top else r.bottom - top - Ui.dp(20)
        val rowH = area / 2
        val labelW = labelP.measureText("Scroll") + Ui.dp(12)
        val valW = valueP.measureText("10 h 00 m") + Ui.dp(12)
        rows.forEachIndexed { i, (name, ms, paint) ->
            val cy = top + rowH * i + rowH / 2
            c.drawText(name, r.left, baseline(labelP, cy), labelP)
            val l = r.left + labelW; val rr = r.right - valW
            c.drawRect(l, cy - Ui.dp(3), rr, cy + Ui.dp(3), Ui.fill(Ui.S3))
            c.drawRect(l, cy - Ui.dp(3), l + (rr - l) * (ms / max), cy + Ui.dp(3), paint)
            c.drawText(dur(ms), r.right, baseline(valueP, cy), valueP)
        }
        if (!compact) {
            val diff = m.scroll - m.scrollYesterdaySoFar
            val txt = when {
                kotlin.math.abs(diff) < 60_000 -> "Same scrolling as yesterday by now"
                diff < 0 -> "${dur(-diff)} less scrolling than yesterday by now"
                else -> "${dur(diff)} more scrolling than yesterday by now"
            }
            c.drawText(txt, r.left, r.bottom - Ui.dp(2), metaP)
        }
    }

    override fun onTap(x: Float, y: Float) {
        if (!AppRepository.get(context).hasUsageAccess()) host.startSafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        else { Meter.clear(); invalidate() }
    }

    companion object {
        fun dur(ms: Long): String { val m = ms / 60000; return if (m >= 60) "${m / 60} h ${String.format(Locale.US, "%02d", m % 60)} m" else "$m m" }
    }

    object Meter {
        class M(val scroll: Long, val build: Long, val scrollYesterdaySoFar: Long, val at: Long)
        private var last: M? = null
        private var running = false
        private val exec = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())

        fun clear() { last = null }

        fun cached(ctx: Context, done: () -> Unit): M? {
            val l = last
            if (l != null && System.currentTimeMillis() - l.at < 5 * 60_000) return l
            if (!running) {
                running = true
                exec.execute {
                    val r = compute(ctx)
                    main.post { last = r; running = false; done() }
                }
            }
            return l
        }

        private fun compute(ctx: Context): M {
            val repo = AppRepository.get(ctx); val p = Prefs.get(ctx)
            val zone = ZoneId.systemDefault()
            val now = System.currentTimeMillis()
            val startToday = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
            val startYest = LocalDate.now().minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val today = repo.usageExact(startToday, now)
            val yest = repo.usageExact(startYest, startYest + (now - startToday))
            val sc = p.scrollApps; val bu = p.buildApps
            return M(today.filterKeys { it in sc }.values.sum(), today.filterKeys { it in bu }.values.sum(),
                yest.filterKeys { it in sc }.values.sum(), now)
        }
    }
}
