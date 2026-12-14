package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Arcade games (v2.21): each level has a clear target, and they pause when you leave the page. */
object Arcade2 {
    val defs: List<GameDef> = listOf(
        GameDef("snake", "Snake", "Swipe to steer. Eat to grow to the target length; don't hit walls or yourself") { c, l, h -> SnakeGame(c, l, h) },
        GameDef("race", "Car race", "Tap left or right to change lanes. Reach the finish without a crash") { c, l, h -> RaceGame(c, l, h) },
        GameDef("tower", "Block tower", "Tap to drop the sliding block. What hangs over is cut off. Build to the target height") { c, l, h -> TowerGame(c, l, h) },
        GameDef("bridge", "Stick bridge", "Hold to grow the stick, let go to lay it down. Reach every platform") { c, l, h -> BridgeGame(c, l, h) },
    )
}

/** Shared frame clock and pause screen for the moving games. */
abstract class MovingGame(ctx: Context, level: Int, host: GameHost, salt: String) : GameBoard(ctx, level, host, salt) {
    override val endless = true
    protected var started = false
    protected var paused = false
    private var last = 0L
    override fun pause() { if (started && !over) { paused = true; animate(false); invalidate() } }
    /** Seconds since the last frame, capped so a hiccup never teleports anything. */
    protected fun dt(): Float { val now = SystemClock.uptimeMillis(); val d = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.05f); last = now; return d }
    protected fun go() { started = true; paused = false; last = 0L; animate(true) }
    protected fun overlay(c: Canvas, t: String) {
        fill.color = Theme.withAlpha(p.bg, 0.55f); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        centerText(c, t, width / 2f, height / 2f, Theme.dp(18), p.text1)
    }
    /** Starts or resumes on a tap; true when the tap was used for that. */
    protected fun startTap(e: MotionEvent): Boolean {
        if (over) return true
        if (!started || paused) { if (e.actionMasked == MotionEvent.ACTION_UP) go(); return true }
        return false
    }
}

// ======================================================================================================
// Snake
// ======================================================================================================
class SnakeGame(ctx: Context, level: Int, host: GameHost) : MovingGame(ctx, level, host, "snake") {
    private val n = 16
    private val target = (5 + level * 2).coerceAtMost(48)
    private val stepSec = (0.18f - level * 0.004f).coerceAtLeast(0.075f)
    private val walls = HashSet<Int>()
    private val body = ArrayDeque<Int>()
    private var dir = 1; private var nextDir = 1        // 0 up, 1 right, 2 down, 3 left
    private var food = -1
    private var acc = 0f
    private var downX = 0f; private var downY = 0f; private var swiped = false

    init {
        val start = 8 * n + 4
        repeat(((level - 3) * 2).coerceIn(0, 30)) {
            val w = rnd.nextInt(n * n); val x = w % n; val y = w / n
            if (y != 8 && x != 0 && x != n - 1) walls.add(w)
        }
        body.addLast(start); body.addLast(start - 1); body.addLast(start - 2)
        spawn(); host.status("Length 3 of $target · tap to start")
    }
    private fun spawn() { val free = (0 until n * n).filter { it !in walls && it !in body }; food = free[rnd.nextInt(free.size)] }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (startTap(e)) { invalidate(); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiped = false }
            MotionEvent.ACTION_MOVE -> if (!swiped) {
                val dx = e.x - downX; val dy = e.y - downY
                if (abs(dx) > Theme.dp(22) || abs(dy) > Theme.dp(22)) {
                    val d = if (abs(dx) > abs(dy)) (if (dx > 0) 1 else 3) else (if (dy > 0) 2 else 0)
                    if ((d + 2) % 4 != dir) { nextDir = d; host.tick() }
                    swiped = true
                }
            }
        }
        return true
    }

    private fun step() {
        dir = nextDir
        val h = body.first(); val x = h % n; val y = h / n
        val nx = x + intArrayOf(0, 1, 0, -1)[dir]; val ny = y + intArrayOf(-1, 0, 1, 0)[dir]
        if (nx !in 0 until n || ny !in 0 until n) { finishLose("Hit the wall · length ${body.size}"); return }
        val nh = ny * n + nx
        val grows = nh == food
        if (nh in walls || (nh in body && !(nh == body.last() && !grows))) { finishLose("Crashed · length ${body.size}"); return }
        body.addFirst(nh)
        if (grows) { host.tick(); if (body.size >= target) { finishWin(); return }; spawn() } else body.removeLast()
        host.status("Length ${body.size} of $target")
    }

    override fun draw2(c: Canvas) {
        val b = square(); val cs = b.width() / n
        if (started && !paused && !over) { acc += dt(); while (acc >= stepSec && !over) { acc -= stepSec; step() } }
        rr(c, b, Theme.dp(14), p.surface)
        for (w in walls) rr(c, RectF(b.left + (w % n) * cs + 1, b.top + (w / n) * cs + 1, b.left + (w % n + 1) * cs - 1, b.top + (w / n + 1) * cs - 1), cs * 0.2f, p.surface3)
        fill.color = GameColors.of(3); c.drawCircle(b.left + (food % n + 0.5f) * cs, b.top + (food / n + 0.5f) * cs, cs * 0.36f, fill)
        body.forEachIndexed { i, s ->
            val a = 1f - i.toFloat() / (body.size + 4)
            rr(c, RectF(b.left + (s % n) * cs + cs * 0.08f, b.top + (s / n) * cs + cs * 0.08f, b.left + (s % n + 1) * cs - cs * 0.08f, b.top + (s / n + 1) * cs - cs * 0.08f), cs * 0.3f, Theme.withAlpha(p.accent, 0.45f + 0.55f * a))
        }
        if (!started) overlay(c, "Tap to start · swipe to steer") else if (paused) overlay(c, "Paused · tap to go on")
    }
}

// ======================================================================================================
// Car race: three lanes, dodge the traffic until the finish line.
// ======================================================================================================
class RaceGame(ctx: Context, level: Int, host: GameHost) : MovingGame(ctx, level, host, "race") {
    private val goal = 500f + level * 160f                     // metres
    private var dist = 0f
    private var speed = 18f + level * 1.2f                     // lanes-lengths per second, scaled below
    private var lane = 1; private var laneX = 1f
    private class Car(var lane: Int, var y: Float, val color: Int)
    private val traffic = ArrayList<Car>()
    private var spawnIn = 0.6f
    private var road = 0f

    init { host.status("0 of ${goal.toInt()} m · tap to start") }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (startTap(e)) { invalidate(); return true }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { lane = if (e.x < width / 2f) (lane - 1).coerceAtLeast(0) else (lane + 1).coerceAtMost(2); host.tick() }
        return true
    }

    override fun draw2(c: Canvas) {
        val w = min(width.toFloat(), height * 0.62f); val left = (width - w) / 2; val laneW = w / 3; val h = height.toFloat()
        val carH = laneW * 1.45f; val carW = laneW * 0.62f
        if (started && !paused && !over) {
            val d = dt()
            val pxPerSec = speed * Theme.dp(14)
            dist += speed * d * 2.2f; speed += d * 0.35f; road = (road + pxPerSec * d) % Theme.dp(60)
            laneX += (lane - laneX) * min(1f, d * 14f)
            spawnIn -= d
            if (spawnIn <= 0) {
                val busy = traffic.filter { it.y < carH * 1.6f }.map { it.lane }.toSet()
                val free = (0..2).filter { it !in busy }
                if (free.size >= 2) traffic.add(Car(free[rnd.nextInt(free.size)], -carH, GameColors.of(1 + rnd.nextInt(8))))
                spawnIn = (1.1f - level * 0.02f).coerceAtLeast(0.42f) * (0.7f + rnd.nextFloat() * 0.6f) * (20f / speed)
            }
            traffic.forEach { it.y += pxPerSec * 0.55f * d }
            traffic.removeAll { it.y > h + carH }
            val py = h - carH - Theme.dp(18)
            val px = left + laneX * laneW + (laneW - carW) / 2
            if (traffic.any { t -> val tx = left + t.lane * laneW + (laneW - carW) / 2; abs(tx - px) < carW * 0.85f && t.y + carH * 0.9f > py && t.y < py + carH * 0.9f }) { finishLose("Crashed at ${dist.toInt()} m") }
            host.status("${dist.toInt()} of ${goal.toInt()} m")
            if (dist >= goal) finishWin()
        }
        // Road.
        rr(c, RectF(left, 0f, left + w, h), Theme.dp(12), 0xFF1E2024.toInt())
        line.color = Theme.withAlpha(0xFFFFFFFF.toInt(), 0.35f); line.strokeWidth = Theme.dp(3)
        for (i in 1..2) { var y = -Theme.dp(60) + road; while (y < h) { c.drawLine(left + i * laneW, y, left + i * laneW, y + Theme.dp(28), line); y += Theme.dp(60) } }
        // Finish line when close.
        val toGo = goal - dist
        if (toGo < 60) { val fy = h - carH - Theme.dp(18) - toGo * Theme.dp(6); for (k in 0 until 12) { fill.color = if (k % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(); c.drawRect(left + k * w / 12, fy, left + (k + 1) * w / 12, fy + Theme.dp(10), fill) } }
        for (t in traffic) car(c, left + t.lane * laneW + (laneW - carW) / 2, t.y, carW, carH, t.color)
        car(c, left + laneX * laneW + (laneW - carW) / 2, h - carH - Theme.dp(18), carW, carH, 0xFFE5484D.toInt())
        if (!started) overlay(c, "Tap to start · tap a side to change lane") else if (paused) overlay(c, "Paused · tap to go on")
    }
    private fun car(c: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int) {
        rr(c, RectF(x, y, x + w, y + h), w * 0.25f, col)
        fill.color = Theme.withAlpha(0xFF000000.toInt(), 0.3f)
        c.drawRoundRect(RectF(x + w * 0.15f, y + h * 0.2f, x + w * 0.85f, y + h * 0.36f), w * 0.1f, w * 0.1f, fill)
        c.drawRoundRect(RectF(x + w * 0.15f, y + h * 0.66f, x + w * 0.85f, y + h * 0.78f), w * 0.1f, w * 0.1f, fill)
    }
}

// ======================================================================================================
// Block tower: a block slides above the stack; tap to drop it. The overhang is cut off.
// ======================================================================================================
class TowerGame(ctx: Context, level: Int, host: GameHost) : MovingGame(ctx, level, host, "tower") {
    private val target = (8 + level * 2).coerceAtMost(50)
    private class Slab(val x: Float, val w: Float, val color: Int)
    private val stack = ArrayList<Slab>()
    private var curX = 0f; private var curW = 0f; private var curDir = 1f
    private var speed = 0f
    private var camera = 0f
    private class Chip(var x: Float, var y: Float, val w: Float, var vy: Float, val color: Int)
    private val chips = ArrayList<Chip>()
    private var perfectAt = 0L

    init { host.status("0 of $target · tap to start") }
    private fun slabH() = min(width.toFloat(), height.toFloat()) / 14f
    private fun ensure() {
        if (stack.isEmpty() && width > 0) {
            val w = width * 0.5f; stack.add(Slab((width - w) / 2, w, GameColors.of(0)))
            curW = w; curX = 0f; speed = width * (0.42f + level * 0.025f)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        ensure()
        if (startTap(e)) { invalidate(); return true }
        if (e.actionMasked != MotionEvent.ACTION_DOWN) return true
        val top = stack.last()
        val l = maxOf(curX, top.x); val r = minOf(curX + curW, top.x + top.w)
        if (r - l <= 0) { finishLose("Missed · ${stack.size - 1} high"); return true }
        val perfect = abs(curX - top.x) < Theme.dp(4)
        val nx = if (perfect) top.x else l; val nw = if (perfect) top.w else r - l
        val h = slabH(); val y = height - (stack.size + 1) * h
        if (!perfect) {
            if (curX < top.x) chips.add(Chip(curX, y, top.x - curX, 0f, GameColors.of(stack.size)))
            if (curX + curW > top.x + top.w) chips.add(Chip(top.x + top.w, y, curX + curW - (top.x + top.w), 0f, GameColors.of(stack.size)))
            host.tick()
        } else { perfectAt = SystemClock.uptimeMillis(); host.thud() }
        stack.add(Slab(nx, nw, GameColors.of(stack.size)))
        curW = nw; curX = if (curDir > 0) -curW else width.toFloat(); speed *= 1.025f
        host.status("${stack.size - 1} of $target")
        if (stack.size - 1 >= target) finishWin()
        return true
    }

    override fun draw2(c: Canvas) {
        ensure(); if (stack.isEmpty()) return
        val h = slabH()
        val d = if (started && !paused && !over) dt() else 0f
        curX += curDir * speed * d
        if (curX + curW > width) { curX = width - curW; curDir = -1f } else if (curX < 0) { curX = 0f; curDir = 1f }
        val want = ((stack.size + 2) * h - height * 0.7f).coerceAtLeast(0f)
        camera += (want - camera) * min(1f, d * 6f + if (d == 0f) 1f else 0f)
        c.save(); c.translate(0f, camera)
        stack.forEachIndexed { i, s -> slab(c, s.x, height - (i + 1) * h, s.w, h, s.color) }
        if (!over) slab(c, curX, height - (stack.size + 1) * h, curW, h, GameColors.of(stack.size))
        chips.forEach { ch -> ch.vy += Theme.dp(1600) * d; ch.y += ch.vy * d; slab(c, ch.x, ch.y, ch.w, h, Theme.withAlpha(ch.color, 0.8f)) }
        chips.removeAll { it.y - camera > height + h }
        c.restore()
        if (SystemClock.uptimeMillis() - perfectAt < 400) centerText(c, "Perfect", width / 2f, height * 0.18f, Theme.dp(20), p.accent)
        if (!started) overlay(c, "Tap to start · tap to drop") else if (paused) overlay(c, "Paused · tap to go on")
    }
    private fun slab(c: Canvas, x: Float, y: Float, w: Float, h: Float, col: Int) {
        rr(c, RectF(x, y + 1, x + w, y + h - 1), h * 0.18f, col)
        fill.color = Theme.withAlpha(0xFFFFFFFF.toInt(), 0.2f); c.drawRect(x + h * 0.15f, y + h * 0.15f, x + w - h * 0.15f, y + h * 0.35f, fill)
    }
}

// ======================================================================================================
// Stick bridge: hold to grow a stick, let go and it falls flat. Land its tip on the next platform.
// ======================================================================================================
class BridgeGame(ctx: Context, level: Int, host: GameHost) : MovingGame(ctx, level, host, "bridge") {
    private val target = (5 + level).coerceAtMost(30)
    private class Plat(val x: Float, val w: Float)
    private val plats = ArrayList<Plat>()
    private var done = 0
    private var stick = 0f; private var angle = 0f
    private var phase = 0          // 0 waiting, 1 growing, 2 falling, 3 walking, 4 falling off, 5 shifting
    private var walkerX = 0f; private var walkerY = 0f; private var shift = 0f; private var shiftTo = 0f

    init { host.status("0 of $target · hold to grow the stick") }
    private fun ground() = height * 0.72f
    private fun ensure() {
        if (plats.isEmpty() && width > 0) {
            plats.add(Plat(0f, width * 0.22f)); addPlat()
            walkerX = plats[0].x + plats[0].w - Theme.dp(14)
        }
    }
    private fun addPlat() {
        val prev = plats.last()
        val minW = (width * 0.16f - level * width * 0.004f).coerceAtLeast(width * 0.05f)
        val w = minW + rnd.nextFloat() * width * 0.1f
        val gap = width * (0.12f + rnd.nextFloat() * (0.25f + min(level, 20) * 0.01f))
        plats.add(Plat(prev.x + prev.w + gap, w))
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        ensure()
        if (!started) { if (e.actionMasked == MotionEvent.ACTION_DOWN) { go(); phase = 1 }; return true }
        if (paused) { if (e.actionMasked == MotionEvent.ACTION_UP) go(); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (phase == 0) { phase = 1; stick = 0f }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (phase == 1) { phase = 2; host.tick() }
        }
        return true
    }

    override fun draw2(c: Canvas) {
        ensure(); if (plats.size < 2) return
        val d = if (started && !paused && !over) dt() else 0f
        val g = ground(); val cur = plats[plats.size - 2]; val next = plats.last()
        val baseX = cur.x + cur.w
        when (phase) {
            1 -> stick += Theme.dp(260) * d
            2 -> { angle += 300f * d; if (angle >= 90f) { angle = 90f; phase = 3 } }
            3 -> {
                val tip = baseX + stick
                val lands = tip >= next.x && tip <= next.x + next.w
                val stopAt = if (lands) next.x + next.w - Theme.dp(14) else tip + Theme.dp(4)
                walkerX += Theme.dp(220) * d
                if (walkerX >= stopAt) {
                    walkerX = stopAt
                    if (lands) {
                        done++; host.tick(); host.status("$done of $target")
                        if (abs(tip - (next.x + next.w / 2)) < Theme.dp(6)) host.thud()
                        if (done >= target) { finishWin(); return }
                        addPlat(); shiftTo = next.x - width * 0.0f; phase = 5
                    } else phase = 4
                }
            }
            4 -> { walkerY += Theme.dp(900) * d; angle = (angle + 220f * d).coerceAtMost(180f); if (walkerY > height) finishLose("Fell · $done of $target") }
            5 -> {
                val move = min(shiftTo - shift, Theme.dp(900) * d); shift += move
                if (shiftTo - shift < 1f) { shift = shiftTo; stick = 0f; angle = 0f; phase = 0 }
            }
        }
        c.save(); c.translate(-shift, 0f)
        plats.forEach { pl -> rr(c, RectF(pl.x, g, pl.x + pl.w, height.toFloat() + Theme.dp(20)), Theme.dp(6), p.surface3)
            fill.color = p.accent; c.drawRect(pl.x + pl.w / 2 - Theme.dp(4), g, pl.x + pl.w / 2 + Theme.dp(4), g + Theme.dp(4), fill) }
        // Stick, rotating about the platform edge.
        if (phase in 1..4 || (phase == 5 && stick > 0)) {
            c.save(); c.rotate(angle, baseX, g)
            line.color = p.text1; line.strokeWidth = Theme.dp(4); c.drawLine(baseX, g, baseX, g - stick, line)
            c.restore()
        }
        // The walker: a small round character.
        val wx = walkerX; val wy = g - Theme.dp(14) + walkerY
        val bob = if (phase == 3) sin(SystemClock.uptimeMillis() / 60f) * Theme.dp(2) else 0f
        fill.color = p.text1; c.drawCircle(wx, wy + bob, Theme.dp(12), fill)
        fill.color = p.bg; c.drawCircle(wx + Theme.dp(4), wy - Theme.dp(3) + bob, Theme.dp(2.5f), fill)
        fill.color = p.accent; c.drawRect(wx - Theme.dp(12), wy - Theme.dp(10) + bob, wx + Theme.dp(12), wy - Theme.dp(6) + bob, fill)
        c.restore()
        if (!started) overlay(c, "Hold to grow the stick · let go to drop it") else if (paused) overlay(c, "Paused · tap to go on")
        @Suppress("UNUSED_VARIABLE") val unused = cos(0.0)
    }
}
