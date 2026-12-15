package me.khanamir.lifeos.standby

import me.khanamir.lifeos.call.Col
import me.khanamir.lifeos.call.Fill
import me.khanamir.lifeos.call.Pen
import me.khanamir.lifeos.wallpaper.Input
import me.khanamir.lifeos.wallpaper.Prism
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * New standby (always-on style) faces, all original designs. Pure Kotlin through Pen so each can be checked
 * off the phone. They stay mostly black for OLED screens; the standby screen shifts them every minute so
 * nothing burns in. Inputs: hour (0..23), minute, second (with fraction), date text, accent colour.
 */
class Faces {
    companion object {
        const val FIRST = 4
        val NAMES = listOf("Glass", "Prism", "Orbit", "Dot matrix", "Horizon")
        /** Faces that move every frame (Orbit redraws every second, the rest every minute). */
        fun animated(style: Int) = style == 5 || style == 7
    }
    private val f = Fill()
    private val px = FloatArray(200); private val py = FloatArray(200)
    private var prism: Prism? = null; private val inp = Input()

    /** Draws face [style] (4..8). Returns the y below the clock, for the info lines under it. */
    fun draw(p: Pen, style: Int, w: Float, h: Float, cx: Float, cy: Float, hr: Int, mn: Int, sec: Float, h24: Boolean, date: String, acc: Int, t: Float): Float {
        val hh = if (h24) "%02d".format(hr) else ((hr + 11) % 12 + 1).toString()
        val mm = "%02d".format(mn)
        return when (style) {
            4 -> glass(p, w, cx, cy, "$hh:$mm", date, acc)
            5 -> prismFace(p, w, h, cx, cy, "$hh:$mm", date, acc, t)
            6 -> orbit(p, w, cx, cy, hr, mn, sec, "$hh:$mm", date, acc)
            7 -> dots(p, w, cx, cy, hh, mm, date, acc, t, sec)
            else -> horizon(p, w, h, cx, cy, hr, mn, "$hh:$mm", date, acc)
        }
    }

    /** Glass: large frosted digits with a thin coloured refraction on each side. */
    private fun glass(p: Pen, w: Float, cx: Float, cy: Float, time: String, date: String, acc: Int): Float {
        val size = w * 0.3f; val o = size * 0.018f
        p.text(time, cx - o, cy, size, 0, 0, f.solid(Col.alpha(Col.hue(0.53f), 0.42f), add = true))
        p.text(time, cx + o, cy, size, 0, 0, f.solid(Col.alpha(Col.hue(0.88f), 0.42f), add = true))
        p.text(time, cx, cy, size, 0, 0, f.linearN(0f, cy - size * 0.75f, 0f, cy, intArrayOf(0xF2FFFFFF.toInt(), 0xB3E8EEFF.toInt(), 0x66B8C4E0), floatArrayOf(0f, 0.45f, 1f)))
        // A glint across the glass.
        p.text(time, cx, cy, size, 0, 0, f.linearN(cx - size, cy - size, cx + size, cy, intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.42f, 0.5f, 0.58f, 1f), add = true))
        p.text(date.uppercase(), cx, cy + size * 0.32f, w * 0.04f, 1, 0, f.solid(Col.alpha(Col.mix(0xFFFFFFFF.toInt(), acc, 0.35f), 0.85f)))
        return cy + size * 0.5f
    }

    /** Prism: the glass-ribbon scene, darkened, behind a bold clock. */
    private fun prismFace(p: Pen, w: Float, h: Float, cx: Float, cy: Float, time: String, date: String, acc: Int, t: Float): Float {
        val pr = prism ?: Prism().also { prism = it }
        pr.size(w, h); inp.t = t; inp.tx = 0.35f * sin(t * 0.05f); inp.ty = 0.25f * cos(t * 0.037f)
        pr.draw(p, inp)
        p.rect(0f, 0f, w, h, f.solid(0x8C000000.toInt()))
        val size = w * 0.27f
        p.text(time, cx, cy, size, 2, 0, f.solid(0xF2FFFFFF.toInt()))
        p.text(date, cx, cy + size * 0.36f, w * 0.042f, 1, 0, f.solid(0xCCFFFFFF.toInt()))
        return cy + size * 0.55f
    }

    /** A thin ring as one polygon: outer loop, then inner loop the other way. */
    private fun ring(p: Pen, cx: Float, cy: Float, rx: Float, ry: Float, th: Float, fl: Fill) {
        val n = 72; var k = 0
        for (i in 0..n) { val a = i * 2 * PI.toFloat() / n; px[k] = cx + cos(a) * (rx + th); py[k] = cy + sin(a) * (ry + th * ry / rx); k++ }
        for (i in n downTo 0) { val a = i * 2 * PI.toFloat() / n; px[k] = cx + cos(a) * (rx - th); py[k] = cy + sin(a) * (ry - th * ry / rx); k++ }
        p.poly(px, py, k, fl)
    }

    /** Orbit: hours ride the inner orbit, minutes the outer, a spark marks the seconds. Seen at a tilt. */
    private fun orbit(p: Pen, w: Float, cx: Float, cy: Float, hr: Int, mn: Int, sec: Float, time: String, date: String, acc: Int): Float {
        val R1 = w * 0.25f; val R2 = w * 0.4f; val tilt = 0.42f
        val acc2 = Col.hue(0.08f, 0.7f)
        p.oval(cx, cy, R2 * 1.2f, R2 * 1.2f * tilt, f.radial(cx, cy, R2 * 1.2f, Col.alpha(acc, 0.1f), 0x00000000, add = true))
        ring(p, cx, cy, R1, R1 * tilt, w * 0.0016f, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.28f)))
        ring(p, cx, cy, R2, R2 * tilt, w * 0.0016f, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.2f)))
        // Minute ticks on the outer orbit.
        for (i in 0 until 60 step 5) {
            val a = i / 60f * 2 * PI.toFloat() - PI.toFloat() / 2
            val x = cx + cos(a) * R2; val y = cy + sin(a) * R2 * tilt
            p.oval(x, y, w * 0.004f, w * 0.004f, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.45f)))
        }
        // Planet (hour), moon (minute), spark (second). Things in front draw larger and brighter.
        fun body(r0: Float, frac: Float, size: Float, c: Int, glow: Float) {
            val a = frac * 2 * PI.toFloat() - PI.toFloat() / 2
            val x = cx + cos(a) * r0; val y = cy + sin(a) * r0 * tilt
            val depth = 0.85f + 0.15f * sin(a)
            p.oval(x, y, size * 3.2f * depth, size * 3.2f * depth, f.radial(x, y, size * 3.2f * depth, Col.alpha(c, glow), 0x00000000, add = true))
            p.oval(x, y, size * depth, size * depth, f.radialN(x - size * 0.3f, y - size * 0.35f, size * 1.6f * depth, intArrayOf(Col.mix(0xFFFFFFFF.toInt(), c, 0.3f), c, Col.shade(c, 0.35f)), floatArrayOf(0f, 0.45f, 1f)))
        }
        body(R1, ((hr % 12) + mn / 60f) / 12f, w * 0.032f, acc, 0.45f)
        body(R2, (mn + sec / 60f) / 60f, w * 0.02f, acc2, 0.4f)
        val sa = sec / 60f * 2 * PI.toFloat() - PI.toFloat() / 2
        val sx = cx + cos(sa) * R2; val sy = cy + sin(sa) * R2 * tilt
        p.oval(sx, sy, w * 0.02f, w * 0.02f, f.radial(sx, sy, w * 0.02f, 0xCCFFFFFF.toInt(), 0x00FFFFFF, add = true))
        // Sun in the middle with the time.
        p.oval(cx, cy, w * 0.09f, w * 0.09f, f.radial(cx, cy, w * 0.09f, Col.alpha(Col.mix(0xFFFFFFFF.toInt(), acc, 0.4f), 0.35f), 0x00000000, add = true))
        p.text(time, cx, cy + w * 0.025f, w * 0.075f, 1, 0, f.solid(0xF2FFFFFF.toInt()))
        p.text(date, cx, cy + R2 * tilt + w * 0.1f, w * 0.04f, 1, 0, f.solid(0xB3FFFFFF.toInt()))
        return cy + R2 * tilt + w * 0.16f
    }

    // 5×7 dot-matrix digits.
    private val glyphs = mapOf(
        '0' to "01110100011001110101110011000101110", '1' to "00100011000010000100001000010001110",
        '2' to "01110100010000100010001000100011111", '3' to "11111000100010000010000011000101110",
        '4' to "00010001100101010010111110001000010", '5' to "11111100001111000001000011000101110",
        '6' to "00110010001000011110100011000101110", '7' to "11111000010001000100010000100001000",
        '8' to "01110100011000101110100011000101110", '9' to "01110100011000101111000010001001100")

    /** Dot matrix: glowing dots, each breathing slightly out of step; the colon blinks with the seconds. */
    private fun dots(p: Pen, w: Float, cx: Float, cy: Float, hh: String, mm: String, date: String, acc: Int, t: Float, sec: Float): Float {
        val s = "${hh.padStart(2, ' ')}:$mm"
        val totalCols = s.length * 6 - 1 - 4   // the colon is 2 columns wide, not 6
        val gap = w * 0.86f / totalCols; val cell = gap / 1.4f
        var x = cx - totalCols * gap / 2; val top = cy - 7 * gap
        val hot = Col.mix(0xFFFFFFFF.toInt(), acc, 0.55f)
        for (ch in s) {
            if (ch == ':') {
                val on = (sec % 1f) < 0.5f
                for (r in intArrayOf(2, 4)) dot(p, x + gap * 0.5f, top + r * gap, cell, if (on) hot else Col.alpha(acc, 0.25f), if (on) 1f else 0.3f)
                x += gap * 2; continue
            }
            val g = glyphs[ch]
            for (r in 0 until 7) for (c in 0 until 5) {
                val on = g != null && g[r * 5 + c] == '1'
                val dx = x + c * gap; val dy = top + r * gap
                if (on) dot(p, dx, dy, cell, hot, 0.82f + 0.18f * sin(t * 1.6f + r * 0.7f + c * 0.9f + x * 0.01f))
                else p.oval(dx, dy, cell * 0.28f, cell * 0.28f, f.solid(Col.alpha(acc, 0.07f)))
            }
            x += gap * 6
        }
        p.text(date.uppercase(), cx, cy + gap * 1.8f, w * 0.038f, 1, 0, f.solid(Col.alpha(hot, 0.75f)))
        return cy + gap * 3.2f
    }
    private fun dot(p: Pen, x: Float, y: Float, cell: Float, c: Int, k: Float) {
        p.oval(x, y, cell * 1.7f, cell * 1.7f, f.radial(x, y, cell * 1.7f, Col.alpha(c, 0.28f * k), 0x00000000, add = true))
        p.oval(x, y, cell * 0.5f, cell * 0.5f, f.radialN(x, y, cell * 0.5f, intArrayOf(Col.alpha(0xFFFFFFFF.toInt(), k), Col.alpha(c, k), Col.alpha(c, 0f)), floatArrayOf(0f, 0.6f, 1f)))
    }

    /** Horizon: the sun (or moon) rides an arc across the sky by the time of day; the horizon glows to match. */
    private fun horizon(p: Pen, w: Float, h: Float, cx: Float, cy: Float, hr: Int, mn: Int, time: String, date: String, acc: Int): Float {
        val day = hr + mn / 60f
        val isDay = day in 6f..18.5f
        val frac = if (isDay) (day - 6f) / 12.5f else ((day + 24 - 18.5f) % 24) / 11.5f
        val sky = when { day < 5.5f || day > 20f -> 0xFF3B5BDB.toInt(); day < 8f -> 0xFFFF8A4C.toInt(); day > 17f -> 0xFFFF6B4A.toInt(); else -> 0xFFFFC46B.toInt() }
        val R = w * 0.4f; val hy = cy + w * 0.06f
        // Arc path (dashed dots) and the horizon glow.
        for (i in 0..40) { val a = PI.toFloat() * (1 + i / 40f); p.oval(cx + cos(a) * R, hy + sin(a) * R * 0.75f, w * 0.0025f, w * 0.0025f, f.solid(0x40FFFFFF)) }
        p.oval(cx, hy, w * 0.62f, w * 0.18f, f.radial(cx, hy, w * 0.62f, Col.alpha(sky, 0.38f), 0x00000000, add = true))
        p.rect(cx - w * 0.46f, hy, cx + w * 0.46f, hy + w * 0.003f, f.linearN(cx - w * 0.46f, 0f, cx + w * 0.46f, 0f, intArrayOf(0x00FFFFFF, Col.alpha(Col.mix(0xFFFFFFFF.toInt(), sky, 0.4f), 0.8f), 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f)))
        // Reflection band under the horizon.
        p.oval(cx, hy + w * 0.004f, w * 0.42f, w * 0.07f, f.radialN(cx, hy + w * 0.004f, w * 0.42f, intArrayOf(Col.alpha(sky, 0.22f), Col.alpha(sky, 0.08f), 0x00000000), floatArrayOf(0f, 0.5f, 1f), add = true))
        val a = PI.toFloat() * (1 + frac.coerceIn(0f, 1f)); val sx = cx + cos(a) * R; val sy = hy + sin(a) * R * 0.75f
        val bodyC = if (isDay) Col.mix(0xFFFFF3D6.toInt(), sky, 0.35f) else 0xFFDCE6FF.toInt()
        p.oval(sx, sy, w * 0.16f, w * 0.16f, f.radial(sx, sy, w * 0.16f, Col.alpha(bodyC, 0.4f), 0x00000000, add = true))
        p.oval(sx, sy, w * 0.04f, w * 0.04f, f.radialN(sx - w * 0.012f, sy - w * 0.012f, w * 0.06f, intArrayOf(0xFFFFFFFF.toInt(), bodyC, Col.shade(bodyC, 0.7f)), floatArrayOf(0f, 0.5f, 1f)))
        if (!isDay) p.oval(sx + w * 0.017f, sy - w * 0.01f, w * 0.034f, w * 0.034f, f.solid(0xFF000000.toInt()))   // crescent
        val size = w * 0.2f
        p.text(time, cx, hy + w * 0.3f, size, 0, 0, f.solid(0xF2FFFFFF.toInt()))
        p.text(date, cx, hy + w * 0.3f + size * 0.42f, w * 0.04f, 1, 0, f.solid(Col.alpha(Col.mix(0xFFFFFFFF.toInt(), sky, 0.3f), 0.8f)))
        return hy + w * 0.3f + size * 0.7f
    }
}
