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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Little characters that live behind the Control Center. One at a time, each with its own look and habits:
 * peeking over a card, popping in from a screen edge, blinking in an empty gap, or crawling along the bottom.
 * The layer sits under the content, so cards really hide them. Drawing stops whenever Control Center is closed.
 */
class CritterLayer(ctx: Context) : View(ctx) {

    private enum class Spot { OVER_CARD, BOTTOM, LEFT, RIGHT, GAP, WALK }

    private class Kind(val name: String, val color: Int, val size: Float, val spots: List<Spot>, val draw: CritterLayer.(Canvas, Float, Float) -> Unit)

    // Palette from flat sticker art: warm, saturated, readable on dark.
    private val green = 0xFF2FB070.toInt(); private val pink = 0xFFF48FB1.toInt(); private val orange = 0xFFF26B3A.toInt()
    private val yellow = 0xFFF7C531.toInt(); private val purple = 0xFF8B72DA.toInt(); private val blue = 0xFF2F86DE.toInt(); private val cream = 0xFFF2E8D5.toInt()

    private val kinds = listOf(
        Kind("Mochi", green, 64f, listOf(Spot.OVER_CARD, Spot.BOTTOM)) { c, s, t -> mochi(c, s, t) },          // cloud blob, shy
        Kind("Boo", yellow, 60f, listOf(Spot.OVER_CARD, Spot.BOTTOM)) { c, s, t -> boo(c, s, t) },              // little ghost, surprised mouth
        Kind("Fuzz", purple, 54f, listOf(Spot.LEFT, Spot.RIGHT, Spot.BOTTOM)) { c, s, t -> fuzz(c, s, t) },     // spiky puff, jittery
        Kind("Peepers", orange, 46f, listOf(Spot.GAP)) { c, s, t -> peepers(c, s, t) },                         // just eyes in the dark
        Kind("Squiggle", pink, 70f, listOf(Spot.WALK)) { c, s, t -> squiggle(c, s, t) },                        // wavy worm, crawls
        Kind("Noodle", green, 62f, listOf(Spot.LEFT, Spot.RIGHT)) { c, s, t -> noodle(c, s, t) },              // long neck, sways
        Kind("Daisy", yellow, 56f, listOf(Spot.GAP, Spot.OVER_CARD)) { c, s, t -> daisy(c, s, t) },             // flower, spins in
        Kind("Bean", blue, 56f, listOf(Spot.LEFT, Spot.RIGHT, Spot.OVER_CARD)) { c, s, t -> bean(c, s, t) },   // lazy blue bean, sleepy eyes
    )

    /** Rectangles of cards they can hide behind, in this view's coordinates. Set by Control Center. */
    var anchors: () -> List<View> = { emptyList() }
    var running = false
        set(v) { field = v; if (v) { last = SystemClock.uptimeMillis(); schedule(900) } else { cur = null; removeCallbacks(spawn); invalidate() } }

    private class Life(val kind: Kind, val spot: Spot, val anchor: View?, val ax: Float, val ay: Float, val dur: Float, val flip: Boolean) { var t = 0f }
    private var cur: Life? = null
    private var last = 0L
    private var lastKind = -1
    private val rnd = Random(SystemClock.uptimeMillis())
    private val spawn = Runnable { start() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val loc = IntArray(2); private val myLoc = IntArray(2)
    private val dp = resources.displayMetrics.density

    private fun schedule(ms: Long) { removeCallbacks(spawn); postDelayed(spawn, ms) }

    private fun start() {
        if (!running || width == 0) return
        var k: Int; do { k = rnd.nextInt(kinds.size) } while (k == lastKind && kinds.size > 1)
        lastKind = k
        val kind = kinds[k]
        val cards = anchors().filter { it.isShown && it.width > 0 }
        val spots = kind.spots.filter { it != Spot.OVER_CARD || cards.isNotEmpty() }
        val spot = spots[rnd.nextInt(spots.size)]
        val anchor = if (spot == Spot.OVER_CARD) cards[rnd.nextInt(cards.size)] else null
        val s = kind.size * dp
        val (ax, ay) = when (spot) {
            Spot.OVER_CARD -> (0.15f + rnd.nextFloat() * 0.7f) to 0f            // fraction along the card's top edge
            Spot.BOTTOM -> (s + rnd.nextFloat() * (width - 2 * s)) to height.toFloat()
            Spot.LEFT, Spot.RIGHT -> 0f to (height * (0.25f + rnd.nextFloat() * 0.6f))
            Spot.GAP -> (s + rnd.nextFloat() * (width - 2 * s)) to (height * 0.68f + rnd.nextFloat() * (height * 0.26f))
            Spot.WALK -> 0f to (height - s * 0.55f - rnd.nextFloat() * height * 0.12f)
        }
        val dur = if (spot == Spot.WALK) 9f + rnd.nextFloat() * 4 else 3.2f + rnd.nextFloat() * 2.6f
        cur = Life(kind, spot, anchor, ax, ay, dur, rnd.nextBoolean())
        last = SystemClock.uptimeMillis()
        invalidate()
    }

    /** 0 hidden … 1 fully out, with a little overshoot, for peek in / hold / peek out. */
    private fun reveal(t: Float, dur: Float): Float {
        val inT = 0.55f; val outT = 0.45f
        return when {
            t < inT -> back(t / inT)
            t > dur - outT -> 1f - easeIn(((t - (dur - outT)) / outT).coerceIn(0f, 1f))
            else -> 1f
        }
    }
    private fun back(x: Float): Float { val c = 1.7f; val y = x - 1; return 1 + (c + 1) * y * y * y + c * y * y }
    private fun easeIn(x: Float) = x * x * x

    override fun onDraw(c: Canvas) {
        val life = cur ?: return
        val now = SystemClock.uptimeMillis()
        life.t += ((now - last) / 1000f).coerceIn(0f, 0.05f); last = now
        val k = life.kind; val s = k.size * dp; val r = reveal(life.t, life.dur); val t = life.t
        getLocationInWindow(myLoc)
        c.save()
        when (life.spot) {
            Spot.OVER_CARD -> {
                val a = life.anchor ?: run { cur = null; schedule(500); return }
                a.getLocationInWindow(loc)
                val left = (loc[0] - myLoc[0]).toFloat(); val top = (loc[1] - myLoc[1]).toFloat()
                val x = left + a.width * life.ax
                val y = top + s * 0.62f - r * s * 0.62f            // rises from behind the card's top edge
                c.clipRect(0f, 0f, width.toFloat(), top + Theme0.dp(1))  // stays behind the card
                c.translate(x, y); c.rotate(sin(t * 1.3f) * 6f)
                k.draw(this, c, s, t)
            }
            Spot.BOTTOM -> { c.translate(life.ax, height + s * 0.6f - r * s * 0.95f); c.rotate(sin(t * 1.1f) * 5f); k.draw(this, c, s, t) }
            Spot.LEFT -> { c.translate(-s * 0.7f + r * s * 0.95f, life.ay); c.rotate(90f); k.draw(this, c, s, t) }
            Spot.RIGHT -> { c.translate(width + s * 0.7f - r * s * 0.95f, life.ay); c.rotate(-90f); k.draw(this, c, s, t) }
            Spot.GAP -> {
                val a = (r * 255).toInt().coerceIn(0, 255)
                c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), a)
                c.translate(life.ax, life.ay); val sc = 0.6f + 0.4f * r; c.scale(sc, sc)
                if (k.name == "Daisy") c.rotate((1f - r) * 180f + sin(t) * 8f)
                k.draw(this, c, s, t); c.restore()
            }
            Spot.WALK -> {
                val p = (t / life.dur).coerceIn(0f, 1f)
                val x = if (life.flip) width + s - p * (width + 2 * s) else -s + p * (width + 2 * s)
                c.translate(x, life.ay + abs(sin(t * 5f)) * -dp * 3f)
                if (life.flip) c.scale(-1f, 1f)
                k.draw(this, c, s, t)
            }
        }
        c.restore()
        if (life.t >= life.dur) { cur = null; schedule(1800L + rnd.nextLong(5200)) } else postInvalidateOnAnimation()
    }

    // ---- Shared parts ------------------------------------------------------------------

    /** A pair of googly eyes. look: -1..1 sideways, blink squashes them shut now and then. */
    private fun eyes(c: Canvas, cx: Float, cy: Float, er: Float, gap: Float, t: Float, sleepy: Boolean = false) {
        val look = sin(t * 1.7f) * 0.55f + if (sin(t * 0.6f) > 0.85f) 0.4f else 0f
        val lookY = sin(t * 1.1f + 1f) * 0.25f
        val blink = ((t * 1000).toLong() % 3100) < 130
        val open = if (blink) 0.12f else if (sleepy) 0.55f else 1f
        for (side in listOf(-1, 1)) {
            val x = cx + side * gap
            fill.color = 0xFFFFFFFF.toInt()
            c.drawOval(x - er, cy - er * open, x + er, cy + er * open, fill)
            if (open > 0.3f) { fill.color = 0xFF14161A.toInt(); val pr = er * 0.52f
                c.drawCircle(x + look * er * 0.42f, cy + lookY * er * 0.3f * open + (if (sleepy) er * 0.18f else 0f), pr * open.coerceAtLeast(0.6f), fill)
                fill.color = 0xFFFFFFFF.toInt(); c.drawCircle(x + look * er * 0.42f - pr * 0.35f, cy - pr * 0.35f, pr * 0.28f, fill) }
            if (sleepy) { fill.color = 0x00000000; stroke.color = 0xFF14161A.toInt(); stroke.strokeWidth = er * 0.22f; c.drawLine(x - er, cy - er * 0.55f, x + er, cy - er * 0.55f, stroke) }
        }
    }

    // ---- Characters (drawn around 0,0, about s wide) -------------------------------------

    private fun mochi(c: Canvas, s: Float, t: Float) {       // cloud blob that breathes
        val b = 1f + sin(t * 3f) * 0.04f
        fill.color = green
        c.save(); c.scale(b, 2f - b)
        c.drawCircle(-s * 0.22f, 0f, s * 0.3f, fill); c.drawCircle(s * 0.18f, -s * 0.06f, s * 0.34f, fill)
        c.drawCircle(-s * 0.02f, -s * 0.24f, s * 0.28f, fill); c.drawCircle(s * 0.38f, s * 0.12f, s * 0.2f, fill)
        c.drawRect(-s * 0.4f, 0f, s * 0.5f, s * 0.55f, fill)
        c.restore()
        eyes(c, s * 0.04f, -s * 0.12f, s * 0.11f, s * 0.15f, t)
    }

    private fun boo(c: Canvas, s: Float, t: Float) {          // ghost dome with a little "o" mouth
        fill.color = yellow
        path.reset(); val w = s * 0.46f
        path.moveTo(-w, s * 0.5f); path.lineTo(-w, 0f)
        path.arcTo(RectF(-w, -w, w, w), 180f, 180f)
        path.lineTo(w, s * 0.5f)
        val waves = 4; for (i in waves downTo 1) { val x0 = -w + 2 * w * i / waves; val x1 = -w + 2 * w * (i - 1) / waves; path.quadTo((x0 + x1) / 2, s * (0.5f - 0.12f * (if (i % 2 == 0) 1 else -1) * sin(t * 4f)), x1, s * 0.5f) }
        path.close(); c.drawPath(path, fill)
        eyes(c, 0f, -s * 0.08f, s * 0.1f, s * 0.15f, t)
        fill.color = 0xFF14161A.toInt(); val m = s * (0.06f + 0.025f * abs(sin(t * 2.4f)))
        c.drawOval(-m * 0.8f, s * 0.12f - m, m * 0.8f, s * 0.12f + m, fill)
    }

    private fun fuzz(c: Canvas, s: Float, t: Float) {         // spiky puff that shivers
        fill.color = purple
        path.reset(); val n = 16; val jitter = sin(t * 18f) * 0.02f
        for (i in 0..n * 2) { val a = i * PI.toFloat() / n; val rr = s * (if (i % 2 == 0) 0.5f + jitter else 0.36f); val x = cos(a) * rr; val y = sin(a) * rr; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        path.close(); c.drawPath(path, fill)
        eyes(c, 0f, -s * 0.02f, s * 0.11f, s * 0.14f, t)
    }

    private fun peepers(c: Canvas, s: Float, t: Float) {      // only eyes, in an orange figure-eight
        fill.color = orange
        c.drawCircle(-s * 0.24f, 0f, s * 0.26f, fill); c.drawCircle(s * 0.24f, 0f, s * 0.26f, fill)
        eyes(c, 0f, 0f, s * 0.15f, s * 0.24f, t * 1.3f)
    }

    private fun squiggle(c: Canvas, s: Float, t: Float) {     // wavy worm, the wave travels as it crawls
        stroke.color = pink; stroke.strokeWidth = s * 0.2f
        path.reset(); val len = s * 1.3f
        for (i in 0..24) { val x = -len / 2 + len * i / 24f; val y = sin(i * 0.55f - t * 7f) * s * 0.13f; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        c.drawPath(path, stroke)
        val hx = len / 2; val hy = sin(24 * 0.55f - t * 7f) * s * 0.13f
        fill.color = pink; c.drawCircle(hx, hy, s * 0.15f, fill)
        eyes(c, hx + s * 0.02f, hy - s * 0.04f, s * 0.07f, s * 0.07f, t)
    }

    private fun noodle(c: Canvas, s: Float, t: Float) {       // long neck that sways while it watches
        stroke.color = green; stroke.strokeWidth = s * 0.2f
        val sway = sin(t * 1.6f) * s * 0.22f
        path.reset(); path.moveTo(0f, s * 0.7f); path.cubicTo(-s * 0.2f, s * 0.3f, sway + s * 0.25f, s * 0.05f, sway, -s * 0.3f)
        c.drawPath(path, stroke)
        fill.color = green; c.drawCircle(sway, -s * 0.34f, s * 0.2f, fill)
        eyes(c, sway, -s * 0.38f, s * 0.08f, s * 0.09f, t)
    }

    private fun daisy(c: Canvas, s: Float, t: Float) {        // flower face
        fill.color = yellow
        for (i in 0 until 8) { val a = i * PI.toFloat() / 4 + t * 0.4f; c.drawCircle(cos(a) * s * 0.3f, sin(a) * s * 0.3f, s * 0.17f, fill) }
        c.drawCircle(0f, 0f, s * 0.3f, fill)
        eyes(c, 0f, -s * 0.02f, s * 0.08f, s * 0.11f, t)
    }

    private fun bean(c: Canvas, s: Float, t: Float) {         // lazy bean, half-closed eyes, slow bob
        fill.color = blue
        c.save(); c.rotate(-12f + sin(t * 0.9f) * 6f)
        c.drawRoundRect(-s * 0.3f, -s * 0.5f, s * 0.3f, s * 0.5f, s * 0.3f, s * 0.3f, fill)
        eyes(c, 0f, -s * 0.18f, s * 0.09f, s * 0.12f, t * 0.7f, sleepy = true)
        c.restore()
        @Suppress("UNUSED_VARIABLE") val unused = max(min(0f, 1f), 0f)
    }
}

private object Theme0 { fun dp(v: Int) = v * android.content.res.Resources.getSystem().displayMetrics.density }
