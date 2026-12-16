package me.khanamir.lifeos.sms

import java.nio.charset.Charset

/**
 * Reads MMS messages (picture and group messages) in the binary format phone networks send them in (WAP/MMS
 * encapsulation). Pure Kotlin, tested in CI. Only reading: the "new message" notice and the downloaded message.
 */
object Pdu {
    const val TYPE_NOTIFICATION = 0x82; const val TYPE_RETRIEVE = 0x84

    class Notice(val type: Int, val transactionId: String?, val location: String?, val from: String?, val size: Long)
    class Part(val contentType: String, val name: String?, val charset: Int, val data: ByteArray) {
        val isText get() = contentType.startsWith("text/plain")
        fun text(): String = decode(data, charset)
    }
    class Message(val type: Int, val from: String?, val to: List<String>, val cc: List<String>, val subject: String?, val date: Long,
                  val messageId: String?, val transactionId: String?, val contentType: String?, val parts: List<Part>) {
        val text get() = parts.filter { it.isText }.joinToString("\n") { it.text() }.trim()
    }

    private val WELL_KNOWN = mapOf(0x00 to "*/*", 0x01 to "text/*", 0x02 to "text/html", 0x03 to "text/plain", 0x06 to "text/x-vCalendar", 0x07 to "text/x-vCard",
        0x0C to "multipart/mixed", 0x0F to "multipart/alternative", 0x1C to "image/*", 0x1D to "image/gif", 0x1E to "image/jpeg", 0x1F to "image/tiff", 0x20 to "image/png", 0x21 to "image/vnd.wap.wbmp",
        0x23 to "application/vnd.wap.multipart.mixed", 0x26 to "application/vnd.wap.multipart.alternative", 0x27 to "application/xml", 0x28 to "text/xml", 0x33 to "application/vnd.wap.multipart.related")

    fun decode(b: ByteArray, charset: Int): String {
        val name = when (charset) { 3 -> "US-ASCII"; 4 -> "ISO-8859-1"; 1000 -> "UTF-16BE"; 1015 -> "UTF-16"; else -> "UTF-8" }
        val end = b.indexOfLast { it.toInt() != 0 } + 1
        return try { String(b, 0, end, Charset.forName(name)) } catch (e: Exception) { String(b, 0, end, Charsets.UTF_8) }
    }
    /** "+919876543210/TYPE=PLMN" → "+919876543210". */
    fun cleanAddress(a: String?) = a?.substringBefore("/TYPE=")?.trim()?.takeIf { it.isNotEmpty() }

    private class R(val b: ByteArray) {
        var i = 0
        val left get() = b.size - i
        fun peek(): Int = if (i < b.size) b[i].toInt() and 0xFF else 0
        fun u8(): Int { if (i >= b.size) throw IndexOutOfBoundsException("PDU ended early"); return b[i++].toInt() and 0xFF }
        fun uintvar(): Long { var v = 0L; var n = 0; while (true) { val x = u8(); v = (v shl 7) or (x and 0x7F).toLong(); if (x and 0x80 == 0 || ++n > 5) return v } }
        fun text(): String {
            if (peek() == 0x7F || peek() == 0x22) i++   // quote characters
            val s = i; while (i < b.size && b[i].toInt() != 0) i++
            val r = String(b, s, i - s, Charsets.UTF_8); if (i < b.size) i++; return r
        }
        /** Value-length, or null when the next value is not length-prefixed. */
        fun valueLength(): Int? { val x = peek(); return when { x <= 30 -> { i++; x }; x == 31 -> { i++; uintvar().toInt() }; else -> null } }
        fun longInt(): Long { val n = u8(); var v = 0L; repeat(n.coerceAtMost(8)) { v = (v shl 8) or u8().toLong() }; return v }
        fun integer(): Long { val x = peek(); return if (x >= 0x80) { i++; (x and 0x7F).toLong() } else longInt() }
        fun encodedString(): String {
            val len = valueLength() ?: return text()
            val end = (i + len).coerceAtMost(b.size)
            val cs = integer().toInt()
            if (peek() == 0x7F) i++
            val r = decode(b.copyOfRange(i, end), cs); i = end; return r
        }
        fun skipValue() { val x = peek(); when { x <= 30 -> i += 1 + x; x == 31 -> { i++; val l = uintvar(); i += l.toInt() }; x >= 0x80 -> i++; else -> text() } }
        /** Content-type with its name and charset parameters. */
        fun contentType(): Triple<String, String?, Int> {
            val x = peek()
            if (x >= 0x80) { i++; return Triple(WELL_KNOWN[x and 0x7F] ?: "application/octet-stream", null, 0) }
            if (x > 31) return Triple(text(), null, 0)
            val len = valueLength()!!; val end = (i + len).coerceAtMost(b.size)
            val media = if (peek() >= 0x80 || peek() <= 30) WELL_KNOWN[integer().toInt()] ?: "application/octet-stream" else text()
            var name: String? = null; var charset = 0
            while (i < end) {
                val p = peek()
                if (p >= 0x80) {
                    i++
                    when (p and 0x7F) {
                        0x01 -> charset = integer().toInt()
                        0x05, 0x06, 0x17, 0x18 -> name = text()
                        else -> skipValue()
                    }
                } else { text(); skipValue() }   // a parameter by name: skip it and its value
            }
            i = end
            return Triple(media, name, charset)
        }
    }

    /** The short notice a network sends first; the message itself is downloaded from [Notice.location]. */
    fun notice(b: ByteArray): Notice? = try {
        val r = R(b); var type = 0; var tr: String? = null; var loc: String? = null; var from: String? = null; var size = 0L
        while (r.left > 0) {
            val code = r.u8()
            if (code < 0x80) { r.i--; r.text(); r.text(); continue }
            when (code and 0x7F) {
                0x0C -> type = r.u8()
                0x18 -> tr = r.text()
                0x03 -> loc = r.text()
                0x09 -> from = readFrom(r)
                0x0E -> size = r.longInt()
                else -> r.skipValue()
            }
        }
        Notice(type, tr, loc, cleanAddress(from), size)
    } catch (e: Exception) { null }

    private fun readFrom(r: R): String? {
        val len = r.valueLength() ?: return r.text()
        val end = r.i + len
        val tok = r.u8()
        val s = if (tok == 0x80) r.encodedString() else null
        r.i = end; return s
    }

    /** A downloaded message: headers, then its parts (text, pictures, audio, contact cards…). */
    fun message(b: ByteArray): Message? = try {
        val r = R(b)
        var type = 0; var from: String? = null; val to = ArrayList<String>(); val cc = ArrayList<String>()
        var subject: String? = null; var date = 0L; var mid: String? = null; var tr: String? = null; var ct: String? = null
        loop@ while (r.left > 0) {
            val code = r.u8()
            if (code < 0x80) { r.i--; r.text(); r.text(); continue }
            when (code and 0x7F) {
                0x0C -> type = r.u8()
                0x09 -> from = readFrom(r)
                0x17 -> cleanAddress(r.encodedString())?.let { to.add(it) }
                0x02 -> cleanAddress(r.encodedString())?.let { cc.add(it) }
                0x16 -> subject = r.encodedString()
                0x05 -> date = r.longInt()
                0x0B -> mid = r.text()
                0x18 -> tr = r.text()
                0x04 -> { ct = r.contentType().first; break@loop }   // the last header; the body follows
                else -> r.skipValue()
            }
        }
        val parts = ArrayList<Part>()
        if (ct != null && r.left > 0) {
            if (ct!!.contains("multipart")) {
                val n = r.uintvar().toInt()
                repeat(n.coerceAtMost(64)) {
                    val hl = r.uintvar().toInt(); val dl = r.uintvar().toInt()
                    val hend = r.i + hl
                    val (pct, pname, cs) = r.contentType()
                    var name = pname
                    while (r.i < hend) {
                        val h = r.u8()
                        if (h == 0x8E) { val v = r.text(); if (name == null) name = v }   // Content-Location
                        else if (h >= 0x80) r.skipValue() else { r.i--; r.text(); r.text() }
                    }
                    r.i = hend
                    val end = (r.i + dl).coerceAtMost(b.size)
                    parts.add(Part(pct, name, cs, b.copyOfRange(r.i, end))); r.i = end
                }
            } else parts.add(Part(ct!!, null, 0, b.copyOfRange(r.i, b.size)))
        }
        Message(type, cleanAddress(from), to, cc, subject?.takeIf { it.isNotBlank() }, date, mid, tr, ct, parts)
    } catch (e: Exception) { null }
}
