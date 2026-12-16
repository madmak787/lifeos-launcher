package me.khanamir.lifeos

import me.khanamir.lifeos.feed.Rank
import me.khanamir.lifeos.feed.Rss
import me.khanamir.lifeos.feed.Story
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshTest {
    // Shaped like TechCrunch: RSS 2.0, CDATA creator (sometimes two), CDATA description, no image.
    private val techcrunch = """<?xml version="1.0"?><rss version="2.0" xmlns:dc="http://purl.org/dc/elements/1.1/"><channel>
        <title>TechCrunch</title><image><url>https://techcrunch.com/logo.png</url></image>
        <item><title>Startup raises &#8216;big&#8217; round &amp; more</title><link>https://techcrunch.com/2026/12/16/a/</link>
        <dc:creator><![CDATA[Jane Doe]]></dc:creator><dc:creator><![CDATA[John Roe]]></dc:creator>
        <pubDate>Wed, 16 Dec 2026 00:30:00 +0000</pubDate><category><![CDATA[AI]]></category>
        <guid isPermaLink="false">https://techcrunch.com/?p=1</guid><description><![CDATA[<p>The company said it will <b>hire</b>.</p>]]></description></item>
        </channel></rss>"""

    // Shaped like Gadgets 360: CDATA link and date with +0530, media:content image with type image/jpg.
    private val gadgets = """<rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel>
        <item><title><![CDATA[Vivo phone launched in India]]></title><link><![CDATA[https://www.gadgets360.com/mobiles/news/x-1]]></link>
        <pubDate><![CDATA[Wed, 16 Dec 2026 14:07:44 +0530]]></pubDate><description><![CDATA[Price starts at Rs. 29,999.]]></description>
        <media:content url="https://i.gadgets360cdn.com/large/x.jpg" type="image/jpg" expression="full" width="1200" height="675"><media:credit role="author">Vivo</media:credit></media:content>
        </item></channel></rss>"""

    // Shaped like an Atom feed (The Verge): rel=alternate link, ISO dates, author/name, escaped HTML content with an image.
    private val atom = """<feed xmlns="http://www.w3.org/2005/Atom"><title>The Verge</title><link href="https://www.theverge.com/" rel="self"/>
        <entry><title type="html">Android 17 beta is here</title><link rel="alternate" type="text/html" href="https://www.theverge.com/news/1/android-17"/>
        <published>2026-12-16T09:15:00-05:00</published><updated>2026-12-16T10:00:00-05:00</updated><author><name>Alex Writer</name></author>
        <summary type="html">Google’s next release.</summary>
        <content type="html">&lt;figure&gt;&lt;img alt="" src="https://platform.theverge.com/wp-content/a.jpg?quality=90&amp;amp;w=1200" /&gt;&lt;/figure&gt;&lt;p&gt;Body&lt;/p&gt;</content></entry></feed>"""

    @Test fun rssWithoutImage() {
        val i = Rss.parse(techcrunch).single()
        assertEquals("Startup raises ‘big’ round & more", i.title)
        assertEquals("https://techcrunch.com/2026/12/16/a/", i.link)
        assertEquals("Jane Doe", i.author)
        assertEquals("The company said it will hire.", i.desc)
        assertNull(i.image)                                         // channel logo must not become the story image
        assertEquals(java.time.Instant.parse("2026-12-16T00:30:00Z").toEpochMilli(), i.time)
        assertEquals(listOf("AI"), i.tags)
    }

    @Test fun rssCdataAndMediaContent() {
        val i = Rss.parse(gadgets).single()
        assertEquals("https://www.gadgets360.com/mobiles/news/x-1", i.link)
        assertEquals("https://i.gadgets360cdn.com/large/x.jpg", i.image)
        assertEquals(java.time.Instant.parse("2026-12-16T08:37:44Z").toEpochMilli(), i.time)
        assertEquals("Price starts at Rs. 29,999.", i.desc)
    }

    @Test fun atomEntry() {
        val i = Rss.parse(atom).single()
        assertEquals("Android 17 beta is here", i.title)
        assertEquals("https://www.theverge.com/news/1/android-17", i.link)
        assertEquals("Alex Writer", i.author)
        assertEquals("https://platform.theverge.com/wp-content/a.jpg?quality=90&w=1200", i.image)
        assertEquals("Google’s next release.", i.desc)
        assertEquals(java.time.Instant.parse("2026-12-16T14:15:00Z").toEpochMilli(), i.time)
    }

    @Test fun badDatesAreZero() { assertEquals(0L, Rss.date("")); assertEquals(0L, Rss.date("yesterday")) }

    private fun st(src: String, url: String, pts: Int, hoursAgo: Double, now: Long, img: String? = "https://x/i.jpg") =
        Story(src, url, url, url, "", img, "", emptyList(), now - (hoursAgo * 3_600_000).toLong(), pts, 0, 0)

    @Test fun pointsCompareWithinSource() {
        val now = 1_800_000_000_000L
        val l = listOf(st("GitHub", "g1", 900, 1.0, now), st("GitHub", "g2", 100, 1.0, now), st("dev.to", "d1", 40, 1.0, now), st("dev.to", "d2", 5, 1.0, now))
        val p = Rank.percentiles(l)
        assertEquals(1.0, p["g1"]!!, 1e-9); assertEquals(1.0, p["d1"]!!, 1e-9)   // the best dev.to post counts as much as the best repo
        assertEquals(0.0, p["g2"]!!, 1e-9)
        assertEquals(0.5, Rank.percentiles(listOf(st("Tech news", "t", 0, 1.0, now)))["t"]!!, 1e-9)
    }

    @Test fun freshBeatsOldAndSeenSinks() {
        val now = 1_800_000_000_000L
        val old = Rank.score(1.0, now - 120 * 3_600_000L, now, false, false)     // best story, 5 days old
        val fresh = Rank.score(0.3, now - 2 * 3_600_000L, now, false, false)     // modest story, 2 hours old
        assertTrue(fresh > old)
        val unseen = Rank.score(0.5, now - 3 * 3_600_000L, now, false, false)
        val seen = Rank.score(0.5, now - 3 * 3_600_000L, now, true, false)
        val read = Rank.score(0.5, now - 3 * 3_600_000L, now, true, true)
        assertTrue(unseen > seen && seen > read)
    }

    @Test fun heroRules() {
        val now = 1_800_000_000_000L
        val ranked = listOf(st("GitHub", "g", 1, 1.0, now), st("dev.to", "d1", 1, 1.0, now), st("dev.to", "d2", 1, 1.0, now), st("dev.to", "d3", 1, 1.0, now),
            st("Hacker News", "h", 1, 1.0, now, img = null), st("Reddit", "r", 1, 1.0, now), st("Tech news", "t", 1, 1.0, now))
        val h = Rank.hero(ranked, { it.url == "r" }).map { it.url }
        assertEquals(listOf("d1", "d2", "t"), h)               // no GitHub text cards, no image-less, max two per source, no read ones
        assertFalse("g" in h)
    }
}
