package me.khanamir.lifeos.standby

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Music visualizer screens, drawn through G (pure Kotlin, so each one can be rendered and checked off the phone).
 * The zoom screens use feedback, as MilkDrop does: every frame first redraws the last one slightly zoomed (and
 * turned), then adds the new shapes, so everything flows outward forever. No screen flashes the whole display.
 */

/** What a screen can draw. Colours are ARGB ints; "add" means additive light (overlaps get brighter). */
interface G {
    val w: Float; val h: Float
    fun clear(c: Int)
    fun rect(l: Float, t: Float, r: Float, b: Float, c: Int, add: Boolean = false)
    fun vgrad(l: Float, t: Float, r: Float, b: Float, c0: Int, c1: Int, add: Boolean = false)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, c: Int, add: Boolean = true)
    fun circle(cx: Float, cy: Float, r: Float, c: Int, add: Boolean = true)
    fun ring(cx: Float, cy: Float, r: Float, width: Float, c: Int, add: Boolean = true)
    /** Soft round light: [c] at the centre fading to nothing at [r]. */
    fun glow(cx: Float, cy: Float, r: Float, c: Int)
    fun path(x: FloatArray, y: FloatArray, n: Int, width: Float, c: Int, closed: Boolean = false, add: Boolean = true)
    fun fill(x: FloatArray, y: FloatArray, n: Int, c: Int, add: Boolean = true)
    fun text(s: String, x: Float, y: Float, size: Float, c: Int, center: Boolean = true)
    /** Feedback: the previous frame, zoomed by [zoom] and turned [deg] about the centre, dimmed to [keep]. */
    fun feedback(zoom: Float, deg: Float, keep: Float)
}

/** The music this frame (bands and wave are smoothed, 0..1 and -1..1). */
class Audio {
    var t = 0f; var dt = 0.016f
    val bands = FloatArray(48); val wave = FloatArray(128)
    var pulse = 0f; var beats = 0; var beat = false
    var bass = 0f; var mid = 0f; var high = 0f; var energy = 0f
    var bpm = 0
    var title: String? = null
    fun avg(a: Int, b: Int): Float { var s = 0f; for (i in a until b) s += bands[i]; return s / (b - a) }
}

object Hue {
    /** HSV to ARGB: h in turns (0..1, wraps), s and v 0..1, alpha 0..1. */
    fun hsv(h: Float, s: Float = 0.9f, v: Float = 1f, a: Float = 1f): Int {
        val hh = ((h % 1f) + 1f) % 1f * 6f; val i = floor(hh).toInt(); val f = hh - i
        val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
        val (r, g, b) = when (i % 6) { 0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t); 3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q) }
        return argb(a, r, g, b)
    }
    fun argb(a: Float, r: Float, g: Float, b: Float) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or ((r.coerceIn(0f, 1f) * 255).toInt() shl 16) or ((g.coerceIn(0f, 1f) * 255).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255).toInt()
    fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
    fun mix(x: Int, y: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        fun ch(s: Int) = (((x shr s) and 255) + (((y shr s) and 255) - ((x shr s) and 255)) * u).toInt()
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    const val MAGENTA = 0xFFFF2BD6.toInt(); const val CYAN = 0xFF22F2FF.toInt()
}

abstract class Viz {
    abstract val name: String
    /** Feedback screens draw into a small buffer that is zoomed each frame, then stretched to the screen. */
    open val feedback = false
    /** Whether the clock and song title are drawn over it (the HUD shows its own). */
    open val overlay = true
    protected val px = FloatArray(256); protected val py = FloatArray(256)
    abstract fun draw(g: G, a: Audio)

    companion object {
        // Saved numbers: 0 Groove and 1 Snake are the original screens; these follow.
        const val FIRST = 2
        val NAMES = listOf("Groove", "Snake", "Neon rings", "Ripple tunnel", "Spectrum HUD", "Wave terrain", "Light strands", "Vortex", "Kaleido", "Hex tunnel", "Spiral")
        val ABOUT = listOf(
            "Beat-punching ring, album art and silk ribbons",
            "A snake that roams with the bars on its body",
            "Rings of bars over a neon grid floor with crystal pillars",
            "Rings shaped by the sound flowing out of the centre forever",
            "Mirrored spectrum, glowing wave line and a star burst in a HUD frame",
            "Mountains of sound flying towards you, mirrored above and below",
            "Rainbow light strands pinched at a glowing centre",
            "Infinite zoom: the picture pours outward and spirals, the kick pushes it",
            "An eight-way kaleidoscope that zooms in forever",
            "Neon hexagons flying out of the centre with laser beams",
            "A galaxy of light pouring out of the centre in spiral arms")
        fun make(i: Int): Viz? = when (i) {
            2 -> NeonRings(); 3 -> RippleTunnel(); 4 -> SpectrumHud(); 5 -> WaveTerrain(); 6 -> LightStrands()
            7 -> Vortex(); 8 -> Kaleido(); 9 -> HexTunnel(); 10 -> Spiral(); else -> null
        }
    }
}

private class R(seed: Long) { private var s = seed; fun next(): Float { s = (s * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1); return (s ushr 24).toFloat() / (1 shl 24).toFloat() } }

/** Rings of bars, magenta and cyan, over a neon grid floor that flows towards you, with crystal pillars. */
class NeonRings : Viz() {
    override val name = "Neon rings"
    private var spin = 0f; private var scroll = 0f
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val land = w > h
        g.clear(0xFF000000.toInt())
        spin += a.dt * (0.12f + a.bass * 0.5f); scroll += a.dt * (0.35f + a.energy * 0.8f)
        val cx = w / 2; val cy = h * (if (land) 0.42f else 0.4f); val u = min(w, h)
        // Dashed outer circles, turning opposite ways.
        for (k in 0 until 2) {
            val r = u * (0.62f + k * 0.12f); val n = 72; val dir = if (k == 0) 1 else -1
            for (q in 0 until n step 2) {
                val a0 = q * 2 * PI.toFloat() / n + spin * dir * 0.6f; val a1 = a0 + 2 * PI.toFloat() / n * 0.7f
                g.line(cx + cos(a0) * r, cy + sin(a0) * r, cx + cos(a1) * r, cy + sin(a1) * r, u * 0.008f, Hue.alpha(if (k == 0) Hue.MAGENTA else Hue.CYAN, 0.75f))
            }
        }
        // Four rings of bars.
        val radii = floatArrayOf(0.1f, 0.16f, 0.25f, 0.36f); val counts = intArrayOf(56, 72, 96, 120)
        for (k in 0 until 4) {
            val r0 = u * radii[k]; val n = counts[k]; val col = if (k % 2 == 0) Hue.CYAN else Hue.MAGENTA
            val maxLen = u * (0.035f + k * 0.022f) * (1f + a.pulse * 0.25f)
            val bw = (2 * PI.toFloat() * r0 / n) * 0.55f
            for (q in 0 until n) {
                val half = n / 2; val m = if (q < half) q else n - 1 - q
                val v = a.bands[(m * 47) / (half - 1).coerceAtLeast(1)]
                val ang = q * 2 * PI.toFloat() / n - PI.toFloat() / 2 + spin * (if (k % 2 == 0) 0.4f else -0.3f)
                val len = u * 0.006f + v * maxLen
                g.line(cx + cos(ang) * r0, cy + sin(ang) * r0, cx + cos(ang) * (r0 + len), cy + sin(ang) * (r0 + len), bw, Hue.alpha(col, 0.92f))
            }
        }
        g.glow(cx, cy, u * 0.5f, Hue.alpha(Hue.MAGENTA, 0.1f + a.pulse * 0.08f))
        // Neon grid floor, flowing towards you.
        val hz = h * (if (land) 0.66f else 0.7f)
        g.rect(0f, hz, w, h, 0xFF000000.toInt(), add = false)
        for (k in -14..14) {
            val c = if (k < 0) Hue.MAGENTA else Hue.CYAN
            g.line(cx + k * w * 0.012f, hz, cx + k * w * 0.2f, h, u * 0.003f, Hue.alpha(c, 0.55f))
        }
        for (q in 0 until 14) {
            val z = ((q + (scroll % 1f)) / 14f)
            val y = hz + (h - hz) * z * z
            g.line(0f, y, w, y, u * 0.003f, Hue.alpha(Hue.mix(Hue.MAGENTA, Hue.CYAN, 0.5f), 0.15f + 0.5f * z))
        }
        // Crystal pillars on both sides, heights from the music, with reflections.
        val pillars = 7
        for (side in 0..1) for (p in 0 until pillars) {
            val v = a.avg(p * 6, p * 6 + 6)
            val depth = p / (pillars - 1f)
            val x = if (side == 0) w * (0.05f + depth * 0.36f) else w * (0.95f - depth * 0.36f)
            val pw = u * (0.05f - depth * 0.025f); val base = hz + (h - hz) * (0.45f - depth * 0.35f)
            val ph = u * (0.06f + v * (0.42f - depth * 0.2f))
            val c0 = if ((p + side) % 2 == 0) Hue.CYAN else Hue.MAGENTA
            g.vgrad(x - pw / 2, base - ph, x + pw / 2, base, Hue.alpha(0xFFFFFFFF.toInt(), 0.85f), Hue.alpha(c0, 0.9f), add = false)
            g.rect(x - pw / 2, base - ph, x - pw * 0.15f, base, Hue.alpha(c0, 0.35f), add = true)                 // facet
            g.vgrad(x - pw / 2, base, x + pw / 2, base + ph * 0.5f, Hue.alpha(c0, 0.35f), Hue.alpha(c0, 0f), add = true)   // reflection
        }
    }
}

/** Rings born at the centre with the shape of the sound, flowing outward forever like ripples down a tunnel. */
class RippleTunnel : Viz() {
    override val name = "Ripple tunnel"
    private val max = 70
    private val rr = FloatArray(max); private val hue = FloatArray(max); private val shape = Array(max) { FloatArray(64) }; private val alive = BooleanArray(max)
    private var spawn = 0f; private var next = 0; private var hueT = 0f
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h)
        g.clear(0xFF000000.toInt())
        hueT += a.dt * 0.05f
        spawn -= a.dt
        if (spawn <= 0f) {
            spawn = 0.13f - a.energy * 0.04f
            val k = next; next = (next + 1) % max
            alive[k] = true; rr[k] = u * 0.03f; hue[k] = hueT + (k % 7) / 7f
            for (q in 0 until 64) shape[k][q] = a.wave[q * 2] * (0.6f + a.bass)
        }
        val cx = w / 2; val cy = h * 0.5f
        val speed = 0.75f + a.energy * 0.9f + a.pulse * 0.6f
        // Oldest (biggest) first so the bright young ones sit on top.
        for (pass in 0 until max) {
            val k = (next + pass) % max
            if (!alive[k]) continue
            rr[k] *= 1f + speed * a.dt
            val r = rr[k]
            if (r > u * 1.6f) { alive[k] = false; continue }
            val far = (r / (u * 0.9f)).coerceIn(0f, 1f)
            val al = (1f - far).pow(0.7f) * 0.95f
            val n = 64
            for (q in 0..n) {
                val ang = q % n * 2 * PI.toFloat() / n
                val d = r * (1f + shape[k][q % n] * 0.12f * (0.4f + far))
                px[q] = cx + cos(ang) * d; py[q] = cy + sin(ang) * d * 0.62f + r * 0.35f * far   // a bowl seen from above
            }
            val c = Hue.hsv(hue[k], 0.75f, 1f, al)
            g.path(px, py, n + 1, u * (0.002f + 0.006f * far), c)
        }
        g.glow(cx, cy, u * 0.18f, Hue.alpha(0xFFFFFFFF.toInt(), 0.25f + a.pulse * 0.2f))
    }
}

/** The classic analyser, done well: mirrored bars, a glowing wave line and a star burst inside a HUD frame. */
class SpectrumHud : Viz() {
    override val name = "Spectrum HUD"
    override val overlay = false
    private val n = 260
    private val sx = FloatArray(n); private val sy = FloatArray(n); private val vx = FloatArray(n); private val vy = FloatArray(n); private val life = FloatArray(n)
    private val rnd = R(9)
    private val peak = FloatArray(48)
    init { for (k in 0 until n) life[k] = 0f }
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h); val land = w > h
        g.vgrad(0f, 0f, w, h, 0xFF050818.toInt(), 0xFF0B0A20.toInt(), add = false)
        val cx = w / 2; val cy = h * 0.47f
        // Star burst: dust drifting out of the middle, faster on the beat.
        for (k in 0 until n) {
            if (life[k] <= 0f) {
                if (rnd.next() < 0.25f + a.energy) {
                    val ang = rnd.next() * 2 * PI.toFloat(); val sp = u * (0.02f + rnd.next() * 0.12f)
                    sx[k] = cx + cos(ang) * u * 0.05f; sy[k] = cy + sin(ang) * u * 0.03f; vx[k] = cos(ang) * sp; vy[k] = sin(ang) * sp * 0.6f; life[k] = 1f
                }
                continue
            }
            val boost = 1f + a.pulse * 3f
            sx[k] += vx[k] * a.dt * boost; sy[k] += vy[k] * a.dt * boost; life[k] -= a.dt * 0.25f
            val c = if (k % 3 == 0) 0xFFB37BFF.toInt() else Hue.CYAN
            g.circle(sx[k], sy[k], u * 0.0028f * (1.4f - life[k]), Hue.alpha(c, life[k] * 0.8f))
        }
        // Mirrored bars, cyan to magenta and back.
        val bars = 64; val span = w * (if (land) 0.62f else 0.86f); val bw = span / bars
        val maxH = h * (if (land) 0.3f else 0.22f)
        for (q in 0 until bars) {
            val m = if (q < bars / 2) bars / 2 - 1 - q else q - bars / 2
            val bi = (m * 47) / (bars / 2 - 1)
            val v = a.bands[bi]; peak[bi] = max(peak[bi] - a.dt * 0.4f, v)
            val x = cx - span / 2 + q * bw
            val bh = u * 0.01f + v * maxH
            val c = Hue.mix(Hue.CYAN, Hue.MAGENTA, (0.5f + 0.5f * sin(q * 0.35f + a.t * 0.5f)))
            g.vgrad(x + bw * 0.15f, cy - bh, x + bw * 0.85f, cy, Hue.alpha(Hue.mix(c, 0xFFFFFFFF.toInt(), 0.25f), 0.95f), Hue.alpha(c, 0.75f), add = true)
            g.rect(x + bw * 0.15f, cy - peak[bi] * maxH - u * 0.016f, x + bw * 0.85f, cy - peak[bi] * maxH - u * 0.012f, Hue.alpha(0xFFFFFFFF.toInt(), 0.7f), add = true)
            g.vgrad(x + bw * 0.15f, cy + u * 0.004f, x + bw * 0.85f, cy + bh * 0.35f, Hue.alpha(c, 0.3f), Hue.alpha(c, 0f), add = true)
        }
        // The wave line, glowing.
        val wy = cy + h * (if (land) 0.16f else 0.12f)
        val m = 96
        for (q in 0 until m) { val xx = cx - span / 2 + span * q / (m - 1f); val env = sin(PI.toFloat() * q / (m - 1)); px[q] = xx; py[q] = wy + a.wave[(q * 127) / (m - 1)] * h * 0.07f * env }
        g.path(px, py, m, u * 0.014f, Hue.alpha(Hue.CYAN, 0.18f))
        g.path(px, py, m, u * 0.004f, Hue.alpha(0xFFE8FDFF.toInt(), 0.95f))
        // HUD frame and labels.
        val inset = u * 0.05f; val l = inset; val t = h * 0.09f; val r = w - inset; val b = h * 0.86f; val ln = u * 0.08f
        val fc = Hue.alpha(0xFFBFEFFF.toInt(), 0.7f); val lw = u * 0.004f
        g.line(l, t, l + ln, t, lw, fc); g.line(l, t, l, t + ln, lw, fc); g.line(r, t, r - ln, t, lw, fc); g.line(r, t, r, t + ln, lw, fc)
        g.line(l, b, l + ln, b, lw, fc); g.line(l, b, l, b - ln, lw, fc); g.line(r, b, r - ln, b, lw, fc); g.line(r, b, r, b - ln, lw, fc)
        val ts = u * 0.032f
        g.text("AUDIO SPECTRUM", l + ln * 0.2f, t - ts * 0.6f, ts, Hue.alpha(0xFFFFFFFF.toInt(), 0.75f), center = false)
        if (a.bpm > 0) g.text("${a.bpm} BPM", r - ts * 4.2f, t - ts * 0.6f, ts, Hue.alpha(0xFFFFFFFF.toInt(), 0.75f), center = false)
        a.title?.let { var s = it.uppercase(); if (s.length > 34) s = s.take(33) + "…"; g.text(s, cx, b + ts * 1.8f, ts, Hue.alpha(0xFFFFFFFF.toInt(), 0.8f)) }
    }
}

/** Mountains of sound flying towards you, mirrored above and below a bright horizon. */
class WaveTerrain : Viz() {
    override val name = "Wave terrain"
    private val rows = 34
    private val hist = Array(rows) { FloatArray(48) }
    private var head = 0; private var acc = 0f
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h)
        g.vgrad(0f, 0f, w, h, 0xFF07031A.toInt(), 0xFF0A0526.toInt(), add = false)
        acc += a.dt
        val step = 0.05f
        if (acc >= step) { acc = 0f; head = (head + 1) % rows; for (b in 0 until 48) hist[head][b] = a.bands[b] }
        val cy = h * 0.5f
        g.glow(w * (0.5f + 0.15f * sin(a.t * 0.2f)), cy, u * 0.55f, Hue.alpha(0xFF7A5CFF.toInt(), 0.22f + a.pulse * 0.1f))
        // Far rows first. Each row is the spectrum at one moment; nearer rows are wider, taller and brighter.
        for (side in 0..1) {
            val dir = if (side == 0) -1f else 1f
            for (k in rows - 1 downTo 0) {
                val row = hist[(head - k + rows * 2) % rows]
                val z = 1f - k / rows.toFloat()                    // 0 far, 1 near
                val persp = 0.15f + z * z * 0.85f
                val base = cy + dir * h * (0.01f + 0.38f * z * z)
                val half = w * (0.25f + 0.55f * persp)
                val n = 64
                for (q in 0 until n) {
                    val xx = q / (n - 1f)
                    val bi = (abs(xx - 0.5f) * 2f * 47).toInt().coerceIn(0, 47)
                    val env = sin(PI.toFloat() * xx).coerceAtLeast(0f).pow(1.5f)
                    px[q] = w / 2 + (xx - 0.5f) * 2f * half
                    py[q] = base + dir * -1f * row[bi] * h * 0.16f * persp * env
                }
                val c = Hue.mix(0xFF4B3BFF.toInt(), 0xFFFF4FD8.toInt(), z)
                g.path(px, py, n, u * (0.0015f + 0.004f * z), Hue.alpha(c, 0.15f + 0.75f * z))
                if (k % 3 == 0) for (q in 0 until n step 2) g.circle(px[q], py[q], u * 0.0025f * persp, Hue.alpha(0xFFFFFFFF.toInt(), 0.3f * z))
            }
        }
        g.line(0f, cy, w, cy, u * 0.004f, Hue.alpha(0xFFE6D8FF.toInt(), 0.35f + a.pulse * 0.3f))
    }
}

/** Rainbow light strands sweeping in from both sides and pinching together at a glowing centre. */
class LightStrands : Viz() {
    override val name = "Light strands"
    private val n = 16
    private val off = FloatArray(n); private val sp = FloatArray(n); private val ph = FloatArray(n)
    private val dots = 120
    private val dx = FloatArray(dots); private val dy = FloatArray(dots); private val dvx = FloatArray(dots); private val dvy = FloatArray(dots); private val dl = FloatArray(dots)
    private val rnd = R(13)
    init { for (k in 0 until n) { off[k] = (k - n / 2f) / n; sp[k] = 0.4f + rnd.next() * 0.8f; ph[k] = rnd.next() * 6.28f } }
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h)
        g.clear(0xFF02030A.toInt())
        val cx = w / 2; val cy = h * 0.5f
        val m = 72
        for (k in 0 until n) {
            val band = a.avg((k * 3) % 45, (k * 3) % 45 + 3)
            val c = Hue.hsv(k / n.toFloat() * 0.85f + a.t * 0.02f, 0.85f, 1f)
            for (q in 0 until m) {
                val xx = q / (m - 1f); val d = abs(xx - 0.5f) * 2f
                val spread = d.pow(1.35f)
                val wav = sin(xx * 6f + a.t * sp[k] + ph[k]) * 0.35f + a.wave[(q * 127) / (m - 1)] * 0.5f * band
                px[q] = xx * w; py[q] = cy + spread * h * (off[k] * 0.55f + wav * 0.12f) * (1f + band * 0.8f)
            }
            g.path(px, py, m, u * 0.014f, Hue.alpha(c, 0.12f + band * 0.1f))
            g.path(px, py, m, u * 0.003f, Hue.alpha(Hue.mix(c, 0xFFFFFFFF.toInt(), 0.3f), 0.85f))
        }
        g.glow(cx, cy, u * (0.22f + a.bass * 0.15f), Hue.alpha(0xFFFFE4F4.toInt(), 0.55f + a.pulse * 0.25f))
        g.glow(cx, cy, u * 0.05f, 0xFFFFFFFF.toInt())
        // Sparks thrown out of the centre.
        for (k in 0 until dots) {
            if (dl[k] <= 0f) {
                if (rnd.next() < 0.08f + a.energy * 0.5f) { val ang = rnd.next() * 6.28f; val s = u * (0.05f + rnd.next() * 0.25f); dx[k] = cx; dy[k] = cy; dvx[k] = cos(ang) * s; dvy[k] = sin(ang) * s * 0.5f; dl[k] = 1f }
                continue
            }
            dx[k] += dvx[k] * a.dt; dy[k] += dvy[k] * a.dt; dl[k] -= a.dt * 0.35f
            g.circle(dx[k], dy[k], u * 0.004f, Hue.alpha(Hue.hsv(k / dots.toFloat(), 0.6f, 1f), dl[k] * 0.9f))
        }
    }
}

/** Infinite zoom (feedback): a ring of sound and a wave circle, the picture pouring outward and turning. */
class Vortex : Viz() {
    override val name = "Vortex"
    override val feedback = true
    private var hue = 0f; private var turn = 1f
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h)
        if (a.beat && a.beats % 16 == 0) turn = -turn
        g.feedback(1.025f + a.bass * 0.03f + a.pulse * 0.035f, turn * (0.35f + a.mid * 1.2f), 0.93f)
        hue += a.dt * 0.04f
        val cx = w / 2; val cy = h / 2
        val r0 = u * (0.08f + a.bass * 0.04f); val n = 64
        for (q in 0 until n) {
            val half = n / 2; val m = if (q < half) q else n - 1 - q
            val v = a.bands[(m * 47) / (half - 1)]
            val ang = q * 2 * PI.toFloat() / n + a.t * 0.3f
            g.line(cx + cos(ang) * r0, cy + sin(ang) * r0, cx + cos(ang) * (r0 + u * 0.12f * v), cy + sin(ang) * (r0 + u * 0.12f * v), u * 0.012f, Hue.hsv(hue + q / n.toFloat() * 0.4f, 1f, 1f, 0.55f))
        }
        val m = 96
        for (q in 0..m) { val ang = q % m * 2 * PI.toFloat() / m; val d = r0 * (0.6f + a.wave[(q % m) * 127 / m] * 0.5f); px[q] = cx + cos(ang) * d; py[q] = cy + sin(ang) * d }
        g.path(px, py, m + 1, u * 0.008f, Hue.hsv(hue + 0.5f, 0.8f, 1f, 0.6f))
        // Sparks circling the ring: the zoom and turn stretch their trails into spiral arms.
        for (k in 0 until 5) {
            val an = a.t * (1.1f + k * 0.07f) * turn + k * 1.2566f
            val rr = u * (0.17f + 0.05f * sin(a.t * 0.7f + k) + a.bass * 0.05f)
            g.circle(cx + cos(an) * rr, cy + sin(an) * rr, u * (0.012f + a.pulse * 0.01f), Hue.hsv(hue + k * 0.2f, 0.9f, 1f, 0.8f))
        }
    }
}

/** An eight-way mirrored kaleidoscope of the wave and the bands, zooming in forever. */
class Kaleido : Viz() {
    override val name = "Kaleido"
    override val feedback = true
    private var hue = 0.3f
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h)
        g.feedback(1.02f + a.pulse * 0.03f + a.bass * 0.015f, -0.25f - a.high * 0.6f, 0.91f)
        hue += a.dt * 0.03f
        val cx = w / 2; val cy = h / 2
        val folds = 8; val seg = 24
        val wedge = 2 * PI.toFloat() / folds
        val rot = a.t * 0.15f
        for (f in 0 until folds) {
            val mirror = if (f % 2 == 0) 1f else -1f
            val base = f * wedge + rot
            // One strand of the wave, folded into the wedge and mirrored in the next.
            for (q in 0 until seg) {
                val rr = u * (0.04f + 0.42f * q / (seg - 1f))
                val off = a.wave[(q * 5) % 128] * wedge * 0.45f * mirror + wedge * 0.5f * mirror * 0.4f
                px[q] = cx + cos(base + off) * rr; py[q] = cy + sin(base + off) * rr
            }
            g.path(px, py, seg, u * 0.007f, Hue.hsv(hue + f * 0.02f, 1f, 1f, 0.5f))
            // Petals at the band peaks.
            for (b in 0 until 4) {
                val v = a.avg(b * 12, b * 12 + 12)
                val rr = u * (0.1f + b * 0.09f); val ang = base + wedge * 0.5f * mirror * (0.3f + 0.4f * v)
                g.circle(cx + cos(ang) * rr, cy + sin(ang) * rr, u * (0.006f + 0.02f * v), Hue.hsv(hue + 0.35f + b * 0.08f, 1f, 1f, 0.45f))
            }
        }
        g.glow(cx, cy, u * 0.06f, Hue.hsv(hue + 0.15f, 0.8f, 1f, 0.35f))
    }
}

/** Neon hexagons born in the centre, growing and turning as they fly out past you, with laser beams. */
class HexTunnel : Viz() {
    override val name = "Hex tunnel"
    private val max = 40
    private val r = FloatArray(max); private val ang = FloatArray(max); private val hue = FloatArray(max); private val alive = BooleanArray(max)
    private var spawn = 0f; private var next = 0; private var twist = 0f
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h)
        g.clear(0xFF020108.toInt())
        val cx = w / 2; val cy = h / 2
        // Laser beams from the centre, sweeping slowly.
        for (k in 0 until 10) {
            val an = k * 0.628f + a.t * (if (k % 2 == 0) 0.12f else -0.09f)
            g.line(cx, cy, cx + cos(an) * u * 1.4f, cy + sin(an) * u * 1.4f, u * 0.003f, Hue.hsv(k * 0.1f + a.t * 0.03f, 0.9f, 1f, 0.18f + a.high * 0.3f))
        }
        spawn -= a.dt
        if (spawn <= 0f || a.beat) {
            spawn = 0.22f
            val k = next; next = (next + 1) % max
            twist += 0.13f; alive[k] = true; r[k] = u * 0.015f; ang[k] = twist; hue[k] = a.t * 0.04f + (k % 6) / 6f
        }
        val speed = 0.7f + a.energy * 1.1f + a.pulse * 0.8f
        for (pass in 0 until max) {
            val k = (next + pass) % max
            if (!alive[k]) continue
            r[k] *= 1f + speed * a.dt
            if (r[k] > u * 1.3f) { alive[k] = false; continue }
            val far = (r[k] / (u * 0.75f)).coerceIn(0f, 1f)
            val sides = 6
            for (q in 0..sides) {
                val an = ang[k] + q % sides * 2 * PI.toFloat() / sides
                val v = a.bands[(q % sides) * 7 + 3]
                val rr = r[k] * (1f + v * 0.18f)
                px[q] = cx + cos(an) * rr; py[q] = cy + sin(an) * rr
            }
            val c = Hue.hsv(hue[k], 0.85f, 1f, (0.25f + 0.75f * far) * (1f - (far - 0.85f).coerceAtLeast(0f) * 6f).coerceIn(0f, 1f))
            g.path(px, py, sides + 1, u * (0.003f + 0.01f * far), c, closed = true)
            for (q in 0 until sides) g.circle(px[q], py[q], u * (0.002f + 0.006f * far), Hue.alpha(0xFFFFFFFF.toInt(), 0.6f * far))
        }
        g.glow(cx, cy, u * 0.12f, Hue.alpha(0xFFFFFFFF.toInt(), 0.2f + a.pulse * 0.25f))
    }
}

/** A galaxy of light: sparks pour out of the centre along spiral arms, growing into soft bokeh as they reach you. */
class Spiral : Viz() {
    override val name = "Spiral"
    private val max = 900
    private val rr = FloatArray(max); private val an = FloatArray(max); private val sz = FloatArray(max); private val alive = BooleanArray(max)
    private var next = 0; private var arm = 0; private var sAcc = 0f
    private val rnd = R(21)
    override fun draw(g: G, a: Audio) {
        val w = g.w; val h = g.h; val u = min(w, h)
        g.clear(0xFF000000.toInt())
        val cx = w / 2; val cy = h / 2
        val rate = (70 + a.energy * 150).toInt()
        sAcc += rate * a.dt
        var spawnN = sAcc.toInt(); sAcc -= spawnN
        while (spawnN-- > 0) {
            val k = next; next = (next + 1) % max
            arm = (arm + 1) % 3
            alive[k] = true; rr[k] = u * 0.03f; an[k] = arm * 2.094f + (rnd.next() - 0.5f) * 0.5f + a.t * 0.2f; sz[k] = 0.4f + rnd.next() * 0.8f
        }
        val speed = 0.7f + a.energy * 0.7f + a.pulse * 0.4f
        for (pass in 0 until max) {
            val k = (next + pass) % max
            if (!alive[k]) continue
            rr[k] *= 1f + speed * a.dt
            an[k] += a.dt * (0.9f - (rr[k] / u) * 0.6f).coerceAtLeast(0.15f)
            if (rr[k] > u * 1.2f) { alive[k] = false; continue }
            val f = (rr[k] / (u * 0.7f)).coerceIn(0f, 1f)
            val x = cx + cos(an[k]) * rr[k]; val y = cy + sin(an[k]) * rr[k]
            val col = when { f < 0.15f -> Hue.hsv(0.75f - f * 3f, 0.7f, 1f); f < 0.45f -> Hue.mix(0xFFFFF27A.toInt(), 0xFFFFC85A.toInt(), (f - 0.15f) / 0.3f); else -> Hue.mix(0xFFFFC85A.toInt(), 0xFFFF8A5C.toInt(), (f - 0.45f) / 0.55f) }
            val r = u * (0.003f + 0.03f * f * f) * sz[k]
            if (r > u * 0.008f) g.glow(x, y, r * 1.6f, Hue.alpha(col, 0.55f)) else g.circle(x, y, r, Hue.alpha(col, 0.9f))
        }
        g.glow(cx, cy, u * (0.06f + a.bass * 0.05f), Hue.alpha(0xFFE9D4FF.toInt(), 0.8f))
    }
}
