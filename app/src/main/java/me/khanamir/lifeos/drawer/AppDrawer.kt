package me.khanamir.lifeos.drawer

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.home.AppIconView
import me.khanamir.lifeos.home.DragSource
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.search.Search
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.ListRow
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.abs

class AppDrawer(ctx: Context, private val cb: HomeCallbacks, private val runAction: (Int) -> Unit) : FrameLayout(ctx) {
    private sealed class Row {
        class Header(val t: String) : Row()
        class Grid(val apps: List<AppEntry>) : Row()
        class One(val e: AppEntry) : Row()
        class Card(val title: String, val value: String) : Row()
        class Cmd(val r: Search.Result.Command) : Row()
        class Web(val q: String, val target: me.khanamir.lifeos.search.Elsewhere.Target = me.khanamir.lifeos.search.Elsewhere.WEB) : Row()
    }

    private val p = Theme.p
    private val repo = AppRepository.get(ctx)
    private val prefs = Prefs.get(ctx)
    private val field = EditText(ctx)
    private val tabsRow = LinearLayout(ctx)
    private val tabsScroll = HorizontalScrollView(ctx)
    private val list = ListView(ctx)
    private val scroller = FastScroller(ctx) { letter -> jumpTo(letter) }
    private var rows: List<Row> = emptyList()
    private var tab = "All"
    var vault = false; private set
    var isOpen = false; private set
    private val panel = LinearLayout(ctx)
    private val recents = RecentStrip(ctx, cb, onWallpaper = false) { close() }.also {
        it.background = roundBg(p.surface, 22f); it.setPadding(Theme.dpi(6), Theme.dpi(8), Theme.dpi(6), Theme.dpi(4)) }
    private var downY = 0f; private var downX = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2

    private val handle = View(ctx)
    private lateinit var bar: LinearLayout
    private val body = FrameLayout(ctx)
    private val headRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private var arrangedLand: Boolean? = null

    init {
        isClickable = true; visibility = GONE
        panel.orientation = LinearLayout.VERTICAL
        panel.background = GradientDrawable().apply { setColor(p.bg); val r = Theme.r(28f); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        panel.setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), 0)
        handle.background = roundBg(p.outlineStrong, 2f)

        bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(p.surface2, 26f); setPadding(Theme.dpi(8), 0, Theme.dpi(4), 0) }
        bar.addView(GlyphButton(ctx, Glyphs.SEARCH).apply { isClickable = false }, LinearLayout.LayoutParams(Theme.dpi(40), Theme.dpi(52)))
        Theme.style(field, p.text1, 16f); field.setHintTextColor(p.text3); field.hint = "Search, or try: note … · timer 25 · job dubai"
        field.background = null; field.isSingleLine = true; field.imeOptions = EditorInfo.IME_ACTION_GO
        field.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = rebuild()
        })
        field.setOnEditorActionListener { _, id, ev -> if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { runTop(); true } else false }
        bar.addView(field, LinearLayout.LayoutParams(0, Theme.dpi(52), 1f))
        bar.addView(GlyphButton(ctx, Glyphs.GEAR).apply { contentDescription = "Config"; setOnClickListener { close(); runAction(10) } })

        tabsRow.orientation = LinearLayout.HORIZONTAL
        tabsScroll.isHorizontalScrollBarEnabled = false; tabsScroll.addView(tabsRow)

        list.divider = null; list.selector = ColorDrawable(0); list.isVerticalScrollBarEnabled = false; list.overScrollMode = OVER_SCROLL_NEVER
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView?, s: Int) { if (s == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) hideKeyboard() }
            override fun onScroll(v: AbsListView?, a: Int, b: Int, c: Int) {}
        })
        body.addView(list, LayoutParams(-1, -1).apply { rightMargin = Theme.dpi(20) })
        body.addView(scroller, LayoutParams(Theme.dpi(24), -1, Gravity.END))
        if (prefs.recentDrawer == 0) recents.visibility = GONE
        arrange()
        addView(panel, LayoutParams(-1, -1))
    }


    /** Portrait: search, tabs, apps, recents stacked. Landscape: search and tabs share one row, recents shrink to icons. */
    private fun arrange() {
        val land = me.khanamir.lifeos.home.Metrics.landscape(context)
        if (arrangedLand == land) return
        arrangedLand = land
        listOf<View>(handle, bar, tabsScroll, body, recents, headRow).forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        panel.removeAllViews()
        if (land) {
            panel.setPadding(Theme.dpi(16), Theme.dpi(8), Theme.dpi(16), 0)
            headRow.addView(bar, LinearLayout.LayoutParams(0, Theme.dpi(46), 2f).apply { rightMargin = Theme.dpi(10) })
            headRow.addView(tabsScroll, LinearLayout.LayoutParams(0, Theme.dpi(46), 3f))
            panel.addView(headRow, LinearLayout.LayoutParams(-1, Theme.dpi(46)))
            panel.addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = Theme.dpi(4) })
            if (prefs.recentDrawer != 0) panel.addView(recents, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(2); bottomMargin = Theme.dpi(6) })
        } else {
            panel.setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), 0)
            panel.addView(handle, LinearLayout.LayoutParams(Theme.dpi(32), Theme.dpi(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Theme.dpi(12) })
            if (!prefs.drawerSearchBottom) panel.addView(bar, LinearLayout.LayoutParams(-1, Theme.dpi(52)))
            panel.addView(tabsScroll, LinearLayout.LayoutParams(-1, Theme.dpi(52)).apply { topMargin = Theme.dpi(8) })
            if (prefs.recentDrawer == 2) panel.addView(recents, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(8) })
            panel.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            // Thumb zone: recent apps and (optionally) the search bar sit at the bottom.
            if (prefs.recentDrawer == 1) panel.addView(recents, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(4) })
            if (prefs.drawerSearchBottom) panel.addView(bar, LinearLayout.LayoutParams(-1, Theme.dpi(52)).apply { topMargin = Theme.dpi(8); bottomMargin = Theme.dpi(8) })
        }
        recents.compact = land
    }

    override fun onConfigurationChanged(c: android.content.res.Configuration?) {
        super.onConfigurationChanged(c); arrange(); if (isOpen) { buildTabs(); rebuild() } else recents.refresh()
    }

    // Swipe down at the top of the list closes the drawer.
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.y; downX = e.x }
            MotionEvent.ACTION_MOVE -> {
                val atTop = list.childCount == 0 || (list.firstVisiblePosition == 0 && list.getChildAt(0).top >= 0)
                if (atTop && e.y - downY > slop && abs(e.y - downY) > abs(e.x - downX) * 1.5f) return true
            }
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> panel.translationY = (e.y - downY).coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (panel.translationY > height * 0.18f) close() else panel.animate().translationY(0f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
        }
        return true
    }

    fun open(search: Boolean = false, vaultMode: Boolean = false) {
        vault = vaultMode; isOpen = true; tab = if (vaultMode) "Vault" else "All"
        field.setText("")
        if (list.adapter == null) list.adapter = adapter
        buildTabs(); rebuild(); list.setSelection(0)
        if (prefs.recentDrawer != 0 && !vaultMode) recents.refresh() else recents.visibility = GONE
        visibility = VISIBLE
        panel.translationY = height.toFloat().coerceAtLeast(Theme.dp(400))
        panel.animate().translationY(0f).setDuration(Theme.ENTER + 40).setInterpolator(Theme.EASE).start()
        if (search || prefs.drawerKeyboard) { field.requestFocus(); field.postDelayed({ context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0) }, 180) }
    }

    fun close() {
        if (!isOpen) return
        isOpen = false; vault = false; hideKeyboard()
        panel.animate().translationY(height.toFloat()).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { visibility = GONE; panel.translationY = 0f }.start()
    }

    fun refresh() { if (isOpen) { buildTabs(); rebuild() } }

    private fun hideKeyboard() { context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0); field.clearFocus() }

    /** More columns when the phone is sideways. */
    private fun cols() = if (me.khanamir.lifeos.home.Metrics.landscape(context)) prefs.drawerCols + 3 else prefs.drawerCols
    private fun source(): List<AppEntry> = if (vault) repo.hiddenApps() else repo.visible()
    private fun main(): List<AppEntry> = source().filter { !it.isPrivate }

    private fun buildTabs() {
        tabsRow.removeAllViews()
        val names = ArrayList<String>()
        if (vault) names.add("Vault") else {
            names.add("All")
            if (repo.recent().isNotEmpty()) names.add("New")
            if (prefs.drawerTabs) {
                val cats = main().map { repo.categoryName(it.category) }.toSet()
                listOf("Social", "Productivity", "Games", "Audio", "Video", "Photos", "News", "Maps", "Accessibility", "Other").filter { it in cats }.forEach { names.add(it) }
            }
            if (source().any { it.isWork }) names.add("Work")
            if (repo.privateProfile() != null) names.add("Private")
        }
        if (tab !in names) tab = names.first()
        names.forEach { n ->
            val sel = n == tab
            tabsRow.addView(TextView(context).apply {
                Theme.style(this, if (sel) p.onAccent else p.text1, 14f, Type.medium); text = n; gravity = Gravity.CENTER
                setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0)
                background = if (sel) roundBg(p.accent, 20f) else roundBg(p.surface2, 20f)
                setOnClickListener { tab = n; buildTabs(); rebuild(); list.setSelection(0) }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(36)).apply { rightMargin = Theme.dpi(8); topMargin = Theme.dpi(8) })
        }
    }

    private fun filtered(): List<AppEntry> {
        val src = source().let { l -> if (!vault && Focus0.active(context)) l.filter { !me.khanamir.lifeos.data.Mindful.distracting(context, it) } else l }
        val apps = when (tab) {
            "Vault" -> src
            "All" -> src.filter { !it.isPrivate }
            "New" -> repo.recent().filter { !it.isPrivate }
            "Work" -> src.filter { it.isWork }
            "Private" -> src.filter { it.isPrivate }
            else -> src.filter { !it.isPrivate && repo.categoryName(it.category) == tab }
        }
        if (prefs.drawerSort == 1 && tab != "New") {
            val now = System.currentTimeMillis()
            val use = repo.usage(now - 14L * 86_400_000L, now)
            if (use.isNotEmpty()) return apps.sortedByDescending { use[it.pkg] ?: 0L }
        }
        return apps
    }

    private fun rebuild() {
        val q = field.text.toString().trim()
        val out = ArrayList<Row>()
        tabsScroll.visibility = if (q.isEmpty()) VISIBLE else GONE
        if (prefs.recentDrawer != 0 && !vault) recents.visibility = if (q.isEmpty() && recents.shown.isNotEmpty()) VISIBLE else GONE
        if (q.isNotEmpty()) {
            scroller.visibility = GONE
            // Command bar: "note …", "timer 25", "job react dubai"… comes first so Enter runs it.
            val doIt = me.khanamir.lifeos.search.Commands.parse(context, q, { msg -> me.khanamir.lifeos.ui.Snack.show(cb.overlay, msg) }, runAction)
            if (doIt.isNotEmpty()) { out.add(Row.Header("Do it")); doIt.forEach { out.add(Row.Cmd(it)) } }
            val res = Search.run(q, main())
            val apps = res.filterIsInstance<Search.Result.App>().map { it.e }
            res.forEach { r -> when (r) {
                is Search.Result.Calc -> out.add(Row.Card(r.expr, r.value))
                is Search.Result.Convert -> out.add(Row.Card(r.text, r.value))
                else -> {}
            } }
            if (apps.isNotEmpty()) { out.add(Row.Header("Apps")); apps.take(cols()).let { out.add(Row.Grid(it)) }; apps.drop(cols()).take(10).forEach { out.add(Row.One(it)) } }
            val cmds = res.filterIsInstance<Search.Result.Command>()
            if (cmds.isNotEmpty()) { out.add(Row.Header("Settings and actions")); cmds.forEach { out.add(Row.Cmd(it)) } }
            // Search elsewhere: the web and the Play Store always, the rest only if the app is installed.
            out.add(Row.Header(if (apps.isEmpty()) "Not on this phone. Search elsewhere" else "Search elsewhere"))
            me.khanamir.lifeos.search.Elsewhere.targets(context, q, noAppMatch = apps.isEmpty()).forEach { out.add(Row.Web(q, it)) }
        } else {
            val apps = filtered()
            if (tab == "Private") repo.privateProfile()?.let { u ->
                val locked = repo.isLocked(u)
                out.add(Row.Cmd(Search.Result.Command(if (locked) "Unlock Private space" else "Lock Private space",
                    if (locked) "Android asks for your screen lock" else "Hides these apps again until you unlock", null, -1, run = { repo.setLocked(u, !locked); postDelayed({ refresh() }, 600) })))
                if (locked) { out.add(Row.Header("Private space is locked")); rows = out; adapter.notifyDataSetChanged(); scroller.visibility = GONE; return }
            }
            val alpha = prefs.drawerSort == 0 || tab == "New"
            scroller.visibility = if (alpha && tab != "New" && apps.size > 20) VISIBLE else GONE
            if (prefs.drawerGrid) {
                if (alpha && tab != "New") {
                    apps.groupBy { letterOf(it) }.forEach { (letter, group) -> out.add(Row.Header(letter)); group.chunked(cols()).forEach { out.add(Row.Grid(it)) } }
                } else apps.chunked(cols()).forEach { out.add(Row.Grid(it)) }
            } else {
                var last = ""
                apps.forEach { e -> val l = letterOf(e); if (alpha && l != last && tab != "New") { out.add(Row.Header(l)); last = l }; out.add(Row.One(e)) }
            }
            if (!vault && Focus0.active(context)) out.add(0, Row.Header("Focus · ${me.khanamir.lifeos.widgets.Focus.remaining(prefs) ?: ""} left · distracting apps are resting"))
            if (apps.isEmpty()) out.add(Row.Header(if (vault) "Nothing hidden. Long-press an app and choose Hide." else "No apps here"))
            scroller.letters = out.filterIsInstance<Row.Header>().map { it.t }
        }
        rows = out
        adapter.notifyDataSetChanged()
    }

    private fun letterOf(e: AppEntry): String { val c = e.label.firstOrNull()?.uppercaseChar() ?: '#'; return if (c.isLetter()) c.toString() else "#" }

    private fun jumpTo(letter: String) {
        val i = rows.indexOfFirst { it is Row.Header && it.t == letter }
        if (i >= 0) list.setSelection(i)
    }

    private fun runTop() {
        when (val f = rows.firstOrNull { it !is Row.Header }) {
            is Row.Grid -> f.apps.firstOrNull()?.let { cb.launch(it, this); close() }
            is Row.One -> { cb.launch(f.e, this); close() }
            is Row.Cmd -> runCmd(f.r)
            is Row.Card -> copy(f.value)
            is Row.Web -> { close(); me.khanamir.lifeos.search.Elsewhere.open(context, f.target, f.q) { cb.startSafely(it) } }
            else -> {}
        }
    }

    private fun runCmd(r: Search.Result.Command) {
        performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
        r.run?.let { if (r.closeAfter) close(); it(); return }
        close(); if (r.intent != null) cb.startSafely(r.intent) else runAction(r.action)
    }
    private fun web(q: String) { close(); cb.startSafely(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)) }
    private fun copy(v: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("result", v.replace(",", "")))
        me.khanamir.lifeos.ui.Snack.show(this, "Copied $v")
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 6
        override fun getItemViewType(i: Int) = when (rows[i]) { is Row.Header -> 0; is Row.Grid -> 1; is Row.One -> 2; is Row.Card -> 3; is Row.Cmd -> 4; is Row.Web -> 5 }
        override fun isEnabled(i: Int) = false
        override fun getView(i: Int, convert: View?, parent: ViewGroup): View = when (val r = rows[i]) {
            is Row.Header -> TextView(context).apply { Theme.style(this, p.text3, 13f, Type.medium); text = r.t; setPadding(Theme.dpi(8), Theme.dpi(16), 0, Theme.dpi(4)) }
            is Row.Grid -> LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                r.apps.forEach { e -> addView(AppIconView(context, e, null, cb, DragSource.DRAWER, showLabel = true, labelColor = p.text1).apply {
                    setOnClickListener { cb.launch(e, this); close() } }, LinearLayout.LayoutParams(0, Theme.dpi(96), 1f)) }
                repeat(cols() - r.apps.size) { addView(View(context), LinearLayout.LayoutParams(0, Theme.dpi(96), 1f)) }
            }
            is Row.One -> ListRow(context, r.e.label, if (r.e.isWork) "Work" else null, null, false, repo.icon(r.e, Theme.dpi(28))).apply {
                layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(56)); setPadding(Theme.dpi(8), 0, Theme.dpi(8), 0)
                setOnClickListener { cb.launch(r.e, this); close() }
                setOnLongClickListener { cb.itemLongPress(this, null, r.e, DragSource.DRAWER); true }
            }
            is Row.Card -> ResultCard(context, r.title, r.value).apply { setOnClickListener { copy(r.value) } }
            is Row.Cmd -> ListRow(context, r.r.title, r.r.detail, Glyphs.GEAR, false).apply {
                layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(52)); setOnClickListener { runCmd(r.r) } }
            is Row.Web -> ListRow(context, r.target.label(r.q), r.target.detail, r.target.glyph, false).apply {
                layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(52)); setOnClickListener { close(); me.khanamir.lifeos.search.Elsewhere.open(context, r.target, r.q) { cb.startSafely(it) } } }
        }
    }

    private class ResultCard(ctx: Context, val title: String, val value: String) : View(ctx) {
        private val p = Theme.p
        init { isClickable = true; layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(96)) }
        override fun onDraw(c: Canvas) {
            val r = android.graphics.RectF(0f, Theme.dp(8), width.toFloat(), height.toFloat())
            c.drawRoundRect(r, Theme.r(20f), Theme.r(20f), Theme.fill(p.accentSoft))
            c.drawText(title, Theme.dp(20), r.top + Theme.dp(28), Theme.text(p.text2, 14f, tabular = true))
            c.drawText(value, Theme.dp(20), r.top + Theme.dp(66), Theme.text(p.text1, 30f, Type.semibold, tabular = true))
            Glyphs.draw(c, Glyphs.CALC, width - Theme.dp(28), r.centerY(), Theme.dp(20), p.text2)
        }
    }

    /** A–Z rail: drag to jump. */
    private class FastScroller(ctx: Context, val onPick: (String) -> Unit) : View(ctx) {
        var letters: List<String> = emptyList(); set(v) { field = v; invalidate() }
        private var hot = -1
        private val tp = Theme.text(Theme.p.text3, 10f, Type.medium).apply { textAlign = Paint.Align.CENTER }
        private val hp = Theme.text(Theme.p.accent, 13f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
        override fun onDraw(c: Canvas) {
            if (letters.isEmpty()) return
            val step = height.toFloat() / letters.size
            // When letters would overlap (landscape), draw every second or third one; touch still reaches all.
            val every = kotlin.math.ceil(Theme.dp(15) / step).toInt().coerceAtLeast(1)
            letters.forEachIndexed { i, l -> if (i % every == 0 || i == hot) c.drawText(if (i % every == 0 || i == hot) l else "·", width / 2f, step * (i + 0.6f), if (i == hot) hp else tp) }
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (letters.isEmpty()) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    val i = (e.y / (height.toFloat() / letters.size)).toInt().coerceIn(0, letters.size - 1)
                    if (i != hot) { hot = i; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); onPick(letters[i]); invalidate() }
                }
                else -> { hot = -1; invalidate() }
            }
            return true
        }
    }
}

private object Focus0 { fun active(ctx: android.content.Context) = me.khanamir.lifeos.widgets.Focus.active(Prefs.get(ctx)) }
