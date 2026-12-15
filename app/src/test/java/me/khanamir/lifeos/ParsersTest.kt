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

    @Test fun weatherParses() {
        val now = java.time.LocalDateTime.now(java.time.ZoneOffset.ofTotalSeconds(19800)).withMinute(0).withSecond(0).withNano(0)
        val times = org.json.JSONArray((0 until 6).map { now.plusHours(it.toLong() - 1).toString() })
        val f = org.json.JSONObject().put("utc_offset_seconds", 19800)
            .put("current", org.json.JSONObject().put("temperature_2m", 18.4).put("apparent_temperature", 17.0).put("relative_humidity_2m", 70)
                .put("weather_code", 2).put("is_day", 1).put("wind_speed_10m", 6.5).put("precipitation", 0.0))
            .put("hourly", org.json.JSONObject().put("time", times).put("temperature_2m", org.json.JSONArray(listOf(15, 16, 17, 18, 19, 20)))
                .put("precipitation_probability", org.json.JSONArray(listOf(0, 0, 10, 40, 0, 0))).put("weather_code", org.json.JSONArray(listOf(0, 1, 2, 61, 3, 0))))
            .put("daily", org.json.JSONObject().put("time", org.json.JSONArray(listOf("2026-12-15", "2026-12-16")))
                .put("temperature_2m_max", org.json.JSONArray(listOf(24.1, 23.0))).put("temperature_2m_min", org.json.JSONArray(listOf(9.8, 10.2)))
                .put("sunrise", org.json.JSONArray(listOf("2026-12-15T06:43", "2026-12-16T06:44"))).put("sunset", org.json.JSONArray(listOf("2026-12-15T17:21", "2026-12-16T17:21")))
                .put("uv_index_max", org.json.JSONArray(listOf(4.2, 4.0))).put("daylight_duration", org.json.JSONArray(listOf(38280.0, 38220.0)))
                .put("precipitation_probability_max", org.json.JSONArray(listOf(40, 5))))
        val aq = org.json.JSONObject().put("current", org.json.JSONObject().put("us_aqi", 168).put("pm2_5", 88.3).put("pm10", 140.0))
        val w = me.khanamir.lifeos.widgets.Utility.parseWeather(f, aq, 0L)
        org.junit.Assert.assertEquals(18.4, w.temp, 0.001)
        org.junit.Assert.assertEquals(24.1, w.hi, 0.001)
        org.junit.Assert.assertEquals(40, w.rainMax)
        org.junit.Assert.assertEquals(5, w.hours.size)          // the hour before now is dropped
        org.junit.Assert.assertEquals(java.time.LocalDateTime.parse("2026-12-15T06:43"), w.sunrise)
        org.junit.Assert.assertEquals(168, w.aqi)
        org.junit.Assert.assertEquals("Unhealthy", me.khanamir.lifeos.widgets.Utility.aqiBand(w.aqi!!).first)
        org.junit.Assert.assertEquals("Partly cloudy", me.khanamir.lifeos.widgets.Utility.describe(w.code))
    }

    @Test fun aqiBands() {
        val u = me.khanamir.lifeos.widgets.Utility
        org.junit.Assert.assertEquals("Good", u.aqiBand(50).first)
        org.junit.Assert.assertEquals("Moderate", u.aqiBand(51).first)
        org.junit.Assert.assertEquals("Very unhealthy", u.aqiBand(300).first)
        org.junit.Assert.assertEquals("Hazardous", u.aqiBand(301).first)
    }

    @Test fun suggestionsFollowHabits() {
        val S = me.khanamir.lifeos.data.SuggestRank
        val zone = java.time.ZoneId.of("Asia/Kolkata")
        val day0 = java.time.LocalDate.of(2026, 12, 1)   // a Tuesday
        val ev = ArrayList<me.khanamir.lifeos.data.SuggestEv>()
        for (d in 0 until 14) {
            val date = day0.plusDays(d.toLong())
            fun at(h: Int, m: Int) = date.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
            ev.add(me.khanamir.lifeos.data.SuggestEv("news", at(8, 55), null, 0))          // every morning
            ev.add(me.khanamir.lifeos.data.SuggestEv("music", at(21, 10), null, 1))        // every night, with headphones
            ev.add(me.khanamir.lifeos.data.SuggestEv("chat", at(13, 0), null, 0))
            ev.add(me.khanamir.lifeos.data.SuggestEv("camera", at(13, 2), "chat", 0))      // camera right after chat
        }
        fun now(h: Int, m: Int) = day0.plusDays(14).atTime(h, m).atZone(zone).toInstant().toEpochMilli()   // a Tuesday again
        org.junit.Assert.assertEquals("news", S.rank(ev, now(9, 5), zone, null, false).first().pkg)
        org.junit.Assert.assertEquals("music", S.rank(ev, now(21, 0), zone, null, true).first().pkg)
        val afterChat = S.rank(ev, now(17, 0), zone, "chat", false)
        org.junit.Assert.assertEquals("camera", afterChat.first().pkg)
        org.junit.Assert.assertEquals("after", afterChat.first().why)
        org.junit.Assert.assertTrue(afterChat.none { it.pkg == "chat" })   // never suggests the app you just left
    }

    @Test fun puzzlesAreAlwaysSolvable() {
        val L = me.khanamir.lifeos.games.Logic
        for (level in 1..30) {
            val r = java.util.Random(level * 7L); val n = (4 + level / 3).coerceAtMost(9)
            org.junit.Assert.assertTrue(L.arrowsStuck(L.arrows(r, n, 0.8), n).isEmpty())
        }
        for (n in 4..7) org.junit.Assert.assertTrue(L.isHamiltonian(L.hamiltonian(java.util.Random(n.toLong()), n), n))
        for (level in listOf(1, 10, 25)) {
            val k = (3 + level / 3).coerceAtMost(9)
            val b = L.nutShuffle(java.util.Random(level.toLong()), k, 4)
            val plan = L.nutPlan(b, 4, 200_000)!!
            val cur = b.map { it.toMutableList() }.toMutableList()
            plan.forEach { (a, t) -> org.junit.Assert.assertTrue(L.nutCanMove(cur, a, t, 4)); L.nutMove(cur, a, t, 4) }
            org.junit.Assert.assertTrue(L.nutsDone(cur, 4))
        }
        val (cs, ps) = L.carLot(java.util.Random(3), 8)
        L.carSolve(cs, ps, 60_000)?.let { sol -> val s = ps.copyOf(); sol.forEach { (car, np) -> val (a, b) = L.carRange(cs, s, car); org.junit.Assert.assertTrue(np in a..b); s[car] = np }; org.junit.Assert.assertEquals(4, s[0]) }
    }

    @Test fun lyricsScripts() {
        val L = me.khanamir.lifeos.media.Lyrics
        org.junit.Assert.assertEquals(me.khanamir.lifeos.media.Lyrics.Script.DEVANAGARI, L.scriptOf("दिल में मेरे आज क्या है"))
        org.junit.Assert.assertEquals(me.khanamir.lifeos.media.Lyrics.Script.ARABIC, L.scriptOf("یعنی زندگی کو لے رہا مذاق ہی میں"))
        org.junit.Assert.assertEquals(me.khanamir.lifeos.media.Lyrics.Script.LATIN, L.scriptOf("Tu hai kahan, dil mera"))
        org.junit.Assert.assertEquals(me.khanamir.lifeos.media.Lyrics.Script.LATIN, L.scriptOf("Never gonna give you up"))
    }
}
