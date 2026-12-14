package me.khanamir.lifeos.media

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.Net
import me.khanamir.lifeos.feed.NetImage
import me.khanamir.lifeos.feed.News
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Popup
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.abs

/**
 * Media: swipe left from the App Library. Top half is YouTube (search, charts, history, YouTube's own player,
 * "Play in Brave"); bottom half is music (what's playing in any app, live radio, free songs, songs on the phone).
 */
@SuppressLint("ViewConstructor")
class MediaScreen(ctx: Context, private val start: (Intent) -> Unit, private val askPermission: (String) -> Unit) : FrameLayout(ctx) {
    var isOpen = false; private set
    private val p = Theme.p
    private val prefs = Prefs.get(ctx)
    private val online get() = News.available(context)

    // Top: one fixed browser tab on YouTube
    private val ytBox = LinearLayout(ctx)
    private val webFrame = FrameLayout(ctx)
    private var web: WebView? = null
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private val progress = View(ctx)
    private val elsewhere = NowPlaying(ctx, filter = { it in VIDEO_APPS && it != ctx.packageName }, compact = true)

    // Bottom: music
    private val musicItems = LinearLayout(ctx)
    private val musicField = EditText(ctx)
    private var musicTab = "Hindi radio"
    private val nowPlaying = NowPlaying(ctx)
    private val tracksCache = HashMap<String, List<Track>>()
    private var musicChips = LinearLayout(ctx)

    private lateinit var col: LinearLayout
    private lateinit var mBox: LinearLayout
    private val divider = View(ctx)

    /** Portrait: browser on top, music below. Landscape: side by side. */
    private fun arrange() {
        val land = me.khanamir.lifeos.home.Metrics.landscape(context)
        col.orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        ytBox.layoutParams = if (land) LinearLayout.LayoutParams(0, -1, 1.4f) else LinearLayout.LayoutParams(-1, 0, 1.1f)
        divider.layoutParams = if (land) LinearLayout.LayoutParams(Theme.dpi(1), -1) else LinearLayout.LayoutParams(-1, Theme.dpi(1))
        mBox.layoutParams = if (land) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, 0, 1f)
        col.requestLayout()
    }
    override fun onConfigurationChanged(c: android.content.res.Configuration?) { super.onConfigurationChanged(c); if (fullView == null) arrange() }

    private var downX = 0f; private var downY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2

    companion object {
        val VIDEO_APPS = setOf("com.brave.browser", "com.brave.browser_beta", "com.google.android.youtube", "com.google.android.apps.youtube.music", "com.android.chrome", "org.mozilla.firefox", "com.microsoft.emmx", "com.vivo.browser")
        const val BRAVE = "com.brave.browser"
    }

    init {
        setBackgroundColor(p.bg); isClickable = true; visibility = GONE
        col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        // ---- Top half: a single browser tab that always starts on YouTube
        ytBox.orientation = LinearLayout.VERTICAL; ytBox.setPadding(Theme.dpi(8), Theme.dpi(4), Theme.dpi(8), Theme.dpi(6))
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(round(Glyphs.BACK, "Back") { web?.let { if (it.canGoBack()) it.goBack() } })
        bar.addView(round(Glyphs.HOME, "YouTube home") { web?.loadUrl(prefs.mediaHome) })
        bar.addView(round(Glyphs.REFRESH, "Reload") { web?.reload() })
        bar.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(TextView(ctx).apply {
            Theme.style(this, p.text1, 13f, Type.medium); text = "Continue in Brave"; gravity = Gravity.CENTER
            setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0); background = roundBg(p.surface, 16f); setOnClickListener { continueInBrave() }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(34)))
        bar.addView(round(Glyphs.GEAR, "Media settings") { settings() })
        ytBox.addView(bar, LinearLayout.LayoutParams(-1, Theme.dpi(44)))
        progress.setBackgroundColor(p.accent); progress.pivotX = 0f; progress.scaleX = 0f
        ytBox.addView(progress, LinearLayout.LayoutParams(-1, Theme.dpi(2)))
        webFrame.background = roundBg(0xFF000000.toInt(), 16f); webFrame.clipToOutline = true
        ytBox.addView(webFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        ytBox.addView(elsewhere, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(6) })
        col.addView(ytBox, LinearLayout.LayoutParams(-1, 0, 1.1f))

        col.addView(divider.apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)))

        // ---- Music half
        mBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(12), Theme.dpi(8), Theme.dpi(12), 0) }
        mBox.addView(nowPlaying, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(6) })
        mBox.addView(search(musicField, "Search radio, songs, your music") { renderMusic() }, LinearLayout.LayoutParams(-1, Theme.dpi(44)))
        musicChips.orientation = LinearLayout.HORIZONTAL
        mBox.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(musicChips) }, LinearLayout.LayoutParams(-1, Theme.dpi(44)))
        musicItems.orientation = LinearLayout.VERTICAL
        mBox.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(musicItems) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(mBox, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(col, LayoutParams(-1, -1))
        arrange()
        Player.listen { if (isOpen) renderMusic(false) }
    }

    // Swipe right goes back.
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
            MotionEvent.ACTION_MOVE -> if (e.x - downX > slop * 3 && abs(e.x - downX) > abs(e.y - downY) * 2.5f) return true
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> translationX = (e.x - downX).coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (translationX > width * 0.25f) close() else animate().translationX(0f).setDuration(Theme.FAST).start()
        }
        return true
    }

    fun open() {
        isOpen = true; visibility = VISIBLE
        translationX = resources.displayMetrics.widthPixels.toFloat()
        animate().translationX(0f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { if (isOpen) { ensureWeb(); renderMusic() } }.start()
        if (musicChips.childCount == 0) musicChipsBuild()
    }
    fun close() {
        if (!isOpen) return
        isOpen = false; hideKeyboard()
        exitFull()
        animate().translationX(width.toFloat()).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { visibility = GONE; translationX = 0f }.start()
    }
    fun back(): Boolean {
        if (Sheet.back(this)) return true
        if (fullView != null) { exitFull(); return true }
        web?.let { if (it.canGoBack()) { it.goBack(); return true } }
        close(); return true
    }
    fun onPause() {}
    fun refresh() { if (isOpen) renderMusic() }

    private fun hideKeyboard() { context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0) }

    // ---------------------------------------------------------------- Browser tab

    /** One WebView tab, kept alive while LIFE.OS runs, so the page and your place stay put. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWeb() {
        if (web != null) return
        if (!online) { webFrame.addView(note("The browser is in the standard build; this is the offline build.").apply { setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER }, LayoutParams(-1, -1)); return }
        val wv = WebView(context)
        wv.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false; allowContentAccess = false; setSupportMultipleWindows(false)
            loadWithOverviewMode = true; useWideViewPort = true
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = userAgentString.replace("; wv", "")
        }
        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        wv.setBackgroundColor(0xFF000000.toInt())
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: android.webkit.WebResourceRequest): Boolean {
                val u = r.url
                if (u.scheme == "https") return false                         // stays in this tab
                if (u.scheme == "intent" || u.scheme == "vnd.youtube") return true  // no app hand-offs from the page
                return true
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p0: Int) { progress.scaleX = p0 / 100f; progress.alpha = if (p0 >= 100) 0f else 1f }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) { enterFull(view, callback) }
            override fun onHideCustomView() { exitFull() }
        }
        web = wv
        webFrame.addView(wv, LayoutParams(-1, -1))
        wv.loadUrl(prefs.mediaHome)
    }

    /** YouTube's full-screen button: the video fills the whole screen and turns sideways with the phone. */
    private fun enterFull(v: View, cb: WebChromeClient.CustomViewCallback) {
        exitFull()
        fullView = v; fullCallback = cb
        v.setBackgroundColor(0xFF000000.toInt())
        (rootView as? FrameLayout ?: this).addView(v, LayoutParams(-1, -1))
        (context as? android.app.Activity)?.let { a ->
            a.window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
            a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }
    private fun exitFull() {
        val v = fullView ?: return
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        fullView = null; fullCallback?.onCustomViewHidden(); fullCallback = null
        (context as? android.app.Activity)?.window?.insetsController?.show(android.view.WindowInsets.Type.systemBars())
    }

    /** Hand the current video to Brave at the same second, for screen-off and lock-screen playback. */
    private fun continueInBrave() {
        val w = web ?: run { openInBrave(prefs.mediaHome); return }
        w.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.pause();return v?Math.floor(v.currentTime):0})()") { t ->
            val sec = t?.trim('"')?.toDoubleOrNull()?.toInt() ?: 0
            var url = w.url ?: prefs.mediaHome
            if (sec > 0 && url.contains("watch")) url = url.replace(Regex("[&?]t=\\d+s?"), "") + (if (url.contains("?")) "&" else "?") + "t=${sec}s"
            openInBrave(url.replace("://m.youtube.com", "://www.youtube.com"))
        }
    }

    private fun openInBrave(url: String) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val installed = try { context.packageManager.getPackageInfo(BRAVE, 0); true } catch (e: Exception) { false }
        if (!installed) Snack.show(this, "Brave isn't installed; opening in your browser")
        start(if (installed) Intent(i).setPackage(BRAVE) else i)
    }

    // ---------------------------------------------------------------- Music

    private val musicTabs get() = listOfNotNull("Hindi radio", "English radio", "On phone", "Free songs", "Favourites", "History")

    private fun musicChipsBuild() {
        musicChips.removeAllViews()
        musicTabs.forEach { n -> musicChips.addView(chip(n, n == musicTab) { musicTab = n; musicField.setText(""); musicChipsBuild(); renderMusic() }) }
    }

    private fun renderMusic(reload: Boolean = true) {
        if (!reload) { highlight(); return }
        musicItems.removeAllViews()
        val q = musicField.text.toString().trim()
        when (musicTab) {
            "On phone" -> {
                if (!LocalMusic.granted(context)) {
                    musicItems.addView(note("Allow \"Music and audio\" so LIFE.OS can list the songs saved on this phone. Nothing leaves the phone."))
                    musicItems.addView(pill("Allow") { askPermission(LocalMusic.permission()) }); return
                }
                load("local", { LocalMusic.all(context) }, q)
            }
            "Favourites" -> showTracks(History.favourites(context).filter(q), "Tap the star on a song or station to keep it here")
            "History" -> showTracks(History.recent(context).filter(q), "Nothing played yet")
            "Free songs" -> {
                if (!online) { musicItems.addView(note("Online sources are in the standard build.")); return }
                if (!Jamendo.available(context)) {
                    musicItems.addView(note("Free, full-length Creative Commons songs from independent artists (Jamendo). Add your free client ID to turn this on."))
                    musicItems.addView(pill("Add client ID") { jamendoSheet() }); return
                }
                if (q.isNotEmpty()) load("jq:$q", { Jamendo.tracks(context, q) }, "") else load("jamendo", { Jamendo.tracks(context) }, "")
            }
            else -> {
                if (!online) { musicItems.addView(note("Live radio is in the standard build.")); return }
                if (q.isNotEmpty()) load("rq:$q", { Radio.search(q) }, "")
                else if (musicTab == "Hindi radio") load("hindi", { Radio.hindi() }, "") else load("english", { Radio.english() }, "")
            }
        }
    }

    private fun List<Track>.filter(q: String) = if (q.isEmpty()) this else filter { it.title.contains(q, true) || it.artist.contains(q, true) }

    private fun load(key: String, f: () -> List<Track>, q: String) {
        tracksCache[key]?.let { showTracks(it.filter(q), "Nothing found"); return }
        musicItems.addView(note("Loading…"))
        val tab = musicTab
        Net.async(f) { l -> if (musicTab != tab) return@async; musicItems.removeAllViews()
            if (l == null) musicItems.addView(note("Couldn't load. Check your connection.")) else { tracksCache[key] = l; showTracks(l.filter(q), "Nothing found") } }
    }

    private var shown: List<Track> = emptyList()
    private fun showTracks(l: List<Track>, empty: String) {
        musicItems.removeAllViews(); shown = l
        if (l.isEmpty()) musicItems.addView(note(empty))
        l.take(150).forEachIndexed { i, t -> musicItems.addView(TrackRow(t) { Player.play(context, l, i); askNotifications() }) }
        highlight()
    }

    private fun highlight() {
        val cur = Player.current?.id
        for (i in 0 until musicItems.childCount) (musicItems.getChildAt(i) as? TrackRow)?.mark(it = cur)
    }

    private inner class TrackRow(val t: Track, val play: () -> Unit) : LinearLayout(context) {
        private val name = TextView(context)
        init {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isClickable = true; setPadding(Theme.dpi(4), Theme.dpi(6), 0, Theme.dpi(6))
            val img = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = roundBg(p.surface2, 10f) }
            addView(img, LayoutParams(Theme.dpi(44), Theme.dpi(44)).apply { rightMargin = Theme.dpi(12) })
            val u = t.art
            if (u != null && u.startsWith("https://")) Net.image(context, u, Theme.dpi(44)) { img.setImageBitmap(it) }
            else if (u != null && u.startsWith("content://")) Net.async({ try { context.contentResolver.loadThumbnail(Uri.parse(u), android.util.Size(128, 128), null) } catch (e: Exception) { null } }) { b -> if (b != null) img.setImageBitmap(b) }
            val names = LinearLayout(context).apply { orientation = VERTICAL }
            Theme.style(name, p.text1, 15f, Type.medium); name.text = t.title; name.maxLines = 1; name.ellipsize = android.text.TextUtils.TruncateAt.END
            names.addView(name)
            names.addView(TextView(context).apply { Theme.style(this, p.text3, 12f); text = listOf(if (t.live) "Live" else "", t.artist).filter { it.isNotBlank() }.joinToString(" · "); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(names, LayoutParams(0, -2, 1f))
            var fav = History.isFav(context, t)
            addView(object : View(context) {
                init { isClickable = true; contentDescription = "Favourite"; setOnClickListener { fav = History.toggleFav(context, t); invalidate() } }
                override fun onDraw(c: Canvas) = Glyphs.draw(c, Glyphs.STAR, width / 2f, height / 2f, Theme.dp(20), if (fav) p.accent else p.text3)
            }, LayoutParams(Theme.dpi(44), Theme.dpi(44)))
            setOnClickListener { play() }
        }
        fun mark(it: String?) { name.setTextColor(if (it == t.id) p.accent else p.text1) }
    }

    private var askedNotif = false
    private fun askNotifications() {
        if (askedNotif || android.os.Build.VERSION.SDK_INT < 33) return
        askedNotif = true
        if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) askPermission(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    // ---------------------------------------------------------------- Settings and small views

    private fun settings() {
        Sheet(this).title("Media", "Keys and history stay on this phone")
            .item("Browser start page", prefs.mediaHome, keepOpen = true) {
                Sheet(this).title("Start page", "The single tab opens here").input("https://m.youtube.com/", prefs.mediaHome) { u ->
                    if (u.startsWith("https://")) { prefs.mediaHome = u.trim(); web?.loadUrl(prefs.mediaHome) } }.show() }
            .item("Jamendo client ID", if (Jamendo.available(context)) "Added" else "Not added", keepOpen = true) { jamendoSheet() }
            .item("Clear browser data", "Cookies, history and cache of this tab") {
                web?.clearHistory(); web?.clearCache(true); android.webkit.CookieManager.getInstance().removeAllCookies(null); android.webkit.WebStorage.getInstance().deleteAllData(); web?.loadUrl(prefs.mediaHome) }
            .note("The top is one browser tab, always on YouTube's site, with YouTube's own search, history and ads. It plays while this screen is open. For screen-off and lock-screen play, \"Continue in Brave\" opens the same video at the same second in Brave (turn on Background play in Brave's settings). Whatever plays in Brave, YouTube, Spotify or any app shows below with its controls and lyrics.")
            .show()
    }
    private fun jamendoSheet() = Sheet(this).title("Jamendo client ID", "Free at developer.jamendo.com → Create app.")
        .input("Client ID", prefs.jamendoKey) { prefs.jamendoKey = it.trim(); tracksCache.clear(); renderMusic() }.show()

    private fun search(f: EditText, hint: String, go: (String) -> Unit): View {
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(p.surface, 22f); setPadding(Theme.dpi(14), 0, Theme.dpi(8), 0) }
        bar.addView(object : View(context) { override fun onDraw(c: Canvas) = Glyphs.draw(c, Glyphs.SEARCH, width / 2f, height / 2f, Theme.dp(18), p.text2) }, LinearLayout.LayoutParams(Theme.dpi(22), -1))
        Theme.style(f, p.text1, 15f); f.setHintTextColor(p.text3); f.hint = hint; f.background = null; f.isSingleLine = true; f.imeOptions = EditorInfo.IME_ACTION_SEARCH
        f.setPadding(Theme.dpi(10), 0, 0, 0)
        f.setOnEditorActionListener { _, _, _ -> go(f.text.toString().trim()); true }
        if (f === musicField) f.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { if (musicTab in setOf("On phone", "Favourites", "History")) renderMusic() }
        })
        bar.addView(f, LinearLayout.LayoutParams(0, -1, 1f))
        return bar
    }

    private fun chip(t: String, on: Boolean, act: () -> Unit) = TextView(context).apply {
        Theme.style(this, if (on) p.onAccent else p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(if (on) p.accent else p.surface, 17f); setOnClickListener { act() }
        layoutParams = LinearLayout.LayoutParams(-2, Theme.dpi(34)).apply { rightMargin = Theme.dpi(6); topMargin = Theme.dpi(5) }
    }
    private fun pill(t: String, act: () -> Unit) = TextView(context).apply {
        Theme.style(this, p.onAccent, 14f, Type.medium); text = t; gravity = Gravity.CENTER; setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0)
        background = roundBg(p.accent, 20f); setOnClickListener { act() }
        layoutParams = LinearLayout.LayoutParams(-2, Theme.dpi(40)).apply { topMargin = Theme.dpi(8); bottomMargin = Theme.dpi(4) }
    }
    private fun note(t: String) = TextView(context).apply { Theme.style(this, p.text3, 14f); text = t; setPadding(Theme.dpi(4), Theme.dpi(12), Theme.dpi(4), Theme.dpi(8)); setLineSpacing(Theme.dp(2), 1f) }
    private fun round(g: String, desc: String, act: () -> Unit) = object : View(context) {
        init { isClickable = true; contentDescription = desc; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) = Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(20), p.text1)
    }.also { it.layoutParams = LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)) }
}
