package me.khanamir.lifeos.buddy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/*
 * Pompom's brain: everything he does, as plain Kotlin with no Android classes, so the exact same code runs
 * on the phone and in an offline test that renders his behaviour to video for checking.
 *
 * He lives on a transparent page: one invisible floor near the bottom, moving left and right only.
 * His look comes from rendered clips (PompomClips): all share a 584 × 680 frame with the feet on y = 654
 * and a standing height of 460 clip pixels. Times are in seconds, positions in screen pixels.
 */
class PompomBrain {
    // ---- Clip facts (measured from the clips) ----
    class Clip(val frames: Int, val loop: Boolean, val foot: Float, val left: Float, val right: Float, val top: Float)
    companion object {
        const val FW = 584f; const val FH = 680f; const val BASE = 654f; const val STAND = 460f
        const val FRAME = 0.083f                    // seconds per frame (12 fps, as encoded)
        /** The held still: feet at 549; picked up by the raised paws, around (292, 150). */
        const val HELD_BOTTOM = 549f; const val GRAB_X = 292f; const val GRAB_Y = 150f
        val CLIPS = mapOf(
            "stand" to Clip(73, true, 180f, 123f, 436f, 186f), "sit" to Clip(91, true, 238f, 142f, 420f, 228f),
            "walk" to Clip(14, true, 149f, 183f, 416f, 185f), "run" to Clip(20, true, 122f, 157f, 427f, 176f),
            "dance" to Clip(88, false, 166f, 110f, 465f, 149f), "jump" to Clip(39, false, 179f, 107f, 482f, 109f),
            "giggle" to Clip(56, false, 167f, 149f, 431f, 190f), "sleep" to Clip(96, true, 218f, 143f, 434f, 206f),
            "wave" to Clip(61, false, 155f, 141f, 443f, 211f), "curious" to Clip(79, false, 161f, 135f, 443f, 182f),
            "roll" to Clip(49, false, 218f, 97f, 489f, 245f), "held" to Clip(1, true, 218f, 112f, 476f, 106f))
        /** Feet speed in the walk and run clips, in standing heights per second (so the feet don't slide). */
        const val WALK_SPEED = 0.35f; const val RUN_SPEED = 0.50f
        fun dur(name: String) = (CLIPS[name]?.frames ?: 1) * FRAME
    }

    enum class Act { SIT, STAND, WALK, ONCE, SLEEP, DANCE, PET, HELD, AIR, ROLL }

    /** One thing to draw: a clip at a frame, placed by its feet, with squash, rotation and mirroring. */
    class Layer {
        var name = ""; var startedAt = 0f; var frame = 0; var alpha = 1f
        var x = 0f; var feet = 0f; var px = 1f; var mirror = false
        var rot = 0f; var pivotX = 0f; var pivotY = 0f; var sx = 1f; var sy = 1f
        var base = BASE
    }

    // ---- Page ----
    var w = 1080f; private set; var h = 1800f; private set
    val floor get() = h * 0.9f
    /** Screen pixels per clip pixel. */
    val px get() = min(h * 0.34f, w * 0.62f) / STAND
    private val standH get() = STAND * px
    private val margin get() = 150f * px

    // ---- State ----
    var act = Act.SIT; private set
    var x = 0f; private set
    private var lift = 0f; private var vx = 0f; private var vy = 0f
    private var rot = 0f; private var rotV = 0f
    private var swing = 0f; private var swingV = 0f
    private var facing = 1f
    private var target = 0f; private var running = false
    private var base = Act.SIT                      // where one-shots return to
    private var actUntil = 0f
    private var nextIdle = 6f
    private var sq = 0f; private var sqV = 0f       // squash spring
    var music = false; var night = false
    private var lastTouch = 0f
    // Clip and crossfade.
    private var cur = "sit"; private var curAt = 0f
    private var prev: String? = null; private var prevAt = 0f; private var fadeAt = -9f
    private var fade = 0.16f
    /** Front-facing poses blend into each other; anything else (side view, held, rolling) swaps inside a quick squash pop. */
    private val FRONT = setOf("sit", "stand", "wave", "giggle", "curious", "dance", "jump", "sleep")
    // Touch.
    private var downX = 0f; private var downY = 0f; private var downAt = 0f; private var onBody = false; private var moved = false
    private var fx = 0f; private var fy = 0f; private var fvx = 0f; private var fvy = 0f; private var ft = 0f
    private var grabT = 0f; private var grabFromX = 0f; private var grabFromY = 0f
    private val taps = ArrayList<Float>()
    private var pendingTap = -1f
    private var rnd = 0x2545F491L
    private fun rand(): Float { rnd = (rnd * 6364136223846793005L + 1442695040888963407L); return ((rnd ushr 33) and 0xFFFFFF).toFloat() / 0xFFFFFF }

    var said: String = "Sitting pretty"; private set
    /** Moments the phone can answer with a little buzz: "pick", "land", "roll", "boop", "jump", "pet". */
    val events = ArrayList<String>()

    fun size(width: Float, height: Float) { w = width; h = height; if (x == 0f) x = w / 2 }

    // ---- Clip choice ----
    private fun clip(name: String, t: Float, restart: Boolean = false) {
        if (name == cur && !restart) return
        if (name != cur) {
            prev = cur; prevAt = curAt; fadeAt = t
            if (cur in FRONT && name in FRONT) fade = 0.16f else { fade = 0f; sqV += 6f }   // clean cut, hidden in a squash pop
        }
        cur = name; curAt = t
    }
    private fun go(a: Act, t: Float) {
        // Coming back to rest after anything else: stay calm a while before doing something on his own.
        if ((a == Act.SIT || a == Act.STAND) && act != Act.SIT && act != Act.STAND) nextIdle = max(nextIdle, t + 8f + rand() * 4f)
        act = a
        when (a) {
            Act.SIT -> { clip("sit", t); base = Act.SIT; said = "Sitting pretty" }
            Act.STAND -> { clip("stand", t); base = Act.STAND; said = "Just standing here" }
            Act.SLEEP -> { clip("sleep", t); said = "Asleep" }
            Act.DANCE -> { clip("dance", t, true); actUntil = t + dur("dance"); said = "Dancing" }
            else -> {}
        }
    }
    /** Plays a one-shot clip, then returns to sitting or standing. */
    private fun once(name: String, t: Float, line: String) {
        act = Act.ONCE; clip(name, t, true); actUntil = t + dur(name) - 0.05f; said = line
    }

    // ---- Behaviour ----
    fun enter(t: Float, awaySec: Float) { lastTouch = t; nextIdle = t + 5f; if (awaySec > 60f && act == Act.SIT) once("wave", t, "Hi!") }

    fun step(t: Float, dt0: Float) {
        val dt = dt0.coerceIn(0f, 0.05f)
        // Squash spring.
        sqV += (-sq * 260f - sqV * 13f) * dt; sq += sqV * dt
        when (act) {
            Act.HELD -> held(t, dt)
            Act.AIR -> air(t, dt)
            Act.ROLL -> rolling(t, dt)
            Act.WALK -> {
                val sp = (if (running) RUN_SPEED else WALK_SPEED) * standH
                val d = target - x
                if (abs(d) <= sp * dt) { x = target; go(Act.STAND, t); actUntil = t + 1.4f }
                else { facing = sign(d); x += facing * sp * dt }
            }
            Act.ONCE -> if (t >= actUntil) go(base, t)
            Act.PET -> if (t >= actUntil) { clip("giggle", t, true); actUntil = t + dur("giggle") - 0.05f }
            Act.DANCE -> { if (!music) go(Act.SIT, t) else if (t >= actUntil) { clip("dance", t, true); actUntil = t + dur("dance") - 0.05f } }
            Act.SLEEP -> if (!night) { once("curious", t, "Good morning") }
            Act.STAND -> { if (t >= actUntil && actUntil > 0f) { actUntil = 0f; go(Act.SIT, t) }; idle(t) }
            Act.SIT -> idle(t)
        }
        // A single tap waits a moment in case it's a double tap.
        if (pendingTap > 0f && t - pendingTap > 0.28f) { pendingTap = -1f; boop(t) }
        if (act != Act.AIR && act != Act.HELD) { rot += (0f - rot) * min(1f, dt * 14f) }
    }

    private fun idle(t: Float) {
        if (music) { go(Act.DANCE, t); return }
        if (night && t - lastTouch > 25f) { go(Act.SLEEP, t); return }
        if (t < nextIdle) return
        nextIdle = t + 10f + rand() * 12f
        val r = rand()
        when {
            r < 0.3f -> once("curious", t, "What's that?")
            r < 0.52f && act == Act.SIT -> { go(Act.STAND, t); actUntil = t + 5f + rand() * 4f }
            r < 0.78f -> { val tx = margin + rand() * (w - 2 * margin); if (abs(tx - x) > w * 0.2f) walk(tx, t) }
            r < 0.88f -> once("wave", t, "Hi!")
            else -> {}
        }
    }

    private fun walk(tx: Float, t: Float) {
        target = tx.coerceIn(margin, w - margin); running = abs(target - x) > w * 0.45f
        facing = sign(target - x); act = Act.WALK; clip(if (running) "run" else "walk", t); said = if (running) "Coming!" else "On my way"
    }

    private fun boop(t: Float) { events.add("boop"); sqV += 7f; if (act == Act.SIT || act == Act.STAND) said = "Boop" }

    // ---- Touch ----
    fun hit(px0: Float, py0: Float): Boolean {
        val c = CLIPS[cur] ?: return false
        val k = px; val feet = floor - lift
        val l = x + (c.left - FW / 2) * k; val r = x + (c.right - FW / 2) * k
        val top = feet - (BASE - c.top) * k
        val pad = 24f * k
        return px0 in (l - pad)..(r + pad) && py0 in (top - pad)..(feet + pad)
    }

    fun down(px0: Float, py0: Float, t: Float): Boolean {
        downX = px0; downY = py0; downAt = t; moved = false; lastTouch = t; nextIdle = max(nextIdle, t + 10f)
        fx = px0; fy = py0; fvx = 0f; fvy = 0f; ft = t
        onBody = act != Act.AIR && hit(px0, py0)
        if (act == Act.SLEEP && onBody) { once("curious", t, "Five more minutes"); onBody = false }
        return onBody
    }

    fun move(px0: Float, py0: Float, t: Float) {
        val dtt = max(0.008f, t - ft)
        fvx = fvx * 0.5f + (px0 - fx) / dtt * 0.5f; fvy = fvy * 0.5f + (py0 - fy) / dtt * 0.5f
        fx = px0; fy = py0; ft = t
        if (!onBody) return
        val dx = px0 - downX; val dy = py0 - downY
        if (!moved && hypot(dx, dy) > 34f * px) {
            moved = true
            // A very quick flick rolls him (sideways flicks usually turn the page first, see PompomView).
            if (t - downAt < 0.15f && abs(dx) > abs(dy) * 1.4f) startRoll(sign(dx), abs(fvx), t)
            else if (act != Act.ROLL) { act = Act.HELD; events.add("pick"); clip("held", t); grabT = t; grabFromX = x; grabFromY = floor - lift - (HELD_BOTTOM - GRAB_Y) * px; swing = 0f; swingV = 0f; lastGx = x; handV = 0f; lastHandV = 0f; said = "Put me down!" }
        }
    }

    /** The touch was taken over (a page swipe): only finish a pick-up; never walk. */
    fun cancel(t: Float) { if (act == Act.HELD) release(t) else if (act == Act.PET) { act = Act.ONCE; actUntil = curAt + dur("giggle") - 0.05f }; moved = true }

    fun up(px0: Float, py0: Float, t: Float) {
        if (act == Act.HELD) { release(t); return }
        if (act == Act.PET) { act = Act.ONCE; actUntil = curAt + dur("giggle") - 0.05f; said = "Hehe"; return }
        if (moved) return
        if (onBody) {
            taps.removeAll { t - it > 1.6f }; taps.add(t)
            if (taps.size >= 3) { taps.clear(); pendingTap = -1f; once("giggle", t, "That tickles!") }
            else if (pendingTap > 0f && t - pendingTap < 0.3f) { pendingTap = -1f; if (act == Act.SIT || act == Act.STAND || act == Act.ONCE) { events.add("jump"); once("jump", t, "Wheee") } }
            else pendingTap = t
        } else if (act == Act.SIT || act == Act.STAND || act == Act.WALK || act == Act.ONCE || act == Act.DANCE) {
            if (py0 > floor - standH * 1.6f) walk(px0, t)
        }
    }

    /** Called while the finger rests on him without moving: after a moment, petting. */
    fun press(t: Float) {
        if (onBody && !moved && act != Act.HELD && act != Act.PET && t - downAt > 0.45f && act != Act.AIR && act != Act.ROLL) {
            act = Act.PET; events.add("pet"); clip("giggle", t, true); actUntil = t + dur("giggle") - 0.05f; said = "Hehe, that tickles"; pendingTap = -1f; taps.clear()
        }
    }

    fun shake(t: Float) { if (act != Act.HELD && act != Act.AIR && act != Act.ROLL) startRoll(if (rand() < 0.5f) -1f else 1f, standH * 0.4f, t) }

    // ---- Holding, throwing, rolling ----
    private fun held(t: Float, dt: Float) {
        // The grab point glides to the finger, then follows it; the body swings below like a pendulum.
        val g = min(1f, (t - grabT) / 0.12f); val e = g * g * (3 - 2 * g)
        val gx = grabFromX + (fx - grabFromX) * e; val gy = grabFromY + (fy - grabFromY) * e
        // Pendulum driven by how the hand accelerates sideways: moving right swings the feet left, then back.
        val L = (HELD_BOTTOM - GRAB_Y) * px * 0.75f
        val grav = standH * 9f
        val hv = if (dt > 0f) (gx - lastGx) / dt else 0f
        handV += (hv - handV) * min(1f, dt * 25f)
        val acc = if (dt > 0f) (handV - lastHandV) / dt else 0f
        lastGx = gx; lastHandV = handV
        swingV += (-(grav / L) * sin(swing) - swingV * 2.6f - acc / L * 0.8f) * dt
        swing = (swing + swingV * dt).coerceIn(-1.0f, 1.0f)
        x = gx.coerceIn(margin * 0.6f, w - margin * 0.6f); val feet = max(gy + (HELD_BOTTOM - GRAB_Y) * px, standH * 1.05f)
        lift = max(0f, floor - feet)
        rot = swing * 57.3f
    }
    private var lastGx = 0f; private var handV = 0f; private var lastHandV = 0f

    private fun release(t: Float) {
        act = Act.AIR
        // Up to about twice the screen's height: out of sight for a moment, never gone for long.
        vx = fvx.coerceIn(-standH * 6f, standH * 6f); vy = fvy.coerceIn(-standH * 10f, standH * 7f)
        wentUp = false
        rotV = vx / standH * 90f + swingV * 40f
        said = "Wheee"
    }

    private var wentUp = false
    /** He's above the top of the screen (thrown up): the view shows a little marker where he'll come down. */
    fun offTop(): Boolean = act == Act.AIR && floor - lift - standH * 1.05f < 0f

    private fun air(t: Float, dt: Float) {
        vy += standH * 9f * dt
        x += vx * dt; lift -= vy * dt
        rot += rotV * dt; rotV *= 0.99f
        if (x < margin) { x = margin; vx = -vx * 0.5f; rotV = -rotV * 0.6f } else if (x > w - margin) { x = w - margin; vx = -vx * 0.5f; rotV = -rotV * 0.6f }
        // No ceiling: a strong throw sends him out of the top of the screen; gravity brings him back down.
        if (lift > floor - standH && !wentUp && vy < 0f) { wentUp = true }
        if (lift <= 0f) {
            lift = 0f
            val impact = vy
            sqV += min(14f, impact / standH * 1.6f); events.add("land")
            if (impact > standH * 3.4f || abs(rot % 360f) > 60f) startRoll(if (vx != 0f) sign(vx) else 1f, max(abs(vx) * 0.6f, standH * 0.5f), t)
            else { vx = 0f; vy = 0f; go(Act.SIT, t); said = if (wentUp) "I touched the sky!" else "Phew" }
        }
    }

    private var rollDir = 1f; private var rollV = 0f
    private fun startRoll(dir: Float, speed: Float, t: Float) {
        events.add("roll"); act = Act.ROLL; rollDir = dir; rollV = speed.coerceIn(standH * 0.5f, standH * 1.6f); lift = 0f; rot = 0f
        clip("roll", t, true); actUntil = t + dur("roll") - 0.05f; said = "Rolling!"
    }
    private fun rolling(t: Float, dt: Float) {
        // The clip rolls over between about 0.4 s and 2.6 s; he travels only then, slowing down.
        val ct = t - curAt
        if (ct in 0.35f..2.7f) { x += rollDir * rollV * dt; rollV *= exp(-dt * 0.9f) }
        if (x < margin || x > w - margin) { x = x.coerceIn(margin, w - margin); rollDir = -rollDir; sqV += 3f }
        if (t >= actUntil) { go(Act.SIT, t); said = "Dizzy…" }
    }

    // ---- What to draw ----
    private val curL = Layer(); private val prevL = Layer()
    /** Layers to draw back to front (the outgoing clip first, while crossfading). */
    fun layers(t: Float): List<Layer> {
        val out = ArrayList<Layer>(2)
        val a = if (fade <= 0f) 1f else ((t - fadeAt) / fade).coerceIn(0f, 1f); val e = a * a * (3 - 2 * a)
        val p = prev
        if (p != null && a < 1f) { fill(prevL, p, prevAt, t, 1f - e); out.add(prevL) } else prev = null
        fill(curL, cur, curAt, t, if (p != null && a < 1f) e else 1f); out.add(curL)
        return out
    }

    private fun fill(l: Layer, name: String, at: Float, t: Float, alpha: Float) {
        val c = CLIPS[name]!!
        val n = ((t - at) / FRAME).toInt()
        l.name = name; l.startedAt = at; l.alpha = alpha
        l.frame = if (c.loop) n % c.frames else min(n, c.frames - 1)
        l.px = px; l.x = x; l.feet = floor - lift
        l.mirror = when (name) { "walk", "run" -> facing < 0; "roll" -> rollDir > 0; else -> false }
        l.base = if (name == "held") HELD_BOTTOM else BASE
        val q = sq.coerceIn(-0.3f, 0.3f); l.sx = 1f + q * 0.5f; l.sy = 1f - q * 0.5f
        l.rot = if (name == "held") rot else 0f
        if (act == Act.HELD) { l.pivotX = x; l.pivotY = l.feet - (HELD_BOTTOM - GRAB_Y) * px }        // swings from the paws
        else { l.pivotX = x; l.pivotY = l.feet - (HELD_BOTTOM - 360f) * px }                          // spins about the middle
    }

    /** Shadow on the floor: centre x, width, darkness. Shrinks and fades as he rises (and during the jump clip's own jump). */
    fun shadow(t: Float): FloatArray {
        val c = CLIPS[cur]!!
        var up = lift
        if (cur == "jump") { val f = min(((t - curAt) / FRAME).toInt(), JUMP_UP.size - 1); up += JUMP_UP[f] * px }
        val k = (1f - up / (standH * 1.4f)).coerceIn(0.25f, 1f)
        val wd = c.foot * px * 0.62f * (0.6f + 0.4f * k)
        return floatArrayOf(x, floor, wd, 0.42f * k)
    }

    /** How high the jump clip lifts his feet, per frame (clip pixels), so the shadow follows. */
    private val JUMP_UP = floatArrayOf(1f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 15f, 48f, 85f, 97f, 100f, 102f, 104f, 105f, 106f, 105f, 101f, 95f, 73f, 47f, 19f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
}
