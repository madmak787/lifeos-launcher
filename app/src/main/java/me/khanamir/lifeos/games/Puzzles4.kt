package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.asKotlinRandom

/** Games added in v2.33. Rules live in Logic2 (tested); these draw and take touches. */
object Puzzles4 {
    val defs: List<GameDef> = listOf(
        GameDef("2048", "2048", "Swipe to slide tiles; equal tiles merge. Reach the target tile") { c, l, h -> Game2048(c, l, h) },
        GameDef("mines", "Mines", "Tap to open a square, hold to flag a mine. Open every safe square") { c, l, h -> MinesGame(c, l, h) },
        GameDef("memory", "Memory", "Flip two cards at a time and find every pair within the moves") { c, l, h -> MemoryGame(c, l, h) },
        GameDef("lights", "Lights out", "Tapping a light flips it and its neighbours. Turn every light off") { c, l, h -> LightsGame(c, l, h) },
        GameDef("slide", "Slide puzzle", "Tap tiles next to the gap (or in its row or column) to slide them into order") { c, l, h -> SlideGame(c, l, h) },
        GameDef("bricks", "Brick breaker", "Drag the paddle to bounce the ball and break every brick") { c, l, h -> BrickGame(c, l, h) },
        GameDef("hop", "Hop", "Tap to flap. Fly through the gaps to the target") { c, l, h -> HopGame(c, l, h) },
    )
}

// ======================================================================================================
// 2048
// ======================================================================================================
class Game2048(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "2048") {
    private val n = if (level >= 9) 5 else 4
    private val target = 64 shl min(level, 6)            // 128, 256 … 4096
    private var b = IntArray(n * n)
    private var score = 0
    private var bornAt = LongArray(n * n); private var mergedAt = LongArray(n * n)
    private var sx = 0f; private var sy = 0f
    private val kr = rnd.asKotlinRandom()

    init { spawn(); spawn(); status() }
    private fun status() = host.status("Target $target · best tile ${b.max()} · $score points")
    private fun spawn() {
        val empty = b.indices.filter { b[it] == 0 }; if (empty.isEmpty()) return
        val i = empty[kr.nextInt(empty.size)]; b[i] = if (kr.nextInt(10) == 0) 4 else 2; bornAt[i] = SystemClock.uptimeMillis(); animate(true)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (over) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - sx; val dy = e.y - sy
                if (max(abs(dx), abs(dy)) < Theme.dp(24)) return true
                val dir = if (abs(dx) > abs(dy)) (if (dx > 0) 1 else 3) else (if (dy > 0) 2 else 0)
                val before = b
                val (nb, pts, changed) = Logic2.move2048(b, n, dir)
                if (!changed) { host.thud(); return true }
                val now = SystemClock.uptimeMillis()
                for (i in nb.indices) if (nb[i] != 0 && nb[i] > before[i] && before.count { it == nb[i] / 2 } > 0 && pts > 0) mergedAt[i] = now
                b = nb; score += pts; host.tick(); spawn(); status(); invalidate()
                if (b.max() >= target) postDelayed({ finishWin() }, 300)
                else if (!Logic2.canMove2048(b, n)) postDelayed({ finishLose("No moves left · best ${b.max()}") }, 400)
            }
        }
        return true
    }
    private fun tileColor(v: Int): Int { var k = 0; var x = v; while (x > 2) { x = x shr 1; k++ }; return GameColors.of(k) }
    override fun draw2(c: Canvas) {
        val r = square(); val gap = r.width() * 0.025f; val cs = (r.width() - gap * (n + 1)) / n; val now = SystemClock.uptimeMillis()
        rr(c, r, Theme.dp(16), p.surface)
        var live = false
        for (i in b.indices) {
            val x = r.left + gap + (i % n) * (cs + gap); val y = r.top + gap + (i / n) * (cs + gap)
            rr(c, RectF(x, y, x + cs, y + cs), Theme.dp(10), p.surface2)
            val v = b[i]; if (v == 0) continue
            val born = ((now - bornAt[i]) / 160f).coerceIn(0f, 1f); val pop = ((now - mergedAt[i]) / 180f).coerceIn(0f, 1f)
            if (born < 1f || pop < 1f) live = true
            val s = born * (1f + 0.12f * sin(pop * Math.PI.toFloat()))
            val cx = x + cs / 2; val cy = y + cs / 2; val h = cs / 2 * s
            rr(c, RectF(cx - h, cy - h, cx + h, cy + h), Theme.dp(10), tileColor(v))
            centerText(c, "$v", cx, cy, cs * (if (v < 100) 0.42f else if (v < 1000) 0.34f else 0.27f) * s, 0xFF111214.toInt())
        }
        if (!live) animate(false)
    }
}

// ======================================================================================================
// Mines
// ======================================================================================================
class MinesGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "mines") {
    private val w = (7 + level / 3).coerceAtMost(10); private val h = (9 + level / 2).coerceAtMost(14)
    private val count = (w * h * (0.11f + min(level, 15) * 0.006f)).toInt()
    private var m: BooleanArray? = null
    private val shown = BooleanArray(w * h); private val flags = BooleanArray(w * h)
    private var downAt = 0L; private var downCell = -1; private var held = false
    private val hold = Runnable { if (downCell >= 0 && !shown[downCell]) { flags[downCell] = !flags[downCell]; held = true; host.tick(); status(); invalidate() } }
    private var boom = -1

    init { status() }
    private fun status() = host.status("${count - flags.count { it }} mines left · hold to flag")
    private fun grid(): Pair<RectF, Float> {
        val cs = min((width - Theme.dp(8)) / w, (height - Theme.dp(8)) / h)
        val l = (width - cs * w) / 2; val t = (height - cs * h) / 2
        return RectF(l, t, l + cs * w, t + cs * h) to cs
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (over) return true
        val (r, cs) = grid()
        val x = ((e.x - r.left) / cs).toInt(); val y = ((e.y - r.top) / cs).toInt()
        val i = if (x in 0 until w && y in 0 until h) y * w + x else -1
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downCell = i; held = false; downAt = SystemClock.uptimeMillis(); postDelayed(hold, 380) }
            MotionEvent.ACTION_MOVE -> if (i != downCell) { removeCallbacks(hold); downCell = -1 }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                if (held || i < 0 || i != downCell) return true
                if (flags[i]) return true
                val mm = m ?: Logic2.mines(rnd.asKotlinRandom(), w, h, count, i).also { m = it }
                if (!Logic2.open(mm, shown, flags, w, h, i)) {
                    boom = i; host.thud(); for (k in mm.indices) if (mm[k]) shown[k] = true; invalidate()
                    postDelayed({ finishLose("Boom") }, 600); return true
                }
                host.tick(); status(); invalidate()
                if ((0 until w * h).all { shown[it] || mm[it] }) postDelayed({ finishWin() }, 300)
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return true
    }
    override fun draw2(c: Canvas) {
        val (r, cs) = grid(); val mm = m
        for (i in 0 until w * h) {
            val x = r.left + (i % w) * cs; val y = r.top + (i / w) * cs
            val cell = RectF(x + cs * 0.05f, y + cs * 0.05f, x + cs * 0.95f, y + cs * 0.95f)
            if (!shown[i]) {
                rr(c, cell, cs * 0.18f, p.surface3)
                if (flags[i]) { fill.color = GameColors.of(3); val px = x + cs * 0.42f; c.drawRect(px, y + cs * 0.25f, px + cs * 0.06f, y + cs * 0.75f, fill)
                    val path = android.graphics.Path().apply { moveTo(px + cs * 0.06f, y + cs * 0.25f); lineTo(px + cs * 0.36f, y + cs * 0.37f); lineTo(px + cs * 0.06f, y + cs * 0.5f); close() }; c.drawPath(path, fill) }
            } else if (mm != null && mm[i]) {
                rr(c, cell, cs * 0.18f, if (i == boom) GameColors.of(3) else p.surface2)
                fill.color = p.text1; c.drawCircle(x + cs / 2, y + cs / 2, cs * 0.2f, fill)
            } else {
                rr(c, cell, cs * 0.18f, p.surface)
                val n = if (mm == null) 0 else Logic2.around(mm, w, h, i)
                if (n > 0) centerText(c, "$n", x + cs / 2, y + cs / 2, cs * 0.5f, GameColors.of(n))
            }
        }
    }
}

// ======================================================================================================
// Memory
// ======================================================================================================
class MemoryGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "memory") {
    private val cols = if (level < 3) 3 else 4; private val rows = (if (level < 3) 4 else 4 + (level - 3) / 2).coerceAtMost(6)
    private val pairs = cols * rows / 2
    private val cards = (0 until pairs).flatMap { listOf(it, it) }.shuffled(rnd.asKotlinRandom()).toIntArray()
    private val done = BooleanArray(cards.size); private val open = ArrayList<Int>()
    private var moves = 0
    private val limit = pairs * 2 + (pairs * (if (level < 5) 1.4f else 0.9f)).toInt()
    private val flipAt = LongArray(cards.size)
    private val glyphs = listOf("★", "♥", "♦", "♣", "♠", "●", "▲", "■", "✿", "☀", "☾", "♪", "✈", "⚑", "✚", "◆", "☂", "⚓")

    init { status() }
    private fun status() = host.status("${done.count { it } / 2} of $pairs pairs · ${limit - moves} moves left")
    private fun rect(i: Int): RectF {
        val gap = Theme.dp(8); val cw = (width - gap * (cols + 1)) / cols; val ch = min(cw * 1.25f, (height - gap * (rows + 1)) / rows)
        val top = (height - (ch * rows + gap * (rows + 1))) / 2
        val x = gap + (i % cols) * (cw + gap); val y = top + gap + (i / cols) * (ch + gap)
        return RectF(x, y, x + cw, y + ch)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || over || open.size == 2) return true
        val i = cards.indices.firstOrNull { rect(it).contains(e.x, e.y) } ?: return true
        if (done[i] || i in open) return true
        open.add(i); flipAt[i] = SystemClock.uptimeMillis(); host.tick(); animate(true)
        if (open.size == 2) {
            moves++
            val (a, b) = open
            if (cards[a] == cards[b]) {
                done[a] = true; done[b] = true; open.clear()
                if (done.all { it }) postDelayed({ finishWin() }, 400) else if (moves >= limit) postDelayed({ finishLose("Out of moves") }, 500)
            }
            else postDelayed({ open.forEach { flipAt[it] = SystemClock.uptimeMillis() }; open.clear(); animate(true); invalidate()
                if (moves >= limit && !done.all { it }) finishLose("Out of moves") }, 750)
            status()
        }
        invalidate(); return true
    }
    override fun draw2(c: Canvas) {
        val now = SystemClock.uptimeMillis(); var live = false
        for (i in cards.indices) {
            val r = rect(i); val face = done[i] || i in open
            val t = ((now - flipAt[i]) / 220f).coerceIn(0f, 1f); if (t < 1f) live = true
            val sx = abs(1f - 2f * t)                           // narrows to 0 halfway, then opens
            val showFace = if (t < 0.5f) !face else face
            c.save(); c.scale(if (flipAt[i] == 0L) 1f else sx.coerceAtLeast(0.02f), 1f, r.centerX(), r.centerY())
            if (showFace) { rr(c, r, Theme.dp(12), if (done[i]) Theme.withAlpha(GameColors.of(cards[i]), 0.35f) else p.surface2); centerText(c, glyphs[cards[i] % glyphs.size], r.centerX(), r.centerY(), r.height() * 0.42f, GameColors.of(cards[i])) }
            else { rr(c, r, Theme.dp(12), p.accent); fill.color = Theme.withAlpha(p.onAccent, 0.25f); c.drawCircle(r.centerX(), r.centerY(), r.width() * 0.16f, fill) }
            c.restore()
        }
        if (!live) animate(false)
    }
}

// ======================================================================================================
// Lights out
// ======================================================================================================
class LightsGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "lights") {
    private val n = (3 + level / 3).coerceAtMost(7)
    private val start = Logic2.lights(rnd.asKotlinRandom(), n, 3 + level)
    private val b = start.first; private val sol = start.second
    private var taps = 0; private var hintCell = -1
    override val hasHint = true
    init { status() }
    private fun status() = host.status("${b.count { it }} lights on · $taps taps")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || over) return true
        val r = square(); val cs = r.width() / n
        val x = ((e.x - r.left) / cs).toInt(); val y = ((e.y - r.top) / cs).toInt()
        if (x !in 0 until n || y !in 0 until n) return true
        val i = y * n + x
        Logic2.press(b, n, i); if (!sol.remove(i)) sol.add(i)
        taps++; hintCell = -1; host.tick(); status(); invalidate()
        if (b.none { it }) postDelayed({ finishWin() }, 300)
        return true
    }
    override fun hint() { hintCell = sol.firstOrNull() ?: -1; invalidate() }
    override fun draw2(c: Canvas) {
        val r = square(); val cs = r.width() / n
        rr(c, r, Theme.dp(16), p.surface)
        for (i in b.indices) {
            val cell = RectF(r.left + (i % n) * cs + cs * 0.08f, r.top + (i / n) * cs + cs * 0.08f, r.left + (i % n + 1) * cs - cs * 0.08f, r.top + (i / n + 1) * cs - cs * 0.08f)
            if (b[i]) { fill.color = Theme.withAlpha(GameColors.of(2), 0.25f); c.drawCircle(cell.centerX(), cell.centerY(), cs * 0.55f, fill); rr(c, cell, cs * 0.2f, GameColors.of(2)) }
            else rr(c, cell, cs * 0.2f, p.surface3)
            if (i == hintCell) { line.color = p.accent; line.strokeWidth = Theme.dp(3); c.drawRoundRect(cell, cs * 0.2f, cs * 0.2f, line) }
        }
    }
}

// ======================================================================================================
// Slide puzzle
// ======================================================================================================
class SlideGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "slide") {
    private val n = if (level < 3) 3 else if (level < 9) 4 else 5
    private val b = Logic2.slideShuffle(rnd.asKotlinRandom(), n, 20 + level * 12)
    private var moves = 0
    init { status() }
    private fun status() = host.status("$moves moves")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || over) return true
        val r = square(); val cs = r.width() / n
        val x = ((e.x - r.left) / cs).toInt(); val y = ((e.y - r.top) / cs).toInt()
        if (x !in 0 until n || y !in 0 until n) return true
        if (Logic2.slideTap(b, n, y * n + x)) { moves++; host.tick(); status(); invalidate(); if (Logic2.slideSolved(b)) postDelayed({ finishWin() }, 300) } else host.thud()
        return true
    }
    override fun draw2(c: Canvas) {
        val r = square(); val cs = r.width() / n
        rr(c, r, Theme.dp(16), p.surface)
        for (i in b.indices) {
            val v = b[i]; if (v == 0) continue
            val cell = RectF(r.left + (i % n) * cs + cs * 0.05f, r.top + (i / n) * cs + cs * 0.05f, r.left + (i % n + 1) * cs - cs * 0.05f, r.top + (i / n + 1) * cs - cs * 0.05f)
            val right = v == i + 1
            rr(c, cell, cs * 0.16f, if (right) Theme.withAlpha(GameColors.of(0), 0.85f) else p.surface3)
            centerText(c, "$v", cell.centerX(), cell.centerY(), cs * 0.38f, if (right) 0xFF111214.toInt() else p.text1)
        }
    }
}

// ======================================================================================================
// Brick breaker
// ======================================================================================================
class BrickGame(ctx: Context, level: Int, host: GameHost) : MovingGame(ctx, level, host, "bricks") {
    private val cols = 7; private val rowsN = (3 + level / 2).coerceAtMost(8)
    private val bricks = BooleanArray(cols * rowsN) { rnd.nextFloat() > (if (level > 4) 0.1f else 0f) }
    private val tough = IntArray(cols * rowsN) { if (level > 3 && rnd.nextFloat() < min(0.3f, level * 0.03f)) 2 else 1 }
    private var px = 0f; private var bx = 0f; private var by = 0f; private var vx = 0f; private var vy = 0f
    private var lives = 3; private var stuck = true

    init { host.status("${bricks.count { it }} bricks · ♥♥♥") }
    private fun status() = host.status("${bricks.count { it }} bricks · ${"♥".repeat(lives)}")
    private fun pw() = width * (0.26f - min(level, 12) * 0.008f)
    private fun py() = height - Theme.dp(40)
    private fun brickRect(i: Int): RectF { val bw = width / cols.toFloat(); val bh = Theme.dp(20); val x = (i % cols) * bw; val y = Theme.dp(30) + (i / cols) * (bh + Theme.dp(4)); return RectF(x + Theme.dp(2), y, x + bw - Theme.dp(2), y + bh) }
    private fun serve() { stuck = true; bx = px; by = py() - Theme.dp(12); vx = 0f; vy = 0f }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (px == 0f) { px = width / 2f; serve() }
        if (startTap(e)) return true
        px = e.x.coerceIn(pw() / 2, width - pw() / 2)
        if (stuck && e.actionMasked == MotionEvent.ACTION_UP) { stuck = false; val sp = Theme.dp(340f + level * 14f); vx = sp * 0.45f * (if (rnd.nextBoolean()) 1 else -1); vy = -sp }
        return true
    }
    override fun draw2(c: Canvas) {
        if (px == 0f && width > 0) { px = width / 2f; serve() }
        val d = if (started && !paused && !over) dt() else 0f
        val r = Theme.dp(8)
        if (stuck) { bx = px; by = py() - Theme.dp(12) }
        else {
            bx += vx * d; by += vy * d
            if (bx < r) { bx = r; vx = abs(vx) } else if (bx > width - r) { bx = width - r; vx = -abs(vx) }
            if (by < r) { by = r; vy = abs(vy) }
            if (vy > 0 && by + r >= py() && by + r <= py() + Theme.dp(14) && abs(bx - px) < pw() / 2 + r) {
                val off = (bx - px) / (pw() / 2); val sp = kotlin.math.hypot(vx, vy) * 1.01f
                vx = sp * off * 0.8f; vy = -kotlin.math.sqrt(max(sp * sp - vx * vx, sp * sp * 0.3f)); host.tick()
            }
            for (i in bricks.indices) if (bricks[i]) {
                val br = brickRect(i)
                if (bx + r > br.left && bx - r < br.right && by + r > br.top && by - r < br.bottom) {
                    if (--tough[i] <= 0) bricks[i] = false
                    val fromSide = min(abs(bx - br.left), abs(bx - br.right)) < min(abs(by - br.top), abs(by - br.bottom))
                    if (fromSide) vx = -vx else vy = -vy
                    host.tick(); status()
                    if (bricks.none { it }) { finishWin(); return }
                    break
                }
            }
            if (by > height + r) { lives--; host.thud(); status(); if (lives <= 0) { finishLose("Out of balls"); return } else serve() }
        }
        for (i in bricks.indices) if (bricks[i]) rr(c, brickRect(i), Theme.dp(5), if (tough[i] > 1) p.text2 else GameColors.of(i / cols))
        rr(c, RectF(px - pw() / 2, py(), px + pw() / 2, py() + Theme.dp(12)), Theme.dp(6), p.accent)
        fill.color = p.text1; c.drawCircle(bx, by, r, fill)
        if (!started) overlay(c, "Drag to move · tap to serve") else if (paused) overlay(c, "Paused · tap to go on")
        else if (stuck) centerText(c, "Tap to serve", width / 2f, height * 0.6f, Theme.dp(15), p.text2)
    }
}

// ======================================================================================================
// Hop
// ======================================================================================================
class HopGame(ctx: Context, level: Int, host: GameHost) : MovingGame(ctx, level, host, "hop") {
    private val target = (6 + level * 2).coerceAtMost(60)
    private class Pipe(var x: Float, val gapY: Float, var passed: Boolean = false)
    private val pipes = ArrayList<Pipe>()
    private var y = 0f; private var v = 0f; private var passed = 0; private var nextIn = 0f

    init { host.status("0 of $target") }
    private fun gap() = (height * (0.34f - min(level, 15) * 0.008f)).coerceAtLeast(height * 0.22f)
    private fun speed() = Theme.dp(150f + min(level, 20) * 6f)
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (y == 0f) y = height * 0.45f
        if (!started) { if (e.actionMasked == MotionEvent.ACTION_DOWN) { go(); v = -Theme.dp(330) }; return true }
        if (paused) { if (e.actionMasked == MotionEvent.ACTION_UP) go(); return true }
        if (e.actionMasked == MotionEvent.ACTION_DOWN && !over) { v = -Theme.dp(330); host.tick() }
        return true
    }
    override fun draw2(c: Canvas) {
        if (y == 0f && height > 0) y = height * 0.45f
        val d = if (started && !paused && !over) dt() else 0f
        val bx = width * 0.28f; val r = Theme.dp(14); val pw = Theme.dp(54)
        if (d > 0f) {
            v += Theme.dp(980) * d; y += v * d
            nextIn -= d
            if (nextIn <= 0f) { val g = gap(); pipes.add(Pipe(width + pw, g / 2 + Theme.dp(20) + rnd.nextFloat() * (height - g - Theme.dp(40)))); nextIn = (width * 0.55f) / speed() }
            pipes.forEach { it.x -= speed() * d }
            pipes.removeAll { it.x < -pw }
            for (pp in pipes) {
                val g = gap()
                if (bx + r > pp.x && bx - r < pp.x + pw && (y - r < pp.gapY - g / 2 || y + r > pp.gapY + g / 2)) { host.thud(); finishLose("Bumped · $passed of $target"); return }
                if (!pp.passed && pp.x + pw < bx - r) { pp.passed = true; passed++; host.tick(); host.status("$passed of $target"); if (passed >= target) { finishWin(); return } }
            }
            if (y + r > height || y - r < 0) { host.thud(); finishLose("Fell · $passed of $target"); return }
        }
        val g = gap()
        for (pp in pipes) {
            rr(c, RectF(pp.x, -Theme.dp(10), pp.x + pw, pp.gapY - g / 2), Theme.dp(10), GameColors.of(0))
            rr(c, RectF(pp.x, pp.gapY + g / 2, pp.x + pw, height + Theme.dp(10)), Theme.dp(10), GameColors.of(0))
        }
        val tilt = (v / Theme.dp(600)).coerceIn(-0.5f, 0.9f) * 40f
        c.save(); c.rotate(tilt, bx, y)
        fill.color = GameColors.of(2); c.drawCircle(bx, y, r, fill)
        fill.color = p.bg; c.drawCircle(bx + r * 0.35f, y - r * 0.25f, r * 0.18f, fill)
        fill.color = GameColors.of(3); c.drawRect(bx + r * 0.7f, y - r * 0.05f, bx + r * 1.2f, y + r * 0.25f, fill)
        c.restore()
        if (!started) overlay(c, "Tap to flap") else if (paused) overlay(c, "Paused · tap to go on")
    }
}
