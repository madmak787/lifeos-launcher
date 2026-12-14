package me.khanamir.lifeos.games

import java.util.ArrayDeque
import java.util.Random

/** Puzzle generators and solvers with no Android classes, so they run in unit tests. */
object Logic {
    // ---- Arrows -----------------------------------------------------------------------------------------
    private val adx = intArrayOf(0, 1, 0, -1); private val ady = intArrayOf(-1, 0, 1, 0)
    fun arrowFree(g: IntArray, n: Int, i: Int): Boolean {
        val d = g[i]; var x = i % n + adx[d]; var y = i / n + ady[d]
        while (x in 0 until n && y in 0 until n) { if (g[y * n + x] >= 0) return false; x += adx[d]; y += ady[d] }
        return true
    }
    fun arrowsStuck(g: IntArray, n: Int): List<Int> {
        val c = g.copyOf(); var moved = true
        while (moved) { moved = false; for (i in c.indices) if (c[i] >= 0 && arrowFree(c, n, i)) { c[i] = -1; moved = true } }
        return c.indices.filter { c[it] >= 0 }
    }
    /** -1 empty, 0 up, 1 right, 2 down, 3 left. Always clearable. */
    fun arrows(rnd: Random, n: Int, density: Double): IntArray {
        val g = IntArray(n * n) { -1 }
        for (i in g.indices) if (rnd.nextDouble() < density) g[i] = rnd.nextInt(4)
        if (g.none { it >= 0 }) g[0] = 1
        var tries = 0
        while (true) {
            val stuck = arrowsStuck(g, n)
            if (stuck.isEmpty()) break
            if (++tries > 300) { stuck.forEach { g[it] = -1 }; break }
            stuck.forEach { if (rnd.nextInt(3) == 0) g[it] = rnd.nextInt(4) }
            g[stuck[rnd.nextInt(stuck.size)]] = rnd.nextInt(4)
        }
        return g
    }

    // ---- Path link ----------------------------------------------------------------------------------------
    fun gridNeighbours(c: Int, n: Int): List<Int> { val x = c % n; val y = c / n; return listOfNotNull(if (x > 0) c - 1 else null, if (x < n - 1) c + 1 else null, if (y > 0) c - n else null, if (y < n - 1) c + n else null) }
    /** A random path through every cell of an n×n grid: serpentine, then many "backbite" moves. */
    fun hamiltonian(rnd: Random, n: Int): List<Int> {
        val p = ArrayList<Int>()
        for (y in 0 until n) for (x in 0 until n) p.add(y * n + if (y % 2 == 0) x else n - 1 - x)
        repeat(n * n * 30) {
            if (rnd.nextBoolean()) p.reverse()
            val opts = gridNeighbours(p[0], n).filter { it != p[1] }
            if (opts.isNotEmpty()) { val i = p.indexOf(opts[rnd.nextInt(opts.size)]); p.subList(0, i).reverse() }
        }
        return p
    }
    fun isHamiltonian(p: List<Int>, n: Int) = p.size == n * n && p.toSet().size == n * n && (1 until p.size).all { p[it] in gridNeighbours(p[it - 1], n) }

    // ---- Car jam ----------------------------------------------------------------------------------------------
    class Car(val fixed: Int, val len: Int, val horiz: Boolean)
    fun carOcc(cs: List<Car>, ps: IntArray, skip: Int = -1): BooleanArray {
        val o = BooleanArray(36)
        for (i in cs.indices) if (i != skip) { val c = cs[i]; for (k in 0 until c.len) o[if (c.horiz) c.fixed * 6 + ps[i] + k else (ps[i] + k) * 6 + c.fixed] = true }
        return o
    }
    fun carRange(cs: List<Car>, ps: IntArray, i: Int): Pair<Int, Int> {
        val o = carOcc(cs, ps, i); val c = cs[i]
        fun free(x: Int) = !o[if (c.horiz) c.fixed * 6 + x else x * 6 + c.fixed]
        var a = ps[i]; while (a - 1 >= 0 && free(a - 1)) a--
        var b = ps[i]; while (b + c.len <= 5 && free(b + c.len)) b++
        return a to b
    }
    fun carLot(r: Random, count: Int): Pair<List<Car>, IntArray> {
        val occ = BooleanArray(36); val cs = ArrayList<Car>(); val ps = ArrayList<Int>()
        val redX = r.nextInt(3); cs.add(Car(2, 2, true)); ps.add(redX); occ[12 + redX] = true; occ[12 + redX + 1] = true
        var guard = 0
        while (cs.size < count && guard++ < 400) {
            val horiz = r.nextBoolean(); val len = if (r.nextInt(4) == 0) 3 else 2
            val fixed = r.nextInt(6); if (horiz && fixed == 2) continue
            val at = r.nextInt(7 - len)
            val cells = (0 until len).map { if (horiz) fixed * 6 + at + it else (at + it) * 6 + fixed }
            if (cells.any { occ[it] }) continue
            cells.forEach { occ[it] = true }; cs.add(Car(fixed, len, horiz)); ps.add(at)
        }
        return cs to ps.toIntArray()
    }
    private fun carKey(ps: IntArray): Long { var k = 0L; for (v in ps) k = (k shl 3) or v.toLong(); return k }
    /** Fewest slides to get car 0 to column 4, as (car, new position); null if none within [cap] states. */
    fun carSolve(cs: List<Car>, start: IntArray, cap: Int): List<Pair<Int, Int>>? {
        if (start[0] == 4) return emptyList()
        val prev = HashMap<Long, Triple<Long, Int, Int>>()
        val q = ArrayDeque<IntArray>(); val k0 = carKey(start)
        q.add(start); prev[k0] = Triple(-1L, -1, -1)
        while (q.isNotEmpty() && prev.size < cap) {
            val s = q.poll()!!; val ks = carKey(s)
            for (i in cs.indices) {
                val (a, b) = carRange(cs, s, i)
                for (np in a..b) {
                    if (np == s[i]) continue
                    val t = s.copyOf(); t[i] = np; val kt = carKey(t)
                    if (prev.containsKey(kt)) continue
                    prev[kt] = Triple(ks, i, np)
                    if (i == 0 && np == 4) {
                        val out = ArrayList<Pair<Int, Int>>(); var k = kt
                        while (true) { val (pk, car, p2) = prev[k]!!; if (pk == -1L) break; out.add(car to p2); k = pk }
                        return out.reversed()
                    }
                    q.add(t)
                }
            }
        }
        return null
    }

    // ---- Nut sort ------------------------------------------------------------------------------------------------
    fun nutsDone(b: List<List<Int>>, cap: Int) = b.all { it.isEmpty() || (it.size == cap && it.all { c -> c == it[0] }) }
    fun nutTopGroup(s: List<Int>): Int { if (s.isEmpty()) return 0; var n = 1; while (n < s.size && s[s.size - 1 - n] == s.last()) n++; return n }
    fun nutCanMove(b: List<List<Int>>, a: Int, t: Int, cap: Int) = a != t && b[a].isNotEmpty() && b[t].size < cap && (b[t].isEmpty() || b[t].last() == b[a].last())
    fun nutMove(b: MutableList<MutableList<Int>>, a: Int, t: Int, cap: Int) { val n = minOf(nutTopGroup(b[a]), cap - b[t].size); repeat(n) { b[t].add(b[a].removeAt(b[a].size - 1)) } }
    /** First move of a solution (or -1,-1 if already solved); null if none found within [budget] states. */
    fun nutSolve(start: List<List<Int>>, cap: Int, budget0: Int): Pair<Int, Int>? =
        nutPlan(start, cap, budget0)?.let { it.firstOrNull() ?: (-1 to -1) }

    /** A whole solution as moves (empty if already solved); null if none found within [budget] states. */
    fun nutPlan(start: List<List<Int>>, cap: Int, budget0: Int): List<Pair<Int, Int>>? {
        val seen = HashSet<String>(); var budget = budget0
        val path = ArrayList<Pair<Int, Int>>()
        fun key(b: List<List<Int>>) = b.map { it.joinToString(",") }.sorted().joinToString("|")
        fun dfs(b: MutableList<MutableList<Int>>): Boolean {
            if (nutsDone(b, cap)) return true
            if (--budget < 0) return false
            if (!seen.add(key(b))) return false
            for (a in b.indices) for (t in b.indices) {
                if (!nutCanMove(b, a, t, cap)) continue
                if (b[t].isEmpty() && b[a].size == nutTopGroup(b[a])) continue
                val copy = b.map { it.toMutableList() }.toMutableList(); nutMove(copy, a, t, cap)
                path.add(a to t)
                if (dfs(copy)) return true
                path.removeAt(path.size - 1)
            }
            return false
        }
        return if (dfs(start.map { it.toMutableList() }.toMutableList())) path else null
    }
    fun nutShuffle(rnd: Random, k: Int, cap: Int): MutableList<MutableList<Int>> {
        var tries = 0
        while (true) {
            val nuts = (0 until k).flatMap { c -> List(cap) { c } }.shuffled(rnd)
            val b = (0 until k).map { i -> nuts.subList(i * cap, (i + 1) * cap).toMutableList() }.toMutableList()
            b.add(mutableListOf()); b.add(mutableListOf())
            if (!nutsDone(b, cap) && (nutSolve(b, cap, 80_000) != null || ++tries > 25)) return b
        }
    }
}
