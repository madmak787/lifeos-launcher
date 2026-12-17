package me.khanamir.lifeos

import me.khanamir.lifeos.wallpaper.VoiceDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VoiceTest {
    private val rate = 16_000
    private var phase = 0.0
    private val rnd = java.util.Random(4)
    /** 512-sample blocks: a tone at [hz] with amplitude [amp] (0..1) plus a little room noise. */
    private fun feed(d: VoiceDetector, seconds: Double, hz: Double, amp: Double, noise: Double = 0.002) {
        val buf = ShortArray(512); var left = (seconds * rate).toInt()
        while (left > 0) {
            for (i in buf.indices) { phase += 2 * PI * hz / rate; buf[i] = ((amp * sin(phase) + noise * rnd.nextGaussian()) * 32767).toInt().coerceIn(-32768, 32767).toShort() }
            d.feed(buf, buf.size); left -= buf.size
        }
    }

    @Test fun silenceIsQuietAndMarkedHeard() {
        val d = VoiceDetector(); feed(d, 2.0, 1000.0, 0.0)
        assertTrue(d.level < 0.05f); assertFalse(d.speaking); assertTrue(d.heard)
        val z = VoiceDetector(); z.feed(ShortArray(512), 512); assertFalse("all zeros = microphone silenced", z.heard)
    }

    @Test fun aQuietVoiceAfterAQuietRoomRegisters() {
        val d = VoiceDetector(); feed(d, 3.0, 1000.0, 0.0)
        feed(d, 0.5, 700.0, 0.02)   // a soft voice, far from the phone
        assertTrue("level ${d.level}", d.speaking && d.level > 0.2f)
        feed(d, 1.5, 1000.0, 0.0)   // stops: speaking ends after a short hold
        assertFalse(d.speaking)
    }

    @Test fun steadyHumBecomesBackground() {
        val d = VoiceDetector(); feed(d, 1.0, 1000.0, 0.0)
        feed(d, 40.0, 500.0, 0.02)  // a fan or hum in the voice band, on and on
        assertTrue("level ${d.level}", d.level < 0.2f)
    }

    @Test fun deepRumbleIsIgnored() {
        val d = VoiceDetector(); feed(d, 3.0, 1000.0, 0.0)
        feed(d, 0.5, 60.0, 0.05)    // traffic rumble below the voice band
        assertFalse("level ${d.level}", d.speaking)
    }
}
