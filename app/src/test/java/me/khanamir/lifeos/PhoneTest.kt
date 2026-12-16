package me.khanamir.lifeos

import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.phone.Rules
import me.khanamir.lifeos.phone.Spam
import me.khanamir.lifeos.phone.T9
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LIFE.OS Phone's pure rules: keypad letters, number matching, India's 140 / 1600 series. */
class PhoneTest {
    @Test fun keypadLetters() {
        assertEquals("625", T9.of("MAK"))
        assertEquals("9277", T9.of("wasp"))
        assertEquals("1", T9.of("."))
        assertEquals("98", T9.of("98"))
    }

    @Test fun numbersMatchOnLastTenDigits() {
        assertEquals("9876543210", CallLooks.key("+91 98765 43210"))
        assertEquals("9876543210", CallLooks.key("098765-43210"))
        assertEquals(CallLooks.key("9876543210"), CallLooks.key("+919876543210"))
    }

    @Test fun promotionalSeries() {
        assertTrue(Rules.isPromo("1401234567"))
        assertTrue(Rules.isPromo("+91 140 123 4567"))
        assertTrue(Rules.isPromo("01401234567"))
        assertTrue(Rules.isPromo("911401234567"))
        assertFalse(Rules.isPromo("9140123456"))     // an ordinary mobile number that happens to contain 140
        assertFalse(Rules.isPromo("140"))
        assertFalse(Rules.isPromo(null))
    }

    @Test fun serviceSeriesIsNeverPromotional() {
        assertTrue(Rules.isService("1600123456"))
        assertTrue(Rules.isService("+91 1601 234 567"))
        assertFalse(Rules.isPromo("1600123456"))
        assertFalse(Rules.isService("9876543210"))
    }

    @Test fun numberPatterns() {
        val p = listOf("+92", "1409")
        assertTrue(Spam.matchesPattern("+92 300 1234567", p))
        assertTrue(Spam.matchesPattern("0092 300 1234567", p))
        assertFalse(Spam.matchesPattern("9234567890", p))           // a local number starting 92 isn't Pakistan
        assertTrue(Spam.matchesPattern("1409123456", p))
        assertTrue(Spam.matchesPattern("+91 1409 123 456", p))
        assertTrue(Spam.matchesPattern("01409123456", p))
        assertFalse(Spam.matchesPattern("9876543210", p))
        assertFalse(Spam.matchesPattern(null, p))
    }

    @Test fun internationalCalls() {
        assertTrue(Spam.isIntl("+44 20 7946 0000", "91"))
        assertTrue(Spam.isIntl("00971 50 123 4567", "91"))
        assertFalse(Spam.isIntl("+91 98765 43210", "91"))
        assertFalse(Spam.isIntl("98765 43210", "91"))                // no country code: local
        assertFalse(Spam.isIntl("+44 20 7946 0000", null))           // home country unknown: never guess
    }
}
