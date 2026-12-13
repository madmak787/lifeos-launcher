package me.khanamir.lifeos.widgets

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Ui
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The LIFE.OS core from the poster, rendered live: two wireframe cubes turning in opposite
 * directions around a neural icosahedron, on a holographic platform, with data traces
 * running out to real readouts.
 */
class CoreWidget(ctx: Context, host: Host, item: Item) : WidgetView(ctx, host, item) {
    override val framed = false
    override val animated = true

    private val accent = Ui.accent
    private val edgeA = Fx.glowStroke(accent, 1.4f, 7f)
    private val edgeB = Fx.glowStroke(Fx.BLUE, 1.2f, 6f)
    private val neural = Fx.glowStroke(Ui.withAlpha(accent, 0.55f), 0.8f, 3f)
    private val node = Fx.glowFill(accent, 5f)
    private val ring = Fx.glowStroke(Ui.withAlpha(accent, 0.7f), 1.2f, 6f)
    private val trace = Fx.glowStroke(Ui.withAlpha(accent, 0.45f), 1f, 3f)
    private val packet = Fx.glowFill(accent, 8f)
    private val word = Fx.glowText(Ui.T1, 13f, Fonts.displayBold, 10f, 0.08f).apply { textAlign = Paint.Align.CENTER }
    private val chipText = Fx.label(Ui.T1, 10f)
    private val chipVal = Fx.glowText(accent, 12f, Fonts.monoMedium, 6f).apply { fontFeatureSettings = "'tnum' 1" }

    private val cube = arrayOf(
        floatArrayOf(-1f, -1f, -1f), floatArrayOf(1f, -1f, -1f), floatArrayOf(1f, 1f, -1f), floatArrayOf(-1f, 1f, -1f),
        floatArrayOf(-1f, -1f, 1f), floatArrayOf(1f, -1f, 1f), floatArrayOf(1f, 1f, 1f), floatArrayOf(-1f, 1f, 1f)
    )
    private val cubeEdges = arrayOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 4 to 5, 5 to 6, 6 to 7, 7 to 4, 0 to 4, 1 to 5, 2 to 6, 3 to 7)
    private val ico: Array<FloatArray>
    private val icoEdges: List<Pair<Int, Int>>

    init {
        val g = (1 + sqrt(5f)) / 2
        val raw = listOf(
            floatArrayOf(0f, 1f, g), floatArrayOf(0f, -1f, g), floatArrayOf(0f, 1f, -g), floatArrayOf(0f, -1f, -g),
            floatArrayOf(1f, g, 0f), floatArrayOf(-1f, g, 0f), floatArrayOf(1f, -g, 0f), floatArrayOf(-1f, -g, 0f),
            floatArrayOf(g, 0f, 1f), floatArrayOf(-g, 0f, 1f), floatArrayOf(g, 0f, -1f), floatArrayOf(-g, 0f, -1f)
        )
        val e = ArrayList<Pair<Int, Int>>()
        for (i in raw.indices) for (j in i + 1 until raw.size) {
            val d = sqrt((0..2).map { (raw[i][it] - raw[j][it]).let { v -> v * v } }.sum())
            if (kotlin.math.abs(d - 2f) < 0.01f) e.add(i to j)
        }
        val n = sqrt(1 + g * g)
        ico = raw.map { v -> floatArrayOf(v[0] / n, v[1] / n, v[2] / n) }.toTypedArray()
        icoEdges = e
    }

    private class Pt(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f)

    private fun project(v: FloatArray, yaw: Float, pitch: Float, cx: Float, cy: Float, s: Float, out: Pt) {
        val x1 = v[0] * cos(yaw) + v[2] * sin(yaw)
        val z1 = -v[0] * sin(yaw) + v[2] * cos(yaw)
        val y2 = v[1] * cos(pitch) - z1 * sin(pitch)
        val z2 = v[1] * sin(pitch) + z1 * cos(pitch)
        val p = 4.5f / (4.5f + z2)
        out.x = cx + x1 * s * p; out.y = cy + y2 * s * p; out.z = z2
    }

    private val pts = Array(12) { Pt() }

    private fun drawShape(c: Canvas, verts: Array<FloatArray>, edges: List<Pair<Int, Int>>, yaw: Float, pitch: Float,
                          cx: Float, cy: Float, s: Float, paint: Paint, nodes: Boolean) {
        for (i in verts.indices) project(verts[i], yaw, pitch, cx, cy, s, pts[i])
        val baseAlpha = Color.alpha(paint.color)
        for ((a, b) in edges) {
            val depth = ((pts[a].z + pts[b].z) / 2f + 1.6f) / 3.2f   // 0 front .. 1 back
            paint.alpha = (baseAlpha * (1f - depth * 0.65f)).toInt().coerceIn(20, 255)
            c.drawLine(pts[a].x, pts[a].y, pts[b].x, pts[b].y, paint)
        }
        paint.alpha = baseAlpha
        if (nodes) for (i in verts.indices) {
            val depth = (pts[i].z + 1f) / 2f
            node.alpha = (255 * (1f - depth * 0.6f)).toInt().coerceIn(40, 255)
            c.drawCircle(pts[i].x, pts[i].y, Ui.dp(1.8f + (1f - depth) * 1.2f), node)
        }
    }

    override fun drawContent(c: Canvas, r: RectF) {
        val t = if (Fx.animate) Fx.t else 1.2f
        val w = r.width(); val h = r.height()
        val cx = r.centerX(); val cy = r.top + h * 0.42f
        val s = minOf(w * 0.20f, h * 0.27f)

        // Platform: stacked rings, dashed outer ring turning
        val baseY = r.top + h * 0.84f
        val rx = s * 1.9f; val ry = s * 0.34f
        val beam = Paint().apply { shader = LinearGradient(0f, cy, 0f, baseY, intArrayOf(0, Ui.withAlpha(accent, 0.22f)), null, Shader.TileMode.CLAMP) }
        val bp = Path().apply { moveTo(cx - s * 0.9f, baseY); lineTo(cx - s * 0.35f, cy); lineTo(cx + s * 0.35f, cy); lineTo(cx + s * 0.9f, baseY); close() }
        c.drawPath(bp, beam)
        for (k in 0..2) {
            val f = 1f - k * 0.22f
            val o = RectF(cx - rx * f, baseY - ry * f + k * Ui.dp(3), cx + rx * f, baseY + ry * f + k * Ui.dp(3))
            ring.pathEffect = if (k == 0) DashPathEffect(floatArrayOf(Ui.dp(10), Ui.dp(6)), -t * Ui.dp(30)) else null
            ring.alpha = (180 - k * 50)
            c.drawOval(o, ring)
        }
        ring.pathEffect = null
        c.drawText("LIFE.OS", cx, baseY + ry + Ui.dp(22), word)

        // Core glow
        val pulse = 1f + 0.08f * sin(t * 2.2f)
        val glow = Paint().apply { shader = RadialGradient(cx, cy, s * 1.3f * pulse, intArrayOf(Ui.withAlpha(accent, 0.45f), Ui.withAlpha(Fx.BLUE, 0.12f), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP) }
        c.drawCircle(cx, cy, s * 1.3f * pulse, glow)

        val pitch = 0.5f + 0.06f * sin(t * 0.4f)
        drawShape(c, cube, cubeEdges.toList(), t * 0.35f, pitch, cx, cy, s * 0.95f, edgeA, false)
        drawShape(c, cube, cubeEdges.toList(), -t * 0.55f + 0.4f, pitch, cx, cy, s * 0.6f, edgeB, false)
        drawShape(c, ico, icoEdges, t * 0.9f, t * 0.37f, cx, cy, s * 0.62f, neural, true)

        // Data traces to readouts
        val st = Stats.get(context)
        val left = listOf("LIFE" to st.life, "FOCUS" to st.focus, "STREAK" to st.streak)
        val right = listOf("BATT" to st.batt, "MEM" to st.mem, "WEEK" to st.week)
        val rowH = minOf(Ui.dp(40), h * 0.2f)
        val top0 = cy - rowH
        for (side in 0..1) {
            val list = if (side == 0) left else right
            list.forEachIndexed { i, (k, v) ->
                val y = top0 + i * rowH
                val chipW = Ui.dp(76)
                val x0 = if (side == 0) r.left else r.right - chipW
                val chip = RectF(x0, y - Ui.dp(14), x0 + chipW, y + Ui.dp(14))
                Fx.hudPanel(c, chip, accent, 0.4f, Fx.GLASS, 6f)
                c.drawText(k, chip.left + Ui.dp(8), chip.top + Ui.dp(11), chipText.apply { color = Ui.T2 })
                c.drawText(v, chip.left + Ui.dp(8), chip.bottom - Ui.dp(5), chipVal)
                // trace: chip -> elbow -> core
                val sx = if (side == 0) chip.right else chip.left
                val ex = if (side == 0) cx - s * 0.75f else cx + s * 0.75f
                val mx = (sx + ex) / 2f
                val ey = cy + (i - 1) * s * 0.35f
                val path = Path().apply { moveTo(sx, y); lineTo(mx, y); lineTo(mx + (ex - mx) * 0.3f, ey); lineTo(ex, ey) }
                c.drawPath(path, trace)
                // moving packet along the first segment and elbow
                val u = Fx.fract(t * 0.45f + i * 0.33f + side * 0.17f)
                val ex2 = mx + (ex - mx) * 0.3f
                val (px, py) = when {
                    u < 0.5f -> (sx + (mx - sx) * (u / 0.5f)) to y
                    u < 0.7f -> { val k = (u - 0.5f) / 0.2f; (mx + (ex2 - mx) * k) to (y + (ey - y) * k) }
                    else -> (ex2 + (ex - ex2) * ((u - 0.7f) / 0.3f)) to ey
                }
                c.drawCircle(px, py, Ui.dp(2f), packet)
            }
        }
    }

    override fun onTap(x: Float, y: Float) { host.startSafely(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }

    /** Readouts, refreshed at most every 5 s. */
    object Stats {
        class S(val life: String, val focus: String, val streak: String, val batt: String, val mem: String, val week: String, val at: Long)
        private var last: S? = null
        fun get(ctx: Context): S {
            val l = last
            if (l != null && System.currentTimeMillis() - l.at < 5000) return l
            val p = Prefs.get(ctx)
            val life = if (p.birthEpochDay < 0) "SET" else {
                val b = LocalDate.ofEpochDay(p.birthEpochDay)
                val total = ChronoUnit.DAYS.between(b, b.plusYears(p.horizonYears.toLong())).toDouble()
                String.format(Locale.US, "%.1f%%", ChronoUnit.DAYS.between(b, LocalDate.now()) / total * 100)
            }
            val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val batt = bi?.let { "${it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)}%" } ?: "--"
            val mi = ActivityManager.MemoryInfo(); ctx.getSystemService(ActivityManager::class.java)!!.getMemoryInfo(mi)
            val mem = String.format(Locale.US, "%.1fG", mi.availMem / 1_073_741_824.0)
            val week = "W" + LocalDate.now().get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
            return S(life, "${Focus.today(p)} today", "${Focus.streak(p)} d", batt, mem, week, System.currentTimeMillis()).also { last = it }
        }
        fun clear() { last = null }
    }
}

private typealias Color = android.graphics.Color
