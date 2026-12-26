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
    // AI scene: voice level (0..1), whether someone's speaking, recent levels, and whether the microphone is live.
    var voice = 0f; var speaking = false; val voiceHist = FloatArray(48); var micLive = false
    // Finger on the home screen (0..1 of the screen), for scenes you can touch (wiping the misted glass); -1 = none.
    var touchX = -1f; var touchY = -1f; var touchAt = -10f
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
        // Numbers are saved in settings: 4 and 5 are Flip cards and Video, so newer scenes start at 6.
        const val PRISM = 0; const val GALAXY = 1; const val AURORA = 2; const val PULSE = 3
        const val MESH = 6; const val RAIN = 7; const val BLACKHOLE = 8; const val DAYLIGHT = 9; const val FIREFLIES = 10; const val AI = 11
        /** Scene numbers in the order the picker lists them. */
        val ORDER = listOf(PRISM, GALAXY, AURORA, PULSE, AI, MESH, RAIN, BLACKHOLE, DAYLIGHT, FIREFLIES)
        fun name(i: Int) = when (i) { PRISM -> "Prism"; GALAXY -> "Galaxy"; AURORA -> "Aurora"; PULSE -> "Pulse"; MESH -> "Mesh"; RAIN -> "Rain"; BLACKHOLE -> "Black hole"; DAYLIGHT -> "Daylight"; FIREFLIES -> "Fireflies"; AI -> "AI"; else -> "Prism" }
        fun blurb(i: Int) = when (i) {
            PRISM -> "Glass ribbons that catch the light as you tilt the phone"
            GALAXY -> "A slowly turning spiral galaxy; tilt to look around it"
            AURORA -> "Northern lights over dark mountains, drifting all night"
            PULSE -> "Moves with your music: a breathing orb, sound rays and ripples on every beat"
            AI -> "Looks like an assistant listening: reacts to voices around the phone and puts on a face scan. Uses the microphone; nothing is recorded or kept"
            MESH -> "Soft colour fields melting into each other, slowly changing palette"
            RAIN -> "A rainy café street through a misted window: neon and lamp light on the wet street, puddle ripples, splash crowns, the awning dripping. Touch to wipe the glass; drops run the way you tilt"
            BLACKHOLE -> "A glowing disk whirling round a black hole, its far side bent over the top"
            DAYLIGHT -> "The sky follows your real time: dawn, bright day, golden dusk, starry night"
            FIREFLIES -> "A forest at dusk with fireflies drifting and blinking under the moon"
            else -> ""
        }
        fun isScene(i: Int) = i in ORDER
        fun make(i: Int): Scene = when (i) {
            GALAXY -> Galaxy(); AURORA -> Aurora(); PULSE -> Pulse(); MESH -> Mesh(); RAIN -> Rain(); BLACKHOLE -> BlackHole(); DAYLIGHT -> Daylight(); FIREFLIES -> Fireflies(); AI -> Ai()
            else -> Prism()
        }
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

/**
 * AI: looks like an assistant that's listening. An orb in turning segmented rings and a voice line that move with
 * the voices around the phone (very sensitive, tuned to speech). When someone talks it switches to "voice detected",
 * and if they keep talking a face-scan frame with a recording timer appears. It's all on screen: the sound is only
 * measured, never recorded or kept, and no camera is used.
 */
class Ai : Scene() {
    private val cyan = 0xFF35E0FF.toInt(); private val violet = 0xFF8A5CFF.toInt(); private val red = 0xFFFF3B4E.toInt()
    private var spin = FloatArray(3); private var lastT = 0f
    private var talkStart = -1f; private var lastTalk = -100f; private var recStart = -1f
    private val lines = listOf("Voiceprint: unknown", "Analysing speech…", "Matching owner: no", "Saving to secure log")
    override fun draw(p: Pen, i: Input) {
        val dt = (i.t - lastT).coerceIn(0f, 0.1f); lastT = i.t
        // When the microphone isn't live, a gentle made-up level keeps it looking alive.
        val v = if (i.micLive) i.voice else 0.05f + 0.04f * sin(i.t * 1.7f) * sin(i.t * 0.6f)
        val talking = i.micLive && i.speaking
        if (talking) { if (talkStart < 0) talkStart = i.t; lastTalk = i.t } else if (i.t - lastTalk > 1.2f) talkStart = -1f
        val alert = (1f - ((i.t - lastTalk) / 4f)).coerceIn(0f, 1f)   // stays on for a few seconds after speech
        val scanning = talkStart >= 0 && i.t - talkStart > 1.5f || (alert > 0f && recStart >= 0)
        if (scanning && recStart < 0) recStart = i.t
        if (alert <= 0f) recStart = -1f
        val u = min(w, h); val cx = w / 2 + i.tx * w * 0.02f; val cy = h * 0.42f + i.ty * h * 0.015f
        p.rect(0f, 0f, w, h, f.radial(cx, cy, h * 0.85f, Col.mix(0xFF07131C.toInt(), 0xFF1A0710.toInt(), alert * 0.6f), 0xFF020306.toInt()))
        // Rings of segments, turning faster as voices get louder.
        val R = u * (0.13f + 0.05f * v)
        for (k in 0 until 3) {
            spin[k] += dt * (0.25f + 2.2f * v) * (if (k % 2 == 0) 1f else -1.3f)
            val rIn = R * (1.55f + 0.42f * k); val rOut = rIn + u * (0.006f + 0.004f * k) + u * 0.01f * v
            val segs = 28 + k * 10; val fillPart = 0.55f + 0.25f * ((k + 1) % 2)
            val c = Col.mix(Col.mix(cyan, violet, k / 2f), red, alert * 0.5f)
            for (q in 0 until segs) {
                if ((q * 7 + k * 3) % 11 == 0) continue   // a few gaps make it look like a readout
                val a0 = spin[k] + q * 2 * PI.toFloat() / segs; val a1 = a0 + fillPart * 2 * PI.toFloat() / segs
                quad(p, cx + cos(a0) * rIn, cy + sin(a0) * rIn, cx + cos(a0) * rOut, cy + sin(a0) * rOut, cx + cos(a1) * rOut, cy + sin(a1) * rOut, cx + cos(a1) * rIn, cy + sin(a1) * rIn,
                    f.solid(Col.alpha(c, 0.35f + 0.5f * v + 0.15f * (k == 0).toF()), add = true))
            }
        }
        // Orb.
        p.oval(cx, cy, R * 3f, R * 3f, f.radial(cx, cy, R * 3f, Col.alpha(Col.mix(cyan, red, alert * 0.6f), 0.22f + 0.4f * v), 0x00000000, add = true))
        p.oval(cx, cy, R, R, f.radialN(cx - R * 0.25f, cy - R * 0.3f, R * 1.4f, intArrayOf(0xFFFFFFFF.toInt(), Col.mix(cyan, red, alert * 0.4f), Col.shade(violet, 0.6f), 0xFF05070C.toInt()), floatArrayOf(0f, 0.25f, 0.7f, 1f)))
        p.oval(cx, cy, R * (0.35f + 0.35f * v), R * (0.35f + 0.35f * v), f.radial(cx, cy, R * (0.35f + 0.35f * v), 0xCCFFFFFF.toInt(), 0x00FFFFFF, add = true))
        // Voice line: three waves across the screen, swelling with the voice.
        val ly = h * 0.68f
        for (k in 0 until 3) {
            val amp = u * (0.012f + 0.11f * v) * (1f - k * 0.25f); val fr = 2.2f + k * 1.3f; val sp = 3f + k * 1.7f
            val n = 60
            var x0 = 0f; var y0 = ly
            for (q in 0..n) {
                val xx = q / n.toFloat(); val env = sin(xx * PI.toFloat())
                val x1 = xx * w; val y1 = ly + sin(xx * fr * 2 * PI.toFloat() + i.t * sp + k) * amp * env
                if (q > 0) quad(p, x0, y0 - 1.2f, x1, y1 - 1.2f, x1, y1 + 1.2f, x0, y0 + 1.2f, f.solid(Col.alpha(if (k == 1) violet else Col.mix(cyan, red, alert * 0.5f), 0.75f - k * 0.18f), add = true))
                x0 = x1; y0 = y1
            }
        }
        // Recent voice levels as a small bar meter.
        val bw = u * 0.006f; val gap = u * 0.004f; val total = i.voiceHist.size * (bw + gap); var bx = (w - total) / 2
        for (q in i.voiceHist.indices) {
            val lv = if (i.micLive) i.voiceHist[q] else 0.05f + 0.04f * sin(i.t * 2 + q * 0.5f)
            val bh = u * (0.006f + 0.07f * lv)
            p.rect(bx, h * 0.78f - bh, bx + bw, h * 0.78f, f.solid(Col.alpha(Col.mix(cyan, red, alert * 0.5f), 0.4f + 0.6f * lv), add = true)); bx += bw + gap
        }
        // Status.
        val blink = if ((i.t * 1.6f).toInt() % 2 == 0) 1f else 0.35f
        val status = if (alert > 0f) "VOICE DETECTED · ANALYSING" else "AI ACTIVE · LISTENING"
        val sc = if (alert > 0f) red else cyan
        val tw = status.length * u * 0.036f * 0.56f   // rough width of the line, to sit the dot just before it
        p.oval(w / 2 - tw / 2 - u * 0.03f, h * 0.84f - u * 0.012f, u * 0.011f, u * 0.011f, f.solid(Col.alpha(sc, blink)))
        p.text(status, w / 2 + u * 0.01f, h * 0.84f, u * 0.036f, 1, 0, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.9f)))
        if (alert > 0f) p.text(lines[((i.t / 1.4f).toInt()) % lines.size], w / 2, h * 0.875f, u * 0.03f, 0, 0, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.6f * alert)))
        // Face scan with a recording timer while someone keeps talking.
        if (recStart >= 0) {
            val a = alert; val bx0 = w * 0.2f; val bx1 = w * 0.8f; val by0 = cy - u * 0.42f; val by1 = cy + u * 0.42f; val L = u * 0.09f; val th = u * 0.008f
            val fc = f.solid(Col.alpha(red, 0.9f * a))
            for ((x, y, sx, sy) in listOf(Q(bx0, by0, 1f, 1f), Q(bx1, by0, -1f, 1f), Q(bx0, by1, 1f, -1f), Q(bx1, by1, -1f, -1f))) {
                p.rect(min(x, x + sx * L), min(y, y + sy * th), max(x, x + sx * L), max(y, y + sy * th), fc)
                p.rect(min(x, x + sx * th), min(y, y + sy * L), max(x, x + sx * th), max(y, y + sy * L), fc)
            }
            val sy = by0 + (by1 - by0) * ((i.t * 0.6f) % 1f)
            p.rect(bx0, sy - u * 0.002f, bx1, sy + u * 0.002f, f.linear(bx0, sy, bx1, sy, Col.alpha(red, 0f), Col.alpha(red, 0.7f * a)))
            val secs = (i.t - recStart).toInt()
            p.oval(bx0 + u * 0.03f, by0 - u * 0.05f, u * 0.012f, u * 0.012f, f.solid(Col.alpha(red, blink * a)))
            p.text("REC  %02d:%02d".format(secs / 60, secs % 60), bx0 + u * 0.06f, by0 - u * 0.038f, u * 0.034f, 2, -1, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.9f * a)))
            p.text("CAPTURING FACE", bx1, by0 - u * 0.038f, u * 0.03f, 1, 1, f.solid(Col.alpha(red, 0.9f * a)))
        }
    }
    private data class Q(val x: Float, val y: Float, val sx: Float, val sy: Float)
    private fun Boolean.toF() = if (this) 1f else 0f
}

/** Mesh: soft colour fields drifting into each other, a minimal gradient that slowly changes palette. */
class Mesh : Scene() {
    private val n = 6
    private val fx = FloatArray(n); private val fy = FloatArray(n); private val ph = FloatArray(n); private val hu = FloatArray(n); private val rs = FloatArray(n)
    init { val r = Rnd(23); for (k in 0 until n) { fx[k] = 0.05f + r.next() * 0.1f; fy[k] = 0.04f + r.next() * 0.09f; ph[k] = r.next() * 6.28f; hu[k] = r.next() * 0.28f; rs[k] = 0.55f + r.next() * 0.35f } }
    override fun draw(p: Pen, i: Input) {
        val base = 0.62f + i.t * 0.0012f          // the whole palette turns very slowly (a full turn in about 14 minutes)
        p.rect(0f, 0f, w, h, f.linear(0f, 0f, w, h, Col.hue(base + 0.05f, 0.55f, 0.16f), Col.hue(base + 0.18f, 0.6f, 0.1f)))
        val u = max(w, h)
        for (k in 0 until n) {
            val x = w * (0.5f + 0.42f * sin(i.t * fx[k] + ph[k]) - i.tx * 0.08f * (k % 3 - 1))
            val y = h * (0.5f + 0.42f * cos(i.t * fy[k] + ph[k] * 1.3f) - i.ty * 0.06f * (k % 2))
            val c = Col.hue(base + hu[k], 0.62f, 0.95f)
            p.oval(x, y, u * rs[k], u * rs[k], f.radialN(x, y, u * rs[k], intArrayOf(Col.alpha(c, 0.55f), Col.alpha(c, 0.22f), Col.alpha(c, 0f)), floatArrayOf(0f, 0.45f, 1f)))
        }
        // A faint sheen that follows the tilt, like light on satin.
        val sx = w * (0.5f - i.tx * 0.4f); val sy = h * (0.3f - i.ty * 0.3f)
        p.oval(sx, sy, w * 0.8f, w * 0.8f, f.radial(sx, sy, w * 0.8f, 0x14FFFFFF, 0x00FFFFFF, add = true))
    }
}

/** Rain: drops on a window over soft, out-of-focus city lights. Running drops slide the way gravity pulls as you tilt. */
class Rain : Scene() {
    /*
     * A rainy café street seen through a misted window, built from twelve rules of real rain:
     *  1 overcast light (soft, shadowless sky)      7 stretched reflections (lights smeared down the wet street)
     *  2 wet darkening (the street goes dark, sheen)  8 condensation (mist on the glass; wipe it with a finger)
     *  3 puddles (flat, darker, mirror-like)          9 droplet trails (running drops clear a path through the mist)
     *  4 ripples (rings that spread and fade)        10 drip timing (the awning drips about every 0.8 s)
     *  5 splash crowns (tiny crowns where drops hit) 11 wet cloth (the awning sags, darker, drops gather)
     *  6 backlit rain (streaks show where lit)       12 warm light inside (the café glows ~2400 K)
     * Tilt steers the running drops on the glass.
     */
    private val rnd = Rnd(31)
    private var last = -1f
    // Glass: still drops, running drops with trails
    private val st = 110; private val sx = FloatArray(st); private val sy = FloatArray(st); private val ssz = FloatArray(st)
    private val run = 8; private val rx = FloatArray(run); private val ry = FloatArray(run); private val rsz = FloatArray(run); private val rv = FloatArray(run)
    // Condensation: a coarse grid of mist (1 = fully misted), cleared by drops and fingers, slowly returning
    private val gw = 44; private val gh = 92; private val fog = FloatArray(gw * gh) { val k = it % gw; val j = it / gw; 0.86f + 0.14f * sin(k * 0.37f + j * 0.11f) * cos(j * 0.23f - k * 0.05f) }
    // Falling rain
    private val rn = 140; private val fx = FloatArray(rn); private val fy = FloatArray(rn); private val fs = FloatArray(rn)
    // Ground hits: ripples in puddles and splash crowns on the street
    private val hn = 24; private val hx = FloatArray(hn); private val hy = FloatArray(hn); private val ht = FloatArray(hn) { -9f }; private val hp = BooleanArray(hn); private var hk = 0
    // Awning drips
    private val dn = 7; private val dph = FloatArray(dn)
    private val puddles = arrayOf(floatArrayOf(0.22f, 0.86f, 0.17f, 0.025f), floatArrayOf(0.62f, 0.92f, 0.22f, 0.03f), floatArrayOf(0.84f, 0.82f, 0.1f, 0.018f))
    init {
        for (k in 0 until st) { sx[k] = rnd.next(); sy[k] = rnd.next(); ssz[k] = 0.004f + rnd.next().pow(2.2f) * 0.016f }
        for (k in 0 until run) resetRun(k, true)
        for (k in 0 until rn) { fx[k] = rnd.next(); fy[k] = rnd.next(); fs[k] = 0.7f + rnd.next() * 0.6f }
        for (k in 0 until dn) dph[k] = rnd.next()
    }
    private fun resetRun(k: Int, anywhere: Boolean) { rx[k] = rnd.next(); ry[k] = if (anywhere) rnd.next() * 0.8f else -0.03f; rsz[k] = 0.011f + rnd.next() * 0.012f; rv[k] = 0.03f + rnd.next() * 0.06f }
    private fun clearFog(x: Float, y: Float, r: Float) {
        val cx = (x * gw).toInt(); val cy = (y * gh).toInt(); val rr = (r * gw).toInt().coerceAtLeast(1)
        // Soft-edged: clear in the middle, thinning out towards the rim.
        for (j in cy - rr..cy + rr) for (i in cx - rr..cx + rr) if (i in 0 until gw && j in 0 until gh) {
            val d = sqrt(((i - cx) * (i - cx) + (j - cy) * (j - cy)).toFloat()) / (rr + 0.5f)
            if (d <= 1f) fog[j * gw + i] = minOf(fog[j * gw + i], (d - 0.55f).coerceAtLeast(0f) / 0.45f) }
    }
    private fun hit(x: Float, y: Float, puddle: Boolean, t: Float) { hx[hk] = x; hy[hk] = y; ht[hk] = t; hp[hk] = puddle; hk = (hk + 1) % hn }

    override fun draw(p: Pen, i: Input) {
        val t = i.t; val dt = if (last < 0) 0.033f else (t - last).coerceIn(0f, 0.1f); last = t
        val horizon = h * 0.66f
        // 1 Overcast light: a soft, even night sky; no sun, no hard shadows.
        p.rect(0f, 0f, w, horizon, f.linearN(0f, 0f, 0f, horizon, intArrayOf(0xFF161B2A.toInt(), 0xFF262C3E.toInt(), 0xFF35344A.toInt()), floatArrayOf(0f, 0.6f, 1f)))
        // Buildings, softly lit windows
        for (k in 0 until 6) { val bl = w * (k / 6f) - w * 0.02f; val bt = h * (0.12f + 0.1f * ((k * 37) % 5) / 5f)
            p.rect(bl, bt, bl + w / 6f + w * 0.03f, horizon, f.solid(Col.mix(0xFF1C2130.toInt(), 0xFF262B3B.toInt(), (k % 3) / 3f)))
            for (q in 0 until 10) { val wx = bl + w * 0.025f + (q % 3) * w * 0.045f; val wy = bt + h * 0.03f + (q / 3) * h * 0.05f
                if (wy < horizon - h * 0.22f && ((k * 13 + q * 7) % 5) < 2) p.rect(wx, wy, wx + w * 0.025f, wy + h * 0.02f, f.solid(0x66FFC27A)) } }
        // 12 Warm light inside: the café window glows ~2400 K and spills onto the street.
        val cl = w * 0.14f; val cr = w * 0.72f; val ct = horizon - h * 0.2f
        p.rect(cl - w * 0.03f, ct - h * 0.05f, cr + w * 0.03f, horizon, f.solid(0xFF2A1E1C.toInt()))
        p.rect(cl, ct, cr, horizon - h * 0.005f, f.linear(0f, ct, 0f, horizon, 0xFFFFB25A.toInt(), 0xFFE07B35.toInt()))
        for (q in 0 until 3) p.rect(cl + w * 0.02f, ct + h * (0.04f + q * 0.045f), cr - w * 0.02f, ct + h * (0.045f + q * 0.045f), f.solid(0x553A1E10))
        for (q in 0 until 2) { val px = cl + (cr - cl) * (0.3f + q * 0.35f) + sin(t * 0.3f + q) * w * 0.01f
            p.oval(px, horizon - h * 0.06f, w * 0.035f, h * 0.05f, f.solid(0x993A2216.toInt())); p.oval(px, horizon - h * 0.12f, w * 0.022f, w * 0.022f, f.solid(0x993A2216.toInt())) }
        p.oval((cl + cr) / 2, horizon, (cr - cl) * 0.9f, h * 0.12f, f.radial((cl + cr) / 2, horizon, (cr - cl) * 0.9f, 0x55FFA040, 0x00FFA040, add = true))
        // Neon sign (an original moon-and-cup sign) with its glow
        val nx = (cl + cr) / 2; val ny = ct - h * 0.085f; val nr = w * 0.05f
        val flick = if (sin(t * 7.3f) > 0.97f) 0.5f else 1f
        p.oval(nx, ny, nr * 3.2f, nr * 2.2f, f.radial(nx, ny, nr * 3.2f, Col.alpha(0xFFFF3B4A.toInt(), 0.35f * flick), 0x00FF3B4A, add = true))
        // Neon cup: an outlined cup with a ring handle and three wavy wisps of steam (an original sign)
        val neon = Col.alpha(0xFFFF4D5A.toInt(), flick)
        p.rect(nx - nr * 0.8f, ny - nr * 0.2f, nx + nr * 0.5f, ny + nr * 0.8f, f.solid(neon))
        p.rect(nx - nr * 0.66f, ny - nr * 0.2f, nx + nr * 0.36f, ny + nr * 0.66f, f.solid(0xFF2A1E1C.toInt()))
        ring(p, nx + nr * 0.62f, ny + nr * 0.25f, nr * 0.28f, nr * 0.12f, neon)
        p.rect(nx - nr * 1.0f, ny + nr * 0.9f, nx + nr * 0.7f, ny + nr * 1.02f, f.solid(neon))
        for (q in 0..2) { val sx0 = nx - nr * 0.45f + q * nr * 0.35f
            for (z in 0 until 6) { val y0 = ny - nr * 0.35f - z * nr * 0.14f; val xx = sx0 + sin(z * 1.2f + t * 2f + q) * nr * 0.08f
                p.oval(xx, y0, nr * 0.05f, nr * 0.08f, f.solid(Col.alpha(neon, (1f - z / 6f) * flick))) } }
        // 11 Wet cloth: the awning, heavy and dark, sagging between its scallops.
        val al = cl - w * 0.06f; val ar = cr + w * 0.06f; val at = ct - h * 0.035f; val ab = ct + h * 0.012f
        quad(p, al + w * 0.03f, at, ar - w * 0.03f, at, ar, ab, al, ab, f.linear(0f, at, 0f, ab, 0xFF8E1F27.toInt(), 0xFF6A141B.toInt()))
        for (k in 0 until 7) { val sx0 = al + (ar - al) * k / 7f; val sw = (ar - al) / 7f
            p.oval(sx0 + sw / 2, ab, sw / 2, h * 0.012f, f.solid(if (k % 2 == 0) 0xFF7A1820.toInt() else 0xFFE9E1D4.toInt().let { Col.shade(it, 0.62f) }))
            p.rect(sx0, at + (ab - at) * 0.1f, sx0 + sw, ab, f.solid(if (k % 2 == 0) 0x00000000 else 0x30E9E1D4)) }
        // Street lamp (right) with its light cone
        val lx = w * 0.88f; val ly = h * 0.42f
        p.rect(lx - w * 0.006f, ly, lx + w * 0.006f, horizon, f.solid(0xFF14161E.toInt()))
        p.oval(lx, ly, w * 0.02f, w * 0.02f, f.solid(0xFFFFE2A8.toInt()))
        p.oval(lx, ly, w * 0.22f, w * 0.22f, f.radial(lx, ly, w * 0.22f, 0x66FFD58A, 0x00FFD58A, add = true))
        quad(p, lx - w * 0.02f, ly, lx + w * 0.02f, ly, lx + w * 0.16f, horizon, lx - w * 0.16f, horizon, f.linear(0f, ly, 0f, horizon, 0x30FFD58A, 0x08FFD58A, add = true))

        // 2 Wet darkening: the street is dark, with a cool sheen.
        p.rect(0f, horizon, w, h, f.linearN(0f, horizon, 0f, h, intArrayOf(0xFF0E1018.toInt(), 0xFF14182A.toInt(), 0xFF0A0C14.toInt()), floatArrayOf(0f, 0.5f, 1f)))
        // 7 Stretched reflections: each light smeared downward on the wet street, shimmering.
        fun refl(x: Float, wid: Float, col: Int, a: Float) { for (q in 0 until 5) { val yy = horizon + h * (0.02f + q * 0.05f); val sw = wid * (1f - q * 0.12f) * (0.9f + 0.1f * sin(t * 2f + q + x))
            p.oval(x + sin(t * 1.3f + q) * w * 0.004f, yy, sw, h * 0.035f, f.radial(x, yy, sw, Col.alpha(col, a * (1f - q * 0.18f)), Col.alpha(col, 0f), add = true)) } }
        refl((cl + cr) / 2, (cr - cl) * 0.5f, 0xFFFFA24A.toInt(), 0.35f)
        refl(nx, nr * 1.6f, 0xFFFF3B4A.toInt(), 0.45f * flick)
        refl(lx, w * 0.05f, 0xFFFFD58A.toInt(), 0.4f)
        // 3 Puddles: flatter and darker, like mirrors; 4 ripples spread across them.
        for (pd in puddles) { val px = pd[0] * w; val py = pd[1] * h; val prx = pd[2] * w; val pry = pd[3] * h
            p.oval(px, py, prx, pry, f.solid(0xCC07080E.toInt()))
            p.oval(px, py, prx * 0.8f, pry * 0.6f, f.radial(px, py, prx, 0x22FFB25A, 0x00FFB25A, add = true)) }
        // Falling rain: 6 backlit, it shows brightly only in front of the lamp, the café and the neon.
        val wind = -i.tx * 0.08f
        for (k in 0 until rn) {
            fy[k] += dt * 1.6f * fs[k]; fx[k] += dt * wind
            val x = fx[k] * w; val y = fy[k] * h
            if (fy[k] > 1f || y > horizon + (fy[k] * 37 % 1f) * (h - horizon)) {
                // Hits the ground: a ripple if it lands in a puddle, a splash crown if on the street.
                val gy = y.coerceAtMost(h); val inP = puddles.any { pd -> val dx = (x - pd[0] * w) / (pd[2] * w); val dy = (gy - pd[1] * h) / (pd[3] * h); dx * dx + dy * dy < 1f }
                if (y > horizon && k % 3 == 0) hit(fx[k], gy / h, inP, t)
                fy[k] = -rnd.next() * 0.2f; fx[k] = rnd.next(); continue
            }
            val lit = maxOf(glow(x, y, lx, ly, w * 0.3f), glow(x, y, (cl + cr) / 2, horizon - h * 0.1f, w * 0.38f), glow(x, y, nx, ny, nr * 3.5f))
            val a = 0.06f + 0.5f * lit
            val len = h * 0.028f * fs[k]
            quad(p, x, y, x + w * 0.0018f, y, x + w * 0.0018f + wind * len, y + len, x + wind * len, y + len, f.solid(Col.alpha(if (lit > 0.3f) 0xFFFFE6C0.toInt() else 0xFFC8D4F0.toInt(), a)))
        }
        // 4 ripples and 5 splash crowns
        for (k in 0 until hn) { val age = t - ht[k]; if (age < 0f || age > 1.2f) continue
            val x = hx[k] * w; val y = hy[k] * h
            if (hp[k]) { val r = w * 0.004f + age * w * 0.05f; val a = (1f - age / 1.2f) * 0.5f
                ring(p, x, y, r, r * 0.08f, Col.alpha(0xFFB8C8E8.toInt(), a), squash = 0.3f) }
            else if (age < 0.35f) { val e = age / 0.35f
                for (q in 0 until 7) { val ang = PI.toFloat() * (0.12f + 0.76f * q / 6f); val d = w * 0.018f * e
                    p.oval(x + cos(ang) * d, y - sin(ang) * d * 1.2f + e * e * h * 0.012f, w * 0.0025f, w * 0.0025f, f.solid(Col.alpha(0xFFD8E2F5.toInt(), (1 - e) * 0.8f))) } } }
        // 10 Drip timing: drops gather on the awning's edge, grow, and fall about every 0.8 s.
        for (k in 0 until dn) {
            val period = 0.8f + k * 0.13f; val ph = fract(t / period + dph[k])
            val dx = al + (ar - al) * (k + 0.5f) / dn
            if (ph < 0.6f) { val r = w * 0.004f * (0.4f + ph / 0.6f); p.oval(dx, ab + h * 0.012f + r, r * 0.85f, r * 1.1f, f.solid(0xCCDCE6F5.toInt())) }
            else { val e = (ph - 0.6f) / 0.4f; val yy = ab + h * 0.012f + e * e * (horizon - ab)
                p.oval(dx, yy, w * 0.0035f, w * 0.006f, f.solid(0xCCDCE6F5.toInt()))
                if (e > 0.96f) hit(dx / w, horizon / h + 0.01f, false, t) }
        }

        // ---- The glass ----
        // 8 Condensation: mist over the glass; clears where drops run or where you touch, then slowly returns.
        if (i.touchX >= 0f && t - i.touchAt < 0.25f) clearFog(i.touchX, i.touchY, 0.09f)
        for (q in fog.indices) fog[q] = (fog[q] + dt * 0.012f).coerceAtMost(1f)
        // Drawn as runs of equal mist (5 levels) on whole pixels, so there are no seams and few shapes.
        for (j in 0 until gh) {
            val top = floor(j * h / gh); val bot = floor((j + 1) * h / gh)
            // a little thicker towards the bottom of the pane, where mist gathers
            val base = 0.17f + 0.08f * j / gh
            var k = 0
            while (k < gw) {
                val lv = (fog[j * gw + k] * 4f + 0.5f).toInt()
                var e = k + 1; while (e < gw && (fog[j * gw + e] * 4f + 0.5f).toInt() == lv) e++
                if (lv > 0) p.rect(floor(k * w / gw), top, floor(e * w / gw), bot, f.solid(Col.alpha(0xFFC4CCDA.toInt(), base * lv / 4f)))
                k = e
            }
        }
        // Still drops (bigger and brighter on clear glass)
        for (k in 0 until st) drop(p, sx[k] * w, sy[k] * h, ssz[k] * w)
        // 9 Droplet trails: running drops follow the tilt and eat a clear path through the mist.
        val gx = (-i.tx * 0.9f).coerceIn(-0.8f, 0.8f)
        for (k in 0 until run) {
            val surge = 0.5f + 0.9f * sin(t * 2.2f + k * 1.7f).coerceAtLeast(0f)
            rx[k] += gx * rv[k] * dt * 0.6f; ry[k] += rv[k] * dt * surge
            clearFog(rx[k], ry[k], 0.012f)
            drop(p, rx[k] * w, ry[k] * h, rsz[k] * w)
            if (ry[k] > 1.04f || rx[k] < -0.04f || rx[k] > 1.04f) resetRun(k, false)
        }
    }
    private fun glow(x: Float, y: Float, cx: Float, cy: Float, r: Float): Float { val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / r; return (1f - d).coerceIn(0f, 1f) }
    /** A thin ring made of short segments (optionally squashed flat for puddles). */
    private fun ring(p: Pen, cx: Float, cy: Float, r: Float, th: Float, col: Int, squash: Float = 1f) {
        val n = 20; val fl = f.solid(col)
        for (q in 0 until n) { val a0 = q * 2 * PI.toFloat() / n; val a1 = (q + 1) * 2 * PI.toFloat() / n
            quad(p, cx + cos(a0) * r, cy + sin(a0) * r * squash, cx + cos(a1) * r, cy + sin(a1) * r * squash, cx + cos(a1) * (r - th), cy + sin(a1) * (r - th) * squash, cx + cos(a0) * (r - th), cy + sin(a0) * (r - th) * squash, fl) }
    }
    private fun drop(p: Pen, x: Float, y: Float, r: Float) {
        p.oval(x, y + r * 0.08f, r, r * 1.12f, f.radialN(x, y - r * 0.4f, r * 1.4f, intArrayOf(0x66DCE6FF, 0x22233250, 0x77040610), floatArrayOf(0f, 0.55f, 1f)))
        p.oval(x - r * 0.3f, y - r * 0.35f, r * 0.28f, r * 0.2f, f.solid(0xAAFFFFFF.toInt(), add = true))
    }
}

/** Black hole: a glowing accretion disk whipping round a dark shadow, its far side bent up over the top by gravity. */
class BlackHole : Scene() {
    private val n = 1500
    private val r = FloatArray(n); private val a = FloatArray(n); private val s = FloatArray(n); private val c = IntArray(n)
    private val st = 240
    private val sx = FloatArray(st); private val sy = FloatArray(st); private val ss = FloatArray(st)
    init {
        val rn = Rnd(5)
        for (k in 0 until n) {
            r[k] = 1.25f + rn.next().pow(1.7f) * 1.9f; a[k] = rn.next() * 6.28f; s[k] = 0.5f + rn.next().pow(3f) * 1.6f
            c[k] = Col.mix(0xFFFFF3D6.toInt(), Col.mix(0xFFFFA13D.toInt(), 0xFFB83A1A.toInt(), ((r[k] - 1.25f) / 1.9f).coerceIn(0f, 1f)), ((r[k] - 1.2f) / 0.8f).coerceIn(0f, 1f))
        }
        for (k in 0 until st) { sx[k] = rn.next(); sy[k] = rn.next(); ss[k] = rn.next() }
    }
    override fun draw(p: Pen, i: Input) {
        p.rect(0f, 0f, w, h, f.radial(w / 2, h * 0.45f, h * 0.8f, 0xFF0B0710.toInt(), 0xFF020104.toInt()))
        val cx = w / 2 + i.tx * w * 0.03f; val cy = h * 0.44f + i.ty * h * 0.02f
        val R = min(w, h) * 0.19f
        // Stars, pushed outward near the hole (a hint of lensing).
        for (k in 0 until st) {
            var x = sx[k] * w; var y = sy[k] * h
            val dx = x - cx; val dy = y - cy; val d = sqrt(dx * dx + dy * dy) + 1f
            val push = R * R * 2.2f / d; x += dx / d * push; y += dy / d * push
            val al = 0.3f + 0.5f * (0.5f + 0.5f * sin(i.t * (0.3f + ss[k]) + k))
            p.oval(x, y, w * 0.0016f, w * 0.0016f, f.solid(Col.alpha(0xFFFFFFFF.toInt(), al * 0.7f), add = true))
        }
        p.oval(cx, cy, R * 5f, R * 5f, f.radial(cx, cy, R * 5f, 0x30FF8A3D, 0x00000000, add = true))
        val inc = 0.2f + i.ty * 0.08f                 // how edge-on the disk is
        // Disk glow, behind everything else.
        p.oval(cx, cy, R * 3.4f, R * 3.4f * inc * 1.8f, f.radial(cx, cy, R * 3.4f, 0x50FFB060, 0x00000000, add = true))
        // Far side of the disk, bent up and over the shadow (drawn first, behind).
        for (k in 0 until n) {
            val ang = a[k] + i.t * 0.55f / r[k].pow(1.5f)
            if (sin(ang) > 0 || r[k] > 2.4f) continue
            val X = cx + cos(ang) * r[k] * R; val Y = cy - sqrt(max(0f, (r[k] * R).pow(2) - (cos(ang) * r[k] * R).pow(2))) * 0.92f - R * 0.05f
            val beam = 0.55f + 0.45f * cos(ang)          // the side coming towards you is brighter
            p.oval(X, Y, w * 0.0022f * s[k], w * 0.0022f * s[k], f.solid(Col.alpha(c[k], 0.55f * beam), add = true))
        }
        // The shadow and its thin photon ring.
        p.oval(cx, cy, R * 1.22f, R * 1.22f, f.radialN(cx, cy, R * 1.22f, intArrayOf(0x00000000, 0x00000000, 0xCCFFD9A0.toInt(), 0x00FFB060), floatArrayOf(0f, 0.8f, 0.86f, 1f), add = true))
        p.oval(cx, cy, R, R, f.solid(0xFF000000.toInt()))
        // Near side of the disk, flat and in front.
        for (k in 0 until n) {
            val ang = a[k] + i.t * 0.55f / r[k].pow(1.5f)
            val X = cx + cos(ang) * r[k] * R; val Y = cy + sin(ang) * r[k] * R * inc
            if (sin(ang) < 0 && abs(X - cx) < R) continue   // hidden behind the shadow
            val beam = 0.5f + 0.5f * cos(ang)
            val sz = w * 0.0024f * s[k]
            p.oval(X, Y, sz, sz * 0.7f, f.solid(Col.alpha(c[k], 0.35f + 0.6f * beam), add = true))
        }
    }
}

/** Daylight: the sky follows your real time of day: dawn, bright day, golden dusk and starry night, with drifting clouds. */
class Daylight : Scene() {
    private val st = 160
    private val sx = FloatArray(st); private val sy = FloatArray(st); private val ss = FloatArray(st)
    private val cl = 6
    private val cx0 = FloatArray(cl); private val cy0 = FloatArray(cl); private val cs = FloatArray(cl); private val cv = FloatArray(cl)
    private val ridge = Array(3) { FloatArray(41) }
    /** Hour of day, 0..24; the page passes real time, a test can set it. */
    var hourOverride = -1f
    init {
        val r = Rnd(17)
        for (k in 0 until st) { sx[k] = r.next(); sy[k] = r.next() * 0.6f; ss[k] = r.next() }
        for (k in 0 until cl) { cx0[k] = r.next(); cy0[k] = 0.12f + r.next() * 0.3f; cs[k] = 0.12f + r.next() * 0.12f; cv[k] = 0.004f + r.next() * 0.006f }
        for (l in 0 until 3) { var v = 0f; for (q in 0..40) { v += (r.next() - 0.5f) * 0.07f; v *= 0.9f; ridge[l][q] = v + 0.05f * sin(q * 0.25f + l * 1.7f) } }
    }
    // Sky colours (top, horizon) through the day.
    private val keys = floatArrayOf(0f, 5f, 6.5f, 9f, 16f, 18.3f, 19.5f, 21f, 24f)
    private val tops = intArrayOf(0xFF050818.toInt(), 0xFF0B1030.toInt(), 0xFF4A5A9A.toInt(), 0xFF3F8EE0.toInt(), 0xFF3C86DA.toInt(), 0xFF5B4E9E.toInt(), 0xFF2A2350.toInt(), 0xFF0A0C24.toInt(), 0xFF050818.toInt())
    private val bots = intArrayOf(0xFF101530.toInt(), 0xFF2B2348.toInt(), 0xFFFFA070.toInt(), 0xFFB8E0FF.toInt(), 0xFFC4E4FF.toInt(), 0xFFFF9256.toInt(), 0xFFB04A5A.toInt(), 0xFF1C1A40.toInt(), 0xFF101530.toInt())
    private fun at(arr: IntArray, hr: Float): Int {
        var k = 0; while (k < keys.size - 2 && hr > keys[k + 1]) k++
        return Col.mix(arr[k], arr[k + 1], ((hr - keys[k]) / (keys[k + 1] - keys[k])).coerceIn(0f, 1f))
    }
    override fun draw(p: Pen, i: Input) {
        val now = java.time.LocalTime.now()
        val hr = if (hourOverride >= 0) hourOverride else now.hour + now.minute / 60f + now.second / 3600f
        val top = at(tops, hr); val bot = at(bots, hr)
        p.rect(0f, 0f, w, h, f.linear(0f, 0f, 0f, h * 0.75f, top, bot))
        val dayK = ((sin((hr - 6f) / 12f * PI.toFloat())).coerceIn(-1f, 1f))   // >0 by day
        // Stars at night.
        val starA = (-dayK * 1.6f).coerceIn(0f, 1f)
        if (starA > 0.01f) for (k in 0 until st) {
            val al = starA * (0.35f + 0.55f * (0.5f + 0.5f * sin(i.t * (0.4f + ss[k]) + k)))
            p.oval((sx[k] - i.tx * 0.01f) * w, (sy[k] - i.ty * 0.01f) * h, w * (0.001f + 0.0015f * ss[k]), w * (0.001f + 0.0015f * ss[k]), f.solid(Col.alpha(0xFFFFFFFF.toInt(), al), add = true))
        }
        // Sun by day, moon by night, along an arc.
        val isDay = hr in 6f..18.5f
        val phase = if (isDay) (hr - 6f) / 12.5f else ((hr + 24f - 18.5f) % 24f) / 11.5f
        val ox = w * (0.1f + 0.8f * phase) - i.tx * w * 0.02f; val oy = h * (0.62f - 0.45f * sin(PI.toFloat() * phase)) - i.ty * h * 0.02f
        if (isDay) {
            val warm = (1f - sin(PI.toFloat() * phase)).pow(2f)
            val sc = Col.mix(0xFFFFF6D8.toInt(), 0xFFFF9A4A.toInt(), warm)
            p.oval(ox, oy, w * 0.5f, w * 0.5f, f.radial(ox, oy, w * 0.5f, Col.alpha(sc, 0.35f), 0x00000000, add = true))
            p.oval(ox, oy, w * 0.07f, w * 0.07f, f.radial(ox, oy, w * 0.07f, 0xFFFFFFFF.toInt(), sc))
        } else {
            p.oval(ox, oy, w * 0.3f, w * 0.3f, f.radial(ox, oy, w * 0.3f, 0x22CFE0FF, 0x00000000, add = true))
            p.oval(ox, oy, w * 0.05f, w * 0.05f, f.radial(ox - w * 0.012f, oy - w * 0.012f, w * 0.07f, 0xFFF4F6FF.toInt(), 0xFFB8C4DA.toInt()))
        }
        // Clouds: puffs that drift, tinted by the light.
        val cloud = Col.mix(Col.mix(bot, 0xFFFFFFFF.toInt(), 0.55f), top, 0.25f)
        val ca = 0.25f + 0.45f * dayK.coerceAtLeast(0f) + 0.12f
        for (k in 0 until cl) {
            val x = (fract(cx0[k] + i.t * cv[k]) * 1.4f - 0.2f) * w + i.tx * w * 0.03f; val y = cy0[k] * h; val s = cs[k] * w
            for (q in 0 until 5) {
                val ox2 = x + (q - 2) * s * 0.55f; val oy2 = y - sin(q / 4f * PI.toFloat()) * s * 0.35f
                p.oval(ox2, oy2, s * 0.6f, s * 0.42f, f.radial(ox2, oy2 - s * 0.1f, s * 0.6f, Col.alpha(cloud, ca), Col.alpha(cloud, 0f)))
            }
        }
        // Hills, tinted by the sky.
        for (l in 0 until 3) {
            val base = h * (0.72f + l * 0.08f); val amp = h * (0.12f - l * 0.025f); val par = 0.015f + l * 0.02f
            var m = 0
            for (q in 0..40) { px[m] = q / 40f * w * 1.1f - w * 0.05f + i.tx * w * par; py[m] = base - (0.5f + ridge[l][q] * 4f).coerceIn(0f, 1f) * amp; m++ }
            px[m] = w * 1.1f; py[m] = h; m++; px[m] = -w * 0.1f; py[m] = h; m++
            val hill = Col.mix(Col.shade(bot, 0.45f - l * 0.12f), 0xFF06080C.toInt(), 0.3f + l * 0.25f)
            p.poly(px, py, m, f.linear(0f, base - amp, 0f, h, hill, Col.shade(hill, 0.5f)))
        }
    }
}

/** Fireflies: a forest at dusk, fireflies drifting and blinking among the trees under a big moon. */
class Fireflies : Scene() {
    private val n = 48
    private val fx = FloatArray(n); private val fy = FloatArray(n); private val ph = FloatArray(n); private val sp = FloatArray(n); private val dep = FloatArray(n)
    private val trees = Array(3) { FloatArray(14) }; private val th = Array(3) { FloatArray(14) }
    private val st = 120
    private val sx = FloatArray(st); private val sy = FloatArray(st)
    init {
        val r = Rnd(29)
        for (k in 0 until n) { fx[k] = r.next(); fy[k] = 0.45f + r.next() * 0.5f; ph[k] = r.next() * 6.28f; sp[k] = 0.3f + r.next() * 0.7f; dep[k] = r.next() }
        for (l in 0 until 3) for (q in 0 until 14) { trees[l][q] = q / 13f + (r.next() - 0.5f) * 0.06f; th[l][q] = 0.6f + r.next() * 0.5f }
        for (k in 0 until st) { sx[k] = r.next(); sy[k] = r.next() * 0.45f }
    }
    override fun draw(p: Pen, i: Input) {
        p.rect(0f, 0f, w, h, f.linearN(0f, 0f, 0f, h, intArrayOf(0xFF0A0E2A.toInt(), 0xFF1E2350.toInt(), 0xFF3A2C5C.toInt(), 0xFF141B2A.toInt()), floatArrayOf(0f, 0.45f, 0.7f, 1f)))
        for (k in 0 until st) p.oval((sx[k] - i.tx * 0.008f) * w, sy[k] * h, w * 0.0013f, w * 0.0013f, f.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.35f + 0.3f * sin(i.t * 0.7f + k)), add = true))
        val mx = w * 0.72f - i.tx * w * 0.02f; val my = h * 0.2f
        p.oval(mx, my, w * 0.45f, w * 0.45f, f.radial(mx, my, w * 0.45f, 0x2AFFF0C8, 0x00000000, add = true))
        p.oval(mx, my, w * 0.09f, w * 0.09f, f.radial(mx - w * 0.02f, my - w * 0.02f, w * 0.12f, 0xFFFFF8E6.toInt(), 0xFFE2D6B8.toInt()))
        // Pine layers, far (misty) to near (black), with fireflies between them.
        val shades = intArrayOf(0xFF2A3150.toInt(), 0xFF161B30.toInt(), 0xFF07090F.toInt())
        for (l in 0 until 3) {
            val base = h * (0.66f + l * 0.1f); val par = 0.015f + l * 0.03f
            p.rect(0f, base, w, h, f.solid(shades[l]))
            for (q in 0 until 14) {
                val x = trees[l][q] * w * 1.1f - w * 0.05f + i.tx * w * par; val tall = h * (0.16f + l * 0.05f) * th[l][q]; val half = tall * 0.24f
                px[0] = x; py[0] = base - tall
                for (tier in 0 until 3) { val yy = base - tall * (0.68f - tier * 0.3f); px[1 + tier * 2] = x + half * (0.55f + tier * 0.25f); py[1 + tier * 2] = yy; px[2 + tier * 2] = x + half * (0.25f + tier * 0.2f); py[2 + tier * 2] = yy - tall * 0.04f }
                px[7] = x + half; py[7] = base + 2f; px[8] = x - half; py[8] = base + 2f
                for (tier in 2 downTo 0) { val yy = base - tall * (0.68f - tier * 0.3f); val k2 = 9 + (2 - tier) * 2; px[k2] = x - half * (0.25f + tier * 0.2f); py[k2] = yy - tall * 0.04f; px[k2 + 1] = x - half * (0.55f + tier * 0.25f); py[k2 + 1] = yy }
                p.poly(px, py, 15, f.solid(shades[l]))
            }
            // Fireflies at this depth.
            for (k in 0 until n) {
                if ((dep[k] * 3).toInt().coerceAtMost(2) != l) continue
                val x = (fx[k] + 0.04f * sin(i.t * 0.23f * sp[k] + ph[k]) + 0.02f * sin(i.t * 0.71f * sp[k] + ph[k] * 2f)) * w + i.tx * w * par * 1.5f
                val y = (fy[k] + 0.03f * cos(i.t * 0.31f * sp[k] + ph[k])) * h
                val blink = (0.5f + 0.5f * sin(i.t * (0.9f + sp[k]) + ph[k] * 3f)).pow(3f)
                if (blink < 0.03f) continue
                val r = w * (0.004f + l * 0.002f)
                p.oval(x, y, r * 7f, r * 7f, f.radial(x, y, r * 7f, Col.alpha(0xFFD8FF7A.toInt(), 0.35f * blink), 0x00000000, add = true))
                p.oval(x, y, r, r, f.solid(Col.alpha(0xFFF6FFD0.toInt(), 0.9f * blink), add = true))
            }
        }
    }
}
