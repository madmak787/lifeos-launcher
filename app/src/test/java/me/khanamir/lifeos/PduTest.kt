package me.khanamir.lifeos

import me.khanamir.lifeos.sms.Pdu
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

/** MMS decoding against hand-built network messages (notice and downloaded group picture message). */
class PduTest {
    private class B { val o = ByteArrayOutputStream()
        fun b(vararg x: Int) = apply { x.forEach { o.write(it) } }
        fun s(t: String) = apply { o.write(t.toByteArray()); o.write(0) }
        fun bytes(x: ByteArray) = apply { o.write(x) }
        fun get(): ByteArray = o.toByteArray() }
    private fun cstr(t: String) = t.toByteArray() + byteArrayOf(0)

    @Test fun notice() {
        val from = cstr("+919876543210/TYPE=PLMN")
        val pdu = B().b(0x8C, 0x82).b(0x98).s("T123").b(0x8D, 0x92)
            .b(0x89, 1 + from.size, 0x80).bytes(from)
            .b(0x8A, 0x80).b(0x8E, 0x02, 0x10, 0x00)
            .b(0x88, 0x05, 0x81, 0x03, 0x01, 0x51, 0x80)
            .b(0x83).s("http://mmsc.example/abc").get()
        val n = Pdu.notice(pdu)
        assertNotNull(n); n!!
        assertEquals(Pdu.TYPE_NOTIFICATION, n.type); assertEquals("T123", n.transactionId)
        assertEquals("http://mmsc.example/abc", n.location); assertEquals("+919876543210", n.from); assertEquals(0x1000L, n.size)
    }

    @Test fun groupPictureMessage() {
        val from = cstr("+919876543210/TYPE=PLMN")
        val subj = cstr("Hi")
        val ctParams = B().b(0xB3).b(0x89).s("application/smil").get()     // multipart/related; type=application/smil
        // Part 1: text/plain; charset=utf-8, Content-Location text_0.txt
        val p1ct = B().b(0x03, 0x83, 0x81, 0xEA).get()   // general form: length 3, text/plain, charset 106
        val p1h = p1ct + B().b(0x8E).s("text_0.txt").get()
        val p1d = "Hello group".toByteArray()
        // Part 2: image/jpeg (short form), Content-Location img.jpg
        val p2h = B().b(0x9E).b(0x8E).s("img.jpg").get()
        val p2d = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01)
        val pdu = B().b(0x8C, 0x84).b(0x98).s("T1").b(0x8D, 0x92)
            .b(0x85, 0x04, 0x67, 0x60, 0x00, 0x00)
            .b(0x89, 1 + from.size, 0x80).bytes(from)
            .b(0x97).s("+911111111111/TYPE=PLMN").b(0x97).s("+912222222222/TYPE=PLMN")
            .b(0x96, 1 + subj.size, 0xEA).bytes(subj)
            .b(0x84, ctParams.size).bytes(ctParams)
            .b(0x02)
            .b(p1h.size, p1d.size).bytes(p1h).bytes(p1d)
            .b(p2h.size, p2d.size).bytes(p2h).bytes(p2d)
            .get()
        val m = Pdu.message(pdu)
        assertNotNull(m); m!!
        assertEquals(Pdu.TYPE_RETRIEVE, m.type)
        assertEquals("+919876543210", m.from)
        assertEquals(listOf("+911111111111", "+912222222222"), m.to)
        assertEquals("Hi", m.subject)
        assertEquals(0x67600000L, m.date)
        assertEquals("application/vnd.wap.multipart.related", m.contentType)
        assertEquals(2, m.parts.size)
        assertEquals("text/plain", m.parts[0].contentType); assertEquals("text_0.txt", m.parts[0].name); assertEquals("Hello group", m.text)
        assertEquals("image/jpeg", m.parts[1].contentType); assertEquals("img.jpg", m.parts[1].name); assertArrayEquals(p2d, m.parts[1].data)
    }

    @Test fun garbageIsRejectedQuietly() {
        assertNull(Pdu.message(byteArrayOf(0x8C.toByte(), 0x84.toByte(), 0x89.toByte(), 0x1F)))
    }
}
