package me.khanamir.lifeos.widgets

import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.Jobs
import me.khanamir.lifeos.feed.Net
import me.khanamir.lifeos.standby.StandbyView
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import org.json.JSONArray
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Three small moments, each at most once a day, all dismissed with a tap:
 *  - Morning (first time you come home after 5 AM): greeting, today's three tasks, next alarm, yesterday's screen time
 *  - Night (after 9 PM): one journal question, answered by voice or typing, saved to Notes
 *  - Weekly review (Sunday evening or Monday morning): screen time vs last week, focus, habits, jobs, notes
 */
object Moments {
    private val prompts = listOf("What did you build today?", "What did you learn today?", "What moved you forward today?", "What will you do first tomorrow?",
        "What are you grateful for today?", "What would you do differently today?", "Who helped you today?", "What drained your time today?")

    /** Call when the home screen resumes. Shows at most one moment. */
    fun check(host: ViewGroup, onFocus: (Int) -> Unit) {
        val ctx = host.context; val p = Prefs.get(ctx); if (!p.moments) return
        val today = LocalDate.now(); val now = LocalTime.now(); val o = p.json("moments")
        val dow = today.dayOfWeek
        val weekKey = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        when {
            ((dow == DayOfWeek.SUNDAY && now.hour >= 18) || (dow == DayOfWeek.MONDAY && now.hour in 5..12)) && o.optString("week") != weekKey -> { mark(p, "week", weekKey); weekly(host) }
            now.hour in 5..11 && o.optString("morning") != today.toString() -> { mark(p, "morning", today.toString()); morning(host, onFocus) }
            now.hour >= 21 && o.optString("night") != today.toString() -> { mark(p, "night", today.toString()); night(host) }
        }
    }
    private fun mark(p: Prefs, k: String, v: String) { val o = p.json("moments"); o.put(k, v); p.setJson("moments", o) }

    // ---- Shared card ------------------------------------------------------------------------
    private class Card(ctx: Context) : FrameLayout(ctx) {
        val body = LinearLayout(ctx)
        init {
            val p = Theme.p
            setBackgroundColor(Theme.withAlpha(p.bg, 0.72f)); isClickable = true; setOnClickListener { dismiss() }
            body.orientation = LinearLayout.VERTICAL; body.background = roundBg(p.surface, 32f); body.isClickable = true
            body.setPadding(Theme.dpi(24), Theme.dpi(24), Theme.dpi(24), Theme.dpi(20))
            addView(body, LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(Theme.dpi(20), 0, Theme.dpi(20), 0) })
            alpha = 0f; body.translationY = Theme.dp(30)
        }
        fun show(host: ViewGroup) { host.addView(this, ViewGroup.LayoutParams(-1, -1)); animate().alpha(1f).setDuration(Theme.ENTER).start(); body.animate().translationY(0f).setDuration(Theme.ENTER + 80).setInterpolator(Theme.EASE).start() }
        fun dismiss() { animate().alpha(0f).setDuration(Theme.FAST).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start() }
        fun title(t: String, sub: String? = null) {
            val p = Theme.p
            sub?.let { body.addView(TextView(context).apply { Theme.style(this, p.text3, 14f, Type.medium); text = it }) }
            body.addView(TextView(context).apply { Theme.style(this, p.text1, 28f, Type.semibold); text = t; setPadding(0, Theme.dpi(2), 0, Theme.dpi(14)) })
        }
        fun line(label: String, value: String, strong: Boolean = false) {
            val p = Theme.p
            body.addView(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Theme.dpi(7), 0, Theme.dpi(7))
                addView(TextView(context).apply { Theme.style(this, p.text2, 15f); text = label }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(context).apply { Theme.style(this, if (strong) p.text1 else p.text2, 15f, if (strong) Type.semibold else Type.medium); text = value; fontFeatureSettings = "tnum" }) })
        }
        fun note(t: String) { body.addView(TextView(context).apply { Theme.style(this, Theme.p.text2, 15f); text = t; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(4), 0, Theme.dpi(4)) }) }
        fun buttons(vararg b: Pair<String, () -> Unit>) {
            val p = Theme.p
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, Theme.dpi(18), 0, 0) }
            b.forEachIndexed { i, (t, a) -> val primary = i == b.size - 1
                row.addView(TextView(context).apply { Theme.style(this, if (primary) p.onAccent else p.text1, 15f, Type.medium); text = t; gravity = Gravity.CENTER
                    setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0); background = roundBg(if (primary) p.accent else p.surface2, 22f); setOnClickListener { dismiss(); a() } },
                    LinearLayout.LayoutParams(-2, Theme.dpi(44)).apply { leftMargin = Theme.dpi(8) }) }
            body.addView(row)
        }
    }

    private fun hm(ms: Long): String { val m = ms / 60000; return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" }
    private fun dayStart(d: LocalDate) = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // ---- Morning ------------------------------------------------------------------------------
    fun morning(host: ViewGroup, onFocus: (Int) -> Unit) {
        val ctx = host.context; val p = Prefs.get(ctx)
        val c = Card(ctx)
        val name = p.userName.trim()
        c.title(if (name.isNotEmpty()) "Good morning, $name" else "Good morning", LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())))
        val tasks = p.json("directives").optJSONArray("items") ?: JSONArray()   // unfinished tasks carry over from yesterday
        val open = (0 until tasks.length()).map { tasks.getJSONObject(it) }.filter { it.optString("t").isNotBlank() && !it.optBoolean("d") }.map { it.optString("t") }
        if (open.isNotEmpty()) { c.note("Today"); open.take(3).forEach { c.line("•  $it", "", false) } } else c.note("No tasks yet. Three things that matter today?")
        StandbyView.nextAlarm(ctx)?.let { c.line("Next alarm", it) }
        Utility.weather(ctx)?.takeIf { it.ageMin < 6 * 60 }?.let { w ->
            val deg = { v: Double -> if (p.useFahrenheit) "${Math.round(v * 9 / 5 + 32)}°" else "${Math.round(v)}°" }
            c.line("Weather", "${deg(w.temp)} ${Utility.describe(w.code)} · ${deg(w.hi)}/${deg(w.lo)}" + if (w.rainMax >= 40) " · rain ${w.rainMax}%" else "")
            w.aqi?.takeIf { it > 100 }?.let { c.line("Air", "AQI $it · ${Utility.aqiShort(it)}") }
        }
        c.line("Lifespan", lifeLine(p))
        val habits = p.json("habits").optJSONArray("h")?.length() ?: 0
        if (habits > 0) c.line("Habits to tick", "$habits")
        val repo = AppRepository.get(ctx)
        val ySlot = TextView(ctx)
        if (repo.hasUsageAccess()) { c.line("Screen time yesterday", "…"); val row = c.body.getChildAt(c.body.childCount - 1) as LinearLayout; val v = row.getChildAt(1) as TextView
            Net.async({ val y = LocalDate.now().minusDays(1); repo.usageExact(dayStart(y), dayStart(LocalDate.now())).filterKeys { it != ctx.packageName }.values.sum() }) { ms -> v.text = ms?.let { hm(it) } ?: "—" } }
        @Suppress("UNUSED_VARIABLE") val u = ySlot
        c.buttons("Later" to {}, "Focus 50 min" to { onFocus(50) })
        c.show(host)
    }
    private fun lifeLine(p: Prefs): String {
        if (p.birthEpochDay < 0) return "Set your birth date in the Lifespan widget"
        val b = LocalDate.ofEpochDay(p.birthEpochDay); val total = java.time.temporal.ChronoUnit.DAYS.between(b, b.plusYears(p.horizonYears.toLong())).toDouble()
        val lived = java.time.temporal.ChronoUnit.DAYS.between(b, LocalDate.now()).toDouble()
        return String.format(Locale.US, "%.1f%% · %,d weeks left", lived / total * 100, ((total - lived) / 7).toLong())
    }

    // ---- Night journal -------------------------------------------------------------------------
    fun night(host: ViewGroup) {
        val ctx = host.context
        val q = prompts[(LocalDate.now().dayOfYear) % prompts.size]
        val c = Card(ctx)
        c.title(q, "Journal · a minute before you sleep")
        c.note("Speak or type an answer. It's saved in Notes, on this phone only.")
        c.buttons("Not tonight" to {}, "Type" to {
            me.khanamir.lifeos.ui.Sheet(host).title(q).input("Write a few words", multiline = true) { t -> if (t.isNotBlank()) Notebook.add(ctx, "Journal · $q\n${t.trim()}") }.show()
        }, "Speak" to { Voice.listen(ctx, q) { t -> Notebook.add(ctx, "Journal · $q\n$t"); (host as? ViewGroup)?.let { me.khanamir.lifeos.ui.Snack.show(it, "Saved to Notes") } } })
        c.show(host)
    }

    // ---- Weekly review ---------------------------------------------------------------------------
    fun weekly(host: ViewGroup) {
        val ctx = host.context; val p = Prefs.get(ctx)
        val c = Card(ctx)
        val monday = LocalDate.now().let { if (it.dayOfWeek == DayOfWeek.MONDAY && LocalTime.now().hour < 13) it.minusWeeks(1) else it }.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val end = monday.plusDays(7)
        c.title("Your week", "${monday.format(DateTimeFormatter.ofPattern("d MMM"))} – ${end.minusDays(1).format(DateTimeFormatter.ofPattern("d MMM"))}")
        // Focus sessions
        val fdays = p.json("focus").optJSONObject("days")
        val focus = (0 until 7).sumOf { fdays?.optInt(monday.plusDays(it.toLong()).toString(), 0) ?: 0 }
        val focusPrev = (0 until 7).sumOf { fdays?.optInt(monday.minusDays(7).plusDays(it.toLong()).toString(), 0) ?: 0 }
        c.line("Focus sessions", "$focus" + delta(focus - focusPrev), true)
        // Habits
        val h = p.json("habits").optJSONArray("h") ?: JSONArray()
        if (h.length() > 0) {
            var done = 0; for (i in 0 until h.length()) { val d = h.getJSONObject(i).optJSONArray("d") ?: JSONArray(); for (k in 0 until d.length()) { val day = LocalDate.parse(d.getString(k)); if (!day.isBefore(monday) && day.isBefore(end)) done++ } }
            c.line("Habits kept", "${done * 100 / (h.length() * 7)}%", true)
        }
        // Jobs and notes
        val applied = Jobs.tracked(ctx).count { it.status >= 1 && it.updated >= dayStart(monday) && it.updated < dayStart(end) }
        if (applied > 0 || Jobs.tracked(ctx).isNotEmpty()) c.line("Jobs applied", "$applied")
        val notes = Notebook.all(ctx).count { it.ts >= dayStart(monday) && it.ts < dayStart(end) }
        c.line("Notes captured", "$notes")
        // Screen time: this week vs last, worked out in the background
        val repo = AppRepository.get(ctx)
        if (repo.hasUsageAccess()) {
            c.line("Screen time", "…", true); val v = (c.body.getChildAt(c.body.childCount - 1) as LinearLayout).getChildAt(1) as TextView
            Net.async({
                fun week(m: LocalDate) = (0 until 7).sumOf { d -> val day = m.plusDays(d.toLong()); if (day.isAfter(LocalDate.now())) 0L else repo.usageExact(dayStart(day), dayStart(day.plusDays(1))).filterKeys { it != ctx.packageName }.values.sum() }
                week(monday) to week(monday.minusWeeks(1))
            }) { r -> if (r != null) { val (a, b) = r; v.text = hm(a / 7) + " a day" + if (b > 0) "  " + (if (a <= b) "↓" else "↑") + " ${hm(kotlin.math.abs(a - b) / 7)}" else "" } }
        }
        c.note(if (focus >= focusPrev && focus > 0) "More focus than last week. Keep the streak." else if (focus == 0) "No focus sessions yet. One 25-minute block tomorrow is enough to start." else "A lighter week. Pick one block a day this week.")
        c.buttons("Close" to {})
        c.show(host)
    }
    private fun delta(d: Int) = when { d > 0 -> "  ↑ $d"; d < 0 -> "  ↓ ${-d}"; else -> "" }
    @Suppress("unused") private fun unusedCanvas(c: Canvas, v: View) = Unit
}
