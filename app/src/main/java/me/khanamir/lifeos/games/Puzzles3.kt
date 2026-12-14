package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme
import kotlin.math.max
import kotlin.math.min

// ======================================================================================================
// Block crush: an 8×8 board and three pieces at a time. Fill a whole row or column to clear it.
// Reach the level's target score; the game ends when none of the pieces fits.
// ======================================================================================================
class BlockCrushGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "blocks") {
    private val n = 8
    private val grid = IntArray(n * n) { -1 }          // colour index or -1
    private val target = 200 + level * 120
    private var score = 0
    private var combo = 0
    private class Piece(val cells: List<Pair<Int, Int>>, val color: Int) { val w = cells.maxOf { it.first } + 1; val h = cells.maxOf { it.second } + 1 }
    private val tray = arrayOfNulls<Piece>(3)
    private var dragging = -1; private var dx = 0f; private var dy = 0f
    private var clearing = emptyList<Int>(); private var clearAt = 0L

    private val shapes: List<List<Pair<Int, Int>>> = listOf(
        listOf(0 to 0), listOf(0 to 0, 1 to 0), listOf(0 to 0, 0 to 1), listOf(0 to 0, 1 to 0, 2 to 0), listOf(0 to 0, 0 to 1, 0 to 2),
        listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0), listOf(0 to 0, 0 to 1, 0 to 2, 0 to 3), listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1),
        listOf(0 to 0, 0 to 1, 1 to 1), listOf(1 to 0, 0 to 1, 1 to 1), listOf(0 to 0, 1 to 0, 0 to 1), listOf(0 to 0, 1 to 0, 1 to 1),
        listOf(0 to 0, 0 to 1, 0 to 2, 1 to 2), listOf(0 to 0, 1 to 0, 2 to 0, 0 to 1), listOf(0 to 0, 1 to 0, 2 to 0, 1 to 1),
        listOf(0 to 0, 1 to 0, 2 to 0, 0 to 1, 1 to 1, 2 to 1, 0 to 2, 1 to 2, 2 to 2), listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0, 4 to 0),
    )

    init { refill(); status() }
    private fun refill() { for (i in 0..2) { val s = shapes[rnd.nextInt(shapes.size)]; tray[i] = Piece(s, rnd.nextInt(7)) } }
    private fun status() = host.status("$score / $target")
    private fun fits(pc: Piece, x: Int, y: Int) = pc.cells.all { (cx, cy) -> val gx = x + cx; val gy = y + cy; gx in 0 until n && gy in 0 until n && grid[gy * n + gx] < 0 }
    private fun anyFit() = tray.any { pc -> pc != null && (0 until n * n).any { fits(pc, it % n, it / n) } }

    private fun trayH() = Theme.dp(110)
    private fun board(): RectF { val s = min(width.toFloat(), height - trayH()) - Theme.dp(8); val l = (width - s) / 2; return RectF(l, Theme.dp(4), l + s, Theme.dp(4) + s) }
    private fun traySlot(i: Int): RectF { val b = board(); val w = width / 3f; return RectF(i * w, b.bottom + Theme.dp(8), (i + 1) * w, b.bottom + Theme.dp(8) + trayH() - Theme.dp(12)) }
    /** Where the dragged piece would land: top-left cell. The piece floats above the finger so it stays visible. */
    private fun dropCell(): Pair<Int, Int>? {
        val pc = tray.getOrNull(dragging) ?: return null; val b = board(); val cs = b.width() / n
        val px = dx - pc.w * cs / 2; val py = dy - pc.h * cs - Theme.dp(40)
        val x = ((px - b.left) / cs + 0.5f).toInt(); val y = ((py - b.top) / cs + 0.5f).toInt()
        return if (fits(pc, x, y)) x to y else null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (over) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = (0..2).firstOrNull { tray[it] != null && traySlot(it).contains(e.x, e.y) } ?: -1; dx = e.x; dy = e.y }
            MotionEvent.ACTION_MOVE -> { dx = e.x; dy = e.y }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val pc = tray.getOrNull(dragging); val at = dropCell()
                if (pc != null && at != null) place(pc, at.first, at.second)
                dragging = -1
            }
        }
        invalidate(); return true
    }

    private fun place(pc: Piece, x: Int, y: Int) {
        pc.cells.forEach { (cx, cy) -> grid[(y + cy) * n + x + cx] = pc.color }
        tray[dragging] = null; score += pc.cells.size; host.tick()
        val rows = (0 until n).filter { r -> (0 until n).all { grid[r * n + it] >= 0 } }
        val cols = (0 until n).filter { cc -> (0 until n).all { grid[it * n + cc] >= 0 } }
        val cells = (rows.flatMap { r -> (0 until n).map { r * n + it } } + cols.flatMap { cc -> (0 until n).map { it * n + cc } }).distinct()
        if (cells.isNotEmpty()) {
            combo++; score += cells.size * 10 * combo * (rows.size + cols.size); clearing = cells; clearAt = SystemClock.uptimeMillis()
            cells.forEach { grid[it] = -1 }; host.thud(); animate(true)
        } else combo = 0
        if (tray.all { it == null }) refill()
        status()
        if (score >= target) postDelayed({ finishWin() }, 350)
        else if (!anyFit()) postDelayed({ finishLose("No room left · $score points") }, 500)
    }

    override fun draw2(c: Canvas) {
        val b = board(); val cs = b.width() / n
        rr(c, b, Theme.dp(14), p.surface)
        val ghost = dropCell(); val gp = tray.getOrNull(dragging)
        for (i in 0 until n * n) {
            val r = RectF(b.left + (i % n) * cs + cs * 0.06f, b.top + (i / n) * cs + cs * 0.06f, b.left + (i % n + 1) * cs - cs * 0.06f, b.top + (i / n + 1) * cs - cs * 0.06f)
            if (grid[i] >= 0) block(c, r, GameColors.of(grid[i]), 1f) else rr(c, r, cs * 0.16f, p.surface2)
        }
        if (ghost != null && gp != null) gp.cells.forEach { (cx, cy) ->
            val r = RectF(b.left + (ghost.first + cx) * cs + cs * 0.06f, b.top + (ghost.second + cy) * cs + cs * 0.06f, b.left + (ghost.first + cx + 1) * cs - cs * 0.06f, b.top + (ghost.second + cy + 1) * cs - cs * 0.06f)
            block(c, r, GameColors.of(gp.color), 0.35f)
        }
        val t = (SystemClock.uptimeMillis() - clearAt) / 300f
        if (t < 1f) clearing.forEach { i ->
            val k = 1 - t; val r = RectF(b.left + (i % n) * cs, b.top + (i / n) * cs, b.left + (i % n + 1) * cs, b.top + (i / n + 1) * cs)
            r.inset(cs * 0.5f * t, cs * 0.5f * t); block(c, r, 0xFFFFFFFF.toInt(), k)
        } else animate(false)
        // Tray, and the piece being dragged.
        for (i in 0..2) {
            val pc = tray[i] ?: continue; if (i == dragging) continue
            val s = traySlot(i); val sc = min(cs * 0.55f, min(s.width() / (pc.w + 0.5f), s.height() / (pc.h + 0.5f)))
            val ox = s.centerX() - pc.w * sc / 2; val oy = s.centerY() - pc.h * sc / 2
            pc.cells.forEach { (cx, cy) -> block(c, RectF(ox + cx * sc + 1, oy + cy * sc + 1, ox + (cx + 1) * sc - 1, oy + (cy + 1) * sc - 1), GameColors.of(pc.color), 1f) }
        }
        if (gp != null) {
            val ox = dx - gp.w * cs / 2; val oy = dy - gp.h * cs - Theme.dp(40)
            gp.cells.forEach { (cx, cy) -> block(c, RectF(ox + cx * cs + cs * 0.06f, oy + cy * cs + cs * 0.06f, ox + (cx + 1) * cs - cs * 0.06f, oy + (cy + 1) * cs - cs * 0.06f), GameColors.of(gp.color), 0.95f) }
        }
    }
    private fun block(c: Canvas, r: RectF, col: Int, a: Float) {
        rr(c, r, r.width() * 0.16f, Theme.withAlpha(col, a))
        fill.color = Theme.withAlpha(0xFFFFFFFF.toInt(), 0.22f * a)
        c.drawRoundRect(RectF(r.left + r.width() * 0.12f, r.top + r.height() * 0.1f, r.right - r.width() * 0.12f, r.top + r.height() * 0.34f), r.width() * 0.08f, r.width() * 0.08f, fill)
    }
}

// ======================================================================================================
// Tic tac toe against the computer. Levels 1–4: win against a player that makes fewer mistakes each level.
// Levels 5–6: a perfect player on 3×3, so a draw clears the level. From level 7: a 5×5 board, four in a row.
// ======================================================================================================
class TicTacToeGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "ttt") {
    private val n = if (level >= 7) 5 else 3
    private val need = if (n == 5) 4 else 3
    private val g = IntArray(n * n)     // 0 empty, 1 you (X), 2 computer (O)
    private var winLine: List<Int>? = null
    private var thinking = false
    private val mistakes = when { level >= 7 -> (0.3 - (level - 7) * 0.03).coerceAtLeast(0.0); level >= 5 -> 0.0; else -> listOf(1.0, 0.5, 0.3, 0.15)[level - 1] }

    init { host.status(if (level in 5..6) "You're X. A draw clears this level" else "You're X. Win to clear the level") }

    private val lines: List<List<Int>> = run {
        val out = ArrayList<List<Int>>()
        for (y in 0 until n) for (x in 0 until n) for ((ddx, ddy) in listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)) {
            val cells = (0 until need).map { (x + ddx * it) to (y + ddy * it) }
            if (cells.all { (a, b) -> a in 0 until n && b in 0 until n }) out.add(cells.map { (a, b) -> b * n + a })
        }
        out
    }
    private fun winner(b: IntArray): Pair<Int, List<Int>>? { for (l in lines) { val v = b[l[0]]; if (v != 0 && l.all { b[it] == v }) return v to l }; return null }

    private fun minimax(b: IntArray, turn: Int, depth: Int): Int {
        winner(b)?.let { return if (it.first == 2) 10 - depth else depth - 10 }
        if (b.none { it == 0 }) return 0
        var best = if (turn == 2) Int.MIN_VALUE else Int.MAX_VALUE
        for (i in b.indices) if (b[i] == 0) { b[i] = turn; val s = minimax(b, 3 - turn, depth + 1); b[i] = 0; best = if (turn == 2) max(best, s) else min(best, s) }
        return best
    }
    /** 5×5 heuristic: win now, block now, else the move that builds the most open lines. */
    private fun heuristic(b: IntArray): Int {
        val empty = b.indices.filter { b[it] == 0 }
        for (who in listOf(2, 1)) for (i in empty) { b[i] = who; val w = winner(b); b[i] = 0; if (w != null) return i }
        return empty.maxByOrNull { i ->
            lines.filter { i in it }.sumOf { l -> val mine = l.count { b[it] == 2 }; val theirs = l.count { b[it] == 1 }
                (if (theirs == 0) (mine + 1) * (mine + 1) * 2 else 0) + (if (mine == 0) theirs * theirs * 3 else 0) } + rnd.nextInt(2)
        } ?: empty.first()
    }
    private fun computerMove() {
        val empty = g.indices.filter { g[it] == 0 }; if (empty.isEmpty()) return
        val pick = when {
            rnd.nextDouble() < mistakes -> empty[rnd.nextInt(empty.size)]
            n == 3 -> empty.maxByOrNull { i -> g[i] = 2; val s = minimax(g, 1, 0); g[i] = 0; s * 10 + rnd.nextInt(3) }!!
            else -> heuristic(g)
        }
        g[pick] = 2
    }

    private fun board() = square()
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || over || thinking) return true
        val b = board(); val cs = b.width() / n
        val x = ((e.x - b.left) / cs).toInt(); val y = ((e.y - b.top) / cs).toInt()
        if (x !in 0 until n || y !in 0 until n || g[y * n + x] != 0) return true
        g[y * n + x] = 1; host.tick(); invalidate()
        if (settle()) return true
        thinking = true
        postDelayed({ computerMove(); thinking = false; invalidate(); settle() }, 380)
        return true
    }
    /** True when the game is over. */
    private fun settle(): Boolean {
        val w = winner(g)
        if (w != null) { winLine = w.second; invalidate(); if (w.first == 1) postDelayed({ finishWin() }, 500) else postDelayed({ finishLose("The computer won") }, 600); return true }
        if (g.none { it == 0 }) { if (level in 5..6) postDelayed({ finishWin() }, 400) else postDelayed({ finishLose("A draw. Win to clear this level") }, 500); return true }
        return false
    }

    override fun draw2(c: Canvas) {
        val b = board(); val cs = b.width() / n
        rr(c, b, Theme.dp(16), p.surface)
        line.color = p.surface3; line.strokeWidth = Theme.dp(2)
        for (i in 1 until n) { c.drawLine(b.left + i * cs, b.top + cs * 0.12f, b.left + i * cs, b.bottom - cs * 0.12f, line); c.drawLine(b.left + cs * 0.12f, b.top + i * cs, b.right - cs * 0.12f, b.top + i * cs, line) }
        for (i in g.indices) {
            val cx = b.left + (i % n + 0.5f) * cs; val cy = b.top + (i / n + 0.5f) * cs; val r = cs * 0.28f
            when (g[i]) {
                1 -> { line.color = p.accent; line.strokeWidth = cs * 0.09f; c.drawLine(cx - r, cy - r, cx + r, cy + r, line); c.drawLine(cx + r, cy - r, cx - r, cy + r, line) }
                2 -> { line.color = GameColors.of(3); line.strokeWidth = cs * 0.09f; c.drawCircle(cx, cy, r, line) }
            }
        }
        winLine?.let { l ->
            fun cx(i: Int) = b.left + (i % n + 0.5f) * cs
            fun cy(i: Int) = b.top + (i / n + 0.5f) * cs
            line.color = Theme.withAlpha(p.text1, 0.8f); line.strokeWidth = cs * 0.06f
            c.drawLine(cx(l.first()), cy(l.first()), cx(l.last()), cy(l.last()), line)
        }
    }
}
