package me.khanamir.lifeos.widgets

import android.app.ActivityManager
import android.app.DatePickerDialog
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import me.khanamir.lifeos.Tidy
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.Net
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ======================================================================================================
// Shared bits
// ======================================================================================================

private fun clockFmt(ctx: Context) = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm", Locale.getDefault())
private fun clockFmtAmPm(ctx: Context) = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a", Locale.getDefault())

private fun ago(ms: Long): String {
    val m = (System.currentTimeMillis() - ms) / 60000
    return when { m < 1 -> "just now"; m < 60 -> "${m}m ago"; m < 48 * 60 -> "${m / 60}h ago"; else -> "${m / 1440}d ago" }
}
private fun mbps(v: Double) = if (v >= 100) String.format(Locale.US, "%.0f", v) else if (v >= 10) String.format(Locale.US, "%.1f", v) else String.format(Locale.US, "%.2f", v)
private fun bytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / 1073741824.0)
    b >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", b / 1048576.0)
    b >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    else -> "$b B"
}
private fun rate(bps: Double): String = when {
    bps >= 1048576 -> String.format(Locale.US, "%.1f MB/s", bps / 1048576)
    bps >= 1024 -> String.format(Locale.US, "%.0f KB/s", bps / 1024)
    else -> String.format(Locale.US, "%.0f B/s", bps)
}
private fun gb(b: Long) = String.format(Locale.US, if (b >= 10L shl 30) "%.0f GB" else "%.1f GB", b / 1073741824.0)

/** Base for the small utility tiles: tighter padding, a small title, and helpers for big numbers. */
abstract class TileWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    override val padDp = 14f
    protected val compact get() = content.height() < Theme.dp(100)
    protected val wide get() = content.width() > content.height() * 2.6f
    protected fun title(c: Canvas, r: RectF, t: String, right: String? = null) {
        val tp = text(p.text2, 13f, Type.medium)
        val y = r.top + Theme.dp(11)
        if (right != null) {
            val rp = text(p.text3, 12f, tab = true).apply { textAlign = Paint.Align.RIGHT }
            val rw = min(rp.measureText(right), r.width() * 0.55f)
            c.drawText(fit(t, tp, r.width() - rw - Theme.dp(8)), r.left, y, tp)
            c.drawText(fit(right, rp, r.width() * 0.55f), r.right, y, rp)
        } else c.drawText(fit(t, tp, r.width()), r.left, y, tp)
    }
    /** Draws a big number with a smaller unit after it; returns the right edge. */
    protected fun bigValue(c: Canvas, x: Float, baseline: Float, value: String, unit: String?, size: Float, color: Int = p.text1): Float {
        val vp = text(color, 10f, Type.semibold, tab = true).apply { textSize = size }
        c.drawText(value, x, baseline, vp)
        var e = x + vp.measureText(value)
        if (unit != null) { val up = text(p.text2, 13f, Type.medium).apply { textSize = max(Theme.dp(11), size * 0.38f) }; c.drawText(unit, e + Theme.dp(4), baseline, up); e += Theme.dp(4) + up.measureText(unit) }
        return e
    }
    protected fun bar(c: Canvas, l: Float, t: Float, r: Float, frac: Float, color: Int = p.accent, h: Float = Theme.dp(5)) {
        c.drawRoundRect(l, t, r, t + h, h / 2, h / 2, Theme.fill(p.surface3))
        if (frac > 0) c.drawRoundRect(l, t, l + (r - l) * frac.coerceIn(0f, 1f), t + h, h / 2, h / 2, Theme.fill(color))
    }
    protected fun snack(t: String) = Snack.show(cb.overlay, t)
    protected fun needsStandard(c: Canvas, r: RectF, name: String) {
        title(c, r, name)
        c.drawText(fit("Needs the standard build (internet)", text(p.text3, 12f), r.width()), r.left, r.bottom - Theme.dp(2), text(p.text3, 12f))
    }
}

/** Weather-condition icons drawn from simple shapes, so they match the rest of the UI at any size. */
object WxIcon {
    private val path = Path()
    fun draw(c: Canvas, code: Int, day: Boolean, cx: Float, cy: Float, s: Float, ink: Int, accent: Int) {
        val sun = 0xFFF2B33D.toInt(); val rain = 0xFF58A6FF.toInt()
        val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * 0.07f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val fl = Paint(Paint.ANTI_ALIAS_FLAG)
        fun sunAt(x: Float, y: Float, r: Float) {
            fl.color = sun; c.drawCircle(x, y, r, fl)
            st.color = sun; for (k in 0 until 8) { val a = k * PI.toFloat() / 4; c.drawLine(x + cos(a) * r * 1.45f, y + sin(a) * r * 1.45f, x + cos(a) * r * 1.9f, y + sin(a) * r * 1.9f, st) }
        }
        fun moonAt(x: Float, y: Float, r: Float) {
            fl.color = 0xFFD7DCE3.toInt(); c.drawCircle(x, y, r, fl)
            fl.color = Theme.p.surface; c.drawCircle(x + r * 0.55f, y - r * 0.35f, r * 0.85f, fl)
        }
        fun cloud(x: Float, y: Float, w: Float, col: Int) {
            fl.color = col
            c.drawCircle(x - w * 0.22f, y + w * 0.05f, w * 0.22f, fl)
            c.drawCircle(x + w * 0.05f, y - w * 0.1f, w * 0.3f, fl)
            c.drawCircle(x + w * 0.3f, y + w * 0.06f, w * 0.2f, fl)
            c.drawRoundRect(x - w * 0.44f, y + w * 0.02f, x + w * 0.5f, y + w * 0.26f, w * 0.12f, w * 0.12f, fl)
        }
        val cloudCol = Theme.withAlpha(ink, 0.85f)
        when (code) {
            0 -> if (day) sunAt(cx, cy, s * 0.22f) else moonAt(cx, cy, s * 0.3f)
            1, 2 -> { if (day) sunAt(cx - s * 0.14f, cy - s * 0.14f, s * 0.16f) else moonAt(cx - s * 0.12f, cy - s * 0.14f, s * 0.2f); cloud(cx + s * 0.06f, cy + s * 0.1f, s * 0.62f, cloudCol) }
            3 -> cloud(cx, cy, s * 0.8f, cloudCol)
            45, 48 -> { st.color = cloudCol; for (k in 0 until 3) { val y = cy - s * 0.2f + k * s * 0.2f; c.drawLine(cx - s * 0.36f + (k % 2) * s * 0.08f, y, cx + s * 0.36f, y, st) } }
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> {
                cloud(cx, cy - s * 0.12f, s * 0.75f, cloudCol); st.color = rain
                val n = if (code in listOf(65, 82, 67)) 4 else 3
                for (k in 0 until n) { val x = cx - s * 0.24f + k * s * 0.48f / (n - 1); c.drawLine(x, cy + s * 0.2f, x - s * 0.06f, cy + s * 0.36f, st) }
            }
            71, 73, 75, 77, 85, 86 -> {
                cloud(cx, cy - s * 0.12f, s * 0.75f, cloudCol); fl.color = ink
                for (k in 0 until 3) c.drawCircle(cx - s * 0.22f + k * s * 0.22f, cy + s * 0.28f + (k % 2) * s * 0.06f, s * 0.045f, fl)
            }
            95, 96, 97, 99 -> {
                cloud(cx, cy - s * 0.12f, s * 0.75f, cloudCol)
                fl.color = sun; path.reset()
                path.moveTo(cx + s * 0.02f, cy + s * 0.08f); path.lineTo(cx - s * 0.12f, cy + s * 0.28f); path.lineTo(cx, cy + s * 0.28f)
                path.lineTo(cx - s * 0.08f, cy + s * 0.46f); path.lineTo(cx + s * 0.14f, cy + s * 0.2f); path.lineTo(cx + s * 0.02f, cy + s * 0.2f); path.close()
                c.drawPath(path, fl)
            }
            else -> cloud(cx, cy, s * 0.8f, cloudCol)
        }
        @Suppress("UNUSED_VARIABLE") val a = accent
    }
}

/** Temperature in the unit the user picked. */
private fun deg(p: Prefs, c: Double): String = if (c.isNaN()) "—" else if (p.useFahrenheit) "${(c * 9 / 5 + 32).roundToInt()}°" else "${c.roundToInt()}°"

/** Type a city, pick the match. Used by Weather, Air and Sun. */
fun citySheet(cb: HomeCallbacks, after: () -> Unit = {}) {
    val ctx = cb.overlay.context
    if (!Utility.online(ctx)) { Snack.show(cb.overlay, "Weather needs the standard build (internet)"); return }
    Sheet(cb.overlay).title("Your city", "Weather is looked up for this place only. No location permission is used.")
        .input("Lucknow", Utility.city(ctx)?.name ?: "") { q ->
            if (q.isBlank()) return@input
            Snack.show(cb.overlay, "Looking up “${q.trim()}”…")
            Net.async({ Utility.searchCities(q) }) { list ->
                when {
                    list == null -> Snack.show(cb.overlay, "Couldn't reach the city search. Check your connection")
                    list.isEmpty() -> Snack.show(cb.overlay, "No place called “${q.trim()}” found")
                    else -> {
                        val s = Sheet(cb.overlay).title("Which ${q.trim()}?")
                        list.forEach { c -> s.item(c.name, c.region.ifBlank { null }) { Utility.setCity(ctx, c); after() } }
                        s.show()
                    }
                }
            }
        }.show()
}

// ======================================================================================================
// Internet speed
// ======================================================================================================

class SpeedWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val l: () -> Unit = { invalidate() }
    companion object { private var lastAuto = 0L }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); Utility.listen(l)
        if (!Utility.online(context) || preview) return
        Utility.seen(context, weather = false, speed = true)
        // Catch up if the background test hasn't run (phone was off, job delayed): at most one try per 30 minutes.
        val last = Utility.lastSpeed(context); val every = prefs.speedEveryHours
        val stale = last == null || (every > 0 && System.currentTimeMillis() - last.t > every * 3_600_000L)
        if (stale && every > 0 && SystemClock.elapsedRealtime() - lastAuto > 30 * 60_000L) { lastAuto = SystemClock.elapsedRealtime(); Utility.runSpeed(context, manual = false) }
    }
    override fun onDetachedFromWindow() { Utility.unlisten(l); super.onDetachedFromWindow() }

    override fun drawContent(c: Canvas, r: RectF) {
        if (!Utility.online(context)) { needsStandard(c, r, "Internet speed"); return }
        val last = Utility.lastSpeed(context)
        val phase = Utility.speedPhase
        title(c, r, "Internet speed", when { phase != null -> "Testing"; last != null -> "${last.net} · ${ago(last.t)}"; else -> null })
        val big = if (compact) Theme.dp(26) else Theme.dp(34)
        val y1 = r.top + Theme.dp(18) + big
        if (phase != null) {
            val live = Utility.speedLive
            bigValue(c, r.left, y1, if (phase == "Ping" || phase == "Starting") "…" else mbps(live), "Mbps", big, p.accent)
            val word = when (phase) { "Download" -> "↓ Testing download"; "Upload" -> "↑ Testing upload"; "Ping" -> "Measuring ping"; else -> "Starting" }
            c.drawText(word, r.left, y1 + Theme.dp(18), text(p.text2, 12f, Type.medium))
            postInvalidateDelayed(250)
            return
        }
        if (last == null) {
            val msg = Utility.speedError ?: "Tap to test"
            c.drawText(msg, r.left, y1 - big * 0.25f, text(p.text1, 17f, Type.semibold))
            c.drawText(fit("Then every ${prefs.speedEveryHours}h${if (prefs.speedWifiOnly) " on Wi-Fi" else ""}", text(p.text3, 12f), r.width()), r.left, y1 + Theme.dp(14), text(p.text3, 12f))
            return
        }
        val e = bigValue(c, r.left, y1, "↓ " + mbps(last.down), "Mbps", big)
        val sub = "↑ ${mbps(last.up)} Mbps · ${last.ping} ms"
        if (wide && compact) {
            val sp = text(p.text2, 15f, Type.medium, tab = true)
            c.drawText(fit(sub, sp, r.right - e - Theme.dp(16)), e + Theme.dp(16), y1, sp)
        } else c.drawText(fit(sub, text(p.text2, 13f, Type.medium, tab = true), r.width()), r.left, y1 + Theme.dp(18), text(p.text2, 13f, Type.medium, tab = true))
        Utility.speedError?.let { if (compact) return@let; c.drawText(fit("Last try: $it", text(p.text3, 11f), r.width()), r.left, y1 + Theme.dp(34), text(p.text3, 11f)) }
        // Taller tile: download history as bars.
        val hist = Utility.speeds(context).takeLast(if (wide) 24 else 12)
        val top = y1 + Theme.dp(if (Utility.speedError != null) 44 else 30)
        if (!compact && r.bottom - top > Theme.dp(40) && hist.size >= 2) {
            val bottom = r.bottom - Theme.dp(14)
            val mx = hist.maxOf { it.down }.coerceAtLeast(1.0)
            val bw = r.width() / hist.size
            hist.forEachIndexed { i, s ->
                val h = ((s.down / mx) * (bottom - top)).toFloat().coerceAtLeast(Theme.dp(2))
                c.drawRoundRect(r.left + i * bw + bw * 0.18f, bottom - h, r.left + (i + 1) * bw - bw * 0.18f, bottom, Theme.dp(2), Theme.dp(2),
                    Theme.fill(if (i == hist.size - 1) p.accent else Theme.withAlpha(p.text2, 0.35f)))
            }
            val tp = text(p.text3, 11f, tab = true)
            val f = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())
            c.drawText(f.format(java.time.Instant.ofEpochMilli(hist.first().t).atZone(ZoneId.systemDefault())), r.left, r.bottom, tp)
            c.drawText("best ${mbps(mx)}", r.right - tp.measureText("best ${mbps(mx)}"), r.bottom, tp)
        }
    }

    override fun onTap(x: Float, y: Float) {
        if (!Utility.online(context) || Utility.speedPhase != null) return
        cb.haptic()
        if (Utility.metered(context)) Sheet(cb.overlay).title("Test on mobile data?", "A test uses about 3 to 40 MB, depending on your speed.")
            .button("Cancel") {}.button("Test", primary = true) { Utility.runSpeed(context, manual = true) }.show()
        else Utility.runSpeed(context, manual = true)
    }

    override fun configActions(): List<Pair<String, () -> Unit>> = listOf(
        "Test now" to { onTap(0f, 0f) },
        "Test every… (${if (prefs.speedEveryHours == 0) "off" else "${prefs.speedEveryHours}h"})" to {
            val opts = listOf(0 to "Only when I tap", 1 to "Every hour", 2 to "Every 2 hours", 4 to "Every 4 hours", 6 to "Every 6 hours", 12 to "Every 12 hours")
            val s = Sheet(cb.overlay).title("Automatic speed test")
            opts.forEach { (h, t) -> s.item(t, checked = prefs.speedEveryHours == h) { prefs.speedEveryHours = h; Utility.schedule(context); invalidate() } }
            s.show()
        },
        (if (prefs.speedWifiOnly) "Allow automatic tests on mobile data" else "Automatic tests on Wi-Fi only") to {
            prefs.speedWifiOnly = !prefs.speedWifiOnly; Utility.schedule(context); invalidate()
            snack(if (prefs.speedWifiOnly) "Automatic tests only on Wi-Fi" else "Automatic tests also on mobile data")
        },
        "Speed history" to {
            val h = Utility.speeds(context).reversed()
            val s = Sheet(cb.overlay).title("Speed history", if (h.isEmpty()) "No tests yet" else "Last ${h.size} tests, newest first. Measured against Cloudflare's speed-test servers.")
            val f = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.getDefault())
            h.take(30).forEach { t -> s.item("↓ ${mbps(t.down)}  ↑ ${mbps(t.up)} Mbps · ${t.ping} ms", "${f.format(java.time.Instant.ofEpochMilli(t.t).atZone(ZoneId.systemDefault()))} · ${t.net} · ${String.format(Locale.US, "%.0f", t.mb)} MB used", keepOpen = true) {} }
            if (h.isNotEmpty()) s.button("Clear history") { val p = prefs.json("speed"); p.put("h", JSONArray()); prefs.setJson("speed", p); invalidate() }
            s.show()
        },
    )
}

// ======================================================================================================
// Weather
// ======================================================================================================

class WeatherWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val l: () -> Unit = { invalidate() }
    private val tick = Runnable { Utility.refreshWeather(context); invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Utility.listen(l); if (!preview) { Utility.seen(context, weather = true, speed = false); Utility.refreshWeather(context) } }
    override fun onDetachedFromWindow() { Utility.unlisten(l); removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun drawContent(c: Canvas, r: RectF) {
        removeCallbacks(tick); postDelayed(tick, 10 * 60_000L)
        if (!Utility.online(context)) { needsStandard(c, r, "Weather"); return }
        val city = Utility.city(context)
        if (city == null) {
            title(c, r, "Weather")
            c.drawText("Set your city", r.left, r.top + Theme.dp(44), text(p.text1, 17f, Type.semibold))
            c.drawText(fit("Tap here. No location access needed", text(p.text3, 12f), r.width()), r.left, r.top + Theme.dp(62), text(p.text3, 12f))
            return
        }
        val w = Utility.weather(context)
        if (w == null) {
            title(c, r, city.name)
            c.drawText(Utility.wxError ?: "Loading…", r.left, r.top + Theme.dp(44), text(p.text2, 14f, Type.medium))
            return
        }
        val stale = w.ageMin > 180
        val leftW = if (wide && !compact) r.width() * 0.42f else r.width()
        title(c, RectF(r.left, r.top, r.left + leftW, r.bottom), city.name, if (stale) "${w.ageMin / 60}h old" else null)
        val big = if (compact) Theme.dp(30) else Theme.dp(42)
        val iconS = if (compact) big * 1.1f else big * 1.3f
        val rowY = r.top + Theme.dp(20) + big
        WxIcon.draw(c, w.code, w.isDay, r.left + iconS / 2, rowY - big * 0.36f, iconS, p.text1, p.accent)
        val tx = r.left + iconS + Theme.dp(8)
        val e = bigValue(c, tx, rowY, deg(prefs, w.temp), null, big)
        val cond = Utility.describe(w.code)
        if (compact) {
            val sp = text(p.text2, 12f, Type.medium, tab = true)
            if (wide) {
                c.drawText(fit("$cond · ${deg(prefs, w.hi)} / ${deg(prefs, w.lo)}", sp, r.right - e - Theme.dp(12)), e + Theme.dp(12), rowY - Theme.dp(8), sp)
                c.drawText(fit("Feels ${deg(prefs, w.feels)} · rain ${w.rainMax}%", text(p.text3, 12f, tab = true), r.right - e - Theme.dp(12)), e + Theme.dp(12), rowY + Theme.dp(6), text(p.text3, 12f, tab = true))
            } else c.drawText(fit("$cond · ${deg(prefs, w.hi)}/${deg(prefs, w.lo)}", sp, r.width()), r.left, r.bottom - Theme.dp(1), sp)
            return
        }
        val sp = text(p.text1, 14f, Type.medium)
        c.drawText(fit(cond, sp, leftW), r.left, rowY + Theme.dp(22), sp)
        val dp2 = text(p.text2, 12f, tab = true)
        c.drawText(fit("H ${deg(prefs, w.hi)}  L ${deg(prefs, w.lo)} · feels ${deg(prefs, w.feels)}", dp2, leftW), r.left, rowY + Theme.dp(40), dp2)
        c.drawText(fit("Rain ${w.rainMax}% · humidity ${w.humidity}% · UV ${w.uv.roundToInt()}", text(p.text3, 12f, tab = true), leftW), r.left, rowY + Theme.dp(57), text(p.text3, 12f, tab = true))
        if (wide) {
            // Next hours: time, icon, temperature, rain chance.
            val hrs = w.hours.take(6); if (hrs.isEmpty()) return
            val x0 = r.left + leftW + Theme.dp(10); val cw = (r.right - x0) / hrs.size
            val tf = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH" else "ha", Locale.getDefault())
            hrs.forEachIndexed { i, h ->
                val cx = x0 + cw * i + cw / 2
                val tp = text(p.text3, 11f, tab = true).apply { textAlign = Paint.Align.CENTER }
                c.drawText(if (i == 0) "Now" else tf.format(h.time).lowercase(), cx, r.top + Theme.dp(14), tp)
                val isDay = w.sunrise == null || w.sunset == null || (h.time.toLocalTime() > w.sunrise.toLocalTime() && h.time.toLocalTime() < w.sunset.toLocalTime())
                WxIcon.draw(c, h.code, isDay, cx, r.top + Theme.dp(40), min(cw * 0.75f, Theme.dp(30)), p.text1, p.accent)
                c.drawText(deg(prefs, h.temp), cx, r.top + Theme.dp(74), text(p.text1, 14f, Type.medium, tab = true).apply { textAlign = Paint.Align.CENTER })
                if (h.rain > 0) c.drawText("${h.rain}%", cx, r.top + Theme.dp(92), text(0xFF58A6FF.toInt(), 11f, tab = true).apply { textAlign = Paint.Align.CENTER })
            }
        }
    }

    override fun onTap(x: Float, y: Float) {
        if (!Utility.online(context)) return
        if (Utility.city(context) == null) { citySheet(cb); return }
        weatherSheet(cb)
    }
    override fun configActions(): List<Pair<String, () -> Unit>> = listOf(
        "Change city" to { citySheet(cb) },
        (if (prefs.useFahrenheit) "Show °C" else "Show °F") to { prefs.useFahrenheit = !prefs.useFahrenheit; invalidate() },
        "Refresh now" to { Utility.refreshWeather(context, force = true); snack("Updating weather") },
    )
}

/** Everything the weather call returned, in one sheet. */
fun weatherSheet(cb: HomeCallbacks) {
    val ctx = cb.overlay.context; val p = Prefs.get(ctx)
    val w = Utility.weather(ctx); val city = Utility.city(ctx)
    val s = Sheet(cb.overlay).title(city?.let { "${it.name}${if (it.region.isNotBlank()) ", ${it.region}" else ""}" } ?: "Weather",
        w?.let { "${Utility.describe(it.code)} · ${deg(p, it.temp)} · updated ${ago(it.fetched)}" })
    if (w != null) {
        val tf = clockFmtAmPm(ctx)
        s.item("Feels like ${deg(p, w.feels)}", "High ${deg(p, w.hi)}, low ${deg(p, w.lo)}", keepOpen = true) {}
        s.item("Rain chance today ${w.rainMax}%", if (w.precip > 0) "Raining now: ${w.precip} mm" else "Not raining now", keepOpen = true) {}
        s.item("Humidity ${w.humidity}% · wind ${w.wind.roundToInt()} km/h", "UV index max ${String.format(Locale.US, "%.1f", w.uv)}", keepOpen = true) {}
        if (w.sunrise != null && w.sunset != null) s.item("Sunrise ${tf.format(w.sunrise)} · sunset ${tf.format(w.sunset)}", "Daylight ${(w.daylightSec / 3600).toInt()}h ${((w.daylightSec % 3600) / 60).toInt()}m", keepOpen = true) {}
        w.aqi?.let { s.item("Air quality: US AQI $it", "${Utility.aqiBand(it).first}${w.pm25?.let { v -> " · PM2.5 ${v.roundToInt()} µg/m³" } ?: ""}", keepOpen = true) {} }
        val hrs = w.hours.take(12)
        if (hrs.isNotEmpty()) {
            val hf = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "h a", Locale.getDefault())
            s.section("Next 12 hours")
            hrs.forEach { h -> s.item("${hf.format(h.time)}  ${deg(p, h.temp)}  ${Utility.describe(h.code)}", if (h.rain > 0) "Rain ${h.rain}%" else null, keepOpen = true) {} }
        }
    } else s.note(Utility.wxError ?: "No weather yet.")
    s.note("Weather data by Open-Meteo.com (CC BY 4.0)")
    s.button("Change city") { citySheet(cb) }
    s.button("Refresh", primary = true) { Utility.refreshWeather(ctx, force = true); Snack.show(cb.overlay, "Updating weather") }
    s.show()
}

// ======================================================================================================
// Air quality
// ======================================================================================================

class AirWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val l: () -> Unit = { invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Utility.listen(l); if (!preview) { Utility.seen(context, weather = true, speed = false); Utility.refreshWeather(context) } }
    override fun onDetachedFromWindow() { Utility.unlisten(l); super.onDetachedFromWindow() }

    override fun drawContent(c: Canvas, r: RectF) {
        if (!Utility.online(context)) { needsStandard(c, r, "Air quality"); return }
        val city = Utility.city(context)
        if (city == null) { title(c, r, "Air quality"); c.drawText("Set your city", r.left, r.top + Theme.dp(44), text(p.text1, 17f, Type.semibold)); return }
        val w = Utility.weather(context)
        val aqi = w?.aqi
        title(c, r, "Air · ${city.name}", "US AQI")
        if (aqi == null) { c.drawText(if (w == null) (Utility.wxError ?: "Loading…") else "No air data here", r.left, r.top + Theme.dp(44), text(p.text2, 14f, Type.medium)); return }
        val (band, col) = Utility.aqiBand(aqi)
        val big = if (compact) Theme.dp(30) else Theme.dp(40)
        val y1 = r.top + Theme.dp(18) + big
        val e = bigValue(c, r.left, y1, aqi.toString(), null, big, col)
        val bp = text(p.text1, 14f, Type.semibold)
        c.drawText(fit(Utility.aqiShort(aqi), bp, r.right - e - Theme.dp(10)), e + Theme.dp(10), y1 - big * 0.4f, bp)
        w.pm25?.let { v -> val pp = text(p.text2, 12f, tab = true); c.drawText(fit("PM2.5 ${v.roundToInt()} µg/m³", pp, r.right - e - Theme.dp(10)), e + Theme.dp(10), y1, pp) }
        if (compact) return
        // Scale: six bands, marker at the value (0–300+).
        val by = y1 + Theme.dp(16); val segs = listOf(50, 100, 150, 200, 300, 400)
        var x = r.left; var prev = 0
        segs.forEach { hi -> val wSeg = r.width() * (hi - prev) / 400f
            c.drawRoundRect(x + Theme.dp(1), by, x + wSeg - Theme.dp(1), by + Theme.dp(5), Theme.dp(2), Theme.dp(2), Theme.fill(Theme.withAlpha(Utility.aqiBand(hi).second, 0.85f))); x += wSeg; prev = hi }
        val mx = r.left + r.width() * (aqi.coerceAtMost(400) / 400f)
        c.drawCircle(mx, by + Theme.dp(2.5f), Theme.dp(5), Theme.fill(p.text1))
        c.drawText(fit(band, text(p.text2, 12f), r.width()), r.left, by + Theme.dp(24), text(p.text2, 12f))
        w.pm10?.let { v -> c.drawText(fit("PM10 ${v.roundToInt()} µg/m³ · ${ago(w.fetched)}", text(p.text3, 11f, tab = true), r.width()), r.left, by + Theme.dp(40), text(p.text3, 11f, tab = true)) }
    }

    override fun onTap(x: Float, y: Float) {
        if (!Utility.online(context)) return
        if (Utility.city(context) == null) { citySheet(cb); return }
        val w = Utility.weather(context)
        val s = Sheet(cb.overlay).title("Air quality", w?.aqi?.let { "US AQI $it · ${Utility.aqiBand(it).first}" } ?: "No data yet")
        w?.pm25?.let { s.item("PM2.5: ${String.format(Locale.US, "%.1f", it)} µg/m³", "Fine particles, the main driver of winter smog", keepOpen = true) {} }
        w?.pm10?.let { s.item("PM10: ${String.format(Locale.US, "%.1f", it)} µg/m³", "Dust and coarser particles", keepOpen = true) {} }
        s.section("US AQI scale")
        listOf(50 to "0–50", 100 to "51–100", 150 to "101–150", 200 to "151–200", 300 to "201–300", 400 to "301+").forEach { (v, range) -> s.item("$range  ${Utility.aqiBand(v).first}", keepOpen = true) {} }
        s.note("This uses the US EPA scale from Open-Meteo's air-quality forecast. India's national AQI (CPCB) uses different breakpoints, so the number won't match it exactly. Data by Open-Meteo.com (CC BY 4.0).")
        s.show()
    }
    override fun configActions(): List<Pair<String, () -> Unit>> = listOf("Change city" to { citySheet(cb) }, "Refresh now" to { Utility.refreshWeather(context, force = true) })
}

// ======================================================================================================
// Sunrise and sunset
// ======================================================================================================

class SunWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val l: () -> Unit = { invalidate() }
    private val tick = Runnable { invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Utility.listen(l); if (!preview) { Utility.seen(context, weather = true, speed = false); Utility.refreshWeather(context) } }
    override fun onDetachedFromWindow() { Utility.unlisten(l); removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun drawContent(c: Canvas, r: RectF) {
        removeCallbacks(tick); postDelayed(tick, 60_000)
        if (!Utility.online(context)) { needsStandard(c, r, "Sun"); return }
        val city = Utility.city(context)
        if (city == null) { title(c, r, "Sunrise & sunset"); c.drawText("Set your city", r.left, r.top + Theme.dp(44), text(p.text1, 17f, Type.semibold)); return }
        val w = Utility.weather(context)
        val rise = w?.sunrise; val set = w?.sunset
        if (w == null || rise == null || set == null) { title(c, r, "Sun · ${city.name}"); c.drawText(Utility.wxError ?: "Loading…", r.left, r.top + Theme.dp(44), text(p.text2, 14f, Type.medium)); return }
        val now = w.localNow()
        val tf = clockFmtAmPm(context)
        val up = now.isAfter(rise) && now.isBefore(set)
        val frac = if (up) (Duration.between(rise, now).seconds.toFloat() / Duration.between(rise, set).seconds).coerceIn(0f, 1f) else -1f
        val status = when {
            up -> { val m = Duration.between(now, set).toMinutes(); "Sets in ${m / 60}h ${m % 60}m" }
            now.isBefore(rise) -> { val m = Duration.between(now, rise).toMinutes(); "Rises in ${m / 60}h ${m % 60}m" }
            else -> w.tomorrowSunrise?.let { val m = Duration.between(now, it).toMinutes(); "Rises in ${m / 60}h ${m % 60}m" } ?: "After sunset"
        }
        title(c, r, "Sun · ${city.name}", status)
        // Arc of the day: horizon line, path of the sun, the sun where it is now.
        val arcTop = r.top + Theme.dp(20)
        val arcBottom = if (compact) r.bottom - Theme.dp(16) else r.bottom - Theme.dp(34)
        val arcL = r.left + Theme.dp(4); val arcR = r.right - Theme.dp(4)
        val oval = RectF(arcL, arcTop, arcR, arcTop + (arcBottom - arcTop) * 2)
        c.drawLine(r.left, arcBottom, r.right, arcBottom, Theme.stroke(p.surface3, 1f))
        val dash = Theme.stroke(Theme.withAlpha(p.text2, 0.5f), 1.5f).apply { pathEffect = android.graphics.DashPathEffect(floatArrayOf(Theme.dp(3), Theme.dp(4)), 0f) }
        c.drawArc(oval, 180f, 180f, false, dash)
        if (frac >= 0) {
            c.drawArc(oval, 180f, 180f * frac, false, Theme.stroke(0xFFF2B33D.toInt(), 2.5f))
            val a = Math.toRadians(180.0 + 180.0 * frac)
            val sx = (oval.centerX() + oval.width() / 2 * cos(a)).toFloat(); val sy = (oval.centerY() + oval.height() / 2 * sin(a)).toFloat()
            c.drawCircle(sx, sy, Theme.dp(10), Theme.fill(Theme.withAlpha(0xFFF2B33D.toInt(), 0.25f)))
            c.drawCircle(sx, sy, Theme.dp(6), Theme.fill(0xFFF2B33D.toInt()))
        } else c.drawCircle(arcL + (arcR - arcL) * (if (now.isBefore(rise)) 0f else 1f), arcBottom, Theme.dp(5), Theme.fill(Theme.withAlpha(p.text2, 0.6f)))
        val tp = text(p.text1, 13f, Type.medium, tab = true)
        c.drawText("↑ ${tf.format(rise)}", r.left, if (compact) r.bottom else arcBottom + Theme.dp(18), tp)
        val sTxt = "${tf.format(set)} ↓"; c.drawText(sTxt, r.right - tp.measureText(sTxt), if (compact) r.bottom else arcBottom + Theme.dp(18), tp)
        if (!compact) {
            val dl = w.daylightSec
            val lp = text(p.text3, 12f, tab = true).apply { textAlign = Paint.Align.CENTER }
            c.drawText("${(dl / 3600).toInt()}h ${((dl % 3600) / 60).toInt()}m of daylight", r.centerX(), r.bottom, lp)
        }
    }
    override fun onTap(x: Float, y: Float) { if (Utility.city(context) == null) citySheet(cb) else weatherSheet(cb) }
    override fun configActions(): List<Pair<String, () -> Unit>> = listOf("Change city" to { citySheet(cb) })
}

// ======================================================================================================
// Live network meter
// ======================================================================================================

class NetMeterWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private var lastRx = -1L; private var lastTx = -1L; private var lastT = 0L
    private var down = 0.0; private var up = 0.0
    private val hist = ArrayDeque<Double>()
    private var wifiToday = -1L; private var mobileToday = -1L; private var todayAt = 0L
    private val tick = object : Runnable { override fun run() { sample(); invalidate(); if (isAttachedToWindow) postDelayed(this, 1000) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); lastRx = -1; removeCallbacks(tick); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    private fun sample() {
        if (!isShown) { lastRx = -1; return }
        val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes(); val t = SystemClock.elapsedRealtime()
        if (rx == TrafficStats.UNSUPPORTED.toLong() || tx == TrafficStats.UNSUPPORTED.toLong()) return
        if (lastRx >= 0 && t > lastT) {
            val dt = (t - lastT) / 1000.0
            down = ((rx - lastRx).coerceAtLeast(0) / dt); up = ((tx - lastTx).coerceAtLeast(0) / dt)
            hist.addLast(down); while (hist.size > 40) hist.removeFirst()
        }
        lastRx = rx; lastTx = tx; lastT = t
        // Today's totals from Android's own network accounting, once a minute.
        if (t - todayAt > 60_000 && AppRepository.get(context).hasUsageAccess()) {
            todayAt = t
            val app = context.applicationContext
            Net.async({
                val nsm = app.getSystemService(NetworkStatsManager::class.java)
                val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(); val end = System.currentTimeMillis()
                fun total(type: Int) = try { nsm!!.querySummaryForDevice(type, null, start, end)?.let { it.rxBytes + it.txBytes } ?: -1L } catch (e: Exception) { -1L }
                total(ConnectivityManager.TYPE_WIFI) to total(ConnectivityManager.TYPE_MOBILE)
            }) { r -> if (r != null) { wifiToday = r.first; mobileToday = r.second; invalidate() } }
        }
    }

    override fun drawContent(c: Canvas, r: RectF) {
        val kind = Utility.netKind(context)
        title(c, r, "Network", kind.label)
        val big = if (compact) Theme.dp(22) else Theme.dp(28)
        val y1 = r.top + Theme.dp(18) + big
        val vp = text(p.text1, 10f, Type.semibold, tab = true).apply { textSize = big }
        val dTxt = "↓ ${rate(down)}"; c.drawText(fit(dTxt, vp, r.width()), r.left, y1, vp)
        val upP = text(p.text2, 13f, Type.medium, tab = true)
        if (wide) c.drawText("↑ ${rate(up)}", r.left + vp.measureText(dTxt) + Theme.dp(14), y1, upP)
        else c.drawText("↑ ${rate(up)}", r.left, y1 + Theme.dp(17), upP)
        val usage = AppRepository.get(context).hasUsageAccess()
        if (compact) {
            if (wide) c.drawText(fit(todayLine(usage), text(p.text3, 12f, tab = true), r.width()), r.left, r.bottom, text(p.text3, 12f, tab = true))
            return
        }
        // Live graph of the last 40 seconds.
        val top = y1 + Theme.dp(28); val bottom = r.bottom - Theme.dp(18)
        if (bottom - top > Theme.dp(20) && hist.size >= 2) {
            val mx = hist.max().coerceAtLeast(16 * 1024.0)
            val path = Path(); val step = r.width() / 39f
            hist.forEachIndexed { i, v -> val x = r.left + (40 - hist.size + i) * step; val y = bottom - ((v / mx) * (bottom - top)).toFloat(); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            c.drawPath(path, Theme.stroke(p.accent, 1.75f))
            val fillPath = Path(path); fillPath.lineTo(r.right, bottom); fillPath.lineTo(r.left + (40 - hist.size) * step, bottom); fillPath.close()
            c.drawPath(fillPath, Theme.fill(Theme.withAlpha(p.accent, 0.15f)))
        }
        c.drawText(fit(todayLine(usage), text(p.text3, 12f, tab = true), r.width()), r.left, r.bottom, text(p.text3, 12f, tab = true))
    }
    private fun todayLine(usage: Boolean) = when {
        !usage -> "Tap to allow usage access for today's data"
        wifiToday < 0 && mobileToday < 0 -> "Today: counting…"
        else -> "Today: Wi-Fi ${if (wifiToday >= 0) bytes(wifiToday) else "—"} · mobile ${if (mobileToday >= 0) bytes(mobileToday) else "—"}"
    }
    override fun onTap(x: Float, y: Float) {
        if (!AppRepository.get(context).hasUsageAccess()) cb.startSafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        else cb.startSafely(Intent(Settings.ACTION_DATA_USAGE_SETTINGS))
    }
}

// ======================================================================================================
// Memory, temperature, storage
// ======================================================================================================

class RamWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val tick = Runnable { invalidate() }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun drawContent(c: Canvas, r: RectF) {
        removeCallbacks(tick); postDelayed(tick, 5000)
        val am = context.getSystemService(ActivityManager::class.java); val mi = ActivityManager.MemoryInfo(); am?.getMemoryInfo(mi)
        val used = mi.totalMem - mi.availMem; val frac = (used.toFloat() / mi.totalMem.coerceAtLeast(1)).coerceIn(0f, 1f)
        title(c, r, "Memory", if (mi.lowMemory) "Low" else null)
        val ringR = min(r.height() - Theme.dp(22), r.width() * 0.42f) / 2
        val cx = r.left + ringR; val cy = r.top + Theme.dp(20) + ringR
        val col = if (frac > 0.88f) p.danger else p.accent
        c.drawCircle(cx, cy, ringR - Theme.dp(3), Theme.stroke(p.surface3, 5f))
        c.drawArc(cx - ringR + Theme.dp(3), cy - ringR + Theme.dp(3), cx + ringR - Theme.dp(3), cy + ringR - Theme.dp(3), -90f, 360f * frac, false, Theme.stroke(col, 5f).apply { strokeCap = Paint.Cap.ROUND })
        val pp = text(p.text1, 10f, Type.semibold, tab = true).apply { textSize = ringR * 0.62f; textAlign = Paint.Align.CENTER }
        c.drawText("${(frac * 100).roundToInt()}%", cx, base(pp, cy), pp)
        val tx = cx + ringR + Theme.dp(12); val tw = r.right - tx
        val a = text(p.text1, 14f, Type.medium, tab = true); val b = text(p.text3, 12f, tab = true)
        c.drawText(fit("${gb(used)} of ${gb(mi.totalMem)}", a, tw), tx, cy - Theme.dp(2), a)
        c.drawText(fit("${gb(mi.availMem)} free", b, tw), tx, cy + Theme.dp(15), b)
        if (!compact) c.drawText(fit("Tap: LIFE.OS frees its own memory", text(p.text3, 11f), r.width()), r.left, r.bottom, text(p.text3, 11f))
    }
    override fun onTap(x: Float, y: Float) {
        cb.haptic(); Tidy.light(context)
        snack(if (Tidy.lastFreedKb >= 1024) "LIFE.OS freed ${Tidy.lastFreedKb / 1024} MB of its own memory" else "LIFE.OS is already lean. Android manages the rest")
        invalidate()
    }
}

class TempWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val tick = Runnable { invalidate() }
    private var headroom = Float.NaN; private var headroomAt = 0L
    companion object { private val history = ArrayDeque<Float>(); private var histAt = 0L }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun drawContent(c: Canvas, r: RectF) {
        removeCallbacks(tick); postDelayed(tick, 15_000)
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val now = SystemClock.elapsedRealtime()
        if (now - histAt > 60_000) { histAt = now; history.addLast(temp); while (history.size > 60) history.removeFirst() }
        val pm = context.getSystemService(PowerManager::class.java)
        val status = pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        // Headroom (Android 11+): 1.0 means the phone is at the point where it slows itself down. Rate-limited, so once a minute.
        if (Build.VERSION.SDK_INT >= 30 && now - headroomAt > 60_000) { headroomAt = now; headroom = try { pm?.getThermalHeadroom(0) ?: Float.NaN } catch (e: Exception) { Float.NaN } }
        val word = when { status >= PowerManager.THERMAL_STATUS_SEVERE -> "Hot"; status >= PowerManager.THERMAL_STATUS_MODERATE -> "Warm"; temp >= 42 -> "Hot"; temp >= 38 -> "Warm"; temp >= 30 -> "Normal"; else -> "Cool" }
        val col = when (word) { "Hot" -> p.danger; "Warm" -> 0xFFF0883E.toInt(); else -> p.text1 }
        title(c, r, "Temperature", word)
        val big = if (compact) Theme.dp(30) else Theme.dp(40)
        val y1 = r.top + Theme.dp(18) + big
        val tTxt = if (prefs.useFahrenheit) String.format(Locale.US, "%.0f", temp * 9 / 5 + 32) else String.format(Locale.US, "%.1f", temp)
        val e = bigValue(c, r.left, y1, tTxt, if (prefs.useFahrenheit) "°F" else "°C", big, col)
        val slow = when (status) { PowerManager.THERMAL_STATUS_NONE -> null; PowerManager.THERMAL_STATUS_LIGHT -> "light slowdown"; PowerManager.THERMAL_STATUS_MODERATE -> "slowing down"; PowerManager.THERMAL_STATUS_SEVERE -> "slowed a lot"; else -> "critical heat" }
        val sub = "Battery" + (slow?.let { " · $it" } ?: "")
        if (compact) { val sp = text(p.text2, 12f); if (wide) c.drawText(fit(sub, sp, r.right - e - Theme.dp(12)), e + Theme.dp(12), y1, sp) else c.drawText(fit(sub, sp, r.width()), r.left, r.bottom, sp); return }
        c.drawText(fit(sub, text(p.text2, 12f), r.width()), r.left, y1 + Theme.dp(18), text(p.text2, 12f))
        var y = y1 + Theme.dp(30)
        if (!headroom.isNaN() && headroom > 0f) {
            c.drawText(fit("Heat headroom: ${(headroom * 100).roundToInt()}% of the slowdown point", text(p.text3, 11f, tab = true), r.width()), r.left, y + Theme.dp(10), text(p.text3, 11f, tab = true))
            bar(c, r.left, y + Theme.dp(16), r.right, headroom.coerceAtMost(1f), if (headroom > 0.85f) p.danger else p.accent, Theme.dp(4)); y += Theme.dp(28)
        }
        // The last hour of battery temperature, sampled while this tile is on screen.
        if (history.size >= 2 && r.bottom - y > Theme.dp(18)) {
            val lo = history.min() - 1; val hi = history.max() + 1; val path = Path(); val step = r.width() / 59f
            history.forEachIndexed { i, v -> val x = r.left + (60 - history.size + i) * step; val yy = r.bottom - (v - lo) / (hi - lo) * (r.bottom - y); if (i == 0) path.moveTo(x, yy) else path.lineTo(x, yy) }
            c.drawPath(path, Theme.stroke(Theme.withAlpha(col, 0.8f), 1.5f))
        }
    }
    override fun onTap(x: Float, y: Float) = cb.startSafely(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
}

class StorageWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    override fun drawContent(c: Canvas, r: RectF) {
        val st = StatFs(Environment.getDataDirectory().path); val total = st.totalBytes; val free = st.availableBytes
        val frac = ((total - free).toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
        title(c, r, "Storage", "${(frac * 100).roundToInt()}% used")
        val big = if (compact) Theme.dp(26) else Theme.dp(34)
        val y1 = r.top + Theme.dp(18) + big
        bigValue(c, r.left, y1, gb(free).removeSuffix(" GB"), "GB free", big, if (frac > 0.9f) p.danger else p.text1)
        bar(c, r.left, y1 + Theme.dp(10), r.right, frac, if (frac > 0.9f) p.danger else p.accent)
        if (!compact) c.drawText("${gb(total - free)} used of ${gb(total)}", r.left, y1 + Theme.dp(34), text(p.text3, 12f, tab = true))
    }
    override fun onTap(x: Float, y: Float) = cb.startSafely(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
}

// ======================================================================================================
// World clock
// ======================================================================================================

object Zones {
    /** City and its time zone. Abu Dhabi shares Dubai's zone. */
    val list = listOf(
        "Dubai" to "Asia/Dubai", "Abu Dhabi" to "Asia/Dubai", "Riyadh" to "Asia/Riyadh", "Doha" to "Asia/Qatar", "Kuwait City" to "Asia/Kuwait", "Muscat" to "Asia/Muscat",
        "London" to "Europe/London", "Berlin" to "Europe/Berlin", "Paris" to "Europe/Paris", "Amsterdam" to "Europe/Amsterdam", "Zurich" to "Europe/Zurich", "Istanbul" to "Europe/Istanbul", "Moscow" to "Europe/Moscow",
        "New York" to "America/New_York", "Chicago" to "America/Chicago", "San Francisco" to "America/Los_Angeles", "Seattle" to "America/Los_Angeles", "Toronto" to "America/Toronto", "Mexico City" to "America/Mexico_City", "São Paulo" to "America/Sao_Paulo",
        "Singapore" to "Asia/Singapore", "Kuala Lumpur" to "Asia/Kuala_Lumpur", "Bangkok" to "Asia/Bangkok", "Jakarta" to "Asia/Jakarta", "Hong Kong" to "Asia/Hong_Kong", "Shanghai" to "Asia/Shanghai",
        "Tokyo" to "Asia/Tokyo", "Seoul" to "Asia/Seoul", "Sydney" to "Australia/Sydney", "Melbourne" to "Australia/Melbourne", "Auckland" to "Pacific/Auckland",
        "India" to "Asia/Kolkata", "Karachi" to "Asia/Karachi", "Dhaka" to "Asia/Dhaka", "Kathmandu" to "Asia/Kathmandu", "Colombo" to "Asia/Colombo",
        "Nairobi" to "Africa/Nairobi", "Johannesburg" to "Africa/Johannesburg", "Cairo" to "Africa/Cairo", "Lagos" to "Africa/Lagos", "UTC" to "UTC",
    )
}

class WorldClockWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val tick = Runnable { invalidate() }
    private val key = "wc_${item.id}"
    private fun cities(): List<Pair<String, String>> {
        val a = prefs.json(key).optJSONArray("c") ?: return listOf("Dubai" to "Asia/Dubai")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { it.optString("n") to it.optString("z") }.filter { z -> try { ZoneId.of(z.second); true } catch (e: Exception) { false } }
    }
    private fun save(l: List<Pair<String, String>>) { prefs.setJson(key, JSONObject().put("c", JSONArray(l.map { JSONObject().put("n", it.first).put("z", it.second) }))); invalidate() }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun drawContent(c: Canvas, r: RectF) {
        removeCallbacks(tick); postDelayed(tick, 60_000 - (System.currentTimeMillis() % 60_000) + 50)
        val list = cities()
        if (list.isEmpty()) { title(c, r, "World clock"); c.drawText("Tap to add a city", r.left, r.top + Theme.dp(44), text(p.text1, 15f, Type.semibold)); return }
        val here = ZonedDateTime.now(); val f = clockFmt(context)
        val cols = when { wide -> min(list.size, 3); else -> 1 }
        val rowsN = if (wide) 1 else min(list.size, max(1, ((content.height() + Theme.dp(6)) / Theme.dp(54)).toInt()))
        val shown = list.take(cols * rowsN)
        val cw = r.width() / cols; val rh = r.height() / rowsN
        shown.forEachIndexed { i, (name, zone) ->
            val x = r.left + (i % cols) * cw; val y = r.top + (i / cols) * rh
            val t = ZonedDateTime.now(ZoneId.of(zone))
            val diffMin = (t.offset.totalSeconds - here.offset.totalSeconds) / 60
            val diff = if (diffMin == 0) "same time" else (if (diffMin > 0) "+" else "−") + "${abs(diffMin) / 60}" + (if (abs(diffMin) % 60 != 0) ":${String.format(Locale.US, "%02d", abs(diffMin) % 60)}" else "") + "h"
            val dayDiff = ChronoUnit.DAYS.between(here.toLocalDate(), t.toLocalDate())
            val day = when { dayDiff > 0 -> " · tomorrow"; dayDiff < 0 -> " · yesterday"; else -> "" }
            val np = text(p.text2, 13f, Type.medium)
            val isDay = t.hour in 6..17
            Glyphs.draw(c, if (isDay) Glyphs.SUN else Glyphs.MOON, x + Theme.dp(7), y + Theme.dp(7), Theme.dp(13), if (isDay) 0xFFF2B33D.toInt() else p.text3)
            c.drawText(fit(name, np, cw - Theme.dp(22)), x + Theme.dp(18), y + Theme.dp(12), np)
            val big = min(if (rowsN == 1) (if (compact) Theme.dp(28) else Theme.dp(36)) else Theme.dp(24), rh * 0.48f)
            val tp = text(p.text1, 10f, Type.semibold, tab = true).apply { textSize = big }
            val ty = y + Theme.dp(16) + big
            c.drawText(f.format(t), x, ty, tp)
            if (!DateFormat.is24HourFormat(context)) { val ap = text(p.text2, 12f, Type.medium); c.drawText(if (t.hour < 12) "AM" else "PM", x + tp.measureText(f.format(t)) + Theme.dp(4), ty, ap) }
            val sp = text(p.text3, 11f, tab = true)
            c.drawText(fit("$diff$day", sp, cw - Theme.dp(4)), x, ty + Theme.dp(15), sp)
        }
    }

    override fun onTap(x: Float, y: Float) = editCities()
    private fun editCities() {
        val cur = cities()
        val s = Sheet(cb.overlay).title("World clock", "Tap a city to remove it.")
        cur.forEach { (n, z) -> s.item(n, z.substringAfter('/').replace('_', ' '), glyph = Glyphs.CLOSE) { save(cities().filter { it.first != n || it.second != z }) } }
        if (cur.size < 6) s.button("Add a city", primary = true) { addCity() }
        s.show()
    }
    private fun addCity() {
        val s = Sheet(cb.overlay).title("Add a city")
        if (Utility.online(context)) s.item("Search any city…", "Looks up its time zone", glyph = Glyphs.SEARCH) {
            Sheet(cb.overlay).title("Search a city").input("Vancouver") { q ->
                if (q.isBlank()) return@input
                Net.async({ searchZones(q) }) { res ->
                    if (res.isNullOrEmpty()) { snack("No match for “${q.trim()}”"); return@async }
                    val pick = Sheet(cb.overlay).title("Which one?")
                    res.forEach { (n, region, z) -> pick.item(n, "$region · ${z.replace('_', ' ')}") { save((cities() + (n to z)).distinct()) } }
                    pick.show()
                }
            }.show()
        }
        Zones.list.filter { z -> cities().none { it.first == z.first } }.forEach { (n, z) -> s.item(n, z.replace('_', ' ')) { save((cities() + (n to z)).distinct()) } }
        s.show()
    }
    /** Open-Meteo's geocoder returns each place's time zone. */
    private fun searchZones(q: String): List<Triple<String, String, String>> {
        val raw = String(Net.get("https://geocoding-api.open-meteo.com/v1/search?name=${java.net.URLEncoder.encode(q.trim(), "UTF-8")}&count=8&language=en&format=json"))
        val a = JSONObject(raw).optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("timezone").isNotBlank() }
            .map { Triple(it.optString("name"), listOf(it.optString("admin1"), it.optString("country")).filter { s -> s.isNotBlank() }.joinToString(", "), it.optString("timezone")) }
    }
    override fun configActions(): List<Pair<String, () -> Unit>> = listOf("Cities" to { editCities() }, "Add a city" to { addCity() })
}

// ======================================================================================================
// Countdown
// ======================================================================================================

class CountdownWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val tick = Runnable { invalidate() }
    private val key = "cd_${item.id}"
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun drawContent(c: Canvas, r: RectF) {
        removeCallbacks(tick); postDelayed(tick, 30 * 60_000L)
        val o = prefs.json(key)
        val date = o.optString("date").takeIf { it.isNotBlank() }?.let { try { LocalDate.parse(it) } catch (e: Exception) { null } }
        if (date == null) { title(c, r, "Countdown"); c.drawText("Tap to pick a date", r.left, r.top + Theme.dp(44), text(p.text1, 15f, Type.semibold)); return }
        val name = o.optString("title").ifBlank { "Countdown" }
        val today = LocalDate.now(); val days = ChronoUnit.DAYS.between(today, date)
        title(c, r, name, date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())))
        val big = if (compact) Theme.dp(32) else Theme.dp(46)
        val y1 = r.top + Theme.dp(18) + big
        when {
            days == 0L -> bigValue(c, r.left, y1, "Today", null, big * 0.8f, p.accent)
            days > 0 -> bigValue(c, r.left, y1, days.toString(), if (days == 1L) "day left" else "days left", big)
            else -> bigValue(c, r.left, y1, (-days).toString(), if (days == -1L) "day ago" else "days ago", big, p.text2)
        }
        if (compact) return
        val from = o.optString("from").takeIf { it.isNotBlank() }?.let { try { LocalDate.parse(it) } catch (e: Exception) { null } }
        if (from != null && date.isAfter(from) && days >= 0) {
            val total = ChronoUnit.DAYS.between(from, date).toFloat(); val done = ChronoUnit.DAYS.between(from, today).toFloat()
            bar(c, r.left, y1 + Theme.dp(14), r.right, done / total)
            val w = days / 7; val d = days % 7
            c.drawText(if (days >= 7) "$w weeks${if (d > 0) " $d days" else ""}" else "This week", r.left, y1 + Theme.dp(36), text(p.text3, 12f, tab = true))
        }
    }

    override fun onTap(x: Float, y: Float) = edit()
    private fun edit() {
        val o = prefs.json(key)
        Sheet(cb.overlay).title("Countdown to…", "A name, then the date").input("Dubai interview", o.optString("title")) { t ->
            val cur = o.optString("date").takeIf { it.isNotBlank() }?.let { try { LocalDate.parse(it) } catch (e: Exception) { null } } ?: LocalDate.now().plusDays(30)
            try {
                DatePickerDialog(context, { _, yy, mm, dd ->
                    val d = LocalDate.of(yy, mm + 1, dd)
                    prefs.setJson(key, JSONObject().put("title", t.trim()).put("date", d.toString()).put("from", LocalDate.now().toString())); invalidate()
                }, cur.year, cur.monthValue - 1, cur.dayOfMonth).show()
            } catch (e: Exception) { snack("Couldn't open the date picker") }
        }.show()
    }
    override fun configActions(): List<Pair<String, () -> Unit>> = listOf("Change date" to { edit() })
}

// ======================================================================================================
// Radio: your favourite live station (or the last one), play/pause and next station.
// ======================================================================================================
class RadioWidget(ctx: Context, cb: HomeCallbacks, item: Item) : TileWidget(ctx, cb, item) {
    private val l: () -> Unit = { post { invalidate() } }
    private val playR = RectF(); private val nextR = RectF()
    override fun onAttachedToWindow() { super.onAttachedToWindow(); me.khanamir.lifeos.media.Player.listen(l) }
    override fun onDetachedFromWindow() { me.khanamir.lifeos.media.Player.unlisten(l); super.onDetachedFromWindow() }

    private fun station(): me.khanamir.lifeos.media.Track? {
        val cur = me.khanamir.lifeos.media.Player.current
        if (cur != null && cur.kind == "radio") return cur
        val h = me.khanamir.lifeos.media.History
        return h.favourites(context).firstOrNull { it.kind == "radio" } ?: h.recent(context).firstOrNull { it.kind == "radio" }
            ?: me.khanamir.lifeos.media.IndiaFM.cached(context)?.let { me.khanamir.lifeos.media.IndiaFM.playlist(it).firstOrNull() }
    }
    private fun radioPlaying() = me.khanamir.lifeos.media.Player.let { it.playing && it.current?.kind == "radio" }

    override fun drawContent(c: Canvas, r: RectF) {
        if (!Utility.online(context)) { needsStandard(c, r, "Radio"); return }
        val st = station(); val on = radioPlaying()
        val btn = min(r.height() * 0.62f, Theme.dp(44))
        nextR.set(r.right - btn, r.centerY() - btn / 2, r.right, r.centerY() + btn / 2)
        playR.set(nextR.left - Theme.dp(8) - btn, nextR.top, nextR.left - Theme.dp(8), nextR.bottom)
        val tw = playR.left - r.left - Theme.dp(8)
        title(c, RectF(r.left, r.top, r.left + tw, r.bottom), if (on) "On air" else "Radio")
        val name = st?.title ?: "India FM"
        c.drawText(fit(name, text(p.text1, 17f, Type.semibold), tw), r.left, r.centerY() + Theme.dp(6), text(p.text1, 17f, Type.semibold))
        val sub = when { me.khanamir.lifeos.media.Player.preparing && st?.id == me.khanamir.lifeos.media.Player.current?.id -> "Tuning in…"; on -> "Live"; st == null -> "Tap to find stations"; else -> "Tap to listen" }
        c.drawText(fit(sub, text(p.text3, 12f), tw), r.left, r.bottom - Theme.dp(2), text(p.text3, 12f))
        // Buttons.
        c.drawCircle(playR.centerX(), playR.centerY(), btn / 2, Theme.fill(p.accent))
        Glyphs.draw(c, if (on) Glyphs.PAUSE else Glyphs.PLAY, playR.centerX(), playR.centerY(), btn * 0.5f, p.onAccent)
        c.drawCircle(nextR.centerX(), nextR.centerY(), btn / 2, Theme.fill(p.surface2))
        Glyphs.draw(c, Glyphs.NEXT, nextR.centerX(), nextR.centerY(), btn * 0.45f, p.text1)
    }

    override fun onTap(x: Float, y: Float) {
        if (preview || !Utility.online(context)) return
        cb.haptic()
        val P = me.khanamir.lifeos.media.Player
        if (nextR.contains(x, y)) { if (P.current?.kind == "radio") P.next(context) else start(1); return }
        if (P.current?.kind == "radio") { P.toggle(context); return }
        start(0)
    }
    /** Builds the queue: your station first, then each India FM brand. */
    private fun start(skip: Int) {
        snack("Tuning in…")
        val app = context.applicationContext
        Net.async({
            val fm = me.khanamir.lifeos.media.IndiaFM.playlist(me.khanamir.lifeos.media.IndiaFM.all(app))
            (listOfNotNull(station()) + fm).distinctBy { it.uri }
        }) { q -> if (q.isNullOrEmpty()) snack("No stations reachable right now") else me.khanamir.lifeos.media.Player.play(context, q, skip.coerceAtMost(q.size - 1)) }
    }
}
