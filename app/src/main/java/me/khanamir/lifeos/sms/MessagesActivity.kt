package me.khanamir.lifeos.sms

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.provider.Telephony
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.StyleSpan
import android.view.Gravity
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
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.phone.Avatar
import me.khanamir.lifeos.phone.When
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg

/**
 * The inbox: "Important" first (people, OTPs, banking, bills, orders, travel), every category one tap away, cards
 * for the latest OTP and this month's money, search across all messages, sorting, and select-many actions.
 */
class MessagesActivity : Activity() {
    companion object {
        private const val REQ_PERMS = 61; private const val REQ_ROLE = 62
        /** Tabs: special views first, then each category. */
        val TABS = listOf("important" to "Important", "all" to "All", "unread" to "Unread") + Cat.values().filter { it != Cat.SPAM }.map { it.name to it.label } +
            listOf("starred" to "Starred", "archived" to "Archived", Cat.SPAM.name to "Spam")
        val SORTS = listOf("Newest first", "Oldest first", "Unread first", "Name A–Z")
    }

    private val p get() = Theme.p
    private val prefs by lazy { Prefs.get(this) }
    private val h = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var head: LinearLayout; private lateinit var titleV: TextView; private lateinit var searchBox: EditText
    private lateinit var banner: LinearLayout; private lateinit var cards: LinearLayout; private lateinit var cardsScroll: HorizontalScrollView
    private lateinit var chips: LinearLayout; private lateinit var sortV: TextView; private lateinit var list: ListView; private lateinit var emptyV: TextView
    private lateinit var selBar: LinearLayout; private lateinit var selCount: TextView; private lateinit var fab: TextView
    private val adapter = Adapter()
    private var tab = "important"; private var unreadOnly = false
    private var searching = false; private var query = ""
    private val selected = LinkedHashSet<String>()
    private var searchHits: List<Msg> = emptyList(); private var starredMsgs: List<Msg> = emptyList()
    private val listener: () -> Unit = { reload() }
    private val observer = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { h.removeCallbacks(reloadRun); h.postDelayed(reloadRun, 500) } }
    private val reloadRun = Runnable { reload() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") run { window.statusBarColor = 0; window.navigationBarColor = 0 }
        if (!p.dark && Build.VERSION.SDK_INT >= 30) window.insetsController?.setSystemBarsAppearance(
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        tab = prefs.smsTab.takeIf { t -> TABS.any { it.first == t } } ?: "important"
        build()
        val miss = SmsRole.missing(this)
        if (miss.isNotEmpty()) @Suppress("DEPRECATION") requestPermissions(miss.toTypedArray(), REQ_PERMS)
    }

    override fun onResume() {
        super.onResume()
        SmsStore.listen(listener)
        try { contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, observer) } catch (e: Exception) {}
        updateBanner(); reload()
    }
    override fun onPause() {
        super.onPause(); SmsStore.unlisten(listener)
        try { contentResolver.unregisterContentObserver(observer) } catch (e: Exception) {}
    }
    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults); updateBanner(); reload()
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ROLE) { updateBanner(); reload(); if (SmsRole.isDefault(this)) Snack.show(root, "LIFE.OS handles your texts now") }
    }

    private fun reload() {
        SmsStore.async({
            SmsStore.load(this)
            starredMsgs = loadStarred()
            if (searching && query.length >= 2) searchHits = SmsStore.search(this, query)
        }) { if (!isFinishing && !isDestroyed) refresh() }
    }

    private fun loadStarred(): List<Msg> {
        val keys = SmsStore.starredKeys(this); if (keys.isEmpty()) return emptyList()
        val ids = keys.filter { it.startsWith("s") }.mapNotNull { it.drop(1).toLongOrNull() }
        if (ids.isEmpty()) return emptyList()
        return SmsStore.recent.filter { it.key in keys }.ifEmpty { emptyList() }
    }

    // Layout --------------------------------------------------------------------------------------------
    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(20), 0, Theme.dpi(8), 0) }
        titleV = TextView(this).apply { Theme.style(this, p.text1, 28f, Type.semibold); text = "Messages" }
        searchBox = EditText(this).apply {
            Theme.style(this, p.text1, 17f); hint = "Search messages, people, codes"; setHintTextColor(p.text3); background = roundBg(p.surface2, 22f)
            setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); setSingleLine(); visibility = View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { query = s?.toString()?.trim().orEmpty(); h.removeCallbacks(searchRun); h.postDelayed(searchRun, 250) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        head.addView(titleV, LinearLayout.LayoutParams(0, -2, 1f)); head.addView(searchBox, LinearLayout.LayoutParams(0, Theme.dpi(44), 1f))
        head.addView(GlyphButton(this, Glyphs.SEARCH, p.text1).apply { contentDescription = "Search"; setOnClickListener { toggleSearch(!searching) } }, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        head.addView(GlyphButton(this, Glyphs.MORE, p.text1).apply { contentDescription = "More"; setOnClickListener { menu() } }, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        col.addView(head, LinearLayout.LayoutParams(-1, Theme.dpi(64)))
        banner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(banner)
        cards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Theme.dpi(16), 0, Theme.dpi(8), Theme.dpi(8)) }
        cardsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(cards) }
        col.addView(cardsScroll)
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0) }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(-1, Theme.dpi(44)))
        sortV = TextView(this).apply { Theme.style(this, p.text3, 13f, Type.medium); setPadding(Theme.dpi(20), Theme.dpi(6), Theme.dpi(20), Theme.dpi(6)); setOnClickListener { sortSheet() } }
        col.addView(sortV)
        val body = FrameLayout(this)
        list = ListView(this).apply { divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(0, 0, 0, Theme.dpi(96)); this.adapter = this@MessagesActivity.adapter }
        emptyV = TextView(this).apply { Theme.style(this, p.text2, 15f); gravity = Gravity.CENTER; setPadding(Theme.dpi(32), 0, Theme.dpi(32), 0); setLineSpacing(Theme.dp(4), 1f); visibility = View.GONE }
        body.addView(list, FrameLayout.LayoutParams(-1, -1)); body.addView(emptyV, FrameLayout.LayoutParams(-1, -1))
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        // Select-many bar.
        selBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(p.surface); setPadding(Theme.dpi(12), 0, Theme.dpi(8), 0); visibility = View.GONE; elevation = Theme.dp(8) }
        selCount = TextView(this).apply { Theme.style(this, p.text1, 16f, Type.medium) }
        selBar.addView(GlyphButton(this, Glyphs.CLOSE, p.text1).apply { setOnClickListener { selected.clear(); refresh() } })
        selBar.addView(selCount, LinearLayout.LayoutParams(0, -2, 1f))
        listOf("Read" to { bulk("read") }, "Pin" to { bulk("pin") }, "Archive" to { bulk("archive") }, "Delete" to { bulk("delete") }, "More" to { bulkMore() }).forEach { (l, a) ->
            selBar.addView(TextView(this).apply { Theme.style(this, p.accent, 14f, Type.medium); text = l; gravity = Gravity.CENTER; setPadding(Theme.dpi(10), 0, Theme.dpi(10), 0); setOnClickListener { a() } }, LinearLayout.LayoutParams(-2, Theme.dpi(56)))
        }
        root.addView(selBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        fab = TextView(this).apply {
            Theme.style(this, p.onAccent, 15f, Type.medium); text = "New message"; gravity = Gravity.CENTER; setPadding(Theme.dpi(22), 0, Theme.dpi(22), 0)
            background = roundBg(p.accent, 28f); elevation = Theme.dp(6); setOnClickListener { startActivity(ThreadActivity.compose(this@MessagesActivity, emptyList(), null)) }
        }
        root.addView(fab, FrameLayout.LayoutParams(-2, Theme.dpi(56), Gravity.BOTTOM or Gravity.END).apply { rightMargin = Theme.dpi(20); bottomMargin = Theme.dpi(24) })
        root.setOnApplyWindowInsetsListener { _, ins ->
            val (t, b) = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { it.top to it.bottom } else @Suppress("DEPRECATION") (ins.systemWindowInsetTop to ins.systemWindowInsetBottom)
            col.setPadding(0, t, 0, 0); selBar.setPadding(Theme.dpi(12), 0, Theme.dpi(8), b)
            (fab.layoutParams as FrameLayout.LayoutParams).bottomMargin = Theme.dpi(24) + b; fab.requestLayout(); ins
        }
        setContentView(root)
    }

    private val searchRun = Runnable { if (query.length >= 2) SmsStore.async({ searchHits = SmsStore.search(this, query) }) { refresh() } else { searchHits = emptyList(); refresh() } }

    private fun toggleSearch(on: Boolean) {
        searching = on; query = ""; searchHits = emptyList()
        titleV.visibility = if (on) View.GONE else View.VISIBLE; searchBox.visibility = if (on) View.VISIBLE else View.GONE
        if (on) { searchBox.setText(""); searchBox.requestFocus(); getSystemService(InputMethodManager::class.java)?.showSoftInput(searchBox, 0) }
        else getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(searchBox.windowToken, 0)
        refresh()
    }

    // State ---------------------------------------------------------------------------------------------
    private fun visible(): List<Conv> {
        val imp = SmsStore.important(this)
        var l = SmsStore.convs.filter { c ->
            val spam = Cat.SPAM in c.cats
            when (tab) {
                "important" -> !c.archived && !spam && c.cats.any { it in imp }
                "all" -> !c.archived && !spam
                "unread" -> c.unread > 0 && !spam
                "archived" -> c.archived
                "starred" -> false
                Cat.SPAM.name -> spam
                else -> Cat.of(tab)?.let { it in c.cats } == true && !c.archived
            }
        }
        if (unreadOnly) l = l.filter { it.unread > 0 }
        val byDate = compareByDescending<Conv> { it.date }
        val cmp = when (prefs.smsSort) { 1 -> compareBy<Conv> { it.date }; 2 -> compareByDescending<Conv> { it.unread > 0 }.then(byDate); 3 -> compareBy<Conv> { it.name.lowercase() }; else -> byDate }
        return l.sortedWith(compareByDescending<Conv> { it.pinned }.then(cmp))
    }

    private fun refresh() {
        // Chips with unread counts.
        chips.removeAllViews()
        val imp = SmsStore.important(this)
        TABS.forEach { (k, label) ->
            val n = when (k) {
                "important" -> SmsStore.convs.filter { !it.archived && Cat.SPAM !in it.cats && it.cats.any { c -> c in imp } }.sumOf { it.unread }
                "all", "unread" -> SmsStore.convs.filter { !it.archived && Cat.SPAM !in it.cats }.sumOf { it.unread }
                "starred", "archived" -> 0
                else -> Cat.of(k)?.let { c -> SmsStore.convs.filter { c in it.cats && !it.archived }.sumOf { it.unread } } ?: 0
            }
            val exists = when (k) { "starred" -> starredMsgs.isNotEmpty(); "archived" -> SmsStore.convs.any { it.archived }; Cat.SPAM.name -> SmsStore.convs.any { Cat.SPAM in it.cats }; else -> true }
            if (!exists && tab != k) return@forEach
            val on = k == tab
            chips.addView(TextView(this).apply {
                Theme.style(this, if (on) p.onAccent else p.text1, 14f, Type.medium); text = if (n > 0) "$label  $n" else label; gravity = Gravity.CENTER
                setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(if (on) p.accent else p.surface2, 18f)
                setOnClickListener { tab = k; prefs.smsTab = k; selected.clear(); refresh(); list.setSelection(0) }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(36)).apply { rightMargin = Theme.dpi(8); gravity = Gravity.CENTER_VERTICAL })
        }
        sortV.text = SORTS[prefs.smsSort.coerceIn(0, 3)] + (if (unreadOnly) " · unread only" else "") + "  ▾"
        buildCards()
        // Rows.
        val rows = ArrayList<Any>()
        if (searching) {
            val q = query.lowercase()
            if (q.isNotEmpty()) {
                val convHits = SmsStore.convs.filter { it.name.lowercase().contains(q) || it.addresses.any { a -> a.contains(q) } }.take(12)
                if (convHits.isNotEmpty()) { rows.add("Conversations"); rows.addAll(convHits) }
                if (searchHits.isNotEmpty()) { rows.add("Messages"); rows.addAll(searchHits) }
            }
        } else if (tab == "starred") rows.addAll(starredMsgs)
        else rows.addAll(visible())
        adapter.set(rows)
        emptyV.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        emptyV.text = when {
            !SmsRole.canRead(this) -> "Allow messages to see your texts here."
            !SmsStore.loaded -> "Loading…"
            searching -> if (query.length < 2) "Type to search every message: names, numbers, words or codes." else "Nothing found for \"$query\"."
            tab == "important" -> "Nothing important right now. Offers and updates are in their own tabs."
            tab == Cat.SPAM.name -> "No spam. Mark a sender as spam from its conversation."
            else -> "Nothing here."
        }
        selBar.visibility = if (selected.isNotEmpty()) View.VISIBLE else View.GONE
        fab.visibility = if (selected.isEmpty()) View.VISIBLE else View.GONE
        selCount.text = "${selected.size} selected"
        cardsScroll.visibility = if (cards.childCount > 0 && !searching && selected.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun buildCards() {
        cards.removeAllViews()
        SmsStore.latestOtp(this)?.let { (code, m) ->
            cards.addView(card("OTP · " + Sender.display(m.address) + " · " + When.short(m.date), code, "Copy", big = true) {
                try { getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("OTP", code)) } catch (e: Exception) {}
                Snack.show(root, "$code copied")
            })
        }
        val money = SmsStore.month(this)
        if (money.items.isNotEmpty()) cards.addView(card("This month", "Spent " + Money.format(money.spent), "Received " + Money.format(money.received)) { moneySheet(money) })
        val imp = SmsStore.important(this)
        val unread = SmsStore.convs.filter { !it.archived && Cat.SPAM !in it.cats && it.cats.any { c -> c in imp } && it.unread > 0 }
        if (unread.size >= 3) cards.addView(card("Unread in Important", "${unread.sumOf { it.unread }} messages", "Mark all read") {
            SmsStore.async({ SmsStore.markRead(this, unread.flatMap { it.threads }) }) { reload() } })
        val sch = SmsSend.scheduled(this)
        if (sch.isNotEmpty()) cards.addView(card("Scheduled", "${sch.size} to send", "Next " + When.full(sch.first().at)) { scheduledSheet() })
    }

    private fun card(top: String, main: String, action: String, big: Boolean = false, go: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = roundBg(p.surface2, 20f); setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), Theme.dpi(12)); isClickable = true; setOnClickListener { go() }
        layoutParams = LinearLayout.LayoutParams(Theme.dpi(196), -2).apply { rightMargin = Theme.dpi(8) }
        addView(TextView(context).apply { Theme.style(this, p.text2, 12f, Type.medium); text = top; setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END })
        addView(TextView(context).apply { Theme.style(this, p.text1, if (big) 26f else 17f, Type.semibold); text = main; setSingleLine(); fontFeatureSettings = "tnum"; letterSpacing = if (big) 0.08f else 0f; setPadding(0, Theme.dpi(4), 0, Theme.dpi(4)) })
        addView(TextView(context).apply { Theme.style(this, p.accent, 13f, Type.medium); text = action; setSingleLine() })
    }

    private fun updateBanner() {
        banner.removeAllViews()
        val miss = SmsRole.missing(this).filter { it != Manifest.permission.POST_NOTIFICATIONS }
        if (miss.isNotEmpty() && !SmsRole.isDefault(this)) banner.addView(bannerCard("Allow messages and contacts", "To show and sort your texts. They stay on your phone.", "Allow") {
            @Suppress("DEPRECATION") requestPermissions(SmsRole.missing(this).toTypedArray(), REQ_PERMS)
            h.postDelayed({ if (!SmsRole.canRead(this)) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }, 1500) })
        else if (!SmsRole.isDefault(this) && SmsRole.available(this) && !prefs.smsBannerHidden) banner.addView(bannerCard("Make LIFE.OS your messages app",
            "New texts then arrive here, sorted, with OTP copy, reply from notifications and clean-up rules. RCS chats (Google Messages' internet chat) continue as normal texts. Switch back any time.", "Set as default",
            dismiss = { prefs.smsBannerHidden = true; updateBanner() }) { if (!SmsRole.ask(this, REQ_ROLE)) startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) })
    }

    private fun bannerCard(t: String, d: String, action: String, dismiss: (() -> Unit)? = null, go: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = roundBg(p.surface2, 20f); setPadding(Theme.dpi(18), Theme.dpi(14), Theme.dpi(18), Theme.dpi(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Theme.dpi(16); rightMargin = Theme.dpi(16); bottomMargin = Theme.dpi(10) }
        addView(TextView(context).apply { Theme.style(this, p.text1, 16f, Type.medium); text = t })
        addView(TextView(context).apply { Theme.style(this, p.text2, 13f); text = d; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(4), 0, Theme.dpi(10)) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END
            if (dismiss != null) addView(TextView(context).apply { Theme.style(this, p.text2, 14f, Type.medium); text = "Not now"; gravity = Gravity.CENTER; setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); setOnClickListener { dismiss() } }, LinearLayout.LayoutParams(-2, Theme.dpi(40)))
            addView(TextView(context).apply { Theme.style(this, p.onAccent, 14f, Type.medium); text = action; gravity = Gravity.CENTER; setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0); background = roundBg(p.accent, 20f); setOnClickListener { go() } }, LinearLayout.LayoutParams(-2, Theme.dpi(40)).apply { leftMargin = Theme.dpi(8) })
        })
    }

    // Sheets --------------------------------------------------------------------------------------------
    private fun menu() {
        val def = SmsRole.isDefault(this)
        val s = Sheet(root).title("Messages")
        s.item(if (def) "LIFE.OS is your messages app" else "Make LIFE.OS your messages app", if (def) "Tap to choose another" else "Receive, sort and send texts here", checked = def) {
            if (def || !SmsRole.ask(this, REQ_ROLE)) startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
        s.item("Sort and filter", SORTS[prefs.smsSort.coerceIn(0, 3)], glyph = Glyphs.LIST) { sortSheet() }
        if (def) s.item("Mark everything read", glyph = Glyphs.CHECK) { SmsStore.async({ SmsStore.markRead(this, SmsStore.convs.flatMap { it.threads }) }) { reload() } }
        s.item("Scheduled messages", "${SmsSend.scheduled(this).size}", glyph = Glyphs.CLOCK) { scheduledSheet() }
        s.item("Messages settings", "Important, notifications, OTP and offer clean-up, SIM", glyph = Glyphs.GEAR) { startActivity(Intent(this, me.khanamir.lifeos.SettingsActivity::class.java).putExtra("section", "messages")) }
        s.show()
    }

    private fun sortSheet() {
        val s = Sheet(root).title("Sort and filter")
        SORTS.forEachIndexed { i, n -> s.item(n, checked = prefs.smsSort == i) { prefs.smsSort = i; refresh() } }
        s.item("Unread only", if (unreadOnly) "On" else "Off", checked = unreadOnly) { unreadOnly = !unreadOnly; refresh() }
        s.show()
    }

    private fun moneySheet(m: SmsStore.MonthMoney) {
        val s = Sheet(root).title("This month", "Spent ${Money.format(m.spent)} · Received ${Money.format(m.received)}. From bank and wallet texts on this phone; for a rough picture, not a statement.")
        m.items.take(60).forEach { (msg, t) ->
            s.item((if (t.debit) "− " else "+ ") + Money.format(t.amount), listOfNotNull(Sender.display(msg.address), t.account?.let { "A/c ··$it" }, When.short(msg.date)).joinToString(" · ")) {
                startActivity(ThreadActivity.intent(this, msg.thread, focus = msg.key)) }
        }
        s.show()
    }

    private fun scheduledSheet() {
        val l = SmsSend.scheduled(this)
        val s = Sheet(root).title("Scheduled messages", if (l.isEmpty()) "None. Long-press send in a conversation to schedule a text." else "Tap one to send now or cancel it.")
        l.forEach { sc -> s.item(sc.to.joinToString { me.khanamir.lifeos.phone.PhoneBook.lookup(this, it)?.name ?: it } + " · " + When.full(sc.at), sc.text) {
            Sheet(root).title("Scheduled for " + When.full(sc.at), sc.text)
                .item("Send now") { SmsStore.async({ SmsSend.fire(this, sc.id) }) { reload() } }
                .item("Cancel it", danger = true) { SmsSend.cancel(this, sc.id); refresh() }.show() } }
        s.show()
    }

    private fun conv(key: String) = SmsStore.convs.firstOrNull { it.key == key }
    private fun bulk(what: String) {
        val cs = selected.mapNotNull { conv(it) }; if (cs.isEmpty()) return
        val def = SmsRole.isDefault(this)
        when (what) {
            "read" -> { if (!def) { needDefault(); return }; SmsStore.async({ SmsStore.markRead(this, cs.flatMap { it.threads }) }) { reload() } }
            "pin" -> { val on = cs.any { !it.pinned }; SmsStore.setFlag(this, cs.map { it.key }, SmsStore.PIN, on) }
            "archive" -> { val on = cs.any { !it.archived }; SmsStore.setFlag(this, cs.map { it.key }, SmsStore.ARCHIVE, on); Snack.show(root, if (on) "Archived" else "Back in the inbox", "Undo") { SmsStore.setFlag(this, cs.map { it.key }, SmsStore.ARCHIVE, !on); reload() } }
            "delete" -> {
                if (!def) { needDefault(); return }
                Sheet(root).title("Delete ${cs.size} conversation${if (cs.size > 1) "s" else ""}?", "Every message in them is removed from this phone.")
                    .button("Cancel") { Sheet.back(root) }.button("Delete", primary = true) { Sheet.back(root); SmsStore.async({ SmsStore.deleteThreads(this, cs.flatMap { it.threads }) }) { reload() } }.show()
                return
            }
        }
        selected.clear(); reload()
    }
    private fun bulkMore() {
        val cs = selected.mapNotNull { conv(it) }; if (cs.isEmpty()) return
        val s = Sheet(root).title("${cs.size} selected")
        s.item("Mute", "No notifications from these", glyph = Glyphs.BELL) { SmsStore.setFlag(this, cs.map { it.key }, SmsStore.MUTE, cs.any { !it.muted }); selected.clear(); reload() }
        s.item("Mark unread", glyph = Glyphs.EYE_OFF) { SmsStore.async({ SmsStore.markUnread(this, cs.flatMap { it.threads }) }) { selected.clear(); reload() } }
        s.item("Move to a category", "Everything they send goes there from now on", glyph = Glyphs.FOLDER) { moveSheet(cs) }
        s.item("Mark as spam", "Moves them to Spam, without notifications", danger = true, glyph = Glyphs.LOCK) { cs.forEach { SmsStore.setSenderCats(this, it.key, setOf(Cat.SPAM)) }; selected.clear(); reload() }
        s.show()
    }
    fun moveSheet(cs: List<Conv>) {
        val s = Sheet(root).title("Move to a category", "You can pick more than one. \"Automatic\" goes back to LIFE.OS's sorting.")
        val picked = LinkedHashSet<Cat>(cs.singleOrNull()?.let { SmsStore.senderCats(this, it.key) } ?: emptySet())
        Cat.values().forEach { c -> s.toggle(c.label, { c in picked }, { if (!picked.remove(c)) picked.add(c) }) }
        s.button("Automatic") { Sheet.back(root); cs.forEach { SmsStore.setSenderCats(this, it.key, null) }; selected.clear(); reload() }
        s.button("Save", primary = true) { Sheet.back(root); cs.forEach { SmsStore.setSenderCats(this, it.key, picked.toSet().ifEmpty { null }) }; selected.clear(); reload() }
        s.show()
    }
    private fun needDefault() = Snack.show(root, "Make LIFE.OS your messages app to change messages", "Set") { if (!SmsRole.ask(this, REQ_ROLE)) startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Sheet.back(root)) return
        if (selected.isNotEmpty()) { selected.clear(); refresh(); return }
        if (searching) { toggleSearch(false); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    // List ----------------------------------------------------------------------------------------------
    inner class Adapter : BaseAdapter() {
        private var rows: List<Any> = emptyList()
        fun set(r: List<Any>) { rows = r; notifyDataSetChanged() }
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 3
        override fun getItemViewType(i: Int) = when (rows[i]) { is String -> 0; is Conv -> 1; else -> 2 }
        override fun isEnabled(i: Int) = rows[i] !is String
        override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
            val r = rows[i]
            if (r is String) return (cv as? TextView ?: TextView(this@MessagesActivity).apply { Theme.style(this, p.text3, 13f, Type.medium); setPadding(Theme.dpi(20), Theme.dpi(14), Theme.dpi(20), Theme.dpi(4)) }).apply { text = r }
            val v = cv as? ConvRow ?: ConvRow(this@MessagesActivity).apply { layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(76)) }
            if (r is Conv) {
                v.bindConv(r, r.key in selected)
                v.setOnClickListener { if (selected.isNotEmpty()) { if (!selected.remove(r.key)) selected.add(r.key); refresh() } else startActivity(ThreadActivity.intent(this@MessagesActivity, r, tab.takeIf { Cat.of(it) != null })) }
                v.setOnLongClickListener { if (!selected.remove(r.key)) selected.add(r.key); v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); refresh(); true }
            } else if (r is Msg) {
                v.bindMsg(this@MessagesActivity, r, query)
                v.setOnClickListener { startActivity(ThreadActivity.intent(this@MessagesActivity, r.thread, focus = r.key)) }
                v.setOnLongClickListener(null)
            }
            return v
        }
    }
}

/** Inbox row: picture, name, time, last message, categories, unread count, pin and mute marks. */
class ConvRow(ctx: Context) : LinearLayout(ctx) {
    private val p = Theme.p
    private val av = Avatar(ctx)
    private val title = TextView(ctx).apply { Theme.style(this, p.text1, 16f); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
    private val time = TextView(ctx).apply { Theme.style(this, p.text3, 12f); fontFeatureSettings = "tnum" }
    private val snip = TextView(ctx).apply { Theme.style(this, p.text2, 14f); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val tags = TextView(ctx).apply { Theme.style(this, p.text3, 12f, Type.medium); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
    private val badge = object : View(ctx) {
        var n = 0; var pin = false; var mute = false
        private val bp = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Theme.text(p.onAccent, 11f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
        override fun onDraw(c: Canvas) {
            var y = Theme.dp(12f)
            if (n > 0) { bp.color = p.accent; val r = Theme.dp(10); c.drawCircle(width - r, y, r, bp); c.drawText(if (n > 99) "99" else "$n", width - r, y - (tp.ascent() + tp.descent()) / 2, tp); y += Theme.dp(22) }
            if (pin) { Glyphs.draw(c, Glyphs.STAR, width - Theme.dp(10), y, Theme.dp(14), p.text3); y += Theme.dp(18) }
            if (mute) Glyphs.draw(c, Glyphs.BELL, width - Theme.dp(10), y, Theme.dp(14), p.text3)
        }
    }
    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(16), 0, Theme.dpi(12), 0)
        addView(av, LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; addView(title, LayoutParams(0, -2, 1f)); addView(time, LayoutParams(-2, -2).apply { leftMargin = Theme.dpi(8) }) })
        col.addView(snip, LayoutParams(-1, -2).apply { topMargin = Theme.dpi(2) })
        col.addView(tags, LayoutParams(-1, -2).apply { topMargin = Theme.dpi(2) })
        addView(col, LayoutParams(0, -2, 1f).apply { leftMargin = Theme.dpi(14) })
        addView(badge, LayoutParams(Theme.dpi(26), Theme.dpi(60)).apply { leftMargin = Theme.dpi(6) })
    }
    private fun bg(sel: Boolean) { background = if (sel) roundBg(p.accentSoft, 0f) else android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(p.surface3), null, null) }

    fun bindConv(c: Conv, sel: Boolean) {
        bg(sel)
        val unread = c.unread > 0
        title.text = c.name; title.typeface = if (unread) Type.semibold else Type.regular
        time.text = When.short(c.date); time.setTextColor(if (unread) p.accent else p.text3)
        snip.text = (if (c.lastOut) "You: " else "") + c.snippet.replace('\n', ' ')
        snip.setTextColor(if (unread) p.text1 else p.text2)
        tags.text = listOfNotNull(if (c.group) "Group · ${c.addresses.size}" else null, Sender.suffixLabel(c.suffix)?.takeIf { c.business }).plus(c.cats.filter { it != Cat.PERSONAL || c.group }.take(3).map { it.label }).joinToString(" · ")
        tags.visibility = if (tags.text.isEmpty()) View.GONE else View.VISIBLE
        av.ring = if (sel) p.accent else 0
        av.set(if (c.group) "${c.addresses.size}" else c.name, c.photo)
        badge.n = c.unread; badge.pin = c.pinned; badge.mute = c.muted; badge.invalidate()
    }

    fun bindMsg(ctx: Context, m: Msg, q: String) {
        bg(false)
        val name = if (Sender.isBusiness(m.address)) Sender.display(m.address) else me.khanamir.lifeos.phone.PhoneBook.lookup(ctx, m.address)?.name ?: m.address
        title.text = name; title.typeface = Type.regular
        time.text = When.short(m.date); time.setTextColor(p.text3)
        val body = m.body.replace('\n', ' ')
        val k = if (q.isNotEmpty()) body.lowercase().indexOf(q.lowercase()) else -1
        // Show the part around the match, with the match in bold.
        val start = if (k > 30) k - 24 else 0
        val shown = (if (start > 0) "…" else "") + body.substring(start)
        snip.text = if (k >= 0) SpannableString(shown).apply { val s = k - start + (if (start > 0) 1 else 0); setSpan(StyleSpan(Typeface.BOLD), s, (s + q.length).coerceAtMost(length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } else shown
        snip.setTextColor(p.text1)
        tags.text = if (m.incoming) "" else "You sent"; tags.visibility = if (tags.text.isEmpty()) View.GONE else View.VISIBLE
        av.ring = 0; av.set(name, null)
        badge.n = 0; badge.pin = false; badge.mute = false; badge.invalidate()
    }
}
