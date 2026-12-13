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
import me.khanamir.lifeos.data.Actions
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Backup
import me.khanamir.lifeos.data.IconPackManager
import me.khanamir.lifeos.data.IconRenderer
import me.khanamir.lifeos.data.LayoutStore
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.GlyphButton
import me.khanamir.lifeos.ui.Glyphs
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Ui
import me.khanamir.lifeos.ui.panelBackground
import java.time.LocalDate

/** "Config": every customisation, plus the permission dashboard. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        prefs = Prefs.get(this)
        window.setBackgroundDrawable(ColorDrawable(Ui.BG))
        window.statusBarColor = 0; window.navigationBarColor = 0
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        root = FrameLayout(this)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val tb = barInsets(insets); val t = tb.first; val b = tb.second
            list.setPadding(Ui.dpi(24), t + Ui.dpi(8), Ui.dpi(24), b + Ui.dpi(32)); insets
        }
        setContentView(root)
        build()
    }

    override fun onResume() { super.onResume(); build() }

    @Suppress("DEPRECATION")
    private fun barInsets(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { it.top to it.bottom }
        else insets.systemWindowInsetTop to insets.systemWindowInsetBottom

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!Sheet.back(root)) @Suppress("DEPRECATION") super.onBackPressed() }

    private fun changed() {
        prefs.sp.edit().putInt("rev", prefs.sp.getInt("rev", 0) + 1).apply()
        AppRepository.get(this).clearIcons()
        IconPackManager.get(this).reset()
        Ui.init(this)
        val y = scroll.scrollY
        build()
        scroll.post { scroll.scrollTo(0, y) }
    }

    // Building blocks -------------------------------------------------------------

    private fun title() {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val back = GlyphButton(this, Glyphs.CLOSE).apply { setOnClickListener { finish() } }
        val t = TextView(this); Ui.style(t, Ui.T1, 24f); t.text = "Config"
        bar.addView(t, LinearLayout.LayoutParams(0, -2, 1f)); bar.addView(back)
        list.addView(bar, LinearLayout.LayoutParams(-1, Ui.dpi(56)))
    }

    private fun section(name: String, note: String? = null) {
        val t = TextView(this); Ui.style(t, Ui.T3, 12f, Fonts.mono); t.text = name
        t.setPadding(Ui.dpi(4), Ui.dpi(28), 0, Ui.dpi(8))
        list.addView(t)
        if (note != null) {
            val n = TextView(this); Ui.style(n, Ui.T2, 13f); n.text = note; n.setLineSpacing(Ui.dp(3), 1f)
            n.setPadding(Ui.dpi(4), 0, Ui.dpi(4), Ui.dpi(12))
            list.addView(n)
        }
    }

    private fun row(label: String, value: String? = null, desc: String? = null, danger: Boolean = false, onTap: () -> Unit) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground(Ui.S1, 12f, Ui.HAIR)
            setPadding(Ui.dpi(16), Ui.dpi(14), Ui.dpi(16), Ui.dpi(14))
            isClickable = true
            setOnClickListener { onTap() }
        }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val l = TextView(this); Ui.style(l, if (danger) Ui.DANGER else Ui.T1, 15f); l.text = label
        line.addView(l, LinearLayout.LayoutParams(0, -2, 1f))
        if (value != null) {
            val v = TextView(this); Ui.style(v, Ui.T2, 13f, Fonts.mono); v.text = value; v.gravity = Gravity.END
            line.addView(v, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dpi(12) })
        }
        r.addView(line)
        if (desc != null) {
            val d = TextView(this); Ui.style(d, Ui.T3, 13f); d.text = desc; d.setLineSpacing(Ui.dp(3), 1f)
            d.setPadding(0, Ui.dpi(6), 0, 0)
            r.addView(d)
        }
        list.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dpi(8) })
    }

    private fun choose(title: String, names: List<String>, current: Int, set: (Int) -> Unit) {
        val s = Sheet(root).title(title)
        names.forEachIndexed { i, n -> s.item(n, checked = i == current) { set(i); changed() } }
        s.show()
    }

    private fun onOff(b: Boolean) = if (b) "On" else "Off"

    private fun pickApps(title: String, sub: String, get: () -> Set<String>, put: (Set<String>) -> Unit) {
        val apps = AppRepository.get(this).apps.distinctBy { it.pkg }
        val s = Sheet(root).title(title, sub)
        for (e in apps) s.toggle(e.label, null, { e.pkg in get() }) {
            val cur = get(); put(if (e.pkg in cur) cur - e.pkg else cur + e.pkg)
        }
        s.onDismiss { changed() }
        s.button("Done", primary = true) { Sheet.back() }
        s.show()
    }

    // Screen ----------------------------------------------------------------------

    private fun build() {
        list.removeAllViews()
        val repo = AppRepository.get(this)
        title()

        section("Appearance")
        row("Accent", Ui.ACCENT_NAMES[prefs.accent.coerceIn(0, 4)], "Used for the life meter, selection and the one figure that matters") {
            choose("Accent", Ui.ACCENT_NAMES.toList(), prefs.accent) { prefs.accent = it }
        }
        row("Background", if (prefs.bgMode == 0) "Graphite" else "Wallpaper") {
            choose("Background", listOf("Graphite", "Your wallpaper, dimmed"), prefs.bgMode) { prefs.bgMode = it }
        }
        if (prefs.bgMode == 1) row("Wallpaper dim", "${prefs.dim}%") {
            val steps = (0..90 step 10).toList()
            choose("Wallpaper dim", steps.map { "$it%" }, steps.indexOf(prefs.dim - prefs.dim % 10)) { prefs.dim = steps[it] }
        }
        row("Interface font", Fonts.NAMES[prefs.fontChoice.coerceIn(0, 2)]) { choose("Interface font", Fonts.NAMES.toList(), prefs.fontChoice) { prefs.fontChoice = it } }
        row("Icon style", IconRenderer.NAMES[prefs.iconStyle.coerceIn(0, 4)], "Hologram, framed and glyph replace the stock Android look") {
            choose("Icon style", IconRenderer.NAMES.toList(), prefs.iconStyle) { prefs.iconStyle = it }
        }
        val packs = IconPackManager.get(this).installedPacks()
        row("Icon pack", packs.firstOrNull { it.pkg == prefs.iconPack }?.label ?: "None", "Any ADW or Nova compatible pack from your app store") {
            val names = listOf("None") + packs.map { it.label }
            val cur = packs.indexOfFirst { it.pkg == prefs.iconPack } + 1
            choose("Icon pack", names, cur) { prefs.iconPack = if (it == 0) "" else packs[it - 1].pkg }
        }
        row("Icon size", "${prefs.iconSize} dp") {
            val sizes = listOf(40, 44, 48, 52, 56, 60, 64)
            choose("Icon size", sizes.map { "$it dp" }, sizes.indexOf(prefs.iconSize)) { prefs.iconSize = sizes[it] }
        }
        row("App labels", onOff(prefs.showLabels)) { prefs.showLabels = !prefs.showLabels; changed() }
        row("Notification counts on icons", onOff(prefs.showBadges), "Needs notification access") { prefs.showBadges = !prefs.showBadges; changed() }

        section("Motion and effects")
        row("Animation", listOf("Full", "Reduced", "Off")[prefs.motion.coerceIn(0, 2)], "Full runs at about 45 fps while the home screen is visible and stops when it isn't. Battery saver switches to reduced automatically") {
            choose("Animation", listOf("Full", "Reduced (15 fps, fewer effects)", "Off (still frames)"), prefs.motion) { prefs.motion = it }
        }
        row("Background", listOf("Holo grid", "Starfield", "Plain")[prefs.background.coerceIn(0, 2)]) {
            choose("Background", listOf("Holo grid", "Starfield", "Plain"), prefs.background) { prefs.background = it }
        }
        row("Boot sequence", onOff(prefs.boot), "Short system start-up animation when the launcher starts fresh. Tap to skip it") { prefs.boot = !prefs.boot; changed() }

        section("Home")
        row("Columns", "${prefs.cols}") { val o = (3..6).toList(); choose("Columns", o.map { "$it" }, o.indexOf(prefs.cols)) { prefs.cols = o[it]; fitLayout() } }
        row("Rows", "${prefs.rows}") { val o = (4..8).toList(); choose("Rows", o.map { "$it" }, o.indexOf(prefs.rows)) { prefs.rows = o[it]; fitLayout() } }
        row("Dock size", if (prefs.dockCount == 0) "Hidden" else "${prefs.dockCount}") {
            val o = (0..6).toList(); choose("Dock size", o.map { if (it == 0) "Hidden" else "$it apps" }, prefs.dockCount) { prefs.dockCount = o[it] }
        }
        row("Header", onOff(prefs.header), "Wordmark, date and battery above the grid") { prefs.header = !prefs.header; changed() }
        row("Status bar", if (prefs.statusBar == 0) "Shown" else "Hidden", "Hidden bars come back with a swipe from the top edge") {
            choose("Status bar", listOf("Shown", "Hidden"), prefs.statusBar) { prefs.statusBar = it }
        }

        section("Gestures")
        val acts = Actions.NAMES.toList()
        row("Swipe up", acts[prefs.gUp]) { choose("Swipe up", acts, prefs.gUp) { prefs.gUp = it } }
        row("Swipe down", acts[prefs.gDown]) { choose("Swipe down", acts, prefs.gDown) { prefs.gDown = it } }
        row("Double tap", acts[prefs.gDouble], "Locking the screen would need an accessibility service, which LIFE.OS does not use") { choose("Double tap", acts, prefs.gDouble) { prefs.gDouble = it } }
        row("Two-finger swipe down", acts[prefs.gTwoDown]) { choose("Two-finger swipe down", acts, prefs.gTwoDown) { prefs.gTwoDown = it } }

        section("Index")
        row("Layout", if (prefs.drawerGrid) "Grid" else "List") { choose("Layout", listOf("List", "Grid"), if (prefs.drawerGrid) 1 else 0) { prefs.drawerGrid = it == 1 } }
        row("Sort", if (prefs.drawerSort == 0) "A to Z" else "Most used") {
            choose("Sort", listOf("A to Z", "Most used, last 14 days"), prefs.drawerSort) { prefs.drawerSort = it }
        }
        row("Open keyboard with index", onOff(prefs.drawerKeyboard)) { prefs.drawerKeyboard = !prefs.drawerKeyboard; changed() }
        row("Hidden apps", "${prefs.hidden.size}", "Hidden apps live in the vault. Type :vault in the index to open it after unlocking") {
            val s = Sheet(root).title("Hidden apps", "Tap to move an app out of the vault")
            repo.hiddenApps().forEach { e -> s.item(e.label, "unhide") { prefs.hidden = prefs.hidden - e.key; changed() } }
            if (repo.hiddenApps().isEmpty()) s.note("Nothing hidden. Long-press any app and choose Hide in vault")
            s.show()
        }

        section("Widgets")
        row("Birth date", if (prefs.birthEpochDay >= 0) LocalDate.ofEpochDay(prefs.birthEpochDay).toString() else "Not set", "Used only by the Lifespan widget, on this phone") {
            Sheet(root).title("Birth date", "Format YYYY-MM-DD").input("1994-12-20",
                if (prefs.birthEpochDay >= 0) LocalDate.ofEpochDay(prefs.birthEpochDay).toString() else "") { v ->
                try { val d = LocalDate.parse(v.trim()); if (!d.isAfter(LocalDate.now())) { prefs.birthEpochDay = d.toEpochDay(); changed() } } catch (_: Exception) {}
            }.show()
        }
        row("Lifespan horizon", "${prefs.horizonYears} years") {
            val o = listOf(60, 70, 75, 80, 85, 90, 100)
            choose("Lifespan horizon", o.map { "$it years" }, o.indexOf(prefs.horizonYears)) { prefs.horizonYears = o[it] }
        }
        row("Scroll apps", "${prefs.scrollApps.size}", "Counted as scrolling by the Scroll meter") {
            pickApps("Scroll apps", "Apps that count as scrolling", { prefs.scrollApps }) { prefs.scrollApps = it }
        }
        row("Build apps", "${prefs.buildApps.size}", "Counted as building by the Scroll meter") {
            pickApps("Build apps", "Apps that count as building", { prefs.buildApps }) { prefs.buildApps = it }
        }
        row("Principles", "${prefs.principles().size}") {
            Sheet(root).title("Principles", "Separate them with a semicolon")
                .input("Execution > intention", prefs.principles().joinToString("; ")) { v ->
                    prefs.setPrinciples(v.split(";").map { it.trim() }.filter { it.isNotEmpty() }); changed()
                }.show()
        }

        section("Privacy and permissions", "LIFE.OS has no internet permission, so nothing it reads can leave this phone. Everything below is optional.")
        val rm = getSystemService(RoleManager::class.java)!!
        val isHome = rm.isRoleHeld(RoleManager.ROLE_HOME)
        row("Default home app", if (isHome) "Yes" else "No", "Makes the home button open LIFE.OS. Switch back any time in Android settings") {
            try { @Suppress("DEPRECATION") startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 1) }
            catch (e: Exception) { open(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }
        val notif = SignalService.isEnabled(this)
        row("Notification access", if (notif) "Allowed" else "Off", "Signal feed, icon counts and media card. Notifications are kept in memory only") {
            open(if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, SignalService.component(this).flattenToString())
            else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        row("Usage access", if (repo.hasUsageAccess()) "Allowed" else "Off", "Scroll meter and most-used sort. Read on demand, never stored") {
            open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        row("Android widgets", "Asked per widget", "Android asks you once per app the first time you place one of its widgets") {}
        row("Granted automatically", "4", "Expand status bar, request uninstall, use biometrics, vibrate. Android grants these at install; none can read your data") {}
        row("Never requested", null, "Internet, location, contacts, SMS, calls, camera, microphone, files, accessibility, device admin, draw over other apps, all-apps query") {}
        if (Build.VERSION.SDK_INT >= 33) row("Restricted settings", null, "On Android 13 and later, sideloaded apps may need App info → ⋮ → Allow restricted settings before notification access can be turned on") {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        row("Vivo battery manager", null, "If the signal feed stops updating, allow LIFE.OS background activity: Settings → Battery → Background power consumption management") {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        section("Data")
        row("Export config", null, "Saves all settings and the layout to a JSON file you choose") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "lifeos-config.json"), REQ_EXPORT)
        }
        row("Import config", null, "Android widgets are skipped because their ids only work on the phone that made them") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_IMPORT)
        }
        row("Reset home layout", null, danger = true) {
            Sheet(root).title("Reset home layout?", "Pages, widgets and dock go back to the default. Settings stay.")
                .item("Reset layout", danger = true) { prefs.sp.edit().remove("layout").apply(); changed() }
                .item("Cancel") {}
                .show()
        }

        section("About")
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        row("Version", ver)  {}
        row("Source code", "GitHub", "Open source, MIT licence. Every permission is listed in the README") { open(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL))) }
        row("Licences", null, "Orbitron, Space Grotesk and JetBrains Mono, SIL Open Font License 1.1. Design rules adapted from unslop by @heydamir, CC BY 4.0") {}
    }

    /** Keeps every item inside the grid after columns or rows change. */
    private fun fitLayout() {
        val l = LayoutStore.load(this) ?: return
        val cols = prefs.cols; val rows = prefs.rows
        val all = l.pages.flatten().toMutableList()
        l.pages.forEach { it.clear() }
        for (it in all) {
            it.w = it.w.coerceAtMost(cols); it.h = it.h.coerceAtMost(rows)
            var placed = false
            for (p in l.pages.indices) {
                if (l.fits(p, it.x, it.y, it.w, it.h, cols, rows)) { l.pages[p].add(it); placed = true; break }
                val s = l.findSpace(p, it.w, it.h, cols, rows)
                if (s != null) { it.x = s.first; it.y = s.second; l.pages[p].add(it); placed = true; break }
            }
            if (!placed) { it.x = 0; it.y = 0; l.pages.add(mutableListOf(it)) }
        }
        LayoutStore.save(this, l)
    }

    private fun open(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) {} }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_EXPORT -> report(Backup.export(this, uri), "Config exported", "Export failed")
            REQ_IMPORT -> {
                val ok = Backup.import(this, uri)
                if (ok) { Ui.init(this); AppRepository.get(this).clearIcons() }
                report(ok, "Config imported", "That file isn't a LIFE.OS config")
            }
        }
    }

    private fun report(ok: Boolean, yes: String, no: String) {
        Sheet(root).title(if (ok) yes else no).button("Close") { Sheet.back() }.show()
        if (ok) build()
    }

    companion object {
        const val REQ_EXPORT = 21; const val REQ_IMPORT = 22
        const val SOURCE_URL = "https://github.com/madmak787/lifeos-launcher"
    }
}
