package me.khanamir.lifeos.pals

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * One character's life on the page: wandering, idling, its moves, sitting and lying down, greeting the
 * others, being picked up and thrown, landing. Pure logic (no Android), so it can be tested on any JVM.
 * Units are screen pixels and seconds; [stand] is its standing height on screen.
 */
class Pal(val def: PalDef, var x: Float, private val rnd: Random) {
    enum class S { IDLE, WALK, RUN, MOVE, SITTING, LYING, HELD, AIR }
    var s = S.IDLE; private set
    /** Clip playing now and when it started (the view restarts the clip when this changes). */
    var clip = "idle"; private set
    var clipAt = 0f; private set
    var facing = 1f; private set
    var lift = 0f; private set           // height of the feet above the floor
    var vx = 0f; var vy = 0f
    var rot = 0f; private set            // tilt while held or flying
    var squash = 1f; private set
    var stand = 200f
    var floor = 0f; var width = 0f
    private var until = 0f               // when the current state wants to change
    private var target = 0f
    private var phase = 0                // for sit/lie: 0 going down, 1 staying, 2 getting up
    private var grabDx = 0f; private var grabDy = 0f
    private var lastFx = 0f; private var lastFy = 0f; private var lastFt = 0f
    private var fvx = 0f; private var fvy = 0f
    var wentHigh = false; private set
    /** Something the phone can answer with a buzz: "pick", "land", "move". */
    val events = ArrayList<String>()
    /** Set by the page: someone to greet now. */
    var greet: Pal? = null
    /** True when other characters share the page (set by the [Stage]). */
    var social = false
    /** The scene this character is acting in (see [Stage]); while set, it doesn't wander off on its own. */
    var scene: Any? = null
    /** What it's saying right now, shown in a speech bubble. */
    var bubble: Bubble? = null
    private var knocked = false

    /** A speech bubble: [kind] 0 talk, 1 shout, 2 thought, 3 typing dots. */
    class Bubble(val text: String, val at: Float, val until: Float, val kind: Int)
    fun say(t: Float, text: String, dur: Float = 2.4f, kind: Int = 0) { bubble = Bubble(text, t, t + dur, kind) }
    /** Turns towards a spot on the floor (front-facing clips are mirrored to look that way too). */
    fun face(x0: Float) { if (x0 != x) facing = if (x0 > x) 1f else -1f }
    /** Knocked back in a play-fight: a little hop away, then the hit clip on landing. */
    fun knock(t: Float, dir: Float) { s = S.AIR; vx = dir * stand * 2.2f; vy = -stand * 2.6f; knocked = true; play("air", t); facing = -dir }

    /** Screen pixels per clip pixel. */
    val px get() = stand / def.stand
    val feet get() = floor - lift
    val busy get() = s == S.HELD || s == S.AIR

    private fun play(c: String, t: Float) { val n = if (def.has(c)) c else "idle"; if (n != clip) { clip = n; clipAt = t } }
    private fun restart(c: String, t: Float) { clip = if (def.has(c)) c else "idle"; clipAt = t }

    fun idle(t: Float, rest: Float = 1.5f + rnd.nextFloat() * 3f) { s = S.IDLE; play("idle", t); until = t + rest }

    /** Is (px, py) on this character? Used to pick it up or tap it. */
    fun hit(px0: Float, py0: Float): Boolean {
        val hw = stand * (if (def.side(clip)) 0.45f else 0.30f) * max(1f, def.size)
        return abs(px0 - x) < hw && py0 < feet + stand * 0.08f && py0 > feet - stand * 1.05f
    }

    fun step(t: Float, dt: Float, others: List<Pal>, music: Boolean, night: Boolean) {
        squash += (1f - squash) * min(1f, dt * 10f)
        when (s) {
            S.HELD -> { rot += ((-fvx / stand) * 6f - rot) * min(1f, dt * 8f); rot = rot.coerceIn(-28f, 28f) }
            S.AIR -> {
                vy += stand * 9f * dt
                x += vx * dt; lift -= vy * dt
                rot += (vx / stand) * dt * 40f
                val half = stand * 0.3f
                if (x < half) { x = half; vx = abs(vx) * 0.6f } else if (x > width - half) { x = width - half; vx = -abs(vx) * 0.6f }
                if (lift > floor - stand * 0.2f) wentHigh = true
                if (lift <= 0f && vy > 0f) land(t)
            }
            S.WALK, S.RUN -> {
                val sp = (if (s == S.RUN) def.run else def.walk) * stand
                val d = target - x
                if (abs(d) <= sp * dt) { x = target; idle(t) } else { x += sign(d) * sp * dt; facing = sign(d) }
            }
            S.MOVE -> if (t >= until) idle(t)
            S.SITTING, S.LYING -> {
                val stay = if (s == S.SITTING) "sit" else "lie"; val up = if (s == S.SITTING) "standup" else "lieup"
                when {
                    phase == 0 && t >= until -> { phase = 1; if (def.has(stay)) play(stay, t); until = t + 4f + rnd.nextFloat() * (if (night) 14f else 6f) }
                    phase == 1 && t >= until -> { phase = 2; if (def.has(up)) { restart(up, t); until = t + def.length(up) } else until = t }
                    phase == 2 && t >= until -> idle(t)
                }
            }
            S.IDLE -> {
                if (scene != null) return
                val g = greet
                if (g != null) { greet = null; facing = if (g.x > x) 1f else -1f; move(t, pickMove("greet")); return }
                if (t >= until) decide(t, others, music, night)
            }
        }
        if (s != S.HELD && s != S.AIR) rot += (0f - rot) * min(1f, dt * 10f)
    }

    private fun pickMove(why: String): String {
        val m = def.moves
        if (m.isEmpty()) return "idle"
        if (why == "greet") m.firstOrNull { it == "wave" || it == "cheer" }?.let { return it }
        return m[rnd.nextInt(m.size)]
    }

    fun move(t: Float, m: String, quiet: Boolean = false, loops: Float = 3f) {
        if (!def.has(m) || m == "idle") { idle(t, 1f); return }
        s = S.MOVE; restart(m, t); until = t + def.length(m) * (if (def.loop(m)) loops else 1f); if (!quiet) events.add("move")
    }

    private fun decide(t: Float, others: List<Pal>, music: Boolean, night: Boolean) {
        val r = rnd.nextFloat()
        // With company on the page the stage runs the story: between scenes a character just idles, strolls a
        // little (staying clear of the others) or does a small move, and never flops down at random.
        if (social) {
            when {
                r < 0.35f -> walkTo(t, freeSpot(others), run = false)
                r < 0.50f && def.moves.isNotEmpty() -> move(t, pickMove("self"), quiet = true, loops = 1f)
                else -> idle(t, 2f + rnd.nextFloat() * 3f)
            }
            return
        }
        if (music && def.has("dance") && r < 0.5f) { move(t, "dance"); return }
        when {
            night && r < 0.35f && def.has("liedown") -> lieDown(t)
            r < 0.50f -> walkTo(t, freeSpot(others), run = false)
            r < 0.60f -> walkTo(t, freeSpot(others), run = def.has("run"))
            r < 0.75f && def.moves.isNotEmpty() -> move(t, pickMove("self"))
            r < 0.85f && def.has("sitdown") -> sitDown(t)
            r < 0.89f && def.has("liedown") -> lieDown(t)
            else -> idle(t)
        }
    }

    /** A place on the floor not taken by the others. */
    private fun freeSpot(others: List<Pal>): Float {
        val half = stand * 0.4f
        repeat(8) {
            val c = half + rnd.nextFloat() * (width - 2 * half)
            // Clear of the others, and not walking through anyone on the way.
            val clear = others.none { it !== this && (abs(it.x - c) < stand * 0.9f || (it.x - x) * (it.x - c) < 0) }
            if (clear && abs(c - x) > stand * 0.4f) return c
        }
        return if (social) x else (half + rnd.nextFloat() * (width - 2 * half))
    }

    fun walkTo(t: Float, tx: Float, run: Boolean) {
        target = tx.coerceIn(stand * 0.3f, max(stand * 0.3f, width - stand * 0.3f))
        if (abs(target - x) < 2f) { idle(t); return }
        facing = sign(target - x); s = if (run) S.RUN else S.WALK; play(if (run) "run" else "walk", t)
        if (s == S.RUN && abs(target - x) < stand * 1.5f) { s = S.WALK; play("walk", t) }
    }
    fun sitDown(t: Float) { s = S.SITTING; phase = 0; restart("sitdown", t); until = t + def.length("sitdown") }
    fun lieDown(t: Float) { s = S.LYING; phase = 0; restart("liedown", t); until = t + def.length("liedown") }

    // ---- Touch ----
    fun tap(t: Float) {
        if (s == S.SITTING || s == S.LYING) { phase = 1; until = t; return }   // wakes / stands up
        if (def.moves.isEmpty() || s == S.MOVE || s == S.IDLE && rnd.nextFloat() < 0.3f) hop(t) else move(t, pickMove("tap"))
    }
    fun pet(t: Float) { if (def.moves.isEmpty()) { hop(t); return }; move(t, def.moves.firstOrNull { it == "yes" || it == "thumbs" || it == "cheer" } ?: pickMove("tap")) }
    fun hop(t: Float) { s = S.AIR; vy = -stand * 3.4f; vx = 0f; play("air", t); events.add("move") }

    fun grab(fx: Float, fy: Float, t: Float) {
        s = S.HELD; grabDx = x - fx; grabDy = feet - fy; lastFx = fx; lastFy = fy; lastFt = t; fvx = 0f; fvy = 0f
        play("air", t); squash = 0.85f; wentHigh = false; events.add("pick")
    }
    fun drag(fx: Float, fy: Float, t: Float) {
        val dt = max(0.001f, t - lastFt)
        fvx = fvx * 0.6f + (fx - lastFx) / dt * 0.4f; fvy = fvy * 0.6f + (fy - lastFy) / dt * 0.4f
        lastFx = fx; lastFy = fy; lastFt = t
        x = (fx + grabDx).coerceIn(0f, width); lift = (floor - (fy + grabDy)).coerceAtLeast(0f)
    }
    fun release(t: Float) {
        s = S.AIR
        val cap = stand * 14f
        vx = fvx.coerceIn(-cap, cap); vy = fvy.coerceIn(-cap * 1.2f, cap)
        if (lift <= 0.5f && abs(vy) < stand) { lift = 0f; land(t, soft = true) }
    }
    private fun land(t: Float, soft: Boolean = false) {
        val hard = !soft && (vy > stand * 7f || wentHigh)
        lift = 0f; vx = 0f; vy = 0f; rot = 0f; squash = if (soft) 0.92f else 0.72f; events.add("land")
        if ((hard || knocked) && def.has("hit")) { s = S.MOVE; restart("hit", t); until = t + def.length("hit") } else idle(t, 0.8f + rnd.nextFloat())
        knocked = false
        wentHigh = false
    }

    /** Thrown out of the top: the page shows a marker where it will come down. */
    fun offTop() = s == S.AIR && feet - stand * 1.05f < 0
}
