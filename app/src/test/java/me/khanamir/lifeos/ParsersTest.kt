package me.khanamir.lifeos

import me.khanamir.lifeos.feed.Salary
import me.khanamir.lifeos.search.Calc
import me.khanamir.lifeos.search.Commands
import me.khanamir.lifeos.search.Search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure parsing logic that LIFE.OS relies on. Runs in CI before every release build. */
class ParsersTest {
    @Test fun timerDurations() {
        assertEquals(25 * 60, Commands.duration("25"))
        assertEquals(25 * 60, Commands.duration("25m"))
        assertEquals(150, Commands.duration("2m30s"))
        assertEquals(90, Commands.duration("90s"))
        assertEquals(3600 + 30 * 60, Commands.duration("1h30"))
        assertEquals(3600 + 30 * 60, Commands.duration("1:30"))
        assertEquals(2 * 3600, Commands.duration("2h"))
        assertNull(Commands.duration("soon"))
        assertNull(Commands.duration("0"))
    }

    @Test fun alarmTimes() {
        assertEquals(6 to 30, Commands.clock("6:30"))
        assertEquals(18 to 0, Commands.clock("6pm"))
        assertEquals(18 to 45, Commands.clock("6:45 pm"))
        assertEquals(0 to 15, Commands.clock("12:15am"))
        assertEquals(7 to 5, Commands.clock("705"))
        assertEquals(23 to 59, Commands.clock("23:59"))
        assertNull(Commands.clock("25:00"))
        assertNull(Commands.clock("tomorrow"))
    }

    @Test fun calculator() {
        assertEquals("4", Calc.eval("2+2"))
        assertEquals("14", Calc.eval("2+3*4"))
        assertEquals("1,024", Calc.eval("2^10"))
        assertNull(Calc.eval("42"))
        assertNull(Calc.eval("hello"))
    }

    @Test fun fuzzyAppSearch() {
        assertEquals(1, Search.score("WhatsApp", "wha"))
        assertEquals(2, Search.score("Google Pay", "gp"))
        assertNull(Search.score("Chrome", "zz"))
    }

    @Test fun salaries() {
        val a = Salary.parse("\$120k - \$150k")!!
        assertEquals(120_000, a.first); assertEquals(150_000, a.second)
        val b = Salary.parse("40-60K EUR")!!
        assertTrue(b.first in 42_000..44_000 && b.second in 64_000..66_000)
        val c = Salary.parse("AED 25,000 per month")!!
        assertTrue(c.first in 80_000..83_000)
        assertNull(Salary.parse("Competitive"))
    }

    @Test fun fftFindsTheTone() {
        val n = 1024; val re = FloatArray(n) { kotlin.math.sin(2 * Math.PI * 64 * it / n).toFloat() }; val im = FloatArray(n)
        me.khanamir.lifeos.standby.Mic.fft(re, im)
        val peak = (1 until n / 2).maxByOrNull { kotlin.math.hypot(re[it], im[it]) }
        org.junit.Assert.assertEquals(64, peak)
    }
}
