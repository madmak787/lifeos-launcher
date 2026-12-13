package me.khanamir.lifeos.drawer

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import me.khanamir.lifeos.data.Actions
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.home.AppIconView
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.GlyphButton
import me.khanamir.lifeos.ui.Glyphs
import me.khanamir.lifeos.ui.Ui
import java.util.Locale

/** The index: every app, plus a command line. */
class DrawerView(ctx: Context, private val cb: Callbacks) : FrameLayout(ctx) {
    private val reveal = me.khanamir.lifeos.home.ScanReveal(this)
    override fun dispatchDraw(c: android.graphics.Canvas) {
        val sc = reveal.before(c)
        super.dispatchDraw(c)
        reveal.after(c, sc)
    }

    interface Callbacks {
        fun launch(e: AppEntry, v: View)
        fun appMenu(e: AppEntry, v: View)
        fun runAction(action: Int, arg: Int = 0)
        fun startSafely(i: Intent)
        fun drawerClosed()
    }

    private class Command(val name: String, val desc: String, val run: (String) -> Unit)

    private sealed class Row {
        class Header(val text: String) : Row()
        class App(val e: AppEntry) : Row()
        class Apps(val list: List<AppEntry>) : Row()
        class Cmd(val c: Command, val arg: String) : Row()
        class Web(val q: String) : Row()
    }

    private val repo = AppRepository.get(ctx)
    private val prefs = Prefs.get(ctx)
    private val field = EditText(ctx)
    private val list = ListView(ctx)
    private val title = TextView(ctx)
    private var rows: List<Row> = emptyList()
    var vault = false
        private set
    var isOpen = false
        private set

    private fun settings(action: String) = { _: String -> cb.startSafely(Intent(action)) }

    private val commands = listOf(
        Command("settings", "Android settings", settings(Settings.ACTION_SETTINGS)),
        Command("wifi", "Wi-Fi settings", settings(Settings.ACTION_WIFI_SETTINGS)),
        Command("bt", "Bluetooth settings", settings(Settings.ACTION_BLUETOOTH_SETTINGS)),
        Command("battery", "Battery usage", settings(Intent.ACTION_POWER_USAGE_SUMMARY)),
        Command("display", "Display settings", settings(Settings.ACTION_DISPLAY_SETTINGS)),
        Command("sound", "Sound settings", settings(Settings.ACTION_SOUND_SETTINGS)),
        Command("dnd", "Do not disturb", settings("android.settings.ZEN_MODE_SETTINGS")),
        Command("apps", "All apps in Android settings", settings(Settings.ACTION_APPLICATION_SETTINGS)),
        Command("vault", "Hidden apps, after unlock") { cb.runAction(Actions.VAULT) },
        Command("focus", "Start a focus session, e.g. :focus 50") { a -> cb.runAction(Actions.FOCUS, a.trim().toIntOrNull() ?: 50) },
        Command("feed", "Signal feed") { cb.runAction(Actions.FEED) },
        Command("edit", "Edit home screen") { cb.runAction(Actions.EDIT) },
        Command("config", "LIFE.OS config") { cb.runAction(Actions.CONFIG) },
        Command("shade", "System notification shade") { cb.runAction(Actions.SHADE) }
    )

    init {
        setBackgroundColor(0xF2030709.toInt())
        isClickable = true
        visibility = GONE
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = me.khanamir.lifeos.ui.panelBackground(0xFF07110F.toInt(), 4f, Ui.withAlpha(Ui.accent, 0.6f))
            setPadding(Ui.dpi(4), 0, Ui.dpi(4), 0)
        }
        val prompt = GlyphButton(ctx, Glyphs.PROMPT, Ui.accent).apply { isClickable = false }
        Ui.style(field, Ui.T1, 16f, Fonts.mono)
        field.setHintTextColor(Ui.T3)
        field.hint = "SEARCH OR TYPE :COMMAND"
        field.background = null
        field.isSingleLine = true
        field.imeOptions = EditorInfo.IME_ACTION_GO
        field.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = rebuild()
        })
        field.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { runTop(); true } else false
        }
        val close = GlyphButton(ctx, Glyphs.CLOSE).apply { setOnClickListener { close() } }
        bar.addView(prompt, LinearLayout.LayoutParams(Ui.dpi(40), Ui.dpi(48)))
        bar.addView(field, LinearLayout.LayoutParams(0, Ui.dpi(48), 1f))
        bar.addView(close, LinearLayout.LayoutParams(Ui.dpi(40), Ui.dpi(48)))

        Ui.style(title, Ui.T3, 12f, Fonts.mono)
        title.setPadding(Ui.dpi(4), Ui.dpi(16), 0, Ui.dpi(4))

        list.divider = null
        list.selector = android.graphics.drawable.ColorDrawable(0)
        list.isVerticalScrollBarEnabled = false
        list.overScrollMode = OVER_SCROLL_NEVER
        list.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: android.widget.AbsListView?, s: Int) {
                if (s == android.widget.AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) hideKeyboard()
            }
            override fun onScroll(v: android.widget.AbsListView?, a: Int, b: Int, c: Int) {}
        })

        col.addView(bar, LinearLayout.LayoutParams(-1, Ui.dpi(48)))
        col.addView(title)
        col.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(col, LayoutParams(-1, -1))
        setPadding(Ui.dpi(24), Ui.dpi(16), Ui.dpi(24), 0)
    }

    fun open(vaultMode: Boolean = false) {
        vault = vaultMode
        isOpen = true
        if (list.adapter == null) list.adapter = adapter
        field.setText("")
        rebuild()
        visibility = VISIBLE
        alpha = 1f; translationY = 0f
        reveal.start()
        list.setSelection(0)
        if (prefs.drawerKeyboard && !vaultMode) {
            field.requestFocus()
            field.postDelayed({ context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0) }, 150)
        }
    }

    fun close() {
        if (!isOpen) return
        isOpen = false; vault = false
        hideKeyboard()
        animate().alpha(0f).translationY(Ui.dp(16)).setDuration(Ui.FAST).setInterpolator(Ui.EASE).withEndAction { visibility = GONE }.start()
        cb.drawerClosed()
    }

    private fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
        field.clearFocus()
    }

    fun refresh() { if (isOpen) rebuild() }

    private fun rebuild() {
        val q = field.text.toString().trim()
        val out = ArrayList<Row>()
        when {
            q.startsWith(":") -> {
                val word = q.drop(1).substringBefore(" ").lowercase(Locale.ROOT)
                val arg = q.substringAfter(" ", "")
                commands.filter { it.name.startsWith(word) }.forEach { out.add(Row.Cmd(it, arg)) }
                title.text = "Commands"
            }
            q.startsWith("?") -> {
                out.add(Row.Web(q.drop(1).trim()))
                title.text = "Web search in your browser. LIFE.OS itself has no internet access"
            }
            else -> {
                val source = if (vault) repo.hiddenApps() else repo.visible()
                val apps = if (q.isEmpty()) sorted(source) else source.mapNotNull { e -> score(e.label, q)?.let { it to e } }.sortedBy { it.first }.map { it.second }
                title.text = when {
                    vault -> "Vault · ${apps.size} hidden apps"
                    q.isEmpty() -> "${apps.size} apps"
                    apps.isEmpty() -> "No app matches. Press enter to search the web"
                    else -> "${apps.size} matches · enter opens the first"
                }
                if (prefs.drawerGrid) {
                    apps.chunked(4).forEach { out.add(Row.Apps(it)) }
                } else if (q.isEmpty() && prefs.drawerSort == 0) {
                    var last = ""
                    for (e in apps) {
                        val l = e.label.take(1).uppercase()
                        val letter = if (l.firstOrNull()?.isLetter() == true) l else "#"
                        if (letter != last) { out.add(Row.Header(letter)); last = letter }
                        out.add(Row.App(e))
                    }
                } else apps.forEach { out.add(Row.App(it)) }
                if (q.isNotEmpty() && apps.isEmpty()) out.add(Row.Web(q))
            }
        }
        rows = out
        adapter.notifyDataSetChanged()
    }

    private fun sorted(src: List<AppEntry>): List<AppEntry> {
        if (prefs.drawerSort != 1) return src
        val now = System.currentTimeMillis()
        val use = repo.usage(now - 14L * 86_400_000L, now)
        if (use.isEmpty()) return src
        return src.sortedByDescending { use[it.pkg] ?: 0L }
    }

    /** Lower is better; null = no match. Matches prefix, word initials, substring, then subsequence. */
    private fun score(label: String, q: String): Int? {
        val l = label.lowercase(Locale.ROOT); val s = q.lowercase(Locale.ROOT)
        if (l.startsWith(s)) return 0
        val initials = l.split(Regex("[\\s\\-_.]+")).filter { it.isNotEmpty() }.joinToString("") { it.take(1) }
        if (initials.startsWith(s)) return 1
        if (l.split(" ").any { it.startsWith(s) }) return 2
        if (l.contains(s)) return 3
        var i = 0
        for (ch in l) if (i < s.length && ch == s[i]) i++
        return if (i == s.length) 4 else null
    }

    private fun runTop() {
        val first = rows.firstOrNull { it !is Row.Header } ?: run {
            val q = field.text.toString().trim(); if (q.isNotEmpty()) webSearch(q); return
        }
        when (first) {
            is Row.App -> { cb.launch(first.e, this); close() }
            is Row.Apps -> first.list.firstOrNull()?.let { cb.launch(it, this); close() }
            is Row.Cmd -> { close(); first.c.run(first.arg) }
            is Row.Web -> webSearch(first.q)
            else -> {}
        }
    }

    private fun webSearch(q: String) {
        close()
        cb.startSafely(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q))
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(p: Int) = rows[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 5
        override fun getItemViewType(p: Int) = when (rows[p]) { is Row.Header -> 0; is Row.App -> 1; is Row.Apps -> 2; is Row.Cmd -> 3; is Row.Web -> 4 }
        override fun isEnabled(p: Int) = rows[p] !is Row.Header

        override fun getView(p: Int, convert: View?, parent: ViewGroup): View {
            return when (val r = rows[p]) {
                is Row.Header -> (convert as? TextView ?: TextView(context).apply {
                    Ui.style(this, Ui.T3, 12f, Fonts.mono); setPadding(Ui.dpi(4), Ui.dpi(16), 0, Ui.dpi(4))
                }).apply { text = r.text }
                is Row.App -> (convert as? AppRow ?: AppRow(context)).apply {
                    bind(r.e)
                    setOnClickListener { cb.launch(r.e, this); close() }
                    setOnLongClickListener { cb.appMenu(r.e, this); true }
                }
                is Row.Apps -> {
                    val ll = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    for (e in r.list) {
                        val v = AppIconView(context, e, true)
                        v.setOnClickListener { cb.launch(e, v); close() }
                        v.setOnLongClickListener { cb.appMenu(e, v); true }
                        ll.addView(v, LinearLayout.LayoutParams(0, Ui.dpi(96), 1f))
                    }
                    repeat(4 - r.list.size) { ll.addView(View(context), LinearLayout.LayoutParams(0, Ui.dpi(96), 1f)) }
                    ll
                }
                is Row.Cmd -> TextRow(context, ":" + r.c.name, r.c.desc).apply { setOnClickListener { close(); r.c.run(r.arg) } }
                is Row.Web -> TextRow(context, "Search the web", r.q).apply { setOnClickListener { webSearch(r.q) } }
            }
        }
    }

    /** List row: 32 dp icon, label, quiet work-profile tag. */
    private class AppRow(ctx: Context) : View(ctx) {
        var e: AppEntry? = null
        private val lp = Ui.text(Ui.T1, 16f)
        private val tag = Ui.text(Ui.T3, 12f, Fonts.mono).apply { textAlign = Paint.Align.RIGHT }
        init { isClickable = true; isLongClickable = true; layoutParams = android.widget.AbsListView.LayoutParams(-1, Ui.dpi(56)) }
        fun bind(entry: AppEntry) { e = entry; contentDescription = entry.label; invalidate() }
        override fun onDraw(c: Canvas) {
            val entry = e ?: return
            if (isPressed) c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), Ui.dp(10), Ui.dp(10), Ui.fill(Ui.S1))
            val s = Ui.dpi(32)
            val top = (height - s) / 2f
            c.drawBitmap(AppRepository.get(context).icon(entry, s), Ui.dp(4), top, null)
            val f = lp.fontMetrics
            c.drawText(entry.label, Ui.dp(52), height / 2f - (f.ascent + f.descent) / 2f, lp)
            if (entry.isWork) c.drawText("work", width - Ui.dp(4), height / 2f - (f.ascent + f.descent) / 2f, tag)
        }
        override fun setPressed(p: Boolean) { super.setPressed(p); invalidate() }
    }

    private class TextRow(ctx: Context, val a: String, val b: String) : View(ctx) {
        private val ap = Ui.text(Ui.T1, 15f, Fonts.mono)
        private val bp = Ui.text(Ui.T2, 13f)
        init { isClickable = true; layoutParams = android.widget.AbsListView.LayoutParams(-1, Ui.dpi(56)) }
        override fun onDraw(c: Canvas) {
            if (isPressed) c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), Ui.dp(10), Ui.dp(10), Ui.fill(Ui.S1))
            c.drawText(a, Ui.dp(4), height / 2f - Ui.dp(2), ap)
            c.drawText(b, Ui.dp(4), height / 2f + Ui.dp(16), bp)
        }
        override fun setPressed(p: Boolean) { super.setPressed(p); invalidate() }
    }
}
