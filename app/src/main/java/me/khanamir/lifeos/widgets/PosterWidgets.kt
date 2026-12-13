package me.khanamir.lifeos.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Ui
import org.json.JSONArray
import java.time.LocalDate
import kotlin.math.sin

/** The poster's code card, typed out live, with your real numbers as comments. */
class TerminalWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    override val animated = true
    private val pink = 0xFFFF5C8A.toInt()
    private val code = Ui.text(Ui.T1, 14f, Fonts.mono)
    private val dim = Ui.text(Ui.T3, 12f, Fonts.mono)
    private var bornAt = -1f

    private class Span(val text: String, val color: Int, val glow: Boolean = false)

    private var cached: List<List<Span>>? = null
    private var cachedAt = 0L
    private fun lines(): List<List<Span>> {
        val now = System.currentTimeMillis()
        cached?.let { if (now - cachedAt < 5000) return it }
        return build().also { cached = it; cachedAt = now }
    }

    private fun build(): List<List<Span>> {
        val focus = Focus.today(prefs)
        val streak = Focus.streak(prefs)
        val m = if (AppRepository.get(context).hasUsageAccess()) ScrollMeterWidget.Meter.cached(context) {} else null
        val build = m?.let { ScrollMeterWidget.dur(it.build) } ?: "allow usage access"
        val a = Ui.accent
        return listOf(
            listOf(Span("// Refactor your life.", Ui.T3)),
            listOf(Span("while", pink, true), Span(" (", Ui.T1), Span("alive", a, true), Span(") {", Ui.T1)),
            listOf(Span("    learn();   ", Ui.T1), Span("// $focus focus today", Ui.T3)),
            listOf(Span("    build();   ", Ui.T1), Span("// $build", Ui.T3)),
            listOf(Span("    improve(); ", Ui.T1), Span("// $streak-day streak", Ui.T3)),
            listOf(Span("}", Ui.T1))
        )
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); bornAt = -1f }

    override fun drawContent(c: Canvas, r: RectF) {
        // window chrome
        val dots = intArrayOf(0xFFEF6B5B.toInt(), 0xFFE6A94A.toInt(), Ui.accent)
        dots.forEachIndexed { i, col -> c.drawCircle(r.left + Ui.dp(5) + i * Ui.dp(14), r.top + Ui.dp(6), Ui.dp(4), Fx.glowFill(col, 4f)) }
        c.drawText("life.kt", r.right - dim.measureText("life.kt"), r.top + Ui.dp(10), dim)

        if (bornAt < 0f) bornAt = Fx.t
        val typed = if (Fx.animate) ((Fx.t - bornAt) * 38f).toInt() else Int.MAX_VALUE
        val ls = lines()
        val lineH = minOf((r.height() - Ui.dp(22)) / ls.size, Ui.dp(26))
        code.textSize = minOf(Ui.sp(14), lineH * 0.62f)
        var budget = typed
        var cursorX = r.left; var cursorY = r.top
        ls.forEachIndexed { li, spans ->
            val y = r.top + Ui.dp(24) + lineH * (li + 0.75f)
            var x = r.left
            for (sp in spans) {
                if (budget <= 0) break
                val t = if (sp.text.length <= budget) sp.text else sp.text.take(budget)
                budget -= t.length
                code.color = sp.color
                if (sp.glow) code.setShadowLayer(Ui.dp(6), 0f, 0f, sp.color) else code.clearShadowLayer()
                c.drawText(t, x, y, code)
                x += code.measureText(t)
            }
            if (budget >= 0) { cursorX = x; cursorY = y }
        }
        code.clearShadowLayer()
        // blinking block cursor
        if (!Fx.animate || sin(Fx.t * 6f) > 0) {
            c.drawRect(cursorX + Ui.dp(2), cursorY - code.textSize * 0.8f, cursorX + Ui.dp(9), cursorY + Ui.dp(2), Fx.glowFill(Ui.accent, 6f))
        }
    }

    override fun onTap(x: Float, y: Float) { bornAt = -1f; cached = null; invalidate() }
}

/** STATUS / MISSION / MODE / TIME, computed from what you are actually doing. */
class StatusWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    override val animated = true
    private val keyP = Fx.label(Ui.T2, 11f)
    private val valP = Fx.glowText(Ui.accent, 12f, Fonts.monoMedium, 6f, 0.1f)

    private var snap: Triple<Boolean, Int, Int>? = null
    private var snapAt = 0L

    override fun drawContent(c: Canvas, r: RectF) {
        val nowMs = System.currentTimeMillis()
        val sn = snap?.takeIf { nowMs - snapAt < 2000 } ?: run {
            val on = Focus.state(prefs).end > nowMs
            val dir = prefs.json("directives")
            val arr = if (dir.optString("date") == LocalDate.now().toString()) dir.optJSONArray("items") ?: JSONArray() else JSONArray()
            var st = 0; var dn = 0
            for (i in 0 until arr.length()) { val o = arr.getJSONObject(i); if (o.optString("t").isNotBlank()) { st++; if (o.optBoolean("d")) dn++ } }
            Triple(on, st, dn).also { snap = it; snapAt = nowMs }
        }
        val focusOn = sn.first
        val set = sn.second; val done = sn.third
        val mission = when { set == 0 -> "NOT SET"; done == set -> "COMPLETE"; else -> "IN PROGRESS · $done/$set" }
        val rows = listOf(
            "STATUS" to "ACTIVE",
            "MISSION" to mission,
            "MODE" to if (focusOn) "DEEP WORK" else "STANDBY",
            "TIME" to "NON-RENEWABLE"
        )
        val cols = if (r.width() > Ui.dp(260)) 2 else 1
        val perCol = (rows.size + cols - 1) / cols
        val gap = Ui.dp(8)
        val cw = (r.width() - gap * (cols - 1)) / cols
        val ch = (r.height() - gap * (perCol - 1)) / perCol
        rows.forEachIndexed { i, (k, v) ->
            val col = i / perCol; val row = i % perCol
            val box = RectF(r.left + col * (cw + gap), r.top + row * (ch + gap), r.left + col * (cw + gap) + cw, r.top + row * (ch + gap) + ch)
            Fx.hudPanel(c, box, Ui.accent, 0.3f, Fx.GLASS_HI, 6f)
            val cy = box.centerY()
            if (i == 0) {
                val a = if (Fx.animate) 0.45f + 0.55f * (0.5f + 0.5f * sin(Fx.t * 3f)) else 1f
                c.drawCircle(box.left + Ui.dp(12), cy, Ui.dp(3.5f), Fx.glowFill(Ui.withAlpha(Ui.accent, a), 6f))
            }
            val kx = box.left + if (i == 0) Ui.dp(22) else Ui.dp(12)
            c.drawText("$k:", kx, baseline(keyP, cy), keyP)
            val vx = kx + keyP.measureText("$k:") + Ui.dp(6)
            var vv = v
            while (valP.measureText(vv) > box.right - vx - Ui.dp(8) && vv.length > 3) vv = vv.dropLast(2) + "…"
            valP.color = if (k == "MODE" && focusOn) 0xFFFF5C8A.toInt() else Ui.accent
            c.drawText(vv, vx, baseline(valP, cy), valP)
        }
    }

    @Suppress("unused") private val keep = Paint()
}
