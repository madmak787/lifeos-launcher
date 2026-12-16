package me.khanamir.lifeos.feed

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.pow

/** One RSS 2.0 or Atom entry, before it becomes a Story. */
class RssItem(val title: String, val link: String, val time: Long, val author: String, val desc: String, val image: String?, val tags: List<String>)

/** Small RSS 2.0 / Atom reader (regex based, same approach as the trends feed): no XML library, tolerant of odd feeds. */
object Rss {
    fun parse(xml: String, max: Int = 20): List<RssItem> {
        val blocks = Regex("(?s)<item\\b[^>]*>(.*?)</item>").findAll(xml).map { it.groupValues[1] }.toList()
            .ifEmpty { Regex("(?s)<entry\\b[^>]*>(.*?)</entry>").findAll(xml).map { it.groupValues[1] }.toList() }
        return blocks.mapNotNull { item(it) }.take(max)
    }

    private fun item(b: String): RssItem? {
        val title = text(tag(b, "title")).ifBlank { return null }
        val link = tag(b, "link").let { cdata(it).trim() }.takeIf { it.startsWith("http") }
            ?: Regex("(?s)<link\\b[^>]*rel=[\"']alternate[\"'][^>]*>").find(b)?.let { attr(it.value, "href") }
            ?: Regex("(?s)<link\\b[^>]*>").findAll(b).mapNotNull { attr(it.value, "href") }.firstOrNull()
            ?: tag(b, "guid").let { cdata(it).trim() }.takeIf { it.startsWith("http") }
            ?: return null
        val time = date(cdata(tag(b, "pubDate")).ifBlank { cdata(tag(b, "published")) }.ifBlank { cdata(tag(b, "updated")) }.ifBlank { cdata(tag(b, "dc:date")) })
        val author = text(tag(b, "dc:creator")).ifBlank { text(tag(tag(b, "author"), "name")) }.ifBlank { text(tag(b, "author")).takeIf { !it.contains("@") } ?: "" }
        val bodies = listOf(tag(b, "content:encoded"), tag(b, "content"), tag(b, "description"), tag(b, "summary")).map { unescape(cdata(it)) }
        val desc = bodies.drop(2).firstOrNull { strip(it).isNotBlank() }?.let { strip(it) } ?: bodies.map { strip(it) }.firstOrNull { it.isNotBlank() } ?: ""
        val image = image(b, bodies)
        val tags = Regex("(?s)<category\\b[^>]*>(.*?)</category>").findAll(b).map { text(it.groupValues[1]) }.filter { it.isNotBlank() && it.length < 30 }.take(3).toList()
        return RssItem(title, link.trim(), time, author.take(60), desc.take(240), image, tags)
    }

    private fun image(b: String, bodies: List<String>): String? {
        val cands = ArrayList<String>()
        Regex("<media:content\\b[^>]*>").findAll(b).forEach { m -> val t = attr(m.value, "type") ?: ""; val med = attr(m.value, "medium") ?: ""
            if (t.isEmpty() || t.startsWith("image") || med == "image") attr(m.value, "url")?.let { cands.add(it) } }
        Regex("<media:thumbnail\\b[^>]*>").findAll(b).forEach { m -> attr(m.value, "url")?.let { cands.add(it) } }
        Regex("<enclosure\\b[^>]*>").findAll(b).forEach { m -> if ((attr(m.value, "type") ?: "").startsWith("image")) attr(m.value, "url")?.let { cands.add(it) } }
        bodies.forEach { h -> Regex("(?i)<img\\b[^>]*>").find(h)?.let { m -> attr(m.value, "src")?.let { cands.add(it) } } }
        return cands.map { unescape(it).trim() }.firstOrNull { it.startsWith("https://") && !it.endsWith(".svg") && !it.contains("feedburner") && !it.contains("pixel") }
    }

    fun date(s: String): Long {
        val t = s.trim(); if (t.isEmpty()) return 0
        return try { ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() } catch (_: Exception) {
            try { OffsetDateTime.parse(t).toInstant().toEpochMilli() } catch (_: Exception) {
                try { Instant.parse(t).toEpochMilli() } catch (_: Exception) {
                    // "Wed, 16 Dec 2026 14:07:44 GMT"-like strings with a named zone RFC_1123 does not accept, e.g. "IST"
                    try { ZonedDateTime.parse(t.replace(Regex("\\s+[A-Z]{3,4}$"), " +0000"), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() } catch (_: Exception) { 0 }
                }
            }
        }
    }

    private fun tag(b: String, n: String): String = Regex("(?s)<$n(?:\\s[^>]*)?>(.*?)</$n>").find(b)?.groupValues?.get(1) ?: ""
    private fun cdata(s: String) = s.replace("<![CDATA[", "").replace("]]>", "")
    fun attr(tag: String, name: String) = Regex("""(?i)\b$name\s*=\s*["']([^"']*)["']""").find(tag)?.groupValues?.get(1)
    private fun text(s: String) = strip(unescape(cdata(s)))
    fun strip(h: String) = unescape(h.replace(Regex("(?s)<[^>]+>"), " ")).replace(Regex("\\s+"), " ").replace(Regex(" ([.,;:!?])"), "$1").trim()
    fun unescape(s: String): String {
        var o = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ")
            .replace("&#8217;", "’").replace("&#8216;", "‘").replace("&#8220;", "“").replace("&#8221;", "”").replace("&#8211;", "–").replace("&#8212;", "—")
        o = Regex("&#(\\d{2,6});").replace(o) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
        o = Regex("&#x([0-9a-fA-F]{2,6});").replace(o) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
        return o.replace("&amp;", "&")
    }
}

/**
 * Freshness ranking, after Hacker News: score = interest / (age + 2)^gravity.
 * Interest is a story's points ranked within its own source (0..1), so 800 GitHub stars and 40 dev.to
 * reactions compare fairly. Stories shown on an earlier visit sink; read ones sink further.
 */
object Rank {
    const val GRAVITY = 1.2
    const val SEEN = 0.55
    const val READ = 0.15

    fun percentiles(list: List<Story>): Map<String, Double> {
        val out = HashMap<String, Double>()
        list.groupBy { it.source }.values.forEach { l ->
            val flat = l.all { it.points == l[0].points }
            val sorted = l.sortedBy { it.points }
            sorted.forEachIndexed { i, s -> out[s.url] = if (flat || sorted.size < 2) 0.5 else i.toDouble() / (sorted.size - 1) }
        }
        return out
    }

    fun score(pct: Double, time: Long, now: Long, seenBefore: Boolean, read: Boolean): Double {
        val ageH = if (time > 0) ((now - time) / 3_600_000.0).coerceAtLeast(0.0) else 24.0
        var s = (0.35 + pct) / (ageH + 2).pow(GRAVITY)
        if (read) s *= READ else if (seenBefore) s *= SEEN
        return s
    }

    /** Hero cards: real pictures only (GitHub's preview is a text card), no read stories, at most two per source. */
    fun hero(ranked: List<Story>, read: (Story) -> Boolean, n: Int = 6): List<Story> {
        val per = HashMap<String, Int>(); val out = ArrayList<Story>()
        for (s in ranked) {
            if (s.image == null || s.source == "GitHub" || read(s)) continue
            val c = per[s.source] ?: 0; if (c >= 2) continue
            per[s.source] = c + 1; out.add(s); if (out.size == n) break
        }
        return out
    }
}

/** Which stories this phone has already shown and opened. Stored only on the phone; pruned after 21 days. */
object Seen {
    private val first = HashMap<String, Long>()
    private val read = HashMap<String, Long>()
    private var loaded = false
    private const val KEEP = 21L * 86_400_000L

    private fun file(ctx: Context) = File(ctx.filesDir, "feed_seen.json")

    fun load(ctx: Context) {
        if (loaded) return; loaded = true
        try {
            val o = JSONObject(file(ctx).readText())
            o.optJSONObject("f")?.let { f -> f.keys().forEach { first[it] = f.optLong(it) } }
            o.optJSONObject("r")?.let { r -> r.keys().forEach { read[it] = r.optLong(it) } }
        } catch (_: Exception) {}
    }

    private fun save(ctx: Context) {
        val now = System.currentTimeMillis()
        first.entries.removeAll { now - it.value > KEEP }; read.entries.removeAll { now - it.value > KEEP }
        if (first.size > 4000) first.entries.sortedBy { it.value }.take(first.size - 4000).forEach { first.remove(it.key) }
        try { file(ctx).writeText(JSONObject().put("f", JSONObject(first as Map<*, *>)).put("r", JSONObject(read as Map<*, *>)).toString()) } catch (_: Exception) {}
    }

    /** Records stories that arrived in a fetch; returns how many were not seen before. */
    fun note(ctx: Context, list: List<Story>, now: Long): Int {
        load(ctx); var added = 0
        list.forEach { if (it.url !in first) { first[it.url] = now; added++ } }
        save(ctx); return added
    }

    fun firstSeen(url: String): Long = first[url] ?: 0L
    fun isRead(url: String) = url in read
    fun markRead(ctx: Context, url: String) { load(ctx); read[url] = System.currentTimeMillis(); save(ctx) }
}
