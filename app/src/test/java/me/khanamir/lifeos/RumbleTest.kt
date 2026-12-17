package me.khanamir.lifeos

import me.khanamir.lifeos.retro.Rumble
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RumbleTest {
    private var t = 0L
    private val got = ArrayList<Int>()
    private val r = Rumble({ t }) { got.add(it) }

    @Test fun lowLongNoiseIsACrash() { r.noise(15, low = true, long = true); assertEquals(listOf(Rumble.CRASH), got) }
    @Test fun lowShortNoiseIsAHit() { r.noise(15, low = true, long = false); assertEquals(listOf(Rumble.HIT), got) }
    @Test fun sharpNoiseIsAShot() { r.noise(12, low = false, long = false); assertEquals(listOf(Rumble.SHOT), got) }
    @Test fun quietNoiseIsIgnored() { r.noise(4, low = true, long = true); r.noise(8, low = false, long = false); assertTrue(got.isEmpty()) }
    @Test fun risingSweepIsAJump() { r.sweepUp(15); assertEquals(listOf(Rumble.JUMP), got) }

    @Test fun closeEffectsMergeUnlessStronger() {
        r.noise(12, low = false, long = false); t += 30
        r.noise(12, low = false, long = false)          // same kind, too soon
        t += 10; r.noise(15, low = true, long = true)   // stronger: gets through
        t += 200; r.noise(12, low = false, long = false)
        assertEquals(listOf(Rumble.SHOT, Rumble.CRASH, Rumble.SHOT), got)
    }

    @Test fun steadyDrumBeatIsMusic() {
        // Snare every 250 ms: the first hits pass, then the beat is recognised and the rest are left out.
        repeat(10) { r.noise(15, low = false, long = false); t += 250 }
        assertTrue("got ${got.size}", got.size <= 4)
        assertTrue(r.music(t))
    }

    @Test fun crashStillCutsThroughABeat() {
        repeat(5) { r.noise(15, low = false, long = false); t += 250 }
        got.clear()
        r.noise(15, low = true, long = true)
        assertEquals(listOf(Rumble.CRASH), got)
    }

    @Test fun irregularShotsAreNotMusic() {
        for (gap in longArrayOf(120, 410, 180, 650, 90, 300)) { r.noise(12, low = false, long = false); t += gap }
        assertEquals(6, got.size)
    }

    @Test fun constantRestartsAreBusy() {
        repeat(20) { r.noise(15, low = true, long = true); t += 50 }
        assertTrue(r.busy(t))
        assertTrue("got ${got.size}", got.size <= 6)
    }

    @Test fun offMeansNothing() { r.enabled = false; r.noise(15, true, true); r.sweepUp(15); assertTrue(got.isEmpty()) }
}
