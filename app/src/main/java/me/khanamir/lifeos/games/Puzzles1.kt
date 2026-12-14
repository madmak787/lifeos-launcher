package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Colours the games share: readable on the dark theme and on paper. */
object GameColors {
    val set = intArrayOf(0xFF3DDCB4.toInt(), 0xFF7AA7FF.toInt(), 0xFFF2B24C.toInt(), 0xFFF07B6B.toInt(), 0xFFAE96F7.toInt(),
        0xFFB7D96B.toInt(), 0xFF5BC8F5.toInt(), 0xFFF58BC2.toInt(), 0xFFE9E7E2.toInt(), 0xFFFF9F43.toInt())
    fun of(i: Int) = set[((i % set.size) + set.size) % set.size]
}

// ======================================================================================================
// Arrows: each arrow slides out in its direction if nothing stands in the way. Clear the board.
// Generated so it is always clearable: removing an arrow never blocks another, so "remove any free arrow until
// none are left" decides it; stuck arrows are turned until that succeeds.
// ======================================================================================================
class ArrowsGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "arrows") {
    private val n = (4 + level / 3).coerceAtMost(9)
    private val g = IntArray(n * n) { -1 }      // -1 empty, 0 up, 1 right, 2 down, 3 left
    private val dx = intArrayOf(0, 1, 0, -1); private val dy = intArrayOf(-1, 0, 1, 0)
    private var hearts = 3
    private var shake = -1; private var shakeAt = 0L
    private var hintCell = -1
    private class Fly(val cell: Int, val dir: Int, val t0: Long)
    private val flying = ArrayList<Fly>()
    override val hasHint = true

    init {
        Logic.arrows(rnd, n, (0.55 + min(level, 20) * 0.015).coerceAtMost(0.86)).copyInto(g)
        status()
    }

    private fun free(cells: IntArray, i: Int) = Logic.arrowFree(cells, n, i)
    private fun status() = host.status("${"♥".repeat(hearts)}${"♡".repeat(3 - hearts)} · ${g.count { it >= 0 }} left")

    private fun board() = square()
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || over) return true
        val b = board(); val cs = b.width() / n
        val x = ((e.x - b.left) / cs).toInt(); val y = ((e.y - b.top) / cs).toInt()
        if (x !in 0 until n || y !in 0 until n) return true
        val i = y * n + x; if (g[i] < 0) return true
        hintCell = -1
        if (free(g, i)) {
            flying.add(Fly(i, g[i], SystemClock.uptimeMillis())); g[i] = -1; host.tick(); animate(true)
            if (g.none { it >= 0 }) postDelayed({ finishWin() }, 350)
        } else {
            hearts--; shake = i; shakeAt = SystemClock.uptimeMillis(); host.thud(); animate(true)
            if (hearts <= 0) postDelayed({ finishLose("Out of hearts") }, 400)
        }
        status(); invalidate(); return true
    }
    override fun hint() { hintCell = g.indices.firstOrNull { g[it] >= 0 && free(g, it) } ?: -1; invalidate() }

    override fun draw2(c: Canvas) {
        val b = board(); val cs = b.width() / n; val now = SystemClock.uptimeMillis()
        rr(c, b, Theme.dp(16), p.surface)
        for (i in g.indices) {
            val cx = b.left + (i % n + 0.5f) * cs; val cy = b.top + (i / n + 0.5f) * cs
            fill.color = p.surface2; c.drawCircle(cx, cy, cs * 0.06f, fill)
            if (g[i] < 0) continue
            var ox = 0f
            if (i == shake && now - shakeAt < 350) ox = sin((now - shakeAt) / 25f) * cs * 0.08f * (1 - (now - shakeAt) / 350f)
            if (i == hintCell) { fill.color = Theme.withAlpha(p.accent, 0.25f); c.drawCircle(cx, cy, cs * 0.46f, fill) }
            arrow(c, cx + ox, cy, cs, g[i], GameColors.of(g[i]), 1f)
        }
        var live = false
        flying.removeAll { now - it.t0 > 450 }
        for (f in flying) {
            val t = (now - f.t0) / 450f; live = true
            val cx = b.left + (f.cell % n + 0.5f) * cs + dx[f.dir] * t * t * b.width(); val cy = b.top + (f.cell / n + 0.5f) * cs + dy[f.dir] * t * t * b.width()
            arrow(c, cx, cy, cs, f.dir, GameColors.of(f.dir), 1 - t)
        }
        if (!live && !(shake >= 0 && now - shakeAt < 350)) animate(false)
    }
    private val path = Path()
    private fun arrow(c: Canvas, cx: Float, cy: Float, cs: Float, d: Int, col: Int, a: Float) {
        c.save(); c.rotate(d * 90f, cx, cy)
        line.color = Theme.withAlpha(col, a); line.strokeWidth = cs * 0.11f
        c.drawLine(cx, cy + cs * 0.3f, cx, cy - cs * 0.18f, line)
        fill.color = Theme.withAlpha(col, a); path.reset()
        path.moveTo(cx, cy - cs * 0.36f); path.lineTo(cx - cs * 0.2f, cy - cs * 0.1f); path.lineTo(cx + cs * 0.2f, cy - cs * 0.1f); path.close(); c.drawPath(path, fill)
        c.restore()
    }
}

// ======================================================================================================
// Word search
// ======================================================================================================
object WordBank {
    val themes = mapOf(
        "Code" to listOf("KOTLIN", "REACT", "LARAVEL", "NODE", "PYTHON", "DOCKER", "GITHUB", "SERVER", "CACHE", "QUERY", "ARRAY", "CLASS", "DEPLOY", "BUILD", "DEBUG", "SCRIPT", "STACK", "LOGIN", "TOKEN", "ROUTE", "STATE", "HOOKS", "MERGE", "BRANCH", "COMMIT"),
        "Nature" to listOf("RIVER", "FOREST", "OCEAN", "DESERT", "MEADOW", "CANYON", "GLACIER", "ISLAND", "VALLEY", "SUMMIT", "BREEZE", "THUNDER", "SUNSET", "PEBBLE", "CORAL", "LOTUS", "CEDAR", "TIGER", "EAGLE", "MONSOON"),
        "Food" to listOf("BIRYANI", "SAMOSA", "MANGO", "PANEER", "LASSI", "KEBAB", "PIZZA", "NOODLE", "MASALA", "CHUTNEY", "HALWA", "PARATHA", "TIKKA", "KULFI", "BUTTER", "GINGER", "PEPPER", "CHILLI", "COFFEE", "JALEBI"),
        "Cities" to listOf("LUCKNOW", "DUBAI", "MUMBAI", "DELHI", "LONDON", "TOKYO", "PARIS", "DOHA", "RIYADH", "BERLIN", "SYDNEY", "TORONTO", "SEOUL", "CAIRO", "AGRA", "PUNE", "JAIPUR", "KOCHI", "OSLO", "LIMA"),
        "Focus" to listOf("FOCUS", "HABIT", "DREAM", "BUILD", "LEARN", "GROWTH", "PATIENCE", "COURAGE", "MASTERY", "PURPOSE", "DISCIPLINE", "FAMILY", "HEALTH", "VISION", "ACTION", "BALANCE", "RESILIENCE", "STEADY", "SPRINT", "CRAFT"),
    )
}

class WordSearchGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "words") {
    private val n = (7 + level / 4).coerceAtMost(11)
    private val theme = WordBank.themes.keys.toList()[(level - 1) % WordBank.themes.size]
    private val grid = CharArray(n * n) { ' ' }
    private val words = ArrayList<String>()
    private val found = LinkedHashMap<String, Pair<Int, Int>>()   // word -> start cell, end cell
    private val dirs = run {
        val all = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1, -1 to 0, 0 to -1, -1 to -1, -1 to 1)
        when { level < 3 -> all.take(2); level < 6 -> all.take(3); level < 10 -> all.take(4); else -> all }
    }
    private var selA = -1; private var selB = -1

    init {
        val want = (4 + level / 2).coerceAtMost(10)
        val pool = WordBank.themes[theme]!!.filter { it.length <= n }.shuffled(rnd)
        for (w in pool) {
            if (words.size >= want) break
            repeat(80) {
                val (ddx, ddy) = dirs[rnd.nextInt(dirs.size)]
                val sx = rnd.nextInt(n); val sy = rnd.nextInt(n)
                val ex = sx + ddx * (w.length - 1); val ey = sy + ddy * (w.length - 1)
                if (ex in 0 until n && ey in 0 until n && w.indices.all { k -> val ch = grid[(sy + ddy * k) * n + sx + ddx * k]; ch == ' ' || ch == w[k] }) {
                    w.indices.forEach { k -> grid[(sy + ddy * k) * n + sx + ddx * k] = w[k] }
                    words.add(w); return@repeat
                }
            }
        }
        val letters = "ABCDEFGHIJKLMNOPRSTUW"
        for (i in grid.indices) if (grid[i] == ' ') grid[i] = letters[rnd.nextInt(letters.length)]
        host.status("$theme · 0 of ${words.size}")
    }

    private fun trayH() = Theme.dp(22) * ((words.size + 2) / 3) + Theme.dp(8)
    private fun board(): RectF { val t = trayH(); val s = min(width.toFloat(), height - t) - Theme.dp(4); val l = (width - s) / 2; return RectF(l, 0f, l + s, s) }
    private fun cellAt(x: Float, y: Float): Int { val b = board(); val cs = b.width() / n; val cx = ((x - b.left) / cs).toInt(); val cy = ((y - b.top) / cs).toInt(); return if (cx in 0 until n && cy in 0 until n) cy * n + cx else -1 }

    /** Snap the drag to the nearest of the allowed directions. */
    private fun snap(a: Int, x: Float, y: Float): Int {
        val b = board(); val cs = b.width() / n
        val ax = a % n; val ay = a / n
        val fx = (x - b.left) / cs - 0.5f - ax; val fy = (y - b.top) / cs - 0.5f - ay
        val len = hypot(fx, fy); if (len < 0.5f) return a
        var best = a; var bestErr = Float.MAX_VALUE
        for ((ddx, ddy) in listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1, -1 to 0, 0 to -1, -1 to -1, -1 to 1)) {
            val nl = hypot(ddx.toFloat(), ddy.toFloat()); val steps = (len / nl).roundToInt()
            val err = abs(atan2(fy, fx) - atan2(ddy.toFloat(), ddx.toFloat())).let { min(it, (2 * Math.PI).toFloat() - it) }
            if (err < bestErr) { var k = steps; while (k > 0 && (ax + ddx * k !in 0 until n || ay + ddy * k !in 0 until n)) k--; bestErr = err; best = (ay + ddy * k) * n + ax + ddx * k }
        }
        return best
    }
    private fun lineCells(a: Int, b: Int): List<Int>? {
        val ax = a % n; val ay = a / n; val bx = b % n; val by = b / n
        val ddx = Integer.signum(bx - ax); val ddy = Integer.signum(by - ay)
        val len = max(abs(bx - ax), abs(by - ay))
        if (!(ax == bx || ay == by || abs(bx - ax) == abs(by - ay))) return null
        return (0..len).map { (ay + ddy * it) * n + ax + ddx * it }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (over) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { selA = cellAt(e.x, e.y); selB = selA }
            MotionEvent.ACTION_MOVE -> if (selA >= 0) { val nb = snap(selA, e.x, e.y); if (nb != selB) { selB = nb; host.tick() } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (selA >= 0) {
                    val cells = lineCells(selA, selB)
                    if (cells != null && cells.size > 1) {
                        val s = cells.map { grid[it] }.joinToString("")
                        val hit = words.firstOrNull { it !in found && (it == s || it == s.reversed()) }
                        if (hit != null) { found[hit] = selA to selB; host.status("$theme · ${found.size} of ${words.size}"); if (found.size == words.size) postDelayed({ finishWin() }, 300) }
                    }
                }
                selA = -1; selB = -1
            }
        }
        invalidate(); return true
    }

    override fun draw2(c: Canvas) {
        val b = board(); val cs = b.width() / n
        rr(c, b, Theme.dp(16), p.surface)
        fun center(i: Int) = (b.left + (i % n + 0.5f) * cs) to (b.top + (i / n + 0.5f) * cs)
        var k = 0
        for ((_, se) in found) {
            val (x1, y1) = center(se.first); val (x2, y2) = center(se.second)
            line.color = Theme.withAlpha(GameColors.of(k++), 0.4f); line.strokeWidth = cs * 0.78f; c.drawLine(x1, y1, x2, y2, line)
        }
        if (selA >= 0) { val (x1, y1) = center(selA); val (x2, y2) = center(selB); line.color = Theme.withAlpha(p.accent, 0.55f); line.strokeWidth = cs * 0.78f; c.drawLine(x1, y1, x2, y2, line) }
        for (i in grid.indices) { val (x, y) = center(i); centerText(c, grid[i].toString(), x, y, cs * 0.5f, p.text1) }
        // Word list under the board.
        val colW = width / 3f
        words.forEachIndexed { i, w ->
            val x = (i % 3 + 0.5f) * colW; val y = b.bottom + Theme.dp(18) + (i / 3) * Theme.dp(22)
            val got = w in found
            centerText(c, w, x, y, Theme.dp(13), if (got) p.text3 else p.text1)
            if (got) { txt.textSize = Theme.dp(13); val tw = txt.measureText(w); line.color = p.text3; line.strokeWidth = Theme.dp(1.5f); c.drawLine(x - tw / 2, y, x + tw / 2, y, line) }
        }
    }
}

// ======================================================================================================
// Path link: one line through every square, from 1 to the last number, passing them in order.
// Built from a random path that covers the grid (shuffled with "backbite" moves), so a solution always exists.
// ======================================================================================================
class PathLinkGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "link") {
    private val n = (4 + level / 4).coerceAtMost(7)
    private val solution: List<Int>
    private val number = IntArray(n * n)          // 0 none, else 1..K
    private val k: Int
    private val path = ArrayList<Int>()
    override val hasHint = true

    init {
        val sol = Logic.hamiltonian(rnd, n)
        solution = sol
        k = ((n * n) * (0.36 - min(level, 24) * 0.008)).roundToInt().coerceIn(3, n * n / 2)
        val idx = (1 until sol.size - 1).shuffled(rnd).take(k - 2).sorted()
        val marks = listOf(0) + idx + listOf(sol.size - 1)
        marks.forEachIndexed { i, at -> number[sol[at]] = i + 1 }
        path.add(sol[0])
        host.status("Start at 1")
    }

    private fun nb(c: Int) = Logic.gridNeighbours(c, n)

    private fun board() = square()
    private fun cellAt(x: Float, y: Float): Int { val b = board(); val cs = b.width() / n; val cx = ((x - b.left) / cs).toInt(); val cy = ((y - b.top) / cs).toInt(); return if (cx in 0 until n && cy in 0 until n) cy * n + cx else -1 }
    private fun nextNumber() = path.maxOf { number[it] } + 1

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (over) return true
        val c = cellAt(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (c >= 0) { val at = path.indexOf(c); if (at >= 0) { while (path.size > at + 1) path.removeAt(path.size - 1) } }
            MotionEvent.ACTION_MOVE -> if (c >= 0 && c != path.last()) step(c)
            MotionEvent.ACTION_UP -> check()
        }
        invalidate(); return true
    }
    private fun step(c: Int) {
        if (path.size >= 2 && c == path[path.size - 2]) { path.removeAt(path.size - 1); host.tick(); return }   // back up
        if (c in path || c !in nb(path.last())) return
        if (number[c] != 0 && number[c] != nextNumber()) return       // numbers in order only
        path.add(c); host.tick()
        host.status("${path.size} of ${n * n} squares")
    }
    private fun check() { if (path.size == n * n && number[path.last()] == k) finishWin() }
    override fun hint() {
        var m = 0; while (m < path.size && m < solution.size && path[m] == solution[m]) m++
        while (path.size > maxOf(1, m)) path.removeAt(path.size - 1)
        if (path.size < solution.size) path.add(solution[path.size])
        host.status("${path.size} of ${n * n} squares"); invalidate(); check()
    }

    override fun draw2(c: Canvas) {
        val b = board(); val cs = b.width() / n
        rr(c, b, Theme.dp(16), p.surface)
        line.color = p.surface2; line.strokeWidth = Theme.dp(1)
        for (i in 1 until n) { c.drawLine(b.left + i * cs, b.top + cs * 0.15f, b.left + i * cs, b.bottom - cs * 0.15f, line); c.drawLine(b.left + cs * 0.15f, b.top + i * cs, b.right - cs * 0.15f, b.top + i * cs, line) }
        fun cx(i: Int) = b.left + (i % n + 0.5f) * cs
            fun cy(i: Int) = b.top + (i / n + 0.5f) * cs
        line.color = p.accent; line.strokeWidth = cs * 0.42f
        for (i in 1 until path.size) c.drawLine(cx(path[i - 1]), cy(path[i - 1]), cx(path[i]), cy(path[i]), line)
        if (path.isNotEmpty()) { fill.color = p.accent; c.drawCircle(cx(path.last()), cy(path.last()), cs * 0.24f, fill) }
        for (i in number.indices) if (number[i] > 0) {
            fill.color = p.text1; c.drawCircle(cx(i), cy(i), cs * 0.3f, fill)
            centerText(c, number[i].toString(), cx(i), cy(i), cs * 0.32f, p.bg)
        }
    }
}

@Suppress("unused") private fun unusedPath() = Path()
