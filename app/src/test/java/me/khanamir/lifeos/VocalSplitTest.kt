package me.khanamir.lifeos

import me.khanamir.lifeos.media.VocalSplit
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class VocalSplitTest {
    private val rate = 44100
    private val n = rate * 2

    /** Centre "voice" at 1 kHz in both channels, a guitar at 3 kHz only on the left, a violin at 2 kHz only on the right. */
    private fun mix(): FloatArray = FloatArray(n * 2).also { b ->
        for (i in 0 until n) {
            val v = 0.3f * sin(2 * PI * 1000 * i / rate).toFloat()
            b[i * 2] = v + 0.3f * sin(2 * PI * 3000 * i / rate).toFloat()
            b[i * 2 + 1] = v + 0.3f * sin(2 * PI * 2000 * i / rate).toFloat()
        }
    }

    /** Level of a frequency in one channel (Goertzel-style projection), after the start-up delay. */
    private fun level(b: FloatArray, ch: Int, hz: Int): Double {
        var c = 0.0; var s = 0.0; val from = 8192
        for (i in from until n) { val x = b[i * 2 + ch].toDouble(); c += x * kotlin.math.cos(2 * PI * hz * i / rate); s += x * sin(2 * PI * hz * i / rate) }
        return 2 * sqrt(c * c + s * s) / (n - from)
    }

    private fun run(mode: Int): FloatArray { val v = VocalSplit(rate); v.mode = mode; val b = mix(); v.process(b, n); return b }

    @Test fun offIsTransparent() {
        val b = run(VocalSplit.OFF)
        assertEquals(0.3, level(b, 0, 1000), 0.01); assertEquals(0.3, level(b, 0, 3000), 0.01); assertEquals(0.3, level(b, 1, 2000), 0.01)
    }

    @Test fun vocalsKeepsCentreDropsSides() {
        val b = run(VocalSplit.VOCALS)
        assertTrue("voice kept", level(b, 0, 1000) > 0.2 && level(b, 1, 1000) > 0.2)
        assertTrue("left guitar gone", level(b, 0, 3000) < 0.05)
        assertTrue("right violin gone", level(b, 1, 2000) < 0.05)
    }

    @Test fun musicRemovesCentreKeepsSides() {
        val b = run(VocalSplit.MUSIC)
        assertTrue("voice removed", level(b, 0, 1000) < 0.05 && level(b, 1, 1000) < 0.05)
        assertTrue("guitar kept", level(b, 0, 3000) > 0.2)
        assertTrue("violin kept", level(b, 1, 2000) > 0.2)
    }

    @Test fun chunkedEqualsWhole() {
        val a = run(VocalSplit.MUSIC)
        val v = VocalSplit(rate); v.mode = VocalSplit.MUSIC; val b = mix()
        var i = 0; val sizes = intArrayOf(100, 513, 4096, 7)
        var k = 0
        while (i < n) { val f = minOf(sizes[k++ % 4], n - i); val chunk = b.copyOfRange(i * 2, (i + f) * 2); v.process(chunk, f); System.arraycopy(chunk, 0, b, i * 2, f * 2); i += f }
        for (j in 0 until n * 2) assertEquals(a[j], b[j], 1e-4f)
    }
}
