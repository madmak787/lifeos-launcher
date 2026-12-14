package me.khanamir.lifeos.widgets

import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.Net
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private fun hm(ms: Long): String { val m = ms / 60000; return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" }
private fun dayStart(d: LocalDate) = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Screen-time numbers, worked out in the background from Android's usage data and cached for a few minutes. */
object ScreenStats {
    class Snap(val today: Long, val sameTimeYesterday: Long, val top: List<Pair<String, Long>>, val unlocks: Int, val week: List<Long>, val at: Long)
    @Volatile var snap: Snap? = null; private set
    @Volatile private var busy = false
    private val pastDays = HashMap<String, Long>()

    fun refresh(ctx: Context, done: () -> Unit) {
        val repo = AppRepository.get(ctx)
        if (!repo.hasUsageAccess() || busy) return
        if (snap?.let { System.currentTimeMillis() - it.at < 3 * 60_000 } == true) return
        busy = true
        Net.async({
            val now = System.currentTimeMillis(); val today = LocalDate.now()
            val home = ctx.packageName
            fun total(m: Map<String, Long>) = m.filterKeys { it != home && !it.startsWith("com.android.systemui") }.values.sum()
            val t = repo.usageExact(dayStart(today), now).filterKeys { it != home && !it.startsWith("com.android.systemui") }
            val y = total(repo.usageExact(dayStart(today.minusDays(1)), now - 86_400_000L))
            val week = (6 downTo 1).map { d -> val day = today.minusDays(d.toLong()); pastDays.getOrPut(day.toString()) { total(repo.usageExact(dayStart(day), dayStart(day.plusDays(1)))) } } + t.values.sum()
            var unlocks = 0
            try { val ev = ctx.getSystemService(UsageStatsManager::class.java)!!.queryEvents(dayStart(today), now); val e = UsageEvents.Event()
                while (ev.hasNextEvent()) { ev.getNextEvent(e); if (e.eventType == UsageEvents.Event.KEYGUARD_HIDDEN) unlocks++ } } catch (_: Exception) {}
            Snap(t.values.sum(), y, t.entries.sortedByDescending { it.value }.take(4).map { it.key to it.value }, unlocks, week, now)
        }) { s -> busy = false; if (s != null) { snap = s; done() } }
    }
}

/** Screen time today: total, against yesterday, unlocks, top apps; taller sizes add the last 7 days. */
class ScreenTimeWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    private val repo = AppRepository.get(ctx)
    override fun drawContent(c: Canvas, r: RectF) {
        c.drawText("Screen time", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        if (!repo.hasUsageAccess()) { val pt = text(p.text1, 16f, Type.medium); c.drawText(fit("Tap to allow usage access", pt, r.width()), r.left, r.top + Theme.dp(50), pt)
            c.drawText(fit("Stays on this phone", text(p.text3, 13f), r.width()), r.left, r.top + Theme.dp(72), text(p.text3, 13f)); return }
        ScreenStats.refresh(context) { invalidate() }
        val s = ScreenStats.snap ?: run { c.drawText("Counting…", r.left, r.top + Theme.dp(50), text(p.text3, 15f)); return }
        val big = text(p.text1, 30f, Type.semibold, tab = true)
        c.drawText(hm(s.today), r.left, r.top + Theme.dp(52), big)
        val diff = s.today - s.sameTimeYesterday
        val sub = (if (diff >= 0) "${hm(diff)} more" else "${hm(-diff)} less") + " than yesterday · ${s.unlocks} unlocks"
        c.drawText(fit(sub, text(p.text3, 13f), r.width()), r.left, r.top + Theme.dp(72), text(p.text3, 13f, tab = true))
        var y = r.top + Theme.dp(88)
        val showWeek = r.height() > Theme.dp(230)
        val rowsEnd = if (showWeek) r.bottom - Theme.dp(96) else r.bottom
        val max = s.top.firstOrNull()?.second?.coerceAtLeast(1) ?: 1
        for ((pkg, ms) in s.top) {
            if (y + Theme.dp(26) > rowsEnd) break
            val cy = y + Theme.dp(13)
            repo.findByPackage(pkg)?.let { c.drawBitmap(repo.icon(it, Theme.dpi(20)), r.left, cy - Theme.dp(10), null) }
            val name = repo.findByPackage(pkg)?.label ?: pkg.substringAfterLast('.')
            val tp = text(p.text3, 12f, tab = true).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(hm(ms), r.right, base(tp, cy), tp)
            val nameW = r.width() * 0.32f
            val np = text(p.text1, 13f); c.drawText(fit(name, np, nameW), r.left + Theme.dp(28), base(np, cy), np)
            val bl = r.left + Theme.dp(32) + nameW; val br = r.right - Theme.dp(52)
            c.drawRoundRect(bl, cy - Theme.dp(3), br, cy + Theme.dp(3), Theme.dp(3), Theme.dp(3), Theme.fill(p.surface3))
            c.drawRoundRect(bl, cy - Theme.dp(3), bl + (br - bl) * ms / max, cy + Theme.dp(3), Theme.dp(3), Theme.dp(3), Theme.fill(p.accent))
            y += Theme.dp(26)
        }
        if (showWeek) Charts.bars(c, RectF(r.left, r.bottom - Theme.dp(84), r.right, r.bottom), s.week, last7Labels(), p, ::text) { hm(it) }
    }
    private fun last7Labels() = (6 downTo 0).map { LocalDate.now().minusDays(it.toLong()).dayOfWeek.name.take(1) }
    override fun onTap(x: Float, y: Float) { if (!repo.hasUsageAccess()) cb.startSafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
}

/** Small bar charts shared by widgets. */
object Charts {
    fun bars(c: Canvas, r: RectF, values: List<Long>, labels: List<String>, p: me.khanamir.lifeos.theme.Palette, text: (Int, Float, android.graphics.Typeface, Boolean) -> Paint, fmt: (Long) -> String) {
        val n = values.size; if (n == 0) return
        val max = (values.maxOrNull() ?: 1L).coerceAtLeast(1L)
        val labelH = Theme.dp(16); val top = r.top + Theme.dp(14)
        val gap = Theme.dp(8); val bw = (r.width() - gap * (n - 1)) / n
        val avg = values.average()
        values.forEachIndexed { i, v ->
            val x = r.left + i * (bw + gap); val h = (r.bottom - labelH - top) * v / max
            val last = i == n - 1
            c.drawRoundRect(x, r.bottom - labelH - h.coerceAtLeast(Theme.dp(3)), x + bw, r.bottom - labelH, Theme.dp(4), Theme.dp(4), Theme.fill(if (last) p.accent else p.surface3))
            val lp = text(if (last) p.text1 else p.text3, 11f, Type.medium, false).apply { textAlign = Paint.Align.CENTER }
            c.drawText(labels.getOrElse(i) { "" }, x + bw / 2, r.bottom, lp)
        }
        val tp = text(p.text3, 11f, Type.regular, true)
        c.drawText("Average ${fmt(avg.toLong())}", r.left, r.top + Theme.dp(10), tp)
    }
}

/** Phone stats: battery and temperature, storage, memory, network, time since restart. */
class PhoneStatsWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    private val tick = Runnable { invalidate() }
    override fun drawContent(c: Canvas, r: RectF) {
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val pct = b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 0
        val temp = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val charging = (b?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) ?: 0) == BatteryManager.BATTERY_STATUS_CHARGING
        val st = StatFs(Environment.getDataDirectory().path); val total = st.totalBytes; val free = st.availableBytes
        val am = context.getSystemService(ActivityManager::class.java); val mi = ActivityManager.MemoryInfo(); am?.getMemoryInfo(mi)
        val cm = context.getSystemService(ConnectivityManager::class.java); val nc = cm?.getNetworkCapabilities(cm.activeNetwork)
        val net = when { nc == null -> "Offline"; nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"; else -> "Online" }
        val up = SystemClock.elapsedRealtime() / 3_600_000
        c.drawText("Phone", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        val rows = listOf(
            Triple("Battery", "$pct%" + if (charging) " · charging" else "", pct / 100f),
            Triple("Temperature", String.format(Locale.US, "%.1f°C", temp), (temp / 50f).coerceIn(0f, 1f)),
            Triple("Storage", "${gb(total - free)} of ${gb(total)}", ((total - free).toFloat() / total).coerceIn(0f, 1f)),
            Triple("Memory", "${gb(mi.totalMem - mi.availMem)} of ${gb(mi.totalMem)}", ((mi.totalMem - mi.availMem).toFloat() / mi.totalMem.coerceAtLeast(1)).coerceIn(0f, 1f)),
        )
        val rh = ((r.bottom - Theme.dp(18) - (r.top + Theme.dp(26))) / rows.size).coerceAtMost(Theme.dp(40))
        rows.forEachIndexed { i, (k, v, f) ->
            val y = r.top + Theme.dp(26) + i * rh
            val lp = text(p.text3, 12f); c.drawText(k, r.left, y + Theme.dp(12), lp)
            val vp = text(p.text1, 13f, Type.medium, tab = true).apply { textAlign = Paint.Align.RIGHT }; c.drawText(fit(v, vp, r.width() * 0.6f), r.right, y + Theme.dp(12), vp)
            if (rh >= Theme.dp(26)) { val by = y + Theme.dp(18)
                c.drawRoundRect(r.left, by, r.right, by + Theme.dp(4), Theme.dp(2), Theme.dp(2), Theme.fill(p.surface3))
                c.drawRoundRect(r.left, by, r.left + r.width() * f, by + Theme.dp(4), Theme.dp(2), Theme.dp(2), Theme.fill(if (f > 0.85f && k != "Battery") 0xFFE5484D.toInt() else p.accent)) }
        }
        c.drawText(fit("$net · up ${if (up >= 24) "${up / 24}d ${up % 24}h" else "${up}h"}", text(p.text3, 12f), r.width()), r.left, r.bottom, text(p.text3, 12f, tab = true))
        removeCallbacks(tick); postDelayed(tick, 30_000)
    }
    private fun gb(b: Long) = String.format(Locale.US, if (b >= 10L shl 30) "%.0f GB" else "%.1f GB", b / 1073741824.0)
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onTap(x: Float, y: Float) { cb.startSafely(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
}

/** How much of today, this week, this month and this year has already gone. */
class ProgressWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    private val tick = Runnable { invalidate() }
    override fun drawContent(c: Canvas, r: RectF) {
        val now = LocalDateTime.now(); val d = now.toLocalDate()
        fun frac(a: LocalDateTime, b: LocalDateTime) = (ChronoUnit.SECONDS.between(a, now).toDouble() / ChronoUnit.SECONDS.between(a, b)).toFloat().coerceIn(0f, 1f)
        val wk = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay()
        val rows = listOf(
            "Today" to frac(d.atStartOfDay(), d.plusDays(1).atStartOfDay()),
            "This week" to frac(wk, wk.plusWeeks(1)),
            "This month" to frac(d.withDayOfMonth(1).atStartOfDay(), d.withDayOfMonth(1).plusMonths(1).atStartOfDay()),
            "This year" to frac(d.withDayOfYear(1).atStartOfDay(), d.withDayOfYear(1).plusYears(1).atStartOfDay()),
        )
        c.drawText("Time gone", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        val rh = (r.bottom - (r.top + Theme.dp(24))) / rows.size
        rows.forEachIndexed { i, (k, f) ->
            val y = r.top + Theme.dp(24) + i * rh; val cy = y + rh / 2
            val lp = text(p.text1, 13f); c.drawText(k, r.left, base(lp, cy - Theme.dp(6)), lp)
            val vp = text(p.text2, 13f, Type.medium, tab = true).apply { textAlign = Paint.Align.RIGHT }
            c.drawText("${(f * 100).toInt()}%", r.right, base(vp, cy - Theme.dp(6)), vp)
            val by = cy + Theme.dp(4)
            c.drawRoundRect(r.left, by, r.right, by + Theme.dp(6), Theme.dp(3), Theme.dp(3), Theme.fill(p.surface3))
            c.drawRoundRect(r.left, by, r.left + r.width() * f, by + Theme.dp(6), Theme.dp(3), Theme.dp(3), Theme.fill(p.accent))
        }
        removeCallbacks(tick); postDelayed(tick, 60_000)
    }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
}

/** One line to keep you moving, a new one each hour; tap for the next. Add your own lines. */
class MotivationWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    companion object {
        val LINES = listOf(
            "Less scrolling. More building.", "Ship something small today.", "The work you avoid is the work that matters.",
            "One focused hour beats a distracted day.", "Write the code. Then make it better.", "Your future self is watching this hour.",
            "Done is a habit. Start it now.", "Discipline is choosing what you want most over what you want now.",
            "Small steps, every day, compound.", "Learn one thing deeply today.", "Make it work, make it right, make it fast.",
            "Nobody is coming to do it for you.", "Plan less. Execute more.", "Protect your mornings.", "Finish what you started.",
            "Health, family, craft. In that order.", "The best time was yesterday. The next best is now.", "Be the one who shows up.",
            "Read the docs. Then build.", "Comfort is the enemy of progress.", "Time is the only thing you can't earn back.",
            "Ask: what is the one thing that makes everything else easier?", "Consistency beats intensity.", "Build in public. Learn in public."
        )
    }
    private fun all(): List<String> { val a = prefs.json("motivation").optJSONArray("mine") ?: JSONArray(); return List(a.length()) { a.getString(it) } + LINES }
    override fun drawContent(c: Canvas, r: RectF) {
        val l = all(); val off = prefs.json("motivation").optInt("off")
        val line = l[((System.currentTimeMillis() / 3_600_000 + off) % l.size).toInt()]
        val size = if (r.height() < Theme.dp(60)) 17f else 22f
        val pt = text(p.text1, size, Type.semibold)
        val words = line.split(" "); val lines = ArrayList<String>(); var cur = ""
        for (w in words) { val t = if (cur.isEmpty()) w else "$cur $w"; if (pt.measureText(t) > r.width() && cur.isNotEmpty()) { lines.add(cur); cur = w } else cur = t }; lines.add(cur)
        val lh = Theme.sp(size) * 1.3f; val maxL = (r.height() / lh).toInt().coerceAtLeast(1)
        val shown = lines.take(maxL); var y = r.centerY() - (shown.size - 1) * lh / 2
        shown.forEach { c.drawText(it, r.left, base(pt, y), pt); y += lh }
    }
    override fun onTap(x: Float, y: Float) { val o = prefs.json("motivation"); o.put("off", o.optInt("off") + 1); prefs.setJson("motivation", o); invalidate() }
    override fun configActions(): List<Pair<String, () -> Unit>> = listOf("Add your own line" to {
        Sheet(cb.overlay).title("Your line", "Shown in rotation with the others").input("I build every day") { v -> if (v.isNotBlank()) { val o = prefs.json("motivation"); val a = o.optJSONArray("mine") ?: JSONArray(); a.put(v.trim()); o.put("mine", a); prefs.setJson("motivation", o); invalidate() } }.show()
    })
}

/** Habits: tap a habit to tick today; the dots show the last 7 days; streak on the right. */
class HabitsWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    private val rows = ArrayList<Pair<RectF, Int>>()
    private val addBtn = RectF()
    private fun habits(): JSONArray = prefs.json("habits").optJSONArray("h") ?: JSONArray().apply {
        listOf("Workout", "Read 20 pages", "Code 2 hours", "No phone after 11").forEach { put(JSONObject().put("n", it).put("d", JSONArray())) } }
    private fun save(a: JSONArray) = prefs.setJson("habits", JSONObject().put("h", a))
    private fun days(o: JSONObject): Set<String> { val a = o.optJSONArray("d") ?: JSONArray(); return (0 until a.length()).map { a.getString(it) }.toSet() }
    private fun streak(s: Set<String>): Int { var n = 0; var d = LocalDate.now(); if (d.toString() !in s) d = d.minusDays(1); while (d.toString() in s) { n++; d = d.minusDays(1) }; return n }

    override fun drawContent(c: Canvas, r: RectF) {
        val a = habits()
        c.drawText("Habits", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        addBtn.set(r.right - Theme.dp(28), r.top - Theme.dp(4), r.right + Theme.dp(4), r.top + Theme.dp(28))
        Glyphs.draw(c, Glyphs.PLUS, addBtn.centerX(), addBtn.centerY(), Theme.dp(18), p.text2)
        rows.clear()
        val top = r.top + Theme.dp(28); val n = a.length(); if (n == 0) return
        val rh = ((r.bottom - top) / n).coerceAtMost(Theme.dp(44)).coerceAtLeast(Theme.dp(24))
        val today = LocalDate.now()
        for (i in 0 until n) {
            val y = top + i * rh; if (y + rh > r.bottom + Theme.dp(4)) break
            val o = a.getJSONObject(i); val s = days(o); val cy = y + rh / 2
            rows.add(RectF(r.left, y, r.right, y + rh) to i)
            val done = today.toString() in s
            val box = Theme.dp(10)
            if (done) { c.drawCircle(r.left + box, cy, box, Theme.fill(p.accent)); Glyphs.draw(c, Glyphs.CHECK, r.left + box, cy, Theme.dp(13), p.onAccent, 2f) }
            else c.drawCircle(r.left + box, cy, box - Theme.dp(1), Theme.stroke(p.text3, 1.5f))
            val dotsW = Theme.dp(7 * 12f); val sp = text(p.text2, 12f, Type.medium, tab = true).apply { textAlign = Paint.Align.RIGHT }
            val st = streak(s); c.drawText(if (st > 0) "${st}d" else "", r.right, base(sp, cy), sp)
            val dx0 = r.right - Theme.dp(28) - dotsW
            for (k in 0 until 7) { val d = today.minusDays((6 - k).toLong()); c.drawCircle(dx0 + k * Theme.dp(12) + Theme.dp(4), cy, Theme.dp(4), Theme.fill(if (d.toString() in s) p.accent else p.surface3)) }
            val np = text(if (done) p.text2 else p.text1, 14f); c.drawText(fit(o.optString("n"), np, dx0 - r.left - Theme.dp(36)), r.left + Theme.dp(28), base(np, cy), np)
        }
    }
    override fun onTap(x: Float, y: Float) {
        val a = habits()
        if (addBtn.contains(x, y)) { Sheet(cb.overlay).title("New habit").input("Drink 3 L of water") { v -> if (v.isNotBlank()) { a.put(JSONObject().put("n", v.trim()).put("d", JSONArray())); save(a); invalidate() } }.show(); return }
        val (_, i) = rows.firstOrNull { it.first.contains(x, y) } ?: return
        val o = a.getJSONObject(i)
        if (x > content.left + Theme.dp(140)) {
            Sheet(cb.overlay).title(o.optString("n")).input("Habit", o.optString("n")) { v -> o.put("n", v.trim()); save(a); invalidate() }
                .button("Delete") { Sheet.back(cb.overlay); val b = JSONArray(); for (k in 0 until a.length()) if (k != i) b.put(a.get(k)); save(b); invalidate() }.show(); return
        }
        val t = LocalDate.now().toString(); val s = days(o).toMutableSet(); if (t in s) s.remove(t) else s.add(t)
        o.put("d", JSONArray(s.filter { LocalDate.parse(it).isAfter(LocalDate.now().minusDays(400)) }.sorted())); save(a); cb.haptic(); invalidate()
    }
}
