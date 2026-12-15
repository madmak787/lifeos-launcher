package me.khanamir.lifeos.call

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Dancers for the caller screen. Pure Kotlin (no Android classes) so the choreography and the drawing can be
 * run and rendered off the phone. Everything is drawn through [Pen]: polygons, ovals and rects with solid,
 * linear or radial fills, normal or additive.
 *
 * A dancer is a 2D skeleton (pelvis, spine, neck, head, two arms, two legs) posed 60 times a second:
 * arms by joint angles or by hand targets (two-bone IK), legs always by IK to feet planted on the floor,
 * so feet never slide while the body grooves. Hair and skirts follow with spring physics.
 * Units: a dancer is 1.0 tall, feet at y = 0, up is negative (screen style).
 */

class Fill {
    var kind = 0; var c0 = 0; var c1 = 0; var x0 = 0f; var y0 = 0f; var x1 = 0f; var y1 = 0f; var r = 0f; var add = false
    /** Optional multi-stop gradient (linear or radial): colours and their positions 0..1, increasing. */
    var cols: IntArray? = null; var pos: FloatArray? = null
    fun solid(c: Int, add: Boolean = false) = apply { kind = 0; c0 = c; this.add = add; cols = null }
    fun linear(x0: Float, y0: Float, x1: Float, y1: Float, c0: Int, c1: Int, add: Boolean = false) = apply {
        kind = 1; this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; this.c0 = c0; this.c1 = c1; this.add = add; cols = null }
    fun radial(cx: Float, cy: Float, r: Float, c0: Int, c1: Int, add: Boolean = false) = apply {
        kind = 2; x0 = cx; y0 = cy; this.r = r; this.c0 = c0; this.c1 = c1; this.add = add; cols = null }
    fun linearN(x0: Float, y0: Float, x1: Float, y1: Float, c: IntArray, p: FloatArray, add: Boolean = false) = apply {
        kind = 1; this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; cols = c; pos = p; c0 = c.first(); c1 = c.last(); this.add = add }
    fun radialN(cx: Float, cy: Float, r: Float, c: IntArray, p: FloatArray, add: Boolean = false) = apply {
        kind = 2; x0 = cx; y0 = cy; this.r = r; cols = c; pos = p; c0 = c.first(); c1 = c.last(); this.add = add }
}

/** Pen.oval with a radial fill: the gradient is stretched vertically by ry/rx about the oval's centre. */
interface Pen {
    fun poly(x: FloatArray, y: FloatArray, n: Int, f: Fill)
    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, f: Fill)
    fun rect(l: Float, t: Float, r: Float, b: Float, f: Fill)
    /** Text: font 0 light, 1 medium, 2 bold; align -1 left, 0 centre, 1 right. y is the baseline. */
    fun text(s: String, x: Float, y: Float, size: Float, font: Int, align: Int, f: Fill) {}
}

object Col {
    fun a(c: Int) = (c ushr 24) and 255
    fun argb(a: Int, r: Int, g: Int, b: Int) = (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    fun mix(x: Int, y: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        fun ch(s: Int) = (((x shr s) and 255) + (((y shr s) and 255) - ((x shr s) and 255)) * u).toInt()
        return argb(ch(24), ch(16), ch(8), ch(0))
    }
    fun alpha(c: Int, al: Float) = (c and 0xFFFFFF) or ((255 * al.coerceIn(0f, 1f)).toInt() shl 24)
    fun shade(c: Int, k: Float) = argb(a(c), (((c shr 16) and 255) * k).toInt(), (((c shr 8) and 255) * k).toInt(), ((c and 255) * k).toInt())
    /** Hue (0..1) to a saturated colour. */
    fun hue(h: Float, s: Float = 0.85f, v: Float = 1f): Int {
        val hh = ((h % 1f) + 1f) % 1f * 6f; val i = floor(hh).toInt(); val f = hh - i
        val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
        val (r, g, b) = when (i) { 0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t); 3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q) }
        return argb(255, (r * 255).toInt(), (g * 255).toInt(), (b * 255).toInt())
    }
}

/** A small repeatable random source (the same seed gives the same show). */
class Rnd(seed: Long) {
    private var s = seed xor 0x5DEECE66DL
    fun next(): Float { s = (s * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1); return (s ushr 24).toFloat() / (1 shl 24).toFloat() }
    fun int(n: Int) = min(n - 1, (next() * n).toInt())
    fun <T> pick(l: List<T>) = l[int(l.size)]
}

private const val D = (PI / 180).toFloat()
private fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun fract(x: Float) = x - floor(x)
/** 1 on the beat, easing to 0 between beats: the "down" of a groove. */
private fun bump(t: Float): Float { val c = 0.5f + 0.5f * cos(2 * PI.toFloat() * t); return c * c }

/** Polygon builder reused every frame (no allocation while dancing). */
class Shape(cap: Int = 160) {
    val x = FloatArray(cap); val y = FloatArray(cap); var n = 0
    fun clear() = apply { n = 0 }
    fun add(px: Float, py: Float) = apply { if (n < x.size) { x[n] = px; y[n] = py; n++ } }
    /** Tapered capsule from A (radius ra) to B (radius rb). */
    fun capsule(ax: Float, ay: Float, ra: Float, bx: Float, by: Float, rb: Float, seg: Int = 7) = apply {
        val th = atan2(by - ay, bx - ax)
        for (i in 0..seg) { val a = th + PI.toFloat() / 2 - PI.toFloat() * i / seg; add(bx + rb * cos(a), by + rb * sin(a)) }
        for (i in 0..seg) { val a = th - PI.toFloat() / 2 - PI.toFloat() * i / seg; add(ax + ra * cos(a), ay + ra * sin(a)) }
    }
    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, rot: Float = 0f, seg: Int = 22) = apply {
        val c = cos(rot); val s = sin(rot)
        for (i in 0 until seg) { val a = 2 * PI.toFloat() * i / seg; val ex = rx * cos(a); val ey = ry * sin(a); add(cx + ex * c - ey * s, cy + ex * s + ey * c) }
    }
    /** Quadratic curve from the last point through control (cx,cy) to (ex,ey). */
    fun quad(cx: Float, cy: Float, ex: Float, ey: Float, seg: Int = 6) = apply {
        if (n == 0) return@apply
        val sx = x[n - 1]; val sy = y[n - 1]
        for (i in 1..seg) { val t = i.toFloat() / seg; val u = 1 - t; add(u * u * sx + 2 * u * t * cx + t * t * ex, u * u * sy + 2 * u * t * cy + t * t * ey) }
    }
}

/** One frame of a dancer's pose. Angles in radians. */
class Pose {
    var px = 0f; var py = 0f; var lean = 0f; var hip = 0f; var head = 0f; var sl = 0f; var sr = 0f
    // Arms: a = upper arm angle from hanging down, positive = outward/up; e = elbow bend on top of it.
    var aL = 0.25f; var eL = 0.2f; var aR = 0.25f; var eR = 0.2f
    var ikL = false; var tLx = 0f; var tLy = 0f; var ikR = false; var tRx = 0f; var tRy = 0f   // hand targets, relative to the chest
    var fL = -0.08f; var fR = 0.08f; var lL = 0f; var lR = 0f                                    // feet x and lift
    var yaw = 0f
    fun set(o: Pose) = apply {
        px = o.px; py = o.py; lean = o.lean; hip = o.hip; head = o.head; sl = o.sl; sr = o.sr
        aL = o.aL; eL = o.eL; aR = o.aR; eR = o.eR; ikL = o.ikL; tLx = o.tLx; tLy = o.tLy; ikR = o.ikR; tRx = o.tRx; tRy = o.tRy
        fL = o.fL; fR = o.fR; lL = o.lL; lR = o.lR; yaw = o.yaw
    }
    fun mix(a: Pose, b: Pose, t: Float) = apply {
        set(a)
        px = lerp(a.px, b.px, t); py = lerp(a.py, b.py, t); lean = lerp(a.lean, b.lean, t); hip = lerp(a.hip, b.hip, t); head = lerp(a.head, b.head, t)
        sl = lerp(a.sl, b.sl, t); sr = lerp(a.sr, b.sr, t)
        aL = lerp(a.aL, b.aL, t); eL = lerp(a.eL, b.eL, t); aR = lerp(a.aR, b.aR, t); eR = lerp(a.eR, b.eR, t)
        if (a.ikL == b.ikL) { tLx = lerp(a.tLx, b.tLx, t); tLy = lerp(a.tLy, b.tLy, t) } else if (t > 0.5f) { ikL = b.ikL; tLx = b.tLx; tLy = b.tLy }
        if (a.ikR == b.ikR) { tRx = lerp(a.tRx, b.tRx, t); tRy = lerp(a.tRy, b.tRy, t) } else if (t > 0.5f) { ikR = b.ikR; tRx = b.tRx; tRy = b.tRy }
        fL = lerp(a.fL, b.fL, t); fR = lerp(a.fR, b.fR, t); lL = lerp(a.lL, b.lL, t); lR = lerp(a.lR, b.lR, t); yaw = lerp(a.yaw, b.yaw, t)
    }
}

/** Dance moves: each fills a pose for time t (in beats). sway = how much the hips move (more for women). */
object Moves {
    const val GROOVE = 0; const val ROOF = 1; const val DISCO = 2; const val WAVE = 3; const val CLAP = 4; const val SPIN = 5; const val BOUNCE = 6
    val SOLO = intArrayOf(GROOVE, ROOF, DISCO, WAVE, CLAP, BOUNCE)
    private val TAU = 2 * PI.toFloat()

    fun pose(m: Int, t: Float, sway: Float, p: Pose) {
        p.ikL = false; p.ikR = false; p.yaw = 0f; p.sl = 0f; p.sr = 0f
        when (m) {
            GROOVE -> {   // step-touch with pumping arms
                val w = sin(TAU * t / 4); val lift = abs(sin(PI.toFloat() * t))
                p.px = 0.05f * w; p.py = 0.028f * bump(t); p.hip = 0.09f * w * sway; p.lean = -0.05f * w; p.head = 0.07f * sin(PI.toFloat() * t)
                p.fR = 0.075f + 0.07f * max(0f, w); p.fL = -0.075f - 0.07f * max(0f, -w)
                p.lR = 0.035f * max(0f, -w) * lift; p.lL = 0.035f * max(0f, w) * lift
                val k = sin(TAU * t)
                p.aR = (28 + 18 * k) * D; p.eR = (92 + 16 * k) * D; p.aL = (28 - 18 * k) * D; p.eL = (92 - 16 * k) * D
            }
            ROOF -> {     // arms up, alternate knee lifts, shoulder shimmy
                val k = sin(PI.toFloat() * t); val s = sin(TAU * t)
                p.px = 0.022f * k; p.py = 0.03f * bump(t); p.hip = 0.06f * k * sway; p.lean = 0.03f * k; p.head = -0.05f * k
                p.fL = -0.065f; p.fR = 0.065f
                p.lR = 0.12f * max(0f, k).pow(1.4f); p.lL = 0.12f * max(0f, -k).pow(1.4f)
                p.aR = (150 + 12 * s) * D; p.eR = (22 + 16 * s) * D; p.aL = (150 - 12 * s) * D; p.eL = (22 - 16 * s) * D
                p.sl = -0.016f * max(0f, s); p.sr = -0.016f * max(0f, -s)
            }
            DISCO -> {    // point up-right, then down across; other hand on the hip
                val q = fract(t / 4) * 4; val up = smooth(-0.2f, 0.7f, q) * (1 - smooth(1.8f, 2.7f, q)) + smooth(3.8f, 4.7f, q)
                val k = sin(PI.toFloat() * t)
                p.px = 0.04f * k; p.py = 0.024f * bump(t); p.hip = 0.13f * k * sway; p.lean = lerp(-0.06f, 0.08f, up); p.head = lerp(0.12f, -0.1f, up)
                p.fL = -0.1f; p.fR = 0.1f; p.lL = 0f; p.lR = 0.02f * max(0f, -k)
                p.aR = lerp(-18f, 150f, up) * D; p.eR = lerp(-6f, 4f, up) * D
                p.aL = 42 * D; p.eL = -108 * D
            }
            WAVE -> {     // arm wave travelling left hand to right hand, body follows
                val w = TAU * t / 2
                p.px = 0.03f * sin(w - 1.2f); p.py = 0.02f * bump(t); p.lean = 0.07f * sin(w - 0.8f); p.hip = 0.08f * sin(w - 1.6f) * sway; p.head = 0.1f * sin(w - 0.9f)
                p.fL = -0.1f; p.fR = 0.1f
                p.aL = (92 + 22 * sin(w)) * D; p.eL = (38 * sin(w - 1.1f)) * D
                p.aR = (92 + 22 * sin(w - 1.6f)) * D; p.eR = (38 * sin(w - 2.7f)) * D
                p.sl = -0.012f * sin(w - 0.4f); p.sr = -0.012f * sin(w - 1.2f)
            }
            CLAP -> {     // step-touch, clapping above the head on every beat
                val w = sin(TAU * t / 4); val f = fract(t); val d = min(f, 1 - f) * 2
                p.px = 0.045f * w; p.py = 0.03f * bump(t); p.hip = 0.08f * w * sway; p.lean = -0.04f * w; p.head = -0.06f
                p.fR = 0.075f + 0.06f * max(0f, w); p.fL = -0.075f - 0.06f * max(0f, -w)
                p.lR = 0.03f * max(0f, -w) * abs(sin(PI.toFloat() * t)); p.lL = 0.03f * max(0f, w) * abs(sin(PI.toFloat() * t))
                val gap = 0.022f + 0.15f * d.pow(0.6f); val hy = -0.3f + 0.05f * d
                p.ikL = true; p.tLx = -gap; p.tLy = hy; p.ikR = true; p.tRx = gap; p.tRy = hy
            }
            SPIN -> {     // one full turn over two beats, arms up
                val q = fract(t / 2) * 2; val turn = smooth(0.15f, 1.85f, q)
                p.yaw = TAU * turn; p.px = 0f; p.py = -0.012f + 0.01f * bump(t); p.lean = 0f; p.hip = 0f; p.head = 0f
                p.fL = -0.045f; p.fR = 0.045f; p.lL = 0f; p.lR = 0.01f
                p.aR = 168 * D; p.eR = -10 * D; p.aL = 168 * D; p.eL = -10 * D
            }
            BOUNCE -> {   // deep bounce, chest pop, elbows driving back
                val k = sin(PI.toFloat() * t); val b = bump(t); val s = sin(TAU * t)
                p.px = 0.03f * k; p.py = 0.06f * b; p.lean = 0.05f * k; p.hip = 0.1f * k * sway; p.head = 0.08f * s
                p.fL = -0.13f; p.fR = 0.13f
                p.aR = (55 + 30 * b) * D; p.eR = (70 - 30 * b) * D; p.aL = (55 + 30 * b) * D; p.eL = (70 - 30 * b) * D
                p.sl = -0.02f * max(0f, s); p.sr = -0.02f * max(0f, -s)
            }
        }
    }

    /** Couple dancing (salsa basic, side-by-side groove, twirl). lead = the dancer on the left. */
    fun couple(m: Int, t: Float, lead: Boolean, sway: Float, p: Pose) {
        p.ikL = false; p.ikR = false; p.yaw = 0f; p.sl = 0f; p.sr = 0f
        val q = fract(t / 8) * 8
        // Salsa basic: forward on 1, back to centre on 2, hold, back on 5, centre on 6, hold. Both travel together.
        val o = smooth(0f, 0.8f, q) - smooth(1f, 1.8f, q) - smooth(4f, 4.8f, q) + smooth(5f, 5.8f, q)
        val k = sin(PI.toFloat() * t)
        when (m) {
            0, 2 -> {
                p.px = 0.05f * o; p.py = 0.02f * bump(t); p.hip = 0.12f * k * sway; p.lean = 0.03f * o * (if (lead) 1 else -1); p.head = 0.05f * k
                if (lead) { p.fL = -0.1f + 0.02f * o; p.fR = 0.08f + 0.11f * max(0f, o); p.lR = 0.02f * abs(sin(PI.toFloat() * q)) * (if (q < 2) 1f else 0f) }
                else { p.fR = 0.1f + 0.02f * o; p.fL = -0.08f - 0.11f * max(0f, -o) + 0.11f * max(0f, o) * 0.4f; p.lL = 0.02f * abs(sin(PI.toFloat() * q)) * (if (q in 4f..6f) 1f else 0f) }
                if (lead) { p.aL = 52 * D; p.eL = 76 * D } else { p.aR = (112 + 26 * sin(PI.toFloat() * t / 2)) * D; p.eR = (30 + 22 * sin(PI.toFloat() * t / 2 + 1)) * D }
                if (m == 2 && !lead) {   // twirl on 4..6
                    p.yaw = 2 * PI.toFloat() * smooth(3.8f, 5.9f, q); p.px = 0f; p.fL = -0.045f; p.fR = 0.045f; p.lL = 0f; p.hip = 0f
                }
            }
            else -> {   // side by side, facing front, inner hands joined low
                val w = sin(2 * PI.toFloat() * t / 4)
                p.px = 0.045f * w; p.py = 0.03f * bump(t); p.hip = 0.09f * w * sway; p.lean = -0.04f * w; p.head = 0.06f * k
                p.fR = 0.075f + 0.06f * max(0f, w); p.fL = -0.075f - 0.06f * max(0f, -w)
                p.lR = 0.03f * max(0f, -w) * abs(k); p.lL = 0.03f * max(0f, w) * abs(k)
                val s = sin(2 * PI.toFloat() * t)
                if (lead) { p.aL = (30 + 16 * s) * D; p.eL = (90 + 14 * s) * D } else { p.aR = (30 - 16 * s) * D; p.eR = (90 - 14 * s) * D }
            }
        }
    }
}

/** How a dancer looks. */
class Look(
    val female: Boolean, val skin: Int, val hair: Int, val hairStyle: Int,   // male: 0 crop, 1 quiff · female: 0 long, 1 ponytail
    val top: Int, val top2: Int, val bottom: Int, val shoes: Int,
    val outfit: Int,                                                         // male: 0 open jacket, 1 tee · female: 0 dress, 1 crop top + flares
) {
    companion object {
        val SKINS = listOf(0xFFE3B892.toInt(), 0xFFCB9369.toInt(), 0xFFB07A52.toInt(), 0xFF8F5E3E.toInt(), 0xFFD9A57E.toInt())
        val HAIRS = listOf(0xFF17100D.toInt(), 0xFF24160F.toInt(), 0xFF3A2417.toInt())
        private val JACKETS = listOf(0xFF17171D.toInt(), 0xFFE9E6E1.toInt(), 0xFF6B1D2D.toInt(), 0xFF1E2B4D.toInt(), 0xFF3C4A2B.toInt(), 0xFFC4922C.toInt())
        private val TEES = listOf(0xFFF1F1F1.toInt(), 0xFF141418.toInt(), 0xFFC22F3B.toInt(), 0xFF2E6FD8.toInt())
        private val PANTS = listOf(0xFF2B3D62.toInt(), 0xFF141417.toInt(), 0xFF6E5F49.toInt(), 0xFF3A3A42.toInt())
        private val DRESSES = listOf(0xFFC2223A.toInt(), 0xFF128862.toInt(), 0xFFD6A23F.toInt(), 0xFF2646B5.toInt(), 0xFFD13A8A.toInt(), 0xFFEFEAE3.toInt(), 0xFF6A2BB8.toInt())
        private val SHOES = listOf(0xFFF3F3F3.toInt(), 0xFF141414.toInt())

        fun random(r: Rnd, female: Boolean): Look {
            val skin = r.pick(SKINS); val hair = r.pick(HAIRS)
            return if (female) {
                val d = r.pick(DRESSES); val outfit = r.int(2)
                Look(true, skin, hair, r.int(2), d, Col.shade(d, 0.72f), if (outfit == 0) d else r.pick(listOf(0xFF141417.toInt(), 0xFFEDE8E0.toInt(), Col.shade(d, 0.5f))), r.pick(SHOES), outfit)
            } else {
                val outfit = r.int(2); val j = r.pick(JACKETS); var t = r.pick(TEES); if (t == j) t = TEES[(TEES.indexOf(t) + 1) % TEES.size]
                Look(false, skin, hair, r.int(2), j, t, r.pick(PANTS), r.pick(SHOES), outfit)
            }
        }
    }
}

/** Joint positions in dancer units (after posing). */
class Joints {
    var pX = 0f; var pY = 0f; var cX = 0f; var cY = 0f; var nX = 0f; var nY = 0f; var hX = 0f; var hY = 0f; var hRot = 0f
    val s = FloatArray(4); val e = FloatArray(4); val w = FloatArray(4); val hp = FloatArray(4); val k = FloatArray(4); val a = FloatArray(4)
    private val arrs get() = arrayOf(s, e, w, hp, k, a)
    fun copy(o: Joints) { pX = o.pX; pY = o.pY; cX = o.cX; cY = o.cY; nX = o.nX; nY = o.nY; hX = o.hX; hY = o.hY; hRot = o.hRot; val m = arrs; val n = o.arrs; for (i in m.indices) n[i].copyInto(m[i]) }
    /** Blend from [o] (t = 0) to the current joints (t = 1). */
    fun from(o: Joints, t: Float) {
        fun l(a0: Float, b0: Float) = a0 + (b0 - a0) * t
        pX = l(o.pX, pX); pY = l(o.pY, pY); cX = l(o.cX, cX); cY = l(o.cY, cY); nX = l(o.nX, nX); nY = l(o.nY, nY); hX = l(o.hX, hX); hY = l(o.hY, hY); hRot = l(o.hRot, hRot)
        val m = arrs; val n = o.arrs; for (i in m.indices) for (q in m[i].indices) m[i][q] = l(n[i][q], m[i][q])
    }
}

/**
 * One dancer: skeleton, looks and the springy bits (hair, skirt). [x] is where it stands (screen px),
 * [floor] the floor line under it and [size] its height in px. [dim] darkens dancers further back.
 */
class Dancer(val look: Look, var x: Float, var floor: Float, var size: Float, val dim: Float, val delay: Float) {
    val pose = Pose(); val j = Joints()
    private val sw get() = if (look.female) 0.092f else 0.112f      // half shoulder width
    private val hw get() = if (look.female) 0.072f else 0.062f      // half hip width
    // Hair chain (dancer units) and skirt swing.
    private val hairN = 6
    private val hx = FloatArray(hairN); private val hy = FloatArray(hairN); private val ox = FloatArray(hairN); private val oy = FloatArray(hairN)
    private var hairInit = false
    private var skirt = 0f; private var skirtV = 0f; private var lastPx = 0f; private var lastYaw = 0f; var spinRate = 0f; private set

    /** When a move change switches a hand between swinging and reaching, the joints themselves are blended. */
    val from = Pose(); var blendT = 1f
    private val jFrom = Joints(); private val hold = Pose()

    /** Solve the skeleton for the current pose; then step hair and skirt by dt seconds. */
    fun solve(dt: Float) {
        if (blendT < 1f) {
            hold.set(pose); pose.set(from); skeleton(); jFrom.copy(j)
            pose.set(hold); skeleton(); j.from(jFrom, blendT)
        } else skeleton()
        physics(dt)
    }

    private fun skeleton() {
        val p = pose; val J = j
        J.pX = p.px; J.pY = -0.475f + p.py
        J.cX = J.pX + sin(p.lean) * 0.3f; J.cY = J.pY - cos(p.lean) * 0.3f
        val hc = cos(p.hip); val hs = sin(p.hip)
        J.hp[0] = J.pX - hw * hc; J.hp[1] = J.pY - hw * hs; J.hp[2] = J.pX + hw * hc; J.hp[3] = J.pY + hw * hs
        val lc = cos(p.lean); val ls = sin(p.lean)
        J.s[0] = J.cX - sw * lc + p.sl * -ls; J.s[1] = J.cY - sw * ls + p.sl * lc
        J.s[2] = J.cX + sw * lc + p.sr * -ls; J.s[3] = J.cY + sw * ls + p.sr * lc
        val ht = p.lean + p.head * 0.4f
        J.nX = J.cX + sin(ht) * 0.04f; J.nY = J.cY - cos(ht) * 0.04f
        J.hRot = p.lean + p.head
        J.hX = J.nX + sin(J.hRot) * 0.064f; J.hY = J.nY - cos(J.hRot) * 0.064f
        // Arms.
        arm(0, J.s[0], J.s[1], -1f, p.aL, p.eL, p.ikL, J.cX + p.tLx, J.cY + p.tLy, p.lean)
        arm(1, J.s[2], J.s[3], 1f, p.aR, p.eR, p.ikR, J.cX + p.tRx, J.cY + p.tRy, p.lean)
        // Legs: IK to feet on the floor, knees outward.
        leg(0, J.hp[0], J.hp[1], p.fL, -p.lL, -1f); leg(1, J.hp[2], J.hp[3], p.fR, -p.lR, 1f)
    }

    private fun physics(dt: Float) {
        val p = pose
        // Spin rate for hair and skirt flare.
        if (dt > 0f) {
            var dy = p.yaw - lastYaw; if (dy > PI) dy -= 2 * PI.toFloat(); if (dy < -PI) dy += 2 * PI.toFloat()
            spinRate = lerp(spinRate, dy / dt, 0.25f); lastYaw = p.yaw
            val v = (p.px - lastPx) / dt; lastPx = p.px
            // Skirt: damped spring pulled by the hips' sideways speed.
            val target = (-v * 0.9f - p.hip * 0.35f).coerceIn(-0.12f, 0.12f)
            skirtV += ((target - skirt) * 90f - skirtV * 9f) * dt; skirt += skirtV * dt
            hair(dt)
        }
    }

    private fun arm(i: Int, sx: Float, sy: Float, side: Float, a: Float, e: Float, ik: Boolean, tx: Float, ty: Float, lean: Float) {
        val l1 = 0.165f; val l2 = 0.15f
        var ex: Float; var ey: Float; var wx: Float; var wy: Float
        if (ik) {
            val (kx, ky) = twoBone(sx, sy, tx, ty, l1, l2, side)
            ex = kx; ey = ky
            val dd = hypot(tx - ex, ty - ey).coerceAtLeast(1e-4f)
            wx = ex + (tx - ex) / dd * l2; wy = ey + (ty - ey) / dd * l2
        } else {
            val u = a + lean * side; val f = a + e + lean * side
            ex = sx + side * sin(u) * l1; ey = sy + cos(u) * l1
            wx = ex + side * sin(f) * l2; wy = ey + cos(f) * l2
        }
        j.e[i * 2] = ex; j.e[i * 2 + 1] = ey; j.w[i * 2] = wx; j.w[i * 2 + 1] = wy
    }

    private fun leg(i: Int, hx0: Float, hy0: Float, fx: Float, fy: Float, side: Float) {
        val (kx, ky) = twoBone(hx0, hy0, fx, fy, 0.245f, 0.235f, side, knee = true)
        j.k[i * 2] = kx; j.k[i * 2 + 1] = ky
        // Ankle: reach the target if possible, else stop short along the shin.
        val dd = hypot(fx - kx, fy - ky).coerceAtLeast(1e-4f)
        j.a[i * 2] = kx + (fx - kx) / dd * 0.235f; j.a[i * 2 + 1] = ky + (fy - ky) / dd * 0.235f
    }

    /** Two-bone IK. The middle joint goes to the outer side (side = -1 left, +1 right). */
    private fun twoBone(rx: Float, ry: Float, tx: Float, ty: Float, l1: Float, l2: Float, side: Float, knee: Boolean = false): Pair<Float, Float> {
        val d = hypot(tx - rx, ty - ry).coerceIn(abs(l1 - l2) + 1e-3f, l1 + l2 - 1e-3f)
        val a = acos(((l1 * l1 + d * d - l2 * l2) / (2 * l1 * d)).coerceIn(-1f, 1f))
        val base = atan2(ty - ry, tx - rx)
        val x1 = rx + l1 * cos(base + a); val y1 = ry + l1 * sin(base + a)
        val x2 = rx + l1 * cos(base - a); val y2 = ry + l1 * sin(base - a)
        // Knees bend out only a little in front view: keep the option that's further out but soften it.
        val pickFirst = if (side > 0) x1 >= x2 else x1 <= x2
        var kx = if (pickFirst) x1 else x2; val ky = if (pickFirst) y1 else y2
        if (knee) { val mid = (rx + tx) / 2; kx = mid + (kx - mid) * 0.75f }
        return kx to ky
    }

    private fun hair(dt: Float) {
        val long = look.female
        if (!long) return
        val pony = look.hairStyle == 1
        val seg = if (pony) 0.052f else 0.06f
        // Anchor: back of the head (ponytail higher).
        val ax = j.hX + sin(j.hRot) * (if (pony) 0.05f else 0.02f); val ay = j.hY - cos(j.hRot) * (if (pony) 0.05f else 0.02f)
        if (!hairInit) { for (i in 0 until hairN) { hx[i] = ax; hy[i] = ay + i * seg; ox[i] = hx[i]; oy[i] = hy[i] }; hairInit = true }
        hx[0] = ax; hy[0] = ay
        val fling = (spinRate * 0.0009f).coerceIn(-0.02f, 0.02f)
        val g = 2.6f * dt * dt
        for (i in 1 until hairN) {
            val vx = (hx[i] - ox[i]) * 0.9f; val vy = (hy[i] - oy[i]) * 0.9f
            ox[i] = hx[i]; oy[i] = hy[i]
            hx[i] += vx + fling * i / hairN; hy[i] += vy + g
        }
        repeat(3) {
            for (i in 1 until hairN) {
                val dx = hx[i] - hx[i - 1]; val dy = hy[i] - hy[i - 1]; val d = hypot(dx, dy).coerceAtLeast(1e-4f)
                hx[i] = hx[i - 1] + dx / d * seg; hy[i] = hy[i - 1] + dy / d * seg
            }
            // Keep long hair behind the shoulders, not through the chest.
            if (!pony) for (i in 1 until hairN) { val lim = j.hX + (i * 0.01f + 0.045f); val lo = j.hX - (i * 0.01f + 0.045f); hx[i] = hx[i].coerceIn(lo - 0.02f, lim + 0.02f) }
        }
    }

    // Drawing ----------------------------------------------------------------------------------------------

    private val sh = Shape(); private val fl = Fill()
    private var k = 1f; private var cx = 0f; private var back = false
    private fun X(v: Float) = x + (cx + (v - cx) * k) * size
    private fun Y(v: Float) = floor + v * size
    private fun R(v: Float) = v * size

    /** The dancer's screen box, for layers and reflections. */
    fun bounds(out: FloatArray) { out[0] = x - 0.5f * size; out[1] = floor - 1.15f * size; out[2] = x + 0.5f * size; out[3] = floor + 0.04f * size }

    /** key and rim are the stage light colours (left and right). */
    fun draw(pen: Pen, key: Int, rim: Int) {
        val c = cos(pose.yaw); k = if (abs(c) < 0.18f) 0.18f * (if (c < 0) -1 else 1) else c
        back = c < 0; k = abs(k); cx = pose.px
        val L = look
        val skin = col(L.skin); val hair = col(L.hair)
        val top = col(L.top); val top2 = col(L.top2); val bottom = col(L.bottom); val shoes = col(L.shoes)
        val ky = col(key, 0.5f)
        if (L.female) backHair(pen, hair)
        // Legs.
        val legSkin = L.female && L.outfit == 0
        for (i in 0..1) {
            val hx0 = j.hp[i * 2]; val hy0 = j.hp[i * 2 + 1]; val kx = j.k[i * 2]; val kyy = j.k[i * 2 + 1]; val ax = j.a[i * 2]; val ay = j.a[i * 2 + 1]
            val legC = if (legSkin) skin else bottom
            val thighR = if (legSkin) 0.034f else 0.042f
            val shinR0 = if (legSkin) 0.028f else if (L.female) 0.034f else 0.034f
            val shinR1 = if (legSkin) 0.019f else if (L.female) 0.045f else 0.028f     // female flares widen at the hem
            cap(pen, hx0, hy0, thighR, kx, kyy, shinR0 + 0.004f, legC, ky)
            cap(pen, kx, kyy, shinR0, ax, ay, shinR1, legC, ky)
            // Shoe.
            val dir = if (i == 0) -1f else 1f
            pen.poly(sh.clear().ellipse(X(ax + dir * 0.018f * k), Y(ay + 0.014f), R(0.042f) * max(0.5f, k), R(0.021f)).x, sh.y, sh.n, fl.solid(shoes))
            pen.poly(sh.clear().ellipse(X(ax + dir * 0.012f * k), Y(ay + 0.004f), R(0.028f) * max(0.5f, k), R(0.008f)).x, sh.y, sh.n, fl.solid(Col.alpha(Col.mix(shoes, 0xFFFFFFFF.toInt(), 0.5f), 0.55f)))
        }
        // Skirt (dress).
        if (L.female && L.outfit == 0) skirt(pen, top, top2, ky)
        // Torso.
        torso(pen, top, top2, bottom, ky)
        // Arms: behind or in front doesn't matter much from the front; draw both after the torso.
        for (i in 0..1) arm(pen, i, skin, top, ky)
        // Neck and head.
        val nr = if (L.female) 0.024f else 0.031f
        cap(pen, j.cX, j.cY + 0.01f, nr + 0.003f, j.nX, j.nY, nr, Col.shade(skin, 0.86f), ky)
        // Shadow the head casts on the neck.
        pen.poly(sh.clear().ellipse(X(j.nX), Y(j.nY + 0.004f), R(nr * 1.05f) * k, R(0.012f), j.hRot).x, sh.y, sh.n, fl.solid(Col.alpha(Col.shade(skin, 0.45f), 0.45f)))
        head(pen, skin, ky)
        if (!back && k > 0.5f) face(pen, skin, hair)
        frontHair(pen, hair)
        if (L.female && L.outfit == 0) sequins(pen, key, rim)
    }

    /** Head: slightly narrower at the jaw, lit from the upper left. */
    private fun head(pen: Pen, skin: Int, key: Int) {
        val rx = 0.054f * k.coerceAtLeast(0.78f); val ry = 0.068f
        val c = cos(j.hRot); val sn = sin(j.hRot); val s = sh.clear()
        for (i in 0 until 26) {
            val a = 2 * PI.toFloat() * i / 26; var u = rx * cos(a); val v = ry * sin(a)
            if (v > 0) u *= 1f - 0.28f * (v / ry) * (v / ry)        // taper to the chin
            s.add(X(j.hX + u * c - v * sn), Y(j.hY + u * sn + v * c))
        }
        ball(pen, s, skin, key, X(j.hX), Y(j.hY), R(0.07f))
        // Ears.
        if (!back) for (side in intArrayOf(-1, 1)) {
            val u = side * rx * 0.98f; val v = 0.004f
            pen.poly(sh.clear().ellipse(X(j.hX + u * c - v * sn), Y(j.hY + u * sn + v * c), R(0.009f) * k, R(0.016f), j.hRot).x, sh.y, sh.n, fl.solid(Col.shade(skin, 0.78f)))
        }
    }

    /** Simple, stylised features: brows, eyes, nose shadow, lips. They turn with the head. */
    private fun face(pen: Pen, skin: Int, hair: Int) {
        val c = cos(j.hRot); val sn = sin(j.hRot)
        val turn = sin(pose.yaw) * 0.018f                      // features slide as the head turns
        fun px(u: Float, v: Float) = X(j.hX + (u * k + turn) * c - v * sn)
        fun py(u: Float, v: Float) = Y(j.hY + (u * k + turn) * sn + v * c)
        val dark = Col.shade(0xFF1A1210.toInt(), dim)
        val fem = look.female
        for (side in intArrayOf(-1, 1)) {
            val eu = side * 0.021f
            // Brow.
            val b0u = side * 0.01f; val b1u = side * 0.034f
            pen.poly(sh.clear().capsule(px(b0u, -0.021f), py(b0u, -0.021f), R(if (fem) 0.0022f else 0.0034f), px(b1u, if (fem) -0.025f else -0.023f), py(b1u, if (fem) -0.025f else -0.023f), R(if (fem) 0.0012f else 0.0024f)).x, sh.y, sh.n, fl.solid(Col.shade(hair, 0.9f)))
            // Eye: white, iris, lid line.
            pen.poly(sh.clear().ellipse(px(eu, -0.003f), py(eu, -0.003f), R(0.0108f) * k, R(0.0066f), j.hRot).x, sh.y, sh.n, fl.solid(Col.shade(0xFFF2EDE6.toInt(), dim * 0.95f)))
            pen.poly(sh.clear().ellipse(px(eu, -0.003f), py(eu, -0.003f), R(0.0062f) * k, R(0.0062f), 0f).x, sh.y, sh.n, fl.solid(Col.shade(0xFF3B2416.toInt(), dim)))
            pen.poly(sh.clear().ellipse(px(eu, -0.003f), py(eu, -0.003f), R(0.003f) * k, R(0.003f), 0f).x, sh.y, sh.n, fl.solid(Col.shade(0xFF0E0806.toInt(), dim)))
            pen.poly(sh.clear().ellipse(px(eu + 0.002f, -0.0055f), py(eu + 0.002f, -0.0055f), R(0.0016f), R(0.0016f), 0f).x, sh.y, sh.n, fl.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.85f * dim)))
            // Upper lid: mirrored, lifting slightly at the outer corner.
            pen.poly(sh.clear().capsule(px(eu - side * 0.011f, -0.0085f), py(eu - side * 0.011f, -0.0085f), R(0.0011f), px(eu + side * 0.0125f, -0.0098f), py(eu + side * 0.0125f, -0.0098f), R(if (fem) 0.0022f else 0.0013f)).x, sh.y, sh.n, fl.solid(dark))
            if (fem) pen.poly(sh.clear().ellipse(px(side * 0.03f, 0.018f), py(side * 0.03f, 0.018f), R(0.011f) * k, R(0.006f), 0f).x, sh.y, sh.n, fl.solid(Col.alpha(0xFFE06A6A.toInt(), 0.18f)))
        }
        // Nose: a shadow on the far side and a tip.
        pen.poly(sh.clear().capsule(px(0.004f, 0.0f), py(0.004f, 0.0f), R(0.002f), px(0.006f, 0.02f), py(0.006f, 0.02f), R(0.005f)).x, sh.y, sh.n, fl.solid(Col.alpha(Col.shade(skin, 0.55f), 0.45f)))
        // Lips (a smile).
        val lip = if (fem) Col.shade(0xFFB23A4C.toInt(), dim) else Col.shade(skin, 0.62f)
        val s = sh.clear()
        s.add(px(-0.014f, 0.036f), py(-0.014f, 0.036f)); s.quad(px(0f, 0.031f), py(0f, 0.031f), px(0.014f, 0.036f), py(0.014f, 0.036f))
        s.quad(px(0f, 0.047f), py(0f, 0.047f), px(-0.014f, 0.036f), py(-0.014f, 0.036f))
        pen.poly(s.x, s.y, s.n, fl.solid(lip))
        if (fem) pen.poly(sh.clear().ellipse(px(0f, 0.041f), py(0f, 0.041f), R(0.005f) * k, R(0.0016f), 0f).x, sh.y, sh.n, fl.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.25f * dim)))
    }

    private var tNow = 0f
    fun time(t: Float) { tNow = t }

    private fun col(c: Int, mixKey: Float = 0f) = Col.shade(c, dim)

    /** Fill a limb with light falling across it from the upper left: lit edge to shadowed edge. */
    private fun limb(pen: Pen, s: Shape, base: Int, key: Int, ax: Float, ay: Float, bx: Float, by: Float, rad: Float) {
        var nx = -(by - ay); var ny = bx - ax; val l = hypot(nx, ny).coerceAtLeast(1e-3f); nx /= l; ny /= l
        if (nx + ny > 0) { nx = -nx; ny = -ny }
        val mx = (ax + bx) / 2; val my = (ay + by) / 2
        val lit = Col.mix(base, Col.mix(0xFFFFFFFF.toInt(), key, 0.45f), 0.3f); val mid = Col.shade(base, 0.86f); val dark = Col.shade(base, 0.5f)
        pen.poly(s.x, s.y, s.n, fl.linear(mx + nx * rad, my + ny * rad, mx - nx * rad, my - ny * rad, if (back) mid else lit, if (back) Col.shade(base, 0.42f) else dark))
    }
    private fun cap(pen: Pen, ax: Float, ay: Float, ra: Float, bx: Float, by: Float, rb: Float, base: Int, key: Int) =
        limb(pen, sh.clear().capsule(X(ax), Y(ay), R(ra), X(bx), Y(by), R(rb)), base, key, X(ax), Y(ay), X(bx), Y(by), R(max(ra, rb)))
    private fun ball(pen: Pen, s: Shape, base: Int, key: Int, cx0: Float, cy0: Float, rad: Float) = limb(pen, s, base, key, cx0 - rad, cy0 + rad, cx0 + rad, cy0 - rad, rad)

    /** Fill a part with a soft left-to-right light falloff, tinted by the key light. */
    private fun part(pen: Pen, s: Shape, base: Int, key: Int) {
        var l = Float.MAX_VALUE; var r = -Float.MAX_VALUE
        for (i in 0 until s.n) { l = min(l, s.x[i]); r = max(r, s.x[i]) }
        val lit = Col.mix(base, Col.mix(0xFFFFFFFF.toInt(), key, 0.45f), 0.28f); val dark = Col.shade(base, 0.55f)
        pen.poly(s.x, s.y, s.n, fl.linear(l, 0f, r + 0.001f, 0f, if (back) dark else lit, if (back) Col.shade(base, 0.5f) else dark))
    }

    private fun torso(pen: Pen, top: Int, top2: Int, bottom: Int, key: Int) {
        val J = j; val lc = cos(pose.lean); val ls = sin(pose.lean)
        val wx = J.pX + ls * -0.12f * -1; val wy = J.pY - lc * 0.12f
        val waist = if (look.female) 0.058f else 0.078f
        val s = sh.clear()
        s.add(X(J.s[0] - 0.012f * lc), Y(J.s[1] - 0.012f * ls))
        s.quad(X(J.cX), Y(J.cY - (if (look.female) 0.034f else 0.05f)), X(J.s[2] + 0.012f * lc), Y(J.s[3] + 0.012f * ls))
        s.quad(X(J.s[2] + 0.01f), Y((J.s[3] + wy) / 2), X(wx + waist * lc), Y(wy + waist * ls))
        s.quad(X(wx + (waist + 0.012f) * lc), Y(wy + 0.06f), X(J.hp[2] + 0.02f), Y(J.hp[3] + 0.02f))
        s.add(X(J.hp[0] - 0.02f), Y(J.hp[1] + 0.02f))
        s.quad(X(wx - (waist + 0.012f) * lc), Y(wy + 0.06f), X(wx - waist * lc), Y(wy - waist * ls))
        s.quad(X(J.s[0] - 0.01f), Y((J.s[1] + wy) / 2), X(J.s[0] - 0.012f * lc), Y(J.s[1] - 0.012f * ls))
        val crop = look.female && look.outfit == 1
        part(pen, s, if (look.female) top else top, key)
        if (crop) {
            // Bare midriff, then a high waistband.
            val m = sh.clear().ellipse(X(wx), Y(wy + 0.02f), R(waist + 0.004f) * k, R(0.03f), pose.lean)
            part(pen, m, Col.shade(look.skin, dim), key)
            pen.poly(sh.clear().capsule(X(J.hp[0] - 0.012f), Y(J.hp[1] - 0.004f), R(0.018f), X(J.hp[2] + 0.012f), Y(J.hp[3] - 0.004f), R(0.018f)).x, sh.y, sh.n, fl.solid(Col.shade(bottom, 0.9f)))
        }
        if (!look.female) {
            // Belt line, and the tee showing through an open jacket.
            pen.poly(sh.clear().capsule(X(J.hp[0] - 0.01f), Y(J.hp[1] - 0.01f), R(0.014f), X(J.hp[2] + 0.01f), Y(J.hp[3] - 0.01f), R(0.014f)).x, sh.y, sh.n, fl.solid(Col.shade(bottom, 0.55f)))
            if (look.outfit == 0 && !back) {
                val v = sh.clear()
                v.add(X(J.cX - 0.035f * lc), Y(J.cY + 0.004f)); v.add(X(J.cX + 0.035f * lc), Y(J.cY + 0.004f))
                v.add(X(wx + 0.03f * lc), Y(wy + 0.07f)); v.add(X(wx - 0.03f * lc), Y(wy + 0.07f))
                part(pen, v, top2, key)
            }
        } else if (!back) {
            // Neckline.
            pen.poly(sh.clear().ellipse(X(J.cX), Y(J.cY + 0.004f), R(0.036f) * k, R(0.016f), pose.lean).x, sh.y, sh.n, fl.solid(Col.shade(look.skin, dim * 0.92f)))
        }
    }

    private fun arm(pen: Pen, i: Int, skin: Int, top: Int, key: Int) {
        val sx = j.s[i * 2]; val sy = j.s[i * 2 + 1]; val ex = j.e[i * 2]; val ey = j.e[i * 2 + 1]; val wx = j.w[i * 2]; val wy = j.w[i * 2 + 1]
        val sleeve = if (look.female) -1 else look.outfit   // man: 0 jacket (long sleeves), 1 tee (short)
        val upper = if (sleeve == -1) skin else top
        val lower = if (sleeve == 0) top else skin
        cap(pen, sx, sy, if (look.female) 0.031f else 0.04f, ex, ey, if (look.female) 0.024f else 0.031f, upper, key)
        if (sleeve == 1) {   // tee sleeve ends mid upper arm
            val mx = sx + (ex - sx) * 0.55f; val my = sy + (ey - sy) * 0.55f
            cap(pen, mx, my, 0.03f, ex, ey, 0.028f, skin, key)
        }
        cap(pen, ex, ey, if (look.female) 0.023f else 0.029f, wx, wy, if (look.female) 0.017f else 0.021f, lower, key)
        if (sleeve == 0) cap(pen, wx - (wx - ex) * 0.08f, wy - (wy - ey) * 0.08f, 0.024f, wx, wy, 0.024f, Col.shade(top, 0.8f), key)   // cuff
        val hx0 = wx + (wx - ex) * 0.2f; val hy0 = wy + (wy - ey) * 0.2f
        ball(pen, sh.clear().ellipse(X(hx0), Y(hy0), R(0.021f), R(0.029f), atan2(wy - ey, wx - ex) - PI.toFloat() / 2), skin, key, X(hx0), Y(hy0), R(0.028f))
    }

    private fun skirt(pen: Pen, c: Int, c2: Int, key: Int) {
        val J = j; val lc = cos(pose.lean)
        val wy = J.pY - 0.1f; val wx = J.pX + sin(pose.lean) * 0.1f
        val flare = 1f + (abs(spinRate) * 0.012f).coerceAtMost(0.7f)
        val hemY = J.pY + 0.2f - (flare - 1) * 0.07f
        val hemW = 0.13f * flare; val sw0 = skirt
        val s = sh.clear()
        s.add(X(wx - 0.062f * lc), Y(wy))
        s.add(X(wx + 0.062f * lc), Y(wy))
        s.quad(X(J.pX + 0.11f + sw0 * 0.3f), Y(J.pY + 0.05f), X(J.pX + hemW + sw0), Y(hemY + 0.012f))
        // Hem with soft folds.
        val folds = 5
        for (f in 1..folds) {
            val t = f.toFloat() / folds; val hx0 = lerp(J.pX + hemW + sw0, J.pX - hemW + sw0, t)
            s.add(X(hx0), Y(hemY + (if (f % 2 == 0) 0.012f else -0.004f) + 0.01f * sin(tNow * 6 + f)))
        }
        s.quad(X(J.pX - 0.11f + sw0 * 0.3f), Y(J.pY + 0.05f), X(wx - 0.062f * lc), Y(wy))
        part(pen, s, c, key)
        // Fold shading lines.
        for (f in 0..2) {
            val t = (f + 1) / 4f; val tx = lerp(wx - 0.04f, wx + 0.04f, t); val bx = lerp(J.pX - hemW, J.pX + hemW, t) + sw0
            pen.poly(sh.clear().capsule(X(tx), Y(wy + 0.03f), R(0.003f), X(bx), Y(hemY), R(0.009f)).x, sh.y, sh.n, fl.solid(Col.alpha(Col.shade(c2, 0.7f), 0.35f)))
        }
    }

    private fun sequins(pen: Pen, key: Int, rim: Int) {
        val J = j
        for (i in 0 until 9) {
            val u = ((i * 37) % 9) / 8f - 0.5f; val v = ((i * 53) % 7) / 6f
            val px0 = J.pX + u * 0.16f * (0.6f + v * 0.8f) + skirt * v; val py0 = J.pY - 0.06f + v * 0.24f
            val tw = (0.5f + 0.5f * sin(tNow * (5f + i) + i * 2.1f)).pow(6f)
            if (tw < 0.05f) continue
            val c = if (i % 2 == 0) key else rim
            pen.oval(X(px0), Y(py0), R(0.012f) * tw, R(0.012f) * tw, fl.radial(X(px0), Y(py0), R(0.014f), Col.alpha(Col.mix(c, 0xFFFFFFFF.toInt(), 0.6f), tw), Col.alpha(c, 0f), add = true))
        }
    }

    private fun backHair(pen: Pen, hair: Int) {
        val pony = look.hairStyle == 1
        if (!hairInit) return
        // A tapered ribbon around the chain.
        val s = sh.clear()
        val w0 = if (pony) 0.03f else 0.074f; val w1 = if (pony) 0.012f else 0.05f
        for (i in 0 until hairN) { val t = i.toFloat() / (hairN - 1); val w = lerp(w0, w1, t); s.add(X(hx[i] - w), Y(hy[i])) }
        for (i in hairN - 1 downTo 0) { val t = i.toFloat() / (hairN - 1); val w = lerp(w0, w1, t); s.add(X(hx[i] + w), Y(hy[i] + (if (i == hairN - 1) 0.02f else 0f))) }
        part(pen, s, hair, hair)
        if (pony) pen.poly(sh.clear().ellipse(X(hx[0]), Y(hy[0]), R(0.02f), R(0.016f)).x, sh.y, sh.n, fl.solid(Col.shade(hair, 0.6f)))
    }

    private fun frontHair(pen: Pen, hair: Int) {
        val rx = 0.056f * k.coerceAtLeast(0.75f); val ry = 0.069f
        val c = cos(j.hRot); val sn = sin(j.hRot)
        fun P(u: Float, v: Float) = sh.add(X(j.hX + u * c - v * sn), Y(j.hY + u * sn + v * c))
        val s = sh.clear()
        if (back) {
            for (i in 0..20) { val a = PI.toFloat() * (0.92f + 1.16f * i / 20); P(rx * 1.07f * cos(a), ry * 1.06f * sin(a)) }
            P(rx * 0.85f, ry * 0.75f); P(-rx * 0.85f, ry * 0.75f)
        } else if (!look.female) {
            val quiff = look.hairStyle == 1
            for (i in 0..18) {
                val a = PI.toFloat() * (1.03f + 0.94f * i / 18)
                val bulge = if (quiff) 1f + 0.3f * exp(-((a - 4.5f) * (a - 4.5f)) * 2.5f) else 1.08f
                P(rx * 1.12f * cos(a), ry * 1.1f * sin(a) * bulge - ry * 0.04f)
            }
            // Sideburn, hairline with a soft wave, sideburn.
            P(rx * 1.02f, ry * 0.05f); P(rx * 0.9f, -ry * 0.22f); P(rx * 0.5f, -ry * 0.42f); P(rx * 0.1f, -ry * 0.46f); P(-rx * 0.4f, -ry * 0.4f); P(-rx * 0.88f, -ry * 0.24f); P(-rx * 1.02f, ry * 0.05f)
        } else {
            val pony = look.hairStyle == 1
            for (i in 0..20) { val a = PI.toFloat() * ((if (pony) 0.98f else 0.88f) + (if (pony) 1.04f else 1.24f) * i / 20); P(rx * 1.1f * cos(a), ry * 1.08f * sin(a)) }
            if (pony) { P(rx * 0.9f, -ry * 0.3f); P(rx * 0.2f, -ry * 0.62f); P(-rx * 0.6f, -ry * 0.5f); P(-rx * 0.95f, -ry * 0.25f) }
            else { P(rx * 0.82f, ry * 0.7f); P(rx * 0.7f, -ry * 0.1f); P(rx * 0.25f, -ry * 0.6f); P(-rx * 0.4f, -ry * 0.48f); P(-rx * 0.72f, -ry * 0.05f); P(-rx * 0.86f, ry * 0.7f) }
        }
        part(pen, s, hair, hair)
        if (!back) {   // a sheen on the hair
            val hs = sh.clear().ellipse(X(j.hX - rx * 0.3f * c), Y(j.hY - ry * 0.72f), R(0.026f) * k, R(0.009f), j.hRot - 0.3f)
            pen.poly(hs.x, hs.y, hs.n, fl.solid(Col.alpha(0xFFFFFFFF.toInt(), 0.14f * dim)))
        }
    }
}

/**
 * The show: a lit stage and its dancers. kind: 0 solo man, 1 solo woman, 2 couple, 3 group.
 * Call [frame] each frame with seconds since start, then draw back stage, dancers, then front light.
 */
class Show(val kind: Int, seed: Long) {
    val r = Rnd(seed)
    val bpm = 108f + r.int(18)
    val dancers = ArrayList<Dancer>()
    private val moves = IntArray(64); private val spins = BooleanArray(64)
    private val couple = IntArray(64)
    private var w = 0f; private var h = 0f
    var beat = 0f; private set
    private var lastT = -1f
    // Light palette per phrase.
    private val hues = FloatArray(64)
    private val pa = Pose(); private val pb = Pose()

    init {
        for (i in moves.indices) {
            var m = Moves.SOLO[r.int(Moves.SOLO.size)]; if (i > 0 && m == moves[i - 1]) m = Moves.SOLO[(Moves.SOLO.indexOf(m) + 1) % Moves.SOLO.size]
            moves[i] = m; spins[i] = r.next() < 0.45f; couple[i] = if (i % 3 == 2) 1 else if (r.next() < 0.5f) 2 else 0
            hues[i] = r.next()
        }
        when (kind) {
            0 -> dancers.add(Dancer(Look.random(r, false), 0f, 0f, 0f, 1f, 0f))
            1 -> dancers.add(Dancer(Look.random(r, true), 0f, 0f, 0f, 1f, 0f))
            2 -> { dancers.add(Dancer(Look.random(r, false), 0f, 0f, 0f, 1f, 0f)); dancers.add(Dancer(Look.random(r, true), 0f, 0f, 0f, 1f, 0f)) }
            else -> {
                val n = 3 + r.int(2)
                // Back row first so the front row draws over it.
                val backs = n - 2; val firstFemale = r.next() < 0.5f
                for (b in 0 until backs) dancers.add(Dancer(Look.random(r, r.next() < 0.5f), 0f, 0f, 0f, 0.62f, 0.05f * (b + 1)))
                dancers.add(Dancer(Look.random(r, firstFemale), 0f, 0f, 0f, 1f, 0f)); dancers.add(Dancer(Look.random(r, !firstFemale), 0f, 0f, 0f, 1f, 0.03f))
            }
        }
    }

    fun layout(width: Float, height: Float) {
        w = width; h = height
        val portrait = h > w
        val floorY = h * (if (portrait) 0.79f else 0.86f)
        when (kind) {
            0, 1 -> { val d = dancers[0]; d.size = min(h * 0.4f, w * 0.9f); d.x = w / 2; d.floor = floorY }
            2 -> { val s = min(h * 0.37f, w * 0.72f); dancers[0].apply { size = s; x = w / 2 - s * 0.29f; floor = floorY }; dancers[1].apply { size = s * 0.95f; x = w / 2 + s * 0.29f; floor = floorY } }
            else -> {
                val s = min(h * 0.32f, w * 0.58f); val backs = dancers.size - 2
                for (b in 0 until backs) {
                    val xs = if (backs == 1) floatArrayOf(0f) else floatArrayOf(-0.62f, 0.62f)
                    dancers[b].apply { size = s * 0.84f; x = w / 2 + xs[b] * s; floor = floorY - s * 0.09f }
                }
                val gap = if (backs == 1) 0.38f else 0.26f
                dancers[backs].apply { size = s; x = w / 2 - s * gap; floor = floorY }
                dancers[backs + 1].apply { size = s; x = w / 2 + s * gap; floor = floorY }
            }
        }
    }

    val floorY get() = if (dancers.isEmpty()) h * 0.8f else dancers.last().floor

    /** Advance to time [t] seconds. */
    fun frame(t: Float) {
        val dt = if (lastT < 0) 0.016f else (t - lastT).coerceIn(0f, 0.05f); lastT = t
        beat = t * bpm / 60f
        for (d in dancers) { d.time(t); poseOf(d, beat - d.delay); d.solve(dt) }
        if (kind == 2) joinHands()
    }

    private fun poseOf(d: Dancer, b: Float) {
        val sway = if (d.look.female) 1.5f else 0.85f
        val ph = ((floor(b / 8).toInt() % moves.size) + moves.size) % moves.size; val q = b - floor(b / 8) * 8
        if (kind == 2) {
            val lead = d === dancers[0]
            Moves.couple(couple[ph], b, lead, sway, pa)
            val prev = (ph + moves.size - 1) % moves.size
            d.blendT = 1f
            if (q < 0.5f && couple[prev] != couple[ph]) { Moves.couple(couple[prev], b, lead, sway, pb); d.pose.mix(pb, pa, smooth(0f, 0.5f, q)) } else d.pose.set(pa)
            return
        }
        val m = if (spins[ph] && q >= 6f) Moves.SPIN else moves[ph]
        Moves.pose(m, b, sway, pa)
        // Blend into each new move over half a beat.
        val prevM = if (q < 0.5f) { val pp = (ph + moves.size - 1) % moves.size; if (spins[pp]) Moves.SPIN else moves[pp] } else if (spins[ph] && q in 6f..6.5f) moves[ph] else -1
        if (prevM >= 0 && prevM != m) {
            Moves.pose(prevM, b, sway, pb); if (prevM == Moves.SPIN) pb.yaw = 0f
            val tt = if (q < 0.5f) smooth(0f, 0.5f, q) else smooth(6f, 6.5f, q)
            if (pb.ikL != pa.ikL || pb.ikR != pa.ikR) { d.pose.set(pa); d.from.set(pb); d.blendT = tt } else { d.pose.mix(pb, pa, tt); d.blendT = 1f }
        } else { d.pose.set(pa); d.blendT = 1f }
    }

    /** Couple: his right hand and her left hand meet between them (above her head when she twirls). */
    private fun joinHands() {
        val a = dancers[0]; val b = dancers[1]
        val ph = ((floor(beat / 8).toInt() % moves.size) + moves.size) % moves.size; val q = beat - floor(beat / 8) * 8
        val m = couple[ph]
        val raise = if (m == 2) smooth(3.2f, 3.8f, q) * (1 - smooth(6f, 6.6f, q)) else 0f
        // Join point in screen px.
        val ax = a.x + (a.pose.px + 0.1f) * a.size; val bx = b.x + (b.pose.px - 0.1f) * b.size
        val prevM = couple[(ph + moves.size - 1) % moves.size]
        val lowOf = { mm: Int -> if (mm == 1) -0.47f else -0.66f }
        val low = lerp(lowOf(prevM), lowOf(m), smooth(0f, 0.6f, q))
        val jx = lerp((ax + bx) / 2, b.x + b.pose.px * b.size, raise)
        val jy = lerp(a.floor + low * a.size, b.floor - 1.1f * b.size, raise)
        for ((d, right) in listOf(a to true, b to false)) {
            val lx = (jx - d.x) / d.size; val ly = (jy - d.floor) / d.size
            val p = d.pose
            // Hand target relative to the chest.
            d.solve(0f)
            if (right) { p.ikR = true; p.tRx = lx - d.j.cX; p.tRy = ly - d.j.cY } else { p.ikL = true; p.tLx = lx - d.j.cX; p.tLy = ly - d.j.cY }
            d.solve(0f)
        }
    }

    /** Current stage light colours. */
    fun key(): Int { val ph = ((floor(beat / 8).toInt()) % hues.size + hues.size) % hues.size; return Col.hue(hues[ph], 0.75f) }
    fun rim(): Int { val ph = ((floor(beat / 8).toInt()) % hues.size + hues.size) % hues.size; return Col.hue(hues[ph] + 0.42f, 0.8f) }

    // Stage ----------------------------------------------------------------------------------------------
    private val fl = Fill(); private val sh = Shape(16)

    /** Everything behind the dancers: backdrop, LED wall, truss, beams, floor and light pools. */
    fun drawBack(pen: Pen) {
        val key = key(); val rim = rim(); val bt = beat; val pulse = bump(bt)
        val fy = floorY
        pen.rect(0f, 0f, w, h, fl.linear(0f, 0f, 0f, h, 0xFF07060D.toInt(), 0xFF020205.toInt()))
        // LED wall: soft cells with a travelling pattern in the stage colours.
        val top = h * 0.16f; val bottom = fy - h * 0.03f
        val cols = 16; val cw = w / cols; val rows = max(6, ((bottom - top) / cw).toInt()); val rh = (bottom - top) / rows
        val pat = (floor(bt / 8).toInt() and 3)
        for (rr in 0 until rows) for (cc in 0 until cols) {
            val u = cc / (cols - 1f) - 0.5f; val v = rr / (rows - 1f)
            val f = when (pat) {
                0 -> 0.5f + 0.5f * sin(u * 9f + v * 4f - bt * 1.6f)
                1 -> 0.5f + 0.5f * sin(hypot(u * 1.6f, v - 0.5f) * 14f - bt * 3.14f)
                2 -> if (((cc + rr + floor(bt).toInt()) % 4) == 0) 1f else 0.15f
                else -> (0.5f + 0.5f * sin(v * 10f + bt * 3.14f)) * (0.5f + 0.5f * cos(u * 6f))
            }
            val c = Col.mix(key, rim, (u + 0.5f))
            val a = (0.035f + 0.16f * f * (0.6f + 0.4f * pulse)) * (0.4f + 0.6f * v)
            val cxp = (cc + 0.5f) * cw; val cyp = top + (rr + 0.5f) * rh
            pen.rect(cxp - cw * 0.34f, cyp - rh * 0.34f, cxp + cw * 0.34f, cyp + rh * 0.34f, fl.solid(Col.alpha(c, a), add = true))
        }
        // Fade the wall into the dark at its top and bottom.
        pen.rect(0f, top - 2, w, top + rh * 2.5f, fl.linear(0f, top, 0f, top + rh * 2.5f, 0xFF07060D.toInt(), 0x0007060D))
        pen.rect(0f, bottom - rh * 2, w, fy, fl.linear(0f, bottom - rh * 2, 0f, fy, 0x00030306, 0xEE030306.toInt()))
        // Floor.
        pen.rect(0f, fy, w, h, fl.linear(0f, fy, 0f, h, 0xFF0C0B14.toInt(), 0xFF020204.toInt()))
        pen.rect(0f, fy - 1, w, fy + 2, fl.linear(0f, 0f, w, 0f, Col.alpha(key, 0.25f), Col.alpha(rim, 0.25f), add = true))
        // Beams from the truss, crossing the stage, with pools where they land.
        val n = 6
        for (i in 0 until n) {
            val sx = w * (0.08f + 0.84f * i / (n - 1)); val sy = h * 0.1f
            val sweep = 0.5f * sin(bt * PI.toFloat() / 4 + i * 1.3f) + (if (i < n / 2) 0.25f else -0.25f)
            val ex = sx + (fy - sy) * sweep; val ey = fy
            val c = if (i % 2 == 0) key else rim
            val bw = w * 0.07f; val a = 0.16f + 0.16f * pulse
            sh.clear(); sh.add(sx - w * 0.006f, sy); sh.add(sx + w * 0.006f, sy); sh.add(ex + bw, ey); sh.add(ex - bw, ey)
            pen.poly(sh.x, sh.y, sh.n, fl.linear(sx, sy, ex, ey, Col.alpha(c, a), Col.alpha(c, 0.02f), add = true))
            pen.oval(ex, ey, bw * 1.6f, bw * 0.35f, fl.radial(ex, ey, bw * 1.6f, Col.alpha(c, 0.35f + 0.25f * pulse), Col.alpha(c, 0f), add = true))
            // Lamp.
            pen.oval(sx, sy, w * 0.022f, w * 0.022f, fl.radial(sx, sy, w * 0.03f, Col.alpha(Col.mix(c, 0xFFFFFFFF.toInt(), 0.6f), 0.95f), Col.alpha(c, 0f), add = true))
        }
        // Truss.
        pen.rect(0f, h * 0.1f - w * 0.012f, w, h * 0.1f - w * 0.004f, fl.solid(0xFF16151E.toInt()))
        // Key pool under the dancers.
        val cx = w / 2
        pen.oval(cx, fy, w * 0.48f, h * 0.045f, fl.radial(cx, fy, w * 0.48f, Col.alpha(Col.mix(key, 0xFFFFFFFF.toInt(), 0.5f), 0.32f + 0.1f * pulse), 0x00000000, add = true))
    }

    /** Soft shadow on the floor under each dancer. */
    fun drawShadows(pen: Pen) {
        for (d in dancers) {
            val px = d.x + d.pose.px * d.size
            pen.oval(px, d.floor + d.size * 0.008f, d.size * 0.2f, d.size * 0.03f, fl.radial(px, d.floor, d.size * 0.2f, 0x99000000.toInt(), 0x00000000))
        }
    }

    /** Light in front of the dancers: haze, dust in the beams, a flash on the beat. */
    fun drawFront(pen: Pen) {
        val key = key(); val rim = rim(); val bt = beat; val pulse = bump(bt)
        for (i in 0 until 3) {
            val hx0 = w * (0.2f + 0.3f * i) + w * 0.1f * sin(bt * 0.3f + i); val hy0 = h * (0.55f + 0.08f * sin(bt * 0.2f + i * 2))
            pen.oval(hx0, hy0, w * 0.5f, h * 0.18f, fl.radial(hx0, hy0, w * 0.5f, Col.alpha(if (i == 1) rim else key, 0.07f), 0x00000000, add = true))
        }
        // Dust: tiny specks drifting through the light.
        for (i in 0 until 46) {
            val sx = fract(i * 0.6180339f + bt * 0.007f * (1 + i % 3)) * w
            val sy = h * 0.14f + fract(i * 0.4142f + bt * 0.012f) * (floorY - h * 0.16f)
            val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(bt * 2 + i))
            val rr = w * (0.0016f + 0.0012f * (i % 3))
            pen.oval(sx, sy, rr, rr, fl.solid(Col.alpha(Col.mix(0xFFFFFFFF.toInt(), if (i % 2 == 0) key else rim, 0.4f), 0.35f * tw), add = true))
        }
        // Beat flash from the top.
        pen.rect(0f, 0f, w, h * 0.5f, fl.linear(0f, 0f, 0f, h * 0.5f, Col.alpha(key, 0.1f * pulse), 0x00000000, add = true))
    }
}
