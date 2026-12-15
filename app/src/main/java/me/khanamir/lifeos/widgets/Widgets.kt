package me.khanamir.lifeos.widgets

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.BatteryManager
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.MediaCard
import me.khanamir.lifeos.home.DragSource
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.home.HomeStyle
import me.khanamir.lifeos.standby.StandbyView
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Base for built-in widgets: a calm surface card (or no card for clock-style widgets), long-press menu. */
abstract class WidgetView(ctx: Context, val cb: HomeCallbacks, val item: Item) : View(ctx) {
    protected val prefs: Prefs = Prefs.get(ctx)
    protected val p = Theme.p
    open val card = true
    /** A live miniature in the widget gallery: draw normally, but start no network, jobs or timers that change anything. */
    val preview get() = item.id < 0
    /** Inner padding of the card; small utility tiles use less so their numbers can be big. */
    open val padDp = 18f
    protected val content = RectF()
    protected val fg get() = if (card) p.text1 else HomeStyle.fg
    protected val fg2 get() = if (card) p.text2 else HomeStyle.fg2
    protected val fg3 get() = if (card) p.text3 else HomeStyle.fg2
    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { onTap(e.x, e.y); return true }
        override fun onLongPress(e: MotionEvent) { cb.haptic(); cb.itemLongPress(this@WidgetView, item, null, DragSource.PAGE) }
    })
    init { isClickable = true }
    open fun configActions(): List<Pair<String, () -> Unit>> = emptyList()
    open fun onTap(x: Float, y: Float) {}
    abstract fun drawContent(c: Canvas, r: RectF)
    override fun onTouchEvent(e: MotionEvent): Boolean { gd.onTouchEvent(e); return true }
    override fun onDraw(c: Canvas) {
        val m = Theme.dp(6)
        val f = RectF(m, m, width - m, height - m)
        if (card) c.drawRoundRect(f, Theme.r(24f), Theme.r(24f), Theme.fill(Theme.withAlpha(p.surface, if (HomeStyle.onWallpaper) 0.86f else 1f)))
        val pad = if (card) Theme.dp(padDp) else Theme.dp(8)
        content.set(f.left + pad, f.top + pad, f.right - pad, f.bottom - pad)
        // A widget that fails to draw shows a short note instead of taking the home screen down.
        val sc = c.save()
        try { drawContent(c, content) } catch (e: Exception) {
            c.restoreToCount(sc); me.khanamir.lifeos.data.Diag.caught("widget ${item.kind}", e)
            c.drawText("Couldn't show this widget", content.left, content.top + Theme.dp(20), Theme.text(p.text3, 13f)); return
        }
        c.restoreToCount(sc)
    }
    protected fun text(color: Int, size: Float, face: android.graphics.Typeface = Type.regular, tab: Boolean = false): Paint {
        val pt = Theme.text(color, size, face, tab)
        return if (card) pt else HomeStyle.legible(pt)
    }
    protected fun base(pt: Paint, cy: Float): Float { val f = pt.fontMetrics; return cy - (f.ascent + f.descent) / 2 }
    protected fun fit(t: String, pt: Paint, w: Float): String { var s = t; while (pt.measureText(s) > w && s.length > 2) s = s.dropLast(2) + "…"; return s }
}

/** Stands in for a widget that is paused (safe mode) or failed to start. Long-press still offers Remove. */
class PausedWidget(ctx: Context, cb: HomeCallbacks, item: Item, private val why: String) : WidgetView(ctx, cb, item) {
    override fun drawContent(c: Canvas, r: RectF) {
        val name = WidgetCatalog.find(item.kind)?.title ?: "Widget"
        c.drawText(fit(name, text(p.text2, 13f, Type.medium), r.width()), r.left, r.top + Theme.dp(12), text(p.text2, 13f, Type.medium))
        c.drawText(fit(why, text(p.text3, 12f), r.width()), r.left, r.top + Theme.dp(30), text(p.text3, 12f))
    }
}

/** Wraps any view (e.g. the media card) so a long press opens the item menu. */
class PressFrame(ctx: Context, child: View, private val onLong: (View) -> Unit) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var dx = 0f; private var dy = 0f; private var fired = false
    private val lp = Runnable { fired = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong(this) }
    init { val m = Theme.dpi(6); addView(child, LayoutParams(-1, -1).apply { setMargins(m, m, m, m) }) }
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { fired = false; dx = e.x; dy = e.y; postDelayed(lp, ViewConfiguration.getLongPressTimeout().toLong()) }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - dx) > slop || abs(e.y - dy) > slop) removeCallbacks(lp)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(lp)
        }
        return fired
    }
    override fun onTouchEvent(e: MotionEvent) = true
}

object WidgetCatalog {
    class Kind(val id: String, val title: String, val blurb: String, val sizes: List<Pair<Int, Int>>, val make: (Context, HomeCallbacks, Item) -> View)
    val kinds = listOf(
        Kind("glance", "At a Glance", "Date, next alarm, battery while charging, focus timer", listOf(4 to 1, 5 to 1, 3 to 1)) { c, h, i -> GlanceWidget(c, h, i) },
        Kind("clock", "Clock", "Large digital time and date", listOf(4 to 2, 5 to 2, 3 to 2)) { c, h, i -> ClockWidget(c, h, i) },
        Kind("analog", "Watch face", "Analog dial with the date", listOf(2 to 2, 3 to 3)) { c, h, i -> AnalogWidget(c, h, i) },
        Kind("media", "Now playing", "Media controls for what's playing", listOf(4 to 1, 5 to 1)) { c, h, i ->
            val m = MediaCard(c, onWallpaper = true); m.attach(); m.visibility = View.VISIBLE
            PressFrame(c, m) { v -> h.itemLongPress(v, i, null, DragSource.PAGE) } },
        Kind("notes", "Notes", "Quick notes: type, speak, or record a voice memo", listOf(4 to 2, 4 to 3, 2 to 2)) { c, h, i -> NoteWidget(c, h, i) },
        Kind("screentime", "Screen time", "Today's total, top apps, unlocks; taller shows the week", listOf(4 to 3, 4 to 2, 5 to 4)) { c, h, i -> ScreenTimeWidget(c, h, i) },
        Kind("phone", "Phone", "Battery, temperature, storage, memory, network", listOf(2 to 2, 3 to 2, 4 to 2)) { c, h, i -> PhoneStatsWidget(c, h, i) },
        Kind("progress", "Time gone", "How much of today, this week, month and year has passed", listOf(3 to 2, 4 to 2, 2 to 2)) { c, h, i -> ProgressWidget(c, h, i) },
        Kind("motivation", "Motivation", "A line to keep you moving, new each hour; add your own", listOf(4 to 1, 5 to 1, 4 to 2)) { c, h, i -> MotivationWidget(c, h, i) },
        Kind("habits", "Habits", "Tick habits daily; last 7 days and streaks", listOf(4 to 2, 4 to 3, 5 to 2)) { c, h, i -> HabitsWidget(c, h, i) },
        Kind("month", "Month", "This month with today marked", listOf(4 to 3, 3 to 3, 5 to 3)) { c, h, i -> MonthWidget(c, h, i) },
        Kind("battery", "Battery", "Charge, state and time to full", listOf(2 to 2, 2 to 1, 3 to 2)) { c, h, i -> BatteryWidget(c, h, i) },
        Kind("focus", "Focus", "25 / 50 / 90 minute focus timer with streak", listOf(4 to 2, 2 to 2, 3 to 2)) { c, h, i -> FocusWidget(c, h, i) },
        Kind("lifespan", "Lifespan", "How much of your life has passed, in weeks", listOf(4 to 2, 4 to 1, 3 to 2)) { c, h, i -> LifespanWidget(c, h, i) },
        Kind("directives", "Today", "Three things for today; unfinished ones carry over", listOf(4 to 2, 4 to 3, 3 to 2)) { c, h, i -> DirectivesWidget(c, h, i) },
        // Small utility tiles (v2.17). First size is the default; the picker offers the rest.
        Kind("speed", "Internet speed", "Download, upload and ping; tests itself every 2 hours", listOf(2 to 1, 2 to 2, 4 to 1, 4 to 2)) { c, h, i -> SpeedWidget(c, h, i) },
        Kind("weather", "Weather", "Now, today's high and low, rain; wide shows the next hours", listOf(2 to 1, 2 to 2, 4 to 1, 4 to 2)) { c, h, i -> WeatherWidget(c, h, i) },
        Kind("air", "Air quality", "US AQI and PM2.5 for your city", listOf(2 to 1, 2 to 2)) { c, h, i -> AirWidget(c, h, i) },
        Kind("sun", "Sunrise & sunset", "Where the sun is in its arc, and daylight left", listOf(2 to 1, 2 to 2, 4 to 1)) { c, h, i -> SunWidget(c, h, i) },
        Kind("netmeter", "Network meter", "Live download and upload speed, data used today", listOf(2 to 1, 2 to 2, 4 to 1)) { c, h, i -> NetMeterWidget(c, h, i) },
        Kind("ram", "Memory", "RAM in use and free", listOf(2 to 1, 2 to 2)) { c, h, i -> RamWidget(c, h, i) },
        Kind("temp", "Temperature", "Battery temperature and heat slowdown", listOf(2 to 1, 2 to 2)) { c, h, i -> TempWidget(c, h, i) },
        Kind("storage", "Storage", "Free space at a glance", listOf(2 to 1, 2 to 2)) { c, h, i -> StorageWidget(c, h, i) },
        Kind("worldclock", "World clock", "Dubai and other cities, with the time difference", listOf(2 to 1, 4 to 1, 2 to 2)) { c, h, i -> WorldClockWidget(c, h, i) },
        Kind("countdown", "Countdown", "Days left to a date you pick", listOf(2 to 1, 2 to 2)) { c, h, i -> CountdownWidget(c, h, i) },
        Kind("radio", "Radio", "Live Indian FM: your station, play and next", listOf(2 to 1, 4 to 1)) { c, h, i -> RadioWidget(c, h, i) },
    )
    fun find(id: String?) = kinds.firstOrNull { it.id == id }
}

private fun timeFmt(ctx: Context) = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm")

/** Pixel-style At a Glance line. */
class GlanceWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    override val card = false
    private var dateRight = 0f
    override fun drawContent(c: Canvas, r: RectF) {
        val now = LocalDateTime.now()
        val big = text(fg, 24f, Type.semibold)
        val date = now.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
        val y1 = r.top + Theme.dp(26)
        c.drawText(date, r.left, y1, big); dateRight = r.left + big.measureText(date)
        val small = text(fg2, 14f, Type.medium, tab = true)
        val parts = ArrayList<Pair<String, String>>()
        StandbyView.nextAlarm(context)?.let { parts.add(Glyphs.ALARM to it) }
        battery()?.let { parts.add(Glyphs.BOLT to it) }
        Focus.remaining(prefs)?.let { parts.add(Glyphs.CLOCK to "Focus $it") }
        var x = r.left; val y2 = y1 + Theme.dp(26)
        parts.forEach { (g, t) ->
            Glyphs.draw(c, g, x + Theme.dp(8), y2 - Theme.dp(5), Theme.dp(16), fg2); x += Theme.dp(20)
            c.drawText(t, x, y2, small); x += small.measureText(t) + Theme.dp(16)
        }
        if (parts.isEmpty()) c.drawText(now.format(DateTimeFormatter.ofPattern("yyyy · 'week' w", Locale.getDefault())), r.left, y2, small)
    }
    private fun battery(): String? {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (st != BatteryManager.BATTERY_STATUS_CHARGING && st != BatteryManager.BATTERY_STATUS_FULL) return null
        return "${i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)}%"
    }
    override fun onTap(x: Float, y: Float) {
        if (x < dateRight + Theme.dp(8) && y < height / 2f) cb.startSafely(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR))
        else cb.startSafely(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }
}

class ClockWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    override val card = false
    override fun drawContent(c: Canvas, r: RectF) {
        val now = LocalDateTime.now()
        val t = now.format(timeFmt(context))
        val big = text(fg, 80f, Type.display, tab = true)
        big.textSize = minOf(r.height() * 0.62f, r.width() * 0.3f)
        c.drawText(t, r.left - big.textSize * 0.03f, r.top - big.fontMetrics.ascent * 0.85f, big)
        val d = text(fg2, 16f, Type.medium)
        c.drawText(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())), r.left, r.bottom - Theme.dp(4), d)
    }
    override fun onTap(x: Float, y: Float) = cb.startSafely(Intent(AlarmClock.ACTION_SHOW_ALARMS))
}

/** The watch-dial moment: clean ticks, accent seconds-free hands, date window. */
class AnalogWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    override fun drawContent(c: Canvas, r: RectF) {
        val now = LocalDateTime.now()
        val cx = r.centerX(); val cy = r.centerY(); val rad = minOf(r.width(), r.height()) / 2
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90); val major = i % 5 == 0
            val inner = if (major) rad * 0.84f else rad * 0.92f
            c.drawLine(cx + (inner * cos(a)).toFloat(), cy + (inner * sin(a)).toFloat(), cx + (rad * cos(a)).toFloat(), cy + (rad * sin(a)).toFloat(),
                Theme.stroke(if (major) p.text2 else p.text3, if (major) 2f else 1f))
        }
        val d = text(p.text2, 12f, Type.medium, tab = true).apply { textAlign = Paint.Align.CENTER }
        val dr = RectF(cx + rad * 0.36f, cy - Theme.dp(10), cx + rad * 0.66f, cy + Theme.dp(10))
        c.drawRoundRect(dr, Theme.dp(4), Theme.dp(4), Theme.fill(p.surface2))
        c.drawText(now.dayOfMonth.toString(), dr.centerX(), base(d, dr.centerY()), d)
        val hA = Math.toRadians((now.hour % 12 + now.minute / 60.0) * 30 - 90); val mA = Math.toRadians(now.minute * 6.0 - 90)
        c.drawLine(cx, cy, cx + (rad * 0.5f * cos(hA)).toFloat(), cy + (rad * 0.5f * sin(hA)).toFloat(), Theme.stroke(p.text1, 5f))
        c.drawLine(cx, cy, cx + (rad * 0.76f * cos(mA)).toFloat(), cy + (rad * 0.76f * sin(mA)).toFloat(), Theme.stroke(p.text1, 3f))
        c.drawCircle(cx, cy, Theme.dp(5), Theme.fill(p.accent))
    }
    override fun onTap(x: Float, y: Float) = cb.startSafely(Intent(AlarmClock.ACTION_SHOW_ALARMS))
}

/** Sticky note (Microsoft Launcher idea): tap to edit. */
class MonthWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    override fun drawContent(c: Canvas, r: RectF) {
        val today = LocalDate.now(); val ym = YearMonth.from(today)
        val title = text(p.text1, 16f, Type.semibold)
        c.drawText(ym.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + ym.year, r.left, r.top + Theme.dp(16), title)
        val first: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek
        val cw = r.width() / 7
        val hp = text(p.text3, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER }
        val hy = r.top + Theme.dp(40)
        for (i in 0 until 7) c.drawText(first.plus(i.toLong()).getDisplayName(TextStyle.NARROW, Locale.getDefault()), r.left + cw * i + cw / 2, hy, hp)
        val off = ((ym.atDay(1).dayOfWeek.value - first.value) + 7) % 7
        val weeks = Math.ceil((off + ym.lengthOfMonth()) / 7.0).toInt()
        val top = hy + Theme.dp(8); val ch = (r.bottom - top) / weeks
        val dp = text(p.text1, 13f, tab = true).apply { textAlign = Paint.Align.CENTER }
        val past = text(p.text3, 13f, tab = true).apply { textAlign = Paint.Align.CENTER }
        val on = text(p.onAccent, 13f, Type.semibold, tab = true).apply { textAlign = Paint.Align.CENTER }
        for (d in 1..ym.lengthOfMonth()) {
            val idx = off + d - 1; val x = r.left + cw * (idx % 7) + cw / 2; val y = top + ch * (idx / 7) + ch / 2
            if (d == today.dayOfMonth) { c.drawCircle(x, y, minOf(cw, ch) * 0.4f, Theme.fill(p.accent)); c.drawText("$d", x, base(on, y), on) }
            else c.drawText("$d", x, base(if (d < today.dayOfMonth) past else dp, y), if (d < today.dayOfMonth) past else dp)
        }
    }
    override fun onTap(x: Float, y: Float) = cb.startSafely(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR))
}

class BatteryWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    override fun drawContent(c: Canvas, r: RectF) {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 0
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        val compact = r.height() < Theme.dp(80)
        val rr = if (compact) r.height() / 2 else minOf(r.width() * 0.32f, r.height() * 0.32f)
        val cx = if (compact) r.left + rr else r.left + rr; val cy = if (compact) r.centerY() else r.top + rr
        c.drawCircle(cx, cy, rr - Theme.dp(4), Theme.stroke(p.surface3, 6f))
        c.drawArc(RectF(cx - rr + Theme.dp(4), cy - rr + Theme.dp(4), cx + rr - Theme.dp(4), cy + rr - Theme.dp(4)), -90f, 360f * lvl / 100, false,
            Theme.stroke(if (lvl <= 15 && !charging) p.danger else p.accent, 6f))
        Glyphs.draw(c, if (charging) Glyphs.BOLT else Glyphs.BATTERY, cx, cy, rr * 0.8f, p.text2)
        val big = text(p.text1, 28f, Type.semibold, tab = true)
        val tx = if (compact) cx + rr + Theme.dp(12) else r.left
        val ty = if (compact) base(big, r.centerY()) else r.bottom - Theme.dp(22)
        c.drawText("$lvl%", tx, ty, big)
        val sub = text(p.text2, 13f)
        val remain = if (charging) chargeLeft() else null
        val s = when { st == BatteryManager.BATTERY_STATUS_FULL -> "Full"; charging -> remain?.let { "Full in $it" } ?: "Charging"; else -> "On battery" }
        if (!compact) c.drawText(s, r.left, r.bottom, sub) else c.drawText(s, tx + big.measureText("$lvl%") + Theme.dp(10), ty, sub)
    }
    private fun chargeLeft(): String? {
        val ms = try { context.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1 } catch (e: Exception) { -1 }
        if (ms <= 0) return null
        val m = ms / 60000; return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }
    override fun onTap(x: Float, y: Float) = cb.startSafely(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
}

object Focus {
    fun end(p: Prefs) = p.json("focus").optLong("end", 0)
    fun minutes(p: Prefs) = p.json("focus").optInt("min", 50)
    fun start(p: Prefs, m: Int) { val o = p.json("focus"); o.put("end", System.currentTimeMillis() + m * 60_000L); o.put("min", m); p.setJson("focus", o); endCache = -1; me.khanamir.lifeos.data.Mindful.onFocusChange(true) }
    // Cached end time: active() is checked while drawing every icon, so it must not parse prefs each time.
    @Volatile private var endCache = -1L
    fun active(p: Prefs): Boolean { if (endCache < 0) endCache = end(p); return endCache > System.currentTimeMillis() }
    fun stop(p: Prefs) { val o = p.json("focus"); o.put("end", 0); p.setJson("focus", o); endCache = -1; me.khanamir.lifeos.data.Mindful.onFocusChange(false) }
    fun remaining(p: Prefs): String? { val l = end(p) - System.currentTimeMillis(); if (l <= 0) return null; val m = (l + 59_999) / 60_000; return "$m min" }
    fun complete(p: Prefs) {
        val o = p.json("focus"); val days = o.optJSONObject("days") ?: JSONObject(); val t = LocalDate.now().toString()
        days.put(t, days.optInt(t, 0) + 1); o.put("days", days); o.put("end", 0); p.setJson("focus", o)
        endCache = -1; me.khanamir.lifeos.data.Mindful.onFocusChange(false)
    }
    fun today(p: Prefs) = p.json("focus").optJSONObject("days")?.optInt(LocalDate.now().toString(), 0) ?: 0
    fun streak(p: Prefs): Int {
        val days = p.json("focus").optJSONObject("days") ?: return 0
        var d = LocalDate.now(); if (days.optInt(d.toString(), 0) == 0) d = d.minusDays(1)
        var n = 0; while (days.optInt(d.toString(), 0) > 0) { n++; d = d.minusDays(1) }; return n
    }
}

class FocusWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    private val chips = listOf(25, 50, 90)
    private val rects = chips.map { RectF() }
    private val tick = Runnable { invalidate() }
    override fun drawContent(c: Canvas, r: RectF) {
        val now = System.currentTimeMillis(); val end = Focus.end(prefs)
        if (end in 1..now) { Focus.complete(prefs); performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM) }
        val running = Focus.end(prefs) > now
        c.drawText("Focus", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        val big = text(p.text1, 40f, Type.display, tab = true)
        if (running) {
            val left = (Focus.end(prefs) - now) / 1000
            c.drawText(String.format(Locale.US, "%02d:%02d", left / 60, left % 60), r.left, r.top + Theme.dp(62), big)
            val total = Focus.minutes(prefs) * 60_000f; val pr = 1f - (Focus.end(prefs) - now) / total
            val by = r.bottom - Theme.dp(4)
            c.drawRoundRect(r.left, by - Theme.dp(6), r.right, by, Theme.dp(3), Theme.dp(3), Theme.fill(p.surface3))
            c.drawRoundRect(r.left, by - Theme.dp(6), r.left + r.width() * pr, by, Theme.dp(3), Theme.dp(3), Theme.fill(p.accent))
            removeCallbacks(tick); postDelayed(tick, 1000 - now % 1000)
        } else {
            c.drawText("${Focus.today(prefs)} today", r.left, r.top + Theme.dp(56), text(p.text1, 26f, Type.semibold))
            c.drawText("${Focus.streak(prefs)}-day streak", r.left, r.top + Theme.dp(78), text(p.text3, 13f))
            // Sessions over the last 7 days, in the space above the buttons.
            val chartTop = r.top + Theme.dp(92); val chartBottom = r.bottom - Theme.dp(48)
            if (chartBottom - chartTop > Theme.dp(50)) {
                val days = prefs.json("focus").optJSONObject("days")
                val vals = (6 downTo 0).map { (days?.optInt(LocalDate.now().minusDays(it.toLong()).toString(), 0) ?: 0).toLong() }
                Charts.bars(c, RectF(r.left, chartTop, r.right, chartBottom), vals, (6 downTo 0).map { LocalDate.now().minusDays(it.toLong()).dayOfWeek.name.take(1) }, p, ::text) { "$it" }
            }
            val w = Theme.dp(60); val h = Theme.dp(36)
            chips.forEachIndexed { i, m ->
                val x = r.right - (3 - i) * (w + Theme.dp(8)) + Theme.dp(8)
                rects[i].set(x, r.bottom - h, x + w, r.bottom)
                c.drawRoundRect(rects[i], h / 2, h / 2, Theme.fill(p.surface2))
                val t = text(p.text1, 14f, Type.medium, tab = true).apply { textAlign = Paint.Align.CENTER }
                c.drawText("$m m", rects[i].centerX(), base(t, rects[i].centerY()), t)
            }
        }
    }
    override fun onTap(x: Float, y: Float) {
        if (Focus.end(prefs) > System.currentTimeMillis()) {
            Sheet(cb.overlay).title("Stop this focus session?").item("Stop", danger = true) { Focus.stop(prefs); invalidate() }.item("Keep going") {}.show(); return
        }
        rects.forEachIndexed { i, rc -> if (rc.contains(x, y)) { Focus.start(prefs, chips[i]); invalidate(); return } }
    }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
}

/** LIFE.OS's original idea: your life in weeks. */
class LifespanWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    override fun drawContent(c: Canvas, r: RectF) {
        val birth = prefs.birthEpochDay
        c.drawText("Lifespan", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        if (birth < 0) { c.drawText("Tap to set your birth date", r.left, r.top + Theme.dp(48), text(p.text1, 17f, Type.medium)); return }
        val b = LocalDate.ofEpochDay(birth); val total = ChronoUnit.DAYS.between(b, b.plusYears(prefs.horizonYears.toLong())).toDouble()
        val lived = ChronoUnit.DAYS.between(b, LocalDate.now()).toDouble().coerceIn(0.0, total)
        val pct = lived / total
        val big = text(p.text1, 34f, Type.semibold, tab = true)
        val compact = r.height() < Theme.dp(80)
        val label = String.format(Locale.US, "%.1f%%", pct * 100)
        if (compact) {
            big.textSize = Theme.sp(22f); c.drawText(label, r.left, base(big, r.centerY() + Theme.dp(6)), big)
            bar(c, r.left + big.measureText(label) + Theme.dp(16), r.centerY() + Theme.dp(2), r.right, pct); return
        }
        c.drawText(label, r.left, r.top + Theme.dp(56), big)
        bar(c, r.left, r.top + Theme.dp(72), r.right, pct)
        // This year in weeks: filled dots have passed.
        val gt = r.top + Theme.dp(98); val gb = r.bottom - Theme.dp(26)
        if (gb - gt > Theme.dp(40)) {
            val week = LocalDate.now().dayOfYear / 7
            val cols = 26; val cell = r.width() / cols; val rad = (cell * 0.32f).coerceAtMost(Theme.dp(4.5f))
            c.drawText("This year · week ${week + 1} of 52", r.left, gt, text(p.text3, 12f, tab = true))
            for (i in 0 until 52) { val cx = r.left + (i % cols) * cell + cell / 2; val cy = gt + Theme.dp(14) + (i / cols) * (rad * 3.2f)
                c.drawCircle(cx, cy, rad, Theme.fill(when { i < week -> p.accent; i == week -> p.text1; else -> p.surface3 })) }
        }
        val wl = (lived / 7).toLong(); val wr = ((total - lived) / 7).toLong()
        c.drawText(String.format(Locale.US, "%,d weeks lived · %,d left", wl, wr), r.left, r.bottom, text(p.text3, 13f, tab = true))
    }
    private fun bar(c: Canvas, l: Float, t: Float, rr: Float, pct: Double) {
        val h = Theme.dp(8)
        c.drawRoundRect(l, t, rr, t + h, h / 2, h / 2, Theme.fill(p.surface3))
        c.drawRoundRect(l, t, l + ((rr - l) * pct).toFloat(), t + h, h / 2, h / 2, Theme.fill(p.accent))
    }
    override fun onTap(x: Float, y: Float) {
        val cur = if (prefs.birthEpochDay >= 0) LocalDate.ofEpochDay(prefs.birthEpochDay).toString() else ""
        Sheet(cb.overlay).title("Birth date", "YYYY-MM-DD. Stored only on this phone.").input("1994-12-20", cur) { v ->
            try { val d = LocalDate.parse(v.trim()); if (!d.isAfter(LocalDate.now())) { prefs.birthEpochDay = d.toEpochDay(); invalidate() } } catch (_: Exception) {}
        }.show()
    }
}

class DirectivesWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    private val rows = Array(3) { RectF() }
    private fun load(): JSONArray {
        val o = prefs.json("directives"); val today = LocalDate.now().toString()
        var arr = o.optJSONArray("items") ?: JSONArray()
        if (o.optString("date") != today) {
            val keep = JSONArray()
            for (i in 0 until arr.length()) { val it = arr.getJSONObject(i); if (!it.optBoolean("d") && it.optString("t").isNotBlank()) keep.put(JSONObject().put("t", it.optString("t")).put("d", false)) }
            arr = keep; o.put("date", today); o.put("items", arr); prefs.setJson("directives", o)
        }
        while (arr.length() < 3) arr.put(JSONObject().put("t", "").put("d", false))
        return arr
    }
    private fun save(a: JSONArray) { val o = prefs.json("directives"); o.put("date", LocalDate.now().toString()); o.put("items", a); prefs.setJson("directives", o) }
    override fun drawContent(c: Canvas, r: RectF) {
        val a = load()
        c.drawText("Today", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        val top = r.top + Theme.dp(26); val rh = (r.bottom - top) / 3
        for (i in 0 until 3) {
            val o = a.getJSONObject(i); val t = o.optString("t"); val d = o.optBoolean("d")
            val y = top + rh * i; rows[i].set(r.left, y, r.right, y + rh); val cy = y + rh / 2
            val box = Theme.dp(10)
            if (d && t.isNotBlank()) { c.drawCircle(r.left + box, cy, box, Theme.fill(p.accent)); Glyphs.draw(c, Glyphs.CHECK, r.left + box, cy, Theme.dp(14), p.onAccent, 2f) }
            else c.drawCircle(r.left + box, cy, box - Theme.dp(1), Theme.stroke(if (t.isBlank()) p.outlineStrong else p.text3, 1.5f))
            val pt = text(when { t.isBlank() -> p.text3; d -> p.text3; else -> p.text1 }, 15f).apply { if (d && t.isNotBlank()) flags = flags or Paint.STRIKE_THRU_TEXT_FLAG }
            c.drawText(fit(t.ifBlank { "Add something to do" }, pt, r.width() - Theme.dp(32)), r.left + Theme.dp(32), base(pt, cy), pt)
        }
    }
    override fun onTap(x: Float, y: Float) {
        val i = rows.indexOfFirst { it.contains(x, y) }; if (i < 0) return
        val a = load(); val o = a.getJSONObject(i)
        if (x < content.left + Theme.dp(28) && o.optString("t").isNotBlank()) { o.put("d", !o.optBoolean("d")); save(a); cb.haptic(); invalidate(); return }
        Sheet(cb.overlay).title("Task ${i + 1}", "Leave empty to clear it").input("Ship the login screen", o.optString("t")) { v -> o.put("t", v.trim()); o.put("d", false); save(a); invalidate() }.show()
    }
}
