package me.khanamir.lifeos.feed

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlin.math.abs

class Story(val source: String, val title: String, val url: String, val meta: String, val desc: String, val tags: List<String>, val time: Long) {
    fun json(): JSONObject = JSONObject().put("s", source).put("t", title).put("u", url).put("m", meta).put("d", desc).put("g", JSONArray(tags)).put("ts", time)
    companion object {
        fun from(o: JSONObject): Story { val g = o.optJSONArray("g") ?: JSONArray(); return Story(o.getString("s"), o.getString("t"), o.getString("u"), o.optString("m"), o.optString("d"), List(g.length()) { g.getString(it) }, o.optLong("ts")) }
    }
}

/**
 * News for the user's fields. Only these hosts can ever be contacted, and only when the feed is opened.
 * No account, no identifiers, no analytics: plain GET requests for public lists.
 */
object News {
    val HOSTS = setOf("dev.to", "hn.algolia.com", "api.github.com", "lobste.rs")
    val SOURCES = linkedMapOf("devto" to "dev.to", "hn" to "Hacker News", "github" to "GitHub trending", "lobsters" to "Lobsters")
    const val DEFAULT_TAGS = "nextjs, react, typescript, javascript, laravel, php, wordpress, ai, webdev"

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile var stories: List<Story> = emptyList(); private set
    @Volatile var fetchedAt = 0L; private set
    @Volatile var loading = false; private set
    @Volatile var error: String? = null; private set

    /** True only in the APK that declares INTERNET; the offline build never shows the feed. */
    fun available(ctx: Context) = ctx.packageManager.checkPermission(Manifest.permission.INTERNET, ctx.packageName) == PackageManager.PERMISSION_GRANTED

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "news.json")

    fun loadCache(ctx: Context) {
        if (stories.isNotEmpty()) return
        try {
            val o = JSONObject(cacheFile(ctx).readText()); val a = o.getJSONArray("items")
            stories = List(a.length()) { Story.from(a.getJSONObject(it)) }; fetchedAt = o.optLong("at")
        } catch (_: Exception) {}
    }

    fun refresh(ctx: Context, force: Boolean, done: () -> Unit) {
        if (!available(ctx) || loading) return
        if (!force && System.currentTimeMillis() - fetchedAt < 30 * 60_000L && stories.isNotEmpty()) return
        loading = true; error = null
        val p = Prefs.get(ctx)
        val on = p.feedSources; val tags = p.feedTags.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.take(6)
        exec.execute {
            val out = ArrayList<List<Story>>(); var failures = 0
            if ("devto" in on) try { out.add(devto(tags)) } catch (e: Exception) { failures++ }
            if ("hn" in on) try { out.add(hn()) } catch (e: Exception) { failures++ }
            if ("github" in on) try { out.add(github()) } catch (e: Exception) { failures++ }
            if ("lobsters" in on) try { out.add(lobsters()) } catch (e: Exception) { failures++ }
            // Interleave sources so one doesn't drown the others.
            val mixed = ArrayList<Story>(); val seen = HashSet<String>()
            var i = 0
            while (out.any { i < it.size }) { out.forEach { l -> l.getOrNull(i)?.let { if (seen.add(it.url)) mixed.add(it) } }; i++ }
            main.post {
                loading = false
                if (mixed.isNotEmpty()) {
                    stories = mixed; fetchedAt = System.currentTimeMillis()
                    try { cacheFile(ctx).writeText(JSONObject().put("at", fetchedAt).put("items", JSONArray(mixed.map { it.json() })).toString()) } catch (_: Exception) {}
                }
                error = if (failures > 0 && mixed.isEmpty()) "Couldn't reach the news sources. Check your connection." else null
                done()
            }
        }
    }

    private fun get(url: String): String {
        val u = URL(url)
        require(u.protocol == "https" && u.host in HOSTS) { "host not allowed" }
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000; c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", "LIFE.OS-Launcher")
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun ts(iso: String?): Long = try { Instant.parse(iso).toEpochMilli() } catch (e: Exception) { 0L }

    private fun devto(tags: List<String>): List<Story> {
        val lists = ArrayList<List<Story>>()
        val queries = if (tags.isEmpty()) listOf("") else tags.take(4)
        for (t in queries) {
            val q = if (t.isEmpty()) "top=3&per_page=12" else "tag=${URLEncoder.encode(t, "UTF-8")}&top=7&per_page=8"
            val a = JSONArray(get("https://dev.to/api/articles?$q"))
            lists.add(List(a.length()) { i ->
                val o = a.getJSONObject(i)
                val tl = o.opt("tag_list"); val tg = when (tl) { is JSONArray -> List(tl.length()) { tl.getString(it) }; is String -> tl.split(",").map { it.trim() }; else -> emptyList() }
                Story("dev.to", o.optString("title"), o.optString("url"),
                    "${o.optJSONObject("user")?.optString("name") ?: ""} · ${o.optInt("positive_reactions_count")} reactions · ${o.optInt("reading_time_minutes")} min read",
                    o.optString("description"), tg.take(4), ts(o.optString("published_at")))
            })
        }
        val seen = HashSet<String>(); val out = ArrayList<Story>(); var i = 0
        while (lists.any { i < it.size }) { lists.forEach { l -> l.getOrNull(i)?.let { if (seen.add(it.url)) out.add(it) } }; i++ }
        return out.take(24)
    }

    private fun hn(): List<Story> {
        val a = JSONObject(get("https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=20")).getJSONArray("hits")
        return List(a.length()) { i ->
            val o = a.getJSONObject(i); val id = o.optString("objectID")
            val url = o.optString("url").takeIf { it.startsWith("http") } ?: "https://news.ycombinator.com/item?id=$id"
            Story("Hacker News", o.optString("title"), url, "${o.optInt("points")} points · ${o.optInt("num_comments")} comments", "", emptyList(), o.optLong("created_at_i") * 1000)
        }
    }

    private fun github(): List<Story> {
        val since = LocalDate.now().minusDays(7).toString()
        val a = JSONObject(get("https://api.github.com/search/repositories?q=created:%3E$since&sort=stars&order=desc&per_page=15")).getJSONArray("items")
        return List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Story("GitHub", o.optString("full_name"), o.optString("html_url"),
                "★ ${o.optInt("stargazers_count")}" + (o.optString("language").takeIf { it.isNotBlank() && it != "null" }?.let { " · $it" } ?: ""),
                o.optString("description").takeIf { it != "null" } ?: "", emptyList(), ts(o.optString("created_at")))
        }
    }

    private fun lobsters(): List<Story> {
        val a = JSONArray(get("https://lobste.rs/hottest.json"))
        return List(minOf(a.length(), 15)) { i ->
            val o = a.getJSONObject(i); val tg = o.optJSONArray("tags") ?: JSONArray()
            Story("Lobsters", o.optString("title"), o.optString("url").ifBlank { o.optString("comments_url") },
                "${o.optInt("score")} points · ${o.optInt("comment_count")} comments", "", List(tg.length()) { tg.getString(it) }, ts(o.optString("created_at")))
        }
    }
}

/** Feed panel, slides in from the left. Swipe left or press back to close. */
class FeedPanel(ctx: Context, private val startSafely: (Intent) -> Unit, private val openConfig: () -> Unit) : FrameLayout(ctx) {
    var isOpen = false; private set
    private val p = Theme.p
    private val list = LinearLayout(ctx)
    private val chips = LinearLayout(ctx)
    private val status = TextView(ctx)
    private var filter = "All"
    private var downX = 0f; private var downY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2

    init {
        setBackgroundColor(Theme.withAlpha(p.bg, 0.98f)); isClickable = true; visibility = GONE
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(ctx).apply { Theme.style(this, p.text1, 28f, Type.semibold); text = "For you" }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(GlyphButton(ctx, Glyphs.GEAR).apply { contentDescription = "Feed settings"; setOnClickListener { close(); openConfig() } })
        head.addView(GlyphButton(ctx, Glyphs.SWIPE).apply { rotation = 0f; contentDescription = "Refresh"; setOnClickListener { load(true) } })
        head.addView(GlyphButton(ctx, Glyphs.CLOSE).apply { contentDescription = "Close"; setOnClickListener { close() } })
        col.addView(head, LinearLayout.LayoutParams(-1, Theme.dpi(64)))
        chips.orientation = LinearLayout.HORIZONTAL
        col.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(-1, Theme.dpi(48)))
        Theme.style(status, p.text3, 13f); status.setPadding(Theme.dpi(4), Theme.dpi(8), 0, Theme.dpi(4))
        col.addView(status)
        list.orientation = LinearLayout.VERTICAL
        col.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(col, LayoutParams(-1, -1))
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
            MotionEvent.ACTION_MOVE -> if (downX - e.x > slop && abs(downX - e.x) > abs(e.y - downY) * 1.5f) return true
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> translationX = (e.x - downX).coerceAtMost(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (translationX < -width * 0.25f) close() else animate().translationX(0f).setDuration(Theme.FAST).start()
        }
        return true
    }

    fun open() {
        isOpen = true; visibility = VISIBLE
        translationX = -width.toFloat().coerceAtLeast(Theme.dp(360))
        animate().translationX(0f).setDuration(Theme.ENTER + 40).setInterpolator(Theme.EASE).start()
        News.loadCache(context); render(); load(false)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        animate().translationX(-width.toFloat()).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { visibility = GONE; translationX = 0f }.start()
    }

    private fun load(force: Boolean) { News.refresh(context, force) { if (isOpen) render() }; render() }

    private fun render() {
        chips.removeAllViews()
        val prefs = Prefs.get(context)
        (listOf("All") + News.SOURCES.filterKeys { it in prefs.feedSources }.values.map { if (it == "GitHub trending") "GitHub" else it }).forEach { n ->
            val sel = n == filter
            chips.addView(TextView(context).apply {
                Theme.style(this, if (sel) p.onAccent else p.text1, 14f, Type.medium); text = n; gravity = Gravity.CENTER
                setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(if (sel) p.accent else p.surface2, 20f)
                setOnClickListener { filter = n; render() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(36)).apply { rightMargin = Theme.dpi(8); topMargin = Theme.dpi(6) })
        }
        status.text = when {
            News.loading && News.stories.isEmpty() -> "Loading stories…"
            News.error != null -> News.error
            News.fetchedAt > 0 -> "Updated " + DateUtils.getRelativeTimeSpanString(News.fetchedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) + if (News.loading) " · refreshing" else ""
            else -> ""
        }
        list.removeAllViews()
        News.stories.filter { filter == "All" || it.source == filter }.forEach { s ->
            list.addView(StoryCard(context, s).apply {
                setOnClickListener { startSafely(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }
                setOnLongClickListener {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("link", s.url))
                    me.khanamir.lifeos.ui.Snack.show(this@FeedPanel, "Link copied", "Share") {
                        startSafely(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${s.title}\n${s.url}"), null))
                    }; true
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
        }
    }

    private class StoryCard(ctx: Context, val s: Story) : View(ctx) {
        private val p = Theme.p
        private val src = Theme.text(p.accent, 12f, Type.semibold)
        private val tm = Theme.text(p.text3, 12f, tabular = true)
        private val tp = Theme.text(p.text1, 16f, Type.semibold)
        private val dp = Theme.text(p.text2, 14f)
        private val mp = Theme.text(p.text3, 12f, tabular = true)
        private var lines: List<String> = emptyList(); private var dlines: List<String> = emptyList()
        init { isClickable = true; isLongClickable = true }
        private fun wrap(t: String, pt: Paint, w: Float, max: Int): List<String> {
            val out = ArrayList<String>(); var line = ""
            for (word in t.split(' ')) { val tr = if (line.isEmpty()) word else "$line $word"; if (pt.measureText(tr) > w && line.isNotEmpty()) { out.add(line); line = word } else line = tr }
            if (line.isNotEmpty()) out.add(line)
            if (out.size > max) { val k = out.take(max).toMutableList(); k[max - 1] = k[max - 1].trimEnd() + "…"; return k }
            return out
        }
        override fun onMeasure(w: Int, h: Int) {
            val W = MeasureSpec.getSize(w); val inner = W - Theme.dp(40)
            lines = wrap(s.title, tp, inner, 3); dlines = if (s.desc.isNotBlank()) wrap(s.desc, dp, inner, 2) else emptyList()
            val hh = Theme.dp(44) + lines.size * Theme.dp(22) + dlines.size * Theme.dp(20) + Theme.dp(if (dlines.isEmpty()) 30 else 38)
            setMeasuredDimension(W, hh.toInt())
        }
        override fun onDraw(c: Canvas) {
            c.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), Theme.r(20f), Theme.r(20f), Theme.fill(if (isPressed) p.surface2 else p.surface))
            val x = Theme.dp(20); var y = Theme.dp(28)
            c.drawText(s.source, x, y, src)
            if (s.time > 0) { val t = DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString(); c.drawText(" · $t", x + src.measureText(s.source), y, tm) }
            y += Theme.dp(26)
            lines.forEach { c.drawText(it, x, y, tp); y += Theme.dp(22) }
            if (dlines.isNotEmpty()) { y += Theme.dp(2); dlines.forEach { c.drawText(it, x, y, dp); y += Theme.dp(20) } }
            y += Theme.dp(8)
            val tags = if (s.tags.isNotEmpty()) "  " + s.tags.take(3).joinToString(" ") { "#$it" } else ""
            c.drawText(s.meta + tags, x, y, mp)
        }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }
}
