package me.khanamir.lifeos

import me.khanamir.lifeos.phone.CallHistory
import me.khanamir.lifeos.phone.CallHistory.Call
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class CallHistoryTest {
    // Tue 29 Dec 2026, 2 pm local
    private val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 29, 14, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, mi: Int = 0) = Calendar.getInstance().apply { set(y, m, d, h, mi, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    @Test fun words() {
        assertEquals(at(2026, 11, 23), CallHistory.parseDate("23 dec", now)!!.from)
        assertEquals(at(2026, 11, 23), CallHistory.parseDate("Dec 23", now)!!.from)
        assertEquals(at(2026, 11, 24), CallHistory.parseDate("23 December", now)!!.to)
        assertEquals(at(2025, 11, 23), CallHistory.parseDate("23 dec 2025", now)!!.from)
        assertEquals(at(2026, 0, 5), CallHistory.parseDate("5th jan", now)!!.from)
        // Future date with no year: last year's
        assertEquals(at(2025, 11, 31), CallHistory.parseDate("31 dec", now)!!.from)
        assertEquals(at(2026, 8, 3), CallHistory.parseDate("3 sept", now)!!.from)
    }

    @Test fun numeric() {
        assertEquals(at(2026, 11, 23), CallHistory.parseDate("23/12", now)!!.from)
        assertEquals(at(2025, 11, 23), CallHistory.parseDate("23-12-2025", now)!!.from)
        assertEquals(at(2025, 11, 23), CallHistory.parseDate("23.12.25", now)!!.from)
        assertNull(CallHistory.parseDate("31/02", now))
        assertNull(CallHistory.parseDate("13/13", now))
    }

    @Test fun relative() {
        assertEquals(at(2026, 11, 29), CallHistory.parseDate("today", now)!!.from)
        assertEquals(at(2026, 11, 28), CallHistory.parseDate("Yesterday", now)!!.from)
        assertEquals(at(2026, 11, 29), CallHistory.parseDate("tuesday", now)!!.from)
        assertEquals(at(2026, 11, 23), CallHistory.parseDate("wed", now)!!.from)
        val m = CallHistory.parseDate("december", now)!!
        assertEquals(at(2026, 11, 1), m.from); assertEquals(at(2027, 0, 1), m.to)
        assertEquals(at(2026, 0, 1), CallHistory.parseDate("jan", now)!!.from)
        assertEquals(at(2026, 11, 1), CallHistory.parseDate("this month", now)!!.from)
    }

    @Test fun notDates() {
        for (s in listOf("rajesh", "mar", "may", "amir", "9876543210", "12345", "2 3", "sun pharma", "mon 5 dec")) {
            if (s == "mar" || s == "may") continue   // month names are dates
            assertNull(s, CallHistory.parseDate(s, now))
        }
        assertNull(CallHistory.parseDate("", now))
        assertNull(CallHistory.parseDate("marketing", now))
    }

    @Test fun gaps() {
        assertEquals("45 sec", CallHistory.gap(45_000))
        assertEquals("12 min", CallHistory.gap(12 * 60_000L))
        assertEquals("2 h 14 min", CallHistory.gap((2 * 60 + 14) * 60_000L))
        assertEquals("3 h", CallHistory.gap(3 * 3_600_000L))
        assertEquals("1 day 2 h", CallHistory.gap(26 * 3_600_000L))
        assertEquals("9 days", CallHistory.gap(9 * 86_400_000L))
    }

    @Test fun callbacksAndSummary() {
        val h = 3_600_000L
        // newest first
        val calls = listOf(
            Call(CallHistory.MISSED, now, 0),
            Call(CallHistory.OUTGOING, now - 2 * h, 120),
            Call(CallHistory.MISSED, now - 2 * h - 12 * 60_000L, 0),
            Call(CallHistory.INCOMING, now - 26 * h, 600),
        )
        assertNull(CallHistory.returnedAfter(calls, 0))
        assertEquals(12 * 60_000L, CallHistory.returnedAfter(calls, 2))
        val s = CallHistory.summary(calls)!!
        assertEquals(4, s.total); assertEquals(1, s.incoming); assertEquals(1, s.outgoing); assertEquals(2, s.missed)
        assertEquals(720, s.talk); assertEquals(600, s.longest); assertEquals(360, s.average)
        assertEquals(1, s.unreturned)
        assertEquals(now - 26 * h, s.first)
    }
}
