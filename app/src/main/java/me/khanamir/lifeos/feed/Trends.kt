package me.khanamir.lifeos.feed

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * What's trending: tech first (hashtags, people, rising repos), then a short look at the wider world
 * (Google's trending searches for your country and Wikipedia's "In the news" and most-read pages).
 * All public, no account. Cached on the phone for two hours.
 */
object Trends {
    val HOSTS = setOf("dev.to", "api.github.com", "hn.algolia.com", "lobste.rs", "trends.google.com", "en.wikipedia.org")
    class Tag(val name: String, val count: Int)
    class Person(val name: String, val handle: String, val url: String, val avatar: String?, val why: String)
    class Repo(val name: String, val desc: String, val stars: Int, val url: String, val lang: String)
    class Topic(val title: String, val traffic: String, val news: String, val url: String)
    class Wiki(val title: String, val extract: String, val views: Int, val url: String, val thumb: String?)
    class Snap(val tags: List<Tag>, val people: List<Person>, val repos: List<Repo>, val topics: List<Topic>, val inNews: List<Pair<String, String>>, val mostRead: List<Wiki>, val at: Long)

    @Volatile var snap: Snap? = null; private set
    @Volatile var loading = false; private set
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private fun cache(ctx: Context) = File(ctx.filesDir, "trends.json")
    private fun get(url: String): String { require(java.net.URL(url).host in HOSTS); return String(Net.get(url, accept = "*/*", maxBytes = 6_000_000)) }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun refresh(ctx: Context, force: Boolean, done: () -> Unit) {
        if (snap == null) load(ctx)
        if (loading || !News.available(ctx)) return
        if (!force && snap?.let { System.currentTimeMillis() - it.at < 2 * 3600_000L } == true) return
        loading = true
        val geo = Prefs.get(ctx).trendsGeo
        exec.execute {
            val tags = try { tags() } catch (e: Exception) { snap?.tags ?: emptyList() }
            val repos = try { repos() } catch (e: Exception) { snap?.repos ?: emptyList() }
            val people = try { people(repos) } catch (e: Exception) { snap?.people ?: emptyList() }
            val topics = try { google(geo) } catch (e: Exception) { snap?.topics ?: emptyList() }
            val wiki = try { wiki() } catch (e: Exception) { (snap?.inNews ?: emptyList()) to (snap?.mostRead ?: emptyList()) }
            val s = Snap(tags, people, repos, topics, wiki.first, wiki.second, System.currentTimeMillis())
            main.post { loading = false; snap = s; save(ctx, s); done() }
        }
    }

    /** Hashtags from this week's top dev.to posts, plus Lobsters' hottest topics. */
    private fun tags(): List<Tag> {
        val count = HashMap<String, Int>()
        val a = JSONArray(get("https://dev.to/api/articles?top=7&per_page=100"))
        for (i in 0 until a.length()) { val tl = a.getJSONObject(i).opt("tag_list"); val l = when (tl) { is JSONArray -> List(tl.length()) { tl.getString(it) }; is String -> tl.split(","); else -> emptyList() }
            l.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.forEach { count[it] = (count[it] ?: 0) + 1 } }
        try { val b = JSONArray(get("https://lobste.rs/hottest.json")); for (i in 0 until b.length()) { val tg = b.getJSONObject(i).optJSONArray("tags") ?: continue; for (k in 0 until tg.length()) { val n = tg.getString(k).lowercase(); count[n] = (count[n] ?: 0) + 1 } } } catch (_: Exception) {}
        return count.entries.sortedByDescending { it.value }.take(24).map { Tag(it.key, it.value) }
    }

    private fun repos(): List<Repo> {
        val since = LocalDate.now().minusDays(7).toString()
        val a = JSONObject(get("https://api.github.com/search/repositories?q=created:%3E$since&sort=stars&order=desc&per_page=10")).getJSONArray("items")
        return List(a.length()) { val o = a.getJSONObject(it); Repo(o.optString("full_name"), o.optString("description").takeIf { d -> d != "null" } ?: "", o.optInt("stargazers_count"), o.optString("html_url"), o.optString("language").takeIf { l -> l != "null" } ?: "") }
    }

    /** People: this week's most-loved dev.to authors and the developers behind the fastest-rising repos. */
    private fun people(repos: List<Repo>): List<Person> {
        val out = ArrayList<Person>()
        val a = JSONArray(get("https://dev.to/api/articles?top=7&per_page=60"))
        val by = HashMap<String, Pair<JSONObject, Int>>()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); val u = o.optJSONObject("user") ?: continue; val h = u.optString("username"); by[h] = u to ((by[h]?.second ?: 0) + o.optInt("positive_reactions_count")) }
        by.values.sortedByDescending { it.second }.take(8).forEach { (u, r) -> out.add(Person(u.optString("name"), "@" + u.optString("username"), "https://dev.to/" + u.optString("username"), u.optString("profile_image_90").takeIf { it.startsWith("https") }, "$r reactions this week on dev.to")) }
        repos.take(6).forEach { r -> val owner = r.name.substringBefore('/'); if (out.none { it.handle.equals("@$owner", true) }) out.add(Person(owner, "@$owner", "https://github.com/$owner", "https://github.com/$owner.png?size=96", "${r.name.substringAfter('/')} · ${r.stars} stars this week")) }
        return out
    }

    /** Google's trending searches (RSS) for a country, e.g. IN. */
    private fun google(geo: String): List<Topic> {
        val x = get("https://trends.google.com/trending/rss?geo=$geo")
        return Regex("(?s)<item>(.*?)</item>").findAll(x).map { it.groupValues[1] }.map { item ->
            fun tag(n: String) = Regex("(?s)<$n>(.*?)</$n>").find(item)?.groupValues?.get(1)?.replace("<![CDATA[", "")?.replace("]]>", "")?.trim() ?: ""
            val t = android.text.Html.fromHtml(tag("title"), 0).toString()
            Topic(t, tag("ht:approx_traffic"), android.text.Html.fromHtml(tag("ht:news_item_title"), 0).toString(), tag("ht:news_item_url").ifBlank { "https://www.google.com/search?q=" + enc(t) })
        }.take(12).toList()
    }

    /** Wikipedia's "In the news" and today's most-read pages (often the people everyone is looking up). */
    private fun wiki(): Pair<List<Pair<String, String>>, List<Wiki>> {
        var d = LocalDate.now(); var o: JSONObject? = null
        repeat(2) { if (o == null || !(o!!.has("mostread"))) { o = try { JSONObject(get("https://en.wikipedia.org/api/rest_v1/feed/featured/" + d.format(DateTimeFormatter.ofPattern("yyyy/MM/dd")))) } catch (e: Exception) { null }; d = d.minusDays(1) } }
        val j = o ?: return emptyList<Pair<String, String>>() to emptyList()
        val news = (j.optJSONArray("news") ?: JSONArray()).let { a -> List(a.length()) { val n = a.getJSONObject(it); val link = n.optJSONArray("links")?.optJSONObject(0)?.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page") ?: "https://en.m.wikipedia.org/wiki/Portal:Current_events"
            android.text.Html.fromHtml(n.optString("story"), 0).toString().trim() to link } }
        val skip = Regex("^(Main_Page|Special:|Wikipedia:|Portal:|File:|.*\\(disambiguation\\))")
        val mr = (j.optJSONObject("mostread")?.optJSONArray("articles") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { !skip.containsMatchIn(it.optString("title")) }.take(10).map { m ->
                Wiki(m.optJSONObject("titles")?.optString("normalized") ?: m.optString("title"), m.optString("description").ifBlank { m.optString("extract").take(80) }, m.optInt("views"),
                    m.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page") ?: "", m.optJSONObject("thumbnail")?.optString("source")) }
        return news.take(6) to mr
    }

    // ---- cache --------------------------------------------------------------------------
    private fun save(ctx: Context, s: Snap) = try {
        cache(ctx).writeText(JSONObject().put("at", s.at)
            .put("tags", JSONArray(s.tags.map { JSONObject().put("n", it.name).put("c", it.count) }))
            .put("people", JSONArray(s.people.map { JSONObject().put("n", it.name).put("h", it.handle).put("u", it.url).put("a", it.avatar ?: "").put("w", it.why) }))
            .put("repos", JSONArray(s.repos.map { JSONObject().put("n", it.name).put("d", it.desc).put("s", it.stars).put("u", it.url).put("l", it.lang) }))
            .put("topics", JSONArray(s.topics.map { JSONObject().put("t", it.title).put("tr", it.traffic).put("n", it.news).put("u", it.url) }))
            .put("news", JSONArray(s.inNews.map { JSONObject().put("t", it.first).put("u", it.second) }))
            .put("mr", JSONArray(s.mostRead.map { JSONObject().put("t", it.title).put("e", it.extract).put("v", it.views).put("u", it.url).put("th", it.thumb ?: "") })).toString())
    } catch (_: Exception) {}
    private fun load(ctx: Context) = try {
        val o = JSONObject(cache(ctx).readText())
        fun arr(k: String) = o.optJSONArray(k) ?: JSONArray()
        fun <T> map(k: String, f: (JSONObject) -> T) = arr(k).let { a -> List(a.length()) { f(a.getJSONObject(it)) } }
        snap = Snap(map("tags") { Tag(it.getString("n"), it.optInt("c")) }, map("people") { Person(it.getString("n"), it.optString("h"), it.optString("u"), it.optString("a").ifBlank { null }, it.optString("w")) },
            map("repos") { Repo(it.getString("n"), it.optString("d"), it.optInt("s"), it.optString("u"), it.optString("l")) }, map("topics") { Topic(it.getString("t"), it.optString("tr"), it.optString("n"), it.optString("u")) },
            map("news") { it.getString("t") to it.optString("u") }, map("mr") { Wiki(it.getString("t"), it.optString("e"), it.optInt("v"), it.optString("u"), it.optString("th").ifBlank { null }) }, o.optLong("at"))
    } catch (_: Exception) {}

    // ---- UI -----------------------------------------------------------------------------
    /** Builds the Trending tab. onTag filters Discover by a tag; read opens a page in the in-app reader. */
    fun render(ctx: Context, into: LinearLayout, onTag: (String) -> Unit, read: (String, String) -> Unit, open: (String) -> Unit) {
        val p = Theme.p
        val s = snap
        fun title(t: String, sub: String? = null) = into.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(22), Theme.dpi(4), Theme.dpi(10))
            addView(TextView(ctx).apply { Theme.style(this, p.text1, 20f, Type.semibold); text = t })
            sub?.let { addView(TextView(ctx).apply { Theme.style(this, p.text3, 13f); text = it }) } })
        fun note(t: String) = into.addView(TextView(ctx).apply { Theme.style(this, p.text3, 14f); text = t; setPadding(Theme.dpi(4), Theme.dpi(16), Theme.dpi(4), 0) })
        if (s == null) { note(if (loading) "Finding what's trending…" else "Pull to refresh with the ↻ button"); return }

        // Tech hashtags
        title("Tech hashtags this week", "From the week's top posts on dev.to and Lobsters")
        val tagRows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        s.tags.chunked(8).forEach { ch -> val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            ch.forEach { t -> row.addView(TextView(ctx).apply {
                Theme.style(this, p.text1, 14f, Type.medium); text = "#${t.name}  ${t.count}"; gravity = Gravity.CENTER
                setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(p.surface, 18f); setOnClickListener { onTag(t.name) }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(38)).apply { rightMargin = Theme.dpi(8); bottomMargin = Theme.dpi(8) }) }
            tagRows.addView(row) }
        into.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(tagRows) })

        // People
        if (s.people.isNotEmpty()) {
            title("People to follow in tech", "Top dev.to authors and developers behind rising repos")
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            s.people.forEach { pp -> row.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = roundBg(p.surface, 22f); setPadding(Theme.dpi(12), Theme.dpi(14), Theme.dpi(12), Theme.dpi(12)); isClickable = true
                val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = roundBg(p.surface2, 28f) }
                addView(img, LinearLayout.LayoutParams(Theme.dpi(56), Theme.dpi(56))); pp.avatar?.let { u -> Net.image(ctx, u, Theme.dpi(56)) { img.setImageBitmap(it) } }
                addView(TextView(ctx).apply { Theme.style(this, p.text1, 14f, Type.medium); text = pp.name; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(8), 0, 0) })
                addView(TextView(ctx).apply { Theme.style(this, p.text3, 12f); text = pp.handle; maxLines = 1; gravity = Gravity.CENTER })
                addView(TextView(ctx).apply { Theme.style(this, p.text2, 11f); text = pp.why; maxLines = 2; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(4), 0, 0) })
                setOnClickListener { open(pp.url) }
            }, LinearLayout.LayoutParams(Theme.dpi(140), -2).apply { rightMargin = Theme.dpi(10) }) }
            into.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        }

        // Rising repos
        if (s.repos.isNotEmpty()) {
            title("Rising on GitHub", "Most-starred new repos this week")
            s.repos.take(5).forEachIndexed { i, r -> into.addView(row(ctx, "${i + 1}", r.name, listOf(r.lang, "★ ${r.stars}").filter { it.isNotBlank() }.joinToString(" · ") + if (r.desc.isNotBlank()) "\n${r.desc}" else "") { read(r.url, r.name) }) }
        }

        if (!Prefs.get(ctx).trendsWorld) return
        // Wider world, kept short.
        if (s.topics.isNotEmpty()) {
            title("Trending searches", "Google, ${Prefs.get(ctx).trendsGeo}")
            s.topics.take(8).forEachIndexed { i, t -> into.addView(row(ctx, "${i + 1}", t.title, listOf(t.traffic.takeIf { it.isNotBlank() }?.let { "$it searches" }, t.news.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ")) { read(t.url, t.title) }) }
        }
        if (s.inNews.isNotEmpty()) {
            title("In the news", "Wikipedia")
            s.inNews.forEach { (t, u) -> into.addView(row(ctx, "•", t, "") { read(u, "In the news") }) }
        }
        if (s.mostRead.isNotEmpty()) {
            title("Most read today", "Wikipedia: the people and topics everyone is looking up")
            s.mostRead.forEachIndexed { i, wi -> into.addView(row(ctx, "${i + 1}", wi.title, listOf(wi.extract, "${"%,d".format(wi.views)} views").filter { it.isNotBlank() }.joinToString(" · "), wi.thumb) { read(wi.url, wi.title) }) }
        }
    }

    private fun row(ctx: Context, rank: String, title: String, sub: String, thumb: String? = null, act: () -> Unit) = LinearLayout(ctx).apply {
        val p = Theme.p
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(p.surface, 20f); setPadding(Theme.dpi(14), Theme.dpi(12), Theme.dpi(14), Theme.dpi(12)); isClickable = true
        addView(TextView(ctx).apply { Theme.style(this, p.text3, 15f, Type.semibold); text = rank; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(Theme.dpi(26), -2))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(8), 0, Theme.dpi(8), 0) }
        col.addView(TextView(ctx).apply { Theme.style(this, p.text1, 15f, Type.medium); text = title; maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (sub.isNotBlank()) col.addView(TextView(ctx).apply { Theme.style(this, p.text3, 12f); text = sub; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Theme.dpi(3), 0, 0) })
        addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        thumb?.takeIf { it.startsWith("https") }?.let { u -> val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = roundBg(p.surface2, 12f) }
            addView(img, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48))); Net.image(ctx, u, Theme.dpi(48)) { img.setImageBitmap(it) } }
        setOnClickListener { act() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(8) }
        @Suppress("UNUSED_VARIABLE") val u = FrameLayout::class
        @Suppress("UNUSED_VARIABLE") val v = Intent::class; @Suppress("UNUSED_VARIABLE") val x = Uri::class
    }
}
