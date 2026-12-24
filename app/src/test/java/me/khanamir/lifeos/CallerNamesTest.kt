package me.khanamir.lifeos

import me.khanamir.lifeos.phone.CallerNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerNamesTest {
    @Test fun missedCallTitle() { val r = CallerNames.parse("Missed call from Spam Stock Market", "38 spam reports"); assertEquals("Spam Stock Market", r!!.first); assertTrue(r.second) }
    @Test fun plainName() { val r = CallerNames.parse("Hdfc Bank Dedicated Rm", "Incoming call"); assertEquals("Hdfc Bank Dedicated Rm", r!!.first); assertEquals(false, r.second) }
    @Test fun numberInText() { val r = CallerNames.parse("Eclerx", "+91 79719 72431"); assertEquals("Eclerx", r!!.first); assertEquals("+917971972431", r.third) }
    @Test fun summariesAreNotNames() { assertNull(CallerNames.parse("3 missed calls", "Truecaller")); assertNull(CallerNames.parse("+917971972431", "")); assertNull(CallerNames.parse("Truecaller", "Identifying")) }
}
