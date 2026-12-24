package me.khanamir.lifeos

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.call.CallScreenActivity
import me.khanamir.lifeos.data.Actions
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Backup
import me.khanamir.lifeos.data.LayoutStore
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.News
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.icons.IconEngine
import me.khanamir.lifeos.icons.IconPacks
import me.khanamir.lifeos.lock.Locker
import me.khanamir.lifeos.standby.StandbyActivity
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg
import java.time.LocalDate

/** Config: every option, grouped. Changes apply when you return to the home screen. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private val p get() = Theme.p
    private val anchors = HashMap<String, View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this); prefs = Prefs.get(this)
        window.setBackgroundDrawable(ColorDrawable(p.bg)); window.statusBarColor = 0; window.navigationBarColor = 0
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        if (!p.dark) Theme.lightBars(window, nav = false)
        root = FrameLayout(this)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list); root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins -> val (t, b) = bars(ins); list.setPadding(Theme.dpi(20), t + Theme.dpi(8), Theme.dpi(20), b + Theme.dpi(32)); ins }
        setContentView(root)
        intent.getStringExtra("section")?.let { key -> page = CATS.firstOrNull { c -> key in c.keys }?.id }
        build()
        intent.getStringExtra("section")?.let { s -> scroll.post { anchors[s]?.let { scroll.smoothScrollTo(0, it.top - Theme.dpi(16)) } } }
    }

    @Suppress("DEPRECATION")
    private fun bars(ins: WindowInsets): Pair<Int, Int> = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { it.top to it.bottom } else ins.systemWindowInsetTop to ins.systemWindowInsetBottom

    override fun onResume() { super.onResume(); build(); try { me.khanamir.lifeos.status.BuddyOverlay.sync(this) } catch (_: Exception) {} }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            Sheet.back(root) -> {}
            query.isNotEmpty() -> { query = ""; build() }
            page != null -> { page = null; build(); scroll.post { scroll.scrollTo(0, 0) } }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // Pages ------------------------------------------------------------------------------------
    /**
     * Config opens on a short list of categories, most-used first, with a search box. A category shows only its own
     * sections; search looks through every setting's name and description, across all of them.
     */
    private class Cat(val id: String, val title: String, val about: String, val glyph: String, val sections: List<String>, val keys: List<String> = emptyList())
    private val CATS = listOf(
        Cat("look", "Look and wallpaper", "Theme, colours, live wallpaper for home and lock screen", Glyphs.SUN, listOf("Look", "Live wallpaper"), listOf("look", "wallpaper")),
        Cat("home", "Home screen", "Layout, icons, gestures, app drawer, recent apps, rotation", Glyphs.HOME, listOf("Home layout", "Icons", "Gestures", "App drawer", "Recent apps", "App Library", "Rotation")),
        Cat("notif", "Notifications and Control Center", "Status bar, tiles, news feed", Glyphs.BELL, listOf("Notifications and status bar", "Control Center", "News feed"), listOf("feed")),
        Cat("phone", "Phone and messages", "Calling, caller screen, caller photos, messages, spam", Glyphs.COMMENT, listOf("Phone", "Caller screen", "Messages", "Spam and telemarketers"), listOf("phone", "call", "messages", "spam")),
        Cat("sound", "Sounds", "Ringtone, notification, alarm and keypad tones", Glyphs.VOLUME, listOf("Sounds"), listOf("sounds")),
        Cat("music", "Music and standby", "Music visualizer, snake, standby and always-on", Glyphs.PLAY, listOf("Music visualizer", "Standby and always-on"), listOf("standby")),
        Cat("security", "Screen lock and privacy", "Gesture lock, intruder photo, permissions", Glyphs.LOCK, listOf("Screen lock", "Privacy and permissions")),
        Cat("extras", "Widgets and extras", "Widgets, weather, Play and Characters, moments", Glyphs.WIDGETS, listOf("Widgets", "Weather & speed widgets", "Play and Characters", "Moments")),
        Cat("wellbeing", "Wellbeing and memory", "Daily limits, focus, tidying memory", Glyphs.HEART, listOf("Mindful use", "Memory")),
        Cat("about", "Backup and about", "Back up or restore your setup, version, help", Glyphs.INFO, listOf("Backup", "About")),
    )
    private var page: String? = null
    private var query = ""
    private fun catOf(section: String) = CATS.firstOrNull { section in it.sections }?.id ?: "about"
    /** While a section is hidden its rows go here (never shown). */
    private val sink by lazy { LinearLayout(this) }
    private var pendingHead: Triple<String, String?, String?>? = null
    private var sectionMatches = false

    private fun home() {
        // Search through everything.
        val search = android.widget.EditText(this).apply {
            Theme.style(this, p.text1, 16f); hint = "Search settings"; setHintTextColor(p.text3); isSingleLine = true
            background = me.khanamir.lifeos.theme.Skin.field(22f); setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setText(query)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    val q = e?.toString()?.trim() ?: ""
                    if (q != query) { query = q; results() }
                }
            })
        }
        list.addView(search, LinearLayout.LayoutParams(-1, Theme.dpi(50)).apply { topMargin = Theme.dpi(4); bottomMargin = Theme.dpi(8) })
        list.addView(resultsBox, LinearLayout.LayoutParams(-1, -2))
        results()
    }
    private val resultsBox by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    /** The category list, or the settings that match the search. */
    private fun results() {
        val box = resultsBox; box.removeAllViews()
        val keepList = list
        list = box
        if (query.isEmpty()) {
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 24f) }
            CATS.forEachIndexed { i, c ->
                if (i > 0) card.addView(View(this).apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)).apply { leftMargin = Theme.dpi(64) })
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(18), Theme.dpi(14), Theme.dpi(18), Theme.dpi(14)); isClickable = true
                    background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(p.surface3), null, null)
                    setOnClickListener { page = c.id; build(); scroll.post { scroll.scrollTo(0, 0) } }
                    contentDescription = "${c.title}. ${c.about}"
                }
                r.addView(GlyphButton(this, c.glyph, p.accent).apply { isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(Theme.dpi(32), Theme.dpi(32)).apply { rightMargin = Theme.dpi(14) })
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                col.addView(TextView(this).apply { Theme.style(this, p.text1, 16f, Type.medium); text = c.title })
                col.addView(TextView(this).apply { Theme.style(this, p.text3, 13f); text = c.about; setPadding(0, Theme.dpi(2), 0, 0) })
                r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                r.addView(GlyphButton(this, Glyphs.CHEVRON, p.text3).apply { isClickable = false; isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(Theme.dpi(22), Theme.dpi(22)))
                card.addView(r)
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(8) })
        } else {
            all()
            if (list.childCount == 0) list.addView(TextView(this).apply { Theme.style(this, p.text3, 14f); text = "Nothing matches \"$query\""; setPadding(Theme.dpi(4), Theme.dpi(24), 0, 0) })
        }
        list = keepList
    }

    private fun changed() {
        prefs.bump(); AppRepository.get(this).clearIcons(); IconPacks.get(this).reset()
        Theme.init(this)
        val y = scroll.scrollY
        if (window.decorView.background is ColorDrawable) window.setBackgroundDrawable(ColorDrawable(p.bg))
        build(); scroll.post { scroll.scrollTo(0, y) }
    }

    // Building blocks ----------------------------------------------------------------------
    private var group: LinearLayout? = null

    private fun section(name: String, key: String? = null, note: String? = null) {
        if (query.isNotEmpty()) {
            // Search: the heading appears only above the first setting that matches (or for every one if its name does).
            pendingHead = Triple(name, key, note); group = null
            sectionMatches = name.contains(query, true)
            return
        }
        if (page != null && catOf(name) != page) { group = sink; sink.removeAllViews(); return }
        head(name, key, note)
    }
    private fun head(name: String, key: String?, note: String?) {
        val t = TextView(this).apply { Theme.style(this, p.accent, 14f, Type.semibold); text = name; setPadding(Theme.dpi(4), Theme.dpi(28), 0, Theme.dpi(10)) }
        list.addView(t); key?.let { anchors[it] = t }
        note?.let { list.addView(TextView(this).apply { Theme.style(this, p.text2, 13f); text = it; setLineSpacing(Theme.dp(3), 1f); setPadding(Theme.dpi(4), 0, Theme.dpi(4), Theme.dpi(10)) }) }
        group = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 24f) }
        list.addView(group, LinearLayout.LayoutParams(-1, -2))
    }

    private fun row(label: String, value: String? = null, desc: String? = null, danger: Boolean = false, switch: Boolean? = null, onTap: (() -> Unit)?) {
        if (query.isNotEmpty()) {
            if (!sectionMatches && !label.contains(query, true) && desc?.contains(query, true) != true) return
            pendingHead?.let { (n, k, no) -> head(n, k, no); pendingHead = null }
        }
        val g = group ?: return
        if (g === sink) return
        if (g.childCount > 0) g.addView(View(this).apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)).apply { leftMargin = Theme.dpi(20) })
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(20), Theme.dpi(14), Theme.dpi(20), Theme.dpi(14))
            if (onTap != null) { isClickable = true; setOnClickListener { onTap() }; background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(p.surface3), null, null) }
        }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        line.addView(TextView(this).apply { Theme.style(this, if (danger) p.danger else p.text1, 16f); text = label }, LinearLayout.LayoutParams(0, -2, 1f))
        if (switch != null) {
            // On/off rows show a switch that slides (and squashes as it lands) before the page updates.
            val sw = me.khanamir.lifeos.ui.SquashSwitch(this, switch)
            line.addView(sw, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Theme.dpi(12) })
            if (onTap != null) r.setOnClickListener { sw.flip(!switch) { onTap() } }
        } else value?.let { line.addView(TextView(this).apply { Theme.style(this, p.text2, 14f); text = it; gravity = Gravity.END }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Theme.dpi(12) }) }
        r.addView(line)
        desc?.let { r.addView(TextView(this).apply { Theme.style(this, p.text3, 13f); text = it; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(4), 0, 0) }) }
        g.addView(r)
    }

    private fun toggle(label: String, on: Boolean, desc: String? = null, set: (Boolean) -> Unit) = row(label, if (on) "On" else "Off", desc, switch = on) { set(!on); changed() }

    /** Tones of one kind: tap to hear, then Use to make it the phone's default. */
    private fun tonePicker(kind: me.khanamir.lifeos.sound.Tones.Kind) {
        val T = me.khanamir.lifeos.sound.Tones
        var sel = T.current(this, kind) ?: T.of(kind).first()
        val s = Sheet(root).title(kind.label, "Tap a tone to hear it, then Use")
        for (t in T.of(kind)) s.item(t.name, t.about, checked = t == T.current(this, kind), keepOpen = true) { sel = t; T.preview(this, t) }
        s.onDismiss { T.stopPreview() }
        s.button("Cancel") { T.stopPreview(); Sheet.back(root) }
        s.button("Use", primary = true) {
            T.stopPreview(); Sheet.back(root)
            if (!T.canSetDefault(this)) {
                Sheet(root).title("Allow LIFE.OS to change sounds", "Android asks you once: turn on \"Modify system settings\" for LIFE.OS, come back, and tap Use again.")
                    .button("Not now") { Sheet.back(root) }.button("Open settings", primary = true) { Sheet.back(root); T.askToSetDefaults(this) }.show()
                return@button
            }
            val pick = sel
            Thread { val ok = T.setDefault(this, pick); runOnUiThread { Snack.show(root, if (ok) "${pick.name} is now your ${kind.label.lowercase()}" else "Couldn't set the sound"); changed() } }.start()
        }
        s.show()
    }

    private fun choose(title: String, names: List<String>, cur: Int, set: (Int) -> Unit) {
        val s = Sheet(root).title(title)
        names.forEachIndexed { i, n -> s.item(n, checked = i == cur) { set(i); changed() } }
        s.show()
    }

    private fun pickApp(title: String, done: (String) -> Unit) {
        val repo = AppRepository.get(this)
        val s = Sheet(root).title(title)
        repo.visible().forEach { e -> s.item(e.label, icon = repo.icon(e, Theme.dpi(28))) { done(e.key); changed() } }
        s.show()
    }

    private fun gesture(label: String, name: String, cur: Int, set: (Int) -> Unit) {
        val repo = AppRepository.get(this)
        val v = if (cur == Actions.OPEN_APP) repo.find(prefs.gestureApp(name))?.label ?: "Open an app" else Actions.NAMES[cur]
        row(label, v) {
            choose(label, Actions.NAMES.toList(), cur) { i -> set(i); if (i == Actions.OPEN_APP) pickApp("$label opens") { prefs.setGestureApp(name, it) } }
        }
    }

    // Screen --------------------------------------------------------------------------------
    private fun build() {
        list.removeAllViews(); anchors.clear(); group = null; pendingHead = null
        val cat = CATS.firstOrNull { it.id == page }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (cat != null) bar.addView(GlyphButton(this, Glyphs.BACK).apply { contentDescription = "Back to all settings"; setOnClickListener { page = null; build(); scroll.post { scroll.scrollTo(0, 0) } } }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)).apply { rightMargin = Theme.dpi(4) })
        bar.addView(TextView(this).apply { Theme.style(this, p.text1, if (cat != null) 24f else 30f, Type.semibold); text = cat?.title ?: "Config"; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(GlyphButton(this, Glyphs.CLOSE).apply { contentDescription = "Close"; setOnClickListener { finish() } })
        list.addView(bar, LinearLayout.LayoutParams(-1, Theme.dpi(64)))
        if (cat == null) home() else all()
    }

    /** Every section, in its usual order; section() and row() show only the current category or search matches. */
    private fun all() {
        val repo = AppRepository.get(this)

        section("Home layout")
        row("Style", listOf("Grid", "List", "Minimal")[prefs.homeMode], "Grid: pages, widgets, folders. List: favourites with notification previews and a wave alphabet. Minimal: text only") {
            choose("Home style", listOf("Grid", "List", "Minimal"), prefs.homeMode) { prefs.homeMode = it } }
        row("Grid", "${prefs.cols} × ${prefs.rows}") {
            val opts = listOf(4 to 5, 4 to 6, 5 to 5, 5 to 6, 5 to 7, 6 to 6, 6 to 7, 4 to 7, 6 to 8)
            choose("Grid size", opts.map { "${it.first} columns × ${it.second} rows" }, opts.indexOf(prefs.cols to prefs.rows)) { i -> prefs.cols = opts[i].first; prefs.rows = opts[i].second; fitLayout() } }
        row("Dock", if (prefs.dockCount == 0) "Hidden" else "${prefs.dockCount} icons") { choose("Dock", (0..7).map { if (it == 0) "Hidden" else "$it icons" }, prefs.dockCount) { prefs.dockCount = it } }
        toggle("Dock background", prefs.dockBg) { prefs.dockBg = it }
        toggle("Search bar", prefs.searchBar, "Above the dock; opens search") { prefs.searchBar = it }
        row("Page transition", listOf("Slide", "Depth", "Fade")[prefs.transition]) { choose("Page transition", listOf("Slide", "Depth", "Fade"), prefs.transition) { prefs.transition = it } }
        toggle("Infinite scroll", prefs.infiniteScroll, "Swiping past the last page goes back to the first") { prefs.infiniteScroll = it }
        toggle("Lock layout", prefs.locked, "Stops moving, adding, removing and resizing. Long-press empty space to unlock") { prefs.locked = it }
        toggle("Unlocking needs fingerprint or PIN", prefs.lockNeedsAuth) { prefs.lockNeedsAuth = it }
        toggle("Add new apps to home", prefs.autoAddNew) { prefs.autoAddNew = it }
        row("Reset home layout", null, "Pages, widgets and dock go back to the default", danger = true) {
            Sheet(root).title("Reset home layout?", "Pages, widgets and dock go back to the default").hold("Hold to reset") { LayoutStore.clear(this); prefs.layoutVersion = 0; changed() }.item("Cancel") {}.show() }

        section("Look", key = "look")
        row("Quick looks", me.khanamir.lifeos.data.Looks.current(this) ?: "Custom", "Monk, Hacker, Studio or LIFE.OS: theme, font, corners, icons and badges in one tap. Layout untouched") {
            val s = Sheet(root).title("Quick looks", "Sets theme, accent, font, corners, icons, labels, badges and dimming. Your layout and apps stay as they are.")
            me.khanamir.lifeos.data.Looks.all.forEach { l -> s.item(l.name, l.blurb, checked = me.khanamir.lifeos.data.Looks.current(this) == l.name) { me.khanamir.lifeos.data.Looks.apply(this, l); changed(); Snack.show(root, "${l.name} look on", "Undo") { me.khanamir.lifeos.data.Looks.undo(this); changed() } } }
            if (me.khanamir.lifeos.data.Looks.canUndo(this)) s.button("Undo last look") { me.khanamir.lifeos.data.Looks.undo(this); changed() }
            s.show()
        }
        val lbs = listOf("Off", "Soft glow over your wallpaper", "Replace the wallpaper")
        row("Living background", lbs[prefs.livingBg.coerceIn(0, 2)], "Slow-drifting colour that follows the time of day (dawn, day, golden hour, night) and breathes with your music") { choose("Living background", lbs, prefs.livingBg) { prefs.livingBg = it } }
        run {
            val sk = me.khanamir.lifeos.theme.Skin.values()
            row("Interface style", if (prefs.uiStyle in 1..sk.size) sk[prefs.uiStyle - 1].label else "From the theme (${Theme.skin.label})", "How panels, cards, buttons, sheets and text fields are built: Flat, Soft (moulded), Glass or Paper. Each theme comes with its own") {
                val sh = Sheet(root).title("Interface style", "Changes every panel, card, sheet, search bar and text field")
                sh.item("From the theme", "Ember and Cloud are Soft; Aurora, Sage and Midnight are Glass; Garden and Blush are Paper", checked = prefs.uiStyle == 0) { prefs.uiStyle = 0; changed() }
                sk.forEachIndexed { i, s -> sh.item(s.label, s.blurb, checked = prefs.uiStyle == i + 1) { prefs.uiStyle = i + 1; changed() } }
                sh.show()
            }
        }
        row("Theme", Theme.PRESETS[prefs.theme.coerceIn(0, Theme.PRESETS.size - 1)], Theme.PRESET_BLURBS[prefs.theme.coerceIn(0, Theme.PRESETS.size - 1)]) {
            val sh = Sheet(root).title("Theme", "The newer themes bring their own accent; pick another under Accent if you like")
            Theme.PRESETS.forEachIndexed { i, n -> sh.item(n, Theme.PRESET_BLURBS[i], checked = i == prefs.theme) { prefs.theme = i; changed() } }
            sh.show()
        }
        toggle("Colours from wallpaper", prefs.wallpaperColors, "Material You on Android 12 and later; otherwise the wallpaper's main colour") { prefs.wallpaperColors = it }
        row("Accent", Theme.ACCENT_NAMES[prefs.accent.coerceIn(0, Theme.ACCENT_NAMES.size - 1)], "Used across LIFE.OS: buttons, highlights, rings, wallpapers and widgets") {
            choose("Accent", Theme.ACCENT_NAMES.toList(), prefs.accent) { prefs.accent = it; if (it == Theme.CUSTOM) pickColour() } }
        if (prefs.accent == Theme.CUSTOM) row("Your colour", null, "Tap to change") { pickColour() }
        toggle("Show wallpaper", prefs.wallpaper, "Off: a solid background in the theme colour") { prefs.wallpaper = it }
        if (prefs.wallpaper) row("Wallpaper dimming", "${prefs.scrim}%") { val o = listOf(0, 10, 20, 30, 40, 50, 60, 70, 80); choose("Wallpaper dimming", o.map { "$it%" }, o.indexOf(prefs.scrim)) { prefs.scrim = o[it] } }
        row("Font", Type.NAMES[prefs.font]) { choose("Font", Type.NAMES.toList(), prefs.font) { prefs.font = it } }
        row("Corners", if (prefs.cornersFine >= 0) "${prefs.cornersFine}%" else listOf("Square", "Slight", "Rounded", "Round", "Very round")[prefs.corners], "Square to round, for cards, sheets, buttons and widgets") { roundness() }

        section("Icons")
        row("Style", IconEngine.LOOKS[prefs.iconLook.coerceIn(0, IconEngine.LOOKS.size - 1)], if (prefs.themedIcons) "Themed icons are on; they take priority" else IconEngine.LOOK_BLURBS[prefs.iconLook.coerceIn(0, IconEngine.LOOKS.size - 1)]) {
            val sh = Sheet(root).title("Icon style", "Apps with a monochrome icon get a crisp glyph; others keep their own picture")
            IconEngine.LOOKS.forEachIndexed { i, n -> sh.item(n, IconEngine.LOOK_BLURBS[i], checked = i == prefs.iconLook) { prefs.iconLook = i; if (i > 0) prefs.themedIcons = false; changed() } }
            sh.show()
        }
        toggle("Follow corner roundness", prefs.iconFollowCorners, "Icon shape uses the same roundness as the rest of LIFE.OS") { prefs.iconFollowCorners = it }
        if (!prefs.iconFollowCorners) row("Shape", IconEngine.SHAPES[prefs.iconShape]) { choose("Icon shape", IconEngine.SHAPES.toList(), prefs.iconShape) { prefs.iconShape = it } }
        toggle("Themed icons", prefs.themedIcons, "Uses each app's monochrome icon, tinted to match the theme") { prefs.themedIcons = it }
        val packs = IconPacks.get(this).installed()
        row("Icon pack", packs.firstOrNull { it.pkg == prefs.iconPack }?.label ?: "None", "Any ADW or Nova icon pack") {
            choose("Icon pack", listOf("None") + packs.map { it.label }, packs.indexOfFirst { it.pkg == prefs.iconPack } + 1) { prefs.iconPack = if (it == 0) "" else packs[it - 1].pkg } }
        row("Icon size", "${prefs.iconSize}%") { val o = listOf(80, 90, 100, 110, 120, 130); choose("Icon size", o.map { "$it%" }, o.indexOf(prefs.iconSize)) { prefs.iconSize = o[it] } }
        toggle("Labels", prefs.labels) { prefs.labels = it }
        row("Notification badges", listOf("Off", "Dot", "Count")[prefs.badge], "Needs notification access") { choose("Badges", listOf("Off", "Dot", "Count"), prefs.badge) { prefs.badge = it } }

        section("Gestures")
        gesture("Swipe up", "up", prefs.gUp) { prefs.gUp = it }
        gesture("Swipe down", "down", prefs.gDown) { prefs.gDown = it }
        gesture("Double tap", "double", prefs.gDouble) { prefs.gDouble = it }
        gesture("Pinch in", "pinch", prefs.gPinchIn) { prefs.gPinchIn = it }
        gesture("Pinch out", "pinch", prefs.gPinchOut) { prefs.gPinchOut = it }
        gesture("Two-finger swipe up", "two", prefs.gTwoUp) { prefs.gTwoUp = it }
        gesture("Two-finger swipe down", "two", prefs.gTwoDown) { prefs.gTwoDown = it }
        gesture("Home button while home", "home", prefs.gHome) { prefs.gHome = it }
        row("Icon swipe actions", null, "Long-press a home icon → Edit → Swipe-up action. Folders can be Covers: tap opens the first app, swipe up opens the folder", onTap = null)

        section("App drawer")
        toggle("Grid", prefs.drawerGrid, "Off shows a list") { prefs.drawerGrid = it }
        if (prefs.drawerGrid) row("Columns", "${prefs.drawerCols}") { choose("Columns", (3..6).map { "$it" }, prefs.drawerCols - 3) { prefs.drawerCols = it + 3 } }
        row("Sort", if (prefs.drawerSort == 0) "A to Z" else "Most used") { choose("Sort", listOf("A to Z", "Most used (needs usage access)"), prefs.drawerSort) { prefs.drawerSort = it } }
        toggle("Category tabs", prefs.drawerTabs, "Games, social, productivity… from Android's own app categories") { prefs.drawerTabs = it }
        toggle("Open keyboard with drawer", prefs.drawerKeyboard) { prefs.drawerKeyboard = it }
        toggle("Search bar at the bottom", prefs.drawerSearchBottom, "Within thumb reach on tall phones") { prefs.drawerSearchBottom = it }

        section("Recent apps", note = "Suggested picks apps for right now from your own habits: time of day, weekday or weekend, what you just opened, and whether headphones are on. Worked out on the phone; switch between Suggested and Recent on the row itself.")
        row("Row shows", if (prefs.recentMode == 1) "Suggested for now" else "Recent apps", "Suggestions need about 20 launches first; until then you see recent apps") {
            choose("Row shows", listOf("Recent apps", "Suggested for now"), prefs.recentMode) { prefs.recentMode = it; me.khanamir.lifeos.data.Suggest.invalidate() } }
        row("Forget learned habits", null, "Clears LIFE.OS's own launch log used for suggestions") {
            Sheet(root).title("Forget learned habits?", "Suggestions start learning again from your next launches. Android's usage history isn't touched.")
                .button("Cancel") {}.button("Forget", primary = true) { me.khanamir.lifeos.data.Suggest.clear(this); Snack.show(root, "Habits forgotten") }.show() }
        val places = listOf("Off", "Bottom of the drawer (thumb reach)", "Top of the drawer")
        row("In the app drawer", places[prefs.recentDrawer]) { choose("Recent apps in the drawer", places, prefs.recentDrawer) { prefs.recentDrawer = it } }
        toggle("Row above the dock", prefs.recentHome, "Grid home only. Your recent apps one tap away on the home screen") { prefs.recentHome = it }
        row("How many", "${prefs.recentCount}", "Five fit across; more scroll sideways") { choose("How many recent apps", (4..10).map { "$it" }, prefs.recentCount - 4) { prefs.recentCount = it + 4 } }
        toggle("Labels", prefs.recentLabels) { prefs.recentLabels = it }
        toggle("Include apps opened elsewhere", prefs.recentUsage, if (repo.hasUsageAccess()) "Uses Android's usage data, which stays on the phone" else "Needs usage access (see Privacy). Until then, only apps opened from LIFE.OS count") { prefs.recentUsage = it }
        row("Clear recent apps", null, "Forgets LIFE.OS's own launch history") { repo.clearRecents(); Snack.show(root, "Recent apps cleared") }
        row("Hidden apps", "${prefs.hidden.size}", "They live in the vault, behind your fingerprint or PIN") {
            val s = Sheet(root).title("Hidden apps", "Tap to unhide")
            repo.hiddenApps().forEach { e -> s.item(e.label, "Unhide", icon = repo.icon(e, Theme.dpi(28))) { prefs.hidden = prefs.hidden - e.key; changed() } }
            if (repo.hiddenApps().isEmpty()) s.note("Nothing hidden")
            s.show()
        }

        row("Unlock animation", listOf("Off", "Fingerprint scan", "Face scan")[prefs.unlockFx], "Plays around Android's own fingerprint or face prompt for the vault, app lock and layout unlock") {
            choose("Unlock animation", listOf("Off", "Fingerprint scan", "Face scan"), prefs.unlockFx) { prefs.unlockFx = it } }
        row("App lock", "${prefs.lockedApps.size} apps", "Chosen apps ask for fingerprint or PIN when opened from LIFE.OS. Apps opened from notifications or recents aren't covered; Android doesn't let a launcher guard those") {
            val s = Sheet(root).title("App lock", "Tick apps that should ask for unlock")
            repo.visible().forEach { e -> s.toggle(e.label, { e.key in prefs.lockedApps }, { prefs.lockedApps = if (e.key in prefs.lockedApps) prefs.lockedApps - e.key else prefs.lockedApps + e.key }, repo.icon(e, Theme.dpi(28))) }
            s.onDismiss { changed() }.button("Done", primary = true) { Sheet.back(root) }.show()
        }

        section("Notifications and status bar")
        row("Status bar", listOf("Android's", "LIFE.OS bar", "Hidden")[prefs.statusBar], "LIFE.OS bar shows time, notification icons, Wi-Fi, mobile data and battery; pull it down for Android's shade") {
            choose("Status bar", listOf("Android's", "LIFE.OS bar", "Hidden"), prefs.statusBar) { prefs.statusBar = it } }
        if (prefs.statusBar == 1) {
            val pals = listOf("knight", "mage", "rogue", "barbarian", "skeleton", "robot", "bot", "fox", "cubey")
            val bname = prefs.statusBuddy.let { b -> if (b.startsWith("peek:")) (me.khanamir.lifeos.status.Peekers.kind(b.removePrefix("peek:"))?.name ?: "") + " (peeking)" else b.ifBlank { "None" }.replaceFirstChar { it.uppercase() } }
            row("Battery buddy", bname, "Peeking: hides behind the battery with its paws on top, beams while charging, sinks down worried when low. Or a character standing beside it") {
                val sh = Sheet(root).title("Battery buddy", "Peeking buddies hide behind the battery; the others stand beside it")
                me.khanamir.lifeos.status.Peekers.KINDS.forEach { k -> sh.item("${k.name}, peeking", checked = prefs.statusBuddy == "peek:${k.id}") { prefs.statusBuddy = "peek:${k.id}"; changed(); me.khanamir.lifeos.status.BuddyOverlay.sync(this) } }
                sh.item("None", checked = prefs.statusBuddy.isBlank()) { prefs.statusBuddy = ""; changed(); me.khanamir.lifeos.status.BuddyOverlay.sync(this) }
                pals.forEach { id -> sh.item(id.replaceFirstChar { it.uppercase() }, checked = prefs.statusBuddy == id) { prefs.statusBuddy = id; changed(); me.khanamir.lifeos.status.BuddyOverlay.sync(this) } }
                sh.show()
            }
            if (prefs.statusBuddy.isNotBlank()) {
                val ok = me.khanamir.lifeos.status.BuddyOverlay.allowed(this)
                toggle("Buddy over all apps", prefs.buddyEverywhere && ok, "Sits in Android's status-bar row, left of the battery, in every app. Moves for a few seconds when the battery changes, then holds still; hides in full-screen apps. Needs Display over other apps") { on ->
                    if (on && !ok) { startSafely(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))); prefs.buddyEverywhere = true }
                    else prefs.buddyEverywhere = on
                    me.khanamir.lifeos.status.BuddyOverlay.sync(this)
                }
                if (prefs.buddyEverywhere && ok) row("Buddy position", "${prefs.buddyOffset} dp from the right", "Move it until it sits just left of Android's battery icon") {
                    val opts = listOf(48, 64, 80, 96, 112, 128, 144, 160, 180, 200)
                    choose("Distance from the right edge", opts.map { "$it dp" }, opts.indexOf(prefs.buddyOffset).coerceAtLeast(3)) { prefs.buddyOffset = opts[it]; me.khanamir.lifeos.status.BuddyOverlay.sync(this) }
                }
            }
            row("Bar height", "${prefs.statusHeight} dp", "Taller gives the buddy more room") {
                choose("Bar height", listOf("Slim (26 dp)", "Normal (32 dp)", "Tall (38 dp)", "Extra tall (44 dp)"), listOf(26, 32, 38, 44).indexOf(prefs.statusHeight).coerceAtLeast(1)) { prefs.statusHeight = listOf(26, 32, 38, 44)[it] } }
            row("Side margins", "${prefs.statusMargin} dp", "Space at the left and right edges, for rounded screen corners") {
                choose("Side margins", listOf("Tight (8 dp)", "Normal (12 dp)", "Roomy (16 dp)", "Wide (24 dp)"), listOf(8, 12, 16, 24).indexOf(prefs.statusMargin).coerceAtLeast(1)) { prefs.statusMargin = listOf(8, 12, 16, 24)[it] } }
        }
        val nOn = SignalService.isEnabled(this)
        row("Notification access", if (nOn) "Allowed" else "Off", "For the notification panel, badges, list-home previews and media controls") {
            startSafely(if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, SignalService.component(this).flattenToString()) else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

        if (News.available(this)) {
            section("News feed", key = "feed", note = "Swipe right on the first home page. Lists come from dev.to, Hacker News, GitHub, Lobsters, Reddit and the job boards listed in the Jobs tab, loaded while the feed is open. Daily job alerts (off by default) check the same job boards in the background. Nothing about you is sent.")
            toggle("Daily job alerts", prefs.jobAlerts, "One notification a day with new jobs matching your Jobs preferences") {
                prefs.jobAlerts = it
                if (it && !me.khanamir.lifeos.feed.JobAlerts.canNotify(this)) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 41)
                me.khanamir.lifeos.widgets.Utility.scheduleAlerts(this)
            }
            toggle("News feed", prefs.feedOn) { prefs.feedOn = it }
            row("dev.to tags", prefs.feedTags, "Comma separated; the first five are fetched") {
                Sheet(root).title("dev.to tags").input("react, nextjs, laravel", prefs.feedTags) { prefs.feedTags = it; changed() }.show() }
            toggle("World trends in Trending", prefs.trendsWorld, "Google's trending searches and Wikipedia's news and most-read, below the tech trends") { prefs.trendsWorld = it }
            row("Trending country", prefs.trendsGeo, "Two-letter code for Google's trending searches: IN, AE, US, GB…") {
                Sheet(root).title("Trending country", "Two-letter code").input("IN", prefs.trendsGeo) { v -> val c = v.trim().uppercase().take(2); if (c.length == 2) { prefs.trendsGeo = c; changed() } }.show() }
            row("Subreddits", prefs.feedSubs, "Comma separated, up to ten") {
                Sheet(root).title("Subreddits").input("programming, webdev", prefs.feedSubs) { prefs.feedSubs = it; changed() }.show() }
            row("Sources", News.SOURCES.filterKeys { it in prefs.feedSources }.values.joinToString(", ").ifBlank { "None" }) {
                val s = Sheet(root).title("Sources")
                News.SOURCES.forEach { (k, n) -> s.toggle(n, { k in prefs.feedSources }, { prefs.feedSources = if (k in prefs.feedSources) prefs.feedSources - k else prefs.feedSources + k }) }
                s.onDismiss { changed() }.button("Done", primary = true) { Sheet.back(root) }.show()
            }
        }

        section("Rotation")
        val rots = listOf("Follow Android's auto-rotate", "Always portrait", "Always landscape")
        row("Home screen rotation", rots[prefs.rotation.coerceIn(0, 2)], "Following Android: turns with the phone when auto-rotate is on, and stays put (portrait or landscape) when you lock rotation") {
            choose("Home screen rotation", rots, prefs.rotation) { prefs.rotation = it } }

        section("App Library")
        toggle("Swipe left past the last page", prefs.libraryOn, "Opens the App Library: apps sorted into folders like Entertainment, Shopping, Food, UPI and Banking. With infinite scroll on, use a gesture set to App Library instead") { prefs.libraryOn = it }

        section("Control Center", note = "Swipe down on the home screen. Android doesn't let any app replace its own notification shade; pull down again at the top of Control Center to open it.")
        toggle("Brightness slider", prefs.ccSliders, "Needs \"Modify system settings\" the first time you use it") { prefs.ccSliders = it }
        toggle("Volume sliders", prefs.ccVolumes, "Media, ring and alarm") { prefs.ccVolumes = it }
        toggle("Group notifications by app", prefs.ccGroupApps) { prefs.ccGroupApps = it }
        toggle("Little characters", prefs.ccCritters, "Eight characters play little scenes while Control Center is open: peeking, chases, hide and seek, naps, balloons. Tap one to make it jump") { prefs.ccCritters = it }
        toggle("Pull down again for Android's shade", prefs.ccPullShade) { prefs.ccPullShade = it }
        row("Tiles", "${prefs.ccTiles.split(",").count { it.isNotBlank() }}", "Pick tiles with the pencil at the top of Control Center. Long-press a tile for its full settings", onTap = null)

        section("Sounds", key = "sounds", note = "LIFE.OS's own soft tones: kalimba, marimba, glass bells, vibraphone and warm keys, made for LIFE.OS. Pick one and LIFE.OS adds it to your phone's sound lists and makes it the phone's default, so calls, messages, other apps and your alarm clock use it.")
        for (k in me.khanamir.lifeos.sound.Tones.Kind.values())
            row(k.label, me.khanamir.lifeos.sound.Tones.current(this, k)?.name ?: "Phone's own", null) { tonePicker(k) }
        row("Keypad sound", if (prefs.keypadSound == "soft") "Soft taps" else "Classic beeps", "What Life Call's keypad plays. Android's \"Dial pad tones\" switch turns both off") {
            choose("Keypad sound", listOf("Soft taps", "Classic beeps"), if (prefs.keypadSound == "soft") 0 else 1) { prefs.keypadSound = if (it == 0) "soft" else "classic"; changed() } }
        row("Add all to the phone's sound lists", null, "Every LIFE.OS tone also shows up in Android's own sound pickers and in other apps' sound settings (WhatsApp, the clock app and so on)") {
            Thread { val n = me.khanamir.lifeos.sound.Tones.ALL.count { me.khanamir.lifeos.sound.Tones.install(this, it) != null }
                runOnUiThread { Snack.show(root, if (n > 0) "$n tones added to your phone's sound lists" else "Couldn't add the tones") } }.start() }

        section("Play and Characters", note = "Their own screens, opened from their buttons in Notifications (next to Snake): Play has NES, Game Boy and Game Boy Color games with saves for each game; Characters shows up to four animated characters on your wallpaper. They're no longer pages after your home pages. To move or hide their buttons, edit the tiles in Notifications.")
        row("Open Play", null, "Your games") { me.khanamir.lifeos.extras.ExtraScreen.open(this, me.khanamir.lifeos.extras.PlayActivity::class.java) }
        row("Open Characters", me.khanamir.lifeos.pals.PalsPage.names(prefs), "Choose who is on it with the Characters chip on that screen") { me.khanamir.lifeos.extras.ExtraScreen.open(this, me.khanamir.lifeos.extras.PalsActivity::class.java) }

        section("Moments", note = "At most one a day, dismissed with a tap: a morning greeting with today's tasks, a one-question journal at night (saved to Notes), and a weekly review on Sunday evening.")
        toggle("Morning, night and weekly moments", prefs.moments) { prefs.moments = it }
        row("Your name", prefs.userName.ifBlank { "Not set" }, "For the morning greeting. Stays on this phone") {
            Sheet(root).title("Your name").input("MAK", prefs.userName) { prefs.userName = it.trim(); changed() }.show() }

        if (me.khanamir.lifeos.feed.News.available(this)) {
            section("Weather & speed widgets", note = "Weather, air quality and sunrise come from Open-Meteo (open-meteo.com, CC BY 4.0) for the city you set, once an hour. Speed tests use Cloudflare's public speed-test servers (speed.cloudflare.com). Both run in the background only while one of these widgets is on your home screen.")
            row("City", me.khanamir.lifeos.widgets.Utility.city(this)?.let { "${it.name}${if (it.region.isNotBlank()) ", ${it.region}" else ""}" } ?: "Not set", "Type your city, or use your location once (not tracked)") {
                me.khanamir.lifeos.widgets.Utility.pickCity(root, this) { changed() }
            }
            toggle("Show °F", prefs.useFahrenheit) { prefs.useFahrenheit = it }
            row("Automatic speed test", if (prefs.speedEveryHours == 0) "Off" else "Every ${prefs.speedEveryHours}h", "Each test uses about 3 to 40 MB") {
                choose("Automatic speed test", listOf("Only when I tap", "Every hour", "Every 2 hours", "Every 4 hours", "Every 6 hours", "Every 12 hours"), listOf(0, 1, 2, 4, 6, 12).indexOf(prefs.speedEveryHours).coerceAtLeast(0)) {
                    prefs.speedEveryHours = listOf(0, 1, 2, 4, 6, 12)[it]; me.khanamir.lifeos.widgets.Utility.schedule(this) }
            }
            toggle("Automatic tests on Wi-Fi only", prefs.speedWifiOnly, "Off: also on mobile data") { prefs.speedWifiOnly = it; me.khanamir.lifeos.widgets.Utility.schedule(this) }
        }

        section("Memory", note = "LIFE.OS frees its own image and lyrics caches each time you lock the phone, and whenever Android asks for memory back. It doesn't close other apps: Android would restart them at once, using more battery, and they'd open slower.")
        toggle("Tidy on lock", prefs.tidyOnLock, if (me.khanamir.lifeos.Tidy.lastFreedKb > 0) "Last tidy freed ${me.khanamir.lifeos.Tidy.lastFreedKb / 1024} MB" else "Runs when the screen turns off. Needs notification access") { prefs.tidyOnLock = it }

        section("Mindful use", note = "Long-press any app → Daily limit. Opening it from LIFE.OS shows a short breathing pause with how long you've used it today. During a focus session, distracting apps rest: dimmed on home, hidden from the drawer, their notifications held in Control Center.")
        row("Apps with limits", "${me.khanamir.lifeos.data.Mindful.limits(prefs).length()}") {
            val o = me.khanamir.lifeos.data.Mindful.limits(prefs); val s = Sheet(root).title("Daily limits", "Tap to remove")
            o.keys().asSequence().toList().forEach { pk -> val e = repo.findByPackage(pk); s.item(e?.label ?: pk, if (o.optInt(pk) == 0) "Pause only" else "${o.optInt(pk)} min", icon = e?.let { repo.icon(it, Theme.dpi(28)) }) { me.khanamir.lifeos.data.Mindful.setLimit(prefs, pk, null); changed() } }
            if (o.length() == 0) s.note("None yet. Long-press an app → Daily limit")
            s.show()
        }
        row("Rest during focus", prefs.focusRestFolders.joinToString(", ") { me.khanamir.lifeos.drawer.Library.name(this, it) }.ifBlank { "Only apps with limits" }) {
            val s = Sheet(root).title("Rest during focus", "Folders from the App Library, plus every app with a limit")
            listOf("social", "entertainment", "games", "shopping", "food", "news", "quick").forEach { id -> s.toggle(me.khanamir.lifeos.drawer.Library.name(this, id), { id in prefs.focusRestFolders }, { prefs.focusRestFolders = if (id in prefs.focusRestFolders) prefs.focusRestFolders - id else prefs.focusRestFolders + id; me.khanamir.lifeos.data.Mindful.invalidate() }) }
            s.onDismiss { changed() }.button("Done", primary = true) { Sheet.back(root) }.show()
        }
        toggle("Do not disturb during focus", prefs.focusDnd, "Needs Do not disturb access") { prefs.focusDnd = it
            if (it && getSystemService(android.app.NotificationManager::class.java)?.isNotificationPolicyAccessGranted != true) startSafely(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }

        section("Music visualizer", note = "Double-tap to close, swipe left or right to change the look, long-press for the full list, tap the sun in the corner for brightness. 11 looks: Groove, Snake, and nine more, including Vortex and Kaleido, which zoom into their own picture forever. Shows while anything plays, in any app. Android doesn't let apps draw while the screen is off, so on lock it turns the screen back on, dim and nearly all black, and lets it sleep 20 seconds after the music stops.")
        row("Style", me.khanamir.lifeos.standby.Viz.NAMES[prefs.musicStyle.coerceIn(0, me.khanamir.lifeos.standby.Viz.NAMES.size - 1)], "Change it on the music screen with the arrows on the right, or swipe") { choose("Visualizer style", me.khanamir.lifeos.standby.Viz.NAMES.indices.map { "${me.khanamir.lifeos.standby.Viz.NAMES[it]}: ${me.khanamir.lifeos.standby.Viz.ABOUT[it]}" }, prefs.musicStyle) { prefs.musicStyle = it } }
        toggle("Auto-change style", prefs.vizAuto, "A new visualizer every 32 beats") { prefs.vizAuto = it }
        toggle("Show every time I lock the phone while music plays", prefs.snakeOnLock, if (!me.khanamir.lifeos.feed.SignalService.isEnabled(this)) "Needs notification access (to see what plays in other apps)" else if (!me.khanamir.lifeos.standby.SnakeOnLock.canFullScreen(this)) "Needs \"Full screen notifications\" for LIFE.OS: tap to allow" else "Uses more battery while music plays with the screen locked") {
            prefs.snakeOnLock = it
            if (it) {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 41)
                if (!me.khanamir.lifeos.standby.SnakeOnLock.canFullScreen(this)) startSafely(Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", android.net.Uri.parse("package:$packageName")))
                else if (!me.khanamir.lifeos.feed.SignalService.isEnabled(this)) startSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        toggle("Sync to music", prefs.snakeRealBars && me.khanamir.lifeos.standby.Spectrum.granted(this), "Recommended: the visuals hit on the real beat. Reads the sound the phone plays through Android's audio Visualizer, which Android puts behind the microphone permission; LIFE.OS records nothing. Off: a steady made-up beat") {
            prefs.snakeRealBars = it
            if (it && !me.khanamir.lifeos.standby.Spectrum.granted(this)) requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 42)
        }
        toggle("Dance to music in the room", prefs.snakeMic, "When the phone itself plays nothing, the visualizer listens through the microphone and follows a speaker or party nearby. Levels only: nothing is recorded, saved or sent. Android shows its green mic dot while it listens") {
            prefs.snakeMic = it
            if (it && !me.khanamir.lifeos.standby.Spectrum.granted(this)) requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 42)
        }
        row("Lyrics language", if (prefs.lyricsAnyScript) "Any" else "Hindi and English", "Hindi and English: only lyrics written in Devanagari or English letters (including romanised Hindi). Any: also Urdu, Arabic and other scripts") {
            choose("Lyrics language", listOf("Hindi and English", "Any"), if (prefs.lyricsAnyScript) 1 else 0) { prefs.lyricsAnyScript = it == 1; me.khanamir.lifeos.media.Lyrics.clear() } }
        row("DJ lights", listOf("Off", "Full-screen flood", "Beams")[prefs.djMode.coerceIn(0, 2)], "Flood: the whole screen glows a new colour on each beat and fades out, with the visualizer faintly on top (at most three flashes a second). Beams: sweeping lights behind it") {
            choose("DJ lights", listOf("Off", "Full-screen flood", "Beams"), prefs.djMode.coerceIn(0, 2)) { prefs.djMode = it } }
        if (me.khanamir.lifeos.feed.News.available(this)) toggle("Lyrics on the visualizer", prefs.snakeLyrics, "Time-synced lyrics in bold rainbow letters. The song title and artist are looked up on lrclib.net") { prefs.snakeLyrics = it }
        val idleOpts = listOf(0 to "Off", 15 to "After 15 seconds", 30 to "After 30 seconds", 60 to "After 1 minute", 120 to "After 2 minutes", 300 to "After 5 minutes")
        row("Snake when home is left alone", idleOpts.firstOrNull { it.first == prefs.snakeIdle }?.second ?: "After ${prefs.snakeIdle} seconds", "While music plays (not videos) and the LIFE.OS home screen is on but untouched, the snake opens by itself. Touch to go back. Android doesn't let LIFE.OS see touches inside other apps, so this works on the home screen") {
            choose("Snake when home is left alone", idleOpts.map { it.second }, idleOpts.indexOfFirst { it.first == prefs.snakeIdle }.coerceAtLeast(0)) { prefs.snakeIdle = idleOpts[it].first } }
        toggle("Snake in standby when music plays", prefs.snakeAuto, "Opening standby shows the snake instead of the clock while something plays") { prefs.snakeAuto = it }
        toggle("Snake as screen saver when music plays", prefs.snakeDream, "While charging, if you use LIFE.OS standby as Android's screen saver") { prefs.snakeDream = it }
        toggle("Clock and song name", prefs.snakeClock) { prefs.snakeClock = it }
        row("Snake button", if (prefs.snakeButton == "lock") "Locks too" else "Just opens", "What the Snake button on the music card, the Control Center tile and gestures do. Just opens: the snake fills the screen and keeps it on, nothing is locked, so no PIN when you leave. Locks too: locks the phone and shows the snake over the lock screen (unlocking asks for your PIN). Android's Quick Settings has a tile for each, so the other is always one tap away") {
            choose("Snake button", listOf("Just opens (no lock, no PIN)", "Locks too (over the lock screen)"), if (prefs.snakeButton == "lock") 1 else 0) {
                prefs.snakeButton = if (it == 1) "lock" else "open"; changed()
                if (it == 1) me.khanamir.lifeos.standby.SnakeOnLock.setup(this)?.let { s -> Snack.show(root, s.second); startSafely(s.first) }
            } }
        row("Preview", null, "Tap the snake to leave") { startActivity(Intent(this, me.khanamir.lifeos.standby.StandbyActivity::class.java).putExtra("demo", true)) }

        liveWallpaper()
        phone()
        messages()
        callScreen()

        section("Standby and always-on", key = "standby", note = "Android doesn't let apps replace the lock screen or the built-in always-on display. LIFE.OS standby is a full always-on style screen you open with a gesture, as the screen saver while charging, or automatically on charge.")
        val clocks = listOf("Digital", "Analog", "Stacked", "Words") + me.khanamir.lifeos.standby.Faces.NAMES
        row("Clock", clocks.getOrElse(prefs.standbyStyle) { clocks[0] }) { choose("Standby clock", clocks, prefs.standbyStyle) { prefs.standbyStyle = it } }
        toggle("Accent-coloured clock", prefs.standbyAccentClock) { prefs.standbyAccentClock = it }
        toggle("Date", prefs.standbyDate) { prefs.standbyDate = it }
        toggle("Next alarm", prefs.standbyAlarm) { prefs.standbyAlarm = it }
        toggle("Battery", prefs.standbyBattery) { prefs.standbyBattery = it }
        toggle("Now playing", prefs.standbyMedia, "Needs notification access") { prefs.standbyMedia = it }
        toggle("Focus timer", prefs.standbyFocus) { prefs.standbyFocus = it }
        toggle("Lifespan bar", prefs.standbyLife) { prefs.standbyLife = it }
        toggle("Notification icons", prefs.standbyNotifs) { prefs.standbyNotifs = it }
        row("Brightness", "${prefs.standbyBrightness}%") { val o = listOf(2, 5, 8, 15, 30, 60); choose("Standby brightness", o.map { "$it%" }, o.indexOf(prefs.standbyBrightness)) { prefs.standbyBrightness = o[it] } }
        toggle("Open on charge", prefs.standbyCharging, "When you plug in while the home screen is showing") { prefs.standbyCharging = it }
        row("Open standby now", null, "Pure black, shifts every minute to protect the screen; shows over the lock screen. Tap to leave") { startActivity(Intent(this, StandbyActivity::class.java)) }
        row("Use as screen saver", null, "Android Settings → Display → Screen saver → LIFE.OS standby. Runs while charging or docked (if Vivo offers the screen saver setting)") { startSafely(Intent(Settings.ACTION_DREAM_SETTINGS)) }

        section("Screen lock")
        val adm = Locker.isActive(this)
        row("Gesture lock", if (adm) "Allowed" else "Off", "Optional, like Nova and Lawnchair: lets a gesture lock the screen. Android asks for your PIN at the next unlock. Turn off before uninstalling") {
            if (adm) { Locker.disable(this); Snack.show(root, "Screen lock permission removed") } else Locker.lock(this)?.let { startSafely(it) } }
        val I = me.khanamir.lifeos.lock.Intruder
        val iOn = prefs.intruder
        row("Intruder photo", when { !iOn -> "Off"; I.ready(this) -> "On"; !I.cameraOk(this) -> "Needs camera"; else -> "Needs permission" },
            "After a wrong PIN, pattern or password, the front camera quietly takes a photo. When you next unlock, LIFE.OS shows who tried, to delete or keep. Android doesn't tell apps about failed fingerprint or face attempts. Photos stay on this phone") {
            if (iOn && I.ready(this)) { prefs.intruder = false; Snack.show(root, "Intruder photo off"); recreate(); return@row }
            prefs.intruder = true
            when {
                !I.cameraOk(this) -> requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 43)
                !I.watching(this) -> startSafely(I.adminIntent(this))
                else -> Snack.show(root, "Intruder photo on")
            }
        }
        if (I.kept(this).isNotEmpty()) row("Kept intruder photos", "${I.kept(this).size}", "Look through them or delete them") { me.khanamir.lifeos.lock.IntruderSheet.show(root, I.kept(this), kept = true) }

        section("Widgets")
        row("Birth date", if (prefs.birthEpochDay >= 0) LocalDate.ofEpochDay(prefs.birthEpochDay).toString() else "Not set", "For the Lifespan widget only") {
            Sheet(root).title("Birth date", "YYYY-MM-DD").input("1994-12-20", if (prefs.birthEpochDay >= 0) LocalDate.ofEpochDay(prefs.birthEpochDay).toString() else "") { v ->
                try { val d = LocalDate.parse(v.trim()); if (!d.isAfter(LocalDate.now())) { prefs.birthEpochDay = d.toEpochDay(); changed() } } catch (_: Exception) {} }.show() }
        row("Lifespan horizon", "${prefs.horizonYears} years") { val o = listOf(70, 75, 80, 85, 90, 100); choose("Horizon", o.map { "$it years" }, o.indexOf(prefs.horizonYears)) { prefs.horizonYears = o[it] } }

        section("Privacy and permissions", note = if (News.available(this)) "This build has internet access for Discover (news, jobs, trends), music, lyrics, and the weather and speed widgets; SECURITY.md lists every site. Nothing about you is uploaded. Use the Offline build for no internet at all." else "Offline build: no internet permission, nothing can leave this phone.")
        val rm = getSystemService(RoleManager::class.java)
        row("Default home app", if (rm?.isRoleHeld(RoleManager.ROLE_HOME) == true) "Yes" else "No") {
            try { @Suppress("DEPRECATION") startActivityForResult(rm!!.createRequestRoleIntent(RoleManager.ROLE_HOME), 1) } catch (e: Exception) { startSafely(Intent(Settings.ACTION_HOME_SETTINGS)) } }
        row("Usage access", if (repo.hasUsageAccess()) "Allowed" else "Off", "Optional: screen time, suggestions, recent apps opened elsewhere, data used today") { startSafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        if (Build.VERSION.SDK_INT >= 33) row("Restricted settings", null, "If notification access is greyed out: App info → ⋮ → Allow restricted settings") {
            startSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        row("Granted at install", null, "Network state (status bar icons), expand status bar, request uninstall, biometrics, vibrate" + if (News.available(this)) ", internet (Discover, music, weather and speed widgets)" else "", onTap = null)
        row("Asked only when you use a feature", null, "Microphone (music sync, room music, voice notes), music files (offline MP3s), notifications (music player, job alerts, visualizer on lock), usage access (screen time, suggestions, data used today). Caller screen only, when you turn it on: phone and call log (see a call ringing and its number, answer, decline), contacts (caller names), display over other apps (show the screen when a call arrives)", onTap = null)
        row("Never requested", null, "Location, SMS, camera, photos and videos, accessibility, all-apps query", onTap = null)

        section("Backup", note = "A backup holds settings, layout, notes, habits, job tracker and player history. Voice-memo audio and widgets from other apps aren't included.")
        val auto = prefs.autoBackupUri.isNotBlank(); val last = Backup.lastAuto(this)
        row("Automatic weekly backup", if (auto) "On" else "Off",
            if (!auto) "Pick a file once, for example in Google Drive; LIFE.OS rewrites it every week"
            else last?.let { (t, ok) -> (if (ok) "Last saved " else "Last try failed ") + java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")) } ?: "Waiting for the first run") {
            if (!auto) @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "lifeos-weekly-backup.json").addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION), REQ_AUTO)
            else Sheet(root).title("Automatic weekly backup", "Saved to the file you picked, about once a week when the battery isn't low.")
                .button("Turn off") { Backup.stopAuto(this); changed() }
                .button("Back up now", primary = true) { Snack.show(root, if (Backup.runAuto(this)) "Backup saved" else "Couldn't write the backup file. Pick it again"); changed() }.show()
        }
        row("Export", null, "Settings and layout to a file you choose") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "lifeos-config.json"), REQ_EXPORT) }
        row("Import", null, "Widgets from other apps are skipped") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_IMPORT) }

        section("About")
        row("Setup guide", null, "The first-run tour again: home app, style, colour, permissions, gestures and things worth a look") {
            startSafely(Intent(this, LauncherActivity::class.java).setAction(LauncherActivity.ACTION_GUIDE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)); finish() }
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        row("Version", ver + if (News.available(this)) "" else " · offline", onTap = null)
        val errs = me.khanamir.lifeos.data.Diag.count(this)
        toggle("Safe mode", me.khanamir.lifeos.Rescue.safe(this), "Starts home without widgets, moments, living background and background jobs. Turns on by itself from the rescue screen after two crashes") { me.khanamir.lifeos.Rescue.setSafe(this, it) }
        row("Error log", if (errs == 0) "No errors" else "$errs saved", "Crashes and screens that failed to draw, kept on this phone only. Share it with whoever helps you fix LIFE.OS") {
            val log = me.khanamir.lifeos.data.Diag.read(this)
            if (log.isBlank()) { Snack.show(root, "Nothing logged"); return@row }
            Sheet(root).title("Error log", "$errs entries · on this phone only")
                .item("Share", glyph = Glyphs.SHARE) { startSafely(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "LIFE.OS error log").putExtra(Intent.EXTRA_TEXT, log.takeLast(60_000)), "Share error log")) }
                .item("Copy", glyph = Glyphs.EDIT) { getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("LIFE.OS errors", log)); Snack.show(root, "Copied") }
                .item("Clear", danger = true) { me.khanamir.lifeos.data.Diag.clear(this); changed() }
                .show()
        }
        toggle("Calm animations on low battery", prefs.calmOnLowBattery, "Below 20% or in Android's power saving: characters rest, visualizers run at a slower frame rate") { prefs.calmOnLowBattery = it }
        row("Source code", "GitHub", "Open source, MIT licence") { startSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/madmak787/lifeos-launcher"))) }
        row("Licences", null, "Inter and JetBrains Mono, SIL Open Font License 1.1. Design rules from unslop by @heydamir, CC BY 4.0", onTap = null)
    }

    private fun fitLayout() {
        val l = LayoutStore.load(this) ?: return
        val c = prefs.cols; val r = prefs.rows
        val all = l.pages.flatten(); l.pages.forEach { it.clear() }
        for (it in all) {
            it.w = it.w.coerceAtMost(c); it.h = it.h.coerceAtMost(r)
            var done = false
            for (pg in l.pages.indices) {
                if (l.fits(pg, it.x, it.y, it.w, it.h, c, r)) { l.pages[pg].add(it); done = true; break }
                val s = l.findSpace(pg, it.w, it.h, c, r); if (s != null) { it.x = s.first; it.y = s.second; l.pages[pg].add(it); done = true; break }
            }
            if (!done) { it.x = 0; it.y = 0; l.pages.add(mutableListOf(it)) }
        }
        l.dock.removeAll { it.x >= 7 }
        LayoutStore.save(this, l)
    }

    private fun pickColour() {
        val pk = me.khanamir.lifeos.ui.ColorPicker(this, if (prefs.accent == Theme.CUSTOM) prefs.accentCustom else Theme.p.accent) {}
        android.app.AlertDialog.Builder(this).setTitle("Your colour").setView(pk)
            .setPositiveButton("Use") { _, _ -> prefs.accentCustom = pk.color; prefs.accent = Theme.CUSTOM; changed() }
            .setNegativeButton("Cancel", null).show()
    }

    /** Square to round, like a slider on a phone's system style page. */
    private fun roundness() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(24), Theme.dpi(12), Theme.dpi(24), 0) }
        val labels = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        labels.addView(TextView(this).apply { Theme.style(this, p.text2, 13f); text = "Square" }, LinearLayout.LayoutParams(0, -2, 1f))
        labels.addView(TextView(this).apply { Theme.style(this, p.text2, 13f); text = "Round"; gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
        val start = if (prefs.cornersFine >= 0) prefs.cornersFine else (((floatArrayOf(0.15f, 0.6f, 1f, 1.35f, 1.8f)[prefs.corners.coerceIn(0, 4)] - 0.1f) / 1.8f) * 100).toInt()
        val sample = View(this).apply { background = roundBg(p.accent, 0f) }
        fun show(v: Int) { sample.background = roundBg(p.accent, 28f * (0.1f + v / 100f * 1.8f) / Theme.radiusScale.coerceAtLeast(0.01f)) }
        val bar = android.widget.SeekBar(this).apply { max = 100; progress = start; setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: android.widget.SeekBar?, v: Int, u: Boolean) = show(v)
            override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(s: android.widget.SeekBar?) {} }) }
        box.addView(sample, LinearLayout.LayoutParams(-1, Theme.dpi(72)).apply { bottomMargin = Theme.dpi(16) })
        box.addView(labels); box.addView(bar)
        show(start)
        android.app.AlertDialog.Builder(this).setTitle("Corners").setView(box)
            .setPositiveButton("Use") { _, _ -> prefs.cornersFine = bar.progress; changed() }
            .setNegativeButton("Cancel", null).show()
    }

    // Live wallpaper --------------------------------------------------------------------------
    private fun liveWallpaper() {
        val WP = me.khanamir.lifeos.wallpaper.LifeWallpaper
        val active = try { android.app.WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName } catch (e: Exception) { false }
        section("Live wallpaper", key = "wallpaper", note = "Moving wallpapers for your home and lock screen, made by LIFE.OS. Tilt the phone and they respond. They run only while on screen, at 30 frames a second. Your phone's own always-on display isn't changed.")
        val m = prefs.wpMode.let { if (it in WP.ORDER) it else 0 }
        fun about(i: Int) = when (i) { WP.CARDS -> "Your photos. Flick the phone left or right to turn to the next"; WP.VIDEO -> "A muted, looping clip from your caller clips or videos"; else -> me.khanamir.lifeos.wallpaper.Scene.blurb(i) }
        row("Style", WP.name(m), about(m)) {
            val sh = Sheet(root).title("Wallpaper style")
            for (i in WP.ORDER) sh.item(WP.name(i), about(i), checked = i == m) { prefs.wpMode = i; micFor(i); changed(); if (!active || i == WP.VIDEO || m == WP.VIDEO) setWallpaper() }
            sh.show()
        }
        if (m == WP.CARDS) row("Photos", "${WP.cards(this).size} of 4") { cardsSheet() }
        if (m == WP.VIDEO) row("Clip", CallLooks.allVideos(this).firstOrNull { it.uri == prefs.wpVideo }?.name ?: "Robot buddy") {
            val sh = Sheet(root).title("Wallpaper clip", "From your caller-screen clips. Add more under Caller screen → Clips")
            CallLooks.allVideos(this).forEach { v -> sh.item(v.name, checked = v.uri == prefs.wpVideo) { prefs.wpVideo = v.uri; changed(); setWallpaper() } }
            sh.show()
        }
        // Lock screen: its own style, or the same as home.
        val lm = prefs.wpLockMode
        if (m == WP.VIDEO) row("Lock screen", "Same as home", "A video wallpaper plays on both screens. Choose another home style to give the lock screen its own", onTap = null)
        else row("Lock screen", if (lm in WP.ORDER && lm != WP.VIDEO) WP.name(lm) else "Same as home", "Shows while the phone is locked and changes to the home style the moment you unlock") {
            val sh = Sheet(root).title("Lock screen wallpaper", "Apply LIFE.OS to both home and lock screen in Android's preview for this to work")
            sh.item("Same as home screen", WP.name(m), checked = lm !in WP.ORDER || lm == WP.VIDEO) { prefs.wpLockMode = -1; changed() }
            for (i in WP.ORDER) if (i != WP.VIDEO) sh.item(WP.name(i), about(i), checked = i == lm) { prefs.wpLockMode = i; micFor(i); changed() }
            sh.note("Video isn't offered here: a video can't share the wallpaper with another style.")
            sh.show()
        }
        if (m != WP.VIDEO) row("Smoothness", when (prefs.wpFps) { 20 -> "Balanced"; 12 -> "Battery saver"; else -> "Smooth" }, "Fewer frames use less battery. On low battery or Battery saver it drops to the lowest anyway") {
            val sh = Sheet(root).title("Wallpaper smoothness", "How many times a second the live wallpaper redraws")
            for ((f, n, d) in listOf(Triple(30, "Smooth", "30 frames a second"), Triple(20, "Balanced", "20 frames a second, a third less work"), Triple(12, "Battery saver", "12 frames a second, still gently moving")))
                sh.item(n, d, checked = prefs.wpFps == f) { prefs.wpFps = f; changed() }
            sh.show()
        }
        if (m != WP.VIDEO) toggle("Responds to tilt", prefs.wpMotion, "Uses the motion sensor only while the wallpaper is showing") { prefs.wpMotion = it }
        row(if (active) "LIFE.OS wallpaper is on" else "Set as wallpaper", null, if (active) "Tap to preview or apply again. Changes apply live" else "Opens Android's preview; choose both home and lock screen to use a separate lock style") { setWallpaper() }
    }

    /** The AI wallpaper listens through the microphone: ask for it when it's chosen. */
    private fun micFor(style: Int) {
        if (style == me.khanamir.lifeos.wallpaper.Scene.AI && !me.khanamir.lifeos.standby.Spectrum.granted(this)) requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 42)
    }

    private fun setWallpaper() = startSafely(Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
        .putExtra(android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, android.content.ComponentName(this, me.khanamir.lifeos.wallpaper.LifeWallpaper::class.java)))

    private fun cardsSheet() {
        val WP = me.khanamir.lifeos.wallpaper.LifeWallpaper
        val l = WP.cards(this)
        val sh = Sheet(root).title("Flip cards", "Two to four photos. Flick the phone to turn between them")
        l.forEachIndexed { i, u ->
            sh.item("Photo ${i + 1}", "Tap to remove", danger = true) {
                WP.setCards(this, l.filterIndexed { k, _ -> k != i })
                try { contentResolver.releasePersistableUriPermission(Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
                changed() }
        }
        if (l.size < 4) sh.item("Add a photo", glyph = Glyphs.PLUS) {
            try { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), REQ_WP_CARD) } catch (e: Exception) { Snack.show(root, "No file picker on this phone") }
        }
        sh.show()
    }

    // LIFE.OS Phone ---------------------------------------------------------------------------
    /** vivo, OPPO and Xiaomi hide "show on lock screen" and "pop-up windows" in their own permission screens. */
    private fun lockScreenPerms() {
        val tries = listOf(
            Intent().setClassName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity").putExtra("packagename", packageName),
            Intent().setClassName("com.iqoo.secure", "com.iqoo.secure.safeguard.SoftPermissionDetailActivity").putExtra("packagename", packageName),
            Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", packageName),
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
        for (i in tries) { try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Snack.show(root, "Turn on \"Lock screen display\" and \"Pop-up windows\" (or \"Display over other apps\")"); return } catch (e: Exception) {} }
    }

    private fun phone() {
        val P = me.khanamir.lifeos.phone.PhoneRole
        val def = P.isDefault(this)
        section("Phone", key = "phone", note = "Life Call is the LIFE.OS phone app: your caller clips on its call screen, a keypad that finds names as you type, recents, contacts, favourites, speed dial, blocking, call notes and quick-reply texts. Make it your default phone app to use it for every call; until then your phone's own app handles calls. If anything goes wrong during a call, Android switches back to your phone's app by itself.")
        row("Default phone app", if (def) "Life Call" else "Phone's own app", if (def) "Tap to switch to another phone app" else if (P.available(this)) "Tap to make LIFE.OS your phone app" else "This phone doesn't let other apps be the phone app") {
            if (def || !P.ask(this, REQ_PHONE_ROLE)) startSafely(P.defaultsScreen(this)) }
        row("Open Life Call", null, "Also on your home screen and app list") { startSafely(Intent(this, me.khanamir.lifeos.phone.DialerActivity::class.java)) }
        if (def && P.missing(this).isNotEmpty()) row("Phone permissions", "Tap to allow", "Phone, call history and contacts, for recents, names and placing calls") {
            @Suppress("DEPRECATION") requestPermissions(P.missing(this).toTypedArray(), REQ_CALL_PERMS) }
        val sims = me.khanamir.lifeos.phone.Sims.list(this)
        if (sims.size > 1) row("Calls go out on", me.khanamir.lifeos.phone.Sims.byId(this, prefs.phoneSim)?.label ?: "Ask each time", "A number can also have its own SIM (in its details)") {
            val s = Sheet(root).title("Calls go out on")
            s.item("Ask each time", checked = prefs.phoneSim.isBlank()) { prefs.phoneSim = ""; changed() }
            sims.forEach { sim -> s.item(sim.label, checked = prefs.phoneSim == sim.handle.id) { prefs.phoneSim = sim.handle.id; changed() } }
            s.show()
        }
        val videoNames = listOf("Off", "While ringing", "Ringing and talking")
        row("Clip on the call screen", videoNames[prefs.phoneVideo.coerceIn(0, 2)], "Which clip plays is set under Caller screen below: random, one for all, or per contact") { choose("Clip on the call screen", videoNames, prefs.phoneVideo) { prefs.phoneVideo = it } }
        // Where calls start: earpiece, speaker or a Bluetooth device, even when something else is connected.
        val routeNames = listOf("Automatic", "Phone earpiece", "Speaker", "Bluetooth")
        row("Start calls on", routeNames[prefs.phoneRoute.coerceIn(0, 3)] + (if (prefs.phoneRoute == 3 && prefs.phoneBt.isNotBlank()) " · " + prefs.phoneBt else ""),
            "Used for Life Call calls; switch any time during a call. Android keeps a call's mic and speaker on the same device") {
            val sh = Sheet(root).title("Start calls on", "Android always uses the mic and speaker of the same device in a call (earbuds' mic with earbuds' sound, phone mic with phone or speaker sound)")
            sh.item("Automatic", "Android decides: earbuds if connected, else the earpiece", checked = prefs.phoneRoute == 0) { prefs.phoneRoute = 0; changed() }
            sh.item("Phone earpiece", "Phone mic and earpiece, even with earbuds connected", checked = prefs.phoneRoute == 1) { prefs.phoneRoute = 1; changed() }
            sh.item("Speaker", "Phone mic and loudspeaker", checked = prefs.phoneRoute == 2) { prefs.phoneRoute = 2; changed() }
            sh.item("Bluetooth, whichever is connected", null, checked = prefs.phoneRoute == 3 && prefs.phoneBt.isBlank()) { prefs.phoneRoute = 3; prefs.phoneBt = ""; changed() }
            val bonded = try {
                @Suppress("MissingPermission")
                (getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.bondedDevices ?: emptySet()).mapNotNull { try { it.name } catch (e: SecurityException) { null } }
            } catch (e: Exception) { emptyList<String>() }
            bonded.distinct().sorted().forEach { n -> sh.item(n, "Bluetooth", checked = prefs.phoneRoute == 3 && prefs.phoneBt == n) { prefs.phoneRoute = 3; prefs.phoneBt = n; changed() } }
            if (bonded.isEmpty()) sh.note("To pick a particular earbud or headset by name, allow Nearby devices for LIFE.OS in Android settings.")
            sh.show()
        }
        // Caller ID app (Truecaller…): its names in LIFE.OS, and its own pop-up.
        val cid = me.khanamir.lifeos.phone.CallerNames.installed(this)
        toggle("Names from ${cid ?: "Truecaller"}", prefs.callerIdNames, if (cid != null) "Unknown callers show the name $cid gave them, read from its notifications on this phone (marked \"via $cid\"). Needs notification access for LIFE.OS" else "Install Truecaller (or Whoscall, Hiya, CallApp) and LIFE.OS shows the names it finds for unknown callers") { prefs.callerIdNames = it }
        row("${cid ?: "Truecaller"} pop-up during calls", "Caller ID & spam app", "Its pop-up works with LIFE.OS as your phone app when it is chosen as Android's Caller ID & spam app and may display over other apps. Tap to choose it") {
            startSafely(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }
        // Lock screen: Android 14+ needs "full-screen notifications" allowed, and vivo/OPPO/Xiaomi have their own lock-screen switch.
        val fsiOk = Build.VERSION.SDK_INT < 34 || getSystemService(android.app.NotificationManager::class.java)?.canUseFullScreenIntent() != false
        row("Calls on the lock screen", if (fsiOk) "Allowed" else "Tap to allow", if (fsiOk) "If calls still don't show while locked, tap for your phone's own lock-screen and pop-up switches" else "Lets an incoming call fill the screen while the phone is locked") {
            if (!fsiOk && Build.VERSION.SDK_INT >= 34) startSafely(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:$packageName")))
            else lockScreenPerms()
        }
        val inNames = listOf("Full screen", "Pop-up at the top")
        row("Calls while you're using the phone", inNames[prefs.phoneIncoming.coerceIn(0, 1)], "Locked or screen off, calls always open full screen") { choose("Calls while you're using the phone", inNames, prefs.phoneIncoming) { prefs.phoneIncoming = it } }
        row("Quick replies", "${me.khanamir.lifeos.phone.Replies.list(this).size}", "Decline a call with a text; Android sends it for you") {
            Sheet(root).title("Quick replies", "One per line. Leave empty for the built-in ones.")
                .input("Replies", me.khanamir.lifeos.phone.Replies.list(this).joinToString("\n"), multiline = true) { t -> prefs.phoneReplies = t.trim(); changed() }.show() }
        row("Blocked numbers", if (def) "${me.khanamir.lifeos.phone.Blocks.list(this).size}" else "When default", "Numbers you blocked one by one. Android's own list, kept if you switch phone apps") {
            if (me.khanamir.lifeos.phone.Blocks.can(this)) me.khanamir.lifeos.phone.blockedSheet(root) { changed() } else Snack.show(root, "Make LIFE.OS your phone app to manage blocked numbers") }
        spam(def)
    }

    /** Life Text: LIFE.OS's own messages app. */
    private fun messages() {
        val M = me.khanamir.lifeos.sms.SmsRole
        if (!M.included(this)) {
            section("Messages", key = "messages", note = "Life Text, LIFE.OS's messages app, is in a separate download: LifeOS-Launcher-Messages.apk. Google Play Protect in India blocks installing any app that can read SMS when it comes from a browser, messaging app or file manager, whatever the app does, so this build leaves it out and installs normally.")
            row("Get Life Text", "Releases", "Install LifeOS-Launcher-Messages.apk from a computer with: adb install -r LifeOS-Launcher-Messages.apk. Installing over USB isn't blocked, it replaces this build and keeps your settings. Play Protect stays on") {
                startSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/madmak787/lifeos-launcher/releases/latest"))) }
            return
        }
        val def = M.isDefault(this)
        section("Messages", key = "messages", note = "Life Text is LIFE.OS's messages app: texts sorted into Personal, OTP, Banking, Bills, Orders, Travel, Updates and Offers (one text can be in several), \"Important\" shown first, OTP copy from the notification, reply from the notification, search across every message, scheduled texts, picture messages, and clean-up rules. Sorting happens on your phone; nothing is uploaded. Make it your default messages app to receive texts in it.")
        row("Default messages app", if (def) "Life Text" else "Another app", if (def) "Tap to switch to another app" else if (M.available(this)) "Tap to make Life Text your messages app. RCS chats (Google Messages' internet chat) continue as normal texts" else "This phone doesn't let other apps handle texts") {
            if (def || !M.ask(this, REQ_SMS_ROLE)) startSafely(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
        row("Open Life Text", null, "Also on your home screen and app list") { startSafely(Intent(this, me.khanamir.lifeos.sms.MessagesActivity::class.java)) }
        val imp = me.khanamir.lifeos.sms.SmsStore.important(this)
        row("Important shows", imp.joinToString { it.label }, "The first tab when you open Life Text") {
            val picked = LinkedHashSet(imp)
            val s = Sheet(root).title("Important shows", "Pick the kinds of texts you want first")
            me.khanamir.lifeos.sms.Cat.values().filter { it != me.khanamir.lifeos.sms.Cat.SPAM }.forEach { c -> s.toggle(c.label, { c in picked }, { if (!picked.remove(c)) picked.add(c) }) }
            s.button("Save", primary = true) { Sheet.back(root); prefs.smsImportant = picked.ifEmpty { me.khanamir.lifeos.sms.Cat.IMPORTANT_DEFAULT }.joinToString(",") { it.name }; changed() }
            s.show()
        }
        toggle("Notify for offers", prefs.smsNotifyOffers, "Off: promotional texts arrive quietly in Offers") { prefs.smsNotifyOffers = it }
        toggle("Notify for updates", prefs.smsNotifyUpdates, "Service and government updates (low priority)") { prefs.smsNotifyUpdates = it }
        toggle("Show text in notifications", prefs.smsPreview, "Off: \"New message\" only, for privacy on the lock screen") { prefs.smsPreview = it }
        val otpOpts = listOf(0 to "Keep", 24 to "After 24 hours", 72 to "After 3 days", 168 to "After a week")
        row("Delete old OTPs", otpOpts.firstOrNull { it.first == prefs.smsOtpDelete }?.second ?: "Keep", "Only texts that are just a code; starred ones stay") {
            choose("Delete old OTPs", otpOpts.map { it.second }, otpOpts.indexOfFirst { it.first == prefs.smsOtpDelete }.coerceAtLeast(0)) { prefs.smsOtpDelete = otpOpts[it].first } }
        val offOpts = listOf(0 to "Keep", 7 to "After a week", 30 to "After a month", 90 to "After 3 months")
        row("Delete old offers", offOpts.firstOrNull { it.first == prefs.smsOfferDelete }?.second ?: "Keep", "Promotional texts only; starred ones stay") {
            choose("Delete old offers", offOpts.map { it.second }, offOpts.indexOfFirst { it.first == prefs.smsOfferDelete }.coerceAtLeast(0)) { prefs.smsOfferDelete = offOpts[it].first } }
        toggle("One conversation per company", prefs.smsMerge, "VM-HDFCBK, AD-HDFCBK, JD-HDFCBK… shown together. Their offers (-P) stay separate") { prefs.smsMerge = it; me.khanamir.lifeos.sms.SmsStore.forgetCats() }
        toggle("Delivery reports", prefs.smsDelivery, "Shows \"Delivered\" under texts you send") { prefs.smsDelivery = it }
        val sims = me.khanamir.lifeos.sms.SmsSend.sims(this)
        if (sims.size > 1) row("Send texts with", sims.firstOrNull { it.id.toString() == prefs.smsSim }?.label ?: "Phone's default SIM", "You can switch SIM in any conversation") {
            val s = Sheet(root).title("Send texts with")
            s.item("Phone's default SIM", checked = prefs.smsSim.isBlank()) { prefs.smsSim = ""; changed() }
            sims.forEach { sim -> s.item(sim.label, checked = prefs.smsSim == sim.id.toString()) { prefs.smsSim = sim.id.toString(); changed() } }
            s.show()
        }
        row("Signature", prefs.smsSignature.ifBlank { "None" }, "Added under texts you send") {
            Sheet(root).title("Signature").input("For example: MAK", prefs.smsSignature) { prefs.smsSignature = it.trim(); changed() }.show() }
    }

    /** Spam and telemarketers: one action per category. */
    private fun spam(def: Boolean) {
        val S = me.khanamir.lifeos.phone.Spam
        section("Spam and telemarketers", key = "spam", note = "Choose what happens to each kind of call: allow, show a warning, ring silently or block. Your saved contacts are never filtered, and neither are India's 1600 / 1601 numbers (banks, government and service calls), which TRAI doesn't allow apps to filter. Decided on your phone from the number alone; nothing is looked up online." + if (!def) " Works once LIFE.OS is your phone app." else "")
        row("Recommended setup", null, "Block 140 telemarketers, your spam list and your number patterns; warn about international calls; silence private numbers") {
            S.recommended(this); changed(); Snack.show(root, "Spam protection set") }
        S.CATS.forEach { c ->
            val a = S.action(this, c)
            row(c.name, S.ACTIONS[a], c.detail) {
                val s = Sheet(root).title(c.name, c.detail)
                S.ACTIONS.forEachIndexed { i, n -> s.item(n, S.ACTION_DETAIL[i], checked = i == a) { S.setAction(this, c, i); changed() } }
                if (c == S.PROMO) s.item("Also stop them at the source", "Texts BLOCK PROMO to 1909 (free): your operator stops promotional calls and texts, but not bank or service ones", glyph = Glyphs.TEXT) { me.khanamir.lifeos.phone.Dial.sms(this, "1909", "BLOCK PROMO") }
                s.show()
            }
        }
        toggle("Allow unknown numbers you've called", S.exemptCalled(this), "For \"Not in your contacts\": anyone you called in the last 90 days rings normally") { S.setExemptCalled(this, it) }
        row("Your spam list", "${S.reported(this).size}", "Mark numbers as spam from their details in Phone → Recents") { S.listSheet(root) { changed() } }
        row("Number patterns", S.patterns(this).size.let { if (it == 0) "None" else "$it" }, S.patterns(this).take(4).joinToString(", ").ifEmpty { "Prefixes like +92 (a country) or 1409 (a series)" }) {
            Sheet(root).title("Number patterns", "One prefix per line. +92 or 0092 = numbers from that country; 1409 = numbers starting 1409 (with or without +91 / 0). What happens to them is set under \"Number patterns\".")
                .input("Prefixes", S.patterns(this).joinToString("\n"), multiline = true) { t -> S.setPatterns(this, t); changed() }.show() }
        row("Stop telemarketers at the source", "1909", "Opens your messages app with BLOCK PROMO to 1909 (TRAI's Do Not Disturb, free). Your operator then stops promotional calls and texts, but not bank or service ones") {
            me.khanamir.lifeos.phone.Dial.sms(this, "1909", "BLOCK PROMO") }
        row("Filtered calls", if (prefs.phoneBlockedCount > 0) "${prefs.phoneBlockedCount} so far" else "None yet", "What was blocked or silenced, and why") { S.logSheet(root) }
    }

    // Caller screen ---------------------------------------------------------------------------
    private var pendingContact: Pair<String, String>? = null   // name, number waiting for a new video

    private fun callScreen() {
        section("Caller screen", key = "call", note = "When a call rings, a dancing clip plays full screen behind the caller's name, with their photo in the look you choose. Swipe up to answer, tap red to decline, or decline with a quick text. A random clip on each call, or a fixed one for a contact. Needs phone access and Display over other apps; nothing is recorded or sent.")
        val phoneDefault = me.khanamir.lifeos.phone.PhoneRole.isDefault(this)
        if (phoneDefault) row("Used by LIFE.OS Phone", null, "LIFE.OS is your phone app, so these clips play on its own call screen. No overlay or extra permission needed", onTap = null)
        else toggle("Caller screen", prefs.callScreen, "Over your phone's own app. Or make LIFE.OS your phone app (Phone, above) for its own call screen") { on -> prefs.callScreen = on; if (on) callPerms() }
        if (prefs.callScreen && !phoneDefault) {
            row("Phone access", if (CallLooks.phoneOk(this)) "Allowed" else "Tap to allow", "See that a call is ringing and who it's from, answer and decline") {
                @Suppress("DEPRECATION") requestPermissions(CallLooks.PHONE_PERMS, REQ_CALL_PERMS) }
            row("Display over other apps", if (CallLooks.overlayOk(this)) "Allowed" else "Tap to allow", "Lets the caller screen open when a call arrives") {
                startSafely(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            row("Contact names", if (CallLooks.contactsOk(this)) "Allowed" else "Optional", "Shows callers by their name in your contacts. Names you set under Per contact show either way") {
                @Suppress("DEPRECATION") requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), REQ_CALL_PERMS) }
            if (Build.MANUFACTURER.equals("vivo", true)) row("On vivo phones", null, "If it doesn't appear on a call: App info → Permissions → allow \"Display pop-up windows while running in the background\" and \"Display on lock screen\"") {
                startSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        }
        row("Plays", if (prefs.callDefault.isBlank()) "Random clip" else CallLooks.label(this, prefs.callDefault), "The clip for every call, unless a contact has their own") { playsSheet() }
        row("Clips", "${CallLooks.allVideos(this).size}", "Built-in clips and your own videos: preview, add, rename, remove") { clipsSheet() }
        if (prefs.callDefault.isBlank()) {
            val mix = CallLooks.mix(this)
            val inMix = CallLooks.allVideos(this).count { CallLooks.inRandom(this, it) } + CallLooks.NAMES.keys.count { it in mix }
            row("Random mix", "$inMix in the mix", "Which clips a random pick chooses from") { mixSheet() }
        }
        row("Per contact", CallLooks.contacts(this).size.let { if (it == 0) "None" else "$it" }, "Give someone their own clip") { contactsSheet() }
        val P = me.khanamir.lifeos.call.CallPhotos
        row("Caller photo look", P.NAMES[prefs.callPhotoStyle.coerceIn(0, P.NAMES.size - 1)], "How their photo shows over the clip. Pick a photo or a different look for someone in Phone → their name → Caller photo") {
            choose("Caller photo look", P.NAMES.indices.map { "${P.NAMES[it]}: ${P.ABOUT[it]}" }, prefs.callPhotoStyle) { prefs.callPhotoStyle = it } }
        toggle("Use contact photos", prefs.callPhotoContacts, "The full-size photo from their contact card when you haven't picked one. Small photos show as a Halo so they stay sharp") { prefs.callPhotoContacts = it }
        row("Preview", null, "See the caller screen with any clip") {
            val sh = Sheet(root).title("Preview which clip?")
            sh.item("As on a call", if (prefs.callDefault.isBlank()) "A random pick" else CallLooks.label(this, prefs.callDefault)) { preview(CallLooks.pick(this, null)) }
            CallLooks.allVideos(this).forEach { v -> sh.item(v.name, if (v.uri.startsWith("res:")) "Built in" else "Your video", glyph = Glyphs.PLAY) { preview("v:" + v.uri) } }
            sh.show()
        }
        toggle("Torch blinks while ringing", prefs.callTorch) { prefs.callTorch = it }
        toggle("Say the caller's name", prefs.callSpeak) { prefs.callSpeak = it }
    }

    private fun callPerms() {
        if (!CallLooks.phoneOk(this)) @Suppress("DEPRECATION") requestPermissions(CallLooks.PHONE_PERMS + android.Manifest.permission.READ_CONTACTS, REQ_CALL_PERMS)
        else if (!CallLooks.overlayOk(this)) { Snack.show(root, "Allow LIFE.OS to display over other apps"); startSafely(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        // Intruder photo: after the camera, Android's admin screen if the "wrong attempts" part isn't allowed yet.
        if (requestCode == 43 && me.khanamir.lifeos.lock.Intruder.cameraOk(this) && !me.khanamir.lifeos.lock.Intruder.watching(this)) startSafely(me.khanamir.lifeos.lock.Intruder.adminIntent(this))
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CALL_PERMS) { if (CallLooks.phoneOk(this) && !CallLooks.overlayOk(this)) callPerms(); build() }
        me.khanamir.lifeos.widgets.Utility.onPermissionResult(this, requestCode)
    }

    private fun preview(style: String) = startSafely(Intent(this, CallScreenActivity::class.java).putExtra("preview", true).putExtra("style", style))

    private fun addVideo() = try {
        @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), REQ_CALL_VIDEO)
    } catch (e: Exception) { Snack.show(root, "No file picker on this phone") }

    private fun clipsSheet() {
        val s = Sheet(root).title("Clips", "Muted and looping; your ringtone plays as usual")
        CallLooks.allVideos(this).forEach { v ->
            val mine = !v.uri.startsWith("res:")
            val who = CallLooks.contactsFor(this, v)
            val on = CallLooks.inRandom(this, v)
            val detail = listOfNotNull(if (mine) "Your video" else "Built in", if (on) "in random list" else "not in random list", who.takeIf { it.isNotEmpty() }?.let { "for ${it.joinToString { c -> c.name.ifBlank { c.number } }}" }).joinToString(" · ")
            s.item(v.name, detail, glyph = Glyphs.PLAY) {
                val t = Sheet(root).title(v.name, if (who.isEmpty()) null else "Given to " + who.joinToString { c -> c.name.ifBlank { c.number } })
                t.item("Preview") { preview("v:" + v.uri) }
                t.item("In random list", if (on) "On: any call can play it" else "Off: plays only for contacts you give it to", checked = on) { CallLooks.setRandom(this, v, !on); changed() }
                t.item("Give to a contact", "That caller always gets this clip") { pendingVideo = v.uri; pickContact() }
                if (mine) t.item("Rename") { renameVideo(v) }
                if (mine) t.item("Remove", "Takes it off LIFE.OS; the file stays on your phone", danger = true) {
                    CallLooks.setVideos(this, CallLooks.videos(this).filter { it.uri != v.uri })
                    try { contentResolver.releasePersistableUriPermission(Uri.parse(v.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
                    changed() }
                t.show()
            }
        }
        s.item("Add videos", "Pick one or several. Each joins the random list; switch any off later", glyph = Glyphs.PLUS) { pendingContact = null; addVideo() }
        s.show()
    }

    private fun playsSheet() {
        val cur = prefs.callDefault
        val sh = Sheet(root).title("Clip for every call", "Contacts you gave their own clip keep theirs")
        sh.item("Random clip", "A different one each call, from the random mix", checked = cur.isBlank()) { prefs.callDefault = ""; changed() }
        CallLooks.allVideos(this).forEach { v -> sh.item(v.name, if (v.uri.startsWith("res:")) "Built in" else "Your video", checked = cur == "v:" + v.uri) { prefs.callDefault = "v:" + v.uri; changed() } }
        sh.item("Add a video", "Then pick it here", glyph = Glyphs.PLUS) { pendingContact = null; addVideo() }
        sh.show()
    }

    private fun renameVideo(v: CallLooks.Video) {
        val e = android.widget.EditText(this).apply { Theme.style(this, p.text1, 16f); setText(v.name); setSingleLine(); setPadding(Theme.dpi(20), Theme.dpi(12), Theme.dpi(20), Theme.dpi(12)) }
        android.app.AlertDialog.Builder(this).setTitle("Rename clip").setView(e).setPositiveButton("Save") { _, _ ->
            val n = e.text.toString().trim().ifEmpty { v.name }
            CallLooks.setVideos(this, CallLooks.videos(this).map { if (it.uri == v.uri) CallLooks.Video(it.uri, n, it.random) else it }); changed()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun mixSheet() {
        val m = CallLooks.mix(this).toMutableSet()
        fun flip(k: String) { if (!m.remove(k)) m.add(k); prefs.callMix = m.joinToString(","); changed(); mixSheet() }
        val s = Sheet(root).title("Random mix", "Each call picks one of these, never the same twice in a row")
        CallLooks.BUILTIN.forEach { v -> s.item(v.name, "Built-in clip", checked = v.uri in m) { flip(v.uri) } }
        CallLooks.videos(this).forEach { v -> s.item(v.name, "Your video" + CallLooks.contactsFor(this, v).let { if (it.isEmpty()) "" else " · also for ${it.joinToString { c -> c.name.ifBlank { c.number } }}" }, checked = v.random) { CallLooks.setRandom(this, v, !v.random); changed(); mixSheet() } }
        CallLooks.NAMES.forEach { (k, n) -> s.item(n, "Basic, drawn in the app", checked = k in m) { flip(k) } }
        s.show()
    }

    private fun contactsSheet() {
        val s = Sheet(root).title("Per contact", "These callers always get their own clip")
        CallLooks.contacts(this).forEach { a ->
            s.item(a.name.ifBlank { a.number }, CallLooks.label(this, a.style)) {
                val t = Sheet(root).title(a.name.ifBlank { a.number }, a.number)
                t.item("Change clip") { styleSheet(a.name, a.number) }
                t.item("Preview") { preview(if (a.style == CallLooks.RANDOM) CallLooks.pick(this, null) else a.style) }
                t.item("Remove", danger = true) { CallLooks.assign(this, a.name, a.number, null); changed() }
                t.show()
            }
        }
        s.item("Add a contact", glyph = Glyphs.PLUS) { pendingVideo = null; pickContact() }
        s.show()
    }

    private var pendingVideo: String? = null   // a clip waiting for the contact you're about to pick
    private fun pickContact() {
        try { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_CALL_CONTACT) }
        catch (e: Exception) { Snack.show(root, "No contacts app on this phone") }
    }

    private fun styleSheet(name: String, number: String) {
        val cur = CallLooks.forNumber(this, number)?.style
        val s = Sheet(root).title("Clip for ${name.ifBlank { number }}")
        fun set(st: String) { CallLooks.assign(this, name, number, st); changed() }
        s.item("Random", "Something from the random mix", checked = cur == CallLooks.RANDOM) { set(CallLooks.RANDOM) }
        CallLooks.allVideos(this).forEach { v -> s.item(v.name, if (v.uri.startsWith("res:")) "Built in" else "Your video", checked = cur == "v:" + v.uri) { set("v:" + v.uri) } }
        CallLooks.NAMES.forEach { (k, n) -> s.item(n, checked = cur == k) { set(k) } }
        s.item("Add a new video for them", glyph = Glyphs.PLUS) { pendingContact = name to number; addVideo() }
        s.show()
    }

    /** Keeps access to a picked video and adds it (in the random list). Returns its name. */
    private fun addVideoUri(uri: Uri): String {
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
        var name = "My video"
        try { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0).substringBeforeLast('.').take(40) } } catch (e: Exception) {}
        val old = CallLooks.videos(this).firstOrNull { it.uri == uri.toString() }
        CallLooks.setVideos(this, CallLooks.videos(this).filter { it.uri != uri.toString() } + CallLooks.Video(uri.toString(), old?.name ?: name, old?.random ?: true))
        return name
    }

    private fun startSafely(i: Intent) { try { startActivity(i) } catch (e: Exception) { Snack.show(root, "Not available on this phone") } }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        // Several videos picked at once.
        if (requestCode == REQ_CALL_VIDEO && data?.clipData != null) {
            val cd = data.clipData!!
            val uris = (0 until cd.itemCount).mapNotNull { cd.getItemAt(it).uri }
            uris.forEach { addVideoUri(it) }
            pendingContact?.let { (n, num) -> uris.firstOrNull()?.let { u -> CallLooks.assign(this, n, num, "v:$u") } }; pendingContact = null
            Snack.show(root, "Added ${uris.size} video${if (uris.size == 1) "" else "s"}"); changed(); return
        }
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_WP_CARD -> {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
                val WP = me.khanamir.lifeos.wallpaper.LifeWallpaper
                WP.setCards(this, (WP.cards(this) + uri.toString()).distinct().take(4)); changed()
            }
            REQ_CALL_VIDEO -> {
                val name = addVideoUri(uri)
                pendingContact?.let { (n, num) -> CallLooks.assign(this, n, num, "v:$uri") }; pendingContact = null
                Snack.show(root, "Added $name"); changed()
            }
            REQ_CALL_CONTACT -> {
                var name = ""; var num = ""
                try { contentResolver.query(uri, arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { if (it.moveToFirst()) { name = it.getString(0) ?: ""; num = it.getString(1) ?: "" } } } catch (e: Exception) {}
                val pv = pendingVideo; pendingVideo = null
                if (CallLooks.key(num).isEmpty()) Snack.show(root, "That contact has no phone number")
                else if (pv != null) { CallLooks.assign(this, name, num, "v:$pv"); Snack.show(root, "${name.ifBlank { num }} gets this clip"); changed() }
                else styleSheet(name, num)
            }
            REQ_EXPORT -> Snack.show(root, if (Backup.export(this, uri)) "Exported" else "Export failed")
            REQ_AUTO -> { Backup.setAuto(this, uri); Snack.show(root, if (Backup.lastAuto(this)?.second == true) "Weekly backup on. First copy saved" else "Weekly backup on, but the first save failed"); changed() }
            REQ_IMPORT -> { val ok = Backup.import(this, uri); Snack.show(root, if (ok) "Imported" else "That isn't a LIFE.OS config"); if (ok) changed() }
        }
    }

    companion object { const val REQ_EXPORT = 21; const val REQ_IMPORT = 22; const val REQ_AUTO = 23; const val REQ_CALL_VIDEO = 24; const val REQ_CALL_CONTACT = 25; const val REQ_CALL_PERMS = 26; const val REQ_WP_CARD = 27; const val REQ_PHONE_ROLE = 28; const val REQ_SMS_ROLE = 29 }
}
