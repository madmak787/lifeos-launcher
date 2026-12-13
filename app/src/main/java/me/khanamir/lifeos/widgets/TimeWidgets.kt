package me.khanamir.lifeos.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.format.DateFormat
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.ui.Fonts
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

/** The poster's "time elapsed" bar, computed from your birth date. */
class LifespanWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val bigP = Ui.text(Ui.T1, 32f, Fonts.ui, tabular = true)
    private val smallP = Ui.text(Ui.T2, 13f, Fonts.mono, tabular = true)
    private val on = Ui.fill(Ui.accent)
    private val off = Ui.fill(Ui.S3)

    override fun drawContent(c: Canvas, r: RectF) {
        val birth = prefs.birthEpochDay
        if (birth < 0) {
            val y = header(c, r, "Time elapsed", "non-renewable")
            c.drawText("Tap to set your birth date", r.left, y + Ui.dp(28), Ui.text(Ui.T1, 16f))
            c.drawText("Stored on this phone only", r.left, y + Ui.dp(50), metaP)
            return
        }
        val b = LocalDate.ofEpochDay(birth)
        val today = LocalDate.now()
        val end = b.plusYears(prefs.horizonYears.toLong())
        val total = ChronoUnit.DAYS.between(b, end).toDouble().coerceAtLeast(1.0)
        val lived = ChronoUnit.DAYS.between(b, today).toDouble().coerceIn(0.0, total)
        val pct = lived / total
        val compact = r.height() < Ui.dp(80)

        val barH = Ui.dp(if (compact) 10 else 14)

        if (compact) {
            val label = String.format(Locale.US, "%.1f%%", pct * 100)
            bigP.textSize = Ui.sp(22)
            val lw = bigP.measureText(label)
            c.drawText(label, r.left, baseline(bigP, r.centerY()), bigP)
            drawBar(c, r.left + lw + Ui.dp(16), r.centerY() - barH / 2, r.right, barH, pct)
            return
        }
        bigP.textSize = Ui.sp(32)
        var y = header(c, r, "Time elapsed", "${prefs.horizonYears}-year horizon")
        val big = String.format(Locale.US, "%.1f%%", pct * 100)
        y += Ui.dp(4)
        val by = capTop(bigP, y)
        c.drawText(big, r.left, by, bigP)
        c.drawText("of your life", r.left + bigP.measureText(big) + Ui.dp(8), by, smallP)
        val barTop = by + Ui.dp(14)
        drawBar(c, r.left, barTop, r.right, barH, pct)
        val weeksLived = (lived / 7).toLong()
        val weeksLeft = ((total - lived) / 7).toLong()
        c.drawText("${fmtInt(weeksLived)} weeks lived · ${fmtInt(weeksLeft)} left", r.left, r.bottom - Ui.dp(2), metaP)
    }

    /** Segmented bar: 6 dp segments with 3 dp gaps, the last filled one drawn partially. */
    private fun drawBar(c: Canvas, left: Float, top: Float, right: Float, h: Float, pct: Double) {
        val w = right - left
        val gap = Ui.dp(3)
        val seg = Ui.dp(6)
        val n = ((w + gap) / (seg + gap)).toInt().coerceAtLeast(10)
        val f = pct * n
        val sw = (w - gap * (n - 1)) / n
        for (i in 0 until n) {
            val x = left + i * (sw + gap)
            val rect = RectF(x, top, x + sw, top + h)
            when {
                i + 1 <= f -> c.drawRect(rect, on)
                i < f -> { c.drawRect(rect, off); val part = (f - i).toFloat(); c.drawRect(RectF(x, top, x + sw * part, top + h), on) }
                else -> c.drawRect(rect, off)
            }
        }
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
    private val timeP = Ui.text(Ui.T1, 64f, Fonts.ui, tabular = true)
    private val dateP = Ui.text(Ui.T2, 14f, Fonts.ui)

    override fun drawContent(c: Canvas, r: RectF) {
        val now = LocalDateTime.now()
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        val t = now.format(DateTimeFormatter.ofPattern(pattern))
        val week = now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        val date = now.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
        val meta = "Week $week · day ${now.dayOfYear}"
        val compact = r.height() < Ui.dp(80)
        timeP.textSize = minOf(r.height() * if (compact) 0.7f else 0.55f, r.width() * 0.3f)
        if (compact) {
            c.drawText(t, r.left, baseline(timeP, r.centerY()), timeP)
            val x = r.right
            val dp = Ui.text(Ui.T2, 14f).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(date, x, r.centerY() - Ui.dp(4), dp)
            c.drawText(meta, x, r.centerY() + Ui.dp(14), metaRight)
            return
        }
        val ty = capTop(timeP, r.top + Ui.dp(4))
        c.drawText(t, r.left - timeP.textSize * 0.04f, ty, timeP)
        if (pattern == "h:mm") {
            val ap = now.format(DateTimeFormatter.ofPattern("a", Locale.US)).lowercase()
            c.drawText(ap, r.left + timeP.measureText(t) + Ui.dp(6), ty, metaP)
        }
        c.drawText(date, r.left, r.bottom - Ui.dp(2), dateP)
        c.drawText(meta, r.right, r.bottom - Ui.dp(2), metaRight)
    }

    override fun onTap(x: Float, y: Float) {
        host.startSafely(android.content.Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
    }
}

class CyclesWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    private val label = Ui.text(Ui.T2, 13f, Fonts.mono)
    private val track = Ui.fill(Ui.S3)
    private val neutral = Ui.fill(Ui.T2)
    private val lead = Ui.fill(Ui.accent)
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
        val rows = listOf("Day" to dayP, "Week" to weekP, "Month" to monthP, "Year" to yearP)
        val rowH = r.height() / rows.size
        val labelW = label.measureText("Month") + Ui.dp(12)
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
    private val lineP = Ui.text(Ui.T1, 18f, Fonts.ui)

    override fun drawContent(c: Canvas, r: RectF) {
        val list = prefs.principles()
        val idx = ((LocalDate.now().dayOfYear + offset) % list.size + list.size) % list.size
        val compact = r.height() < Ui.dp(80)
        var text = list[idx]
        lineP.textSize = Ui.sp(if (compact) 17 else 22)
        while (lineP.measureText(text) > r.width() && text.length > 4) text = text.dropLast(2) + "…"
        if (compact) {
            c.drawText(text, r.left, baseline(lineP, r.centerY()), lineP)
            return
        }
        header(c, r, "Principle", "${idx + 1} of ${list.size}")
        c.drawText(text, r.left, baseline(lineP, r.centerY() + Ui.dp(10)), lineP)
    }

    override fun onTap(x: Float, y: Float) { offset++; invalidate() }

    override fun configActions() = listOf(act("Edit principles") {
        Sheet(host.overlayRoot).title("Principles", "One per line is not possible in this field, so separate them with a semicolon")
            .input("Execution > intention; Build > consume", prefs.principles().joinToString("; ")) { v ->
                prefs.setPrinciples(v.split(";").map { it.trim() }.filter { it.isNotEmpty() }); invalidate()
            }.show()
    })
}

