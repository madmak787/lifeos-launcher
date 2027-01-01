package me.khanamir.lifeos.phone

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SectionIndexer
import android.widget.TextView
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg

/**
 * LIFE.OS Phone: favourites, recents, contacts and a keypad that finds people as you type (by name or number).
 * Works as Android's phone app once you make LIFE.OS the default; before that it can still place calls.
 */
class DialerActivity : Activity() {
    companion object {
        const val EXTRA_TAB = "tab"; const val EXTRA_CALL = "call"; const val EXTRA_ADD = "add"; const val EXTRA_KEY = "key"
        /**
         * Private key for "call this number now" requests. The dialer is open to other apps (it has to handle tel:
         * links), so a call is placed straight away only when the request carries this key, which only LIFE.OS's
         * own notifications have. Anything else just fills in the number for you to call yourself.
         */
        fun key(ctx: android.content.Context): String {
            val p = Prefs.get(ctx)
            return p.intentKey.ifEmpty { java.security.SecureRandom().let { r -> ByteArray(16).also { r.nextBytes(it) } }.joinToString("") { "%02x".format(it) }.also { p.intentKey = it } }
        }
        /** Intent for a notification's "Call back": places the call when tapped. */
        fun callIntent(ctx: android.content.Context, number: String) = Intent(ctx, DialerActivity::class.java).putExtra(EXTRA_CALL, number).putExtra(EXTRA_KEY, key(ctx))
        const val TAB_FAV = 0; const val TAB_RECENTS = 1; const val TAB_CONTACTS = 2; const val TAB_KEYPAD = 3
        private const val REQ_PERMS = 51; private const val REQ_ROLE = 52; private const val REQ_PHOTO = 53
        /** Bottom bar: calls (with the keypad) first, then contacts and favourites. */
        private val BAR = listOf(Triple(TAB_RECENTS, "Calls", PhoneGlyphs.RECENT), Triple(TAB_CONTACTS, "Contacts", PhoneGlyphs.PERSON), Triple(TAB_FAV, "Favourites", PhoneGlyphs.STAR))
    }

    private val p get() = Theme.p
    private val prefs by lazy { Prefs.get(this) }
    private val h = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var titleV: TextView; private lateinit var searchBox: EditText; private lateinit var banner: LinearLayout
    private lateinit var body: FrameLayout; private lateinit var tabBar: LinearLayout
    private val tabViews = arrayOfNulls<View>(3)
    private var tab = TAB_RECENTS
    private var addMode = false
    private var searching = false
    private var unseen = 0
    private var sims: List<Sims.Sim> = emptyList()
    private var filter = 0   // recents: 0 all, 1 missed, 2 contacts, 3 unknown, 4 to call back
    // Recents for a chosen date (or span), read from the whole call log, not only what recents holds.
    private var dateRange: CallHistory.Range? = null
    private var dateLog: List<PhoneBook.Entry> = emptyList()
    private var dateChip: TextView? = null
    private var searchToken = 0
    private var refreshChipsFn: () -> Unit = {}
    private var simFilter: String? = null
    private var tone: ToneGenerator? = null
    /** LIFE.OS's soft key taps (Settings → Sounds → Keypad sound); the classic beeps are the other choice. */
    private var soft: me.khanamir.lifeos.sound.Tones.Keypad? = null

    // Keypad state.
    private lateinit var numberV: TextView; private lateinit var keySuggest: ListView; private lateinit var saveLink: TextView
    private lateinit var dock: LinearLayout; private lateinit var keyFab: View; private lateinit var backV: View; private lateinit var chipsScroll: HorizontalScrollView
    private val keyAdapter = MatchAdapter()
    private lateinit var recentsList: ListView; private val recentsAdapter = LogAdapter()
    private lateinit var contactsList: ListView; private val contactsAdapter = PeopleAdapter()
    private lateinit var favBox: LinearLayout
    private lateinit var searchList: ListView; private val searchAdapter = MatchAdapter()

    private val observer = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { h.removeCallbacks(reload); h.postDelayed(reload, 400) } }
    private val reload = Runnable { load() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.statusBarColor = 0; window.navigationBarColor = 0
        if (!p.dark) Theme.lightBars(window, nav = true)
        tab = prefs.phoneTab.let { if (it == TAB_KEYPAD) TAB_RECENTS else it.coerceIn(0, 2) }
        sims = Sims.list(this)   // before building, so the SIM chips know both SIMs
        build()
        handle(intent)
        val miss = PhoneRole.missing(this)
        if (miss.isNotEmpty()) @Suppress("DEPRECATION") requestPermissions(miss.toTypedArray(), REQ_PERMS)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }

    private fun handle(i: Intent?) {
        i ?: return
        addMode = i.getBooleanExtra(EXTRA_ADD, false)
        val tel = if (i.action == Intent.ACTION_DIAL || i.action == Intent.ACTION_VIEW) i.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart else null
        when {
            i.getStringExtra(EXTRA_CALL) != null -> {
                val n = i.getStringExtra(EXTRA_CALL)!!; val ok = i.getStringExtra(EXTRA_KEY) == key(this)
                i.removeExtra(EXTRA_CALL); i.removeExtra(EXTRA_KEY); setTab(TAB_RECENTS)
                if (ok) h.post { Dial.call(this, root, n, PhoneBook.lookup(this, n)?.name) }
                else { setDock(true); numberV.text = n.filter { it.isDigit() || it in "+*#,;" }.take(40); onNumberChanged() }   // from another app: you press call
            }
            tel != null -> { setTab(TAB_RECENTS); setDock(true); numberV.text = tel; onNumberChanged() }
            i.action == Intent.ACTION_DIAL -> { setTab(TAB_RECENTS); setDock(true) }
            i.hasExtra(EXTRA_TAB) -> setTab(i.getIntExtra(EXTRA_TAB, TAB_RECENTS))
            else -> setTab(tab)
        }
        if (addMode) { setTab(TAB_RECENTS); setDock(true); numberV.text = ""; onNumberChanged() }
        searchBox.hint = if (addMode) "Add call: search, or dial below" else "Search contacts, numbers or a date"
    }

    override fun onResume() {
        super.onResume()
        sims = Sims.list(this)
        updateBanner()
        load()
        try { contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer) } catch (e: Exception) {}
        try { contentResolver.registerContentObserver(android.provider.ContactsContract.Contacts.CONTENT_URI, true, observer) } catch (e: Exception) {}
        if (tab == TAB_RECENTS) PhoneBook.markSeen(applicationContext)
        // Android's "Dial pad tones" switch turns keypad sounds off for both kinds.
        val on = try { Settings.System.getInt(contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1 } catch (e: Exception) { true }
        val useSoft = me.khanamir.lifeos.data.Prefs.get(this).keypadSound == "soft"
        tone = try { if (on && !useSoft) ToneGenerator(AudioManager.STREAM_DTMF, 70) else null } catch (e: Exception) { null }
        soft = try { if (on && useSoft) me.khanamir.lifeos.sound.Tones.Keypad(this) else null } catch (e: Exception) { null }
    }
    override fun onPause() {
        super.onPause()
        try { contentResolver.unregisterContentObserver(observer) } catch (e: Exception) {}
        try { tone?.release() } catch (e: Exception) {}; tone = null
        try { soft?.release() } catch (e: Exception) {}; soft = null
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        PhoneBook.forget(); sims = Sims.list(this); updateBanner(); load()
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ROLE) { updateBanner(); if (PhoneRole.isDefault(this)) Snack.show(root, "Life Call is your phone app now") }
        if (requestCode == REQ_PHOTO) {
            val (num, title) = photoFor ?: return; photoFor = null
            val uri = data?.data ?: return
            if (resultCode != RESULT_OK) return
            me.khanamir.lifeos.call.CallPhotos.io.execute {
                val ok = me.khanamir.lifeos.call.CallPhotos.save(this, num, uri)
                runOnUiThread { if (!isFinishing) { if (ok) Snack.show(root, "Photo set for $title", "Preview") { previewCall(num, title) } else Snack.show(root, "Couldn't use that picture") } }
            }
        }
    }

    private fun load() {
        PhoneBook.async({ PhoneBook.loadPeople(this); PhoneBook.loadLog(this); unseen = PhoneBook.unseenMissed(this) }) {
            if (isFinishing || isDestroyed) return@async
            if (dateRange != null) setDate(dateRange) else recentsAdapter.rebuild()
            contactsAdapter.rebuild(); buildFavourites()
            if (::numberV.isInitialized) onNumberChanged()
            if (searching) runSearch(searchBox.text.toString())
            for (k in 0 until tabBar.childCount) tabBar.getChildAt(k).invalidate()
        }
    }

    // Layout --------------------------------------------------------------------------------------------
    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        // Header: search is always there, so finding anyone is one tap from the first screen.
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(8), Theme.dpi(8), Theme.dpi(8)) }
        val field = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = me.khanamir.lifeos.theme.Skin.field(24f); setPadding(Theme.dpi(12), 0, Theme.dpi(4), 0) }
        field.addView(object : View(this) { override fun onDraw(c: Canvas) { Glyphs.draw(c, Glyphs.SEARCH, width / 2f, height / 2f, Theme.dp(20), p.text2) } }, LinearLayout.LayoutParams(Theme.dpi(28), Theme.dpi(28)))
        titleV = TextView(this)   // kept for older call sites; the search box is the title now
        searchBox = EditText(this).apply {
            Theme.style(this, p.text1, 16f); hint = "Search contacts, numbers or a date"; setHintTextColor(p.text3); background = null
            setPadding(Theme.dpi(8), 0, Theme.dpi(8), 0); setSingleLine(); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) { val q = s?.toString().orEmpty(); showSearch(q.isNotBlank()); runSearch(q) }; override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} })
        }
        field.addView(searchBox, LinearLayout.LayoutParams(0, Theme.dpi(48), 1f))
        field.addView(GlyphButton(this, Glyphs.CLOSE, p.text2).apply { contentDescription = "Clear"; setOnClickListener { searchBox.setText(""); getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(searchBox.windowToken, 0) } }, LinearLayout.LayoutParams(Theme.dpi(40), Theme.dpi(40)))
        head.addView(field, LinearLayout.LayoutParams(0, Theme.dpi(48), 1f))
        head.addView(GlyphButton(this, Glyphs.MORE, p.text1).apply { contentDescription = "More"; setOnClickListener { menu() } }, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)).apply { leftMargin = Theme.dpi(4) })
        col.addView(head, LinearLayout.LayoutParams(-1, -2))
        banner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(banner, LinearLayout.LayoutParams(-1, -2))
        body = FrameLayout(this)
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(p.surface) }
        BAR.forEach { (id, label, glyph) -> tabBar.addView(TabItem(this, id, label, glyph), LinearLayout.LayoutParams(0, Theme.dpi(64), 1f)) }
        col.addView(tabBar, LinearLayout.LayoutParams(-1, -2))
        // Search results sit over everything while you type in the search box.
        searchList = list().apply { adapter = searchAdapter; visibility = View.GONE; setBackgroundColor(p.bg) }
        body.addView(searchList, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins ->
            val (t, b) = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { it.top to it.bottom } else @Suppress("DEPRECATION") (ins.systemWindowInsetTop to ins.systemWindowInsetBottom)
            col.setPadding(0, t, 0, 0); tabBar.setPadding(0, 0, 0, b); ins
        }
        setContentView(root)
    }

    private fun list() = ListView(this).apply {
        divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; clipToPadding = false
        setPadding(0, 0, 0, Theme.dpi(12)); overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
    }

    private fun setTab(t: Int) {
        val target = if (t == TAB_KEYPAD) TAB_RECENTS else t.coerceIn(0, 2)
        if (searching) searchBox.setText("")
        tab = target; if (!addMode) prefs.phoneTab = tab
        for (i in 0..2) {
            if (i == tab && tabViews[i] == null) tabViews[i] = makeTab(i).also { body.addView(it, 0, FrameLayout.LayoutParams(-1, -1)) }
            tabViews[i]?.visibility = if (i == tab) View.VISIBLE else View.GONE
        }
        if (t == TAB_KEYPAD) setDock(true)
        for (i in 0 until tabBar.childCount) tabBar.getChildAt(i).invalidate()
        if (tab == TAB_RECENTS && unseen > 0) { unseen = 0; PhoneBook.markSeen(applicationContext) }
    }

    private fun makeTab(i: Int): View = when (i) {
        TAB_FAV -> ScrollView(this).apply { isVerticalScrollBarEnabled = false; favBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(4), Theme.dpi(16), Theme.dpi(24)) }; addView(favBox) }.also { buildFavourites() }
        TAB_CONTACTS -> list().apply { contactsList = this; adapter = contactsAdapter; isFastScrollEnabled = true; isFastScrollAlwaysVisible = false }
        else -> homeTab()
    }

    /**
     * The first screen: your calls, with the keypad docked under them. Typing on the keypad turns the list into
     * matches (names by T9, numbers by digits). Scrolling the calls folds the keypad away; the round keypad button
     * brings it back.
     */
    private fun homeTab(): View {
        val home = FrameLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        home.addView(col, FrameLayout.LayoutParams(-1, -1))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Theme.dpi(16), 0, Theme.dpi(16), Theme.dpi(6)) }
        val ids = listOf(0 to "All", 1 to "Missed", 4 to "To call back", 2 to "Contacts", 3 to "Unknown")
        fun paint(v: TextView, on: Boolean) { v.setTextColor(if (on) p.onAccent else p.text1); v.background = roundBg(if (on) p.accent else p.surface2, 18f) }
        fun refreshChips() {
            ids.forEachIndexed { k, (id, _) -> paint(chips.getChildAt(k) as TextView, id == filter) }
            dateChip?.let { d -> val r = dateRange; d.text = if (r == null) "Date" else r.label + "  \u00D7"; paint(d, r != null) }
        }
        ids.forEach { (id, n) ->
            chips.addView(TextView(this).apply { Theme.style(this, p.text1, 14f, Type.medium); text = n; gravity = Gravity.CENTER; setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0)
                setOnClickListener { filter = id; refreshChips(); recentsAdapter.rebuild() } }, LinearLayout.LayoutParams(-2, Theme.dpi(34)).apply { rightMargin = Theme.dpi(8) })
        }
        dateChip = TextView(this).apply { Theme.style(this, p.text1, 14f, Type.medium); gravity = Gravity.CENTER; setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0)
            setOnClickListener { if (dateRange != null) { setDate(null); refreshChips() } else dateSheet { refreshChips() } } }
        chips.addView(dateChip, LinearLayout.LayoutParams(-2, Theme.dpi(34)))
        // Dual SIM: show only one SIM's calls.
        val simChips = ArrayList<Pair<String, TextView>>()
        if (sims.size > 1) sims.mapNotNull { Sims.tag(this, it.handle.id, sims) }.distinct().forEach { lbl ->
            val v = TextView(this).apply { Theme.style(this, p.text1, 14f, Type.medium); text = lbl; gravity = Gravity.CENTER; setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0)
                setOnClickListener { simFilter = if (simFilter == lbl) null else lbl; simChips.forEach { (l, c) -> paint(c, l == simFilter) }; recentsAdapter.rebuild() } }
            simChips.add(lbl to v); paint(v, false)
            chips.addView(v, LinearLayout.LayoutParams(-2, Theme.dpi(34)).apply { leftMargin = Theme.dpi(8) })
        }
        refreshChipsFn = ::refreshChips
        refreshChips()
        chipsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
        col.addView(chipsScroll)
        val host = FrameLayout(this)
        recentsList = list().apply {
            adapter = recentsAdapter
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView, state: Int) { if (state == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL && numberV.text.isEmpty() && dockOpen) setDock(false) }
                override fun onScroll(v: AbsListView, first: Int, visible: Int, total: Int) {}
            })
        }
        keySuggest = list().apply { adapter = keyAdapter; visibility = View.GONE }
        host.addView(recentsList, FrameLayout.LayoutParams(-1, -1)); host.addView(keySuggest, FrameLayout.LayoutParams(-1, -1))
        col.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))
        dock = buildDock()
        col.addView(dock, LinearLayout.LayoutParams(-1, -2))
        keyFab = object : View(this) {
            private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
            init { isClickable = true; contentDescription = "Keypad"; elevation = Theme.dp(6); setOnClickListener { setDock(true) } }
            override fun onDraw(c: Canvas) { pt.color = p.accent; c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, pt); PhoneGlyphs.draw(c, PhoneGlyphs.KEYPAD, width / 2f, height / 2f, Theme.dp(26), p.onAccent) }
        }
        home.addView(keyFab, FrameLayout.LayoutParams(Theme.dpi(60), Theme.dpi(60), Gravity.BOTTOM or Gravity.END).apply { rightMargin = Theme.dpi(20); bottomMargin = Theme.dpi(20) })
        setDock(prefs.phoneKeypadOpen || addMode)
        return home
    }

    private fun buildDock(): LinearLayout {
        val d = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; elevation = Theme.dp(8)
            background = android.graphics.drawable.GradientDrawable().apply { setColor(p.surface); val r = Theme.r(24f); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
            setPadding(Theme.dpi(16), Theme.dpi(6), Theme.dpi(16), Theme.dpi(6))
        }
        // Number line with delete.
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        numberV = object : TextView(this) {
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, after: Int) { super.onTextChanged(text, start, before, after); val n = text?.length ?: 0; textSize = when { n == 0 -> 15f; n > 18 -> 20f; n > 14 -> 24f; n > 11 -> 28f; else -> 30f } }
        }.apply {
            Theme.style(this, p.text1, 15f); gravity = Gravity.CENTER; setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.START; fontFeatureSettings = "tnum"; letterSpacing = 0.02f
            hint = "Dial a number, or a name by its letters"; setHintTextColor(p.text3)
            setOnLongClickListener { paste(); true }
        }
        line.addView(View(this), LinearLayout.LayoutParams(Theme.dpi(48), 1))
        line.addView(numberV, LinearLayout.LayoutParams(0, Theme.dpi(52), 1f))
        backV = object : View(this) {
            init {
                isClickable = true; contentDescription = "Delete"
                setOnClickListener { val t = numberV.text; if (t.isNotEmpty()) { numberV.text = t.subSequence(0, t.length - 1); onNumberChanged() } }
                setOnLongClickListener { numberV.text = ""; onNumberChanged(); true }
            }
            override fun onDraw(c: Canvas) { if (numberV.text.isNotEmpty()) PhoneGlyphs.draw(c, PhoneGlyphs.BACKSPACE, width / 2f, height / 2f, Theme.dp(24), p.text2) }
        }
        line.addView(backV, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        d.addView(line)
        saveLink = TextView(this).apply { Theme.style(this, p.accent, 14f, Type.medium); gravity = Gravity.CENTER; text = "Add to contacts"; visibility = View.GONE; setPadding(0, 0, 0, Theme.dpi(4)); setOnClickListener { Dial.addContact(this@DialerActivity, numberV.text.toString()) } }
        d.addView(saveLink, LinearLayout.LayoutParams(-1, -2))
        d.addView(KeypadView(this, onDark = p.dark, onKey = { k -> numberV.append(k.toString()); beep(k); onNumberChanged() }, onLong = { k -> longKey(k) }),
            LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.29f).toInt().coerceIn(Theme.dpi(216), Theme.dpi(296))).apply { leftMargin = Theme.dpi(20); rightMargin = Theme.dpi(20) })
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(object : View(this) {   // fold the keypad away
            init { isClickable = true; contentDescription = "Hide keypad"; setOnClickListener { setDock(false) } }
            override fun onDraw(c: Canvas) { c.save(); c.rotate(90f, width / 2f, height / 2f); Glyphs.draw(c, Glyphs.CHEVRON, width / 2f, height / 2f, Theme.dp(24), p.text2); c.restore() }
        }, LinearLayout.LayoutParams(0, Theme.dpi(60), 1f))
        bottom.addView(object : View(this) {
            private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF22C55E.toInt() }
            init { isClickable = true; contentDescription = "Call"; setOnClickListener { callTyped() } }
            override fun onDraw(c: Canvas) { val r = minOf(width, height) / 2f; pt.alpha = if (isPressed) 210 else 255; c.drawCircle(width / 2f, height / 2f, r, pt); PhoneGlyphs.draw(c, PhoneGlyphs.CALL, width / 2f, height / 2f, r * 0.95f, Color.WHITE, fill = true) }
            override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
        }, LinearLayout.LayoutParams(Theme.dpi(64), Theme.dpi(64)))
        bottom.addView(object : View(this) {   // SIM picker when you have two
            init { isClickable = true; setOnClickListener { if (sims.size > 1 && numberV.text.isNotEmpty()) Dial.call(this@DialerActivity, root, numberV.text.toString(), forceAsk = true) } }
            override fun onDraw(c: Canvas) { if (sims.size > 1) { val tp = Theme.text(p.text2, 12f, Type.medium).apply { textAlign = Paint.Align.CENTER }; c.drawText("Choose", width / 2f, height / 2f - Theme.dp(2), tp); c.drawText("SIM", width / 2f, height / 2f + Theme.dp(13), tp) } }
        }, LinearLayout.LayoutParams(0, Theme.dpi(60), 1f))
        d.addView(bottom, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(2) })
        return d
    }

    private var dockOpen = true
    private fun setDock(open: Boolean) {
        if (!::dock.isInitialized) return
        dockOpen = open
        dock.visibility = if (open) View.VISIBLE else View.GONE
        keyFab.visibility = if (open) View.GONE else View.VISIBLE
        if (!addMode) prefs.phoneKeypadOpen = open
    }

    private fun showSearch(on: Boolean) {
        searching = on
        searchList.visibility = if (on) View.VISIBLE else View.GONE
        if (on) searchList.bringToFront()
    }
    @Suppress("unused") private fun toggleSearch(on: Boolean) { if (!on) searchBox.setText("") else { searchBox.requestFocus(); getSystemService(InputMethodManager::class.java)?.showSoftInput(searchBox, 0) } }

    private fun runSearch(q: String) {
        val t = q.trim()
        val token = ++searchToken
        // A date ("23 dec", "23/12", "yesterday", "monday"): that day's calls, newest first.
        CallHistory.parseDate(t)?.let { r ->
            var found: List<PhoneBook.Entry> = emptyList()
            PhoneBook.async({ found = PhoneBook.logBetween(this, r.from, r.to) }) {
                if (token != searchToken || isFinishing) return@async
                val head = Match(if (found.isEmpty()) "No calls on ${r.label}" else "${r.label}: ${found.sumOf { it.ids.size }} calls", "",
                    if (found.isEmpty()) "Try another date, like 23 dec, 23/12 or monday" else "Show them in Recents", null, null, plain = true,
                    action = if (found.isEmpty()) null else ({ searchBox.setText(""); setTab(TAB_RECENTS); setDate(r) }))
                searchAdapter.set(listOf(head) + found.take(200).map { e ->
                    Match(e.name ?: e.number.ifBlank { "Private number" }, e.number, callLine(e.type, e.date, e.duration, e.ids.size), e.photo, null, plain = true)
                }, null)
            }
            return
        }
        val digitsOnly = t.isNotEmpty() && t.all { it.isDigit() || it in "+ -()" }
        val people = if (t.isEmpty()) emptyList() else PhoneBook.search(t, false).map { Match(it.first.name, it.second.number, it.second.label, it.first.photo, it.first) }
        val qd = t.filter { it.isDigit() }
        val numbers = if (qd.length >= 3) PhoneBook.log.filter { it.number.filter { c -> c.isDigit() }.contains(qd) }.distinctBy { it.key }.take(15)
            .filter { e -> people.none { CallLooks.key(it.number) == e.key } }.map { e -> Match(e.name ?: e.number, e.number, "Recent · " + When.short(e.date), e.photo, null) } else emptyList()
        searchAdapter.set(people + numbers, if (digitsOnly && qd.length >= 3) t else null)
    }

    private fun updateBanner() {
        banner.removeAllViews()
        val miss = PhoneRole.missing(this).filter { it != Manifest.permission.POST_NOTIFICATIONS }
        if (miss.isNotEmpty()) banner.addView(card("Allow phone, contacts and call history", "Needed to show your calls and contacts and to place calls. Nothing leaves your phone.", "Allow") {
            @Suppress("DEPRECATION") requestPermissions(PhoneRole.missing(this).toTypedArray(), REQ_PERMS)
            h.postDelayed({ if (PhoneRole.missing(this).isNotEmpty()) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }, 1500) })
        else if (!PhoneRole.isDefault(this) && PhoneRole.available(this) && !prefs.phoneBannerHidden) banner.addView(card("Make Life Call your phone app", "Calls then ring on the LIFE.OS call screen with your clips, blocking and notes. Switch back any time.", "Set as default", dismiss = { prefs.phoneBannerHidden = true; updateBanner() }) {
            if (!PhoneRole.ask(this, REQ_ROLE)) startActivity(PhoneRole.defaultsScreen(this)) })
    }

    private fun card(t: String, d: String, action: String, dismiss: (() -> Unit)? = null, go: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = roundBg(p.surface2, 20f); setPadding(Theme.dpi(18), Theme.dpi(14), Theme.dpi(18), Theme.dpi(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Theme.dpi(16); rightMargin = Theme.dpi(16); bottomMargin = Theme.dpi(8) }
        addView(TextView(context).apply { Theme.style(this, p.text1, 16f, Type.medium); text = t })
        addView(TextView(context).apply { Theme.style(this, p.text2, 13f); text = d; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(4), 0, Theme.dpi(10)) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END
            if (dismiss != null) addView(TextView(context).apply { Theme.style(this, p.text2, 14f, Type.medium); text = "Not now"; gravity = Gravity.CENTER; setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); setOnClickListener { dismiss() } }, LinearLayout.LayoutParams(-2, Theme.dpi(40)))
            addView(TextView(context).apply { Theme.style(this, p.onAccent, 14f, Type.medium); text = action; gravity = Gravity.CENTER; setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0); background = roundBg(p.accent, 20f); setOnClickListener { go() } }, LinearLayout.LayoutParams(-2, Theme.dpi(40)).apply { leftMargin = Theme.dpi(8) })
        })
    }

    private fun menu() {
        val s = Sheet(root).title("Life Call")
        s.item(if (PhoneRole.isDefault(this)) "Life Call is your phone app" else "Make Life Call your phone app", if (PhoneRole.isDefault(this)) "Tap to choose another" else "Calls ring on the LIFE.OS call screen", checked = PhoneRole.isDefault(this)) {
            if (PhoneRole.isDefault(this) || !PhoneRole.ask(this, REQ_ROLE)) startActivity(PhoneRole.defaultsScreen(this)) }
        val views = listOf("By day", "By person", "Every call")
        s.item("Group recents", views[prefs.recentsView.coerceIn(0, 2)], glyph = Glyphs.LIST) {
            Sheet(root).title("Group recents", "How calls are shown. Tap a row any time for that number's full history.").apply {
                item("By day", "Calls in a row from the same number on one day are one row", checked = prefs.recentsView == 0) { prefs.recentsView = 0; recentsAdapter.rebuild() }
                item("By person", "One row per person each day, newest first, with that day's count, missed calls and talk time", checked = prefs.recentsView == 1) { prefs.recentsView = 1; recentsAdapter.rebuild() }
                item("Every call", "Each call on its own row, with its length", checked = prefs.recentsView == 2) { prefs.recentsView = 2; recentsAdapter.rebuild() }
            }.show()
        }
        s.item("Keypad when Life Call opens", if (prefs.phoneKeypadOpen) "Open" else "Folded", glyph = Glyphs.GRID) { setDock(!prefs.phoneKeypadOpen) }
        s.item("Blocked numbers", if (Blocks.can(this)) "${Blocks.list(this).size}" else "When Life Call is your phone app", glyph = Glyphs.LOCK) { if (Blocks.can(this)) blockedSheet(root) { load() } else Snack.show(root, "Make Life Call your phone app to manage blocked numbers") }
        s.item("Phone settings", "SIM, spam, call screen, quick replies", glyph = Glyphs.GEAR) {
            startActivity(Intent(this, me.khanamir.lifeos.SettingsActivity::class.java).putExtra("section", "phone")) }
        s.item("Create contact", glyph = Glyphs.PLUS) { Dial.newContact(this) }
        if (PhoneRole.has(this, Manifest.permission.WRITE_CALL_LOG)) s.item("Clear call history", danger = true) {
            Sheet(root).title("Clear all call history?", "Removes every call from your recents. This can't be undone.")
                .hold("Hold to clear") { PhoneBook.async({ PhoneBook.clearLog(this) }) { load() } }.button("Cancel") { Sheet.back(root) }.show() }
        s.show()
    }

    private fun beep(k: Char) {
        soft?.let { it.play(k); return }
        val t = tone ?: return
        val id = when (k) { in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (k - '0'); '*' -> ToneGenerator.TONE_DTMF_S; '#' -> ToneGenerator.TONE_DTMF_P; else -> return }
        try { t.startTone(id, 120) } catch (e: Exception) {}
    }

    /** Typing on the keypad: the calls list becomes matches; clearing brings your calls back. */
    private fun onNumberChanged() {
        if (!::numberV.isInitialized) return
        val t = numberV.text.toString()
        backV.invalidate()
        val qd = t.filter { it.isDigit() }
        if (t.isEmpty()) {
            keySuggest.visibility = View.GONE; recentsList.visibility = View.VISIBLE; chipsScroll.visibility = View.VISIBLE; saveLink.visibility = View.GONE
            keyAdapter.set(emptyList(), null); return
        }
        val people = if (qd.isEmpty()) emptyList() else PhoneBook.search(qd, true).map { Match(it.first.name, it.second.number, it.second.label, it.first.photo, it.first) }
        val nums = if (qd.length >= 3) PhoneBook.log.filter { e -> e.number.filter { it.isDigit() }.contains(qd) && people.none { CallLooks.key(it.number) == e.key } }.distinctBy { it.key }.take(6)
            .map { Match(it.name ?: it.number, it.number, "Recent · " + When.short(it.date), it.photo, null) } else emptyList()
        keyAdapter.set(people.take(30) + nums, if (qd.length >= 3 && people.isEmpty() && nums.isEmpty()) t else null)
        keySuggest.visibility = View.VISIBLE; recentsList.visibility = View.GONE; chipsScroll.visibility = View.GONE
        saveLink.visibility = if (qd.length >= 3 && PhoneBook.lookup(this, t) == null) View.VISIBLE else View.GONE
    }

    private fun longKey(k: Char): Boolean {
        when (k) {
            '0' -> { val t = numberV.text; numberV.text = (if (t.endsWith("0")) t.subSequence(0, t.length - 1) else t).toString() + "+"; onNumberChanged(); return true }
            '1' -> if (numberV.text.length <= 1) { numberV.text = ""; Dial.place(this, "voicemail", null); return true }
            in '2'..'9' -> if (numberV.text.length <= 1) {
                val d = k - '0'
                val sd = SpeedDial.get(this, d)
                numberV.text = ""; onNumberChanged()
                if (sd != null) Dial.call(this, root, sd.second, sd.first) else speedDialSheet(d)
                return true
            }
            '*' -> { val t = numberV.text; numberV.text = (if (t.endsWith("*")) t.subSequence(0, t.length - 1) else t).toString() + ","; onNumberChanged(); return true }   // pause
            '#' -> { val t = numberV.text; numberV.text = (if (t.endsWith("#")) t.subSequence(0, t.length - 1) else t).toString() + ";"; onNumberChanged(); return true }   // wait
        }
        return false
    }

    private fun paste() {
        val clip = try { getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() } catch (e: Exception) { null }
        val n = clip?.filter { it.isDigit() || it in "+*#,;" }.orEmpty()
        if (n.isNotEmpty()) { numberV.text = n; onNumberChanged() } else Snack.show(root, "No number to paste")
    }

    private fun callTyped() {
        val t = numberV.text.toString()
        if (t.isEmpty()) {   // empty: brings back the last number you called
            PhoneBook.log.firstOrNull { it.type == CallLog.Calls.OUTGOING_TYPE }?.let { numberV.text = it.number; onNumberChanged() }
            return
        }
        Dial.call(this, root, t, PhoneBook.lookup(this, t)?.name)
        if (addMode) h.postDelayed({ finish() }, 600) else h.postDelayed({ numberV.text = ""; onNumberChanged() }, 800)
    }

    private fun speedDialSheet(d: Int) {
        val s = Sheet(root).title("Speed dial $d", "Long-press $d on the keypad to call")
        SpeedDial.get(this, d)?.let { s.item("Remove ${it.first.ifBlank { it.second }}", danger = true) { SpeedDial.set(this, d, null, null) } }
        PhoneBook.people.filter { it.starred }.take(12).forEach { pp -> pp.numbers.firstOrNull()?.let { n -> s.item(pp.name, n.number) { SpeedDial.set(this, d, pp.name, n.number); Snack.show(root, "Long-press $d to call ${pp.name}") } } }
        s.item("Enter a number", glyph = Glyphs.EDIT) { Sheet(root).title("Speed dial $d").input("Phone number", numeric = true) { n -> if (n.isNotBlank()) SpeedDial.set(this, d, PhoneBook.lookup(this, n)?.name ?: "", n) }.show() }
        s.item("Pick from all contacts", glyph = Glyphs.SEARCH) { pickPerson("Speed dial $d") { pp, n -> SpeedDial.set(this, d, pp.name, n.number) } }
        s.show()
    }

    private fun pickPerson(title: String, done: (PhoneBook.Person, PhoneBook.Num) -> Unit) {
        val s = Sheet(root).title(title)
        PhoneBook.people.take(400).forEach { pp -> pp.numbers.forEach { n -> s.item(pp.name, n.label + " · " + n.number) { done(pp, n) } } }
        s.show()
    }

    // Favourites ----------------------------------------------------------------------------------------
    private fun buildFavourites() {
        if (!::favBox.isInitialized) return
        favBox.removeAllViews()
        val stars = PhoneBook.people.filter { it.starred }
        if (stars.isEmpty()) favBox.addView(TextView(this).apply { Theme.style(this, p.text2, 14f); text = "Star people in their details to keep them here. Long-press 2–9 on the keypad for speed dial."; setLineSpacing(Theme.dp(3), 1f); setPadding(Theme.dpi(4), Theme.dpi(12), Theme.dpi(4), Theme.dpi(12)) })
        stars.chunked(3).forEach { rowPeople ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowPeople.forEach { pp ->
                row.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, Theme.dpi(12), 0, Theme.dpi(8)); isClickable = true
                    background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(p.surface3), null, roundBg(Color.WHITE, 20f))
                    addView(Avatar(context).apply { set(pp.name, pp.photo) }, LinearLayout.LayoutParams(Theme.dpi(68), Theme.dpi(68)))
                    addView(TextView(context).apply { Theme.style(this, p.text1, 14f); text = pp.name; gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(Theme.dpi(4), Theme.dpi(8), Theme.dpi(4), 0) })
                    addView(TextView(context).apply { Theme.style(this, p.text3, 12f); text = pp.numbers.firstOrNull()?.label ?: ""; gravity = Gravity.CENTER })
                    setOnClickListener { pp.numbers.firstOrNull()?.let { Dial.call(this@DialerActivity, root, it.number, pp.name) } }
                    setOnLongClickListener { personSheet(pp); true }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(3 - rowPeople.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            favBox.addView(row)
        }
        // Who you call most (last 30 days), apart from favourites.
        val since = System.currentTimeMillis() - 30L * 86_400_000
        val freq = PhoneBook.log.filter { it.date > since && it.key.isNotEmpty() && it.type != CallLog.Calls.BLOCKED_TYPE }.groupBy { it.key }
            .map { (_, l) -> l.first() to l.sumOf { it.types.size } }.filter { (e, _) -> stars.none { s -> s.numbers.any { it.key == e.key } } }
            .sortedByDescending { it.second }.take(8)
        if (freq.isNotEmpty()) {
            favBox.addView(TextView(this).apply { Theme.style(this, p.text3, 13f, Type.medium); text = "Frequent"; setPadding(Theme.dpi(4), Theme.dpi(20), 0, Theme.dpi(4)) })
            freq.forEach { (e, n) -> favBox.addView(RowView(this).apply { bindSimple(e.name ?: e.number, "$n calls · " + (e.label ?: e.number), e.photo, e.name != null) { Dial.call(this@DialerActivity, root, e.number, e.name) }
                setOnClickListener { numberSheet(e.number, e.name, e) } }, LinearLayout.LayoutParams(-1, Theme.dpi(72))) }
        }
        favBox.addView(TextView(this).apply { Theme.style(this, p.text3, 13f, Type.medium); text = "Speed dial"; setPadding(Theme.dpi(4), Theme.dpi(20), 0, Theme.dpi(4)) })
        val set = (2..9).mapNotNull { d -> SpeedDial.get(this, d)?.let { d to it } }
        set.forEach { (d, sd) -> favBox.addView(RowView(this).apply { bindSimple("$d · " + sd.first.ifBlank { sd.second }, sd.second, null, sd.first.isNotBlank()) { Dial.call(this@DialerActivity, root, sd.second, sd.first) }; setOnClickListener { speedDialSheet(d) } }, LinearLayout.LayoutParams(-1, Theme.dpi(72))) }
        favBox.addView(TextView(this).apply { Theme.style(this, p.accent, 15f, Type.medium); text = "Set up speed dial"; setPadding(Theme.dpi(4), Theme.dpi(12), 0, Theme.dpi(12))
            setOnClickListener { val s = Sheet(root).title("Speed dial", "Long-press a key on the keypad to call"); (2..9).forEach { d -> s.item("Key $d", SpeedDial.get(this@DialerActivity, d)?.let { it.first.ifBlank { it.second } } ?: "Not set") { speedDialSheet(d) } }; s.show() } })
    }

    // Detail sheets -------------------------------------------------------------------------------------
    private fun personSheet(pp: PhoneBook.Person) {
        val s = Sheet(root).title(pp.name, pp.numbers.joinToString(" · ") { it.label })
        pp.numbers.forEach { n -> s.item("Call ${n.label.lowercase()}", n.number, glyph = Glyphs.ARROW) { Dial.call(this, root, n.number, pp.name) } }
        val main = pp.numbers.firstOrNull()
        if (main != null) commonItems(s, main.number, pp.name, null)
        s.item(if (pp.starred) "Remove from favourites" else "Add to favourites", glyph = Glyphs.STAR) {
            if (!PhoneRole.has(this, Manifest.permission.WRITE_CONTACTS)) { @Suppress("DEPRECATION") requestPermissions(arrayOf(Manifest.permission.WRITE_CONTACTS), REQ_PERMS); return@item }
            PhoneBook.async({ PhoneBook.star(this, pp.id, !pp.starred) }) { load() } }
        s.item("Open in Contacts", "Edit, share or delete", glyph = Glyphs.EDIT) { Dial.openContact(this, pp.id, pp.lookup) }
        s.show()
    }

    private fun numberSheet(number: String, name: String?, entry: PhoneBook.Entry?) {
        val who = PhoneBook.lookup(this, number)
        val title = name ?: who?.name ?: number.ifBlank { "Private number" }
        val sub = listOfNotNull(if (title != number) number else null, who?.label, if (Rules.isPromo(number)) "140 series · promotional" else null).joinToString(" · ")
        val s = Sheet(root).title(title, sub.ifEmpty { null })
        if (number.isBlank()) { s.note("The caller hid their number."); s.show(); return }
        s.item("Call", sims.takeIf { it.size > 1 }?.let { SimMemory.get(this, number)?.let { id -> it.firstOrNull { s2 -> s2.handle.id == id }?.label?.substringBefore(" ·") } ?: "Choose SIM" }, glyph = Glyphs.ARROW) { Dial.call(this, root, number, title) }
        if (sims.size > 1) s.item("Call with the other SIM", glyph = Glyphs.ARROW) { Dial.call(this, root, number, title, forceAsk = true) }
        commonItems(s, number, title, who)
        if (who != null) s.item("Open in Contacts", glyph = Glyphs.EDIT) { Dial.openContact(this, who.id, who.lookup) } else s.item("Add to contacts", glyph = Glyphs.PLUS) { Dial.addContact(this, number) }
        if (entry != null && PhoneRole.has(this, Manifest.permission.WRITE_CALL_LOG)) s.item(if (entry.ids.size > 1) "Delete these ${entry.ids.size} calls" else "Delete from recents", danger = true) {
            PhoneBook.async({ PhoneBook.deleteLog(this, entry.ids) }) { load() } }
        // History is read in the background (it can be thousands of calls) and filled in when ready.
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        s.custom(box)
        s.show()
        var hist: List<CallHistory.Call> = emptyList()
        PhoneBook.async({ hist = PhoneBook.history(this, number) }) { if (!isFinishing) fillHistory(box, hist, title, number) }
    }

    /**
     * A number's history: a summary, then every call by day with the time since the call before it, and for missed
     * calls how long until it was returned. The first 15 show; the rest on request.
     */
    private fun fillHistory(box: LinearLayout, hist: List<CallHistory.Call>, title: String, number: String) {
        box.removeAllViews()
        val sum = CallHistory.summary(hist) ?: return
        fun text(t: CharSequence, size: Float, color: Int, top: Int = 0, face: android.graphics.Typeface = Type.regular) = TextView(this).apply {
            Theme.style(this, color, size, face); text = t; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(top), 0, 0)
        }.also { box.addView(it) }
        text("History", 13f, p.text3, 20, Type.medium)
        val since = java.text.SimpleDateFormat(if (System.currentTimeMillis() - sum.first > 300 * 86_400_000L) "d MMM yyyy" else "d MMM", java.util.Locale.getDefault()).format(sum.first)
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface2, 16f); setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), Theme.dpi(14)) }
        box.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(8) })
        fun line(t: String, c: Int = p.text2, big: Boolean = false) = card.addView(TextView(this).apply { Theme.style(this, c, if (big) 16f else 13f, if (big) Type.medium else Type.regular); text = t; setPadding(0, Theme.dpi(if (big) 0 else 4), 0, 0) })
        line("${sum.total} call" + (if (sum.total > 1) "s" else "") + " since $since", p.text1, big = true)
        line(listOfNotNull(if (sum.incoming > 0) "${sum.incoming} in" else null, if (sum.outgoing > 0) "${sum.outgoing} out" else null, if (sum.missed > 0) "${sum.missed} missed" else null).joinToString(" · "))
        if (sum.talk > 0) line("Talked " + When.duration(sum.talk) + (if (sum.total > 1) " · longest " + When.duration(sum.longest) + " · average " + When.duration(sum.average) else ""))
        val rhythm = listOfNotNull(sum.usualGap?.let { "usually every " + CallHistory.gap(it) }, sum.usualTime?.let { "mostly $it" }).joinToString(" · ")
        if (rhythm.isNotEmpty()) line(rhythm.replaceFirstChar { it.uppercase() })
        line("Last call " + CallHistory.gap(System.currentTimeMillis() - sum.last) + " ago")
        if (sum.unreturned > 0) line("${sum.unreturned} missed call" + (if (sum.unreturned > 1) "s" else "") + " not returned yet", p.accent)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(list)
        fun rows(n: Int) {
            list.removeAllViews()
            var lastDay = ""
            hist.take(n).forEachIndexed { i, c ->
                val d = CallHistory.dayLabel(c.date)
                if (d != lastDay) { list.addView(TextView(this).apply { Theme.style(this, p.text3, 13f, Type.medium); text = d; setPadding(0, Theme.dpi(16), 0, Theme.dpi(2)) }); lastDay = d }
                val missed = CallHistory.isMissed(c)
                list.addView(TextView(this).apply { Theme.style(this, if (missed) p.accent else p.text1, 15f); text = callLine(c.type, c.date, c.duration); setPadding(0, Theme.dpi(8), 0, 0) })
                // Time since the call before it, and whether a missed call was returned.
                val notes = ArrayList<String>()
                hist.getOrNull(i + 1)?.let { prev -> notes.add(CallHistory.gap(c.date - prev.date) + " after the previous call") }
                if (missed) notes.add(CallHistory.returnedAfter(hist, i)?.let { "returned " + CallHistory.gap(it) + " later" } ?: "not returned yet")
                if (notes.isNotEmpty()) list.addView(TextView(this).apply { Theme.style(this, p.text3, 12f); text = notes.joinToString(" · "); setPadding(0, Theme.dpi(2), 0, 0) })
            }
            if (hist.size > n) list.addView(TextView(this).apply {
                // In steps of 100, so a number with thousands of calls stays smooth.
                Theme.style(this, p.accent, 14f, Type.medium); text = if (hist.size - n <= 100) "Show all ${hist.size} calls" else "Show 100 more (${hist.size - n} left)"; setPadding(0, Theme.dpi(16), 0, Theme.dpi(8))
                setOnClickListener { rows(n + 100) }
            })
        }
        rows(15)
        box.addView(TextView(this).apply {
            Theme.style(this, p.accent, 14f, Type.medium); text = "Copy history"; setPadding(0, Theme.dpi(12), 0, Theme.dpi(4))
            setOnClickListener {
                val txt = buildString {
                    append(title); if (title != number) append(" (").append(number).append(")"); append('\n')
                    hist.forEach { c -> append(When.full(c.date)).append(" · ").append(typeName(c.type)); if (c.duration > 0) append(" · ").append(When.duration(c.duration)); append('\n') }
                }
                try { getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Call history", txt)); Snack.show(root, "History copied") } catch (_: Exception) {}
            }
        })
    }

    /** Items every number gets: message, WhatsApp, note, caller clip, SIM, copy, block. */
    private fun commonItems(s: Sheet, number: String, title: String, who: PhoneBook.Who?) {
        s.item("Message", glyph = Glyphs.TEXT) { Dial.sms(this, number) }
        if (Dial.hasWhatsapp(this)) s.item("WhatsApp", glyph = Glyphs.COMMENT) { Dial.whatsapp(this, number) }
        s.item("Note", Notes.get(this, number) ?: "Shows on the call screen when they call", glyph = Glyphs.EDIT) { Notes.edit(root, number, title) }
        val clip = CallLooks.forNumber(this, number)?.style
        s.item("Caller clip", clip?.let { CallLooks.label(this, it) } ?: "As every call", glyph = Glyphs.PLAY) { clipSheet(number, title) }
        s.item("Caller photo", me.khanamir.lifeos.call.CallPhotos.summary(this, number, who?.photo != null), glyph = Glyphs.STAR) { photoSheet(number, title, who?.photo != null) }
        if (sims.size > 1) s.item("SIM for this number", SimMemory.get(this, number)?.let { id -> sims.firstOrNull { it.handle.id == id }?.label } ?: "Your default", glyph = Glyphs.CELL) {
            val t = Sheet(root).title("SIM for $title")
            t.item("Your default", checked = SimMemory.get(this, number) == null) { SimMemory.set(this, number, null) }
            sims.forEach { sim -> t.item(sim.label, checked = SimMemory.get(this, number) == sim.handle.id) { SimMemory.set(this, number, sim.handle.id) } }
            t.show()
        }
        s.item("Copy number", glyph = Glyphs.SHARE) { Dial.copy(this, root, number) }
        if (who == null) {
            val rep = Spam.isReported(this, number)
            s.item(if (rep) "Not spam" else "Mark as spam", if (rep) "Take it off your spam list" else "Adds it to your spam list (Settings → Spam and telemarketers)", glyph = Glyphs.INFO) {
                Spam.report(this, number, !rep); Snack.show(root, if (rep) "Removed from your spam list" else "Marked as spam", if (rep) null else "Undo") { Spam.report(this, number, false); load() }; load() }
        }
        if (Blocks.can(this)) {
            val blocked = Blocks.isBlocked(this, number)
            s.item(if (blocked) "Unblock" else "Block", if (blocked) "Calls and texts from this number reach you again" else "No calls or texts from this number", danger = !blocked, glyph = Glyphs.LOCK) {
                if (blocked) { Blocks.unblock(this, number); Snack.show(root, "Unblocked") } else if (Blocks.block(this, number)) Snack.show(root, "Blocked", "Undo") { Blocks.unblock(this, number) }
                load()
            }
        } else if (!PhoneRole.isDefault(this)) s.item("Block", "Available once LIFE.OS is your phone app", glyph = Glyphs.LOCK) {}
    }

    private var photoFor: Pair<String, String>? = null   // number, title waiting for a picked picture
    /** Their photo on the call screen: pick one, use the contact's, choose the look, preview. */
    private fun photoSheet(number: String, title: String, contactPhoto: Boolean) {
        val P = me.khanamir.lifeos.call.CallPhotos
        val own = P.hasOwn(this, number); val cur = P.styleOf(this, number)
        val s = Sheet(root).title("Caller photo for $title", "Shows big on the call screen, over the clip. Brightness, contrast and the crop around the face are fixed automatically")
        s.item(if (own) "Choose a different photo" else "Choose a photo", "From your gallery", glyph = Glyphs.PLUS) {
            photoFor = number to title
            val i = if (android.os.Build.VERSION.SDK_INT >= 33) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES) else Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
            try { @Suppress("DEPRECATION") startActivityForResult(i, REQ_PHOTO) } catch (e: Exception) { Snack.show(root, "No photo picker on this phone") }
        }
        if (own) s.item("Remove my photo", if (contactPhoto) "Goes back to their contact photo" else "Back to the small round picture", danger = true, glyph = Glyphs.TRASH) { P.remove(this, number); Snack.show(root, "Photo removed") }
        else if (!contactPhoto) s.note("They have no contact photo, so the call screen shows their initials until you choose one.")
        s.section("Look")
        val def = Prefs.get(this).callPhotoStyle.coerceIn(0, P.NAMES.size - 1)
        s.item("As every call", P.NAMES[def] + ". Change it in Settings → Caller screen", checked = cur == null) { P.setStyle(this, number, null) }
        P.NAMES.indices.forEach { i -> s.item(P.NAMES[i], P.ABOUT[i], checked = cur == i) { P.setStyle(this, number, i) } }
        s.button("Preview") { s.dismiss(); previewCall(number, title) }
        s.button("Done", primary = true) { s.dismiss() }
        s.show()
    }
    private fun previewCall(number: String, title: String) {
        try { startActivity(Intent(this, me.khanamir.lifeos.call.CallScreenActivity::class.java).putExtra("preview", true).putExtra("name", title).putExtra("number", number)
            .putExtra("style", CallLooks.pick(this, number))) } catch (e: Exception) { Snack.show(root, "Couldn't open the preview") }
    }

    private fun clipSheet(number: String, title: String) {
        val cur = CallLooks.forNumber(this, number)?.style
        val s = Sheet(root).title("Caller clip for $title", "Plays when they call")
        s.item("As every call", "The clip set for all calls, or a random one", checked = cur == null) { CallLooks.assign(this, title, number, null) }
        s.item("Random each time", checked = cur == CallLooks.RANDOM) { CallLooks.assign(this, title, number, CallLooks.RANDOM) }
        CallLooks.allVideos(this).forEach { v -> s.item(v.name, if (v.uri.startsWith("res:")) "Built in" else "Your video", checked = cur == "v:" + v.uri) { CallLooks.assign(this, title, number, "v:" + v.uri) } }
        s.note("Add your own clips in Settings → Caller screen → Clips.")
        s.show()
    }

    /** Recents for a date span from the whole call log, or back to normal recents with null. */
    private fun setDate(r: CallHistory.Range?) {
        dateRange = r
        if (r == null) { dateLog = emptyList(); recentsAdapter.rebuild(); return }
        var l: List<PhoneBook.Entry> = emptyList()
        PhoneBook.async({ l = PhoneBook.logBetween(this, r.from, r.to) }) { if (dateRange === r) { dateLog = l; recentsAdapter.rebuild(); recentsList.setSelection(0); refreshChipsFn() } }
    }

    private fun dateSheet(done: () -> Unit) {
        val now = System.currentTimeMillis()
        val s = Sheet(root).title("Calls on a date", "Tip: type a date in search too, like 23 dec, 23/12, yesterday or monday")
        listOf("today", "yesterday", "this week", "last week", "this month", "last month").forEach { w ->
            val r = CallHistory.parseDate(w, now)!!
            s.item(r.label, glyph = Glyphs.CLOCK) { setDate(r); done() }
        }
        s.item("Pick a day", glyph = Glyphs.PLUS) { pickDay("Pick a day", now) { d -> setDate(CallHistory.day(d)); done() } }
        s.item("Pick a range", "From one day to another", glyph = Glyphs.PLUS) {
            pickDay("From", now - 7 * 86_400_000L) { a -> pickDay("To", maxOf(a, minOf(now, a + 6 * 86_400_000L))) { b -> setDate(CallHistory.span(a, b)); done() } }
        }
        s.show()
    }

    private fun pickDay(title: String, start: Long, then: (Long) -> Unit) {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = start }
        android.app.DatePickerDialog(this, { _, y, m, d -> then(java.util.Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis) },
            c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).apply {
            datePicker.maxDate = System.currentTimeMillis(); setTitle(title); show()
        }
    }

    /** Numbers with a missed call you haven't returned: no outgoing or answered call since. [raw] single calls, newest first. */
    private fun toCallBack(raw: List<PhoneBook.Entry>): Set<String> {
        val reached = HashSet<String>(); val out = HashSet<String>()
        for (e in raw) {
            val k = e.key.ifEmpty { e.number }; if (k.isEmpty()) continue
            if (e.type == CallLog.Calls.OUTGOING_TYPE || e.type == CallLog.Calls.INCOMING_TYPE && e.duration > 0) { reached.add(k); continue }
            if (e.missed && k !in reached) out.add(k)
        }
        return out
    }

    /** "Incoming · 4:12 pm · 3m 2s", with "(3)" for grouped calls. */
    private fun callLine(type: Int, date: Long, dur: Long, n: Int = 1): String =
        typeName(type) + (if (n > 1) " ($n)" else "") + " · " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(date).lowercase() + if (dur > 0) " · " + When.duration(dur) else ""

    private fun typeName(t: Int) = when (t) {
        CallLog.Calls.INCOMING_TYPE -> "Incoming"; CallLog.Calls.OUTGOING_TYPE -> "Outgoing"; CallLog.Calls.MISSED_TYPE -> "Missed"
        CallLog.Calls.REJECTED_TYPE -> "Declined"; CallLog.Calls.BLOCKED_TYPE -> "Blocked"; CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"; CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> "Answered elsewhere"
        else -> "Call" }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Sheet.back(root)) return
        if (searching) { toggleSearch(false); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    // Adapters ------------------------------------------------------------------------------------------
    class Match(val name: String, val number: String, val detail: String, val photo: String?, val person: PhoneBook.Person?, val plain: Boolean = false, val action: (() -> Unit)? = null)

    /** Keypad suggestions and search results. */
    inner class MatchAdapter : BaseAdapter() {
        private var items: List<Match> = emptyList(); private var dialRow: String? = null
        fun set(l: List<Match>, dial: String?) { items = l; dialRow = dial; notifyDataSetChanged() }
        override fun getCount() = items.size + (if (dialRow != null) 1 else 0)
        override fun getItem(i: Int) = i
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
            val v = cv as? RowView ?: RowView(this@DialerActivity).apply { layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(68)) }
            val d = dialRow
            if (d != null && i == items.size) { v.bindSimple("Call $d", "Not in contacts", null, false) { Dial.call(this@DialerActivity, root, d) }; v.setOnClickListener { Dial.call(this@DialerActivity, root, d) }; return v }
            val m = items[i]
            val act = m.action
            if (m.number.isEmpty()) {
                v.bindSimple(m.name, m.detail, null, false) { act?.invoke() }
                v.setOnClickListener { act?.invoke() }; return v
            }
            v.bindSimple(m.name, m.detail + if (m.plain || m.detail.startsWith("Recent")) "" else " · " + m.number, m.photo, m.person != null) { Dial.call(this@DialerActivity, root, m.number, m.name) }
            v.setOnClickListener { if (m.person != null) personSheet(m.person) else numberSheet(m.number, m.name.takeIf { it != m.number }, null) }
            return v
        }
    }

    /** Recents, with day headers and filters. */
    inner class LogAdapter : BaseAdapter() {
        private val rows = ArrayList<Any>()
        fun rebuild() {
            rows.clear()
            var lastDay = ""
            val now = System.currentTimeMillis()
            val range = dateRange
            val mode = prefs.recentsView
            // Single calls, filtered by SIM first, then grouped the way you chose.
            val sim = simFilter
            val single = (if (range != null) dateLog else PhoneBook.raw).let { l -> if (sim == null) l else l.filter { Sims.tag(this@DialerActivity, it.account, sims) == sim } }
            val src = PhoneBook.group(single, mode)
            val waiting = if (filter == 4) toCallBack(single) else emptySet()
            val firstOf = HashSet<String>()
            val shown = src.filter { e -> when (filter) {
                1 -> e.missedCount > 0
                2 -> e.name != null; 3 -> e.name == null
                4 -> e.missed && e.key.ifEmpty { e.number }.let { k -> k in waiting && firstOf.add(k) }   // newest row per number
                else -> true } }
            shown.forEach { e ->
                e.note = when {
                    mode == PhoneBook.BY_PERSON && e.missedCount > 0 && e.types.size > 1 -> "${e.missedCount} missed"
                    mode == PhoneBook.EVERY_CALL && e.duration > 0 -> When.duration(e.duration)
                    mode == PhoneBook.BY_PERSON && e.talk > 0 -> "talked " + When.duration(e.talk)
                    else -> null }
            }
            if (range != null && shown.isNotEmpty()) {
                val n = shown.sumOf { it.ids.size }; val missed = shown.sumOf { it.missedCount }; val talk = shown.sumOf { it.talk }
                rows.add("${range.label} · $n call" + (if (n > 1) "s" else "") + (if (missed > 0) " · $missed missed" else "") + (if (talk > 0) " · talked " + When.duration(talk) else ""))
            }
            shown.forEach { e ->
                // Within a chosen date every day gets its own header; otherwise Today / Yesterday / This week / Earlier.
                val d = if (range != null) CallHistory.dayLabel(e.date, now) else When.day(e.date, now)
                if (d != lastDay) { rows.add(d); lastDay = d }; rows.add(e)
            }
            if (rows.isEmpty()) rows.add(if (!PhoneRole.has(this@DialerActivity, Manifest.permission.READ_CALL_LOG)) "Allow call history to see your recent calls" else if (dateRange != null) "No calls on ${dateRange?.label}" else if (filter == 4) "Nobody waiting for a call back" else if (filter == 0) "No calls yet" else "Nothing here")
            notifyDataSetChanged()
        }
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (rows[i] is String) 0 else 1
        override fun isEnabled(i: Int) = rows[i] !is String
        override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
            val r = rows[i]
            if (r is String) return (cv as? TextView ?: header()).apply { text = r }
            val e = r as PhoneBook.Entry
            val v = cv as? RowView ?: RowView(this@DialerActivity).apply { layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(72)) }
            v.bindEntry(e, Sims.tag(this@DialerActivity, e.account, sims)) { if (e.number.isNotBlank()) Dial.call(this@DialerActivity, root, e.number, e.name) }
            v.setOnClickListener { numberSheet(e.number, e.name, e) }
            v.setOnLongClickListener { if (e.number.isNotBlank()) Dial.copy(this@DialerActivity, root, e.number); true }
            return v
        }
    }

    /** All contacts, A–Z with letter headers and a fast scroller. */
    inner class PeopleAdapter : BaseAdapter(), SectionIndexer {
        private val rows = ArrayList<Any>(); private val sections = ArrayList<String>(); private val sectionPos = ArrayList<Int>()
        fun rebuild() {
            rows.clear(); sections.clear(); sectionPos.clear()
            rows.add(0)   // "Create contact"
            var last = ""
            PhoneBook.people.forEach { pp -> val l = pp.letter; if (l != last) { sections.add(l); sectionPos.add(rows.size); rows.add(l); last = l }; rows.add(pp) }
            if (PhoneBook.people.isEmpty()) rows.add(if (!PhoneRole.has(this@DialerActivity, Manifest.permission.READ_CONTACTS)) "Allow contacts to see them here" else "No contacts with phone numbers")
            notifyDataSetChanged()
        }
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (rows[i] is String) 0 else 1
        override fun isEnabled(i: Int) = rows[i] !is String
        override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
            val r = rows[i]
            if (r is String) return (cv as? TextView ?: header()).apply { text = r }
            val v = cv as? RowView ?: RowView(this@DialerActivity).apply { layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(68)) }
            if (r is Int) { v.bindSimple("Create contact", "Add someone new", null, false, glyph = Glyphs.PLUS, call = null); v.setOnClickListener { Dial.newContact(this@DialerActivity) }; return v }
            val pp = r as PhoneBook.Person
            v.bindSimple(pp.name, pp.numbers.firstOrNull()?.let { if (pp.numbers.size > 1) "${it.label} · +${pp.numbers.size - 1} more" else "${it.label} · ${it.number}" } ?: "", pp.photo, true) {
                pp.numbers.firstOrNull()?.let { Dial.call(this@DialerActivity, root, it.number, pp.name) } }
            v.setOnClickListener { personSheet(pp) }
            v.setOnLongClickListener { pp.numbers.firstOrNull()?.let { Dial.call(this@DialerActivity, root, it.number, pp.name) }; true }
            return v
        }
        override fun getSections(): Array<Any> = sections.toTypedArray()
        override fun getPositionForSection(s: Int) = sectionPos.getOrElse(s) { 0 }
        override fun getSectionForPosition(pos: Int): Int { var s = 0; for (k in sectionPos.indices) if (sectionPos[k] <= pos) s = k; return s }
    }

    private fun header() = TextView(this).apply { Theme.style(this, p.text3, 13f, Type.medium); setPadding(Theme.dpi(20), Theme.dpi(16), Theme.dpi(20), Theme.dpi(6)) }

    /** Bottom tab: icon, label, missed-call dot on Recents. */
    inner class TabItem(ctx: Context, private val i: Int, private val label: String, private val glyph: String) : View(ctx) {
        private val tp = Theme.text(p.text2, 12f, Type.medium).apply { textAlign = Paint.Align.CENTER }
        private val pill = Paint(Paint.ANTI_ALIAS_FLAG); private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.danger }
        init { isClickable = true; contentDescription = label; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); if (addMode && i != TAB_RECENTS) addMode = false; setTab(i) } }
        override fun onDraw(c: Canvas) {
            val on = i == tab; val cx = width / 2f; val gy = height / 2f - Theme.dp(8)
            if (on) { pill.color = p.accentSoft; c.drawRoundRect(cx - Theme.dp(30), gy - Theme.dp(15), cx + Theme.dp(30), gy + Theme.dp(15), Theme.dp(15), Theme.dp(15), pill) }
            PhoneGlyphs.draw(c, glyph, cx, gy, Theme.dp(22), if (on) p.text1 else p.text2, fill = on && i == TAB_FAV)
            tp.color = if (on) p.text1 else p.text2; c.drawText(label, cx, gy + Theme.dp(31), tp)
            if (i == TAB_RECENTS && unseen > 0) c.drawCircle(cx + Theme.dp(14), gy - Theme.dp(9), Theme.dp(4.5f), dot)
        }
    }
}

/** One list row: avatar, name, detail line with the call type, call button. */
class RowView(ctx: Context) : LinearLayout(ctx) {
    private val p = Theme.p
    private val av = Avatar(ctx)
    private val icon = object : View(ctx) { var g: String? = null; var col = 0; override fun onDraw(c: Canvas) { g?.let { PhoneGlyphs.draw(c, it, width / 2f, height / 2f, Theme.dp(16), col) } } }
    private val glyphV = object : View(ctx) { var g: String? = null; override fun onDraw(c: Canvas) { g?.let { c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, Theme.fill(p.surface2)); Glyphs.draw(c, it, width / 2f, height / 2f, Theme.dp(20), p.text1) } } }
    private val title = TextView(ctx).apply { Theme.style(this, p.text1, 16f); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
    private val sub = TextView(ctx).apply { Theme.style(this, p.text2, 13f); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; fontFeatureSettings = "tnum" }
    private val callB = object : View(ctx) {
        override fun onDraw(c: Canvas) { if (isPressed) c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, Theme.fill(p.surface3)); PhoneGlyphs.draw(c, PhoneGlyphs.CALL, width / 2f, height / 2f, Theme.dp(22), p.accent) }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }.apply { isClickable = true; contentDescription = "Call" }

    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(16), 0, Theme.dpi(8), 0)
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(p.surface3), null, null)
        val fr = FrameLayout(ctx); fr.addView(av, FrameLayout.LayoutParams(-1, -1)); fr.addView(glyphV, FrameLayout.LayoutParams(-1, -1))
        addView(fr, LayoutParams(Theme.dpi(44), Theme.dpi(44)))
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(title)
        col.addView(LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; addView(icon, LayoutParams(Theme.dpi(16), Theme.dpi(16)).apply { rightMargin = Theme.dpi(4) }); addView(sub, LayoutParams(0, -2, 1f)) },
            LayoutParams(-1, -2).apply { topMargin = Theme.dpi(2) })
        addView(col, LayoutParams(0, -2, 1f).apply { leftMargin = Theme.dpi(16) })
        addView(callB, LayoutParams(Theme.dpi(48), Theme.dpi(48)))
    }

    fun bindSimple(name: String, detail: String, photo: String?, known: Boolean, glyph: String? = null, call: (() -> Unit)?) {
        title.text = name; title.setTextColor(p.text1); sub.text = detail
        icon.g = null; icon.visibility = View.GONE
        glyphV.g = glyph; glyphV.visibility = if (glyph != null) View.VISIBLE else View.GONE; av.visibility = if (glyph != null) View.INVISIBLE else View.VISIBLE
        av.set(if (known) name else null, photo)
        callB.visibility = if (call != null) View.VISIBLE else View.INVISIBLE; callB.setOnClickListener { call?.invoke() }
    }

    fun bindEntry(e: PhoneBook.Entry, sim: String?, call: () -> Unit) {
        val name = e.name ?: e.number.ifBlank { "Private number" }
        title.text = name + if (e.types.size > 1) "  (${e.types.size})" else ""
        title.setTextColor(if (e.missed) p.danger else p.text1)
        icon.visibility = View.VISIBLE
        icon.g = when (e.type) { CallLog.Calls.OUTGOING_TYPE -> PhoneGlyphs.OUT; CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> PhoneGlyphs.MISSED; CallLog.Calls.BLOCKED_TYPE -> PhoneGlyphs.BLOCK; else -> PhoneGlyphs.IN }
        icon.col = if (e.missed || e.type == CallLog.Calls.BLOCKED_TYPE) p.danger else p.text2
        icon.invalidate()
        val kind = when (e.type) { CallLog.Calls.REJECTED_TYPE -> "Declined"; CallLog.Calls.BLOCKED_TYPE -> "Blocked"; else -> null }
        val tag = if (e.name != null) e.label ?: e.number else if (Spam.isReported(context, e.number)) "Spam" else if (Rules.isPromo(e.number)) "140 · promotional" else null
        sub.text = listOfNotNull(kind, e.note, tag, sim, When.short(e.date)).joinToString(" · ")
        glyphV.visibility = View.GONE; av.visibility = View.VISIBLE
        av.set(e.name, e.photo)
        callB.visibility = if (e.number.isBlank()) View.INVISIBLE else View.VISIBLE; callB.setOnClickListener { call() }
    }
}

/** 12-key keypad: digit with letters, touch-down response, long-press for + / voicemail / speed dial. */
class KeypadView(ctx: Context, private val onDark: Boolean, private val onKey: (Char) -> Unit, private val onLong: ((Char) -> Boolean)? = null, private val onRelease: (() -> Unit)? = null) : View(ctx) {
    private val keys = "123456789*0#"
    private val letters = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")
    private val dp = Theme.text(if (onDark) Color.WHITE else Theme.p.text1, 30f, Type.regular).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private val lp = Theme.text(if (onDark) 0xAAFFFFFF.toInt() else Theme.p.text3, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.12f }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pressed = -1; private var longDone = false
    private val longRun = Runnable { val k = pressed; if (k >= 0 && onLong?.invoke(keys[k]) == true) { longDone = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } }

    private fun cell(i: Int): FloatArray { val cw = width / 3f; val ch = height / 4f; return floatArrayOf((i % 3) * cw + cw / 2, (i / 3) * ch + ch / 2, minOf(cw, ch) * 0.44f) }
    override fun onDraw(c: Canvas) {
        for (i in 0 until 12) {
            val (cx, cy, r) = cell(i).let { Triple(it[0], it[1], it[2]) }
            bg.color = if (onDark) (if (i == pressed) 0x55FFFFFF else 0x22FFFFFF) else (if (i == pressed) Theme.p.surface3 else Theme.p.surface2)
            c.drawCircle(cx, cy, r, bg)
            val k = keys[i].toString()
            val l = letters[i]
            if (k == "*" || k == "#") { dp.textSize = Theme.sp(30); c.drawText(k, cx, cy - (dp.ascent() + dp.descent()) / 2 + (if (k == "*") Theme.dp(6) else 0f), dp) }
            else { dp.textSize = Theme.sp(28); c.drawText(k, cx, cy + Theme.dp(if (l.isEmpty() && k != "1") 10 else 4), dp); if (l.isNotEmpty()) c.drawText(l, cx, cy + Theme.dp(20), lp) else if (k == "1") c.drawText("o o", cx, cy + Theme.dp(20), lp) }
        }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val col = (e.x / (width / 3f)).toInt().coerceIn(0, 2); val row = (e.y / (height / 4f)).toInt().coerceIn(0, 3)
                pressed = row * 3 + col; longDone = false
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                onKey(keys[pressed]); invalidate()
                if (onLong != null) postDelayed(longRun, 550)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { removeCallbacks(longRun); pressed = -1; invalidate(); onRelease?.invoke() }
        }
        return true
    }
}
