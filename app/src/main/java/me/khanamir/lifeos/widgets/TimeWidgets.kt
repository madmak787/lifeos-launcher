package me.khanamir.lifeos.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.format.DateFormat
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Ui
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.time.temporal.WeekFields
import java.util.Locale

private fun fmtInt(n: Long) = String.format(Locale.US, "%,d", n)

/** The poster's "time elapsed" banner, computed from your birth date. */
class LifespanWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    override val animated = true
    private val bigP = Fx.glowText(Ui.T1, 30f, Fonts.displayBold, 10f).apply { fontFeatureSettings = "'tnum' 1" }
    private val subP = Fx.label(Ui.T3, 10f)
    private val titleBig = Fx.glowText(Ui.T1, 15f, Fonts.display, 6f, 0.12f)
    private val on = Fx.glowFill(Ui.accent, 5f)
    private val off = Ui.fill(0xFF1A2629.toInt())
    private val ringP = Fx.glowStroke(Ui.accent, 2f, 6f)

    override fun drawContent(c: Canvas, r: RectF) {
        val birth = prefs.birthEpochDay
        val t = if (Fx.animate) Fx.t else 0f
        val compact = r.height() < Ui.dp(80)
        // Clock ring icon, sweeping hand
        val rr = if (compact) Ui.dp(14) else Ui.dp(20)
        val icx = r.left + rr; val icy = if (compact) r.centerY() else r.top + rr
        c.drawCircle(icx, icy, rr, ringP)
        val ang = Math.toRadians((t * 30.0) % 360 - 90)
        c.drawLine(icx, icy, icx + (rr * 0.65f * Math.cos(ang)).toFloat(), icy + (rr * 0.65f * Math.sin(ang)).toFloat(), ringP)
        c.drawLine(icx, icy, icx, icy - rr * 0.45f, ringP)
        val tx = icx + rr + Ui.dp(12)

        if (birth < 0) {
            c.drawText("TIME ELAPSED", tx, icy - Ui.dp(2), titleBig)
            c.drawText("TAP TO SET YOUR BIRTH DATE", tx, icy + Ui.dp(16), subP)
            return
        }
        val b = LocalDate.ofEpochDay(birth)
        val today = LocalDate.now()
        val end = b.plusYears(prefs.horizonYears.toLong())
        val total = ChronoUnit.DAYS.between(b, end).toDouble().coerceAtLeast(1.0)
        val lived = ChronoUnit.DAYS.between(b, today).toDouble().coerceIn(0.0, total)
        val pct = lived / total
        val label = String.format(Locale.US, "%.1f%%", pct * 100)

        if (compact) {
            bigP.textSize = Ui.sp(20)
            val lw = bigP.measureText(label)
            c.drawText(label, tx, baseline(bigP, r.centerY()), bigP)
            drawBar(c, tx + lw + Ui.dp(14), r.centerY() - Ui.dp(6), r.right, Ui.dp(12), pct, t)
            return
        }
        c.drawText("TIME ELAPSED", tx, icy - Ui.dp(3), titleBig)
        c.drawText("NON-RENEWABLE RESOURCE", tx, icy + Ui.dp(14), subP)
        bigP.textSize = Ui.sp(30)
        c.drawText(label, r.right - bigP.measureText(label), icy + Ui.dp(10), bigP)
        val barTop = icy + rr + Ui.dp(16)
        drawBar(c, r.left, barTop, r.right, Ui.dp(16), pct, t)
        val weeksLived = (lived / 7).toLong()
        val weeksLeft = ((total - lived) / 7).toLong()
        c.drawText("${fmtInt(weeksLived)} WEEKS LIVED", r.left, r.bottom - Ui.dp(2), subP)
        val rt = "${fmtInt(weeksLeft)} LEFT · ${prefs.horizonYears}Y HORIZON"
        c.drawText(rt, r.right - subP.measureText(rt), r.bottom - Ui.dp(2), subP)
    }

    /** Slanted glowing segments like the poster, with a light running over the filled part. */
    private fun drawBar(c: Canvas, left: Float, top: Float, right: Float, h: Float, pct: Double, t: Float) {
        val w = right - left
        val gap = Ui.dp(4); val seg = Ui.dp(9)
        val n = ((w + gap) / (seg + gap)).toInt().coerceAtLeast(10)
        val f = pct * n
        val sw = (w - gap * (n - 1)) / n
        val skew = h * 0.35f
        val run = Fx.fract(t * 0.35f) * (f.toFloat() + 6f) - 3f
        for (i in 0 until n) {
            val x = left + i * (sw + gap)
            val path = android.graphics.Path().apply {
                moveTo(x + skew, top); lineTo(x + sw, top); lineTo(x + sw - skew, top + h); lineTo(x, top + h); close()
            }
            if (i < f) {
                val near = 1f - (kotlin.math.abs(i - run) / 3f).coerceAtMost(1f)
                on.color = blend(Ui.accent, 0xFFFFFFFF.toInt(), near * 0.55f)
                on.alpha = if (i + 1 > f) (155 * (f - i)).toInt() + 100 else 255
                c.drawPath(path, on)
            } else c.drawPath(path, off)
        }
    }

    private fun blend(a: Int, b: Int, k: Float): Int {
        val r = ((a shr 16 and 255) * (1 - k) + (b shr 16 and 255) * k).toInt()
        val g = ((a shr 8 and 255) * (1 - k) + (b shr 8 and 255) * k).toInt()
        val bl = ((a and 255) * (1 - k) + (b and 255) * k).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    override fun onTap(x: Float, y: Float) = askBirth()

    override fun configActions() = listOf(
        act("Set birth date") { askBirth() },
        act("Set horizon (years)") {
            Sheet(host.overlayRoot).title("Horizon", "How many years the meter counts towards")
                .input("80", prefs.horizonYears.toString(), numeric = true) { v ->
                    v.toIntOrNull()?.takeIf { it in 30..120 }?.let { prefs.horizonYears = it; invalidate() }
                }.show()
        }
    )

    private fun askBirth() {
        val cur = if (prefs.birthEpochDay >= 0) LocalDate.ofEpochDay(prefs.birthEpochDay).toString() else ""
        Sheet(host.overlayRoot).title("Birth date", "Format YYYY-MM-DD. Kept in app storage on this phone, excluded from cloud backup.")
            .input("1994-12-20", cur) { v ->
                try {
                    val d = LocalDate.parse(v.trim())
                    if (!d.isAfter(LocalDate.now())) { prefs.birthEpochDay = d.toEpochDay(); invalidate() }
                } catch (_: Exception) {}
            }.show()
    }
}

class ClockWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    override val animated = true
    private val timeP = Fx.glowText(Ui.T1, 64f, Fonts.display, 14f).apply { fontFeatureSettings = "'tnum' 1" }
    private val colonP = Fx.glowText(Ui.accent, 64f, Fonts.display, 14f)
    private val dateP = Fx.label(Ui.T2, 12f)
    private val track = Ui.fill(0xFF1A2629.toInt())
    private val head = Fx.glowFill(Ui.accent, 8f)

    override fun drawContent(c: Canvas, r: RectF) {
        val now = LocalDateTime.now()
        val h24 = DateFormat.is24HourFormat(context)
        val hh = now.format(DateTimeFormatter.ofPattern(if (h24) "HH" else "h"))
        val mm = now.format(DateTimeFormatter.ofPattern("mm"))
        val week = now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        val date = now.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())).uppercase()
        val meta = "WEEK $week · DAY ${now.dayOfYear}"
        val compact = r.height() < Ui.dp(80)
        val size = minOf(r.height() * if (compact) 0.62f else 0.46f, r.width() * 0.22f)
        timeP.textSize = size; colonP.textSize = size
        val blink = !Fx.animate || (System.currentTimeMillis() / 500) % 2 == 0L
        val y = if (compact) baseline(timeP, r.centerY()) else capTop(timeP, r.top + Ui.dp(6))
        var x = r.left
        c.drawText(hh, x, y, timeP); x += timeP.measureText(hh)
        colonP.alpha = if (blink) 255 else 70
        c.drawText(":", x, y, colonP); x += colonP.measureText(":")
        c.drawText(mm, x, y, timeP); x += timeP.measureText(mm)
        if (!h24) c.drawText(now.format(DateTimeFormatter.ofPattern("a", Locale.US)).uppercase(), x + Ui.dp(6), y, dateP)
        if (compact) {
            dateP.textAlign = Paint.Align.RIGHT
            c.drawText(date, r.right, r.centerY() - Ui.dp(2), dateP)
            c.drawText(meta, r.right, r.centerY() + Ui.dp(16), dateP)
            dateP.textAlign = Paint.Align.LEFT
            return
        }
        // seconds sweep
        val sec = (now.second + now.nano / 1e9f) / 60f
        val by = r.bottom - Ui.dp(26)
        c.drawRect(r.left, by, r.right, by + Ui.dp(2), track)
        c.drawRect(r.left, by, r.left + r.width() * sec, by + Ui.dp(2), Fx.glowFill(Ui.withAlpha(Ui.accent, 0.8f), 4f))
        c.drawCircle(r.left + r.width() * sec, by + Ui.dp(1), Ui.dp(3), head)
        c.drawText(date, r.left, r.bottom - Ui.dp(2), dateP)
        dateP.textAlign = Paint.Align.RIGHT
        c.drawText(meta, r.right, r.bottom - Ui.dp(2), dateP)
        dateP.textAlign = Paint.Align.LEFT
    }

    override fun onTap(x: Float, y: Float) {
        host.startSafely(android.content.Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
    }
}

class CyclesWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val label = Ui.text(Ui.T2, 13f, Fonts.mono)
    private val track = Ui.fill(0xFF1A2629.toInt())
    private val neutral = Fx.glowFill(Ui.withAlpha(Fx.BLUE, 0.85f), 3f)
    private val lead = Fx.glowFill(Ui.accent, 6f)
    private val valP = Ui.text(Ui.T1, 13f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.RIGHT }

    override fun drawContent(c: Canvas, r: RectF) {
        val now = LocalDateTime.now()
        val d = now.toLocalDate()
        val secOfDay = now.toLocalTime().toSecondOfDay().toDouble()
        val dayP = secOfDay / 86400.0
        val wf = WeekFields.of(Locale.getDefault())
        val dow = (d.get(wf.dayOfWeek()) - 1).toDouble()
        val weekP = (dow + dayP) / 7.0
        val monthP = (d.dayOfMonth - 1 + dayP) / d.lengthOfMonth()
        val yearP = (d.dayOfYear - 1 + dayP) / d.lengthOfYear()
        val rows = listOf("DAY" to dayP, "WEEK" to weekP, "MONTH" to monthP, "YEAR" to yearP)
        val rowH = r.height() / rows.size
        val labelW = label.measureText("MONTH") + Ui.dp(12)
        val valW = valP.measureText("100%") + Ui.dp(12)
        rows.forEachIndexed { i, (name, p) ->
            val cy = r.top + rowH * i + rowH / 2
            c.drawText(name, r.left, baseline(label, cy), label)
            val l = r.left + labelW; val rr = r.right - valW
            val h = Ui.dp(4)
            c.drawRect(l, cy - h / 2, rr, cy + h / 2, track)
            c.drawRect(l, cy - h / 2, l + ((rr - l) * p).toFloat(), cy + h / 2, if (i == 0) lead else neutral)
            c.drawText("${(p * 100).toInt()}%", r.right, baseline(valP, cy), valP)
        }
    }
}

class MonthWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val dayP = Ui.text(Ui.T1, 13f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val dimP = Ui.text(Ui.T3, 13f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val headP = Ui.text(Ui.T3, 11f, Fonts.mono).apply { textAlign = Paint.Align.CENTER }

    override fun drawContent(c: Canvas, r: RectF) {
        val today = LocalDate.now()
        val ym = YearMonth.from(today)
        val title = ym.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + ym.year
        val top = header(c, r, title, null)
        val first: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek
        val cellW = r.width() / 7
        val names = (0 until 7).map { first.plus(it.toLong()).getDisplayName(TextStyle.NARROW, Locale.getDefault()) }
        val headY = top + Ui.dp(14)
        names.forEachIndexed { i, s -> c.drawText(s, r.left + cellW * i + cellW / 2, headY, headP) }
        val startOffset = ((ym.atDay(1).dayOfWeek.value - first.value) + 7) % 7
        val weeks = Math.ceil((startOffset + ym.lengthOfMonth()) / 7.0).toInt()
        val gridTop = headY + Ui.dp(8)
        val cellH = (r.bottom - gridTop) / weeks
        for (day in 1..ym.lengthOfMonth()) {
            val idx = startOffset + day - 1
            val col = idx % 7; val row = idx / 7
            val cx = r.left + cellW * col + cellW / 2
            val cy = gridTop + cellH * row + cellH / 2
            val past = day < today.dayOfMonth
            c.drawText(day.toString(), cx, baseline(dayP, cy), if (past) dimP else dayP)
            if (day == today.dayOfMonth) {
                val s = minOf(cellW, cellH) * 0.42f
                Ui.brackets(c, RectF(cx - s, cy - s, cx + s, cy + s), Ui.accent, armDp = 4f, widthDp = 1.25f)
            }
        }
    }

    override fun onTap(x: Float, y: Float) {
        val i = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_APP_CALENDAR)
        host.startSafely(i)
    }
}

class PrinciplesWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private var offset = 0
    private val lineP = Fx.glowText(Ui.T1, 18f, Fonts.display, 6f, 0.04f)
    override val animated = true
    private var shownAt = -1f

    override fun drawContent(c: Canvas, r: RectF) {
        val list = prefs.principles()
        val idx = ((LocalDate.now().dayOfYear + offset) % list.size + list.size) % list.size
        val compact = r.height() < Ui.dp(80)
        var text = "> " + list[idx].uppercase()
        lineP.textSize = Ui.sp(if (compact) 14 else 17)
        while (lineP.measureText(text) > r.width() - Ui.dp(12) && text.length > 4) text = text.dropLast(2) + "…"
        if (shownAt < 0f) shownAt = Fx.t
        if (Fx.animate) {
            val n = ((Fx.t - shownAt) * 30f).toInt().coerceAtMost(text.length)
            text = text.take(n) + if ((Fx.t * 2).toInt() % 2 == 0) "_" else ""
        }
        if (compact) {
            c.drawText(text, r.left, baseline(lineP, r.centerY()), lineP)
            return
        }
        header(c, r, "Principle", "${idx + 1} of ${list.size}")
        c.drawText(text, r.left, baseline(lineP, r.centerY() + Ui.dp(10)), lineP)
    }

    override fun onTap(x: Float, y: Float) { offset++; shownAt = -1f; invalidate() }

    override fun configActions() = listOf(act("Edit principles") {
        Sheet(host.overlayRoot).title("Principles", "One per line is not possible in this field, so separate them with a semicolon")
            .input("Execution > intention; Build > consume", prefs.principles().joinToString("; ")) { v ->
                prefs.setPrinciples(v.split(";").map { it.trim() }.filter { it.isNotEmpty() }); invalidate()
            }.show()
    })
}

