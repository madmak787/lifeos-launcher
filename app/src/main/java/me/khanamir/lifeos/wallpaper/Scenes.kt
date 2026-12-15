package me.khanamir.lifeos.wallpaper

import me.khanamir.lifeos.call.Col
import me.khanamir.lifeos.call.Fill
import me.khanamir.lifeos.call.Pen
import me.khanamir.lifeos.call.Rnd
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Live wallpaper scenes, drawn through Pen (pure Kotlin, so each can be rendered and checked off the phone).
 * Inputs every frame: seconds, phone tilt (-1..1, smoothed), and for Pulse the music bands and beat.
 * All original designs.
 */

class Input {
    var t = 0f; var tx = 0f; var ty = 0f
    var bands = FloatArray(48); var pulse = 0f; var playing = false
    var accent = 0xFF7AA7FF.toInt()
}

abstract class Scene {
    protected var w = 0f; protected var h = 0f
    open fun size(width: Float, height: Float) { w = width; h = height }
    abstract fun draw(p: Pen, i: Input)
    protected val f = Fill()
    protected val px = FloatArray(64); protected val py = FloatArray(64)
    protected fun quad(p: Pen, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, fl: Fill) {
        px[0] = x0; py[0] = y0; px[1] = x1; py[1] = y1; px[2] = x2; py[2] = y2; px[3] = x3; py[3] = y3; p.poly(px, py, 4, fl)
    }
    companion object {
        const val PRISM = 0; const val GALAXY = 1; const val AURORA = 2; const val PULSE = 3
        val NAMES = listOf("Prism", "Galaxy", "Aurora", "Pulse")
        val BLURBS = listOf(
            "Glass ribbons that catch the light as you tilt the phone",
            "A slowly turning spiral galaxy; tilt to look around it",
            "Northern lights over dark mountains, drifting all night",
            "Moves with your music: a breathing orb, sound rays and ripples on every beat")
        fun make(i: Int): Scene = when (i) { GALAXY -> Galaxy(); AURORA -> Aurora(); PULSE -> Pulse(); else -> Prism() }
    }
}

private fun fract(x: Float) = x - floor(x)

/** Prism: iridescent glass ribbons crossing a dark field; the sheen slides with tilt like light on glass. */
class Prism : Scene() {
    private val n = 7
    private val ang = FloatArray(n); private val off = FloatArray(n); private val wid = FloatArray(n); private val hue = FloatArray(n); private val ph = FloatArray(n)
    private val cols = IntArray(7); private val pos = FloatArray(7)
    private val sx = FloatArray(22); private val sy = FloatArray(22); private val sp = FloatArray(22)
    init {
        val r = Rnd(42)
        for (k in 0 until n) { ang[k] = -0.95f + r.next() * 0.5f; off[k] = (k - n / 2f) / n * 1.4f + (r.next() - 0.5f) * 0.12f; wid[k] = 0.1f + r.next() * 0.16f; hue[k] = 0.5f + r.next() * 0.35f; ph[k] = r.next() }
        for (k in sx.indices) { sx[k] = r.next(); sy[k] = r.next(); sp[k] = r.next() }
    }
    override fun draw(p: Pen, i: Input) {
        p.rect(0f, 0f, w, h, f.linear(0f, 0f, w * 0.3f, h, 0xFF06070C.toInt(), 0xFF0A0B14.toInt()))
        // A faint coloured bloom that follows the light.
        val lx = w * (0.5f - i.tx * 0.35f); val ly = h * (0.35f - i.ty * 0.25f)
        p.oval(lx, ly, w * 0.9f, w * 0.9f, f.radial(lx, ly, w * 0.9f, Col.alpha(Col.hue(0.62f + i.tx * 0.1f, 0.7f), 0.16f), 0x00000000, add = true))
        val diag = sqrt(w * w + h * h)
        for (k in 0 until n) {
            val a = ang[k] + i.tx * 0.04f; val c = cos(a); val s = sin(a)
            // Ribbon centre line through a point offset across the screen.
            val cx = w / 2 + (-s) * off[k] * w * 0.9f + i.tx * w * 0.03f * (k % 3 - 1); val cy = h / 2 + c * off[k] * w * 0.9f + i.ty * h * 0.02f * (k % 2)
            val hw = wid[k] * w * 0.5f
            val ax = cx - c * diag; val ay = cy - s * diag; val bx = cx + c * diag; val by = cy + s * diag
            val nx = -s * hw; val ny = c * hw
            // Where the sheen sits across the ribbon: moves with tilt, drifts slowly.
            val sheen = (0.5f + 0.42f * sin((i.tx * 1.6f + i.ty * 0.9f) * 2.2f + ph[k] * 6.28f + i.t * 0.07f)).coerceIn(0.14f, 0.86f)
            val hh = hue[k] + i.tx * 0.18f + i.ty * 0.1f + i.t * 0.004f
            val base = Col.hue(hh, 0.55f, 0.9f); val hot = Col.hue(hh + 0.12f, 0.75f, 1f)
            cols[0] = Col.alpha(base, 0.05f); pos[0] = 0f
            cols[1] = Col.alpha(base, 0.1f); pos[1] = sheen - 0.13f
            cols[2] = Col.alpha(hot, 0.32f); pos[2] = sheen - 0.045f
            cols[3] = Col.alpha(Col.mix(0xFFFFFFFF.toInt(), hot, 0.25f), 0.62f); pos[3] = sheen
            cols[4] = Col.alpha(Col.hue(hh - 0.1f, 0.75f), 0.3f); pos[4] = sheen + 0.045f
            cols[5] = Col.alpha(base, 0.08f); pos[5] = sheen + 0.13f
            cols[6] = Col.alpha(base, 0.03f); pos[6] = 1f
            quad(p, ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny, ax - nx, ay - ny, f.linearN(cx + nx, cy + ny, cx - nx, cy - ny, cols, pos, add = true))
            // Crisp edge highlight on one side.
            val ex = nx * 0.985f; val ey = ny * 0.985f
            quad(p, ax + nx, ay + ny, bx + nx, by + ny, bx + ex, by + ey, ax + ex, ay + ey, f.solid(Col.alpha(Col.mix(0xFFFFFFFF.toInt(), base, 0.4f), 0.22f), add = true))
        }
        // Glints: tiny stars that flare as the tilt passes them.
        for (k in sx.indices) {
            val x = sx[k] * w; val y = sy[k] * h
            val g = (0.5f + 0.5f * cos((sx[k] * 7f + sy[k] * 5f - i.tx * 3.2f - i.ty * 2.4f) * 2f + i.t * (0.4f + sp[k] * 0.5f))).pow(28f)
            if (g < 0.04f) continue
            val r = w * (0.006f + 0.014f * g)
            p.oval(x, y, r * 3, r * 3, f.radial(x, y, r * 3, Col.alpha(0xFFFFFFFF.toInt(), 0.7f * g), 0x00FFFFFF, add = true))
            quad(p, x - r * 5, y - r * 0.12f, x + r * 5, y - r * 0.12f, x + r * 5, y + r * 0.12f, x - r * 5, y + r * 0.12f, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.45f * g), add = true))
            quad(p, x - r * 0.12f, y - r * 5, x + r * 0.12f, y - r * 5, x + r * 0.12f, y + r * 5, x - r * 0.12f, y + r * 5, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.45f * g), add = true))
        }
        // Vignette.
        p.oval(w / 2, h / 2, diag * 0.75f, diag * 0.75f, f.radialN(w / 2, h / 2, diag * 0.75f, intArrayOf(0x00000000, 0x00000000, 0xB0000000.toInt()), floatArrayOf(0f, 0.55f, 1f)))
    }
}

/** Galaxy: a two-armed spiral in 3D, turning slowly (inner stars faster), seen at an angle you tilt. */
class Galaxy : Scene() {
    private val n = 2600
    private val r = FloatArray(n); private val a = FloatArray(n); private val z = FloatArray(n); private val c = IntArray(n); private val s = FloatArray(n); private val tw = FloatArray(n)
    private val bg = 220
    private val bx = FloatArray(bg); private val by = FloatArray(bg); private val bs = FloatArray(bg)
    init {
        val rn = Rnd(7)
        for (k in 0 until n) {
            val core = rn.next() < 0.22f
            val rr = if (core) rn.next().pow(1.6f) * 0.2f else 0.06f + rn.next().pow(0.8f) * 0.94f
            val arm = if (rn.int(2) == 0) 0f else PI.toFloat()
            val g = (rn.next() + rn.next() + rn.next()) / 3f - 0.5f          // stars bunch along the arm
            val field = rn.next() < 0.3f                                         // a third are spread through the disk
            val spread = if (field) rn.next() * 6.28f else g * (0.9f + rr * 0.9f)
            r[k] = rr; a[k] = arm + rr * 5.6f + spread; z[k] = (rn.next() - 0.5f) * 0.07f * (1.2f - rr)
            val pick = rn.next()
            c[k] = when {
                rr < 0.16f -> Col.mix(0xFFFFE2B0.toInt(), 0xFFFFF4E0.toInt(), rn.next())
                pick < 0.07f -> 0xFFFF6FAE.toInt()           // glowing nebulae in the arms
                pick < 0.6f -> Col.mix(0xFF9EC2FF.toInt(), 0xFFFFFFFF.toInt(), rn.next() * 0.6f)
                else -> Col.mix(0xFFC9B8FF.toInt(), 0xFFFFFFFF.toInt(), rn.next() * 0.5f)
            }
            s[k] = 0.5f + rn.next().pow(3f) * 1.8f; tw[k] = rn.next() * 6.28f
        }
        for (k in 0 until bg) { bx[k] = rn.next(); by[k] = rn.next(); bs[k] = rn.next() }
    }
    override fun draw(p: Pen, i: Input) {
        p.rect(0f, 0f, w, h, f.linear(0f, 0f, 0f, h, 0xFF03030A.toInt(), 0xFF07051A.toInt()))
        val u = min(w, h) * 0.98f
        // Background stars and two soft nebula clouds (slight parallax).
        for (k in 0 until bg) {
            val x = (bx[k] + i.tx * 0.015f) * w; val y = (by[k] + i.ty * 0.015f) * h
            val al = 0.25f + 0.5f * (0.5f + 0.5f * sin(i.t * (0.5f + bs[k]) + k))
            val rr = w * (0.0012f + 0.0018f * bs[k])
            p.oval(x, y, rr, rr, f.solid(Col.alpha(0xFFFFFFFF.toInt(), al * 0.6f), add = true))
        }
        p.oval(w * 0.2f, h * 0.22f, w * 0.7f, w * 0.5f, f.radial(w * 0.2f, h * 0.22f, w * 0.7f, 0x223A1E8A, 0x00000000, add = true))
        p.oval(w * 0.85f, h * 0.8f, w * 0.7f, w * 0.5f, f.radial(w * 0.85f, h * 0.8f, w * 0.7f, 0x1C0E6E8A, 0x00000000, add = true))
        val cx = w / 2 + i.tx * w * 0.04f; val cy = h * 0.46f + i.ty * h * 0.03f
        val inc = 0.72f + i.ty * 0.25f; val yaw = -0.35f + i.tx * 0.35f
        val ci = cos(inc); val si = sin(inc); val cyw = cos(yaw); val syw = sin(yaw)
        // Halo and core.
        p.oval(cx, cy, u * 1.1f, u * 1.1f * (0.35f + 0.65f * abs(ci)), f.radial(cx, cy, u * 1.1f, 0x2A6A7BFF, 0x00000000, add = true))
        // The disk's own glow, tilted with the galaxy.
        p.oval(cx, cy, u * 0.8f, u * 0.8f * max(0.12f, abs(ci)), f.radialN(cx, cy, u * 0.8f, intArrayOf(0x40A9B8FF, 0x206A7BFF, 0x0C5A4BCF, 0x00000000), floatArrayOf(0f, 0.3f, 0.65f, 1f), add = true))
        for (k in 0 until n) {
            val ang = a[k] + i.t * 0.05f / (r[k] + 0.25f)
            var x = cos(ang) * r[k]; var y = sin(ang) * r[k]
            val xx = x * cyw - y * syw; val yy = x * syw + y * cyw
            x = xx; y = yy * ci - z[k] * si
            val depth = yy * si + z[k] * ci
            val persp = 1f / (1.6f - depth * 0.35f) * 1.6f
            val X = cx + x * u * persp; val Y = cy + y * u * persp
            if (X < -10 || X > w + 10 || Y < -10 || Y > h + 10) continue
            val twk = 0.75f + 0.25f * sin(i.t * 1.7f + tw[k])
            val rr = w * 0.0015f * s[k] * persp
            p.oval(X, Y, rr, rr, f.solid(Col.alpha(c[k], (0.5f + 0.4f * (1 - r[k])) * twk), add = true))
            if (k % 5 == 0) p.oval(X, Y, rr * 9, rr * 9, f.radial(X, Y, rr * 9, Col.alpha(c[k], 0.05f), 0x00000000, add = true))   // arm haze
            if (s[k] > 1.6f) p.oval(X, Y, rr * 4, rr * 4, f.radial(X, Y, rr * 4, Col.alpha(c[k], 0.22f * twk), 0x00000000, add = true))
        }
        p.oval(cx, cy, u * 0.34f, u * 0.34f * (0.45f + 0.55f * abs(ci)), f.radialN(cx, cy, u * 0.34f, intArrayOf(0xEEFFF1D6.toInt(), 0x88FFC98A.toInt(), 0x22FF9A5A, 0x00000000), floatArrayOf(0f, 0.12f, 0.45f, 1f), add = true))
    }
}

/** Aurora: curtains of light waving above layered mountains, under stars. */
class Aurora : Scene() {
    private val st = 260
    private val sx = FloatArray(st); private val sy = FloatArray(st); private val ss = FloatArray(st)
    private val ridge = Array(3) { FloatArray(41) }
    private val cols = IntArray(4); private val pos = floatArrayOf(0f, 0.55f, 0.82f, 1f)
    init {
        val r = Rnd(11)
        for (k in 0 until st) { sx[k] = r.next(); sy[k] = r.next().pow(1.4f) * 0.7f; ss[k] = r.next() }
        for (l in 0 until 3) { var v = 0f; for (q in 0..40) { v += (r.next() - 0.5f) * 0.09f; v *= 0.86f; ridge[l][q] = v + 0.06f * sin(q * 0.35f + l * 2f) } }
    }
    override fun draw(p: Pen, i: Input) {
        p.rect(0f, 0f, w, h, f.linearN(0f, 0f, 0f, h, intArrayOf(0xFF01030A.toInt(), 0xFF041026.toInt(), 0xFF0A1C33.toInt()), floatArrayOf(0f, 0.6f, 1f)))
        for (k in 0 until st) {
            val x = (sx[k] - i.tx * 0.01f) * w; val y = (sy[k] - i.ty * 0.01f) * h
            val al = 0.3f + 0.6f * (0.5f + 0.5f * sin(i.t * (0.4f + ss[k] * 1.3f) + k * 1.7f))
            val rr = w * (0.001f + 0.0016f * ss[k])
            p.oval(x, y, rr, rr, f.solid(Col.alpha(0xFFE8F0FF.toInt(), al * 0.8f), add = true))
        }
        // Three curtains: green, teal, violet. Each is made of thin vertical rays.
        val layers = arrayOf(intArrayOf(0xFF39FFB0.toInt(), 0xFF7DFFCF.toInt()), intArrayOf(0xFF22D3EE.toInt(), 0xFF9AF0FF.toInt()), intArrayOf(0xFFB06CFF.toInt(), 0xFFFF8FD8.toInt()))
        val segs = 46
        for (l in layers.indices) {
            val sp = 0.06f + l * 0.025f; val par = 1f - l * 0.25f
            var prevX = 0f; var prevTop = 0f; var prevBot = 0f
            for (q in 0..segs) {
                val u = q / segs.toFloat()
                val x = u * w + i.tx * w * 0.05f * par
                val wave = sin(u * 5.2f + i.t * sp * 4 + l * 1.9f) * 0.05f + sin(u * 11.3f - i.t * sp * 7 + l) * 0.02f + sin(u * 2.1f + i.t * 0.05f) * 0.04f
                val top = h * (0.1f + l * 0.07f + wave) + i.ty * h * 0.02f
                val len = h * (0.24f + 0.08f * sin(u * 7f + i.t * 0.3f + l * 3f))
                val bot = top + len
                if (q > 0) {
                    val bright = 0.5f + 0.5f * sin(u * 23f + i.t * (0.6f + l * 0.2f) + l * 5f).pow(2f)
                    val a = (0.11f + 0.2f * bright) * (if (l == 2) 0.75f else 1f) * (0.45f + 0.55f * sin(PI.toFloat() * u))
                    cols[0] = 0x00000000; cols[1] = Col.alpha(layers[l][1], a * 0.35f); cols[2] = Col.alpha(layers[l][0], a); cols[3] = Col.alpha(layers[l][0], 0f)
                    px[0] = prevX; py[0] = prevTop; px[1] = x; py[1] = top; px[2] = x; py[2] = bot; px[3] = prevX; py[3] = prevBot
                    p.poly(px, py, 4, f.linearN(0f, min(top, prevTop), 0f, max(bot, prevBot), cols, pos, add = true))
                }
                prevX = x; prevTop = top; prevBot = bot
            }
        }
        // Glow on the horizon.
        p.oval(w / 2, h * 0.72f, w * 0.9f, h * 0.16f, f.radial(w / 2, h * 0.72f, w * 0.9f, 0x262BFFB0, 0x00000000, add = true))
        // Mountains, far to near.
        val shades = intArrayOf(0xFF0B1A2C.toInt(), 0xFF07121F.toInt(), 0xFF03080F.toInt())
        for (l in 0 until 3) {
            val base = h * (0.7f + l * 0.07f); val amp = h * (0.16f - l * 0.03f); val par = 0.02f + l * 0.025f
            var n = 0
            for (q in 0..40) { px[n] = q / 40f * w * 1.1f - w * 0.05f + i.tx * w * par; py[n] = base - (0.5f + ridge[l][q] * 4f).coerceIn(0f, 1f) * amp; n++ }
            px[n] = w * 1.1f; py[n] = h; n++; px[n] = -w * 0.1f; py[n] = h; n++
            p.poly(px, py, n, f.linear(0f, base - amp, 0f, h, shades[l], 0xFF010204.toInt()))
        }
    }
}

/** Pulse: a glowing orb with sound rays all round it and ripples on every beat. Calm breathing when silent. */
class Pulse : Scene() {
    private val rip = FloatArray(6) { -1f }; private var lastPulse = 0f; private var ri = 0
    private val cols = IntArray(4); private val pos = floatArrayOf(0f, 0.35f, 0.7f, 1f)
    override fun draw(p: Pen, i: Input) {
        val acc = i.accent; val acc2 = Col.hue(hueOf(acc) + 0.12f, 0.75f)
        p.rect(0f, 0f, w, h, f.radial(w / 2, h * 0.45f, h * 0.9f, Col.shade(acc, 0.14f), 0xFF030306.toInt()))
        val cx = w / 2 + i.tx * w * 0.03f; val cy = h * 0.45f + i.ty * h * 0.02f
        val breathe = 0.5f + 0.5f * sin(i.t * 1.1f)
        var energy = 0f; for (b in 0 until 12) energy += i.bands[b]; energy /= 12f
        val R = min(w, h) * (0.17f + 0.02f * breathe + 0.05f * energy + 0.03f * i.pulse)
        if (i.pulse > 0.9f && lastPulse < 0.9f) { rip[ri] = i.t; ri = (ri + 1) % rip.size }
        lastPulse = i.pulse
        // Ripples.
        for (k in rip.indices) if (rip[k] >= 0) {
            val age = i.t - rip[k]; if (age > 2.2f) { rip[k] = -1f; continue }
            val rr = R * (1.1f + age * 1.6f); val a = (1 - age / 2.2f).pow(2f) * 0.5f
            val n = 48
            for (q in 0 until n) { val an = q * 2 * PI.toFloat() / n; px[q] = cx + cos(an) * rr; py[q] = cy + sin(an) * rr }
            // Ring as a thin band: outer polygon then inner reversed is not possible in one poly; use a radial band instead.
            p.oval(cx, cy, rr * 1.06f, rr * 1.06f, f.radialN(cx, cy, rr * 1.06f, intArrayOf(0x00000000, 0x00000000, Col.alpha(acc2, a), 0x00000000), floatArrayOf(0f, 0.9f, 0.95f, 1f), add = true))
        }
        // Sound rays: 96 around the orb (48 bands mirrored), bass at the top.
        val n = 96
        for (q in 0 until n) {
            val b = if (q < 48) q else 95 - q
            val v = if (i.playing) i.bands[b] else 0.06f + 0.04f * sin(i.t * 2 + q * 0.4f)
            val an = -PI.toFloat() / 2 + q * 2 * PI.toFloat() / n
            val len = R * (0.12f + 1.1f * v)
            val ca = cos(an); val sa = sin(an); val wdt = R * 0.022f
            val x0 = cx + ca * R * 1.08f; val y0 = cy + sa * R * 1.08f; val x1 = cx + ca * (R * 1.08f + len); val y1 = cy + sa * (R * 1.08f + len)
            val c = Col.mix(acc, acc2, q / n.toFloat())
            quad(p, x0 - sa * wdt, y0 + ca * wdt, x1 - sa * wdt * 0.4f, y1 + ca * wdt * 0.4f, x1 + sa * wdt * 0.4f, y1 - ca * wdt * 0.4f, x0 + sa * wdt, y0 - ca * wdt,
                f.linear(x0, y0, x1, y1, Col.alpha(Col.mix(c, 0xFFFFFFFF.toInt(), 0.3f), 0.85f), Col.alpha(c, 0.1f), add = true))
        }
        // Orb: glow, body, highlight.
        p.oval(cx, cy, R * 2.6f, R * 2.6f, f.radial(cx, cy, R * 2.6f, Col.alpha(acc, 0.28f + 0.25f * i.pulse), 0x00000000, add = true))
        cols[0] = Col.mix(0xFFFFFFFF.toInt(), acc, 0.25f); cols[1] = acc; cols[2] = Col.shade(acc2, 0.55f); cols[3] = Col.shade(acc, 0.2f)
        p.oval(cx, cy, R, R, f.radialN(cx - R * 0.3f, cy - R * 0.35f, R * 1.5f, cols, pos))
        p.oval(cx - R * 0.32f, cy - R * 0.38f, R * 0.32f, R * 0.2f, f.radial(cx - R * 0.32f, cy - R * 0.38f, R * 0.32f, 0x88FFFFFF.toInt(), 0x00FFFFFF))
    }
    private fun hueOf(c: Int): Float {
        val r = ((c shr 16) and 255) / 255f; val g = ((c shr 8) and 255) / 255f; val b = (c and 255) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        if (d < 1e-4f) return 0f
        val hh = when (mx) { r -> ((g - b) / d) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 }
        return (hh / 6f + 1f) % 1f
    }
}
