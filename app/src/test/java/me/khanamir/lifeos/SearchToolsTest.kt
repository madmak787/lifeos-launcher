package me.khanamir.lifeos

import me.khanamir.lifeos.search.Calc
import me.khanamir.lifeos.search.Commands
import me.khanamir.lifeos.search.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the search box promises ("calculate, convert", timer, alarm) for everyday ways of typing it. */
class SearchToolsTest {
    private fun conv(q: String) = Units.convert(q)?.second
    @Test fun calc() {
        assertEquals("4", Calc.eval("2+2")); assertEquals("12", Calc.eval("3x4")); assertEquals("30", Calc.eval("15% of 200"))
        assertEquals("82", Calc.eval("100-18%")); assertEquals("118", Calc.eval("100+18%")); assertEquals("10", Calc.eval("50*20%"))
        assertEquals("120", Calc.eval("5!")); assertEquals("14", Calc.eval("(3+4)*2")); assertEquals("4", Calc.eval("sqrt 16"))
        assertNull(Calc.eval("42")); assertNull(Calc.eval("hello"))
    }
    @Test fun units() {
        assertEquals("3.1069 mi", conv("5 km to mi")); assertEquals("3.1069 miles", conv("5 kilometers to miles"))
        assertEquals("6.2137 mph", conv("10 kmph to mph")); assertEquals("1,000 ml", conv("1 litre to ml"))
        assertEquals("86 f", conv("30 c to f")); assertEquals("177.8 cm", conv("5'10 to cm")); assertEquals("182.88 cm", conv("6 feet to cm"))
        assertEquals("9.2903 sqm", conv("100 sq ft to sq m")); assertEquals("87,120 sqft", conv("2 acres to sq ft"))
        assertEquals("60 min", conv("1 hour to min")); assertEquals("110.23 lbs", conv("50 kg in lbs"))
        assertNull(conv("100 usd to inr")); assertNull(conv("5 km to kg"))
    }
    @Test fun timers() {
        assertEquals(1500, Commands.duration("25")); assertEquals(7200, Commands.duration("2 hours")); assertEquals(5400, Commands.duration("1.5h"))
        assertEquals(5400, Commands.duration("1 hour 30 min")); assertEquals(4800, Commands.duration("1 hour and 20 minutes")); assertEquals(45, Commands.duration("45 seconds"))
    }
    @Test fun clocks() {
        assertEquals(18 to 30, Commands.clock("6:30 pm")); assertEquals(12 to 0, Commands.clock("noon")); assertEquals(0 to 0, Commands.clock("midnight")); assertEquals(6 to 30, Commands.clock("630"))
    }
}
