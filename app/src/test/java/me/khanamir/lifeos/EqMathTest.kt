package me.khanamir.lifeos

import me.khanamir.lifeos.media.EqMath
import me.khanamir.lifeos.media.EqPreset
import org.junit.Assert.*
import org.junit.Test

class EqMathTest {
    private val g = floatArrayOf(6f, 4f, 2f, 0f, 0f, 0f, 0f, 2f, 4f, 6f)

    @Test fun interpolation() {
        assertEquals(6f, EqMath.gainAt(g, 20f), 0.001f)        // below the first band: flat
        assertEquals(6f, EqMath.gainAt(g, 20000f), 0.001f)     // above the last: flat
        assertEquals(4f, EqMath.gainAt(g, 62f), 0.001f)        // on a band: its gain
        assertEquals(3f, EqMath.gainAt(g, kotlin.math.sqrt(62f * 125f)), 0.05f)   // halfway on a log scale
        assertEquals(0f, EqMath.gainAt(g, 1000f), 0.001f)
    }

    @Test fun cutoffsRise() {
        val c = EqMath.cutoffs()
        assertEquals(10, c.size); assertEquals(20000f, c.last(), 0.1f)
        for (i in 0 until c.size - 1) { assertTrue(c[i] > EqMath.FREQS[i]); assertTrue(c[i] < EqMath.FREQS[i + 1]) }
    }

    @Test fun balance() {
        assertEquals(0f to 0f, EqMath.balanceDb(0))
        val (l, r) = EqMath.balanceDb(50); assertEquals(0f, r, 0.001f); assertEquals(-6.02f, l, 0.05f)
        assertEquals(-60f, EqMath.balanceDb(-100).second, 0.001f)
    }

    @Test fun headroomNeverBoosts() {
        assertEquals(0f, EqMath.headroom(EqMath.BUILT_IN[0]), 0.001f)
        assertTrue(EqMath.headroom(EqPreset("x", floatArrayOf(12f, 12f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), bass = 100)) >= -6f)
        assertTrue(EqMath.BUILT_IN.all { EqMath.headroom(it) <= 0f })
    }

    @Test fun presetsAreSane() {
        assertTrue(EqMath.BUILT_IN.size >= 15)
        assertEquals(EqMath.BUILT_IN.size, EqMath.BUILT_IN.map { it.name }.distinct().size)
        assertTrue(EqMath.BUILT_IN.all { it.gains.size == 10 && it.gains.all { g -> g in -EqMath.RANGE..EqMath.RANGE } && it.builtIn })
    }

    @Test fun volume() {
        assertEquals(0f, EqMath.volumeDb(100f), 0.001f)
        assertEquals(6.02f, EqMath.volumeDb(200f), 0.01f)
        assertEquals(-6.02f, EqMath.volumeDb(50f), 0.01f)
        assertEquals(0.043f, EqMath.volumeDb(100.5f), 0.001f)   // one 0.5% step is a tiny, smooth change
        assertEquals(-80f, EqMath.volumeDb(0f), 0.001f)
    }
}
