package me.khanamir.lifeos.feed

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The cast that lives in Control Center. Characters are built mix-and-match (24 body shapes × colours × 7 eye
 * styles × 6 mouths) and any of them can play any of 20+ behaviours, in many places: over cards and icons, from every
 * screen edge, hanging from the top, along a card's edge, out in the open. The director remembers what it showed
 * recently and avoids repeating bodies, behaviours and spots. Up to five on stage.
 * Two layers share one director: the back layer is under the cards (so they truly peek from behind), the front
 * layer is over everything but never takes touches. Tap one and it jumps; scroll and the peekers duck.
 */
class CritterDirector(ctx: Context) {
    val dp = ctx.resources.displayMetrics.density
    var w = 0f; var h = 0f
    var anchors: () -> List<View> = { emptyList() }
    var origin: View? = null
    private val rnd = Random(SystemClock.uptimeMillis())
    val actors = ArrayList<Actor>()
    val sparks = ArrayList<FloatArray>()
    private var nextAt = 0f; private var clock = 0f; private var welcomed = false; private var lastStartle = 0f
    private val recentBodies = ArrayDeque<Int>(); private val recentActs = ArrayDeque<Int>(); private val recentSpots = ArrayDeque<Int>()

    companion object {
        const val BODIES = 24
        val COLORS = intArrayOf(0xFF2FB070.toInt(), 0xFFF48FB1.toInt(), 0xFFF26B3A.toInt(), 0xFFF7C531.toInt(), 0xFF8B72DA.toInt(), 0xFF2F86DE.toInt(),
            0xFFF2E8D5.toInt(), 0xFF7FD3F0.toInt(), 0xFF1F9E8F.toInt(), 0xFFE84A5F.toInt(), 0xFF233A8B.toInt(), 0xFFB6E36A.toInt())
    }

    /** A character's look: body shape, colours, eyes and mouth. */
    class Look(val body: Int, val color: Int, val accent: Int, val eyes: Int, val mouth: Int, val size: Float)

    inner class Actor(val look: Look, var front: Boolean, val dur: Float, val script: Actor.(Float) -> Unit) {
        var t = 0f; var x = 0f; var y = 0f; var rot = 0f; var sx = 1f; var sy = 1f; var alpha = 1f
        var clipBottom = Float.NaN; var clipTop = Float.NaN
        var lookX = Float.NaN; var lookY = 0f
        var sleepy = false; var wide = false; var flip = false
        var boing = -1f
        var zzz = false; var bubble: String? = null; var heart = 0f; var hand = false; var sweat = false
        val s get() = look.size * dp
        val done get() = t >= dur && boing < 0f
    }

    fun reset() { actors.clear(); sparks.clear(); nextAt = 0.35f; clock = 0f; welcomed = false }

    fun tick(dt: Float) {
        if (w <= 0) return
        clock += dt
        if (!welcomed && clock > 0.2f) { welcomed = true; welcome() }
        if (clock >= nextAt && actors.size < 5) { pickScene(); nextAt = clock + 0.4f + rnd.nextFloat() * 1.0f }
        actors.forEach { a ->
            a.t += dt
            if (a.boing >= 0f) { a.boing += dt; a.y -= dt * dp * 900 * (1f - a.boing * 1.6f).coerceAtLeast(-1f); a.rot += dt * 540; a.alpha = (1f - a.boing / 0.7f).coerceIn(0f, 1f); a.wide = true; a.clipBottom = Float.NaN; a.clipTop = Float.NaN; a.bubble = null; if (a.boing > 0.7f) { a.boing = -1f; a.t = a.dur } }
            else a.script(a, a.t)
        }
        actors.removeAll { it.done }
        sparks.forEach { it[0] += it[2] * dt; it[1] += it[3] * dt; it[3] += 270 * dp * dt; it[4] -= dt }
        sparks.removeAll { it[4] <= 0 }
    }

    fun touch(x: Float, y: Float) {
        actors.filter { it.boing < 0 && abs(it.x - x) < it.s * 0.8f && abs(it.y - y) < it.s * 0.8f }.forEach { a ->
            a.boing = 0f; a.front = true
            repeat(12) { val ang = rnd.nextFloat() * 2 * PI.toFloat(); val v = dp * (120 + rnd.nextFloat() * 220)
                sparks.add(floatArrayOf(a.x, a.y, cos(ang) * v, sin(ang) * v - dp * 150, 0.6f + rnd.nextFloat() * 0.3f, rnd.nextFloat() * 360f)) }
        }
    }

    fun startle() {
        if (clock - lastStartle < 0.6f) return
        lastStartle = clock
        actors.forEach { a -> if (a.t < a.dur - 0.35f && !a.front) { a.wide = true; a.t = a.dur - 0.35f } }
    }

    // ---- Casting ----------------------------------------------------------------------------
    private fun r01() = rnd.nextFloat()
    private fun <T> pick(l: List<T>) = l[rnd.nextInt(l.size)]
    private fun avoid(q: ArrayDeque<Int>, n: Int, keep: Int, filter: (Int) -> Boolean = { true }): Int {
        val opts = (0 until n).filter { it !in q && filter(it) }.ifEmpty { (0 until n).filter(filter) }
        val v = opts[rnd.nextInt(opts.size)]; q.addLast(v); while (q.size > keep) q.removeFirst(); return v
    }
    /** A fresh character: a body not seen lately, random colours, eyes and mouth. */
    private fun cast(sizeScale: Float = 1f): Look {
        val b = avoid(recentBodies, BODIES, 10)
        val col = COLORS[rnd.nextInt(COLORS.size)]; var acc = COLORS[rnd.nextInt(COLORS.size)]; if (acc == col) acc = COLORS[(COLORS.indexOf(col) + 3) % COLORS.size]
        val eyes = if (b == 3) 0 else rnd.nextInt(7)
        return Look(b, col, acc, eyes, rnd.nextInt(6), (42f + r01() * 22f) * sizeScale)
    }

    private fun cards() = anchors().filter { it.isShown && it.width > 0 && it.height > 0 }
    private fun rectOf(v: View): RectF {
        val a = IntArray(2); val b = IntArray(2); v.getLocationInWindow(a); (origin ?: return RectF()).getLocationInWindow(b)
        return RectF((a[0] - b[0]).toFloat(), (a[1] - b[1]).toFloat(), (a[0] - b[0] + v.width).toFloat(), (a[1] - b[1] + v.height).toFloat())
    }
    private fun backOut(x: Float): Float { val c = 1.7f; val y = x - 1; return 1 + (c + 1) * y * y * y + c * y * y }
    private fun env(t: Float, dur: Float, inT: Float = 0.32f, outT: Float = 0.28f) = when {
        t < inT -> backOut((t / inT).coerceIn(0f, 1f)); t > dur - outT -> { val k = ((t - (dur - outT)) / outT).coerceIn(0f, 1f); 1f - k * k }; else -> 1f }
    private fun lookAround(a: Actor, t: Float, speed: Float = 1f) { a.lookX = sin(t * 2.3f * speed + a.look.body) * 0.8f; a.lookY = sin(t * 1.3f * speed) * 0.3f }
    private fun add(look: Look, front: Boolean, dur: Float, script: Actor.(Float) -> Unit) = Actor(look, front, dur, script).also { actors.add(it) }
    private fun openY() = h * (0.12f + r01() * 0.82f)
    private fun openX(s: Float) = s + r01() * (w - 2 * s)

    // ---- Scenes ------------------------------------------------------------------------------
    private val solo: List<() -> Unit> = listOf(
        { peekOverCard(cast()) }, { peekSide(cast(), r01() < 0.5f, openY()) }, { hangFromTop(cast()) }, { peekBottom(cast()) },
        { fadeIn(cast()) }, { hop(cast(), openY(), r01() < 0.5f) }, { walk(cast(), openY(), r01() < 0.5f) }, { roll(cast(0.8f)) },
        { cardWalk(cast(0.85f)) }, { climbCard(cast(0.8f)) }, { balloon(cast()) }, { drop(cast()) },
        { think(cast()) }, { sleep(cast()) }, { dance(cast()) }, { spin(cast()) }, { wave(cast()) }, { sneeze(cast()) },
    )
    private val group: List<() -> Unit> = listOf({ meet() }, { chase() }, { hideAndSeek() }, { conga() })

    private fun pickScene() {
        if (r01() < 0.2f) { avoid(recentActs, 100, 3, { it >= 50 && it < 50 + group.size }).let { group[it - 50]() }; return }
        val i = avoid(recentActs, solo.size, 6); solo[i]()
    }

    /** Peek from behind a card or icon: rise over its top edge, look around, duck back. */
    private fun peekOverCard(l: Look): Actor? {
        val c = cards().takeIf { it.isNotEmpty() } ?: return peekBottom(l)
        val v = pick(c); val fx = 0.12f + r01() * 0.76f; val dur = 2.1f + r01() * 1.8f
        val curious = r01() < 0.4f
        return add(l, false, dur) { t ->
            val rc = rectOf(v); val e = env(t, dur)
            x = rc.left + rc.width() * fx; y = rc.top + s * 0.6f - e * s * (if (curious) 0.95f else 0.65f); clipBottom = rc.top + dp
            rot = sin(t * 2f) * 7f; lookAround(this, t); if (curious && t > dur * 0.4f) bubble = "?"
        }
    }
    private fun peekBottom(l: Look): Actor { val px = openX(l.size * dp); val dur = 2f + r01() * 1.4f
        return add(l, false, dur) { t -> val e = env(t, dur); x = px; y = h + s * 0.6f - e * s * 0.95f; rot = sin(t * 2.4f) * 6f; lookAround(this, t) } }
    private fun peekSide(l: Look, left: Boolean, py: Float, dur0: Float = 0f, look: Float = Float.NaN): Actor {
        val dur = if (dur0 > 0) dur0 else 2f + r01() * 1.5f
        return add(l, true, dur) { t -> val e = env(t, dur); x = if (left) -s * 0.7f + e * s * 0.95f else w + s * 0.7f - e * s * 0.95f; y = py
            rot = (if (left) 90f else -90f) + sin(t * 3f) * 10f; if (look.isNaN()) lookAround(this, t) else { lookX = look; lookY = 0f } }
    }
    /** Hangs upside down from the top edge, swinging. */
    private fun hangFromTop(l: Look) { val px = openX(l.size * dp); val dur = 2.6f + r01() * 1.4f
        add(l, true, dur) { t -> val e = env(t, dur); x = px + sin(t * 2.2f) * dp * 10; y = -s * 0.7f + e * s * 1.05f; rot = 180f + sin(t * 2.2f) * 14f; lookAround(this, t); lookY = -0.4f } }
    /** Fades up anywhere in the open, blinks, fades away. */
    private fun fadeIn(l: Look) { val px = openX(l.size * dp); val py = openY(); val dur = 1.8f + r01() * 1.6f
        add(l, true, dur) { t -> val e = env(t, dur, 0.25f, 0.35f); x = px; y = py; alpha = e.coerceIn(0f, 1f); sx = 0.6f + 0.4f * e; sy = sx; rot = (1f - e) * 90f; lookAround(this, t * 1.3f) } }

    private fun hop(l: Look, py: Float, ltr: Boolean, delay: Float = 0f, chaser: Boolean = false): Actor {
        val span = w + 2 * l.size * dp; val dur = 3.2f + r01() * 1.4f; val rate = 2.2f + r01() * 0.9f
        return add(l, true, dur + delay) { tt ->
            val t = (tt - delay).coerceAtLeast(0f); val p = (t / dur).coerceIn(0f, 1f)
            x = if (ltr) -s + p * span else w + s - p * span; flip = !ltr
            val hp = (t * rate) % 1f; val arc = 4 * hp * (1 - hp); y = py - arc * dp * 46
            val land = if (hp < 0.12f) 1f - hp / 0.12f else 0f
            sx = 1f + land * 0.25f - arc * 0.08f; sy = 1f - land * 0.25f + arc * 0.1f
            rot = (if (ltr) 1 else -1) * (hp - 0.5f) * 14f; lookX = if (ltr) 0.8f else -0.8f; lookY = -0.2f; wide = chaser
            alpha = if (tt < delay) 0f else 1f
        }
    }
    /** Waddles across: side-to-side tilt and a tiny bounce on each step. */
    private fun walk(l: Look, py: Float, ltr: Boolean, delay: Float = 0f, stopMid: Boolean = r01() < 0.35f): Actor {
        val span = w + 2 * l.size * dp; val dur = 5f + r01() * 2f
        return add(l, true, dur + delay) { tt ->
            val t = (tt - delay).coerceAtLeast(0f); var p = (t / dur).coerceIn(0f, 1f)
            val pause = stopMid && p in 0.42f..0.58f
            if (stopMid) p = if (p < 0.42f) p / 0.42f * 0.45f else if (p < 0.58f) 0.45f else 0.45f + (p - 0.58f) / 0.42f * 0.55f
            x = if (ltr) -s + p * span else w + s - p * span; flip = !ltr
            y = py - if (pause) 0f else abs(sin(t * 7f)) * dp * 4
            rot = if (pause) sin(t * 3f) * 4f else sin(t * 7f) * 8f
            if (pause) { lookX = sin(t * 4f); lookY = 0.3f; bubble = if (l.body % 2 == 0) "…" else "!" } else { lookX = if (ltr) 0.8f else -0.8f; lookY = 0f; bubble = null }
            alpha = if (tt < delay) 0f else 1f
        }
    }
    /** Rolls along the bottom like a wheel. */
    private fun roll(l: Look) { val ltr = r01() < 0.5f; val py = h - l.size * dp * 0.55f; val span = w + 2 * l.size * dp; val dur = 3.6f
        add(l, true, dur) { t -> val p = t / dur; x = if (ltr) -s + p * span else w + s - p * span; y = py; rot = (if (ltr) 1 else -1) * p * span / (s * 0.5f) * 57.3f; wide = true } }
    /** Walks along the top edge of a card like a tightrope. */
    private fun cardWalk(l: Look) {
        val c = cards().filter { it.width > w * 0.3f }.takeIf { it.isNotEmpty() } ?: return walk(l, openY(), true).let {}
        val v = pick(c); val ltr = r01() < 0.5f; val dur = 4.5f + r01() * 1.5f
        add(l, true, dur) { t -> val rc = rectOf(v); val p = t / dur
            x = if (ltr) rc.left + p * rc.width() else rc.right - p * rc.width(); flip = !ltr
            y = rc.top - s * 0.48f - abs(sin(t * 7f)) * dp * 3; rot = sin(t * 7f) * 9f
            alpha = env(t, dur, 0.3f, 0.3f).coerceIn(0f, 1f); lookX = if (ltr) 0.8f else -0.8f; sweat = p in 0.4f..0.6f }
    }
    /** Climbs up the side of a card, then slides back down. */
    private fun climbCard(l: Look) {
        val c = cards().filter { it.height > l.size * dp }.takeIf { it.isNotEmpty() } ?: return peekSide(l, true, openY()).let {}
        val v = pick(c); val left = r01() < 0.5f; val dur = 3.4f
        add(l, false, dur) { t -> val rc = rectOf(v)
            val p = if (t < dur * 0.6f) t / (dur * 0.6f) else 1f - (t - dur * 0.6f) / (dur * 0.4f)
            x = if (left) rc.left - s * 0.1f else rc.right + s * 0.1f; y = rc.bottom - p * rc.height() * 0.8f
            rot = if (left) -90f + sin(t * 9f) * 6f else 90f + sin(t * 9f) * 6f; lookY = -0.6f; lookX = 0f; wide = t > dur * 0.6f }
    }
    private fun balloon(l: Look) { val x0 = w * (0.15f + r01() * 0.7f); val dur = 6f
        add(l, true, dur) { t -> val p = t / dur; x = x0 + sin(t * 1.6f) * dp * 28; y = h + s - p * (h + 2 * s); rot = sin(t * 1.6f) * 14f; lookX = sin(t * 0.8f) * 0.6f; lookY = -0.5f } }
    /** Drops from the top, bounces twice, looks dizzy, scoots off. */
    private fun drop(l: Look) { val px = openX(l.size * dp); val floor = h * (0.45f + r01() * 0.45f); val dur = 3.4f
        add(l, true, dur) { t ->
            x = px
            when {
                t < 0.55f -> { val k = t / 0.55f; y = -s + k * k * (floor + s); sy = 1.15f; sx = 0.9f }
                t < 1.3f -> { val k = (t - 0.55f) / 0.75f; y = floor - sin(k * PI.toFloat()) * dp * 40 * (1f - k * 0.5f); val sq = if (k < 0.1f) 1f - k * 10f else 0f; sx = 1f + sq * 0.35f; sy = 1f - sq * 0.3f }
                t < 2.4f -> { y = floor; sx = 1f; sy = 1f; rot = sin(t * 14f) * 10f; lookX = sin(t * 9f); lookY = cos(t * 9f) * 0.5f; bubble = "@" }
                else -> { bubble = null; val k = (t - 2.4f) / 1f; x = px + k * k * (w); y = floor; rot = 12f; lookX = 1f }
            }
        }
    }
    /** Stands still with a thought bubble that changes. */
    private fun think(l: Look) { val c = cards(); val onCard = c.isNotEmpty() && r01() < 0.5f; val v = if (onCard) pick(c) else null
        val px = openX(l.size * dp); val py = openY(); val dur = 3.6f; val thoughts = listOf("…", "?", "!", "♪", "zz", "☁")
        val a = pick(thoughts); val b = pick(thoughts)
        add(l, onCard.not(), dur) { t -> val e = env(t, dur)
            if (v != null) { val rc = rectOf(v); x = rc.left + rc.width() * 0.7f; y = rc.top + s * 0.6f - e * s * 0.8f; clipBottom = rc.top + dp } else { x = px; y = py; alpha = e.coerceIn(0f, 1f) }
            rot = sin(t * 1.2f) * 5f; lookX = 0.5f; lookY = -0.6f; bubble = if (t < 0.5f) null else if (t < dur / 2) a else b }
    }
    private fun sleep(l: Look) { val px = openX(l.size * dp); val dur = 5f
        add(l, false, dur) { t -> x = px
            when { t < 0.5f -> { y = h + s * 0.6f - backOut(t / 0.5f) * s * 0.85f; sleepy = true }
                t < 3.6f -> { y = h - s * 0.25f + sin(t * 2f) * dp * 2; sleepy = true; zzz = true; rot = sin(t * 1.2f) * 4f; sx = 1f + sin(t * 2f) * 0.04f; sy = 2f - sx }
                t < 4.1f -> { sleepy = false; zzz = false; wide = true; bubble = "!"; y = h - s * 0.25f - abs(sin((t - 3.6f) * 20f)) * dp * 6 }
                else -> { bubble = null; val k = (t - 4.1f) / 0.9f; y = h - s * 0.25f + k * k * s * 1.6f } } }
    }
    /** Dances: side-to-side sway with squash on each beat, music notes floating. */
    private fun dance(l: Look) { val px = openX(l.size * dp); val py = h * (0.55f + r01() * 0.38f); val dur = 4.4f; val bpm = 2.0f + r01()
        add(l, true, dur) { t -> val e = env(t, dur, 0.3f, 0.3f); x = px + sin(t * PI.toFloat() * bpm) * dp * 14; y = py - abs(sin(t * PI.toFloat() * bpm)) * dp * 16
            rot = sin(t * PI.toFloat() * bpm) * 16f; val b = abs(cos(t * PI.toFloat() * bpm)); sx = 1f + b * 0.12f; sy = 1f - b * 0.1f; alpha = e.coerceIn(0f, 1f)
            lookX = sin(t * PI.toFloat() * bpm); bubble = if ((t * bpm).toInt() % 2 == 0) "♪" else "♫"; hand = true } }
    private fun spin(l: Look) { val px = openX(l.size * dp); val py = openY(); val dur = 2.6f
        add(l, true, dur) { t -> val e = env(t, dur); x = px; y = py; sx = e; sy = e; rot = t * 600f * (1f - t / dur); lookX = 0f; wide = true } }
    /** Peeks in from a side and waves hello. */
    private fun wave(l: Look) { val left = r01() < 0.5f; val py = openY(); val dur = 3f
        add(l, true, dur) { t -> val e = env(t, dur); x = if (left) -s * 0.6f + e * s * 1.1f else w + s * 0.6f - e * s * 1.1f; y = py
            rot = (if (left) 20f else -20f) + sin(t * 8f) * 6f; hand = true; lookX = if (left) 0.6f else -0.6f; lookY = 0f } }
    private fun sneeze(l: Look) { val px = openX(l.size * dp); val py = openY(); val dur = 2.8f
        add(l, true, dur) { t -> val e = env(t, dur, 0.25f, 0.3f); x = px; y = py; alpha = e.coerceIn(0f, 1f)
            when { t < 1.2f -> { sy = 1f + (t / 1.2f) * 0.15f; sx = 1f - (t / 1.2f) * 0.08f; sleepy = true; lookY = -0.5f }
                t < 1.45f -> { sy = 0.75f; sx = 1.25f; sleepy = false; wide = true; x = px + sin(t * 80f) * dp * 3; bubble = "!" }
                else -> { sx = 1f; sy = 1f; wide = false; bubble = null; rot = sin(t * 3f) * 5f } } }
    }

    // ---- Group scenes -------------------------------------------------------------------------
    /** Two walk toward each other, meet, a heart pops, they walk off. */
    private fun meet() { val py = h * (0.5f + r01() * 0.4f); val a = cast(); val b = cast(); val dur = 5.5f
        for (side in listOf(-1, 1)) add(if (side < 0) a else b, true, dur) { t ->
            val mid = w / 2 + side * s * 0.7f; val start = if (side < 0) -s else w + s
            x = when { t < 2f -> start + (mid - start) * (t / 2f); t < 3.4f -> mid; else -> mid + (start - mid) * ((t - 3.4f) / 2.1f) }
            flip = side > 0; y = py - (if (t in 2f..3.4f) 0f else abs(sin(t * 7f)) * dp * 4); rot = if (t in 2f..3.4f) -side * 8f else sin(t * 7f) * 8f
            lookX = if (t < 3.4f) -side.toFloat() else side.toFloat(); heart = if (t in 2.2f..3.4f && side < 0) (t - 2.2f) / 1.2f else 0f } }
    private fun chase() { val ltr = r01() < 0.5f; val py = h * (0.55f + r01() * 0.38f); walk(cast(0.85f), py, ltr, 0f, false).sweat = true; hop(cast(), py - dp * 4, ltr, 0.7f, chaser = true) }
    private fun hideAndSeek() { val px = w * (0.2f + r01() * 0.6f); val py = h * (0.6f + r01() * 0.3f)
        add(cast(0.8f), true, 2f) { t -> val e = env(t, 2f, 0.25f, 0.35f); x = px; y = py; alpha = e.coerceIn(0f, 1f); lookAround(this, t * 2) }
        val c = cards(); if (c.isEmpty()) return
        val v = pick(c); val fx = 0.2f + r01() * 0.6f
        add(cast(), false, 3.6f) { t -> val rc = rectOf(v); val tt = t - 0.6f; val e = if (tt < 0) 0f else env(tt, 3f)
            x = rc.left + rc.width() * fx; y = rc.top + s * 0.6f - e * s * 0.75f; clipBottom = rc.top + dp
            if (tt < 1.4f) { lookX = ((px - x) / w * 4f).coerceIn(-1f, 1f); lookY = 0.6f } else { lookX = sin(t * 6f); wide = true; bubble = "?" } } }
    private fun conga() { val ltr = r01() < 0.5f; val py = h * (0.5f + r01() * 0.42f); repeat(3) { i -> hop(cast(0.85f), py, ltr, i * 0.42f) } }
    private fun welcome() { val py = h * (0.3f + r01() * 0.3f); peekSide(cast(), true, py, 2.4f, look = 1f); peekSide(cast(), false, py + dp * 30, 2.4f, look = -1f) }
}

/** Draws the director's actors for one layer. The front layer also runs the clock. */
class CritterLayer(ctx: Context, private val director: CritterDirector, private val front: Boolean) : View(ctx) {
    var other: CritterLayer? = null
    var running = false
        set(v) { field = v; if (v) { last = SystemClock.uptimeMillis(); if (front) director.reset() }; invalidate() }
    private var last = 0L
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val hsv = FloatArray(3)
    private val dp = director.dp
    private val ink = 0xFF14161A.toInt()

    init { isClickable = false; isFocusable = false }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { if (front) { director.w = w.toFloat(); director.h = h.toFloat(); director.origin = this } }

    override fun onDraw(c: Canvas) {
        if (!running) return
        try {
            if (front) { val now = SystemClock.uptimeMillis(); director.tick(((now - last) / 1000f).coerceIn(0f, 0.05f)); last = now; other?.invalidate() }
            for (a in director.actors) if (a.front == front && a.alpha > 0.01f) drawActor(c, a)
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("characters", e); director.actors.clear() }
        if (front) director.sparks.forEach { s -> hsv[0] = s[5]; hsv[1] = 0.6f; hsv[2] = 1f; fill.color = Color.HSVToColor((255 * (s[4] / 0.9f)).toInt().coerceIn(0, 255), hsv); c.drawCircle(s[0], s[1], dp * 3, fill) }
        if (front) postInvalidateOnAnimation()
    }

    private fun drawActor(c: Canvas, a: CritterDirector.Actor) {
        c.save()
        if (!a.clipBottom.isNaN()) c.clipRect(0f, 0f, width.toFloat(), a.clipBottom)
        val al = (a.alpha * 255).toInt().coerceIn(0, 255)
        if (al < 255) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), al)
        c.translate(a.x, a.y); c.rotate(a.rot); c.scale(if (a.flip) -a.sx else a.sx, a.sy)
        val s = a.s
        val eye = body(c, a.look, s, a.t)
        eyes(c, eye[0], eye[1], eye[2], eye[3], a)
        mouth(c, eye[0], eye[1] + eye[2] * 2.1f, eye[2], a)
        if (a.hand) { stroke.color = a.look.color; stroke.strokeWidth = s * 0.1f; val wv = sin(a.t * 12f) * 0.5f
            c.drawLine(s * 0.36f, 0f, s * 0.36f + cos(-0.9f + wv) * s * 0.3f, sin(-0.9f + wv) * s * 0.3f, stroke) }
        if (a.sweat) { fill.color = 0xFF7FD3F0.toInt(); c.drawCircle(-s * 0.38f, -s * 0.3f + (a.t * 40 % 10) * dp, s * 0.06f, fill) }
        if (al < 255) c.restore()
        c.restore()
        // Decorations stay upright.
        a.bubble?.let { b ->
            val bx = a.x + a.s * 0.45f; val by = a.y - a.s * 0.85f
            fill.color = 0xF2FFFFFF.toInt(); c.drawCircle(a.x + a.s * 0.22f, a.y - a.s * 0.5f, dp * 3, fill); c.drawCircle(a.x + a.s * 0.32f, a.y - a.s * 0.64f, dp * 4.5f, fill)
            tp.textSize = dp * 15; val tw = max(tp.measureText(b), dp * 14)
            c.drawRoundRect(bx - tw / 2 - dp * 8, by - dp * 14, bx + tw / 2 + dp * 8, by + dp * 10, dp * 12, dp * 12, fill)
            tp.color = ink; c.drawText(b, bx, by + dp * 3, tp)
        }
        if (a.zzz) { tp.color = 0xCCFFFFFF.toInt(); for (i in 0 until 3) { val k = ((a.t * 0.7f + i / 3f) % 1f); tp.alpha = ((1 - k) * 220).toInt(); tp.textSize = dp * (10 + k * 10); c.drawText("z", a.x + a.s * 0.3f + k * dp * 22, a.y - a.s * 0.5f - k * dp * 40, tp) } }
        if (a.heart > 0f) { val k = a.heart; tp.color = 0xFFE84A5F.toInt(); tp.alpha = ((1 - k) * 255).toInt().coerceIn(0, 255); tp.textSize = dp * (16 + k * 16); c.drawText("♥", a.x + a.s * 0.7f, a.y - a.s * 0.7f - k * dp * 40, tp) }
    }

    // ---- Bodies: draw centred on 0,0 about s wide; return eye centre x, y, eye radius, eye gap ----
    private fun body(c: Canvas, l: CritterDirector.Look, s: Float, t: Float): FloatArray {
        fill.color = l.color; val p = path; p.reset()
        val bob = sin(t * 3f + l.body) * 0.03f
        when (l.body) {
            0 -> { c.drawCircle(-s * 0.22f, 0f, s * 0.3f, fill); c.drawCircle(s * 0.18f, -s * 0.06f, s * 0.34f, fill); c.drawCircle(-s * 0.02f, -s * 0.24f, s * 0.28f, fill); c.drawRoundRect(-s * 0.42f, -s * 0.05f, s * 0.5f, s * 0.42f, s * 0.2f, s * 0.2f, fill); return floatArrayOf(s * 0.04f, -s * 0.1f, s * 0.11f, s * 0.15f) } // cloud blob
            1 -> { val w = s * 0.46f; p.moveTo(-w, s * 0.5f); p.lineTo(-w, 0f); p.arcTo(RectF(-w, -w, w, w), 180f, 180f); p.lineTo(w, s * 0.5f)
                for (i in 4 downTo 1) { val x0 = -w + 2 * w * i / 4; val x1 = -w + 2 * w * (i - 1) / 4; p.quadTo((x0 + x1) / 2, s * (0.5f - 0.12f * (if (i % 2 == 0) 1 else -1) * sin(t * 5f)), x1, s * 0.5f) }; c.drawPath(p, fill); return floatArrayOf(0f, -s * 0.08f, s * 0.1f, s * 0.15f) } // ghost
            2 -> { spiky(c, s, 16, 0.5f + sin(t * 22f) * 0.02f, 0.36f); return floatArrayOf(0f, -s * 0.02f, s * 0.11f, s * 0.14f) } // fuzzy
            3 -> { c.drawCircle(-s * 0.24f, 0f, s * 0.26f, fill); c.drawCircle(s * 0.24f, 0f, s * 0.26f, fill); return floatArrayOf(0f, 0f, s * 0.15f, s * 0.24f) } // peepers
            4 -> { star(c, s, 5, 0.52f, 0.24f, t * 20f); return floatArrayOf(0f, s * 0.02f, s * 0.08f, s * 0.11f) } // star
            5 -> { p.moveTo(0f, -s * 0.5f); p.lineTo(s * 0.48f, s * 0.42f); p.lineTo(-s * 0.48f, s * 0.42f); p.close(); c.drawPath(p, fill); return floatArrayOf(0f, s * 0.08f, s * 0.08f, s * 0.12f) } // triangle
            6 -> { c.drawRoundRect(-s * 0.42f, -s * 0.42f, s * 0.42f, s * 0.42f, s * 0.12f, s * 0.12f, fill); return floatArrayOf(0f, -s * 0.06f, s * 0.11f, s * 0.16f) } // block
            7 -> { p.moveTo(0f, s * 0.45f); p.cubicTo(-s * 0.7f, -s * 0.05f, -s * 0.3f, -s * 0.6f, 0f, -s * 0.25f); p.cubicTo(s * 0.3f, -s * 0.6f, s * 0.7f, -s * 0.05f, 0f, s * 0.45f); c.drawPath(p, fill); return floatArrayOf(0f, -s * 0.06f, s * 0.09f, s * 0.13f) } // heart
            8 -> { stroke.color = l.color; stroke.strokeWidth = s * 0.3f; stroke.strokeCap = Paint.Cap.BUTT; c.drawArc(-s * 0.32f, -s * 0.4f, s * 0.32f, s * 0.3f, 180f, 180f, false, stroke); c.drawLine(-s * 0.32f, -s * 0.05f, -s * 0.32f, s * 0.45f, stroke); c.drawLine(s * 0.32f, -s * 0.05f, s * 0.32f, s * 0.45f, stroke); stroke.strokeCap = Paint.Cap.ROUND; return floatArrayOf(0f, -s * 0.3f, s * 0.07f, s * 0.1f) } // arch
            9 -> { p.moveTo(-s * 0.45f, s * 0.4f); p.lineTo(-s * 0.45f, -s * 0.35f); p.lineTo(-s * 0.22f, -s * 0.08f); p.lineTo(0f, -s * 0.45f); p.lineTo(s * 0.22f, -s * 0.08f); p.lineTo(s * 0.45f, -s * 0.35f); p.lineTo(s * 0.45f, s * 0.4f); p.close(); c.drawPath(p, fill); return floatArrayOf(0f, s * 0.12f, s * 0.1f, s * 0.15f) } // crown
            10 -> { p.moveTo(0f, -s * 0.52f); p.cubicTo(s * 0.5f, -s * 0.05f, s * 0.45f, s * 0.45f, 0f, s * 0.45f); p.cubicTo(-s * 0.45f, s * 0.45f, -s * 0.5f, -s * 0.05f, 0f, -s * 0.52f); c.drawPath(p, fill); return floatArrayOf(0f, s * 0.1f, s * 0.09f, s * 0.13f) } // drop
            11 -> { poly(c, s * 0.46f, 6, 0f); return floatArrayOf(0f, -s * 0.04f, s * 0.1f, s * 0.15f) } // hexagon
            12 -> { for (i in 0 until 4) { c.save(); c.rotate(45f + i * 90f + t * 10); c.drawRoundRect(-s * 0.15f, -s * 0.5f, s * 0.15f, 0f, s * 0.15f, s * 0.15f, fill); c.restore() }; c.drawCircle(0f, 0f, s * 0.2f, fill); return floatArrayOf(0f, 0f, s * 0.07f, s * 0.09f) } // petal cross
            13 -> { c.drawOval(-s * 0.36f, -s * 0.5f, s * 0.36f, s * 0.15f, fill); stroke.color = l.color; stroke.strokeWidth = s * 0.1f
                for (i in 0 until 5) { val bx = -s * 0.28f + i * s * 0.14f; p.reset(); p.moveTo(bx, s * 0.05f); p.quadTo(bx + sin(t * 4f + i) * s * 0.12f, s * 0.3f, bx, s * 0.5f); c.drawPath(p, stroke) }; return floatArrayOf(0f, -s * 0.18f, s * 0.1f, s * 0.14f) } // octopus
            14 -> { stroke.color = l.color; stroke.strokeWidth = s * 0.2f; p.moveTo(-s * 0.48f, -s * 0.3f); p.lineTo(-s * 0.24f, s * 0.3f); p.lineTo(0f, -s * 0.3f); p.lineTo(s * 0.24f, s * 0.3f); p.lineTo(s * 0.48f, -s * 0.3f); c.drawPath(p, stroke); return floatArrayOf(0f, -s * 0.35f, s * 0.07f, s * 0.1f) } // zigzag
            15 -> { c.drawRoundRect(-s * 0.2f, -s * 0.5f, s * 0.2f, s * 0.5f, s * 0.2f, s * 0.2f, fill); return floatArrayOf(0f, -s * 0.22f, s * 0.06f, s * 0.08f) } // pill
            16 -> { for (i in 0 until 8) { val ang = i * PI.toFloat() / 4; c.drawCircle(cos(ang) * s * 0.28f, sin(ang) * s * 0.28f, s * 0.2f, fill) }; c.drawCircle(0f, 0f, s * 0.3f, fill); return floatArrayOf(0f, 0f, s * 0.1f, s * 0.13f) } // puff
            17 -> { p.moveTo(0f, -s * 0.5f); p.lineTo(s * 0.42f, 0f); p.lineTo(0f, s * 0.5f); p.lineTo(-s * 0.42f, 0f); p.close(); c.drawPath(p, fill); return floatArrayOf(0f, -s * 0.02f, s * 0.08f, s * 0.12f) } // diamond
            18 -> { spiky(c, s, 10, 0.5f, 0.38f); c.drawCircle(0f, 0f, s * 0.36f, fill); return floatArrayOf(0f, 0f, s * 0.1f, s * 0.13f) } // sun
            19 -> { c.drawOval(-s * 0.5f, -s * 0.22f, s * 0.5f, s * 0.22f, fill); fill.color = ink; c.drawOval(-s * 0.36f, -s * 0.12f, -s * 0.06f, s * 0.12f, fill); c.drawOval(s * 0.06f, -s * 0.12f, s * 0.36f, s * 0.12f, fill); fill.color = l.color; return floatArrayOf(0f, 0f, s * 0.1f, s * 0.21f) } // mask
            20 -> { stroke.color = l.color; stroke.strokeWidth = s * 0.2f; p.moveTo(-s * 0.6f, 0f); for (i in 1..20) { val x = -s * 0.6f + s * 1.2f * i / 20; p.lineTo(x, sin(i * 0.6f - t * 8f) * s * 0.13f) }; c.drawPath(p, stroke)
                val hy = sin(20 * 0.6f - t * 8f) * s * 0.13f; c.drawCircle(s * 0.6f, hy, s * 0.15f, fill); return floatArrayOf(s * 0.62f, hy - s * 0.04f, s * 0.06f, s * 0.07f) } // worm
            21 -> { for (i in 0 until 5) { val ang = i * 2 * PI.toFloat() / 5 + t * 0.6f; c.drawCircle(cos(ang) * s * 0.28f, sin(ang) * s * 0.28f, s * 0.22f, fill) }; fill.color = l.accent; c.drawCircle(0f, 0f, s * 0.24f, fill); fill.color = l.color; return floatArrayOf(0f, 0f, s * 0.07f, s * 0.1f) } // flower
            22 -> { c.save(); c.rotate(-12f + bob * 200); c.drawRoundRect(-s * 0.3f, -s * 0.5f, s * 0.3f, s * 0.5f, s * 0.3f, s * 0.3f, fill); c.restore(); return floatArrayOf(-s * 0.04f, -s * 0.18f, s * 0.09f, s * 0.12f) } // bean
            else -> { c.drawCircle(0f, 0f, s * 0.44f, fill); fill.color = l.accent; c.drawRoundRect(-s * 0.44f, s * 0.1f, s * 0.44f, s * 0.22f, s * 0.06f, s * 0.06f, fill); fill.color = l.color; return floatArrayOf(0f, -s * 0.1f, s * 0.16f, 0f) } // cyclops ball
        }
    }
    private fun spiky(c: Canvas, s: Float, n: Int, outer: Float, inner: Float) { path.reset(); for (i in 0..n * 2) { val ang = i * PI.toFloat() / n; val rr = s * (if (i % 2 == 0) outer else inner); if (i == 0) path.moveTo(cos(ang) * rr, sin(ang) * rr) else path.lineTo(cos(ang) * rr, sin(ang) * rr) }; path.close(); c.drawPath(path, fill) }
    private fun star(c: Canvas, s: Float, n: Int, outer: Float, inner: Float, rot: Float) { c.save(); c.rotate(rot); path.reset(); for (i in 0..n * 2) { val ang = i * PI.toFloat() / n - PI.toFloat() / 2; val rr = s * (if (i % 2 == 0) outer else inner); if (i == 0) path.moveTo(cos(ang) * rr, sin(ang) * rr) else path.lineTo(cos(ang) * rr, sin(ang) * rr) }; path.close()
        stroke.color = fill.color; stroke.strokeWidth = s * 0.08f; c.drawPath(path, fill); c.drawPath(path, stroke); c.restore() }
    private fun poly(c: Canvas, r: Float, n: Int, rot: Float) { path.reset(); for (i in 0..n) { val ang = i * 2 * PI.toFloat() / n + rot; if (i == 0) path.moveTo(cos(ang) * r, sin(ang) * r) else path.lineTo(cos(ang) * r, sin(ang) * r) }; path.close(); c.drawPath(path, fill) }

    // ---- Faces ------------------------------------------------------------------------------
    private fun eyes(c: Canvas, cx: Float, cy: Float, er: Float, gap: Float, a: CritterDirector.Actor) {
        val t = a.t
        val lx = if (a.lookX.isNaN()) sin(t * 1.7f) * 0.55f else a.lookX; val ly = a.lookY
        val ms = (t * 1000).toLong() % 2900
        val blink = !a.wide && (ms < 110 || ms in 220L..320L && a.look.body % 3 == 0)
        val style = if (a.sleepy) 1 else a.look.eyes
        val sides = if (gap == 0f || style == 4) listOf(0) else listOf(-1, 1)
        val big = if (a.wide) 1.25f else 1f
        for (side in sides) {
            val x = cx + side * gap; val r = er * big * (if (style == 4 || gap == 0f) 1.6f else 1f)
            when {
                blink -> { stroke.color = ink; stroke.strokeWidth = er * 0.28f; c.drawLine(x - r * 0.8f, cy, x + r * 0.8f, cy, stroke) }
                style == 1 -> { fill.color = Color.WHITE; c.drawArc(x - r, cy - r, x + r, cy + r, 0f, 180f, true, fill); fill.color = ink; c.drawCircle(x + lx * r * 0.3f, cy + r * 0.35f, r * 0.38f, fill)
                    stroke.color = ink; stroke.strokeWidth = er * 0.22f; c.drawLine(x - r, cy, x + r, cy, stroke) }
                style == 2 -> { fill.color = ink; c.drawCircle(x + lx * r * 0.3f, cy + ly * r * 0.3f, r * 0.42f, fill) }
                style == 3 -> { fill.color = ink; c.drawRoundRect(x - r * 1.25f, cy - r * 0.7f, x + r * 1.25f, cy + r * 0.7f, r * 0.5f, r * 0.5f, fill); if (side == 1) { stroke.color = ink; stroke.strokeWidth = er * 0.3f; c.drawLine(cx - gap + r, cy, cx + gap - r, cy, stroke) }
                    fill.color = 0x88FFFFFF.toInt(); c.drawCircle(x - r * 0.5f, cy - r * 0.25f, r * 0.2f, fill) }
                style == 5 -> { fill.color = Color.WHITE; c.drawOval(x - r, cy - r * 0.55f, x + r, cy + r * 0.55f, fill); fill.color = ink; c.drawCircle(x + r * 0.55f * (if (lx >= 0) 1 else -1), cy, r * 0.42f, fill) }
                style == 6 -> { fill.color = ink; c.drawOval(x - r * 0.55f + lx * r * 0.2f, cy - r * 1.1f, x + r * 0.55f + lx * r * 0.2f, cy + r * 1.1f, fill); fill.color = Color.WHITE; c.drawCircle(x - r * 0.15f + lx * r * 0.2f, cy - r * 0.5f, r * 0.2f, fill) }
                else -> { fill.color = Color.WHITE; c.drawOval(x - r, cy - r, x + r, cy + r, fill)
                    val pr = r * (if (a.wide) 0.4f else 0.52f); fill.color = ink; c.drawCircle(x + lx * r * 0.42f, cy + ly * r * 0.35f, pr, fill)
                    fill.color = Color.WHITE; c.drawCircle(x + lx * r * 0.42f - pr * 0.35f, cy + ly * r * 0.35f - pr * 0.35f, pr * 0.3f, fill) }
            }
        }
    }
    private fun mouth(c: Canvas, cx: Float, cy: Float, er: Float, a: CritterDirector.Actor) {
        val m = if (a.wide) 2 else a.look.mouth
        stroke.color = ink; stroke.strokeWidth = er * 0.3f
        when (m) {
            1 -> c.drawArc(cx - er * 1.2f, cy - er * 0.9f, cx + er * 1.2f, cy + er * 0.6f, 20f, 140f, false, stroke)
            2 -> { fill.color = ink; c.drawOval(cx - er * 0.5f, cy - er * 0.6f, cx + er * 0.5f, cy + er * 0.6f, fill) }
            3 -> { fill.color = Color.WHITE; c.drawRoundRect(cx - er * 1.2f, cy - er * 0.4f, cx + er * 1.2f, cy + er * 0.45f, er * 0.3f, er * 0.3f, fill); stroke.strokeWidth = er * 0.12f; for (i in -1..1) c.drawLine(cx + i * er * 0.4f, cy - er * 0.4f, cx + i * er * 0.4f, cy + er * 0.45f, stroke); stroke.strokeWidth = er * 0.18f; c.drawRoundRect(cx - er * 1.2f, cy - er * 0.4f, cx + er * 1.2f, cy + er * 0.45f, er * 0.3f, er * 0.3f, stroke) }
            4 -> { c.drawArc(cx - er * 1.1f, cy - er * 0.9f, cx + er * 1.1f, cy + er * 0.5f, 20f, 140f, false, stroke); fill.color = 0xFFF48FB1.toInt(); c.drawCircle(cx + er * 0.2f, cy + er * 0.55f, er * 0.35f, fill) }
            5 -> { path.reset(); path.moveTo(cx - er, cy); path.quadTo(cx - er * 0.5f, cy - er * 0.4f, cx, cy); path.quadTo(cx + er * 0.5f, cy + er * 0.4f, cx + er, cy); c.drawPath(path, stroke) }
        }
        @Suppress("UNUSED_VARIABLE") val u = min(1, 2)
    }
}
