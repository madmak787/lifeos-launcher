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

class StageTest {
    private fun def(id: String, moves: List<String>) = me.khanamir.lifeos.pals.PalDef(id, id, 100, 120, 110f, 100f, 1f,
        (listOf("idle", "walk", "run", "air", "hit", "dance") + moves).associateWith { (12 to (it in listOf("idle", "walk", "run", "air", "dance"))) }, 1f, 2f, moves, "test")

    @Test fun scenesPlayOutWithBubblesAndEnd() {
        val rnd = java.util.Random(3)
        val pals = listOf(Pal(def("robot", listOf("punch", "wave", "yes")), 200f, rnd), Pal(def("knight", listOf("cheer", "interact")), 800f, rnd))
        pals.forEach { it.stand = 200f; it.floor = 1600f; it.width = 1000f; it.idle(0f) }
        val st = me.khanamir.lifeos.pals.Stage(rnd)
        var t = 0f; var scenes = 0; var talked = 0; var hadScene = false; val kinds = HashSet<String>()
        while (t < 900f) {
            t += 1 / 30f
            st.step(t, pals, music = t > 600f, night = false)
            pals.forEach { it.step(t, 1 / 30f, pals, false, false) }
            val sc = st.scene
            if (sc != null && !hadScene) { scenes++; kinds.add(sc.kind) }
            hadScene = sc != null
            if (pals.any { it.bubble != null && it.bubble!!.kind == 0 }) talked++
            pals.forEach { assertTrue(it.x in 0f..1000f) }
        }
        assertTrue("several scenes ($scenes)", scenes >= 10)
        assertTrue("varied episodes: $kinds", kinds.size >= 8 && "challenge" in kinds && "joke" in kinds)
        assertTrue(talked > 0)
        assertTrue("scenes end", pals.all { it.scene == null } || st.scene != null)
    }

    @Test fun oneSpeakerAtATimeAndNightEpisodes() {
        val rnd = java.util.Random(9)
        val pals = listOf(Pal(def("mage", listOf("spell", "cheer")), 200f, rnd), Pal(def("knight", listOf("cheer", "interact")), 800f, rnd))
        pals.forEach { it.stand = 200f; it.floor = 1600f; it.width = 1000f; it.idle(0f) }
        val st = me.khanamir.lifeos.pals.Stage(rnd).apply { hour = { 3 }; clock = { "3:00 AM" } }
        var t = 0f; var both = 0; val kinds = HashSet<String>(); var thoughts = 0
        while (t < 900f) {
            t += 1 / 30f
            st.step(t, pals, false, true); pals.forEach { it.step(t, 1 / 30f, pals, false, true) }
            st.scene?.let { kinds.add(it.kind) }
            val talking = pals.filter { b -> b.bubble.let { it != null && it.kind == 0 && t < it.until - 0.3f } }
            if (talking.size > 1) both++
            if (pals.any { it.bubble?.kind == 2 && it.bubble?.text != "Zzz…" } && st.scene == null) thoughts++
            if (st.scene == null) pals.forEach { assertTrue("no random lying with company", it.s != Pal.S.LYING || t < 1f || kinds.contains("bedtime")) }
        }
        assertTrue("overlapping speech frames: $both", both < 30)
        assertTrue("night episodes: $kinds", "bedtime" in kinds || "stars" in kinds)
        assertEquals("no thought bubbles between scenes with company", 0, thoughts)
    }

    @Test fun pickingSomeoneUpEndsTheScene() {
        val rnd = java.util.Random(1)
        val pals = listOf(Pal(def("a", listOf("wave")), 300f, rnd), Pal(def("b", listOf("wave")), 700f, rnd))
        pals.forEach { it.stand = 200f; it.floor = 1600f; it.width = 1000f; it.idle(0f) }
        val st = me.khanamir.lifeos.pals.Stage(rnd)
        var t = 0f
        while (st.scene == null && t < 60f) { t += 0.05f; st.step(t, pals, false, false); pals.forEach { it.step(t, 0.05f, pals, false, false) } }
        assertTrue(st.scene != null)
        pals[0].grab(pals[0].x, 1500f, t)
        t += 0.05f; st.step(t, pals, false, false)
        assertEquals(null, st.scene); assertEquals(null, pals[1].scene); assertEquals(null, pals[0].scene)
    }
}
