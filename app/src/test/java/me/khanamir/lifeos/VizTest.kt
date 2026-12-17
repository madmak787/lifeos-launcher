package me.khanamir.lifeos

import me.khanamir.lifeos.standby.Audio
import me.khanamir.lifeos.standby.G
import me.khanamir.lifeos.standby.Viz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class VizTest {
    /** Records what a screen draws and fails on any coordinate that isn't a real number. */
    private class Rec(override val w: Float, override val h: Float) : G {
        var calls = 0; var feedbacks = 0; var firstWasFeedback = false; var zoomMin = 9f; var zoomMax = 0f; var keepMax = 0f
        private fun ok(vararg v: Float) { calls++; for (x in v) assertTrue("bad number $x", x.isFinite()) }
        fun frame() { calls = 0; firstWasFeedback = false }
        override fun clear(c: Int) { ok() }
        override fun rect(l: Float, t: Float, r: Float, b: Float, c: Int, add: Boolean) = ok(l, t, r, b)
        override fun vgrad(l: Float, t: Float, r: Float, b: Float, c0: Int, c1: Int, add: Boolean) = ok(l, t, r, b)
        override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, c: Int, add: Boolean) = ok(x0, y0, x1, y1, width)
        override fun circle(cx: Float, cy: Float, r: Float, c: Int, add: Boolean) = ok(cx, cy, r)
        override fun ring(cx: Float, cy: Float, r: Float, width: Float, c: Int, add: Boolean) = ok(cx, cy, r, width)
        override fun glow(cx: Float, cy: Float, r: Float, c: Int) = ok(cx, cy, r)
        override fun path(x: FloatArray, y: FloatArray, n: Int, width: Float, c: Int, closed: Boolean, add: Boolean) { assertTrue(n <= x.size && n <= y.size); for (i in 0 until n) ok(x[i], y[i]); ok(width) }
        override fun fill(x: FloatArray, y: FloatArray, n: Int, c: Int, add: Boolean) { assertTrue(n <= x.size && n <= y.size); for (i in 0 until n) ok(x[i], y[i]) }
        override fun text(s: String, x: Float, y: Float, size: Float, c: Int, center: Boolean) = ok(x, y, size)
        override fun feedback(zoom: Float, deg: Float, keep: Float) {
            if (calls == 0) firstWasFeedback = true
            ok(zoom, deg, keep); feedbacks++
            zoomMin = minOf(zoomMin, zoom); zoomMax = maxOf(zoomMax, zoom); keepMax = maxOf(keepMax, keep)
        }
    }

    /** Ten seconds of fake music at 60 fps: a kick every half second, moving bands and wave. */
    private fun run(v: Viz, g: Rec, frames: Int = 600, silent: Boolean = false) {
        val a = Audio(); var beats = 0
        for (f in 0 until frames) {
            val t = f / 60f
            a.t = t; a.dt = 1 / 60f
            val kick = !silent && f % 30 == 0
            if (kick) beats++
            a.beat = kick; a.beats = beats; a.pulse = if (silent) 0f else maxOf(0f, 1f - (f % 30) / 12f)
            for (i in a.bands.indices) a.bands[i] = if (silent) 0f else (0.5f + 0.5f * sin(t * 3 + i * 0.4f)) * (1f - i / 60f)
            for (i in a.wave.indices) a.wave[i] = if (silent) 0f else sin(t * 20 + i * 0.3f) * 0.6f
            a.bass = a.avg(0, 6); a.mid = a.avg(12, 28); a.high = a.avg(30, 48); a.energy = a.avg(0, 48); a.bpm = if (silent) 0 else 120
            a.title = "Song · Artist"
            g.frame(); v.draw(g, a)
            assertTrue("${v.name} drew ${g.calls} things in one frame", g.calls < 6000)
            if (v.feedback) assertTrue("${v.name} must start from the zoomed previous frame", g.firstWasFeedback)
        }
    }

    @Test fun everyScreenDrawsInPortraitAndLandscapeWithAndWithoutMusic() {
        for (i in Viz.FIRST until Viz.NAMES.size) {
            for ((w, h) in listOf(1080f to 2400f, 2400f to 1080f, 400f to 300f)) {
                run(Viz.make(i)!!, Rec(w, h))
                run(Viz.make(i)!!, Rec(w, h), 120, silent = true)
            }
        }
    }

    @Test fun namesAboutAndMakeLineUp() {
        assertEquals(Viz.NAMES.size, Viz.ABOUT.size)
        assertNull(Viz.make(0)); assertNull(Viz.make(1)); assertNull(Viz.make(Viz.NAMES.size))
        for (i in Viz.FIRST until Viz.NAMES.size) { val v = Viz.make(i); assertNotNull(v); assertEquals(Viz.NAMES[i], v!!.name) }
    }

    @Test fun infiniteZoomScreensZoomInAndFadeSoTheyNeverBurnToWhite() {
        val zooming = (Viz.FIRST until Viz.NAMES.size).map { Viz.make(it)!! }.filter { it.feedback }
        assertTrue("at least two infinite-zoom screens", zooming.size >= 2)
        for (v in zooming) {
            val g = Rec(1080f, 2400f); run(v, g)
            assertTrue("${v.name} zooms in", g.zoomMin > 1f)
            assertTrue("${v.name} zoom stays gentle (${g.zoomMax})", g.zoomMax < 1.15f)
            assertTrue("${v.name} old frames fade (${g.keepMax})", g.keepMax < 0.97f)
        }
    }

    @Test fun hueHelpersStayInRange() {
        for (k in 0..100) {
            val c = me.khanamir.lifeos.standby.Hue.hsv(k / 7f - 3f, 0.8f, 1f, 0.5f)
            assertTrue(abs((c ushr 24) - 127) <= 1)
        }
    }
}
