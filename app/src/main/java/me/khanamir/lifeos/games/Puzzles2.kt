package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// ======================================================================================================
// Car jam: a 6×6 lot. Slide vehicles along their length; get the red car out of the gap on the right.
// Each level is a random lot checked with a breadth-first solver, keeping the hardest one found in about a
// second (more moves needed at higher levels). The same solver gives hints.
// ======================================================================================================
class CarJamGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "jam") {
    private var cars: List<Logic.Car> = emptyList()
    private var pos = IntArray(0)          // the moving coordinate of each car
    private var ready = false
    private var moves = 0; private var minMoves = 0
    private var drag = -1; private var dragOff = 0f; private var dragPx = 0f; private var lo = 0; private var hi = 0
    private var exitAt = 0L
    override val hasHint = true
    private val main = Handler(Looper.getMainLooper())

    init {
        host.status("Making a puzzle…")
        val seed = rnd.nextLong()
        Thread({
            val r = java.util.Random(seed)
            val target = min(2 + level / 2, 16)
            var best: Triple<List<Logic.Car>, IntArray, Int>? = null
            val until = SystemClock.uptimeMillis() + 1400
            var tries = 0
            while ((best == null || best.third < target) && (SystemClock.uptimeMillis() < until || best == null) && tries < 4000) {
                tries++
                val (cs, ps) = Logic.carLot(r, (4 + level / 3).coerceAtMost(13))
                val sol = solve(cs, ps, 60_000) ?: continue
                if (sol.size < 1) continue
                if (best == null || sol.size > best.third) best = Triple(cs, ps, sol.size)
            }
            main.post { best?.let { cars = it.first; pos = it.second; minMoves = it.third; ready = true; host.status("Best: $minMoves moves"); invalidate() } }
        }, "lifeos-carjam").apply { isDaemon = true; start() }
    }

    private fun range(cs: List<Logic.Car>, ps: IntArray, i: Int) = Logic.carRange(cs, ps, i)
    private fun solve(cs: List<Logic.Car>, start: IntArray, cap: Int) = Logic.carSolve(cs, start, cap)

    private fun board() = square()
    private fun carRect(b: RectF, i: Int, px: Float? = null): RectF {
        val cs = b.width() / 6; val c = cars[i]; val at = px ?: (pos[i] * cs); val m = cs * 0.07f
        return if (c.horiz) RectF(b.left + at + m, b.top + c.fixed * cs + m, b.left + at + c.len * cs - m, b.top + (c.fixed + 1) * cs - m)
        else RectF(b.left + c.fixed * cs + m, b.top + at + m, b.left + (c.fixed + 1) * cs - m, b.top + at + c.len * cs - m)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!ready || over || exitAt > 0) return true
        val b = board(); val cs = b.width() / 6
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                drag = cars.indices.firstOrNull { carRect(b, it).contains(e.x, e.y) } ?: -1
                if (drag >= 0) { val r = range(cars, pos, drag); lo = r.first; hi = r.second; dragPx = pos[drag] * cs; dragOff = (if (cars[drag].horiz) e.x - b.left else e.y - b.top) - dragPx }
            }
            MotionEvent.ACTION_MOVE -> if (drag >= 0) {
                val v = (if (cars[drag].horiz) e.x - b.left else e.y - b.top) - dragOff
                dragPx = v.coerceIn(lo * cs, hi * cs)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drag >= 0) {
                val np = (dragPx / cs).roundToInt().coerceIn(lo, hi)
                if (np != pos[drag]) { pos[drag] = np; moves++; host.tick(); host.status("$moves moves · best $minMoves") }
                if (drag == 0 && pos[0] == 4) { exitAt = SystemClock.uptimeMillis(); animate(true); postDelayed({ finishWin() }, 550) }
                drag = -1
            }
        }
        invalidate(); return true
    }

    override fun hint() {
        if (!ready || over) return
        val s = solve(cars, pos, 120_000)
        if (s == null) { host.status("No solution from here. Try Restart"); return }
        if (s.isEmpty()) return
        val (car, np) = s[0]; pos[car] = np; moves++; host.tick(); host.status("$moves moves · ${s.size - 1} to go")
        if (car == 0 && np == 4) { exitAt = SystemClock.uptimeMillis(); animate(true); postDelayed({ finishWin() }, 550) }
        invalidate()
    }

    override fun draw2(c: Canvas) {
        val b = board(); val cs = b.width() / 6
        rr(c, b, Theme.dp(16), p.surface)
        fill.color = p.surface2
        for (i in 0 until 36) c.drawRoundRect(RectF(b.left + (i % 6) * cs + cs * 0.1f, b.top + (i / 6) * cs + cs * 0.1f, b.left + (i % 6 + 1) * cs - cs * 0.1f, b.top + (i / 6 + 1) * cs - cs * 0.1f), cs * 0.12f, cs * 0.12f, fill)
        // Exit gap.
        fill.color = p.accent; c.drawRoundRect(RectF(b.right - Theme.dp(4), b.top + 2 * cs + cs * 0.2f, b.right + Theme.dp(4), b.top + 3 * cs - cs * 0.2f), Theme.dp(3), Theme.dp(3), fill)
        if (!ready) { centerText(c, "Making a puzzle…", b.centerX(), b.centerY(), Theme.dp(16), p.text2); return }
        for (i in cars.indices) {
            var px: Float? = if (i == drag) dragPx else null
            if (i == 0 && exitAt > 0) { val t = ((SystemClock.uptimeMillis() - exitAt) / 500f).coerceIn(0f, 1f); px = (4 + t * t * 3) * cs }
            val r = carRect(b, i, px)
            val col = if (i == 0) 0xFFE5484D.toInt() else if (cars[i].len == 3) GameColors.of(1 + i % 3) else GameColors.of(4 + i % 5)
            rr(c, r, cs * 0.18f, col)
            // Windscreen strip, so the car reads as a car.
            fill.color = Theme.withAlpha(0xFF000000.toInt(), 0.22f)
            val w = if (cars[i].horiz) RectF(r.right - cs * 0.42f, r.top + r.height() * 0.2f, r.right - cs * 0.26f, r.bottom - r.height() * 0.2f)
                    else RectF(r.left + r.width() * 0.2f, r.top + cs * 0.26f, r.right - r.width() * 0.2f, r.top + cs * 0.42f)
            c.drawRoundRect(w, Theme.dp(3), Theme.dp(3), fill)
        }
        if (exitAt == 0L) animate(false)
    }
}

// ======================================================================================================
// Nut sort: stacks of coloured nuts on bolts. Move the top group of nuts onto an empty bolt or onto the same
// colour, while there's room. Every bolt ends one colour (or empty). Levels are shuffled until a search finds
// a solution with exactly these rules, which also drives the hint.
// ======================================================================================================
class NutSortGame(ctx: Context, level: Int, host: GameHost) : GameBoard(ctx, level, host, "nuts") {
    private val k = (3 + level / 3).coerceAtMost(9)
    private val cap = 4
    private var bolts: MutableList<MutableList<Int>> = mutableListOf()
    private var lifted = -1
    private var moves = 0
    private var liftAt = 0L
    override val hasHint = true

    init { bolts = Logic.nutShuffle(rnd, k, cap); host.status("Tap a bolt, then where to put its top nuts") }

    private fun done(b: List<List<Int>>) = Logic.nutsDone(b, cap)
    private fun topGroup(s: List<Int>) = Logic.nutTopGroup(s)
    private fun canMove(b: List<List<Int>>, a: Int, t: Int) = Logic.nutCanMove(b, a, t, cap)
    private fun move(b: MutableList<MutableList<Int>>, a: Int, t: Int) = Logic.nutMove(b, a, t, cap)
    // Hints follow one whole solution, so asking again never sends you back and forth.
    private var plan: List<Pair<Int, Int>>? = null; private var planAt = 0

    private fun layout(): List<RectF> {
        val n = bolts.size; val perRow = if (n <= 6) n else (n + 1) / 2; val rows = if (n <= 6) 1 else 2
        val w = width.toFloat() / perRow; val rowH = height.toFloat() / rows
        val bw = min(w * 0.7f, Theme.dp(64)); val bh = min(rowH * 0.8f, bw * 3.2f)
        return (0 until n).map { i ->
            val r = i / perRow; val col = i % perRow
            val inRow = if (r == rows - 1) n - perRow * (rows - 1) else perRow
            val x0 = (width - inRow * w) / 2
            val cx = x0 + (col + 0.5f) * w; val by = (r + 1) * rowH - rowH * 0.08f
            RectF(cx - bw / 2, by - bh, cx + bw / 2, by)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP || over) return true
        val rs = layout(); val i = rs.indexOfFirst { RectF(it.left - Theme.dp(8), it.top - Theme.dp(40), it.right + Theme.dp(8), it.bottom + Theme.dp(8)).contains(e.x, e.y) }
        if (i < 0) { lifted = -1; invalidate(); return true }
        if (lifted < 0) { if (bolts[i].isNotEmpty()) { lifted = i; liftAt = SystemClock.uptimeMillis(); host.tick() } }
        else if (lifted == i) lifted = -1
        else if (canMove(bolts, lifted, i)) {
            plan?.let { pl -> if (planAt < pl.size && pl[planAt] == (lifted to i)) planAt++ else plan = null }
            move(bolts, lifted, i); moves++; lifted = -1; host.tick(); host.status("$moves moves")
            if (done(bolts)) postDelayed({ finishWin() }, 300)
            else if (bolts.indices.none { a -> bolts.indices.any { t -> canMove(bolts, a, t) } }) postDelayed({ finishLose("No moves left") }, 400)
        } else { host.thud(); lifted = if (bolts[i].isNotEmpty()) i else -1 }
        animate(true); invalidate(); return true
    }

    override fun hint() {
        if (plan == null || planAt >= plan!!.size) { plan = Logic.nutPlan(bolts, cap, 200_000); planAt = 0 }
        val pl = plan
        if (pl == null) { host.status("Stuck from here. Try Restart"); return }
        if (planAt >= pl.size) return
        val m = pl[planAt]
        lifted = m.first; liftAt = SystemClock.uptimeMillis(); host.status("Move it to bolt ${m.second + 1}"); invalidate()
    }

    override fun draw2(c: Canvas) {
        val rs = layout()
        for (i in bolts.indices) {
            val r = rs[i]; val nh = min(r.height() / (cap + 1.2f), r.width() * 0.46f)
            // Base and threaded rod.
            rr(c, RectF(r.left - Theme.dp(6), r.bottom - Theme.dp(8), r.right + Theme.dp(6), r.bottom), Theme.dp(4), p.surface3)
            rr(c, RectF(r.centerX() - Theme.dp(4), r.top, r.centerX() + Theme.dp(4), r.bottom - Theme.dp(6)), Theme.dp(4), p.surface2)
            val s = bolts[i]
            val liftN = if (i == lifted) topGroup(s) else 0
            for (j in s.indices) {
                val up = if (j >= s.size - liftN) (Theme.dp(26) * (((SystemClock.uptimeMillis() - liftAt) / 160f).coerceAtMost(1f))) else 0f
                val y = r.bottom - Theme.dp(8) - (j + 1) * nh - up
                val nr = RectF(r.left, y + nh * 0.08f, r.right, y + nh * 0.92f)
                rr(c, nr, nh * 0.28f, GameColors.of(s[j]))
                fill.color = Theme.withAlpha(0xFFFFFFFF.toInt(), 0.22f); c.drawRoundRect(RectF(nr.left + nr.width() * 0.12f, nr.top + nr.height() * 0.15f, nr.right - nr.width() * 0.12f, nr.top + nr.height() * 0.38f), nh * 0.1f, nh * 0.1f, fill)
                fill.color = Theme.withAlpha(0xFF000000.toInt(), 0.35f); c.drawCircle(nr.centerX(), nr.centerY(), nh * 0.14f, fill)
            }
        }
        if (SystemClock.uptimeMillis() - liftAt > 200) animate(false)
    }
}

@Suppress("unused") private fun unusedAbs() = abs(0)
