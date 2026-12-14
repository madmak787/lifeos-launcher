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
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Popup
import me.khanamir.lifeos.ui.roundBg
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

class Story(
    val source: String, val id: String, val title: String, val url: String, val author: String, val image: String?,
    val desc: String, val tags: List<String>, val time: Long, val points: Int, val comments: Int, val readMin: Int
) {
    val domain: String get() = try { Uri.parse(url).host?.removePrefix("www.") ?: "" } catch (e: Exception) { "" }
    fun metaLine(): String = listOfNotNull(author.takeIf { it.isNotBlank() },
        if (time > 0) DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else null,
        if (readMin > 0) "$readMin min read" else null, domain.takeIf { source != "dev.to" && source != "GitHub" && it.isNotBlank() }).joinToString(" · ")
    fun json(): JSONObject = JSONObject().put("s", source).put("id", id).put("t", title).put("u", url).put("a", author).put("i", image ?: "")
        .put("d", desc).put("g", JSONArray(tags)).put("ts", time).put("p", points).put("c", comments).put("r", readMin)
    companion object {
        fun from(o: JSONObject): Story { val g = o.optJSONArray("g") ?: JSONArray()
            return Story(o.getString("s"), o.optString("id"), o.getString("t"), o.getString("u"), o.optString("a"), o.optString("i").ifBlank { null },
                o.optString("d"), List(g.length()) { g.getString(it) }, o.optLong("ts"), o.optInt("p"), o.optInt("c"), o.optInt("r")) }
    }
}

/** Lists come only from these four public APIs, and only while the feed is open. No account, no identifiers. */
object News {
    val HOSTS = setOf("dev.to", "hn.algolia.com", "api.github.com", "lobste.rs", "www.reddit.com")
    val SOURCES = linkedMapOf("devto" to "dev.to", "hn" to "Hacker News", "github" to "GitHub", "lobsters" to "Lobsters", "reddit" to "Reddit")

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile var stories: List<Story> = emptyList(); private set
    @Volatile var fetchedAt = 0L; private set
    @Volatile var loading = false; private set
    @Volatile var error: String? = null; private set

    /** True only in the APK that declares INTERNET; the offline build never shows the feed. */
    fun available(ctx: Context) = ctx.packageManager.checkPermission(Manifest.permission.INTERNET, ctx.packageName) == PackageManager.PERMISSION_GRANTED

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "news2.json")

    fun loadCache(ctx: Context) {
        if (stories.isNotEmpty()) return
        try { val o = JSONObject(cacheFile(ctx).readText()); val a = o.getJSONArray("items"); stories = List(a.length()) { Story.from(a.getJSONObject(it)) }; fetchedAt = o.optLong("at") } catch (_: Exception) {}
    }

    fun refresh(ctx: Context, force: Boolean, done: () -> Unit) {
        if (!available(ctx) || loading) return
        if (!force && System.currentTimeMillis() - fetchedAt < 30 * 60_000L && stories.isNotEmpty()) return
        loading = true; error = null
        val p = Prefs.get(ctx)
        val on = p.feedSources; val tags = p.feedTags.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        exec.execute {
            val out = ArrayList<List<Story>>(); var failures = 0
            if ("devto" in on) try { out.add(devto(tags)) } catch (e: Exception) { failures++ }
            if ("hn" in on) try { out.add(hn()) } catch (e: Exception) { failures++ }
            if ("github" in on) try { out.add(github()) } catch (e: Exception) { failures++ }
            if ("lobsters" in on) try { out.add(lobsters()) } catch (e: Exception) { failures++ }
            if ("reddit" in on) try { out.add(reddit(p.feedSubs)) } catch (e: Exception) { failures++ }
            val mixed = ArrayList<Story>(); val seen = HashSet<String>(); var i = 0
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
        require(java.net.URL(url).host in HOSTS) { "host not allowed" }
        return String(Net.get(url))
    }
    private fun ts(iso: String?): Long = try { Instant.parse(iso).toEpochMilli() } catch (e: Exception) { 0L }

    private fun devto(tags: List<String>): List<Story> {
        val lists = ArrayList<List<Story>>()
        for (t in (if (tags.isEmpty()) listOf("") else tags.take(5))) {
            val q = if (t.isEmpty()) "top=3&per_page=15" else "tag=${URLEncoder.encode(t, "UTF-8")}&top=7&per_page=8"
            val a = JSONArray(get("https://dev.to/api/articles?$q"))
            lists.add(List(a.length()) { i ->
                val o = a.getJSONObject(i)
                val tl = o.opt("tag_list"); val tg = when (tl) { is JSONArray -> List(tl.length()) { tl.getString(it) }; is String -> tl.split(",").map { it.trim() }; else -> emptyList() }
                val img = (o.optString("cover_image").takeIf { it.startsWith("https") } ?: o.optString("social_image").takeIf { it.startsWith("https") })
                Story("dev.to", o.optLong("id").toString(), o.optString("title"), o.optString("url"), o.optJSONObject("user")?.optString("name") ?: "", img,
                    o.optString("description"), tg.take(4), ts(o.optString("published_at")), o.optInt("positive_reactions_count"), o.optInt("comments_count"), o.optInt("reading_time_minutes"))
            })
        }
        val seen = HashSet<String>(); val out = ArrayList<Story>(); var i = 0
        while (lists.any { i < it.size }) { lists.forEach { l -> l.getOrNull(i)?.let { if (seen.add(it.url)) out.add(it) } }; i++ }
        return out.take(30)
    }

    private fun hn(): List<Story> {
        val a = JSONObject(get("https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=24")).getJSONArray("hits")
        return List(a.length()) { i ->
            val o = a.getJSONObject(i); val id = o.optString("objectID")
            val url = o.optString("url").takeIf { it.startsWith("http") } ?: "https://news.ycombinator.com/item?id=$id"
            Story("Hacker News", id, o.optString("title"), url, o.optString("author"), null, "", emptyList(), o.optLong("created_at_i") * 1000, o.optInt("points"), o.optInt("num_comments"), 0)
        }
    }

    private fun github(): List<Story> {
        val since = LocalDate.now().minusDays(7).toString()
        val a = JSONObject(get("https://api.github.com/search/repositories?q=created:%3E$since&sort=stars&order=desc&per_page=15")).getJSONArray("items")
        return List(a.length()) { i ->
            val o = a.getJSONObject(i); val full = o.optString("full_name")
            Story("GitHub", full, full, o.optString("html_url"), o.optJSONObject("owner")?.optString("login") ?: "", "https://opengraph.githubassets.com/1/$full",
                o.optString("description").takeIf { it != "null" } ?: "", listOfNotNull(o.optString("language").takeIf { it.isNotBlank() && it != "null" }),
                ts(o.optString("created_at")), o.optInt("stargazers_count"), o.optInt("open_issues_count"), 0)
        }
    }

    /** Public Reddit listing JSON, no account. Skips pinned and NSFW posts. */
    private fun reddit(subs: String): List<Story> {
        val list = subs.split(",").map { it.trim().removePrefix("r/").replace(Regex("[^A-Za-z0-9_]"), "") }.filter { it.isNotEmpty() }.take(10)
        if (list.isEmpty()) return emptyList()
        val a = JSONObject(get("https://www.reddit.com/r/${list.joinToString("+")}/hot.json?limit=40&raw_json=1")).getJSONObject("data").getJSONArray("children")
        val out = ArrayList<Story>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i).getJSONObject("data")
            if (o.optBoolean("stickied") || o.optBoolean("over_18")) continue
            val img = o.optJSONObject("preview")?.optJSONArray("images")?.optJSONObject(0)?.optJSONObject("source")?.optString("url")?.takeIf { it.startsWith("https") }
            Story("Reddit", o.optString("permalink"), o.optString("title"), "https://www.reddit.com" + o.optString("permalink"), "u/" + o.optString("author"), img,
                o.optString("selftext").take(220), listOf("r/" + o.optString("subreddit")), (o.optDouble("created_utc") * 1000).toLong(), o.optInt("score"), o.optInt("num_comments"), 0).also { out.add(it) }
        }
        return out.take(25)
    }

    private fun lobsters(): List<Story> {
        val a = JSONArray(get("https://lobste.rs/hottest.json"))
        return List(minOf(a.length(), 18)) { i ->
            val o = a.getJSONObject(i); val tg = o.optJSONArray("tags") ?: JSONArray()
            val u = o.opt("submitter_user"); val by = if (u is JSONObject) u.optString("username") else u?.toString() ?: ""
            Story("Lobsters", o.optString("short_id"), o.optString("title"), o.optString("url").ifBlank { o.optString("comments_url") }, by, null,
                "", List(tg.length()) { tg.getString(it) }, ts(o.optString("created_at")), o.optInt("score"), o.optInt("comment_count"), 0)
        }
    }
}

/** Source badge colours, used only to tell sources apart. */
object SourceArt {
    fun color(s: String) = when (s) { "dev.to" -> 0xFF3B49DF.toInt(); "Hacker News" -> 0xFFFF6600.toInt(); "GitHub" -> 0xFF8B949E.toInt(); "Reddit" -> 0xFFFF4500.toInt(); else -> 0xFFAC130D.toInt() }
    fun short(s: String) = when (s) { "dev.to" -> "DEV"; "Hacker News" -> "Y"; "GitHub" -> "GH"; "Reddit" -> "R"; else -> "L" }
    /** Typographic cover for stories without a picture: the site's domain on a tinted plate. */
    fun draw(c: Canvas, r: RectF, s: Story) {
        val base = color(s.source)
        c.drawRect(r, Theme.fill(Theme.hslToColor(hue(base), 0.35f, if (Theme.p.dark) 0.16f else 0.88f)))
        val t = Theme.text(Theme.withAlpha(if (Theme.p.dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), 0.22f), 30f, Type.semibold)
        t.textSize = minOf(r.height() * 0.22f, Theme.sp(40f))
        var d = s.domain.ifBlank { s.source }
        while (t.measureText(d) > r.width() - Theme.dp(40) && d.length > 4) d = d.dropLast(2)
        c.drawText(d, r.left + Theme.dp(20), r.top + r.height() * 0.42f, t)
    }
    private fun hue(c: Int): Float { val h = FloatArray(3); Theme.hsl(c, h); return h[0] }
}

/** Badge, source name, time and an optional menu button. */
class SourceRow(ctx: Context, private val s: Story, private val big: Boolean = false, private val onWhite: Boolean = false) : View(ctx) {
    var onMore: (() -> Unit)? = null
    override fun onDraw(c: Canvas) {
        val p = Theme.p
        val r = Theme.dp(if (big) 16 else 14); val cy = height / 2f
        c.drawCircle(r, cy, r, Theme.fill(SourceArt.color(s.source)))
        val bt = Theme.text(0xFFFFFFFF.toInt(), if (big) 11f else 10f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
        val f = bt.fontMetrics; c.drawText(SourceArt.short(s.source), r, cy - (f.ascent + f.descent) / 2, bt)
        val name = Theme.text(if (onWhite) 0xFFFFFFFF.toInt() else p.text1, if (big) 16f else 15f, Type.semibold)
        val time = Theme.text(if (onWhite) 0xCCFFFFFF.toInt() else p.text3, 13f)
        val x = r * 2 + Theme.dp(10)
        c.drawText(s.source, x, cy - Theme.dp(2), name)
        val ago = if (s.time > 0) DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else ""
        c.drawText(ago, x, cy + Theme.dp(16), time)
        if (onMore != null) Glyphs.draw(c, Glyphs.MORE, width - Theme.dp(16), cy, Theme.dp(20), if (onWhite) 0xFFFFFFFF.toInt() else p.text2)
    }
    init { setOnClickListener { onMore?.invoke() } }
}

/** Discover: hero carousel of top stories, category and tag chips, latest stories, saved, search. Reading happens in the app. */
class FeedPanel(ctx: Context, private val startSafely: (Intent) -> Unit, private val openConfig: () -> Unit) : FrameLayout(ctx) {
    var isOpen = false; private set
    private val p = Theme.p
    private val prefs = Prefs.get(ctx)
    private val content = LinearLayout(ctx)
    private val scroll = ScrollView(ctx)
    private val searchBox = EditText(ctx)
    private var tab = 0          // 0 for you, 1 jobs, 2 saved, 3 search, 4 trending
    private var jobView: JobView? = null
    private val jobsTab = JobsTab(this, startSafely, { j -> openJob(j) }, { if (isOpen) render() })
    private var filter = "All"
    private var reader: ArticleView? = null
    private val nav = NavPill(ctx) { i -> tab = i; if (i == 3) focusSearch() else hideKeyboard(); if (i == 1) Jobs.refresh(context, false) { if (isOpen) render() }; if (i == 4) Trends.refresh(context, false) { if (isOpen && tab == 4) render() }; scroll.scrollTo(0, 0); render() }
    private var topInset = 0; private var bottomInset = 0

    init {
        setBackgroundColor(p.bg)    // opaque: nothing from the home screen shows through
        isClickable = true; visibility = GONE
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(Theme.dpi(16), 0, Theme.dpi(16), Theme.dpi(120))
        scroll.addView(content); scroll.isVerticalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER
        addView(scroll, LayoutParams(-1, -1))
        addView(nav, LayoutParams(Theme.dpi(330), Theme.dpi(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Theme.dpi(20) })
        Theme.style(searchBox, p.text1, 16f); searchBox.setHintTextColor(p.text3); searchBox.hint = "Search stories"
        searchBox.background = roundBg(p.surface, 26f); searchBox.setPadding(Theme.dpi(20), 0, Theme.dpi(20), 0)
        searchBox.isSingleLine = true; searchBox.imeOptions = EditorInfo.IME_ACTION_SEARCH
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { if (tab == 3) renderList() }
        })
    }

    // Swipe left goes back home (shared behaviour for every panel); the reader and job view handle their own.
    private val swipe = me.khanamir.lifeos.ui.SwipeBack(this, -1, { close() }).also { it.enabled = { isOpen && reader == null && jobView == null } }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean = swipe.dispatch(e) { super.dispatchTouchEvent(it) }

    fun setInsets(top: Int, bottom: Int) {
        topInset = top; bottomInset = bottom
        scroll.setPadding(0, top, 0, 0); scroll.clipToPadding = false
        (nav.layoutParams as LayoutParams).bottomMargin = bottom + Theme.dpi(16); nav.requestLayout()
        reader?.setInsets(top, bottom); jobView?.setInsets(top, bottom)
    }

    private fun openJob(j: Job) {
        hideKeyboard()
        val v = JobView(context, j, startSafely) { jobView = null; if (isOpen) render() }
        jobView = v
        addView(v, LayoutParams(-1, -1)); v.setInsets(topInset, bottomInset)
        v.translationX = resources.displayMetrics.widthPixels.toFloat()
        v.animate().translationX(0f).setDuration(Theme.ENTER + 40).setInterpolator(Theme.EASE).withLayer().start()
    }

    fun open() {
        isOpen = true; visibility = VISIBLE
        translationX = -resources.displayMetrics.widthPixels.toFloat()
        animate().translationX(0f).setDuration(Theme.ENTER + 40).setInterpolator(Theme.EASE).withLayer().start()
        News.loadCache(context); render(); load(false)
    }

    /** Opened from a job alert: straight to the Jobs tab. */
    fun openJobs() {
        tab = 1; nav.selected = 1; jobsTab.filter = "Top"
        if (!isOpen) open() else render()
        Jobs.refresh(context, false) { if (isOpen && tab == 1) render() }
    }

    fun back(): Boolean {
        reader?.let { return it.back() }
        jobView?.let { it.close(); return true }
        close(); return true
    }

    fun close() {
        if (!isOpen) return
        reader?.close(); jobView?.close(); isOpen = false; hideKeyboard()
        animate().translationX(-width.toFloat()).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { visibility = GONE; translationX = 0f }.start()
    }

    private fun load(force: Boolean) {
        when (tab) { 1 -> Jobs.refresh(context, force) { if (isOpen) render() }; 4 -> Trends.refresh(context, force) { if (isOpen) render() }; else -> News.refresh(context, force) { if (isOpen) render() } }
        render()
    }

    private fun focusSearch() { searchBox.post { searchBox.requestFocus(); context.getSystemService(InputMethodManager::class.java)?.showSoftInput(searchBox, 0) } }
    private fun hideKeyboard() { context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(searchBox.windowToken, 0) }

    private val listHolder = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    private fun render() {
        content.removeAllViews(); nav.selected = tab
        // Header: date and title, round buttons
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(12), 0, Theme.dpi(8)) }
        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(context).apply { Theme.style(this, p.text3, 14f, Type.medium); text = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())) })
        titles.addView(TextView(context).apply { Theme.style(this, p.text1, 32f, Type.semibold); text = listOf("Discover", "Jobs", "Saved", "Search", "Trending")[tab] })
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(circle(Glyphs.REFRESH, "Refresh") { load(true) })
        head.addView(circle(Glyphs.GEAR, "Feed settings") { close(); openConfig() })
        head.addView(circle(Glyphs.CLOSE, "Close") { close() })
        content.addView(head)

        if (tab == 1) { jobsTab.render(content); return }
        if (tab == 4) {
            Trends.render(context, content,
                onTag = { t -> filter = "#$t"; tab = 0; nav.selected = 0; scroll.scrollTo(0, 0); render() },
                read = { u, title -> read(Story("Web", u, title, u, "", null, "", emptyList(), 0, 0, 0, 0)) },
                open = { u -> startSafely(Intent(Intent.ACTION_VIEW, Uri.parse(u))) })
            return
        }
        if (tab == 3) content.addView(searchBox, LinearLayout.LayoutParams(-1, Theme.dpi(52)).apply { topMargin = Theme.dpi(8); bottomMargin = Theme.dpi(8) })
        if (tab == 0) {
            content.addView(chips(), LinearLayout.LayoutParams(-1, Theme.dpi(52)))
            val st = when {
                News.loading && News.stories.isEmpty() -> "Loading stories…"
                News.error != null && News.stories.isEmpty() -> News.error
                else -> null
            }
            if (st != null) content.addView(TextView(context).apply { Theme.style(this, p.text3, 14f); text = st; setPadding(Theme.dpi(4), Theme.dpi(24), 0, 0) })
            val list = filtered()
            if (filter == "All" && list.isNotEmpty()) {
                val top = list.filter { it.image != null }.sortedByDescending { it.points }.take(6)
                if (top.isNotEmpty()) {
                    content.addView(sectionTitle("Top stories", null))
                    val hs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; clipToPadding = false }
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val w = (resources.displayMetrics.widthPixels * 0.8f).toInt()
                    top.forEach { s -> row.addView(HeroCard(context, s).apply { setOnClickListener { read(s) } }, LinearLayout.LayoutParams(w, Theme.dpi(360)).apply { rightMargin = Theme.dpi(12) }) }
                    hs.addView(row); content.addView(hs, LinearLayout.LayoutParams(-1, Theme.dpi(360)))
                }
            }
            if (News.fetchedAt > 0) content.addView(sectionTitle("Latest", "Updated " + DateUtils.getRelativeTimeSpanString(News.fetchedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) + if (News.loading) " · refreshing" else ""))
        }
        content.addView(listHolder)
        renderList()
    }

    private fun filtered(): List<Story> = News.stories.filter { s ->
        when {
            filter == "All" -> true
            filter.startsWith("#") -> s.tags.any { it.equals(filter.drop(1), true) } || s.title.contains(filter.drop(1), true)
            else -> s.source == filter
        }
    }

    private fun renderList() {
        listHolder.removeAllViews()
        val list = when (tab) {
            2 -> Saved.all(context)
            3 -> { val q = searchBox.text.toString().trim(); if (q.isEmpty()) emptyList() else (News.stories + Saved.all(context)).distinctBy { it.url }.filter { it.title.contains(q, true) || it.desc.contains(q, true) || it.tags.any { t -> t.contains(q, true) } } }
            else -> filtered().let { l -> if (filter == "All") l.filterNot { s -> l.filter { it.image != null }.sortedByDescending { it.points }.take(6).contains(s) } else l }
        }
        if (list.isEmpty()) listHolder.addView(TextView(context).apply {
            Theme.style(this, p.text3, 15f); gravity = Gravity.CENTER; setPadding(0, Theme.dpi(48), 0, 0)
            text = when (tab) { 2 -> "Nothing saved yet. Tap the bookmark on any story to keep it, readable offline."; 3 -> if (searchBox.text.isBlank()) "Search titles, descriptions and tags" else "No stories match"; else -> "" }
        })
        list.forEach { s -> listHolder.addView(StoryCard(context, s).apply {
            setOnClickListener { read(s) }
            onSave = { renderListLater() }
            onMore = { more(s, this) }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(12) }) }
    }

    private fun renderListLater() { if (tab == 2) post { renderList() } }

    private fun more(s: Story, anchor: View) {
        val pop = Popup(this)
        pop.row("Open in browser", Glyphs.GLOBE) { startSafely(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }
        pop.row("Copy link", Glyphs.EDIT) { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("link", s.url)); me.khanamir.lifeos.ui.Snack.show(this, "Link copied") }
        pop.row("Share", Glyphs.SHARE) { startSafely(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${s.title}\n${s.url}"), null)) }
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun read(s: Story) {
        hideKeyboard()
        val r = ArticleView(context, s, { reader = null; if (tab == 2) renderList() }, startSafely)
        reader = r
        addView(r, LayoutParams(-1, -1)); r.setInsets(topInset, bottomInset)
        r.translationX = resources.displayMetrics.widthPixels.toFloat()
        r.animate().translationX(0f).setDuration(Theme.ENTER + 40).setInterpolator(Theme.EASE).withLayer().start()
    }

    private fun sectionTitle(t: String, sub: String?) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; setPadding(Theme.dpi(4), Theme.dpi(20), Theme.dpi(4), Theme.dpi(12))
        addView(TextView(context).apply { Theme.style(this, p.text1, 22f, Type.semibold); text = t }, LinearLayout.LayoutParams(0, -2, 1f))
        sub?.let { addView(TextView(context).apply { Theme.style(this, p.text3, 13f); text = it }) }
    }

    private fun chips(): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val names = (listOf("All") + News.SOURCES.filterKeys { it in prefs.feedSources }.values + prefs.feedTags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { "#$it" }).let { if (filter !in it) it + filter else it }
        names.forEach { n ->
            val sel = n == filter
            row.addView(TextView(context).apply {
                Theme.style(this, if (sel) p.onAccent else p.text1, 15f, Type.medium); text = n; gravity = Gravity.CENTER
                setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0); background = roundBg(if (sel) p.accent else p.surface, 22f)
                setOnClickListener { filter = n; render() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(42)).apply { rightMargin = Theme.dpi(8) })
        }
        return HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun circle(g: String, desc: String, act: () -> Unit) = object : View(context) {
        init { isClickable = true; contentDescription = desc; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) { c.drawCircle(width / 2f, height / 2f, Theme.dp(22), Theme.fill(if (isPressed) p.surface2 else p.surface)); Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(20), p.text1) }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }.also { it.layoutParams = LinearLayout.LayoutParams(Theme.dpi(52), Theme.dpi(52)) }

    /** Big image card: date pill, arrow button, title over a legibility scrim. */
    private class HeroCard(ctx: Context, val s: Story) : FrameLayout(ctx) {
        init {
            val img = NetImage(ctx, 28f, scrim = true).apply { fallback = { c, r -> SourceArt.draw(c, r, s) } }
            addView(img, LayoutParams(-1, -1)); img.post { img.load(s.image) }
            addView(object : View(ctx) {
                override fun onDraw(c: Canvas) {
                    val p = Theme.p
                    val pill = Theme.text(0xFFFFFFFF.toInt(), 13f, Type.medium)
                    val date = if (s.time > 0) DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else s.source
                    val pw = pill.measureText(date) + Theme.dp(44)
                    c.drawRoundRect(Theme.dp(16), Theme.dp(16), Theme.dp(16) + pw, Theme.dp(52), Theme.dp(18), Theme.dp(18), Theme.fill(0x59000000))
                    Glyphs.draw(c, Glyphs.CLOCK, Theme.dp(34), Theme.dp(34), Theme.dp(16), 0xFFFFFFFF.toInt())
                    c.drawText(date, Theme.dp(48), Theme.dp(39), pill)
                    c.drawCircle(width - Theme.dp(36), Theme.dp(36), Theme.dp(20), Theme.fill(0x59000000))
                    Glyphs.draw(c, Glyphs.ARROW, width - Theme.dp(36), Theme.dp(36), Theme.dp(18), 0xFFFFFFFF.toInt())
                    // title block
                    val tp = Theme.text(0xFFFFFFFF.toInt(), 22f, Type.semibold)
                    val lines = wrap(s.title, tp, width - Theme.dp(40), 3)
                    var y = height - Theme.dp(30) - (lines.size - 1) * Theme.dp(28)
                    val src = Theme.text(0xFFFFFFFF.toInt(), 13f, Type.semibold)
                    val bw = src.measureText(s.source) + Theme.dp(20)
                    c.drawRoundRect(Theme.dp(20), y - Theme.dp(58), Theme.dp(20) + bw, y - Theme.dp(34), Theme.dp(12), Theme.dp(12), Theme.fill(SourceArt.color(s.source)))
                    c.drawText(s.source, Theme.dp(30), y - Theme.dp(41), src)
                    lines.forEach { c.drawText(it, Theme.dp(20), y, tp); y += Theme.dp(28) }
                    @Suppress("UNUSED_VARIABLE") val u = p
                }
            }, LayoutParams(-1, -1))
            isClickable = true
        }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); animate().scaleX(if (pr) 0.98f else 1f).scaleY(if (pr) 0.98f else 1f).setDuration(Theme.FAST).start() }
    }

    /** Story card: source row, title, description, thumbnail, stats, bookmark. */
    private class StoryCard(ctx: Context, val s: Story) : LinearLayout(ctx) {
        var onSave: (() -> Unit)? = null
        var onMore: (() -> Unit)? = null
        private val p = Theme.p
        init {
            orientation = VERTICAL; background = roundBg(p.surface, 26f); setPadding(Theme.dpi(18), Theme.dpi(16), Theme.dpi(18), Theme.dpi(14)); isClickable = true
            val sr = SourceRow(ctx, s).apply { onMore = { this@StoryCard.onMore?.invoke() } }
            addView(sr, LayoutParams(-1, Theme.dpi(44)))
            addView(TextView(ctx).apply { Theme.style(this, p.text1, 18f, Type.semibold); text = s.title; setLineSpacing(Theme.dp(3), 1f); maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Theme.dpi(10), 0, 0) })
            if (s.desc.isNotBlank()) addView(TextView(ctx).apply { Theme.style(this, p.text2, 15f); text = s.desc; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(Theme.dp(2), 1f); setPadding(0, Theme.dpi(6), 0, 0) })
            if (s.image != null) {
                val img = NetImage(ctx, 20f)
                addView(img, LayoutParams(-1, Theme.dpi(180)).apply { topMargin = Theme.dpi(12) }); img.post { img.load(s.image) }
            }
            addView(Stats(ctx, s) { onSave?.invoke() }, LayoutParams(-1, Theme.dpi(44)).apply { topMargin = Theme.dpi(6) })
        }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); animate().scaleX(if (pr) 0.985f else 1f).scaleY(if (pr) 0.985f else 1f).setDuration(Theme.FAST).start() }
    }

    private class Stats(ctx: Context, val s: Story, val saved: () -> Unit) : View(ctx) {
        private val p = Theme.p
        private var on = Saved.has(ctx, s)
        init {
            setOnClickListener {} // swallow
            setOnTouchListener { v, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP && e.x > v.width - Theme.dp(56)) { on = Saved.toggle(context, s); invalidate(); saved(); true }
                else e.x > v.width - Theme.dp(56)
            }
        }
        override fun onDraw(c: Canvas) {
            val t = Theme.text(p.text2, 14f, tabular = true); val cy = height / 2f
            var x = 0f
            fun item(g: String, v: String) { Glyphs.draw(c, g, x + Theme.dp(9), cy, Theme.dp(18), p.text2); x += Theme.dp(24); val f = t.fontMetrics; c.drawText(v, x, cy - (f.ascent + f.descent) / 2, t); x += t.measureText(v) + Theme.dp(18) }
            if (s.points > 0) item(if (s.source == "GitHub") Glyphs.STAR else Glyphs.HEART, compact(s.points))
            if (s.comments > 0) item(Glyphs.COMMENT, compact(s.comments))
            if (s.readMin > 0) item(Glyphs.CLOCK, "${s.readMin} min")
            if (s.tags.isNotEmpty() && x < width * 0.55f) { val tt = Theme.text(p.text3, 13f); c.drawText(s.tags.take(2).joinToString(" ") { "#$it" }, x, cy + Theme.dp(5), tt) }
            c.drawCircle(width - Theme.dp(22), cy, Theme.dp(20), Theme.fill(if (on) p.accentSoft else p.surface2))
            Glyphs.draw(c, Glyphs.BOOKMARK, width - Theme.dp(22), cy, Theme.dp(18), if (on) p.accent else p.text1)
        }
        private fun compact(n: Int) = if (n >= 1000) String.format(Locale.US, "%.1fk", n / 1000f) else n.toString()
    }

    /** Floating pill navigation: For you, Saved, Search. */
    private class NavPill(ctx: Context, val pick: (Int) -> Unit) : View(ctx) {
        var selected = 0; set(v) { field = v; invalidate() }
        // Shown order: For you, Trending, Jobs, Saved, Search (tab numbers 0, 4, 1, 2, 3).
        private val order = listOf(0, 4, 1, 2, 3)
        private val glyphs = listOf(Glyphs.HOME, Glyphs.BOLT, Glyphs.BRIEFCASE, Glyphs.BOOKMARK, Glyphs.SEARCH)
        init { isClickable = true; elevation = Theme.dp(8); setOnTouchListener { _, e -> if (e.actionMasked == android.view.MotionEvent.ACTION_UP) { val i = (e.x / (width / 5f)).toInt().coerceIn(0, 4); pick(order[i]) }; true } }
        override fun onDraw(c: Canvas) {
            val p = Theme.p
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), height / 2f, height / 2f, Theme.fill(p.surface2))
            val w = width / 5f
            glyphs.forEachIndexed { i, g ->
                val cx = w * i + w / 2; val cy = height / 2f
                if (order[i] == selected) c.drawCircle(cx, cy, height / 2f - Theme.dp(6), Theme.fill(p.accent))
                Glyphs.draw(c, g, cx, cy, Theme.dp(22), if (order[i] == selected) p.onAccent else p.text1)
            }
        }
    }

    companion object {
        fun wrap(t: String, pt: Paint, w: Float, max: Int): List<String> {
            val out = ArrayList<String>(); var line = ""
            for (word in t.split(' ')) { val tr = if (line.isEmpty()) word else "$line $word"; if (pt.measureText(tr) > w && line.isNotEmpty()) { out.add(line); line = word } else line = tr }
            if (line.isNotEmpty()) out.add(line)
            if (out.size > max) { val k = out.take(max).toMutableList(); k[max - 1] = k[max - 1].trimEnd() + "…"; return k }
            return out
        }
    }
}
