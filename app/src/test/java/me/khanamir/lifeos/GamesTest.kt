package me.khanamir.lifeos

import me.khanamir.lifeos.games.Logic2
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Rules of the v2.33 games. */
class GamesTest {
    @Test fun merge2048() {
        assertArrayEquals(intArrayOf(4, 0, 0, 0), Logic2.slideRow(intArrayOf(2, 2, 0, 0)).first)
        assertArrayEquals(intArrayOf(4, 4, 0, 0), Logic2.slideRow(intArrayOf(2, 2, 2, 2)).first)   // each tile merges once
        assertArrayEquals(intArrayOf(4, 2, 0, 0), Logic2.slideRow(intArrayOf(2, 2, 2, 0)).first)
        assertEquals(8, Logic2.slideRow(intArrayOf(2, 2, 2, 2)).second)
        val b = intArrayOf(2, 0, 0, 2,  0, 0, 0, 0,  0, 0, 0, 0,  0, 0, 0, 0)
        val (r, pts, changed) = Logic2.move2048(b, 4, 1)   // right
        assertEquals(4, r[3]); assertEquals(4, pts); assertTrue(changed)
        val full = intArrayOf(2, 4, 2, 4,  4, 2, 4, 2,  2, 4, 2, 4,  4, 2, 4, 2)
        assertFalse(Logic2.canMove2048(full, 4))
    }

    @Test fun lightsOutIsAlwaysSolvable() {
        repeat(30) { seed ->
            val (b, sol) = Logic2.lights(Random(seed), 5, 8)
            sol.forEach { Logic2.press(b, 5, it) }
            assertTrue(b.none { it })
        }
    }

    @Test fun slidePuzzle() {
        repeat(20) { seed ->
            val b = Logic2.slideShuffle(Random(seed), 4, 80)
            assertFalse(Logic2.slideSolved(b))
            assertEquals((0 until 16).toSet(), b.toSet())
        }
        val b = intArrayOf(1, 2, 3, 4, 5, 6, 7, 0, 8)   // gap at 7
        assertTrue(Logic2.slideTap(b, 3, 8)); assertTrue(Logic2.slideSolved(b))
        assertFalse(Logic2.slideTap(b, 3, 0))   // not in the gap's row or column
    }

    @Test fun minesFirstTapIsSafe() {
        val m = Logic2.mines(Random(1), 9, 9, 15, 40)
        assertEquals(15, m.count { it })
        for (dy in -1..1) for (dx in -1..1) assertFalse(m[(4 + dy) * 9 + 4 + dx])
        val shown = BooleanArray(81); val flags = BooleanArray(81)
        assertTrue(Logic2.open(m, shown, flags, 9, 9, 40))
        assertTrue(shown.count { it } >= 9)
        assertTrue(shown.indices.none { shown[it] && m[it] })
    }
}
