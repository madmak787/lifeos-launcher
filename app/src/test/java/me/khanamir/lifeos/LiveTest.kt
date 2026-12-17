package me.khanamir.lifeos

import me.khanamir.lifeos.feed.Live
import me.khanamir.lifeos.feed.LiveRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which notifications become live cards with big buttons. ("call", "alarm" are Android's category names.) */
class LiveTest {
    private fun k(callType: Int = 0, cat: String? = null, ongoing: Boolean = false, ringing: Boolean = false, chrono: Boolean = false, answer: Boolean = false, hang: Boolean = false) =
        LiveRules.kind(callType, cat, ongoing, ringing, chrono, answer, hang)

    @Test fun callStyle() {
        assertEquals(Live.CALL_IN, k(callType = 1, cat = "call", ringing = true))   // phone app / WhatsApp incoming
        assertEquals(Live.CALL_ON, k(callType = 2, cat = "call", ongoing = true, chrono = true))
        assertEquals(Live.CALL_IN, k(callType = 3))                                 // call screening
    }

    @Test fun olderCallNotifications() {
        assertEquals(Live.CALL_IN, k(cat = "call", ringing = true, answer = true))
        assertEquals(Live.CALL_IN, k(cat = "call", ongoing = true, answer = true, hang = false))
        assertEquals(Live.CALL_ON, k(cat = "call", ongoing = true, chrono = true, hang = true))
        assertEquals(Live.CALL_ON, k(cat = "call", ongoing = true, hang = true))
        assertEquals(Live.NONE, k(cat = "call"))   // e.g. a missed-call note filed as a call
    }

    @Test fun alarmsAndTimers() {
        assertEquals(Live.ALARM, k(cat = "alarm", ringing = true, ongoing = true))           // alarm ringing
        assertEquals(Live.ALARM, k(cat = "alarm", ringing = true, chrono = true))            // timer's up (counts since)
        assertEquals(Live.NONE, k(cat = "alarm"))                                           // "Upcoming alarm 7:00 · Dismiss"
        assertEquals(Live.TIMER, k(cat = "alarm", ongoing = true, chrono = true))            // timer running
        assertEquals(Live.TIMER, k(cat = "stopwatch", ongoing = true, chrono = true))
        assertEquals(Live.TIMER, k(cat = "stopwatch", ongoing = true))
        assertEquals(Live.ALARM, k(cat = "alarm", ongoing = true))
    }

    @Test fun everythingElseStaysOrdinary() {
        assertEquals(Live.NONE, k(cat = "msg"))
        assertEquals(Live.NONE, k(cat = "progress", ongoing = true))   // downloads: progress bar on the normal card
        assertEquals(Live.NONE, k(cat = "transport", ongoing = true))  // media has its own card
        assertEquals(Live.NONE, k(chrono = true))                      // a clock on a dismissible note isn't live
    }

    @Test fun buttonNames() {
        listOf("Answer", "ANSWER", "Accept", "Pick up", "Join").forEach { assertTrue(it, LiveRules.isAnswer(it)) }
        listOf("Decline", "Reject", "Dismiss", "Ignore").forEach { assertTrue(it, LiveRules.isDecline(it)) }
        listOf("Hang up", "Hangup", "End call", "End", "Leave").forEach { assertTrue(it, LiveRules.isHangUp(it)) }
        listOf("Mute", "Speaker", "Reply", "Mark as read").forEach { assertFalse(it, LiveRules.isAnswer(it) || LiveRules.isHangUp(it)) }
        assertFalse(LiveRules.isHangUp("Weekend plans"))   // "end" only as the whole button name
    }
}
