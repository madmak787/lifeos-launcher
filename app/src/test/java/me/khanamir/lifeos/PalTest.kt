package me.khanamir.lifeos

import me.khanamir.lifeos.pals.Pal
import me.khanamir.lifeos.pals.PalDef
import me.khanamir.lifeos.pals.PalDefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class PalTest {
    private val def = PalDef("t", "Test", 100, 120, 110f, 100f, 1f,
        mapOf("idle" to (24 to true), "walk" to (12 to true), "run" to (12 to true), "air" to (12 to true),
            "wave" to (24 to false), "hit" to (12 to false), "sitdown" to (12 to false), "sit" to (24 to true), "standup" to (12 to false)),
        1f, 2f, listOf("wave"), "test")

    private fun pal(x: Float = 500f) = Pal(def, x, Random(1)).also { it.stand = 200f; it.floor = 1600f; it.width = 1000f; it.idle(0f) }
    private fun run(p: Pal, from: Float, secs: Float, others: List<Pal> = listOf(p)): Float {
        var t = from; while (t < from + secs) { t += 1 / 60f; p.step(t, 1 / 60f, others, music = false, night = false) }; return t
    }

    @Test fun staysOnTheFloorAndOnScreen() {
        val p = pal()
        run(p, 0f, 120f)
        assertTrue(p.x in 0f..1000f)
        assertTrue(p.lift >= 0f)
    }

    @Test fun walksToATappedSpot() {
        val p = pal(200f)
        p.walkTo(0f, 800f, run = false)
        assertEquals(Pal.S.WALK, p.s); assertEquals(1f, p.facing)
        run(p, 0f, 4f)   // 600 px at 200 px/s takes 3 s
        assertEquals(800f, p.x, 1f)
    }

    @Test fun thrownUpComesBackDownAndLands() {
        val p = pal()
        p.grab(500f, 1500f, 0f)
        assertEquals(Pal.S.HELD, p.s)
        p.drag(520f, 1300f, 0.05f); p.drag(560f, 1000f, 0.10f)
        p.release(0.10f)
        assertEquals(Pal.S.AIR, p.s)
        var t = 0.1f; var flew = false
        while (t < 6f && p.s == Pal.S.AIR) { t += 1 / 60f; p.step(t, 1 / 60f, listOf(p), false, false); if (p.lift > 100f) flew = true }
        assertTrue(flew)
        assertFalse(p.s == Pal.S.AIR)
        assertEquals(0f, p.lift, 0.01f)
        assertTrue("land" in p.events)
    }

    @Test fun throwOffTheTopShowsTheMarker() {
        val p = pal()
        p.grab(500f, 1500f, 0f); p.drag(500f, 1000f, 0.03f); p.drag(500f, 500f, 0.06f); p.release(0.06f)
        var t = 0.06f; var off = false
        while (t < 8f && p.s == Pal.S.AIR) { t += 1 / 60f; p.step(t, 1 / 60f, listOf(p), false, false); if (p.offTop()) off = true }
        assertTrue(off); assertEquals(Pal.S.MOVE, p.s)   // a hard landing plays the hit clip
    }

    @Test fun neighboursGreetAndSitDownGetsBackUp() {
        val a = pal(400f); a.greet = pal(500f)
        a.step(0.02f, 0.02f, listOf(a), false, false)
        assertEquals("wave", a.clip)
        val b = pal(); b.sitDown(0f)
        assertEquals("sitdown", b.clip)
        run(b, 0f, 30f, listOf(b))
        assertFalse(b.s == Pal.S.SITTING)
    }

    @Test fun everyBundledCharacterIsComplete() {
        assertTrue(PalDefs.ALL.isNotEmpty())
        for (d in PalDefs.ALL) {
            for (c in listOf("idle", "walk", "air")) assertTrue("${d.id} has $c", d.has(c))
            assertTrue(d.base > 0 && d.base <= d.h && d.stand > 0 && d.stand <= d.base)
            assertTrue(d.moves.all { d.has(it) })
            assertTrue(d.credit.isNotBlank())
        }
        assertEquals(PalDefs.ALL.size, PalDefs.ALL.map { it.id }.distinct().size)
    }
}
