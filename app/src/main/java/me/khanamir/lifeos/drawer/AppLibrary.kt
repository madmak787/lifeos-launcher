package me.khanamir.lifeos.drawer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.search.Search
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Popup
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Sorts apps into folders automatically (Entertainment, Shopping, Quick delivery, Food, UPI,
 * Banking…) from known package names, app names and Android's own app category.
 * Everything runs on the phone. You can rename folders, make your own, and move any app.
 */
object Library {
    class Folder(val id: String, val name: String, val custom: Boolean)

    /** Built-in folders in display order, each with package fragments and name keywords. */
    private class Rule(val id: String, val name: String, val pkgs: List<String>, val words: List<String>)
    private val RULES = listOf(
        Rule("upi", "UPI & payments", listOf("com.phonepe.app", "com.google.android.apps.nbu.paisa", "net.one97.paytm", "in.org.npci.upiapp", "com.dreamplug.androidapp", "com.mobikwik", "com.freecharge", "com.naviapp", "money.super.payments", "in.amazon.mshop.android.pay", "com.myairtelapp.payments", "com.whatsapp.payments", "in.cred", "com.bharatpe", "com.popclub", "com.slice", "money.jupiter", "com.epifi.paisa"),
            listOf("upi", "phonepe", "paytm", "gpay", "google pay", "bhim", "cred", "mobikwik", "freecharge", "navi", "super.money", "slice", "jupiter", "fi money", "wallet")),
        Rule("banking", "Banking", listOf("com.sbi.", "com.snapwork.hdfc", "com.hdfcbank", "com.csam.icici", "com.icicibank", "com.axis.mobile", "com.msf.kbank", "com.kotak", "com.bankofbaroda", "com.pnb", "com.canarabank", "com.infrasoft.uboi", "com.idfcfirstbank", "com.indusind", "com.yesbank", "com.federalbank", "com.aubank", "com.citi", "com.hsbc", "com.rblbank", "com.fss.ippb", "com.idbibank", "com.iob", "com.boi.", "com.unionbank", "com.lcode.ucobank", "com.infrasofttech.centralbank", "com.bandhan", "com.sib.", "com.kvb", "com.dbs", "com.scb"),
            listOf("bank", "yono", "imobile", "bob world", "net banking", "netbanking", "mobile banking", "neft", "credit card")),
        Rule("invest", "Investing", listOf("com.zerodha", "com.nextbillion.groww", "in.upstox", "com.msf.angelmobile", "com.angelbroking", "com.smallcase", "in.indwealth", "com.etmoney", "com.paytm.money", "com.dhan", "com.fivepaisa", "com.coin.", "com.kuvera", "com.sharekhan", "com.icicisecurities", "com.motilaloswal", "com.coindcx", "com.wazirx"),
            listOf("kite", "groww", "upstox", "angel one", "smallcase", "indmoney", "et money", "mutual fund", "stocks", "trading", "demat", "crypto", "sip")),
        Rule("quick", "Quick delivery", listOf("com.grofers.customerapp", "com.zeptoconsumerapp", "com.zepto", "com.bigbasket", "in.swiggy.android.instamart", "com.dunzo", "com.flipkart.minutes", "com.jio.jiomart", "com.amazon.fresh", "com.licious", "com.countrydelight", "com.milkbasket"),
            listOf("blinkit", "zepto", "instamart", "bigbasket", "dunzo", "minutes", "jiomart", "grocery", "licious", "milk", "fresh")),
        Rule("food", "Food", listOf("com.application.zomato", "in.swiggy.android", "com.global.foodpanda", "com.dominos", "com.done.faasos", "com.eatsure", "com.mcdonalds", "com.yum.", "com.kfc", "com.pizzahut", "com.burgerking", "com.magicpin", "com.ubercab.eats", "com.starbucks", "com.box8", "com.eatclub", "com.district"),
            listOf("zomato", "swiggy", "foodpanda", "domino", "pizza", "burger", "kfc", "mcdonald", "eatsure", "faasos", "food", "restaurant", "cafe", "starbucks")),
        Rule("shopping", "Shopping", listOf("in.amazon.mshop", "com.amazon.mshop", "com.flipkart.android", "com.myntra", "com.meesho", "com.ril.ajio", "com.fsn.nykaa", "com.snapdeal", "com.tul.tatacliq", "com.firstcry", "com.lenskart", "com.croma", "com.reliancedigital", "com.decathlon", "com.shopsy", "com.ikea", "com.pepperfry", "com.urbanladder", "com.purplle", "com.mamaearth", "com.boat", "com.olx", "com.quikr", "com.ebay", "com.alibaba", "com.shein", "com.temu"),
            listOf("amazon", "flipkart", "myntra", "meesho", "ajio", "nykaa", "snapdeal", "tata cliq", "shop", "store", "mall", "deals", "lenskart", "olx")),
        Rule("entertainment", "Entertainment", listOf("com.netflix", "com.amazon.avod", "in.startv.hotstar", "com.jio.media", "com.jio.jioplay", "com.sonyliv", "com.graymatrix.did", "com.zee5", "com.google.android.youtube", "com.google.android.apps.youtube", "com.spotify", "com.mxtech", "com.jio.media.jiobeats", "com.gaana", "com.bsbportal.music", "com.apple.android.music", "com.amazon.mp3", "com.crunchyroll", "com.disney", "com.hulu", "com.hbo", "com.aha", "com.erosnow", "com.altbalaji", "com.voot", "com.tv.v18", "com.mubi", "in.publicam", "com.pocketfm", "com.kukufm", "com.audible", "com.bookmyshow", "com.district.app", "com.twitch"),
            listOf("netflix", "prime video", "hotstar", "jiocinema", "jiohotstar", "sonyliv", "zee5", "youtube", "spotify", "mx player", "saavn", "gaana", "wynk", "music", "movies", "tv", "video player", "podcast", "audible", "bookmyshow", "ott")),
        Rule("travel", "Travel & rides", listOf("cris.org.in", "com.makemytrip", "com.goibibo", "com.cleartrip", "com.ixigo", "in.redbus", "com.ubercab", "com.olacabs", "com.rapido", "in.goindigo", "com.airindia", "com.booking", "com.airbnb", "com.agoda", "com.oyo", "com.google.android.apps.maps", "com.mappls", "com.yatra", "com.easemytrip", "com.akasaair", "com.spicejet", "com.emirates", "com.flydubai", "com.blusmart", "com.namma", "com.fastag", "com.parkplus", "com.mmt", "com.cuvora.carinfo", "com.cardekho", "com.carwale"),
            listOf("irctc", "rail", "train", "flight", "airline", "airways", "makemytrip", "goibibo", "cleartrip", "ixigo", "redbus", "uber", "ola", "rapido", "cab", "taxi", "metro", "hotel", "booking", "airbnb", "maps", "navigation", "fastag", "travel")),
        Rule("social", "Social", listOf("com.whatsapp", "com.instagram", "com.facebook", "org.telegram", "com.snapchat", "com.twitter.android", "com.linkedin", "com.discord", "com.reddit", "org.thoughtcrime.securesms", "in.mohalla", "com.sharechat", "in.mohalla.video", "com.eterno", "com.pinterest", "com.threads", "jp.naver.line", "com.tinder", "com.bumble", "co.hinge", "com.quora", "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms", "com.truecaller"),
            listOf("whatsapp", "instagram", "facebook", "telegram", "snapchat", "linkedin", "discord", "reddit", "signal", "sharechat", "moj", "josh", "pinterest", "threads", "messenger", "messages", "chat", "dating")),
        Rule("ai", "AI", listOf("com.openai.chatgpt", "com.anthropic.claude", "com.google.android.apps.bard", "com.microsoft.copilot", "ai.perplexity", "ai.x.grok", "com.deepseek", "com.meta.ai", "com.character.ai", "ai.chat.gpt", "com.google.android.apps.labs.language.tailwind"),
            listOf("chatgpt", "claude", "gemini", "copilot", "perplexity", "grok", "deepseek", "meta ai", " ai ", "notebooklm")),
        Rule("work", "Work & productivity", listOf("com.google.android.gm", "com.microsoft.office", "com.microsoft.teams", "com.microsoft.skydrive", "com.slack", "us.zoom", "com.google.android.apps.meetings", "com.google.android.apps.tachyon", "com.google.android.apps.docs", "com.google.android.keep", "com.google.android.calendar", "com.notion", "com.dropbox", "com.trello", "com.atlassian", "com.todoist", "com.evernote", "com.adobe.scan", "com.adobe.reader", "com.camscanner", "com.microsoft.emmx", "com.github.android", "com.google.android.apps.authenticator", "com.azure.authenticator", "com.rsa.securidapp", "com.manageengine", "com.microsoft.windowsintune", "com.microsoft.intune", "com.google.android.apps.tasks"),
            listOf("gmail", "outlook", "teams", "slack", "zoom", "meet", "drive", "docs", "sheets", "notion", "office", "word", "excel", "onedrive", "dropbox", "calendar", "keep", "trello", "jira", "scan", "pdf", "authenticator", "company portal", "vpn", "selfservice", "github", "mail")),
        Rule("gov", "Government & ID", listOf("in.gov.uidai", "com.digilocker", "in.gov.umang", "com.nic.", "in.gov.", "com.epfo", "in.gov.incometax", "com.mparivahan", "nic.goi", "com.cowin", "com.mygov", "in.nic", "com.gst"),
            listOf("aadhaar", "digilocker", "umang", "parivahan", "epfo", "income tax", "passport", "pan card", "ration", "gov", "e-challan", "voter")),
        Rule("telecom", "Recharge & bills", listOf("com.myairtelapp", "com.jio.myjio", "com.mventus.selfcare", "com.vodafone", "com.bsnl", "com.tatasky", "com.dishtv", "com.tataplay", "com.jio.jioairfiber", "com.actcorp", "com.excitel", "com.airtel.alert", "in.airtel"),
            listOf("airtel", "myjio", "jio", "vi app", "vodafone", "bsnl", "recharge", "broadband", "fiber", "dth", "electricity", "gas", "bill")),
        Rule("health", "Health & fitness", listOf("com.google.android.apps.fitness", "com.healthifyme", "com.cult", "com.curefit", "com.practo", "com.pharmeasy", "com.netmeds", "com.tata1mg", "com.apollo", "com.strava", "com.nike", "com.fitbit", "com.mi.health", "com.huawei.health", "com.samsung.android.shealth", "com.noise", "com.boat.crest", "com.google.android.apps.healthdata"),
            listOf("health", "fitness", "workout", "gym", "yoga", "cult", "practo", "pharm", "1mg", "apollo", "doctor", "medicine", "steps", "sleep", "meditat", "noisefit")),
        Rule("learn", "Learning", listOf("com.duolingo", "org.coursera", "com.udemy", "com.unacademy", "com.byjus", "com.physicswallah", "com.khanacademy", "com.linkedin.android.learning", "org.edx", "com.vedantu", "com.toppr", "com.testbook", "com.adda247", "com.google.android.apps.classroom", "com.scaler", "com.upgrad"),
            listOf("learn", "course", "academy", "class", "tutor", "exam", "upsc", "study", "school", "university", "be10x", "duolingo", "coursera", "udemy", "unacademy", "byju", "quiz")),
        Rule("news", "News & reading", listOf("com.inshorts", "com.eterno.dailyhunt", "com.google.android.apps.magazines", "com.ndtv", "com.toi", "com.htmedia", "com.indianexpress", "com.bbc", "com.cnn", "flipboard", "com.medium", "com.amazon.kindle", "com.pocket", "com.feedly"),
            listOf("news", "inshorts", "dailyhunt", "times", "express", "kindle", "medium", "reader", "magazine")),
    )
    private val names = RULES.associate { it.id to it.name } + mapOf("games" to "Games", "creative" to "Photos & creativity", "utilities" to "Utilities", "other" to "Other")
    private val ORDER = RULES.map { it.id } + listOf("games", "creative", "utilities", "other")

    private val sysWords = listOf("settings", "clock", "calculator", "compass", "file", "contacts", "phone", "dialer", "recorder", "weather", "notes", "calendar", "browser", "chrome", "brave", "firefox", "edge", "opera", "launcher", "security", "cleaner", "manager", "backup", "share", "transfer", "scanner", "torch", "flashlight", "magnifier", "measure", "remote", "assistant", "store", "app store", "play store", "theme", "easyshare", "smart", "automate", "tasker", "cx file", "explorer", "keyboard", "cast")

    /** The automatic folder for an app. */
    fun auto(e: AppEntry): String {
        val pkg = e.pkg.lowercase(); val label = " " + e.originalLabel.lowercase() + " "
        if (pkg in setOf("com.android.vending", "com.android.settings", "com.bbk.appstore", "com.vivo.appstore", "com.bbk.theme", "com.android.chrome", "com.brave.browser", "org.mozilla.firefox")) return "utilities"
        RULES.forEach { r -> if (r.pkgs.any { pkg.startsWith(it.lowercase()) }) return r.id }
        RULES.forEach { r -> if (r.words.any { w -> label.contains(w) }) return r.id }
        return when (e.category) {
            0 -> "games"; 1, 2 -> "entertainment"; 3 -> "creative"; 4 -> "social"; 5 -> "news"; 6 -> "travel"; 7 -> "work"
            else -> if (sysWords.any { label.contains(it) } || pkg.startsWith("com.android.") || pkg.startsWith("com.vivo.") || pkg.startsWith("com.bbk.") || pkg.startsWith("com.iqoo.")) "utilities" else "other"
        }
    }

    // Your changes ------------------------------------------------------------------------
    private fun data(ctx: Context) = Prefs.get(ctx).json("library")
    private fun save(ctx: Context, o: JSONObject) = Prefs.get(ctx).setJson("library", o)
    private fun obj(o: JSONObject, k: String) = o.optJSONObject(k) ?: JSONObject().also { o.put(k, it) }
    private fun arr(o: JSONObject, k: String) = o.optJSONArray(k) ?: JSONArray().also { o.put(k, it) }

    fun folderOf(ctx: Context, e: AppEntry): String = data(ctx).optJSONObject("assign")?.optString(e.key)?.takeIf { it.isNotEmpty() } ?: auto(e)
    fun name(ctx: Context, id: String): String = data(ctx).optJSONObject("names")?.optString(id)?.takeIf { it.isNotEmpty() } ?: names[id] ?: customs(ctx).firstOrNull { it.id == id }?.name ?: id

    private fun customs(ctx: Context): List<Folder> { val a = data(ctx).optJSONArray("custom") ?: return emptyList(); return List(a.length()) { Folder(a.getJSONObject(it).getString("id"), a.getJSONObject(it).getString("name"), true) } }

    fun rename(ctx: Context, id: String, n: String) { val o = data(ctx); obj(o, "names").put(id, n.trim()); save(ctx, o) }
    fun assign(ctx: Context, e: AppEntry, id: String?) { val o = data(ctx); val a = obj(o, "assign"); if (id == null) a.remove(e.key) else a.put(e.key, id); save(ctx, o) }
    fun create(ctx: Context, n: String): String {
        val o = data(ctx); val id = "u" + System.currentTimeMillis().toString(36)
        arr(o, "custom").put(JSONObject().put("id", id).put("name", n.trim())); arr(o, "order").let { a -> val l = List(a.length()) { a.getString(it) }; o.put("order", JSONArray(listOf(id) + l)) }
        save(ctx, o); return id
    }
    fun delete(ctx: Context, id: String) {
        val o = data(ctx)
        val c = arr(o, "custom"); o.put("custom", JSONArray((0 until c.length()).map { c.getJSONObject(it) }.filter { it.getString("id") != id }))
        val a = obj(o, "assign"); a.keys().asSequence().toList().forEach { if (a.optString(it) == id) a.remove(it) }
        save(ctx, o)
    }
    fun move(ctx: Context, id: String, delta: Int, current: List<String>) {
        val l = current.toMutableList(); val i = l.indexOf(id); val j = (i + delta).coerceIn(0, l.size - 1); if (i < 0 || i == j) return
        l.removeAt(i); l.add(j, id); val o = data(ctx); o.put("order", JSONArray(l)); save(ctx, o)
    }
    fun resetAll(ctx: Context) = save(ctx, JSONObject())

    /** Folders with their apps, in your order (custom folders first by default). Empty folders are skipped, except your own. */
    fun build(ctx: Context, apps: List<AppEntry>): List<Pair<Folder, List<AppEntry>>> {
        val by = apps.groupBy { folderOf(ctx, it) }
        val all = customs(ctx).map { it.id } + ORDER
        val o = data(ctx).optJSONArray("order"); val saved = if (o == null) emptyList() else List(o.length()) { o.getString(it) }
        val ids = (saved.filter { it in all } + all.filter { it !in saved })
        val customIds = customs(ctx).map { it.id }.toSet()
        return ids.mapNotNull { id ->
            val l = by[id].orEmpty(); if (l.isEmpty() && id !in customIds) null else Folder(id, name(ctx, id), id in customIds) to l
        }
    }
}

/** App Library: swipe left past the last home page. Folders of apps, sorted for you, all editable. */
class AppLibrary(ctx: Context, private val cb: HomeCallbacks) : FrameLayout(ctx) {
    var isOpen = false; private set
    /** Swipe left again: the Media screen. */
    var onSwipeLeft: (() -> Unit)? = null
    private var swipeDir = 0
    private val p = Theme.p
    private val repo = AppRepository.get(ctx)
    private val prefs = Prefs.get(ctx)
    private val scroll = ScrollView(ctx)
    private val col = LinearLayout(ctx)
    private val field = EditText(ctx)
    private var folderOverlay: FrameLayout? = null
    private var openFolderId: String? = null
    private var downX = 0f; private var downY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2

    init {
        setBackgroundColor(p.bg); isClickable = true; visibility = GONE
        col.orientation = LinearLayout.VERTICAL; col.setPadding(Theme.dpi(10), Theme.dpi(4), Theme.dpi(10), Theme.dpi(32))
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(p.surface, 26f); setPadding(Theme.dpi(16), 0, Theme.dpi(8), 0) }
        bar.addView(object : View(ctx) { override fun onDraw(c: Canvas) = Glyphs.draw(c, Glyphs.SEARCH, width / 2f, height / 2f, Theme.dp(20), p.text2) }, LinearLayout.LayoutParams(Theme.dpi(24), Theme.dpi(52)))
        Theme.style(field, p.text1, 16f); field.setHintTextColor(p.text3); field.hint = "App Library"; field.background = null; field.isSingleLine = true
        field.imeOptions = EditorInfo.IME_ACTION_GO; field.setPadding(Theme.dpi(10), 0, 0, 0)
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = render()
        })
        field.setOnEditorActionListener { _, _, _ -> results().firstOrNull()?.let { launch(it, field) }; true }
        bar.addView(field, LinearLayout.LayoutParams(0, Theme.dpi(52), 1f))
        bar.addView(object : View(ctx) {
            init { isClickable = true; contentDescription = "Library options"; setOnClickListener { options() } }
            override fun onDraw(c: Canvas) = Glyphs.draw(c, Glyphs.MORE, width / 2f, height / 2f, Theme.dp(20), p.text1)
        }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(52)))
        val outer = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(bar, LinearLayout.LayoutParams(-1, Theme.dpi(48)).apply { setMargins(Theme.dpi(15), Theme.dpi(6), Theme.dpi(15), Theme.dpi(10)) })
        scroll.isVerticalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER; scroll.addView(col)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(outer, LayoutParams(-1, -1))
    }

    // Swipe right to go back home.
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swipeDir = 0 }
            MotionEvent.ACTION_MOVE -> if (folderOverlay == null && abs(e.x - downX) > slop * 2 && abs(e.x - downX) > abs(e.y - downY) * 2) {
                swipeDir = if (e.x > downX) 1 else if (onSwipeLeft != null) -1 else 0
                if (swipeDir != 0) return true
            }
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> translationX = if (swipeDir == 1) (e.x - downX).coerceAtLeast(0f) else ((e.x - downX).coerceAtMost(0f) / 3)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swipeDir == 1 && translationX > width * 0.25f) close()
                else if (swipeDir == -1 && translationX < -Theme.dp(30)) { animate().translationX(0f).setDuration(Theme.FAST).start(); onSwipeLeft?.invoke() }
                else animate().translationX(0f).setDuration(Theme.FAST).start()
            }
        }
        return true
    }

    private var dirty = true
    /** Build the folders ahead of time so opening is instant. */
    fun prerender() { if (dirty && !isOpen) { render(); dirty = false } }

    fun open() {
        isOpen = true; visibility = VISIBLE; scroll.scrollTo(0, 0)
        if (field.text.isNotEmpty()) field.setText("")
        if (dirty || col.childCount == 0) { render(); dirty = false }
        translationX = resources.displayMetrics.widthPixels.toFloat()
        animate().translationX(0f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE)
            .withEndAction { if (isOpen) render() }   // refresh suggestions after the slide, not during it
            .start()
    }
    fun close() {
        if (!isOpen) return
        isOpen = false; hideKeyboard(); closeFolder(false)
        animate().translationX(width.toFloat()).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { visibility = GONE; translationX = 0f }.start()
    }
    fun back(): Boolean { if (Sheet.back(this)) return true; if (folderOverlay != null) { closeFolder(true); return true }; close(); return true }
    fun refresh() { if (isOpen) { render(); openFolderId?.let { showFolder(it, animate = false) } } else dirty = true }

    private fun hideKeyboard() { context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0); field.clearFocus() }
    private fun apps() = repo.visible().filter { !it.isPrivate }
    private fun results(): List<AppEntry> { val q = field.text.toString().trim(); return if (q.isEmpty()) emptyList() else Search.run(q, apps()).filterIsInstance<Search.Result.App>().map { it.e } }
    private fun launch(e: AppEntry, v: View) { hideKeyboard(); cb.launch(e, v) }

    private fun render() {
        col.removeAllViews()
        val q = field.text.toString().trim()
        if (q.isNotEmpty()) {
            val r = results()
            if (r.isEmpty()) col.addView(TextView(context).apply { Theme.style(this, p.text3, 15f); text = "No apps match"; setPadding(Theme.dpi(8), Theme.dpi(24), 0, 0) })
            r.take(30).forEach { e -> col.addView(row(e), LinearLayout.LayoutParams(-1, Theme.dpi(60))) }
            return
        }
        val all = apps()
        val cards = ArrayList<Pair<Library.Folder, List<AppEntry>>>()
        val sugg = repo.recentApps(8).ifEmpty { all.take(4) }
        cards.add(Library.Folder("_sugg", "Suggestions", false) to sugg)
        val fresh = repo.recent()
        if (fresh.isNotEmpty()) cards.add(Library.Folder("_new", "Recently added", false) to fresh)
        cards.addAll(Library.build(context, all))
        val land = me.khanamir.lifeos.home.Metrics.landscape(context)
        val per = when (prefs.librarySize) { 2 -> if (land) 4 else 2; 1 -> if (land) 5 else 3; else -> if (land) 7 else 4 }
        cards.chunked(per).forEach { pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { (f, l) -> row.addView(card(f, l, per), LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(Theme.dpi(5), 0, Theme.dpi(5), 0) }) }
            repeat(per - pair.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(Theme.dpi(5), 0, Theme.dpi(5), 0) }) }
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(if (per >= 4) 10 else 16) })
        }
        col.addView(TextView(context).apply {
            Theme.style(this, p.text1, 15f, Type.medium); text = "New folder"; gravity = Gravity.CENTER; background = roundBg(p.surface, 24f)
            setOnClickListener { newFolder(null) }
        }, LinearLayout.LayoutParams(-1, Theme.dpi(48)).apply { setMargins(Theme.dpi(6), Theme.dpi(4), Theme.dpi(6), 0) })
        col.addView(TextView(context).apply {
            Theme.style(this, p.text3, 13f); setPadding(Theme.dpi(8), Theme.dpi(16), Theme.dpi(8), 0); setLineSpacing(Theme.dp(2), 1f)
            text = "Sorted on your phone from app names and Android's app categories. Long-press a folder to rename or reorder it; long-press an app to move it."
        })
    }

    /** iOS-style card: three big icons that open their app, and a 2×2 cluster that opens the folder. */
    private fun card(f: Library.Folder, l: List<AppEntry>, per: Int): View {
        val compact = per >= 4
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val counts = SignalService.counts()
        val grid = object : FrameLayout(context) {
            override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, w) }
        }
        grid.background = roundBg(p.surface, if (compact) 18f else 28f)
        grid.setOnClickListener { showFolder(f.id, true) }
        grid.setOnLongClickListener { folderMenu(f, grid); true }
        val big = l.take(if (l.size <= 4) 4 else 3)
        val cells = ArrayList<View>()
        big.forEach { e -> cells.add(IconCell(e, counts[e.pkg] ?: 0).apply { setOnClickListener { launch(e, this) }; setOnLongClickListener { appMenu(e, this); true } }) }
        if (l.size > 4) cells.add(Cluster(l.drop(3).take(4)).apply { setOnClickListener { showFolder(f.id, true) } })
        if (l.isEmpty()) grid.addView(TextView(context).apply { Theme.style(this, p.text3, if (compact) 11f else 13f); text = if (compact) "Empty" else "Empty\nlong-press an app\nto move it here"; gravity = Gravity.CENTER }, LayoutParams(-1, -1))
        val pad = Theme.dpi(if (compact) 7 else 12); val gap = Theme.dpi(if (compact) 5 else 10)
        grid.addView(object : FrameLayout(context) {
            init { cells.forEach { addView(it) } }
            override fun onLayout(changed: Boolean, a: Int, b: Int, c: Int, d: Int) {
                val s = (width - gap) / 2
                for (i in 0 until childCount) { val x = (i % 2) * (s + gap); val y = (i / 2) * (s + gap); getChildAt(i).layout(x, y, x + s, y + s) }
            }
            override fun onMeasure(w: Int, h: Int) { val W = MeasureSpec.getSize(w); setMeasuredDimension(W, W); val s = (W - gap) / 2; for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY)) }
        }, LayoutParams(-1, -1).apply { setMargins(pad, pad, pad, pad) })
        box.addView(grid, LinearLayout.LayoutParams(-1, -2))
        box.addView(TextView(context).apply { Theme.style(this, p.text1, if (compact) 11f else 14f, Type.medium); text = f.name; gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Theme.dpi(if (compact) 4 else 8), 0, 0) })
        return box
    }

    private inner class IconCell(val e: AppEntry, val badge: Int) : View(context) {
        init { isClickable = true; isLongClickable = true; contentDescription = e.label }
        override fun onDraw(c: Canvas) {
            val s = (minOf(width, height) * if (isPressed) 0.86f else 0.92f).toInt()
            val b = repo.icon(e, s); val l = (width - s) / 2f; val t = (height - s) / 2f
            c.drawBitmap(b, l, t, null)
            if (badge > 0 && prefs.badge != 0) { val r = minOf(Theme.dp(9), s * 0.22f); c.drawCircle(l + s - r * 0.6f, t + r * 0.6f, r, Theme.fill(0xFFE5484D.toInt()))
                val tp = Theme.text(0xFFFFFFFF.toInt(), 10f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
                c.drawText(if (badge > 99) "99" else "$badge", l + s - r * 0.6f, t + r * 0.6f + Theme.dp(3.5f), tp) }
        }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }

    private inner class Cluster(val l: List<AppEntry>) : View(context) {
        init { isClickable = true; contentDescription = "More apps" }
        override fun onDraw(c: Canvas) {
            val g = width * 0.08f; val s = ((width - g) / 2f * 0.9f).toInt()
            l.forEachIndexed { i, e -> val x = (i % 2) * (width - g) / 2f + (i % 2) * g + ((width - g) / 2f - s) / 2; val y = (i / 2) * (height - g) / 2f + (i / 2) * g + ((height - g) / 2f - s) / 2
                c.drawBitmap(repo.icon(e, s), x, y, null) }
        }
    }

    private fun row(e: AppEntry) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(8), 0, Theme.dpi(8), 0); isClickable = true
        addView(ImageView(context).apply { setImageBitmap(repo.icon(e, Theme.dpi(40))) }, LinearLayout.LayoutParams(Theme.dpi(40), Theme.dpi(40)).apply { rightMargin = Theme.dpi(14) })
        addView(TextView(context).apply { Theme.style(this, p.text1, 16f); text = e.label }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(context).apply { Theme.style(this, p.text3, 13f); text = Library.name(context, Library.folderOf(context, e)) })
        setOnClickListener { launch(e, this) }; setOnLongClickListener { appMenu(e, this); true }
    }

    // Folder view ---------------------------------------------------------------------

    private fun folderApps(id: String): List<AppEntry> = when (id) {
        "_sugg" -> repo.recentApps(8); "_new" -> repo.recent()
        else -> apps().filter { Library.folderOf(context, it) == id }
    }
    private fun folderName(id: String) = when (id) { "_sugg" -> "Suggestions"; "_new" -> "Recently added"; else -> Library.name(context, id) }

    private fun showFolder(id: String, animate: Boolean) {
        openFolderId = id
        folderOverlay?.let { removeView(it) }
        val o = FrameLayout(context).apply { setBackgroundColor(Theme.withAlpha(p.bg, 0.94f)); isClickable = true; setOnClickListener { closeFolder(true) } }
        val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 32f); setPadding(Theme.dpi(16), Theme.dpi(20), Theme.dpi(16), Theme.dpi(16)); isClickable = true }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(8), 0, 0, Theme.dpi(12)) }
        head.addView(TextView(context).apply { Theme.style(this, p.text1, 24f, Type.semibold); text = folderName(id) }, LinearLayout.LayoutParams(0, -2, 1f))
        if (!id.startsWith("_")) {
            head.addView(smallBtn(Glyphs.EDIT, "Rename") { renameFolder(id) })
            head.addView(smallBtn(Glyphs.PLUS, "Add apps") { addApps(id) })
        }
        panel.addView(head)
        val l = folderApps(id)
        val cols = if (me.khanamir.lifeos.home.Metrics.landscape(context)) 7 else 4
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (l.isEmpty()) grid.addView(TextView(context).apply { Theme.style(this, p.text3, 15f); text = "No apps yet. Tap + to add some."; setPadding(Theme.dpi(8), Theme.dpi(16), 0, Theme.dpi(16)) })
        val counts = SignalService.counts()
        l.chunked(cols).forEach { ch ->
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            ch.forEach { e ->
                val cell = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; setPadding(0, Theme.dpi(6), 0, Theme.dpi(6)) }
                cell.addView(IconCell(e, counts[e.pkg] ?: 0).apply { isClickable = false; isLongClickable = false }, LinearLayout.LayoutParams(Theme.dpi(60), Theme.dpi(60)))
                cell.addView(TextView(context).apply { Theme.style(this, p.text1, 12f); text = e.label; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER; setPadding(Theme.dpi(2), Theme.dpi(4), Theme.dpi(2), 0) })
                cell.setOnClickListener { closeFolder(false); launch(e, cell) }
                cell.setOnLongClickListener { appMenu(e, cell); true }
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(cols - ch.size) { r.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(r)
        }
        panel.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(grid) }, LinearLayout.LayoutParams(-1, -2))
        o.addView(panel, LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(Theme.dpi(16), Theme.dpi(96), Theme.dpi(16), Theme.dpi(96)) })
        addView(o, LayoutParams(-1, -1)); folderOverlay = o
        if (animate) { panel.scaleX = 0.92f; panel.scaleY = 0.92f; o.alpha = 0f
            o.animate().alpha(1f).setDuration(Theme.FAST).start(); panel.animate().scaleX(1f).scaleY(1f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start() }
    }

    private fun closeFolder(animate: Boolean) {
        val o = folderOverlay ?: return; folderOverlay = null; openFolderId = null
        if (animate) o.animate().alpha(0f).setDuration(Theme.FAST).withEndAction { removeView(o) }.start() else removeView(o)
    }

    private fun smallBtn(g: String, desc: String, act: () -> Unit) = object : View(context) {
        init { isClickable = true; contentDescription = desc; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) { c.drawCircle(width / 2f, height / 2f, Theme.dp(20), Theme.fill(p.surface2)); Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(18), p.text1) }
    }.also { it.layoutParams = LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)) }

    // Editing ----------------------------------------------------------------------------

    private fun currentOrder() = Library.build(context, apps()).map { it.first.id }

    private fun folderMenu(f: Library.Folder, anchor: View) {
        if (f.id.startsWith("_")) return
        val pop = Popup(this)
        pop.row("Rename", Glyphs.EDIT) { renameFolder(f.id) }
        pop.row("Add apps", Glyphs.PLUS) { addApps(f.id) }
        pop.row("Move earlier", Glyphs.BACK) { Library.move(context, f.id, -1, currentOrder()); render() }
        pop.row("Move later", Glyphs.ARROW) { Library.move(context, f.id, 1, currentOrder()); render() }
        if (f.custom) pop.row("Delete folder", Glyphs.TRASH) { Library.delete(context, f.id); render(); Snack.show(this, "Folder deleted. Its apps went back to their automatic folders") }
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun appMenu(e: AppEntry, anchor: View) {
        val pop = Popup(this)
        pop.row("Move to folder", Glyphs.FOLDER) { pickFolder(e) }
        if (Library.folderOf(context, e) != Library.auto(e)) pop.row("Back to ${Library.name(context, Library.auto(e))}", Glyphs.REFRESH) { Library.assign(context, e, null); refresh() }
        pop.row("App info", Glyphs.INFO) { repo.openInfo(e) }
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun pickFolder(e: AppEntry) {
        val s = Sheet(this).title("Move ${e.label}", "Now in ${Library.name(context, Library.folderOf(context, e))}")
        val cur = Library.folderOf(context, e)
        Library.build(context, apps()).forEach { (f, _) -> s.item(f.name, checked = f.id == cur) { Library.assign(context, e, f.id); refresh(); Snack.show(this, "Moved to ${f.name}") } }
        s.item("New folder…", glyph = Glyphs.PLUS) { newFolder(e) }
        s.show()
    }

    private fun newFolder(withApp: AppEntry?) {
        Sheet(this).title("New folder", "For example Office, Daily, Dubai jobs").input("Folder name") { n ->
            if (n.isBlank()) return@input
            val id = Library.create(context, n)
            if (withApp != null) Library.assign(context, withApp, id)
            render(); if (withApp == null) addApps(id)
        }.show()
    }

    private fun renameFolder(id: String) {
        Sheet(this).title("Rename folder").input("Folder name", Library.name(context, id)) { n -> if (n.isNotBlank()) { Library.rename(context, id, n); refresh() } }.show()
    }

    private fun addApps(id: String) {
        val s = Sheet(this).title("Add to ${Library.name(context, id)}", "Tick apps to move them here")
        apps().forEach { e ->
            s.toggle(e.label, { Library.folderOf(context, e) == id }, {
                if (Library.folderOf(context, e) == id) Library.assign(context, e, if (Library.auto(e) == id) "other" else null) else Library.assign(context, e, id)
            }, repo.icon(e, Theme.dpi(28)))
        }
        s.onDismiss { refresh() }.button("Done", primary = true) { Sheet.back(this) }.show()
    }

    private fun options() {
        Sheet(this).title("App Library")
            .item("New folder", glyph = Glyphs.PLUS) { newFolder(null) }
            .item("Folder size", listOf("Compact, 4 across", "Medium, 3 across", "Large, 2 across")[prefs.librarySize.coerceIn(0, 2)], keepOpen = true) {
                val c = Sheet(this).title("Folder size")
                listOf("Compact, 4 across", "Medium, 3 across", "Large, 2 across").forEachIndexed { i, n -> c.item(n, checked = i == prefs.librarySize) { prefs.librarySize = i; render() } }
                c.show() }
            .item("Reset folders", "Undo renames, custom folders and moves", danger = true) { Library.resetAll(context); render() }
            .show()
    }
}
