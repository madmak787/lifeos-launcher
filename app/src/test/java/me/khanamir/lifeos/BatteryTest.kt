package me.khanamir.lifeos

import me.khanamir.lifeos.data.BatteryMath
import me.khanamir.lifeos.data.BatterySample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryTest {
    private val H = 3_600_000L; private val M = 60_000L
    private val now = 100 * H
    private fun hours(ms: Long?) = ms!! / H.toDouble()

    @Test fun steadyUseOffTheCharger() {
        // Unplugged at 100% six hours ago, down 5% an hour, now 70%: about 14 hours left.
        val s = listOf(BatterySample(now - 6 * H - M, 100, true), BatterySample(now - 6 * H, 100, false)) +
            (1..6).map { BatterySample(now - (6 - it) * H, 100 - it * 5, false) }
        val h = hours(BatteryMath.untilEmpty(s, now, 70))
        assertEquals(14.0, h, 0.6)
    }

    @Test fun heavyRecentUseCountsMoreButNotAll() {
        // Usual day: 4%/h for 10 h. Last hour gaming: 15%/h. The estimate sits between, closer to the recent rate.
        val start = now - 11 * H
        val s = mutableListOf(BatterySample(start - M, 100, true), BatterySample(start, 100, false))
        for (i in 1..10) s.add(BatterySample(start + i * H, 100 - i * 4, false))   // 60% at now-1h
        s.add(BatterySample(now - 30 * M, 53, false))
        val level = 45
        val h = hours(BatteryMath.untilEmpty(s, now, level))
        val atRecent = level / 15.0; val atUsual = level / 4.0
        assertTrue("$h", h > atRecent && h < atUsual)
    }

    @Test fun quietNightGivesALongEstimate() {
        // Two hours with only 1% gone: still an estimate, and a long one.
        val s = listOf(BatterySample(now - 2 * H - M, 80, true), BatterySample(now - 2 * H, 80, false))
        val ms = BatteryMath.untilEmpty(s, now, 79)
        assertNotNull(ms); assertTrue(hours(ms) > 48)
    }

    @Test fun tooLittleToGoOn() {
        assertNull(BatteryMath.untilEmpty(emptyList(), now, 50))
        val s = listOf(BatterySample(now - 5 * M, 51, false))   // five minutes, 1%
        assertNull(BatteryMath.untilEmpty(s, now, 50))
    }

    @Test fun earlierDaysFillInRightAfterUnplugging() {
        // Yesterday: 10 h from 100 to 50. Unplugged again 2 minutes ago at 90%: yesterday's rate (5%/h) → ~18 h.
        val y = now - 30 * H
        val s = listOf(BatterySample(y, 100, false), BatterySample(y + 10 * H, 50, false), BatterySample(y + 10 * H + M, 50, true),
            BatterySample(now - 2 * M - M, 90, true), BatterySample(now - 2 * M, 90, false))
        assertEquals(18.0, hours(BatteryMath.untilEmpty(s, now, 90)), 0.5)
    }

    @Test fun charging() {
        // Plugged in at 40% 30 minutes ago, now 60%: 40% more at that pace is an hour.
        val s = listOf(BatterySample(now - 40 * M, 41, false), BatterySample(now - 30 * M, 40, true), BatterySample(now - 10 * M, 53, true))
        assertEquals(60.0, BatteryMath.untilFull(s, now, 60)!! / M.toDouble(), 1.0)
        assertNull(BatteryMath.untilFull(listOf(BatterySample(now - 2 * M, 40, true)), now, 41))
        assertEquals(0L, BatteryMath.untilFull(s, now, 100))
    }

    @Test fun currentDrawAndStorage() {
        assertEquals(10.0, hours(BatteryMath.atCurrentDraw(3_000_000, -300_000)), 0.01)   // 3000 mAh at 300 mA
        assertNull(BatteryMath.atCurrentDraw(3_000_000, 300))       // not in µA: ignored
        assertNull(BatteryMath.atCurrentDraw(0, -300_000))
        val s = listOf(BatterySample(1, 50, true), BatterySample(2, 49, false))
        assertEquals(s, BatteryMath.decode(BatteryMath.encode(s)))
        assertEquals(emptyList<BatterySample>(), BatteryMath.decode("junk;;1,2"))
    }
}
