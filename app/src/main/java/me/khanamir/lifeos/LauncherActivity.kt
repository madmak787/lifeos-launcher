package me.khanamir.lifeos

import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.data.Actions
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Layout
import me.khanamir.lifeos.data.LayoutStore
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.drawer.DrawerView
import me.khanamir.lifeos.feed.FeedView
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.home.AppIconView
import me.khanamir.lifeos.home.CellGrid
import me.khanamir.lifeos.home.DockView
import me.khanamir.lifeos.home.HostedFrame
import me.khanamir.lifeos.home.HudHeader
import me.khanamir.lifeos.home.PageIndicator
import me.khanamir.lifeos.home.PagedView
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Ui
import me.khanamir.lifeos.ui.panelBackground
import me.khanamir.lifeos.widgets.Focus
import me.khanamir.lifeos.widgets.Host
import me.khanamir.lifeos.widgets.WidgetCatalog
import me.khanamir.lifeos.widgets.WidgetView
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

class LauncherActivity : Activity(), Host, CellGrid.Callbacks, DrawerView.Callbacks {

    private lateinit var prefs: Prefs
    private lateinit var repo: AppRepository
    private lateinit var layout: Layout
    private lateinit var widgetHost: AppWidgetHost
    private lateinit var awm: AppWidgetManager

    private lateinit var root: HomeRoot
    private lateinit var bg: me.khanamir.lifeos.home.HoloBackground
    private lateinit var content: LinearLayout
    private lateinit var header: HudHeader
    private lateinit var pager: PagedView
    private lateinit var indicator: PageIndicator
    private lateinit var dock: DockView
    private lateinit var drawer: DrawerView
    private lateinit var feed: FeedView
    private lateinit var editBar: TextView

    private val grids = ArrayList<CellGrid>()
    private val iconViews = ArrayList<AppIconView>()
    private var moving: Item? = null
    private var rev = -1
    private var battery = ""
    private var pendingWidget: Pair<Int, Int>? = null // appWidgetId to page
    private var resumed = false

    override val overlayRoot: ViewGroup get() = root

    // Lifecycle ---------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        me.khanamir.lifeos.ui.Fx.refresh(this)
        prefs = Prefs.get(this)
        repo = AppRepository.get(this)
        awm = AppWidgetManager.getInstance(this)
        widgetHost = AppWidgetHost(this, HOST_ID)
        rev = prefs.sp.getInt("rev", 0)
        setupWindow()

        root = HomeRoot(this)
        bg = me.khanamir.lifeos.home.HoloBackground(this)
        if (prefs.bgMode == 1) bg.wallpaperDim = prefs.dim
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header = HudHeader(this)
        pager = PagedView(this)
        indicator = PageIndicator(this)
        dock = DockView(this)
        content.addView(header, LinearLayout.LayoutParams(-1, Ui.dpi(68)))
        content.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(indicator, LinearLayout.LayoutParams(-1, Ui.dpi(24)))
        content.addView(dock, LinearLayout.LayoutParams(-1, Ui.dpi(100)))
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        editBar = TextView(this).apply {
            Ui.style(this, Ui.T1, 14f); gravity = Gravity.CENTER_VERTICAL
            background = panelBackground(Ui.S2, 12f, Ui.HAIR_STRONG)
            setPadding(Ui.dpi(16), 0, Ui.dpi(16), 0); visibility = View.GONE
            setOnClickListener { cancelMove() }
        }
        root.addView(editBar, FrameLayout.LayoutParams(-1, Ui.dpi(48), Gravity.TOP))

        drawer = DrawerView(this, this)
        feed = FeedView(this, ::startSafely, ::expandShade)
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
        root.addView(feed, FrameLayout.LayoutParams(-1, -1))

        root.setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
        setContentView(root)

        pager.onPageChanged = { p -> indicator.page = p; updateHeader() }
        pager.onScroll = { x -> bg.parallax = x.toFloat() }
        layout = LayoutStore.load(this)?.takeIf { prefs.layoutVersion >= LAYOUT_VERSION }
            ?: defaultLayout(LayoutStore.load(this)?.dock).also { LayoutStore.save(this, it); prefs.layoutVersion = LAYOUT_VERSION }
        buildHome()

        repo.addListener(appsChanged)
        SignalService.addListener(badgeListener)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(tick, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(tick, f)

        if (savedInstanceState == null && prefs.boot && me.khanamir.lifeos.ui.Fx.animate) {
            val apps = repo.apps.size
            val boot = me.khanamir.lifeos.home.BootView(this, listOf(
                "INITIALIZING CORE", "LOADING $apps APPLICATIONS", "SYNCING TIME STREAM",
                "CALIBRATING HUD", "NETWORK ACCESS: NONE", "STATUS: ACTIVE"))
            root.addView(boot, FrameLayout.LayoutParams(-1, -1))
            me.khanamir.lifeos.ui.Fx.entranceDelay = 1500
            boot.run { me.khanamir.lifeos.ui.Fx.entranceDelay = 0; if (!prefs.onboarded) onboarding() }
        } else if (!prefs.onboarded) root.post { onboarding() }
    }

    override fun onStart() { super.onStart(); try { widgetHost.startListening() } catch (_: Exception) {} }
    override fun onStop() { super.onStop(); try { widgetHost.stopListening() } catch (_: Exception) {} }

    override fun onResume() {
        super.onResume()
        resumed = true
        me.khanamir.lifeos.ui.Fx.refresh(this)
        me.khanamir.lifeos.ui.Fx.visible = true
        if (prefs.sp.getInt("rev", 0) != rev) { recreate(); return }
        applyStatusBar()
        refreshWidgets()
        updateBadges()
        drawer.refresh()
    }

    override fun onPause() { super.onPause(); resumed = false; me.khanamir.lifeos.ui.Fx.visible = false }

    override fun onDestroy() {
        repo.removeListener(appsChanged)
        SignalService.removeListener(badgeListener)
        try { unregisterReceiver(tick) } catch (_: Exception) {}
        Sheet.closeAll()
        super.onDestroy()
    }

    /** Home button while already home: close everything and go to the first page. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            val hadOverlay = Sheet.open.isNotEmpty() || drawer.isOpen || feed.isOpen || moving != null
            Sheet.closeAll(); drawer.close(); feed.close(); cancelMove()
            if (!hadOverlay && resumed) pager.snapTo(0)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            Sheet.back(root) -> {}
            drawer.isOpen -> drawer.close()
            feed.isOpen -> feed.close()
            moving != null -> cancelMove()
            else -> pager.snapTo(0)
        }
    }

    // Window ------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        window.statusBarColor = 0
        window.navigationBarColor = 0
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (prefs.bgMode == 1) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(ColorDrawable(0))
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(ColorDrawable(me.khanamir.lifeos.ui.Fx.DEEP))
        }
    }

    @Suppress("DEPRECATION")
    private fun applyStatusBar() {
        val hide = prefs.statusBar == 1
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            c.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            if (hide) { c.hide(WindowInsets.Type.statusBars()); c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
            else c.show(WindowInsets.Type.statusBars())
        } else {
            var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (hide) f = f or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            window.decorView.systemUiVisibility = f
        }
    }

    @Suppress("DEPRECATION")
    private fun applyInsets(insets: WindowInsets) {
        val l: Int; val t: Int; val r: Int; val b: Int
        var ime = 0
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            l = i.left; t = i.top; r = i.right; b = i.bottom
            ime = insets.getInsets(WindowInsets.Type.ime()).bottom
        } else {
            l = insets.systemWindowInsetLeft; t = insets.systemWindowInsetTop; r = insets.systemWindowInsetRight; b = insets.systemWindowInsetBottom
        }
        // 20 dp side margin keeps targets off the V40's curved edges.
        val side = Ui.dpi(20)
        content.setPadding(l + side, t + Ui.dpi(4), r + side, b)
        drawer.setPadding(l + Ui.dpi(24), t + Ui.dpi(16), r + Ui.dpi(24), maxOf(b, ime))
        feed.setPadding(l + Ui.dpi(24), t + Ui.dpi(8), r + Ui.dpi(24), b)
        (editBar.layoutParams as FrameLayout.LayoutParams).apply { topMargin = t + Ui.dpi(4); leftMargin = l + side; rightMargin = r + side }
        editBar.requestLayout()
    }

    // Building the home screen -------------------------------------------------

    private fun defaultLayout(keepDock: List<String>? = null): Layout {
        fun w(kind: String, x: Int, y: Int, ww: Int, hh: Int) = Item(LayoutStore.newId(), Item.TYPE_WIDGET, x, y, ww, hh, kind = kind)
        val rows = prefs.rows
        val p0 = mutableListOf(w("core", 0, 0, 4, 3), w("lifespan", 0, 3, 4, 2))
        if (rows >= 7) p0.add(w("terminal", 0, 5, 4, 2))
        val p1 = mutableListOf(w("clock", 0, 0, 4, 2), w("status", 0, 2, 4, 2), w("directives", 0, 4, 4, 2))
        if (rows >= 7) p1.add(w("principles", 0, 6, 4, 1))
        val p2 = mutableListOf(w("focus", 0, 0, 4, 2), w("cycles", 0, 2, 4, 2), w("streak", 0, 4, 4, 2))
        if (rows >= 7) p2.add(w("scroll", 0, 6, 4, 1))
        val p3 = mutableListOf(w("telemetry", 0, 0, 4, 2), w("month", 0, 2, 4, 3))
        if (!keepDock.isNullOrEmpty()) return Layout(mutableListOf(p0, p1, p2, p3), keepDock.toMutableList())
        val dockKeys = mutableListOf<String>()
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
        for (i in intents) repo.defaultPackageFor(i)?.let { pkg -> repo.findByPackage(pkg)?.let { if (it.key !in dockKeys) dockKeys.add(it.key) } }
        return Layout(mutableListOf(p0, p1, p2, p3), dockKeys)
    }

    private fun buildHome() {
        grids.clear(); iconViews.clear()
        pager.removeAllViews()
        header.visibility = if (prefs.header) View.VISIBLE else View.GONE
        // Drop apps that were uninstalled
        layout.pages.forEach { p -> p.removeAll { it.type == Item.TYPE_APP && repo.find(it.app) == null } }
        layout.dock.removeAll { repo.find(it) == null }
        layout.pages.forEachIndexed { index, items ->
            val g = CellGrid(this, index, this)
            g.cols = prefs.cols; g.rows = prefs.rows
            for (it in items) itemView(it)?.let { v -> g.add(v, it) }
            grids.add(g)
            pager.addView(g)
        }
        dock.removeAllViews()
        layout.dock.take(prefs.dockCount).forEach { key ->
            val e = repo.find(key) ?: return@forEach
            val v = AppIconView(this, e, false)
            v.setOnClickListener { launch(e, v) }
            v.setOnLongClickListener { dockMenu(e); true }
            iconViews.add(v); dock.addView(v)
        }
        dock.visibility = if (prefs.dockCount == 0) View.GONE else View.VISIBLE
        indicator.count = layout.pages.size
        pager.snapTo(pager.current.coerceAtMost(layout.pages.size - 1), animate = false)
        indicator.page = pager.current
        updateHeader(); updateBadges()
    }

    private fun itemView(it: Item): View? = when (it.type) {
        Item.TYPE_APP -> repo.find(it.app)?.let { e ->
            AppIconView(this, e, prefs.showLabels).apply {
                setOnClickListener { _ -> if (moving != null) return@setOnClickListener; launch(e, this) }
                setOnLongClickListener { _ -> onItemLongPress(it, this); true }
                iconViews.add(this)
            }
        }
        Item.TYPE_WIDGET -> WidgetCatalog.find(it.kind)?.make?.invoke(this, this, it)
        Item.TYPE_HOSTED -> {
            val info = awm.getAppWidgetInfo(it.widgetId)
            if (info == null) null else {
                val hv = widgetHost.createView(applicationContext, it.widgetId, info)
                HostedFrame(this, hv) { onItemLongPress(it, hv) }
            }
        }
        else -> null
    }

    private fun save() { LayoutStore.save(this, layout) }
    private fun rebuild() { save(); buildHome() }

    override fun refreshHome() = rebuild()

    private fun refreshWidgets() {
        for (g in grids) for (i in 0 until g.childCount) (g.getChildAt(i) as? WidgetView)?.invalidate()
        updateHeader()
    }

    private fun updateHeader() {
        val d = LocalDate.now().format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
        header.right = if (battery.isEmpty()) d else "$d · $battery"
    }

    private fun updateBadges() {
        val counts = SignalService.counts()
        for (v in iconViews) v.count = counts[v.entry.pkg] ?: 0
    }

    private val appsChanged: () -> Unit = { rebuild(); drawer.refresh() }
    private val badgeListener: () -> Unit = { updateBadges() }

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_BATTERY_CHANGED) {
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (l >= 0) battery = "${l * 100 / s.coerceAtLeast(1)}%"
                updateHeader(); return
            }
            refreshWidgets()
        }
    }

    // Host / callbacks -----------------------------------------------------------

    override fun startSafely(i: Intent) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {
            Sheet(root).title("Not available on this phone", "No app here handles that action").button("Close") { Sheet.back() }.show()
        }
    }

    override fun vibrateTick() {
        try {
            val v = getSystemService(Vibrator::class.java)!!
            if (Build.VERSION.SDK_INT >= 29) v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } catch (_: Exception) {}
    }

    override fun launch(e: AppEntry, v: View) {
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        val bounds = android.graphics.Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
        val opts = android.app.ActivityOptions.makeClipRevealAnimation(v, 0, 0, v.width, v.height).toBundle()
        repo.launch(e, bounds, opts)
    }

    override fun drawerClosed() {}

    override fun isEditing() = moving != null

    override fun onDoubleTap() = runAction(prefs.gDouble)

    override fun onEmptyTap(page: Int, cx: Int, cy: Int) {
        val m = moving ?: return
        val x = cx.coerceAtMost(prefs.cols - m.w); val y = cy.coerceAtMost(prefs.rows - m.h)
        if (!layout.fits(page, x, y, m.w, m.h, prefs.cols, prefs.rows, ignore = m)) {
            editBar.text = "That spot is taken. Tap an empty spot, or here to cancel"
            return
        }
        layout.pages.forEach { it.remove(m) }
        m.x = x; m.y = y
        layout.pages[page].add(m)
        cancelMove(); rebuild()
    }

    override fun onEmptyLongPress(page: Int, cx: Int, cy: Int) {
        if (moving != null) { onEmptyTap(page, cx, cy); return }
        homeMenu(page)
    }

    override fun onItemLongPress(item: Item, view: View) {
        if (moving != null) return
        val s = Sheet(root)
        when (item.type) {
            Item.TYPE_APP -> {
                val e = repo.find(item.app) ?: return
                appMenu(e, view, item); return
            }
            Item.TYPE_WIDGET -> {
                val kind = WidgetCatalog.find(item.kind)
                s.title(kind?.title ?: "Widget", kind?.blurb)
                (view as? WidgetView)?.configActions()?.forEach { (label, act) -> s.item(label) { act() } }
                kind?.let { k -> s.item("Resize", "${item.w}×${item.h}") { resizeMenu(item, k.sizes) } }
            }
            Item.TYPE_HOSTED -> {
                val info = awm.getAppWidgetInfo(item.widgetId)
                s.title(info?.loadLabel(packageManager) ?: "Android widget", "From another app. Its look comes from that app.")
                s.item("Resize", "${item.w}×${item.h}") {
                    resizeMenu(item, listOf(1 to 1, 2 to 1, 2 to 2, 3 to 2, 4 to 1, 4 to 2, 4 to 3, 4 to 4).filter { it.first <= prefs.cols })
                }
            }
        }
        s.item("Move") { startMove(item) }
        s.item("Remove from home", danger = true) { removeItem(item) }
        s.show()
    }

    private fun startMove(item: Item) {
        moving = item
        grids.forEach { it.highlight = item; it.invalidate() }
        editBar.text = "Tap an empty spot to move it. Swipe for other pages. Tap here to cancel"
        editBar.visibility = View.VISIBLE
    }

    private fun cancelMove() {
        moving = null
        grids.forEach { it.highlight = null; it.invalidate() }
        editBar.visibility = View.GONE
    }

    private fun removeItem(item: Item) {
        layout.pages.forEach { it.remove(item) }
        if (item.type == Item.TYPE_HOSTED) try { widgetHost.deleteAppWidgetId(item.widgetId) } catch (_: Exception) {}
        rebuild()
    }

    private fun pageOf(item: Item) = layout.pages.indexOfFirst { p -> p.any { it === item } }

    private fun resizeMenu(item: Item, sizes: List<Pair<Int, Int>>) {
        val s = Sheet(root).title("Resize", "Size in grid cells, columns × rows")
        for ((w, h) in sizes.filter { it.first <= prefs.cols && it.second <= prefs.rows }) {
            s.item("$w × $h", checked = item.w == w && item.h == h) {
                val page = pageOf(item)
                if (page < 0) return@item
                if (layout.fits(page, item.x, item.y, w, h, prefs.cols, prefs.rows, ignore = item)) {
                    item.w = w; item.h = h; rebuild()
                } else {
                    val spot = layout.findSpace(page, w, h, prefs.cols, prefs.rows, ignore = item)
                    if (spot != null) { item.x = spot.first; item.y = spot.second; item.w = w; item.h = h; rebuild() }
                    else Sheet(root).title("No room on this page", "Free up space or move it to another page first").button("Close") { Sheet.back() }.show()
                }
            }
        }
        s.show()
    }

    private fun homeMenu(page: Int) {
        Sheet(root).title("Home", "Page ${page + 1} of ${layout.pages.size}")
            .item("Add widget") { widgetPicker(page) }
            .item("Add Android widget") { androidWidgetPicker(page) }
            .item("Add app") { appPicker(page) }
            .item("Add page") { layout.pages.add(mutableListOf()); rebuild(); pager.snapTo(layout.pages.size - 1) }
            .apply {
                if (layout.pages.size > 1) item("Remove this page", danger = true) {
                    layout.pages[page].filter { it.type == Item.TYPE_HOSTED }.forEach { try { widgetHost.deleteAppWidgetId(it.widgetId) } catch (_: Exception) {} }
                    layout.pages.removeAt(page); rebuild()
                }
            }
            .item("Config") { runAction(Actions.CONFIG) }
            .show()
    }

    private fun placeOn(page: Int, item: Item): Boolean {
        val order = listOf(page) + layout.pages.indices.filter { it != page }
        for (p in order) {
            val spot = layout.findSpace(p, item.w, item.h, prefs.cols, prefs.rows) ?: continue
            item.x = spot.first; item.y = spot.second; layout.pages[p].add(item)
            rebuild(); pager.snapTo(p); return true
        }
        layout.pages.add(mutableListOf(item.also { it.x = 0; it.y = 0 }))
        rebuild(); pager.snapTo(layout.pages.size - 1)
        return true
    }

    private fun widgetPicker(page: Int) {
        val s = Sheet(root).title("Add widget", "Built in, offline, drawn by LIFE.OS")
        for (k in WidgetCatalog.kinds) {
            val (w, h) = k.sizes.first { it.first <= prefs.cols }
            s.item(k.title + " · " + k.blurb, "${w}×$h") {
                placeOn(page, Item(LayoutStore.newId(), Item.TYPE_WIDGET, 0, 0, w, h, kind = k.id))
            }
        }
        s.show()
    }

    private fun appPicker(page: Int) {
        val s = Sheet(root).title("Add app")
        for (e in repo.visible()) s.item(e.label) {
            placeOn(page, Item(LayoutStore.newId(), Item.TYPE_APP, 0, 0, 1, 1, app = e.key))
        }
        s.show()
    }

    // Android (hosted) widgets ---------------------------------------------------

    private fun androidWidgetPicker(page: Int) {
        val providers = try { awm.installedProviders } catch (e: Exception) { emptyList<AppWidgetProviderInfo>() }
        val s = Sheet(root).title("Android widgets", "Widgets from your other apps. They keep their own look.")
        if (providers.isEmpty()) s.note("No app on this phone offers widgets")
        val pm = packageManager
        providers.sortedBy { it.loadLabel(pm).lowercase() }.forEach { info ->
            val app = repo.findByPackage(info.provider.packageName)?.label ?: info.provider.packageName
            val (w, h) = spanFor(info)
            s.item("$app · ${info.loadLabel(pm)}", "${w}×$h") { bindWidget(info, page) }
        }
        s.show()
    }

    private fun spanFor(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val g = grids.firstOrNull()
        val cw = if (g != null && g.width > 0) g.cellW else Ui.dp(88)
        val ch = if (g != null && g.height > 0) g.cellH else Ui.dp(96)
        var w = Math.ceil(info.minWidth / cw.toDouble()).toInt().coerceIn(1, prefs.cols)
        var h = Math.ceil(info.minHeight / ch.toDouble()).toInt().coerceIn(1, prefs.rows)
        if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0) { w = info.targetCellWidth.coerceIn(1, prefs.cols); h = info.targetCellHeight.coerceIn(1, prefs.rows) }
        return w to h
    }

    private fun bindWidget(info: AppWidgetProviderInfo, page: Int) {
        val id = widgetHost.allocateAppWidgetId()
        pendingWidget = id to page
        val ok = try { awm.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) } catch (e: Exception) { false }
        if (ok) configureWidget(id) else {
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            @Suppress("DEPRECATION") startActivityForResult(i, REQ_BIND)
        }
    }

    private fun configureWidget(id: Int) {
        val info = awm.getAppWidgetInfo(id)
        if (info?.configure != null) {
            try { widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null); return } catch (_: Exception) {}
        }
        addHosted(id)
    }

    private fun addHosted(id: Int) {
        val page = pendingWidget?.second ?: pager.current
        pendingWidget = null
        val info = awm.getAppWidgetInfo(id) ?: return
        val (w, h) = spanFor(info)
        placeOn(page, Item(LayoutStore.newId(), Item.TYPE_HOSTED, 0, 0, w, h, widgetId = id))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)?.takeIf { it != -1 } ?: pendingWidget?.first ?: -1
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK && id != -1) configureWidget(id) else cancelPendingWidget(id)
            REQ_CONFIG -> if (resultCode == RESULT_OK && id != -1) addHosted(id) else cancelPendingWidget(id)
        }
    }

    private fun cancelPendingWidget(id: Int) {
        if (id != -1) try { widgetHost.deleteAppWidgetId(id) } catch (_: Exception) {}
        pendingWidget = null
    }

    // App menus ----------------------------------------------------------------

    override fun appMenu(e: AppEntry, v: View) = appMenu(e, v, null)

    private fun appMenu(e: AppEntry, v: View, onHome: Item?) {
        val s = Sheet(root).title(e.label, if (e.isWork) "Work profile app" else null)
        for (sc in repo.shortcuts(e)) {
            val label = sc.shortLabel?.toString() ?: continue
            s.item(label, "shortcut") { repo.startShortcut(sc) }
        }
        if (onHome == null) s.item("Pin to home") {
            drawer.close()
            placeOn(pager.current, Item(LayoutStore.newId(), Item.TYPE_APP, 0, 0, 1, 1, app = e.key))
        } else {
            s.item("Move") { startMove(onHome) }
            s.item("Remove from home") { removeItem(onHome) }
        }
        if (e.key !in layout.dock && layout.dock.size < prefs.dockCount) s.item("Add to dock") { layout.dock.add(e.key); rebuild() }
        s.item("Rename") {
            Sheet(root).title("Rename", "Leave empty to use the original name, ${e.originalLabel}")
                .input(e.originalLabel, if (e.label != e.originalLabel) e.label else "") { name ->
                    prefs.setRename(e.key, name); repo.reload(); repo.clearIcons(); rebuild(); drawer.refresh()
                }.show()
        }
        val hidden = e.key in prefs.hidden
        s.item(if (hidden) "Move out of vault" else "Hide in vault") {
            prefs.hidden = if (hidden) prefs.hidden - e.key else prefs.hidden + e.key
            if (!hidden) {
                // A hidden app shouldn't stay visible on the home screen or in the dock.
                layout.pages.forEach { p -> p.removeAll { it.type == Item.TYPE_APP && it.app == e.key } }
                layout.dock.remove(e.key)
            }
            drawer.refresh(); rebuild()
        }
        s.item("App info") { repo.openInfo(e) }
        s.item("Uninstall", danger = true) {
            if (e.isWork) repo.openInfo(e)
            else startSafely(Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.pkg}")))
        }
        s.show()
    }

    private fun dockMenu(e: AppEntry) {
        Sheet(root).title(e.label, "In the dock")
            .item("Remove from dock") { layout.dock.remove(e.key); rebuild() }
            .item("Move left") { val i = layout.dock.indexOf(e.key); if (i > 0) { layout.dock.removeAt(i); layout.dock.add(i - 1, e.key); rebuild() } }
            .item("Move right") { val i = layout.dock.indexOf(e.key); if (i in 0 until layout.dock.size - 1) { layout.dock.removeAt(i); layout.dock.add(i + 1, e.key); rebuild() } }
            .item("App info") { repo.openInfo(e) }
            .show()
    }

    // Actions -------------------------------------------------------------------

    override fun runAction(action: Int, arg: Int) {
        when (action) {
            Actions.INDEX -> { feed.close(); drawer.open() }
            Actions.FEED -> { drawer.close(); feed.open() }
            Actions.SHADE -> expandShade()
            Actions.CONFIG -> startActivity(Intent(this, SettingsActivity::class.java))
            Actions.VAULT -> openVault()
            Actions.FOCUS -> {
                val m = if (arg in 5..240) arg else 50
                Focus.start(prefs, m); refreshWidgets()
                val hasWidget = layout.allItems().any { it.kind == "focus" }
                Sheet(root).title("Focus session started", "$m minutes." + if (hasWidget) "" else " Add the Focus widget to see the countdown.")
                    .button("Close") { Sheet.back() }.show()
            }
            Actions.EDIT -> homeMenu(pager.current)
        }
    }

    /** Opens the system notification shade. Uses a long-standing platform method, falls back to the feed. */
    private fun expandShade() {
        try {
            @Suppress("WrongConstant") val sbs = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sbs)
        } catch (e: Throwable) { feed.open() }
    }

    @Suppress("DEPRECATION")
    private fun openVault() {
        val km = getSystemService(KeyguardManager::class.java)!!
        if (!km.isDeviceSecure) {
            Sheet(root).title("Vault needs a screen lock", "Set a PIN, pattern or fingerprint in Android settings so hidden apps can be protected.")
                .item("Open security settings") { startSafely(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }
                .item("Open the vault without a lock") { drawer.open(vaultMode = true) }
                .show()
            return
        }
        val b = BiometricPrompt.Builder(this).setTitle("Open vault").setSubtitle("Hidden apps")
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else b.setDeviceCredentialAllowed(true)
        b.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { feed.close(); drawer.open(vaultMode = true) }
        })
    }

    private fun onboarding() {
        prefs.onboarded = true
        val rm = getSystemService(RoleManager::class.java)!!
        if (rm.isRoleHeld(RoleManager.ROLE_HOME)) return
        Sheet(root).title("Make LIFE.OS your home screen",
            "Swipe up for the index, down for signals, long-press anywhere to edit. Every permission is optional and listed in Config → Privacy.")
            .button("Not now") { Sheet.back() }
            .button("Set as home", primary = true) {
                Sheet.back()
                try { @Suppress("DEPRECATION") startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE) }
                catch (e: Exception) { startSafely(Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
            }
            .show()
    }

    // Gesture root ----------------------------------------------------------------

    /** Catches vertical swipes and two-finger swipes anywhere on the home screen. */
    inner class HomeRoot(ctx: Context) : FrameLayout(ctx) {
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
        private var downX = 0f; private var downY = 0f
        private var two = false
        private var intercepted = false

        private fun overlayOpen() = drawer.isOpen || feed.isOpen || Sheet.open.any { it.host === this }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (overlayOpen()) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; two = false; intercepted = false }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) two = true
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - downX; val dy = e.y - downY
                    if (abs(dy) > slop && abs(dy) > abs(dx) * 1.5f) { intercepted = true; return true }
                }
            }
            return false
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (overlayOpen()) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; two = false; intercepted = false }
                MotionEvent.ACTION_MOVE -> if (!intercepted) {
                    val dx = e.x - downX; val dy = e.y - downY
                    if (abs(dy) > slop && abs(dy) > abs(dx) * 1.5f) intercepted = true
                }
            }
            if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && e.pointerCount == 2) two = true
            if (e.actionMasked == MotionEvent.ACTION_UP && intercepted) {
                intercepted = false
                val dy = e.y - downY
                val action = when {
                    two && dy > 0 -> prefs.gTwoDown
                    dy < 0 -> prefs.gUp
                    else -> prefs.gDown
                }
                if (moving == null) runAction(action)
            }
            return true
        }
    }

    companion object {
        const val HOST_ID = 0x4C49
        /** Bump to replace older default layouts with the current one on update. */
        const val LAYOUT_VERSION = 2
        const val REQ_BIND = 11; const val REQ_CONFIG = 12; const val REQ_ROLE = 13
    }
}

