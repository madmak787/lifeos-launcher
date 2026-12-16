package me.khanamir.lifeos.games

import kotlin.random.Random

/** Pure rules for the v2.33 games, tested in CI. */
object Logic2 {
    // ---- 2048 ------------------------------------------------------------------------------------
    /** Slides one row towards index 0, merging equal neighbours once. Returns the new row and the points gained. */
    fun slideRow(row: IntArray): Pair<IntArray, Int> {
        val vals = row.filter { it != 0 }
        val out = IntArray(row.size); var k = 0; var pts = 0; var i = 0
        while (i < vals.size) {
            if (i + 1 < vals.size && vals[i] == vals[i + 1]) { out[k++] = vals[i] * 2; pts += vals[i] * 2; i += 2 }
            else { out[k++] = vals[i]; i++ }
        }
        return out to pts
    }
    /** Moves the whole n×n board: dir 0 up, 1 right, 2 down, 3 left. Returns (board, points, changed). */
    fun move2048(b: IntArray, n: Int, dir: Int): Triple<IntArray, Int, Boolean> {
        val out = b.copyOf(); var pts = 0
        for (line in 0 until n) {
            val idx = IntArray(n) { k -> when (dir) { 0 -> k * n + line; 2 -> (n - 1 - k) * n + line; 3 -> line * n + k; else -> line * n + (n - 1 - k) } }
            val (row, p) = slideRow(IntArray(n) { b[idx[it]] })
            pts += p; for (k in 0 until n) out[idx[k]] = row[k]
        }
        return Triple(out, pts, !out.contentEquals(b))
    }
    fun canMove2048(b: IntArray, n: Int) = (0..3).any { move2048(b, n, it).third }

    // ---- Lights out --------------------------------------------------------------------------------
    /** Pressing a light flips it and its four neighbours. */
    fun press(b: BooleanArray, n: Int, i: Int) {
        val x = i % n; val y = i / n
        b[i] = !b[i]
        if (x > 0) b[i - 1] = !b[i - 1]; if (x < n - 1) b[i + 1] = !b[i + 1]
        if (y > 0) b[i - n] = !b[i - n]; if (y < n - 1) b[i + n] = !b[i + n]
    }
    /** A puzzle made by pressing random lights, so it can always be solved by pressing the same ones again. */
    fun lights(rnd: Random, n: Int, presses: Int): Pair<BooleanArray, MutableSet<Int>> {
        val b = BooleanArray(n * n); val sol = HashSet<Int>()
        repeat(presses) { val i = rnd.nextInt(n * n); press(b, n, i); if (!sol.remove(i)) sol.add(i) }
        if (b.none { it }) { val i = rnd.nextInt(n * n); press(b, n, i); sol.add(i) }
        return b to sol
    }

    // ---- Slide puzzle -----------------------------------------------------------------------------
    /** Shuffled by random legal moves from the solved board, so it's always solvable. 0 is the gap. */
    fun slideShuffle(rnd: Random, n: Int, moves: Int): IntArray {
        val b = IntArray(n * n) { (it + 1) % (n * n) }
        var gap = n * n - 1; var prev = -1
        repeat(moves) {
            val x = gap % n; val y = gap / n
            val opts = listOfNotNull(if (x > 0) gap - 1 else null, if (x < n - 1) gap + 1 else null, if (y > 0) gap - n else null, if (y < n - 1) gap + n else null).filter { it != prev }
            val t = opts[rnd.nextInt(opts.size)]
            b[gap] = b[t]; b[t] = 0; prev = gap; gap = t
        }
        if (slideSolved(b)) { val t = if (gap % n > 0) gap - 1 else gap + 1; b[gap] = b[t]; b[t] = 0 }
        return b
    }
    fun slideSolved(b: IntArray) = b.indices.all { b[it] == (it + 1) % b.size }
    /** Tapping a tile in the gap's row or column slides that whole run toward the gap. Returns true if anything moved. */
    fun slideTap(b: IntArray, n: Int, i: Int): Boolean {
        val gap = b.indexOf(0); if (i == gap) return false
        val gx = gap % n; val gy = gap / n; val x = i % n; val y = i / n
        val step = when { gy == y -> if (x < gx) -1 else 1; gx == x -> if (y < gy) -n else n; else -> return false }
        var g = gap
        while (g != i) { b[g] = b[g + step]; b[g + step] = 0; g += step }
        return true
    }

    // ---- Mines ------------------------------------------------------------------------------------
    /** Places mines anywhere except the first tapped cell and its neighbours, so the first tap opens an area. */
    fun mines(rnd: Random, w: Int, h: Int, count: Int, safe: Int): BooleanArray {
        val m = BooleanArray(w * h)
        val sx = safe % w; val sy = safe / w
        val cells = (0 until w * h).filter { val x = it % w; val y = it / w; kotlin.math.abs(x - sx) > 1 || kotlin.math.abs(y - sy) > 1 }.shuffled(rnd)
        cells.take(count.coerceAtMost(cells.size)).forEach { m[it] = true }
        return m
    }
    fun around(m: BooleanArray, w: Int, h: Int, i: Int): Int {
        val x = i % w; val y = i / w; var c = 0
        for (dy in -1..1) for (dx in -1..1) { if (dx == 0 && dy == 0) continue; val nx = x + dx; val ny = y + dy; if (nx in 0 until w && ny in 0 until h && m[ny * w + nx]) c++ }
        return c
    }
    /** Opens a cell; empty areas open outward. Returns false if it was a mine. */
    fun open(m: BooleanArray, shown: BooleanArray, flags: BooleanArray, w: Int, h: Int, i: Int): Boolean {
        if (shown[i] || flags[i]) return true
        if (m[i]) return false
        val stack = ArrayDeque<Int>(); stack.add(i)
        while (stack.isNotEmpty()) {
            val c = stack.removeLast(); if (shown[c]) continue
            shown[c] = true; flags[c] = false
            if (around(m, w, h, c) == 0) {
                val x = c % w; val y = c / w
                for (dy in -1..1) for (dx in -1..1) { val nx = x + dx; val ny = y + dy; if (nx in 0 until w && ny in 0 until h) { val k = ny * w + nx; if (!shown[k] && !m[k]) stack.add(k) } }
            }
        }
        return true
    }
}
