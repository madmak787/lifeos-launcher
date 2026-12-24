package me.khanamir.lifeos

import me.khanamir.lifeos.sms.Cat
import me.khanamir.lifeos.sms.Classify
import me.khanamir.lifeos.sms.Money
import me.khanamir.lifeos.sms.Otp
import me.khanamir.lifeos.sms.Sender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** LIFE.OS Messages: on-phone sorting, OTPs, bank messages, sender headers. */
class SmsTest {
    @Test fun otps() {
        assertEquals("482913", Otp.find("Your OTP for login is 482913. Do not share it with anyone."))
        assertEquals("482913", Otp.find("482913 is your verification code for Amazon."))
        assertEquals("7731", Otp.find("Use 7731 as one time password for txn of Rs 2,500.00 on your card XX1234"))
        assertNull(Otp.find("Use code SAVE20 to get 20% off"))
        assertNull(Otp.find("Rs 1,500.00 debited from A/c XX1234 on 12-Dec"))
        assertNull(Otp.find("Hi! Are you coming for dinner at 8?"))
    }

    @Test fun bankMessages() {
        val d = Money.parse("Rs 1,500.00 debited from A/c XX1234 on 12-Dec. Avl Bal Rs 23,456.78")
        assertNotNull(d); d!!
        assertEquals(1500.0, d.amount, 0.001); assertTrue(d.debit); assertEquals("1234", d.account); assertEquals(23456.78, d.balance!!, 0.001)
        val c = Money.parse("Dear Customer, Rs.500 credited to your A/c xx9876 by UPI ref 1234. Bal: INR 10,000")
        assertNotNull(c); assertFalse(c!!.debit); assertEquals("9876", c.account)
        val upi = Money.parse("Sent Rs.250.00 from HDFC Bank A/C *5678 to merchant@ybl on 14-12-26")
        assertTrue(upi!!.debit); assertEquals("5678", upi.account)
        assertNull(Money.parse("Get a pre-approved loan of Rs 5,00,000 today!"))
        assertNull(Money.parse("Your order of Rs 499 is confirmed"))
        assertEquals("₹12,34,567.50", Money.format(1234567.5))
        assertEquals("₹999", Money.format(999.0))
    }

    @Test fun categories() {
        assertEquals(setOf(Cat.PERSONAL), Classify.of("Hi, are you coming?", false, null))
        assertEquals(setOf(Cat.OFFERS), Classify.of("Flat 50% off on shoes! Shop now", true, 'P'))
        assertTrue(Classify.of("Your OTP for login is 482913", true, 'T').contains(Cat.OTP))
        assertTrue(Classify.of("Your order #1234 has been shipped and will be delivered today", true, 'S').contains(Cat.ORDERS))
        assertTrue(Classify.of("PNR 4512345678 Train 12004 Coach B2 Berth 33", true, 'S').contains(Cat.TRAVEL))
        val both = Classify.of("Rs 2,340 debited from A/c XX1234 towards electricity bill payment", true, 'T')
        assertTrue(both.contains(Cat.BANK)); assertTrue(both.contains(Cat.BILLS))     // one message, two categories
        assertFalse(Classify.of("Rs 500 credited to your A/c xx12. T&C apply", true, 'T').contains(Cat.OFFERS))
        assertEquals(setOf(Cat.UPDATES), Classify.of("Your Aadhaar was updated successfully", true, 'G'))
    }

    @Test fun senders() {
        val i = Sender.info("VM-HDFCBK-S")
        assertTrue(i.business); assertEquals("HDFCBK", i.root); assertEquals('S', i.suffix)
        val key = { s: String? -> s.orEmpty().filter { it.isDigit() }.takeLast(10) }
        assertEquals(Sender.groupKey("VM-HDFCBK-S", key), Sender.groupKey("AD-HDFCBK-S", key))     // same bank, different operator codes
        assertTrue(Sender.groupKey("VM-HDFCBK-S", key) != Sender.groupKey("VM-HDFCBK-P", key))    // offers kept apart
        assertEquals(Sender.groupKey("VM-HDFCBK-S", key), Sender.groupKey("JD-HDFCBK-T", key))     // service and transactional together
        assertEquals(Sender.groupKey("VM-HDFCBK-S", key), Sender.groupKey("AX-HDFCBK", key))       // and headers without a suffix
        assertFalse(Sender.info("+91 98765 43210").business)
        assertEquals(Sender.groupKey("+919876543210", key), Sender.groupKey("09876543210", key))
        assertEquals("HDFC Bank", Sender.display("JD-HDFCBK-T"))
    }
}
