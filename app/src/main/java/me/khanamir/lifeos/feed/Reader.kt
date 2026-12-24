package me.khanamir.lifeos.feed

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import android.text.Html
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

class Comment(val author: String, val html: String, val depth: Int, val time: Long = 0)
class Article(val html: String?, val base: String, val webUrl: String?, val comments: List<Comment>, val image: String?)

/** Fetches readable content per source. dev.to and GitHub come as HTML from their APIs; links from HN and Lobsters open in the in-app page. */
object Articles {
    private fun cacheFile(ctx: Context, s: Story) = File(File(ctx.filesDir, "articles").apply { mkdirs() },
        MessageDigest.getInstance("SHA-1").digest(s.url.toByteArray()).joinToString("") { "%02x".format(it) } + ".json")

    fun cached(ctx: Context, s: Story): Article? = try {
        val o = JSONObject(cacheFile(ctx, s).readText())
        val ca = o.optJSONArray("c") ?: JSONArray()
        Article(o.optString("h").ifBlank { null }, o.optString("b"), o.optString("w").ifBlank { null },
            List(ca.length()) { val c = ca.getJSONObject(it); Comment(c.getString("a"), c.getString("t"), c.getInt("d"), c.optLong("ts")) }, o.optString("i").ifBlank { null })
    } catch (e: Exception) { null }

    fun store(ctx: Context, s: Story, a: Article) {
        try {
            cacheFile(ctx, s).writeText(JSONObject().put("h", a.html ?: "").put("b", a.base).put("w", a.webUrl ?: "").put("i", a.image ?: "")
                .put("c", JSONArray(a.comments.map { JSONObject().put("a", it.author).put("t", it.html).put("d", it.depth).put("ts", it.time) })).toString())
        } catch (_: Exception) {}
    }

    fun forget(ctx: Context, s: Story) { cacheFile(ctx, s).delete() }

    private fun json(url: String) = String(Net.get(url))

    fun load(s: Story): Article = when (s.source) {
        "dev.to" -> {
            val o = JSONObject(json("https://dev.to/api/articles/${s.id}"))
            val comments = try { flatten(JSONArray(json("https://dev.to/api/comments?a_id=${s.id}")), 0, "user", "name", "body_html") } catch (e: Exception) { emptyList() }
            Article(o.optString("body_html"), "https://dev.to/", null, comments, o.optString("cover_image").takeIf { it.startsWith("http") })
        }
        "GitHub" -> {
            val html = String(Net.get("https://api.github.com/repos/${s.id}/readme", accept = "application/vnd.github.html+json"))
            Article(html, "https://raw.githubusercontent.com/${s.id}/HEAD/", null, emptyList(), s.image)
        }
        "Hacker News" -> {
            val o = JSONObject(json("https://hn.algolia.com/api/v1/items/${s.id}"))
            val comments = flatten(o.optJSONArray("children") ?: JSONArray(), 0, null, "author", "text").take(60)
            val text = o.optString("text").takeIf { it.isNotBlank() && it != "null" }
            val external = s.url.takeIf { !it.contains("news.ycombinator.com") }
            Article(text, "https://news.ycombinator.com/", external, comments, null)
        }
        "Reddit" -> {
            val a = JSONArray(json("https://www.reddit.com${s.id}.json?raw_json=1&limit=80&depth=4"))
            val post = a.getJSONObject(0).getJSONObject("data").getJSONArray("children").getJSONObject(0).getJSONObject("data")
            val comments = ArrayList<Comment>()
            fun walk(arr: JSONArray?, d: Int) {
                if (arr == null || comments.size >= 60) return
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i); if (c.optString("kind") != "t1") continue
                    val cd = c.getJSONObject("data")
                    val body = cd.optString("body_html"); if (body.isNotBlank() && body != "null") comments.add(Comment("u/" + cd.optString("author"), body, d, (cd.optDouble("created_utc") * 1000).toLong()))
                    if (d < 3) walk((cd.opt("replies") as? JSONObject)?.optJSONObject("data")?.optJSONArray("children"), d + 1)
                }
            }
            walk(a.getJSONObject(1).getJSONObject("data").getJSONArray("children"), 0)
            val self = post.optBoolean("is_self")
            val text = post.optString("selftext_html").takeIf { it.isNotBlank() && it != "null" }
            val ext = post.optString("url_overridden_by_dest").takeIf { !self && it.startsWith("http") && !it.contains("reddit.com") && !it.contains("redd.it") }
            val gallery = post.optString("url_overridden_by_dest").takeIf { it.contains("i.redd.it") }?.let { "<img src=\"$it\">" }
            Article(text ?: gallery, "https://www.reddit.com/", ext, comments, null)
        }
        "Web", "Tech news" -> Article(null, s.url, s.url, emptyList(), s.image)
        else -> { // Lobsters
            val o = JSONObject(json("https://lobste.rs/s/${s.id}.json"))
            val ca = o.optJSONArray("comments") ?: JSONArray()
            val comments = List(ca.length()) { i ->
                val c = ca.getJSONObject(i)
                val u = c.opt("commenting_user"); val name = if (u is JSONObject) u.optString("username") else u?.toString() ?: ""
                Comment(name, c.optString("comment"), (c.optInt("depth", 1) - 1).coerceAtLeast(0))
            }.take(60)
            val external = s.url.takeIf { !it.contains("lobste.rs") }
            Article(o.optString("description").takeIf { it.isNotBlank() }, "https://lobste.rs/", external, comments, null)
        }
    }

    private fun flatten(a: JSONArray, depth: Int, userObj: String?, nameKey: String, bodyKey: String): List<Comment> {
        val out = ArrayList<Comment>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val name = if (userObj != null) o.optJSONObject(userObj)?.optString(nameKey) ?: "" else o.optString(nameKey)
            val body = o.optString(bodyKey)
            if (body.isNotBlank() && body != "null") out.add(Comment(name, body, depth, o.optLong("created_at_i") * 1000))
            if (depth < 3) out.addAll(flatten(o.optJSONArray("children") ?: JSONArray(), depth + 1, userObj, nameKey, bodyKey))
        }
        return out
    }
}

/** Renders HTML as native views: text via Android's HTML parser, code blocks as monospace boxes, images loaded async. */
object HtmlRender {
    private val split = Regex("(?is)(<pre[^>]*>.*?</pre>)|(<img[^>]*>)|(<table[^>]*>.*?</table>)")

    fun render(ctx: Context, into: LinearLayout, html: String, base: String, size: Float, open: (String) -> Unit) {
        val p = Theme.p
        var last = 0
        for (m in split.findAll(html)) {
            text(ctx, into, html.substring(last, m.range.first), size, open)
            val g = m.value
            when {
                g.startsWith("<pre", true) -> code(ctx, into, g)
                g.startsWith("<img", true) -> attr(g, "src")?.let { src ->
                    val url = resolve(src, base); if (url.startsWith("https://") && !url.endsWith(".svg")) {
                        val iv = NetImage(ctx, 16f).apply { adaptive = true }
                        into.addView(iv, LinearLayout.LayoutParams(-1, Theme.dpi(200)).apply { topMargin = Theme.dpi(12); bottomMargin = Theme.dpi(12) }); iv.post { iv.load(url) }
                    }
                }
                else -> code(ctx, into, g.replace(Regex("(?i)</tr>"), "\n").replace(Regex("(?i)</t[dh]>"), "  "))
            }
            last = m.range.last + 1
        }
        text(ctx, into, html.substring(last), size, open)
        @Suppress("UNUSED_VARIABLE") val unused = p
    }

    private fun attr(tag: String, name: String) = Regex("""(?i)\b$name\s*=\s*["']([^"']+)["']""").find(tag)?.groupValues?.get(1)

    fun resolve(src: String, base: String): String = when {
        src.startsWith("https://") -> src
        src.startsWith("http://") -> "https://" + src.removePrefix("http://")
        src.startsWith("//") -> "https:$src"
        src.startsWith("/") -> Uri.parse(base).let { "${it.scheme}://${it.host}$src" }
        else -> base + src.removePrefix("./")
    }

    private fun text(ctx: Context, into: LinearLayout, part: String, size: Float, open: (String) -> Unit) {
        if (part.replace(Regex("<[^>]+>"), "").isBlank()) return
        val clean = part.replace(Regex("(?is)<(script|style|svg|button|form)[^>]*>.*?</\\1>"), "")
            .replace(Regex("(?i)<(h[1-6])[^>]*>"), "<$1>").replace(Regex("(?i)<a[^>]*class=\"anchor\"[^>]*>.*?</a>"), "")
        val sp = Html.fromHtml(clean, Html.FROM_HTML_MODE_COMPACT) as? Spannable ?: SpannableStringBuilder(Html.fromHtml(clean, Html.FROM_HTML_MODE_COMPACT))
        // Links open in the in-app reader too.
        for (u in sp.getSpans(0, sp.length, URLSpan::class.java)) {
            val st = sp.getSpanStart(u); val en = sp.getSpanEnd(u); val url = u.url
            sp.removeSpan(u)
            sp.setSpan(object : android.text.style.ClickableSpan() {
                override fun onClick(w: View) = open(url)
                override fun updateDrawState(ds: android.text.TextPaint) { ds.color = Theme.p.accent; ds.isUnderlineText = false }
            }, st, en, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val trimmed = trim(sp)
        if (trimmed.isBlank()) return
        into.addView(TextView(ctx).apply {
            setTextColor(Theme.p.text1); setTextSize(TypedValue.COMPLEX_UNIT_SP, size); typeface = Type.regular
            setLineSpacing(0f, 1.5f); text = trimmed; movementMethod = LinkMovementMethod.getInstance(); setTextIsSelectable(false)
            highlightColor = Theme.withAlpha(Theme.p.accent, 0.25f)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(8) })
    }

    private fun trim(s: CharSequence): CharSequence { var a = 0; var b = s.length; while (a < b && s[a].isWhitespace()) a++; while (b > a && s[b - 1].isWhitespace()) b--; return s.subSequence(a, b) }

    private fun code(ctx: Context, into: LinearLayout, html: String) {
        val txt = Html.fromHtml(html.replace(Regex("(?i)<br\\s*/?>"), "\n").replace("\n", "<br>"), Html.FROM_HTML_MODE_LEGACY).toString().trimEnd()
        if (txt.isBlank()) return
        val p = Theme.p
        val hs = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; background = roundBg(p.surface2, 14f); setPadding(Theme.dpi(14), Theme.dpi(12), Theme.dpi(14), Theme.dpi(12)) }
        hs.addView(TextView(ctx).apply { setTextColor(p.text1); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); typeface = Type.mono; text = txt; setLineSpacing(0f, 1.3f) })
        into.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(6); bottomMargin = Theme.dpi(14) })
    }

    /** Small reader-view extractor run inside the in-app page. */
    const val EXTRACT_JS = """(function(){
var og=document.querySelector('meta[property="og:image"]');var img=og?og.content:'';
var best=null,max=0;document.querySelectorAll('article,main,[role=main],div,section').forEach(function(e){var n=0;for(var i=0;i<e.children.length;i++){if(e.children[i].tagName==='P')n+=e.children[i].innerText.length;}if(n>max){max=n;best=e;}});
if(!best)return JSON.stringify({len:0});
var parts=[];best.querySelectorAll('h1,h2,h3,h4,p,pre,blockquote,ul,ol,img').forEach(function(e){
if(e.closest('nav,footer,aside,form,header,[class*=share],[class*=comment],[class*=related]'))return;
if(e.tagName==='IMG'){if(e.src&&e.naturalWidth>200&&e.src.indexOf('https')===0)parts.push('<img src="'+e.src+'">');return;}
if(e.parentElement&&e.parentElement.closest('pre,blockquote,ul,ol,li'))return;
parts.push(e.outerHTML);});
return JSON.stringify({img:img,html:parts.join('\n'),len:max});})()"""
}

/** Full-screen article view with hero image, native text, discussion and an in-app page for external links. */
@SuppressLint("ViewConstructor")
class ArticleView(ctx: Context, private val s: Story, private val onClose: () -> Unit, private val startSafely: (Intent) -> Unit) : FrameLayout(ctx) {
    private val p = Theme.p
    private val prefs = Prefs.get(ctx)
    private val scroll = ScrollView(ctx)
    private val col = LinearLayout(ctx)
    private val body = LinearLayout(ctx)
    private val status = TextView(ctx)
    private val progress = View(ctx)
    private var web: WebView? = null
    private var article: Article? = null
    private var showingWeb = false
    private val toolbar = LinearLayout(ctx)
    private val modeBtn = TextView(ctx)

    init {
        setBackgroundColor(p.bg); isClickable = true
        col.orientation = LinearLayout.VERTICAL
        val hero = NetImage(ctx, 0f).apply { fallback = { c, r -> SourceArt.draw(c, r, s) } }
        col.addView(hero, LinearLayout.LayoutParams(-1, Theme.dpi(300)))
        hero.post { hero.load(s.image) }
        val sheet = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(22), Theme.dpi(24), Theme.dpi(22), Theme.dpi(40))
            background = android.graphics.drawable.GradientDrawable().apply { setColor(p.bg); val r = Theme.r(28f); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        }
        sheet.addView(SourceRow(ctx, s, big = true), LinearLayout.LayoutParams(-1, Theme.dpi(44)))
        sheet.addView(TextView(ctx).apply { Theme.style(this, p.text1, 26f, Type.semibold); text = s.title; setLineSpacing(Theme.dp(4), 1f); setPadding(0, Theme.dpi(10), 0, Theme.dpi(12)) })
        sheet.addView(TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = s.metaLine() })
        if (s.desc.isNotBlank() && s.source == "GitHub") sheet.addView(TextView(ctx).apply { Theme.style(this, p.text2, 16f); text = s.desc; setPadding(0, Theme.dpi(12), 0, 0); setLineSpacing(Theme.dp(3), 1f) })
        sheet.addView(View(ctx).apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)).apply { topMargin = Theme.dpi(18); bottomMargin = Theme.dpi(18) })
        Theme.style(status, p.text3, 14f); status.text = "Loading…"
        sheet.addView(status)
        // Shimmering lines where the article will appear; removed with the first real content.
        val sk = me.khanamir.lifeos.ui.Skeleton(ctx, 3, withThumb = false)
        body.addView(sk)
        body.orientation = LinearLayout.VERTICAL
        sheet.addView(body, LinearLayout.LayoutParams(-1, -2))
        col.addView(sheet, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -Theme.dpi(28) })
        scroll.addView(col); scroll.isVerticalScrollBarEnabled = false
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            val max = (col.height - scroll.height).coerceAtLeast(1)
            progress.scaleX = (y.toFloat() / max).coerceIn(0f, 1f)
        }
        addView(scroll, LayoutParams(-1, -1))

        // Floating top bar
        toolbar.orientation = LinearLayout.HORIZONTAL; toolbar.gravity = Gravity.CENTER_VERTICAL
        toolbar.addView(round(Glyphs.BACK, "Back") { close() })
        toolbar.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        Theme.style(modeBtn, p.text1, 14f, Type.medium); modeBtn.gravity = Gravity.CENTER
        modeBtn.background = roundBg(Theme.withAlpha(p.surface, 0.92f), 22f); modeBtn.setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); modeBtn.visibility = GONE
        modeBtn.setOnClickListener { toggleMode() }
        toolbar.addView(modeBtn, LinearLayout.LayoutParams(-2, Theme.dpi(44)).apply { rightMargin = Theme.dpi(8) })
        toolbar.addView(round(Glyphs.TEXT, "Text size") { textSize() })
        toolbar.addView(round(Glyphs.BOOKMARK, "Save", tint = if (Saved.has(context, s)) p.accent else p.text1) { v -> toggleSave(v) })
        toolbar.addView(round(Glyphs.SHARE, "Share") { share() })
        addView(toolbar, LayoutParams(-1, Theme.dpi(64), Gravity.TOP))
        progress.setBackgroundColor(p.accent); progress.pivotX = 0f; progress.scaleX = 0f
        addView(progress, LayoutParams(-1, Theme.dpi(3), Gravity.TOP))
        load()
    }

    private val swipe = me.khanamir.lifeos.ui.SwipeBack(this, +1, { close() }).also { it.enabled = { !showingWeb } }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean = swipe.dispatch(e) { super.dispatchTouchEvent(it) }

    fun setInsets(top: Int, bottom: Int) {
        (toolbar.layoutParams as LayoutParams).topMargin = top; toolbar.setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0); toolbar.requestLayout()
        (progress.layoutParams as LayoutParams).topMargin = top; progress.requestLayout()
        col.setPadding(0, 0, 0, bottom)
    }

    private fun round(g: String, desc: String, tint: Int = p.text1, act: (View) -> Unit): View = object : View(context) {
        var t = tint
        init { isClickable = true; contentDescription = desc; setOnClickListener { act(this) } }
        override fun onDraw(c: Canvas) {
            c.drawCircle(width / 2f, height / 2f, Theme.dp(21), Theme.fill(Theme.withAlpha(p.surface, 0.92f)))
            Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(20), t)
        }
        override fun setTag(o: Any?) { if (o is Int) { t = o; invalidate() } else super.setTag(o) }
    }.also { it.layoutParams = LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)) }

    private fun load() {
        val cached = Articles.cached(context, s)
        if (cached != null) { show(cached); return }
        Net.async({ Articles.load(s) }) { a ->
            if (a == null) { body.removeAllViews(); status.text = "Couldn't load this story."; showOpenButton(); return@async }
            if (Saved.has(context, s)) Articles.store(context, s, a)
            show(a)
        }
    }

    private fun show(a: Article) {
        article = a
        body.removeAllViews()
        if (a.html != null) { status.visibility = GONE; HtmlRender.render(context, body, a.html, a.base, prefs.readerSize.toFloat()) { openLink(it) } }
        if (a.webUrl != null && a.html == null) { status.text = "Opening the article…"; openWeb(a.webUrl) }
        else if (a.webUrl != null) { modeBtn.text = "Linked article"; modeBtn.visibility = VISIBLE }
        comments(a.comments)
        showOpenButton()
    }

    private fun comments(list: List<Comment>) {
        if (list.isEmpty()) return
        body.addView(TextView(context).apply { Theme.style(this, p.text1, 20f, Type.semibold); text = "Discussion · ${list.size}"; setPadding(0, Theme.dpi(28), 0, Theme.dpi(12)) })
        list.take(40).forEach { c ->
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; background = roundBg(if (c.depth == 0) p.surface else p.surface2, 18f)
                setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), Theme.dpi(8))
            }
            box.addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = c.author })
            HtmlRender.render(context, box, c.html, "https://news.ycombinator.com/", (prefs.readerSize - 2).toFloat()) { openLink(it) }
            body.addView(box, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Theme.dpi(14 * c.depth.coerceAtMost(3)); bottomMargin = Theme.dpi(8) })
        }
    }

    private fun showOpenButton() {
        body.addView(TextView(context).apply {
            Theme.style(this, p.text1, 15f, Type.medium); text = "Open original in browser"; gravity = Gravity.CENTER
            background = roundBg(p.surface2, 24f); setOnClickListener { startSafely(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }
        }, LinearLayout.LayoutParams(-1, Theme.dpi(48)).apply { topMargin = Theme.dpi(24) })
    }

    private fun openLink(url: String) {
        if (url.startsWith("http")) openWeb(if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url)
    }

    /**
     * In-app page for external articles. Reader view is extracted when possible.
     * Cookies are on while the page is open (sites' "confirm you're human" checks keep their pass in a cookie;
     * with cookies off the check repeats forever) and everything is deleted when you leave.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun openWeb(url: String) {
        val w = web ?: WebView(context).also { wv ->
            CookieManager.getInstance().setAcceptCookie(true)
            // Challenge widgets (Cloudflare, hCaptcha, AWS) run in a frame from their own domain.
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
            wv.settings.apply {
                javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW; setGeolocationEnabled(false); saveFormData()
                userAgentString = userAgentString.replace("; wv", "")
                textZoom = (prefs.readerSize * 100 / 17)
            }
            wv.setBackgroundColor(p.bg)
            wv.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = r.url.scheme != "https"
                override fun onPageFinished(v: WebView, u: String?) { tryReader(v) }
            }
            web = wv
            addView(wv, 1, LayoutParams(-1, -1).apply { topMargin = (toolbar.layoutParams as LayoutParams).topMargin + Theme.dpi(64) })
        }
        w.visibility = VISIBLE; scroll.visibility = GONE; showingWeb = true
        modeBtn.text = "Reader view"; modeBtn.visibility = VISIBLE
        w.loadUrl(url)
    }

    @Suppress("DEPRECATION") private fun WebSettings.saveFormData() { saveFormData = false }

    private var extracted: String? = null
    private fun tryReader(v: WebView) {
        v.evaluateJavascript(HtmlRender.EXTRACT_JS) { res ->
            try {
                val o = JSONObject(JSONArray("[$res]").getString(0))
                if (o.optInt("len") > 900) {
                    extracted = o.optString("html")
                    if (showingWeb && article?.html == null) toggleMode()
                }
            } catch (_: Exception) {}
        }
    }

    private fun toggleMode() {
        if (showingWeb) {
            val ex = extracted
            if (ex == null && article?.html == null) { Snack.show(this, "Reader view isn't available for this page"); return }
            web?.visibility = GONE; scroll.visibility = VISIBLE; showingWeb = false; modeBtn.text = "Web page"
            if (ex != null && article?.html == null) {
                body.removeAllViews(); status.visibility = GONE
                HtmlRender.render(context, body, ex, web?.url ?: s.url, prefs.readerSize.toFloat()) { openLink(it) }
                article?.let { comments(it.comments) }; showOpenButton()
            }
        } else {
            val a = article
            if (web == null && a?.webUrl != null) openWeb(a.webUrl) else if (web != null) { web?.visibility = VISIBLE; scroll.visibility = GONE; showingWeb = true; modeBtn.text = "Reader view" }
        }
    }

    private fun textSize() {
        val sizes = listOf(15, 16, 17, 18, 19, 21, 23)
        val i = (sizes.indexOf(prefs.readerSize) + 1) % sizes.size
        prefs.readerSize = sizes[i]
        Snack.show(this, "Text size ${sizes[i]}")
        web?.settings?.textZoom = prefs.readerSize * 100 / 17
        article?.let { val y = scroll.scrollY; if (!showingWeb) { if (extracted != null && it.html == null) { showingWeb = true; toggleMode() } else show(it) }; scroll.post { scroll.scrollTo(0, y) } }
    }

    private fun toggleSave(v: View) {
        val on = Saved.toggle(context, s)
        v.tag = if (on) p.accent else p.text1
        article?.let { if (on) Articles.store(context, s, it) else Articles.forget(context, s) }
        Snack.show(this, if (on) "Saved for later, readable offline" else "Removed from saved")
    }

    private fun share() = startSafely(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${s.title}\n${s.url}"), null))

    fun back(): Boolean {
        val w = web
        if (showingWeb && w != null && w.canGoBack()) { w.goBack(); return true }
        close(); return true
    }

    fun close() {
        web?.let { it.stopLoading(); it.clearHistory(); it.clearCache(true); WebStorage.getInstance().deleteAllData(); CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); it.destroy() }
        web = null
        animate().translationX(width.toFloat()).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { (parent as? ViewGroup)?.removeView(this); onClose() }.start()
    }

    @Suppress("unused") private val keepTypeface: Typeface = Type.regular
}

/** Saved stories, on the phone only. */
object Saved {
    private fun file(ctx: Context) = File(ctx.filesDir, "saved.json")
    fun all(ctx: Context): List<Story> = try { val a = JSONArray(file(ctx).readText()); List(a.length()) { Story.from(a.getJSONObject(it)) } } catch (e: Exception) { emptyList() }
    fun has(ctx: Context, s: Story) = all(ctx).any { it.url == s.url }
    fun toggle(ctx: Context, s: Story): Boolean {
        val l = all(ctx).toMutableList(); val on = l.none { it.url == s.url }
        if (on) l.add(0, s) else l.removeAll { it.url == s.url }
        file(ctx).writeText(JSONArray(l.map { it.json() }).toString())
        return on
    }
}
