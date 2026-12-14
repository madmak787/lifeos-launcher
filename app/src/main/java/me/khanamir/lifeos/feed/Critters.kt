package me.khanamir.lifeos.feed

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The cast that lives in Control Center, directed like a short animated film: an ensemble of eight characters
 * playing little scenes (peek, chase, hide and seek, nap, conga, balloon, card walk, welcome). Up to four on stage.
 * Two layers share one director: the back layer is under the cards (for peeking from behind them), the front layer
 * is over everything but never takes touches. Tap a character and it jumps; scroll and the peekers duck.
 */
class CritterDirector(private val ctx: Context) {
    val dp = ctx.resources.displayMetrics.density
    var w = 0f; var h = 0f
    var anchors: () -> List<View> = { emptyList() }
    var origin: View? = null
    private val rnd = Random(SystemClock.uptimeMillis())
    val actors = ArrayList<Actor>()
    private var nextAt = 0f
    private var clock = 0f
    private var welcomed = false
    private var lastStartle = 0f
    val sparks = ArrayList<FloatArray>()   // x, y, vx, vy, life, hue

    // ---- Cast ---------------------------------------------------------------------------
    enum class Kind(val color: Int, val size: Float) {
        MOCHI(0xFF2FB070.toInt(), 58f), BOO(0xFFF7C531.toInt(), 54f), FUZZ(0xFF8B72DA.toInt(), 46f), PEEPERS(0xFFF26B3A.toInt(), 40f),
        SQUIGGLE(0xFFF48FB1.toInt(), 62f), NOODLE(0xFF2FB070.toInt(), 56f), DAISY(0xFFF7C531.toInt(), 50f), BEAN(0xFF2F86DE.toInt(), 50f)
    }

    /** One performer. Its script sets position, rotation, squash, alpha, clip, eyes and mood every frame. */
    inner class Actor(val kind: Kind, var front: Boolean, val dur: Float, val script: Actor.(Float) -> Unit) {
        var t = 0f; var x = 0f; var y = 0f; var rot = 0f; var sx = 1f; var sy = 1f; var alpha = 1f
        var clipBottom = Float.NaN
        var lookX = Float.NaN; var lookY = 0f
        var sleepy = false; var wide = false; var flip = false
        var boing = -1f
        var zzz = false
        val s get() = kind.size * dp
        val done get() = t >= dur && boing < 0f
    }

    fun reset() { actors.clear(); sparks.clear(); nextAt = 0.4f; clock = 0f; welcomed = false }

    // ---- Frame ----------------------------------------------------------------------------
    fun tick(dt: Float) {
        if (w <= 0) return
        clock += dt
        if (!welcomed && clock > 0.25f) { welcomed = true; welcome() }
        if (clock >= nextAt && actors.size < 4) { pickScene(); nextAt = clock + 0.5f + rnd.nextFloat() * 1.5f }
        actors.forEach { a ->
            a.t += dt
            if (a.boing >= 0f) { a.boing += dt; a.y -= dt * dp * 900 * (1f - a.boing * 1.6f).coerceAtLeast(-1f); a.rot += dt * 540; a.alpha = (1f - a.boing / 0.7f).coerceIn(0f, 1f); a.wide = true; a.clipBottom = Float.NaN; if (a.boing > 0.7f) { a.boing = -1f; a.t = a.dur } }
            else a.script(a, a.t)
        }
        actors.removeAll { it.done }
        sparks.forEach { it[0] += it[2] * dt; it[1] += it[3] * dt; it[3] += 900 * dp * dt * 0.3f; it[4] -= dt }
        sparks.removeAll { it[4] <= 0 }
    }

    fun touch(x: Float, y: Float) {
        actors.filter { it.boing < 0 && abs(it.x - x) < it.s * 0.8f && abs(it.y - y) < it.s * 0.8f }.forEach { a ->
            a.boing = 0f; a.front = true
            repeat(10) { val ang = rnd.nextFloat() * 2 * PI.toFloat(); val v = dp * (120 + rnd.nextFloat() * 220)
                sparks.add(floatArrayOf(a.x, a.y, cos(ang) * v, sin(ang) * v - dp * 150, 0.6f + rnd.nextFloat() * 0.3f, rnd.nextFloat() * 360f)) }
        }
    }

    /** Scrolling startles the peekers: they duck out fast. */
    fun startle() {
        if (clock - lastStartle < 0.6f) return
        lastStartle = clock
        actors.forEach { a -> if (a.t < a.dur - 0.35f && !a.front) { a.wide = true; a.t = (a.dur - 0.35f) } }
    }

    // ---- Staging helpers ----------------------------------------------------------------------
    private fun r01() = rnd.nextFloat()
    private fun any(vararg k: Kind) = k[rnd.nextInt(k.size)]
    private fun cards() = anchors().filter { it.isShown && it.width > 0 }
    private fun rectOf(v: View): RectF {
        val a = IntArray(2); val b = IntArray(2); v.getLocationInWindow(a); (origin ?: return RectF()).getLocationInWindow(b)
        return RectF((a[0] - b[0]).toFloat(), (a[1] - b[1]).toFloat(), (a[0] - b[0] + v.width).toFloat(), (a[1] - b[1] + v.height).toFloat())
    }
    private fun back(x: Float) = run { val c = 1.7f; val y = x - 1; 1 + (c + 1) * y * y * y + c * y * y }
    /** in, hold, out envelope 0..1 with overshoot on the way in. */
    private fun env(t: Float, dur: Float, inT: Float = 0.32f, outT: Float = 0.28f) = when {
        t < inT -> back((t / inT).coerceIn(0f, 1f)); t > dur - outT -> { val k = ((t - (dur - outT)) / outT).coerceIn(0f, 1f); 1f - k * k }; else -> 1f }
    private fun lookAround(a: Actor, t: Float) { a.lookX = sin(t * 2.3f) * 0.8f; a.lookY = sin(t * 1.3f) * 0.3f }

    // ---- Scenes -----------------------------------------------------------------------------
    private fun pickScene() {
        when (rnd.nextInt(100)) {
            in 0..17 -> peekOverCard(any(Kind.MOCHI, Kind.BOO, Kind.BEAN, Kind.DAISY, Kind.FUZZ))
            in 18..31 -> peekSide(any(Kind.FUZZ, Kind.BEAN, Kind.NOODLE, Kind.BOO), r01() < 0.5f, h * (0.15f + r01() * 0.75f))
            in 32..41 -> gapBlink(any(Kind.PEEPERS, Kind.DAISY, Kind.PEEPERS))
            in 42..53 -> hopAcross(any(Kind.MOCHI, Kind.FUZZ, Kind.BEAN), h * (0.3f + r01() * 0.62f), r01() < 0.5f, 0f)
            in 54..61 -> chase()
            in 62..68 -> hideAndSeek()
            in 69..75 -> nap()
            in 76..81 -> conga()
            in 82..89 -> balloon()
            in 90..95 -> cardWalk()
            else -> peekBottom(any(Kind.MOCHI, Kind.BOO, Kind.FUZZ))
        }
    }

    private fun add(kind: Kind, front: Boolean, dur: Float, script: Actor.(Float) -> Unit) = Actor(kind, front, dur, script).also { actors.add(it) }

    /** Rises from behind a card's top edge, looks around, double-blinks, ducks back. */
    private fun peekOverCard(k: Kind, delay: Float = 0f): Actor? {
        val c = cards().takeIf { it.isNotEmpty() } ?: return peekBottom(k)
        val v = c[rnd.nextInt(c.size)]; val fx = 0.12f + r01() * 0.76f; val dur = 2.2f + r01() * 1.6f
        return add(k, false, dur + delay) { tt ->
            val t = tt - delay; val rc = rectOf(v)
            val e = if (t < 0) 0f else env(t, dur)
            x = rc.left + rc.width() * fx; y = rc.top + s * 0.6f - e * s * 0.72f; clipBottom = rc.top + dp
            rot = sin(t * 2f) * 7f; lookAround(this, t)
        }
    }

    private fun peekBottom(k: Kind): Actor {
        val px = kind0X(k); val dur = 2f + r01() * 1.4f
        return add(k, false, dur) { t -> val e = env(t, dur); x = px; y = h + s * 0.6f - e * s * 0.95f; rot = sin(t * 2.4f) * 6f; lookAround(this, t) }
    }
    private fun kind0X(k: Kind) = k.size * dp + r01() * (w - 2 * k.size * dp)

    /** Slides in sideways from a screen edge, tilts its head, slides back. */
    private fun peekSide(k: Kind, left: Boolean, py: Float, dur0: Float = 0f, look: Float = Float.NaN): Actor {
        val dur = if (dur0 > 0) dur0 else 2f + r01() * 1.5f
        return add(k, true, dur) { t ->
            val e = env(t, dur); x = if (left) -s * 0.7f + e * s * 0.95f else w + s * 0.7f - e * s * 0.95f; y = py
            rot = (if (left) 90f else -90f) + sin(t * 3f) * 10f
            if (look.isNaN()) lookAround(this, t) else { lookX = look; lookY = 0f }
        }
    }

    /** Eyes (or a flower face) fade up anywhere, blink, fade out. */
    private fun gapBlink(k: Kind, px: Float = kind0X(k), py: Float = h * (0.1f + r01() * 0.85f), dur: Float = 1.8f + r01() * 1.2f): Actor =
        add(k, true, dur) { t -> val e = env(t, dur, 0.25f, 0.35f); x = px; y = py; alpha = e.coerceIn(0f, 1f); sx = 0.6f + 0.4f * e; sy = sx
            rot = if (k == Kind.DAISY) (1f - e) * 160f + sin(t) * 8f else 0f; lookAround(this, t * 1.4f) }

    /** Hops across the screen in arcs, squashing on every landing. */
    private fun hopAcross(k: Kind, py: Float, ltr: Boolean, delay: Float): Actor {
        val span = w + 2 * k.size * dp; val dur = 3.2f + r01() * 1.2f
        return add(k, true, dur + delay) { tt ->
            val t = (tt - delay).coerceAtLeast(0f); val p = (t / dur).coerceIn(0f, 1f)
            x = if (ltr) -s + p * span else w + s - p * span; flip = !ltr
            val hop = (t * 2.6f) % 1f; val arc = 4 * hop * (1 - hop)
            y = py - arc * dp * 46
            val land = if (hop < 0.12f) 1f - hop / 0.12f else 0f
            sx = 1f + land * 0.25f - arc * 0.08f; sy = 1f - land * 0.25f + arc * 0.1f
            rot = (if (ltr) 1 else -1) * (hop - 0.5f) * 14f; lookX = if (ltr) 0.8f else -0.8f; lookY = -0.2f
            alpha = if (tt < delay) 0f else 1f
        }
    }

    /** Squiggle crawls; Fuzz bounds after it a beat later. */
    private fun chase() {
        val ltr = r01() < 0.5f; val py = h * (0.55f + r01() * 0.38f)
        crawl(Kind.SQUIGGLE, py, ltr, 0f, fast = true)
        hopAcross(Kind.FUZZ, py - dp * 4, ltr, 0.7f).also { it.wide = true }
    }

    private fun crawl(k: Kind, py: Float, ltr: Boolean, delay: Float, fast: Boolean = false, onTop: RectF? = null): Actor {
        val dur = if (fast) 3.4f else 5.5f
        return add(k, true, dur + delay) { tt ->
            val t = (tt - delay).coerceAtLeast(0f); val p = (t / dur).coerceIn(0f, 1f)
            val l = onTop?.left ?: -s; val r = onTop?.right ?: (w + s)
            x = if (ltr) l + p * (r - l) else r - p * (r - l); flip = !ltr
            y = (onTop?.top?.minus(s * 0.16f) ?: py) - abs(sin(t * 9f)) * dp * 2
            alpha = if (tt < delay) 0f else if (onTop != null) env(t, dur, 0.3f, 0.3f).coerceIn(0f, 1f) else 1f
            lookX = if (ltr) 0.9f else -0.9f
        }
    }

    /** Squiggle walks along the top edge of a card like a tightrope. */
    private fun cardWalk() {
        val c = cards().filter { it.width > w * 0.4f }.takeIf { it.isNotEmpty() } ?: return chase()
        val rc = rectOf(c[rnd.nextInt(c.size)])
        crawl(Kind.SQUIGGLE, rc.top, r01() < 0.5f, 0f, onTop = rc)
    }

    /** Peepers blink in the open; Boo peeks over a card toward them; the eyes vanish; Boo looks around, confused, and ducks. */
    private fun hideAndSeek() {
        val px = w * (0.2f + r01() * 0.6f); val py = h * (0.6f + r01() * 0.3f)
        gapBlink(Kind.PEEPERS, px, py, 2.0f)
        val boo = peekOverCard(Kind.BOO, 0.8f) ?: return
        val base = boo.script
        actors[actors.size - 1] = Actor(Kind.BOO, false, boo.dur) { t ->
            base(this, t)
            if (t < 2.0f) { lookX = ((px - x) / w * 4f).coerceIn(-1f, 1f); lookY = 0.6f } else { lookX = sin(t * 6f); wide = true }
        }
    }

    /** Bean naps at the bottom with drifting Zzz, startles awake, and dashes off. */
    private fun nap() {
        val px = kind0X(Kind.BEAN); val dur = 5.2f
        add(Kind.BEAN, false, dur) { t ->
            x = px
            when {
                t < 0.5f -> { y = h + s * 0.6f - back(t / 0.5f) * s * 0.85f; sleepy = true; zzz = false }
                t < 3.6f -> { y = h - s * 0.25f + sin(t * 2f) * dp * 2; sleepy = true; zzz = true; rot = sin(t * 1.2f) * 4f }
                t < 4.2f -> { sleepy = false; zzz = false; wide = true; y = h - s * 0.25f - abs(sin((t - 3.6f) * 20f)) * dp * 6; lookX = sin(t * 20f) }
                else -> { wide = true; val k = (t - 4.2f) / 1f; y = h - s * 0.25f + k * k * s * 1.5f; rot = k * 40f }
            }
        }
    }

    /** Three in a line hopping across, slightly out of step. */
    private fun conga() {
        val ltr = r01() < 0.5f; val py = h * (0.5f + r01() * 0.42f)
        listOf(Kind.MOCHI, Kind.BEAN, Kind.FUZZ).shuffled(rnd).forEachIndexed { i, k -> hopAcross(k, py, ltr, i * 0.42f) }
    }

    /** Daisy floats up the screen like a balloon, swaying. */
    private fun balloon() {
        val x0 = w * (0.15f + r01() * 0.7f); val dur = 6f
        add(Kind.DAISY, true, dur) { t -> val p = t / dur; x = x0 + sin(t * 1.6f) * dp * 28; y = h + s - p * (h + 2 * s); rot = sin(t * 1.6f) * 14f; lookX = sin(t * 0.8f) * 0.6f; lookY = -0.5f }
    }

    /** Opening scene: two characters peek in from both sides and look at each other. */
    private fun welcome() {
        val py = h * (0.3f + r01() * 0.3f)
        peekSide(any(Kind.BEAN, Kind.FUZZ), true, py, 2.4f, look = 1f)
        peekSide(any(Kind.BOO, Kind.NOODLE), false, py + dp * 30, 2.4f, look = -1f)
    }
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
    private val zp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val hsv = FloatArray(3)
    private val dp = director.dp

    init { isClickable = false; isFocusable = false }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { if (front) { director.w = w.toFloat(); director.h = h.toFloat(); director.origin = this } }

    override fun onDraw(c: Canvas) {
        if (!running) return
        if (front) {
            val now = SystemClock.uptimeMillis(); director.tick(((now - last) / 1000f).coerceIn(0f, 0.05f)); last = now
            other?.invalidate()
        }
        for (a in director.actors) if (a.front == front && a.alpha > 0.01f) drawActor(c, a)
        if (front) director.sparks.forEach { s -> hsv[0] = s[5]; hsv[1] = 0.6f; hsv[2] = 1f; fill.color = android.graphics.Color.HSVToColor((255 * (s[4] / 0.9f)).toInt().coerceIn(0, 255), hsv); c.drawCircle(s[0], s[1], dp * 3, fill) }
        if (front) postInvalidateOnAnimation()
    }

    private fun drawActor(c: Canvas, a: CritterDirector.Actor) {
        c.save()
        if (!a.clipBottom.isNaN()) c.clipRect(0f, 0f, width.toFloat(), a.clipBottom)
        val al = (a.alpha * 255).toInt().coerceIn(0, 255)
        if (al < 255) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), al)
        c.translate(a.x, a.y); c.rotate(a.rot); c.scale(if (a.flip) -a.sx else a.sx, a.sy)
        val s = a.s; val t = a.t
        when (a.kind) {
            CritterDirector.Kind.MOCHI -> mochi(c, s, t, a)
            CritterDirector.Kind.BOO -> boo(c, s, t, a)
            CritterDirector.Kind.FUZZ -> fuzz(c, s, t, a)
            CritterDirector.Kind.PEEPERS -> peepers(c, s, t, a)
            CritterDirector.Kind.SQUIGGLE -> squiggle(c, s, t, a)
            CritterDirector.Kind.NOODLE -> noodle(c, s, t, a)
            CritterDirector.Kind.DAISY -> daisy(c, s, t, a)
            CritterDirector.Kind.BEAN -> bean(c, s, t, a)
        }
        if (al < 255) c.restore()
        c.restore()
        if (a.zzz) { zp.textSize = dp * 14; for (i in 0 until 3) { val k = ((t * 0.7f + i / 3f) % 1f); zp.alpha = ((1 - k) * 220).toInt()
            c.drawText("z", a.x + s * 0.3f + k * dp * 22, a.y - s * 0.5f - k * dp * 40, zp.apply { textSize = dp * (10 + k * 10) }) } }
    }

    // ---- Eyes ------------------------------------------------------------------------
    private fun eyes(c: Canvas, cx: Float, cy: Float, er: Float, gap: Float, t: Float, a: CritterDirector.Actor) {
        val lx = if (a.lookX.isNaN()) sin(t * 1.7f) * 0.55f else a.lookX
        val ly = a.lookY
        val blink = !a.wide && ((t * 1000).toLong() % 2700) < 120 || (!a.wide && ((t * 1000).toLong() % 2700) in 240..340)
        val open = when { a.sleepy -> 0.12f; blink -> 0.12f; else -> 1f }
        val big = if (a.wide) 1.25f else 1f
        for (side in listOf(-1, 1)) {
            val x = cx + side * gap; val r = er * big
            fill.color = 0xFFFFFFFF.toInt(); c.drawOval(x - r, cy - r * open, x + r, cy + r * open, fill)
            if (open > 0.3f) {
                val pr = r * (if (a.wide) 0.4f else 0.52f)
                fill.color = 0xFF14161A.toInt(); c.drawCircle(x + lx * r * 0.42f, cy + ly * r * 0.35f, pr, fill)
                fill.color = 0xFFFFFFFF.toInt(); c.drawCircle(x + lx * r * 0.42f - pr * 0.35f, cy + ly * r * 0.35f - pr * 0.35f, pr * 0.3f, fill)
            } else { stroke.color = 0xFF14161A.toInt(); stroke.strokeWidth = er * 0.25f; c.drawLine(x - r * 0.8f, cy, x + r * 0.8f, cy, stroke) }
        }
    }

    // ---- Characters (centred on 0,0, about s wide) ---------------------------------------
    private fun mochi(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        val b = 1f + sin(t * 3f) * 0.04f; fill.color = a.kind.color
        c.save(); c.scale(b, 2f - b)
        c.drawCircle(-s * 0.22f, 0f, s * 0.3f, fill); c.drawCircle(s * 0.18f, -s * 0.06f, s * 0.34f, fill)
        c.drawCircle(-s * 0.02f, -s * 0.24f, s * 0.28f, fill); c.drawCircle(s * 0.38f, s * 0.12f, s * 0.2f, fill)
        c.drawRoundRect(-s * 0.42f, -s * 0.05f, s * 0.52f, s * 0.42f, s * 0.2f, s * 0.2f, fill)
        c.restore()
        eyes(c, s * 0.04f, -s * 0.1f, s * 0.11f, s * 0.15f, t, a)
        if (a.wide) { fill.color = 0xFF14161A.toInt(); c.drawCircle(s * 0.04f, s * 0.12f, s * 0.05f, fill) }
    }
    private fun boo(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        fill.color = a.kind.color; path.reset(); val w = s * 0.46f
        path.moveTo(-w, s * 0.5f); path.lineTo(-w, 0f); path.arcTo(RectF(-w, -w, w, w), 180f, 180f); path.lineTo(w, s * 0.5f)
        val waves = 4; for (i in waves downTo 1) { val x0 = -w + 2 * w * i / waves; val x1 = -w + 2 * w * (i - 1) / waves; path.quadTo((x0 + x1) / 2, s * (0.5f - 0.12f * (if (i % 2 == 0) 1 else -1) * sin(t * 5f)), x1, s * 0.5f) }
        path.close(); c.drawPath(path, fill)
        eyes(c, 0f, -s * 0.08f, s * 0.1f, s * 0.15f, t, a)
        fill.color = 0xFF14161A.toInt(); val m = s * (if (a.wide) 0.1f else 0.06f + 0.025f * abs(sin(t * 2.4f)))
        c.drawOval(-m * 0.8f, s * 0.13f - m, m * 0.8f, s * 0.13f + m, fill)
    }
    private fun fuzz(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        fill.color = a.kind.color; path.reset(); val n = 16; val jit = sin(t * 22f) * 0.025f
        for (i in 0..n * 2) { val ang = i * PI.toFloat() / n; val rr = s * (if (i % 2 == 0) 0.5f + jit else 0.36f); val x = cos(ang) * rr; val y = sin(ang) * rr; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        path.close(); c.drawPath(path, fill); eyes(c, 0f, -s * 0.02f, s * 0.11f, s * 0.14f, t, a)
    }
    private fun peepers(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        fill.color = a.kind.color; c.drawCircle(-s * 0.24f, 0f, s * 0.26f, fill); c.drawCircle(s * 0.24f, 0f, s * 0.26f, fill)
        eyes(c, 0f, 0f, s * 0.15f, s * 0.24f, t * 1.3f, a)
    }
    private fun squiggle(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        stroke.color = a.kind.color; stroke.strokeWidth = s * 0.2f; path.reset(); val len = s * 1.3f
        for (i in 0..24) { val x = -len / 2 + len * i / 24f; val y = sin(i * 0.55f - t * 9f) * s * 0.13f; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        c.drawPath(path, stroke)
        val hx = len / 2; val hy = sin(24 * 0.55f - t * 9f) * s * 0.13f
        fill.color = a.kind.color; c.drawCircle(hx, hy, s * 0.15f, fill); eyes(c, hx + s * 0.02f, hy - s * 0.04f, s * 0.07f, s * 0.07f, t, a)
    }
    private fun noodle(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        stroke.color = a.kind.color; stroke.strokeWidth = s * 0.2f; val sway = sin(t * 1.9f) * s * 0.22f
        path.reset(); path.moveTo(0f, s * 0.7f); path.cubicTo(-s * 0.2f, s * 0.3f, sway + s * 0.25f, s * 0.05f, sway, -s * 0.3f); c.drawPath(path, stroke)
        fill.color = a.kind.color; c.drawCircle(sway, -s * 0.34f, s * 0.2f, fill); eyes(c, sway, -s * 0.38f, s * 0.08f, s * 0.09f, t, a)
    }
    private fun daisy(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        fill.color = a.kind.color
        for (i in 0 until 8) { val ang = i * PI.toFloat() / 4 + t * 0.5f; c.drawCircle(cos(ang) * s * 0.3f, sin(ang) * s * 0.3f, s * 0.17f, fill) }
        fill.color = 0xFFF26B3A.toInt(); c.drawCircle(0f, 0f, s * 0.3f, fill); eyes(c, 0f, -s * 0.02f, s * 0.08f, s * 0.11f, t, a)
    }
    private fun bean(c: Canvas, s: Float, t: Float, a: CritterDirector.Actor) {
        fill.color = a.kind.color; c.save(); c.rotate(-12f + sin(t * 0.9f) * 6f)
        c.drawRoundRect(-s * 0.3f, -s * 0.5f, s * 0.3f, s * 0.5f, s * 0.3f, s * 0.3f, fill)
        eyes(c, 0f, -s * 0.18f, s * 0.09f, s * 0.12f, t * 0.7f, a); c.restore()
        @Suppress("UNUSED_VARIABLE") val u = min(1, 2)
    }
}
