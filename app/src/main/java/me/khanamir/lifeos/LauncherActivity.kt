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
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.provider.Settings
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
import me.khanamir.lifeos.drawer.AppDrawer
import me.khanamir.lifeos.feed.FeedPanel
import me.khanamir.lifeos.feed.News
import me.khanamir.lifeos.feed.NotificationPanel
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.feed.Torch
import me.khanamir.lifeos.home.AppIconView
import me.khanamir.lifeos.home.CellLayout
import me.khanamir.lifeos.home.Dock
import me.khanamir.lifeos.home.PagesOverview
import me.khanamir.lifeos.home.DragController
import me.khanamir.lifeos.home.DragHost
import me.khanamir.lifeos.home.DragSource
import me.khanamir.lifeos.home.DropBar
import me.khanamir.lifeos.home.FolderIconView
import me.khanamir.lifeos.home.FolderView
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.home.HomeStyle
import me.khanamir.lifeos.home.HostedFrame
import me.khanamir.lifeos.home.ListHome
import me.khanamir.lifeos.home.PageIndicator
import me.khanamir.lifeos.home.Pager
import me.khanamir.lifeos.home.ResizeFrame
import me.khanamir.lifeos.home.screenRect
import me.khanamir.lifeos.standby.StandbyActivity
import me.khanamir.lifeos.status.StatusStrip
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Popup
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg
import me.khanamir.lifeos.widgets.Focus
import me.khanamir.lifeos.widgets.GlanceWidget
import me.khanamir.lifeos.widgets.WidgetCatalog
import me.khanamir.lifeos.widgets.WidgetView
import kotlin.math.abs
import kotlin.math.hypot

class LauncherActivity : Activity(), HomeCallbacks, DragHost {
    private lateinit var prefs: Prefs
    private lateinit var repo: AppRepository
    private lateinit var widgetHost: AppWidgetHost
    private lateinit var awm: AppWidgetManager
    private lateinit var root: Root
    private lateinit var homeBox: LinearLayout
    private lateinit var drawer: AppDrawer
    private lateinit var notif: NotificationPanel
    private lateinit var feed: FeedPanel
    private lateinit var library: me.khanamir.lifeos.drawer.AppLibrary
    private lateinit var media: me.khanamir.lifeos.media.MediaScreen
    private lateinit var living: me.khanamir.lifeos.home.LivingBackground
    private lateinit var drag: DragController
    private var listHome: ListHome? = null
    private var statusStrip: StatusStrip? = null
    private var folderView: FolderView? = null
    private var resizing: ResizeFrame? = null
    private var indicator: PageIndicator? = null
    private val icons = ArrayList<View>()
    private var rev = -1
    private var resumed = false
    private var pendingWidget: Pair<Int, Int>? = null
    private var openFolderItem: Item? = null
    private var insets = IntArray(4)

    override lateinit var layout: Layout
    override lateinit var pager: Pager
    override lateinit var dock: Dock
    override lateinit var dragLayer: FrameLayout
    override lateinit var dropBar: DropBar
    override val cols get() = prefs.cols
    override val rows get() = prefs.rows
    override val overlay: ViewGroup get() = root

    // Lifecycle -----------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        prefs = Prefs.get(this); repo = AppRepository.get(this)
        prefs.snakeOnLock = false; prefs.snakeLockV2 = true   // the snake on every lock is now opt-in again
        // Play and Characters moved from home pages to buttons in Notifications: add them once, right after Snake.
        if (!prefs.extrasToTiles) {
            val t = prefs.ccTiles.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
            val at = (t.indexOf("snake") + 1).takeIf { it > 0 } ?: t.size
            listOf("pals", "play").forEach { if (it !in t) t.add(at.coerceAtMost(t.size), it) }
            prefs.ccTiles = t.joinToString(","); prefs.extrasToTiles = true
        }
        if (!prefs.plannerTile) {
            val t = prefs.ccTiles.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
            if ("planner" !in t) t.add(((t.indexOf("pals") + 1).takeIf { it > 0 } ?: t.size).coerceAtMost(t.size), "planner")
            prefs.ccTiles = t.joinToString(","); prefs.plannerTile = true
        }
        awm = AppWidgetManager.getInstance(this); widgetHost = AppWidgetHost(this, HOST_ID)
        rev = prefs.rev
        HomeStyle.onWallpaper = prefs.wallpaper
        setupWindow()

        root = Root(this)
        living = me.khanamir.lifeos.home.LivingBackground(this)
        root.addView(living, FrameLayout.LayoutParams(-1, -1))
        homeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(homeBox, FrameLayout.LayoutParams(-1, -1))
        dropBar = DropBar(this).apply { visibility = View.GONE }
        root.addView(dropBar, FrameLayout.LayoutParams(-1, Theme.dpi(64), Gravity.TOP))
        drawer = AppDrawer(this, this) { runAction(it) }
        notif = NotificationPanel(this, ::startSafely) { runAction(it) }
        feed = FeedPanel(this, ::startSafely) { openConfig("feed") }
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
        root.addView(notif, FrameLayout.LayoutParams(-1, -1))
        root.addView(feed, FrameLayout.LayoutParams(-1, -1))
        library = me.khanamir.lifeos.drawer.AppLibrary(this, this)
        root.addView(library, FrameLayout.LayoutParams(-1, -1))
        media = me.khanamir.lifeos.media.MediaScreen(this, ::startSafely) { perm -> requestPermissions(arrayOf(perm), 77) }
        root.addView(media, FrameLayout.LayoutParams(-1, -1))
        library.onSwipeLeft = { media.open() }
        // Keep Android's back gesture off the middle of both screen edges on the home screen,
        // so edge swipes reach the news feed and the App Library. Android allows up to 200dp per edge.
        root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (Build.VERSION.SDK_INT >= 29) {
                val band = Theme.dpi(100); val edge = Theme.dpi(36); val cy = v.height / 2
                v.systemGestureExclusionRects = listOf(android.graphics.Rect(0, cy - band, edge, cy + band), android.graphics.Rect(v.width - edge, cy - band, v.width, cy + band))
            }
        }
        root.postDelayed({ library.prerender() }, 1500)
        dragLayer = FrameLayout(this)
        root.addView(dragLayer, FrameLayout.LayoutParams(-1, -1))
        pager = Pager(this); dock = Dock(this)
        drag = DragController(this, this)

        root.setOnApplyWindowInsetsListener { _, ins -> applyInsets(ins); ins }
        setContentView(root)

        val saved = LayoutStore.load(this)
        layout = if (saved != null && prefs.layoutVersion >= LAYOUT_VERSION) saved
                 else defaultLayout(saved?.dock).also { LayoutStore.save(this, it); prefs.layoutVersion = LAYOUT_VERSION }
        pinned = layout.shortcuts()
        buildHome()

        repo.addListener(appsChanged)
        me.khanamir.lifeos.data.Mindful.listeners.add { runOnUiThread { buildHome(); drawer.refresh(); library.refresh() } }
        SignalService.addListener(signals)
        val f = IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_DATE_CHANGED); addAction(Intent.ACTION_POWER_CONNECTED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(tick, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(tick, f)
        Torch.init(this)
        if (!prefs.onboarded) root.post { onboarding() } else if (intent?.action == ACTION_GUIDE) root.post { openGuide() } else root.postDelayed({ whatsNew() }, 900)
        // Background jobs aren't kept across reboots; the launcher starts at boot, so set them up here.
        if (!me.khanamir.lifeos.Rescue.safe(this)) try {
            me.khanamir.lifeos.widgets.Utility.schedule(this); me.khanamir.lifeos.widgets.Utility.scheduleAlerts(this); me.khanamir.lifeos.data.Backup.scheduleAuto(this)
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("schedule jobs", e) }
        if (intent?.action == me.khanamir.lifeos.feed.JobAlerts.ACTION_OPEN) root.post { feed.openJobs() }
    }

    // While another app is in front, clock and battery updates aren't redrawn; one refresh on return catches up.
    private var shown = false; private var batKey = -1
    override fun onStart() { super.onStart(); shown = true; try { widgetHost.startListening() } catch (_: Exception) {}; if (::pager.isInitialized) refreshWidgets() }
    override fun onStop() { super.onStop(); shown = false; try { widgetHost.stopListening() } catch (_: Exception) {} }

    /** Follow Android's auto-rotate (and its lock, in whichever orientation you locked it), or a fixed choice. */
    private fun applyRotation() {
        requestedOrientation = when (prefs.rotation) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }

    private var lastOrientation = 0
    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c)
        if (c.orientation != lastOrientation) {
            lastOrientation = c.orientation
            drag.cancel(); Popup.current?.dismiss()
            root.post { buildHome(); drawer.refresh(); library.refresh(); if (notif.isOpen) notif.refreshAll() }
        }
    }

    override fun onResume() {
        super.onResume(); resumed = true; idleArm()
        if (prefs.rev != rev) { recreate(); return }
        applyRotation(); lastOrientation = resources.configuration.orientation
        repo.reloadAsync(); placePins()
        // Morning greeting, night journal or weekly review: at most one, at most once a day.
        if (me.khanamir.lifeos.Rescue.safe(this)) root.postDelayed({ if (resumed) Snack.show(root, "Safe mode: widgets and extras are paused", "Exit") { me.khanamir.lifeos.Rescue.setSafe(this, false); recreate() } }, 600)
        else root.postDelayed({ if (resumed && !drawer.isOpen && !notif.isOpen && !feed.isOpen && !library.isOpen && !media.isOpen) try { me.khanamir.lifeos.widgets.Moments.check(root) { m -> Focus.start(prefs, m) } } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("moments", e) } }, 700)
        living.running = prefs.livingBg != 0 && !me.khanamir.lifeos.Rescue.safe(this)
        // Up for a minute without crashing: forget the crash streak.
        root.postDelayed({ me.khanamir.lifeos.Rescue.resetStreak(this) }, 60_000)
        applyStatusBar(); refreshWidgets(); updateBadges(); drawer.refresh(); homeRecents?.refresh(); if (notif.isOpen) notif.refreshAll()
        guide?.refresh()
    }
    override fun onPause() { super.onPause(); idleH.removeCallbacks(idleRun); resumed = false; drag.cancel(); media.onPause(); living.running = false }

    // Snake when home is left alone ------------------------------------------------------------
    // While music (not a video) plays and nobody touches the home screen for the chosen time, the snake opens.
    private val idleH = android.os.Handler(android.os.Looper.getMainLooper())
    private val idleRun = Runnable { idleCheck() }
    private fun idleArm(delay: Long = prefs.snakeIdle * 1000L) { idleH.removeCallbacks(idleRun); if (prefs.snakeIdle > 0 && resumed) idleH.postDelayed(idleRun, delay) }
    private fun idleCheck() {
        if (!resumed || prefs.snakeIdle <= 0) return
        // Not while you're arranging things.
        if (resizing != null || pagesView != null || guide != null) { idleArm(); return }
        val on = try { getSystemService(android.os.PowerManager::class.java)?.isInteractive == true } catch (e: Exception) { false }
        val locked = try { getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true } catch (e: Exception) { false }
        if (on && !locked && me.khanamir.lifeos.standby.PlayingNow.music(this)) {
            try { startActivity(Intent(this, me.khanamir.lifeos.standby.StandbyActivity::class.java).putExtra(me.khanamir.lifeos.standby.StandbyActivity.SNAKE, true).putExtra(me.khanamir.lifeos.standby.StandbyActivity.WHY, "idle")) } catch (e: Exception) {}
        } else idleArm(5000)   // keep an eye out: music may start while home stays untouched
    }
    override fun onUserInteraction() { super.onUserInteraction(); idleArm() }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 77) media.refresh()
        me.khanamir.lifeos.widgets.Utility.onPermissionResult(this, code)
    }

    override fun onDestroy() {
        repo.removeListener(appsChanged); SignalService.removeListener(signals)
        try { unregisterReceiver(tick) } catch (_: Exception) {}
        Sheet.closeAll(); super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == me.khanamir.lifeos.feed.JobAlerts.ACTION_OPEN) { closeOverlays(); feed.openJobs(); return }
        if (intent.action == ACTION_GUIDE) { root.post { if (guide?.isOpen != true) openGuide() }; return }
        if (intent.action != Intent.ACTION_MAIN || !intent.hasCategory(Intent.CATEGORY_HOME)) return
        val had = closeOverlays()
        if (!had && resumed) runAction(prefs.gHome)
    }

    /** Closes the top-most overlay. Returns true if anything was open. */
    private fun closeOverlays(): Boolean {
        var had = false
        if (Sheet.open.any { it.host === root }) { Sheet.closeAll(); had = true }
        if (gallery != null) { closeGallery(); had = true }
        Popup.current?.let { it.dismiss(); had = true }
        resizing?.let { dragLayer.removeView(it); resizing = null; had = true }
        folderView?.let { if (it.isOpen) { it.close(); had = true } }
        if (drawer.isOpen) { drawer.close(); had = true }
        if (notif.isOpen) { notif.close(); had = true }
        if (feed.isOpen) { feed.close(); had = true }
        if (media.isOpen) { media.close(); had = true }
        if (library.isOpen) { library.close(); had = true }
        if (listHome?.closePanels() == true) had = true
        return had
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            Sheet.back(root) -> {}
            pagesView != null -> closePages()
            guide?.back() == true -> {}
            gallery != null -> closeGallery()
            Popup.current != null -> Popup.current?.dismiss()
            resizing != null -> { dragLayer.removeView(resizing); resizing = null; commit() }
            folderView?.isOpen == true -> folderView?.close()
            drawer.isOpen -> drawer.close()
            notif.isOpen -> notif.close()
            feed.isOpen -> feed.back()
            media.isOpen -> media.back()
            library.isOpen -> library.back()
            listHome?.closePanels() == true -> {}
            else -> if (prefs.homeMode == 0) pager.snapTo(homeIndex())
        }
    }

    // Window and insets ------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        window.statusBarColor = 0; window.navigationBarColor = 0
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        window.isNavigationBarContrastEnforced = false
        if (prefs.wallpaper) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(ColorDrawable(Theme.withAlpha(0xFF000000.toInt(), prefs.scrim / 100f)))
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(ColorDrawable(Theme.p.bg))
        }
    }

    @Suppress("DEPRECATION")
    private fun applyStatusBar() {
        val hide = prefs.statusBar != 0
        val lightIcons = !prefs.wallpaper && !Theme.p.dark
        if (Build.VERSION.SDK_INT >= 30) {
            window.decorView   // the bar controller exists only once the window view does (Android 16 throws otherwise)
            val c = try { window.insetsController } catch (e: Exception) { null } ?: return
            c.setSystemBarsAppearance(if (lightIcons) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            if (hide) { c.hide(WindowInsets.Type.statusBars()); c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE } else c.show(WindowInsets.Type.statusBars())
        } else {
            var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (hide) f = f or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            window.decorView.systemUiVisibility = f
        }
    }

    @Suppress("DEPRECATION")
    private fun applyInsets(ins: WindowInsets) {
        var ime = 0
        if (Build.VERSION.SDK_INT >= 30) {
            val i = ins.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insets = intArrayOf(i.left, i.top, i.right, i.bottom); ime = ins.getInsets(WindowInsets.Type.ime()).bottom
        } else insets = intArrayOf(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
        val side = Theme.dpi(12)
        homeBox.setPadding(insets[0] + side, insets[1], insets[2] + side, insets[3] + Theme.dpi(8))
        drawer.setPadding(insets[0], insets[1] + Theme.dpi(8), insets[2], maxOf(insets[3], ime))
        library.setPadding(insets[0], insets[1], insets[2], maxOf(insets[3], ime))
        media.setPadding(insets[0], insets[1], insets[2], maxOf(insets[3], ime))
        notif.setPadding(insets[0] + Theme.dpi(20), insets[1] + Theme.dpi(4), insets[2] + Theme.dpi(20), insets[3])
        feed.setPadding(insets[0], 0, insets[2], 0); feed.setInsets(insets[1], insets[3])
        (dropBar.layoutParams as FrameLayout.LayoutParams).apply { topMargin = insets[1]; leftMargin = insets[0] + side; rightMargin = insets[2] + side }
        dropBar.requestLayout()
    }

    // Building ------------------------------------------------------------------------

    private fun defaultLayout(keepDock: List<Item>?): Layout {
        val c = prefs.cols; val r = prefs.rows
        val p0 = mutableListOf(Item.widget("glance", 0, 0, c, 1))
        val p1 = mutableListOf(Item.widget("focus", 0, 0, c, 2), Item.widget("lifespan", 0, 2, c, 2))
        if (r >= 6) p1.add(Item.widget("directives", 0, 4, c, 2))
        // A useful bottom row on page 1: calendar, clock, settings, store, files, if installed.
        val extras = listOf("com.google.android.calendar", "com.android.calendar", "com.bbk.calendar", "com.google.android.deskclock", "com.android.BBKClock",
            "com.android.settings", "com.android.vending", "com.google.android.apps.photos", "com.vivo.gallery")
        var x = 0
        for (pkg in extras) { if (x >= c) break; repo.findByPackage(pkg)?.let { if (p0.none { i -> i.app == it.key }) { p0.add(Item.app(it.key, x, r - 1)); x++ } } }
        val dock = keepDock?.filter { it.type == Item.TYPE_APP || it.type == Item.TYPE_FOLDER || it.type == Item.TYPE_SHORTCUT }?.toMutableList() ?: mutableListOf<Item>().also { d ->
            val intents = listOf(Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY))
            for (i in intents) repo.defaultPackageFor(i)?.let { pkg -> repo.findByPackage(pkg)?.let { e -> if (d.none { it.app == e.key }) d.add(Item.app(e.key, d.size, 0)) } }
        }
        dock.forEachIndexed { i, it -> it.x = i }
        return Layout(mutableListOf(p0, p1), dock)
    }

    private var homeRecents: me.khanamir.lifeos.drawer.RecentStrip? = null
    private fun buildHome() {
        icons.clear(); homeBox.removeAllViews(); listHome = null; statusStrip = null; indicator = null
        layout.prune { repo.find(it) != null }
        layout.pruneShortcuts { me.khanamir.lifeos.home.Pins.find(this, it).gone }
        if (prefs.statusBar == 1) {
            statusStrip = StatusStrip(this, { expandShade() }, { s -> openLive(s) }).apply { setPadding(Theme.dpi(prefs.statusMargin), 0, Theme.dpi(prefs.statusMargin), 0) }
            homeBox.addView(statusStrip, LinearLayout.LayoutParams(-1, Theme.dpi(prefs.statusHeight.coerceIn(24, 48))))
        } else if (prefs.statusBar == 2) homeBox.addView(View(this), LinearLayout.LayoutParams(-1, Theme.dpi(8)))
        if (prefs.homeMode != 0) { buildListHome(); return }

        pager.removeAllViews()
        pager.effect = prefs.transition; pager.infinite = prefs.infiniteScroll
        pager.onPullRight = if (prefs.feedOn && News.available(this)) ({ openFeed() }) else null
        pager.onPullLeft = if (prefs.libraryOn) ({ openLibrary() }) else null
        layout.pages.forEachIndexed { idx, items ->
            val g = CellLayout(this, idx, this).apply { cols = prefs.cols; rows = prefs.rows }
            items.forEach { item -> itemView(item, DragSource.PAGE)?.let { g.add(it, item) } }
            pager.addView(g)
        }
        pager.homeCount = layout.pages.size
        // Play and Characters are their own screens now, opened from their buttons in Notifications.
        pager.onPageChanged = { p -> indicator?.page = p }
        homeBox.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
        indicator = PageIndicator(this).apply { count = layout.pages.size; page = pager.current; contentDescription = "Pages. Long-press to arrange"; setOnLongClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); managePages(); true } }
        if (firstHomeBuild) { firstHomeBuild = false; val h = homeIndex(); if (h != 0) pager.post { pager.snapTo(h, false) } }
        homeBox.addView(indicator, LinearLayout.LayoutParams(-1, Theme.dpi(20)))
        if (prefs.searchBar) homeBox.addView(searchPill(), LinearLayout.LayoutParams(-1, Theme.dpi(52)).apply { setMargins(Theme.dpi(8), Theme.dpi(4), Theme.dpi(8), Theme.dpi(8)) })
        if (prefs.recentHome) homeRecents = me.khanamir.lifeos.drawer.RecentStrip(this, this, onWallpaper = true).also {
            homeBox.addView(it, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Theme.dpi(12); rightMargin = Theme.dpi(12) }) } else homeRecents = null
        dock.removeAllViews()
        dock.slots = prefs.dockCount.coerceAtLeast(1); dock.background = prefs.dockBg
        dock.setPadding(Theme.dpi(4), Theme.dpi(6), Theme.dpi(4), Theme.dpi(6))
        // In order, packed and centred by the dock; older layouts with gaps (x = 0, 2, 4…) close up here.
        layout.dock.sortBy { it.x }; layout.dock.forEachIndexed { i, it -> it.x = i }
        layout.dock.take(prefs.dockCount).forEachIndexed { i, item -> itemView(item, DragSource.DOCK, dockLabel = false)?.let { v -> v.tag = i; dock.addView(v) } }
        dock.visibility = if (prefs.dockCount == 0) View.GONE else View.VISIBLE
        homeBox.addView(dock, LinearLayout.LayoutParams(-1, Theme.dpi(84)).apply { leftMargin = Theme.dpi(4); rightMargin = Theme.dpi(4) })
        pager.snapTo(pager.current.coerceAtMost(pager.childCount - 1), animate = false)
        updateBadges()
    }

    private fun buildListHome() {
        val glance = GlanceWidget(this, this, Item.widget("glance", 0, 0, 4, 1))
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(24), Theme.dpi(8), 0) }
        header.addView(glance, LinearLayout.LayoutParams(-1, Theme.dpi(88)))
        val media = me.khanamir.lifeos.feed.MediaCard(this, onWallpaper = true)
        header.addView(media, LinearLayout.LayoutParams(-1, Theme.dpi(88)).apply { topMargin = Theme.dpi(8); rightMargin = Theme.dpi(8) })
        media.attach()
        val lh = ListHome(this, this, minimal = prefs.homeMode == 2, header = header)
        listHome = lh
        homeBox.addView(lh, LinearLayout.LayoutParams(-1, 0, 1f))
        if (prefs.searchBar) homeBox.addView(searchPill(), LinearLayout.LayoutParams(-1, Theme.dpi(52)).apply { setMargins(Theme.dpi(8), Theme.dpi(4), Theme.dpi(8), Theme.dpi(8)) })
    }

    private fun searchPill(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        // Home search: the theme's field style (pressed in, glass rim or underline); flat keeps the see-through pill.
        background = if (Theme.skin == me.khanamir.lifeos.theme.Skin.FLAT) roundBg(Theme.withAlpha(Theme.p.surface, if (prefs.wallpaper) 0.82f else 1f), 26f) else me.khanamir.lifeos.theme.Skin.field(26f)
        setPadding(Theme.dpi(16), 0, Theme.dpi(8), 0)
        addView(me.khanamir.lifeos.theme.GlyphButton(context, Glyphs.SEARCH, Theme.p.text2).apply { isClickable = false }, LinearLayout.LayoutParams(Theme.dpi(28), Theme.dpi(28)))
        addView(TextView(context).apply { Theme.style(this, Theme.p.text2, 15f); text = "Search apps, calculate, convert"; setPadding(Theme.dpi(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        // Search expand: the pill stretches up and out before the search opens, then settles back behind it.
        setOnClickListener { v ->
            v.pivotY = v.height.toFloat()
            v.animate().scaleX(1.04f).scaleY(1.12f).translationY(-Theme.dp(10)).alpha(0.6f).setDuration(120).setInterpolator(Theme.EASE).withEndAction {
                drawer.open(search = true)
                v.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f).setStartDelay(220).setDuration(200).start()
            }.start()
        }
    }

    private fun itemView(item: Item, source: DragSource, dockLabel: Boolean = true): View? = when (item.type) {
        Item.TYPE_APP -> repo.find(item.app)?.let { e -> AppIconView(this, e, item, this, source, showLabel = prefs.labels && dockLabel).also { icons.add(it) } }
        Item.TYPE_FOLDER -> FolderIconView(this, item, this, source).also { icons.add(it) }
        Item.TYPE_SHORTCUT -> me.khanamir.lifeos.data.ShortcutKey.parse(item.kind)?.let { k ->
            me.khanamir.lifeos.home.ShortcutIconView(this, item, me.khanamir.lifeos.home.Pins.find(this, k).info, k, prefs.labels && dockLabel,
                { v -> openShortcut(k, item.title, v) }) { v -> itemLongPress(v, item, null, source) }
        }
        // A widget that fails to build shows a quiet placeholder instead of taking the whole home screen down.
        Item.TYPE_WIDGET -> if (me.khanamir.lifeos.Rescue.safe(this)) me.khanamir.lifeos.widgets.PausedWidget(this, this, item, "Paused in safe mode")
            else try { WidgetCatalog.find(item.kind)?.make?.invoke(this, this, item) } catch (e: Throwable) { me.khanamir.lifeos.data.Diag.caught("widget ${item.kind}", e); me.khanamir.lifeos.widgets.PausedWidget(this, this, item, "Couldn't start this widget") }
        Item.TYPE_HOSTED -> if (me.khanamir.lifeos.Rescue.safe(this)) me.khanamir.lifeos.widgets.PausedWidget(this, this, item, "Paused in safe mode")
            else try { awm.getAppWidgetInfo(item.widgetId)?.let { info ->
                val hv = widgetHost.createView(applicationContext, item.widgetId, info)
                HostedFrame(this, hv) { v -> itemLongPress(v, item, null, DragSource.PAGE) }
            } } catch (e: Throwable) { me.khanamir.lifeos.data.Diag.caught("app widget", e); me.khanamir.lifeos.widgets.PausedWidget(this, this, item, "This app's widget failed") }
        else -> null
    }

    override fun commit() {
        LayoutStore.save(this, layout)
        val now = layout.shortcuts()
        if (now != pinned) { me.khanamir.lifeos.home.Pins.release(this, pinned - now, now); pinned = now }
        buildHome()
    }

    // Pinned shortcuts (websites from Chrome, chats, contacts) ---------------------------------
    private var pinned: Set<me.khanamir.lifeos.data.ShortcutKey> = emptySet()
    /** Puts shortcuts you accepted in another app on the home screen. */
    private fun placePins() {
        val have = layout.shortcuts().map { it.toString() }.toSet()
        val add = me.khanamir.lifeos.home.Pins.take(this).distinctBy { it.kind }.filter { it.kind !in have }
        if (add.isEmpty()) return
        var page = pager.current.coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0))
        add.forEach { page = layout.place(it, page, cols, rows) }
        commit()
        if (prefs.homeMode == 0) pager.post { pager.snapTo(page) }
    }
    private fun openShortcut(k: me.khanamir.lifeos.data.ShortcutKey, title: String, v: View) {
        val go = { me.khanamir.lifeos.home.Pins.start(this, k, v.screenRect())?.let { Snack.show(root, it) }; Unit }
        // An app that asks for unlock also asks when opened through its shortcut.
        if (repo.findByPackage(k.pkg)?.key?.let { it in prefs.lockedApps } == true) authenticate("Open $title", go) else go()
    }

    override fun addPage(): Int { layout.pages.add(mutableListOf()); commit(); return layout.pages.size - 1 }

    private fun refreshWidgets() {
        for (i in 0 until pager.childCount) (pager.getChildAt(i) as? ViewGroup)?.let { g -> for (j in 0 until g.childCount) (g.getChildAt(j) as? WidgetView)?.invalidate() }
        listHome?.let { it.invalidate(); it.updateSignals() }
        statusStrip?.invalidate()
    }

    private fun updateBadges() {
        val counts = SignalService.counts()
        for (v in icons) when (v) {
            is AppIconView -> v.count = counts[v.entry.pkg] ?: 0
            is FolderIconView -> v.count = v.item.children.sumOf { k -> repo.find(k)?.let { counts[it.pkg] } ?: 0 }
        }
        listHome?.updateSignals()
    }

    private val appsChanged: () -> Unit = {
        if (prefs.autoAddNew) autoAdd()
        if (!drag.dragging) buildHome(); drawer.refresh(); library.refresh()
    }
    private val signals: () -> Unit = { updateBadges() }
    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_POWER_CONNECTED && prefs.standbyCharging && resumed) { runAction(Actions.STANDBY); return }
            // Battery broadcasts come every few seconds while charging (voltage, temperature): redraw only when the
            // level or charging state shown actually changes.
            if (i.action == Intent.ACTION_BATTERY_CHANGED) {
                me.khanamir.lifeos.data.BatteryLog.record(c, i)   // history for the "until about…" estimate
                val k = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) * 8 + i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)
                if (k == batKey) return
                batKey = k
            }
            if (!shown) return
            refreshWidgets()
        }
    }

    private var known: Set<String>? = null
    private fun autoAdd() {
        val now = repo.apps.map { it.key }.toSet()
        val before = known; known = now
        if (before == null) return
        (now - before).forEach { k -> val sp = layout.findSpace(layout.pages.size - 1, 1, 1, cols, rows); if (sp != null) layout.pages.last().add(Item.app(k, sp.first, sp.second)) }
        LayoutStore.save(this, layout)
    }

    // Callbacks -----------------------------------------------------------------------

    override fun launch(e: AppEntry, v: View) {
        // Mindful pause: during focus for apps that rest, or before any app with a daily limit.
        val inFocus = me.khanamir.lifeos.data.Mindful.resting(this, e)
        val limit = me.khanamir.lifeos.data.Mindful.limit(prefs, e.pkg)
        if (inFocus || limit != null) { pauseWall(e, if (inFocus) Focus.remaining(prefs) ?: "" else null, limit) { proceed(e, v) }; return }
        proceed(e, v)
    }
    private fun proceed(e: AppEntry, v: View) {
        if (e.key in prefs.lockedApps) { authenticate("Open ${e.label}") { doLaunch(e, v) }; return }
        doLaunch(e, v)
    }
    private fun pauseWall(e: AppEntry, focusLeft: String?, limit: Int?, go: () -> Unit) {
        closeOverlays()
        var wall: View? = null
        wall = me.khanamir.lifeos.data.PauseWall(this, e, focusLeft, limit, onOpen = { root.removeView(wall); go() }, onClose = { root.removeView(wall) })
        wall.alpha = 0f; root.addView(wall, FrameLayout.LayoutParams(-1, -1)); wall.animate().alpha(1f).setDuration(Theme.ENTER).start()
    }

    private fun doLaunch(e: AppEntry, v: View) {
        val r = v.screenRect()
        repo.launch(e, r, android.app.ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height).toBundle())
    }

    override fun startSafely(i: Intent) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Snack.show(root, "No app on this phone can do that") }
    }

    override fun haptic() { root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
    override fun claimSwipe() { root.claimed = true }
    override fun doubleTapEmpty() = runAction(prefs.gDouble, "double")

    override fun swipeUpOnIcon(v: View, item: Item?, entry: AppEntry): Boolean {
        if (item == null) return false
        val target = prefs.swipeActions().optString(entry.key).takeIf { it.isNotBlank() } ?: return false
        repo.find(target)?.let { launch(it, v); return true }
        return false
    }

    override fun openFolder(item: Item, v: View) {
        openFolderItem = item
        folderView = FolderView(this, item, this, { f -> renameFolder(f) }, { f -> f.cover = !f.cover; commit(); folderView?.close(); Snack.show(root, if (f.cover) "Cover on: tap opens ${repo.find(f.children.firstOrNull())?.label ?: "the first app"}, swipe up opens the folder" else "Cover off") })
        folderView?.open(root)
    }

    private fun renameFolder(f: Item) {
        Sheet(root).title("Folder name").input("Folder", f.title) { t -> f.title = t.trim(); commit(); folderView?.close() }.show()
    }

    override fun emptyLongPress(page: Int, cx: Int, cy: Int) {
        if (prefs.locked) { lockedSheet(); return }
        homeMenu(page)
    }

    /** Long press on anything: popup with shortcuts and actions; moving the finger starts a drag (unless the layout is locked). */
    override fun itemLongPress(v: View, item: Item?, entry: AppEntry?, source: DragSource) {
        val pop = Popup(root)
        val locked = prefs.locked
        if (entry != null) repo.shortcuts(entry).forEach { sc -> pop.row(sc.shortLabel?.toString() ?: "", glyph = Glyphs.STAR) { repo.startShortcut(sc) } }
        when {
            item?.type == Item.TYPE_FOLDER -> {
                pop.row("Rename", Glyphs.EDIT) { renameFolder(item) }
                pop.row(if (item.cover) "Turn Cover off" else "Make it a Cover", Glyphs.SWIPE) { item.cover = !item.cover; commit() }
                if (!locked) pop.action(Glyphs.TRASH, "Remove folder", true) { layout.remove(item); commit() }
            }
            item?.type == Item.TYPE_WIDGET || item?.type == Item.TYPE_HOSTED -> {
                if (!locked) pop.row("Resize", Glyphs.GRID) { startResize(item) }
                (v as? WidgetView)?.configActions()?.forEach { (l, a) -> pop.row(l, Glyphs.EDIT) { a() } }
                if (item.type == Item.TYPE_HOSTED) awm.getAppWidgetInfo(item.widgetId)?.configure?.let {
                    pop.row("Widget settings", Glyphs.GEAR) { try { widgetHost.startAppWidgetConfigureActivityForResult(this, item.widgetId, 0, REQ_RECONFIG, null) } catch (_: Exception) {} }
                }
                if (!locked) pop.action(Glyphs.TRASH, "Remove widget", true) { removeItem(item) }
            }
            item?.type == Item.TYPE_SHORTCUT -> {
                me.khanamir.lifeos.data.ShortcutKey.parse(item.kind)?.let { repo.findByPackage(it.pkg) }?.let { e -> pop.row("${e.label} info", Glyphs.INFO) { repo.openInfo(e) } }
                if (!locked) pop.action(Glyphs.TRASH, "Remove shortcut", true) { removeItem(item) }
            }
            entry != null -> {
                pop.action(Glyphs.INFO, "App info") { repo.openInfo(entry) }
                pop.action(Glyphs.EDIT, "Edit") { editApp(entry, item) }
                when (source) {
                    DragSource.DRAWER -> { pop.action(Glyphs.PLUS, "Add to home") { addToHome(entry) }; pop.action(Glyphs.EYE_OFF, "Hide") { toggleHidden(entry) } }
                    DragSource.LIST -> { pop.action(Glyphs.CLOSE, "Remove from favourites") { prefs.setFavorites(prefs.favorites().filter { it != entry.key }); listHome?.rebuild() } }
                    else -> if (!locked && item != null) pop.action(Glyphs.CLOSE, "Remove") { removeItem(item) }
                }
                pop.action(Glyphs.TRASH, "Uninstall", true) { uninstall(entry) }
            }
        }
        pop.show(v.screenRect())
        if (!locked && source != DragSource.LIST) {
            drag.arm(v, item, entry, source, root.lastX, root.lastY, if (source == DragSource.FOLDER) openFolderItem else null) {
                pop.dismiss()
                if (source == DragSource.DRAWER) { drawer.visibility = View.GONE; drawer.close() }
                if (source == DragSource.FOLDER) folderView?.close()
            }
        }
    }

    private fun removeItem(item: Item) {
        layout.remove(item)
        if (item.type == Item.TYPE_HOSTED) try { widgetHost.deleteAppWidgetId(item.widgetId) } catch (_: Exception) {}
        commit()
        Snack.show(root, "Removed")
    }

    private fun editApp(e: AppEntry, item: Item?) {
        val s = Sheet(root).title(e.label)
        s.item("Rename", e.label.takeIf { it != e.originalLabel }, glyph = Glyphs.EDIT) {
            Sheet(root).title("Rename", "Empty restores ${e.originalLabel}").input(e.originalLabel, if (e.label != e.originalLabel) e.label else "") { n ->
                prefs.setRename(e.key, n); repo.reload(); repo.clearIcons(); buildHome(); drawer.refresh() }.show()
        }
        val sw = prefs.swipeActions().optString(e.key)
        s.item("Swipe-up action", repo.find(sw)?.label ?: "None", glyph = Glyphs.SWIPE) { pickApp("Swipe up on ${e.label} opens", allowNone = true) { k -> prefs.setSwipeAction(e.key, k); Snack.show(root, if (k == null) "Swipe action removed" else "Swipe up on the home icon to use it") } }
        s.item(if (e.key in prefs.favorites()) "Remove from list home" else "Add to list home", glyph = Glyphs.LIST) {
            val f = prefs.favorites(); if (e.key in f) f.remove(e.key) else f.add(e.key); prefs.setFavorites(f); listHome?.rebuild()
        }
        val lim = me.khanamir.lifeos.data.Mindful.limit(prefs, e.pkg)
        s.item("Daily limit", when (lim) { null -> "None"; 0 -> "Pause before opening"; else -> "$lim min" }, glyph = Glyphs.CLOCK) {
            val opts = listOf<Int?>(null, 0, 15, 30, 45, 60, 90, 120)
            val c = Sheet(root).title("Daily limit for ${e.label}", "Opening it from LIFE.OS shows a short pause with today's use. It also rests during focus")
            opts.forEach { m -> c.item(when (m) { null -> "No limit"; 0 -> "Pause before opening, no limit"; else -> "$m minutes a day" }, checked = m == lim) {
                me.khanamir.lifeos.data.Mindful.setLimit(prefs, e.pkg, m); buildHome()
                if (m != null && !repo.hasUsageAccess()) Snack.show(root, "Allow usage access in Config to see minutes used") } }
            c.show()
        }
        s.item(if (e.key in prefs.hidden) "Unhide" else "Hide in vault", glyph = Glyphs.EYE_OFF) { toggleHidden(e) }
        val lockedApp = e.key in prefs.lockedApps
        s.item(if (lockedApp) "Stop asking for unlock" else "Require unlock to open", glyph = if (lockedApp) Glyphs.UNLOCK else Glyphs.LOCK) {
            prefs.lockedApps = if (lockedApp) prefs.lockedApps - e.key else prefs.lockedApps + e.key
            Snack.show(root, if (lockedApp) "${e.label} opens normally" else "${e.label} now asks for fingerprint or PIN when opened from LIFE.OS")
        }
        s.show()
    }

    private fun toggleHidden(e: AppEntry) {
        val h = prefs.hidden
        if (e.key in h) prefs.hidden = h - e.key else {
            prefs.hidden = h + e.key
            layout.pages.forEach { p -> p.removeAll { it.type == Item.TYPE_APP && it.app == e.key } }
            layout.dock.removeAll { it.type == Item.TYPE_APP && it.app == e.key }
            layout.all().filter { it.type == Item.TYPE_FOLDER }.forEach { it.children.remove(e.key) }
            Snack.show(root, "${e.label} hidden. Search :vault or use the Vault gesture to find it.")
        }
        commit(); drawer.refresh()
    }

    private fun pickApp(title: String, allowNone: Boolean = false, done: (String?) -> Unit) {
        val s = Sheet(root).title(title)
        if (allowNone) s.item("None", glyph = Glyphs.CLOSE) { done(null) }
        repo.visible().forEach { e -> s.item(e.label, icon = repo.icon(e, Theme.dpi(28))) { done(e.key) } }
        s.show()
    }

    private fun addToHome(e: AppEntry) {
        if (prefs.homeMode != 0) { val f = prefs.favorites(); if (e.key !in f) { f.add(e.key); prefs.setFavorites(f) }; listHome?.rebuild(); Snack.show(root, "Added to your list"); return }
        val start = pager.current.coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0))
        for (p in (listOf(start) + layout.pages.indices.filter { it != start })) {
            val sp = layout.findSpace(p, 1, 1, cols, rows) ?: continue
            layout.pages[p].add(Item.app(e.key, sp.first, sp.second)); commit(); pager.snapTo(p); Snack.show(root, "Added to home"); return
        }
        layout.pages.add(mutableListOf(Item.app(e.key))); commit(); pager.snapTo(layout.pages.size - 1)
    }

    override fun appInfo(e: AppEntry) = repo.openInfo(e)
    override fun uninstall(e: AppEntry) { if (e.isWork) repo.openInfo(e) else startSafely(Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.pkg}"))) }
    override fun dragStarted(source: DragSource) { drawer.visibility = if (drawer.isOpen) View.VISIBLE else View.GONE }
    override fun dragEnded() {}

    private fun startResize(item: Item) {
        val p = layout.pageOf(item); if (p < 0) return
        pager.snapTo(p)
        val page = pager.page(p) ?: return
        val f = ResizeFrame(this, page, item, layout, cols, rows) { changed -> dragLayer.removeView(resizing); resizing = null; if (changed) commit() }
        resizing = f
        dragLayer.addView(f, FrameLayout.LayoutParams(-1, -1))
        Snack.show(root, "Drag the dots to resize. Tap outside when done.")
    }

    // Menus ---------------------------------------------------------------------------

    private fun homeMenu(page: Int) {
        Sheet(root).title("Home")
            .item("Widgets", glyph = Glyphs.WIDGETS) { widgetPicker(page) }
            .item("Wallpaper", glyph = Glyphs.DISPLAY) { startSafely(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) }
            .item("Home layout", listOf("Grid", "List", "Minimal")[prefs.homeMode], glyph = Glyphs.GRID) { chooseHomeMode() }
            .item("Organise into folders", "by category", glyph = Glyphs.FOLDER) { smartGroup() }
            .item("Lock layout", glyph = Glyphs.LOCK) { prefs.locked = true; Snack.show(root, "Layout locked. Long-press empty space to unlock.") }
            .apply { if (prefs.homeMode == 0) {
                item("Pages", "Move, remove or pick the page Home opens", glyph = Glyphs.GRID) { managePages() }
                item("Add page", glyph = Glyphs.PLUS) { addPage(); pager.snapTo(layout.pages.size - 1) }
                item("Weekly review", "Focus, habits, screen time, jobs, notes", glyph = Glyphs.LIST) { me.khanamir.lifeos.widgets.Moments.weekly(root) }
                item("Add dashboard page", "Motivation, screen time, time gone, phone, habits, notes", glyph = Glyphs.WIDGETS) { addDashboard() }
                item("Add utilities page", "Weather, speed, air, network, memory, temperature, clocks", glyph = Glyphs.GRID) { addUtilities() }
                if (layout.pages.size > 1) item("Remove this page", glyph = Glyphs.TRASH, danger = true) {
                    layout.pages[page].filter { it.type == Item.TYPE_HOSTED }.forEach { try { widgetHost.deleteAppWidgetId(it.widgetId) } catch (_: Exception) {} }
                    layout.pages.removeAt(page); commit() }
            } }
            .item("Config", glyph = Glyphs.GEAR) { openConfig(null) }
            .show()
    }

    // Pages overview ----------------------------------------------------------------------
    private var pagesView: PagesOverview? = null
    private var firstHomeBuild = true
    private fun homeIndex() = prefs.homePage.coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0))

    /** A small picture of a home page, for the overview. */
    private fun pageThumb(i: Int): android.graphics.Bitmap? = try {
        val v = pager.page(i)
        if (v == null || v.width == 0 || v.height == 0) null else {
            val s = 0.34f
            android.graphics.Bitmap.createBitmap((v.width * s).toInt().coerceAtLeast(1), (v.height * s).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                val c = android.graphics.Canvas(b); c.scale(s, s); v.draw(c) }
        }
    } catch (e: Throwable) { null }

    /** Move, remove and choose the home page. Opens from the home menu or a long-press on the page dots. */
    private fun managePages() {
        if (prefs.homeMode != 0 || pagesView != null) return
        if (prefs.locked) { Snack.show(root, "The layout is locked. Long-press empty space to unlock"); return }
        val v = PagesOverview(this, layout.pages.indices.map { pageThumb(it) }, homeIndex(), layout.pages.map { it.size },
            onDone = { order, home ->
                val gone = layout.pages.indices.filter { it !in order }
                gone.forEach { idx -> layout.pages[idx].filter { it.type == Item.TYPE_HOSTED }.forEach { try { widgetHost.deleteAppWidgetId(it.widgetId) } catch (_: Exception) {} } }
                val changed = gone.isNotEmpty() || order != layout.pages.indices.toList() || home != homeIndex()
                val newPages = order.map { layout.pages[it] }
                layout.pages.clear(); layout.pages.addAll(newPages)
                if (layout.pages.isEmpty()) layout.pages.add(mutableListOf())
                prefs.homePage = home
                closePages()
                if (changed) { commit(); Snack.show(root, "Pages arranged") }
            },
            onOpen = { pos -> pager.post { pager.snapTo(pos.coerceIn(0, layout.pages.size - 1)) } },
            onAdd = { addPage(); pager.post { pager.snapTo(layout.pages.size - 1, false); pager.postDelayed({ managePages() }, 250) } },
            onCancel = { closePages() })
        root.addView(v, FrameLayout.LayoutParams(-1, -1)); pagesView = v
        v.alpha = 0f; v.animate().alpha(1f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
    }
    private fun closePages() { pagesView?.let { root.removeView(it) }; pagesView = null }

    /** A ready-made page of LIFE.OS widgets, laid out for the current grid. */
    private fun addDashboard() {
        val c = cols; val r = rows
        val half = (c + 1) / 2
        val page = mutableListOf(
            Item.widget("motivation", 0, 0, c, 1),
            Item.widget("screentime", 0, 1, c, 2),
            Item.widget("progress", 0, 3, half, 2),
            Item.widget("phone", half, 3, c - half, 2),
        )
        if (r >= 7) page.add(Item.widget("habits", 0, 5, c, 2)) else page.add(Item.widget("habits", 0, 5, c, (r - 5).coerceAtLeast(1)))
        layout.pages.add(page.filter { it.y + it.h <= r }.toMutableList()); commit(); pager.snapTo(layout.pages.size - 1)
        Snack.show(root, "Dashboard page added. Long-press a widget to resize or remove it")
    }

    /** A page of small utility tiles, two per row, packed for the current grid. */
    private fun addUtilities() {
        val c = cols; val r = rows
        val half = c / 2
        if (half < 2) { Snack.show(root, "The grid is too narrow for small tiles"); return }
        val big = if (me.khanamir.lifeos.feed.News.available(this)) listOf("weather", "speed") else listOf("ram", "temp")
        val small = (if (me.khanamir.lifeos.feed.News.available(this)) listOf("air", "netmeter", "sun", "worldclock", "ram", "temp", "storage", "countdown")
                     else listOf("netmeter", "worldclock", "storage", "countdown"))
        val page = mutableListOf<Item>()
        page.add(Item.widget(big[0], 0, 0, half, 2)); page.add(Item.widget(big[1], half, 0, c - half, 2))
        var y = 2; var i = 0
        while (y < r && i < small.size) {
            page.add(Item.widget(small[i], 0, y, half, 1)); i++
            if (i < small.size) { page.add(Item.widget(small[i], half, y, c - half, 1)); i++ }
            y++
        }
        layout.pages.add(page); commit(); pager.snapTo(layout.pages.size - 1)
        Snack.show(root, if (me.khanamir.lifeos.widgets.Utility.city(this) == null && me.khanamir.lifeos.feed.News.available(this)) "Utilities page added. Tap Weather to set your city" else "Utilities page added. Long-press a tile to resize or remove it")
    }

    /** Smart grouping: apps not yet on the home screen go into category folders on a new page. */
    private fun smartGroup() {
        val onHome = layout.all().flatMap { listOfNotNull(it.app) + it.children }.toSet()
        val groups = repo.visible().filter { it.key !in onHome && !it.isWork }.groupBy { repo.categoryName(it.category) }
            .filter { it.value.size >= 2 }.toSortedMap()
        if (groups.isEmpty()) { Snack.show(root, "Nothing to group: your apps are already on the home screen"); return }
        val page = mutableListOf<Item>(); var i = 0
        for ((name, apps) in groups) {
            if (i >= cols * rows) break
            page.add(Item(LayoutStore.newId(), Item.TYPE_FOLDER, i % cols, i / cols, 1, 1, title = name, children = apps.map { it.key }.toMutableList())); i++
        }
        layout.pages.add(page); commit(); pager.snapTo(layout.pages.size - 1)
        Snack.show(root, "Made ${page.size} folders on a new page", "Undo") { layout.pages.remove(page); commit() }
    }

    private fun chooseHomeMode() {
        val names = listOf("Grid" to "Pages, widgets, folders, dock", "List" to "Favourites with notifications and a wave alphabet", "Minimal" to "Text only, fewer distractions")
        val s = Sheet(root).title("Home layout")
        names.forEachIndexed { i, (n, d) -> s.item(n, d, checked = prefs.homeMode == i) { prefs.homeMode = i; if (i != 0 && prefs.favorites().isEmpty()) seedFavorites(); buildHome() } }
        s.show()
    }

    private fun seedFavorites() {
        val keys = (layout.dock.mapNotNull { it.app } + layout.pages.flatten().mapNotNull { it.app }).distinct().take(8)
        prefs.setFavorites(keys)
    }

    private fun lockedSheet() {
        Sheet(root).title("Home layout is locked", "Nothing can be moved, added or removed until you unlock it.")
            .button("Unlock", primary = true) {
                Sheet.back(root)
                if (prefs.lockNeedsAuth) authenticate("Unlock home layout") { prefs.locked = false; Snack.show(root, "Layout unlocked") }
                else { prefs.locked = false; Snack.show(root, "Layout unlocked") }
            }.show()
    }

    private var gallery: me.khanamir.lifeos.widgets.WidgetGallery? = null
    private fun closeGallery() { gallery?.let { g -> g.animate().alpha(0f).setDuration(Theme.FAST).withEndAction { root.removeView(g) }.start() }; gallery = null }

    /** Full-screen widget gallery: live miniatures of LIFE.OS widgets, preview images of other apps' widgets. */
    private fun widgetPicker(page: Int) {
        if (gallery != null) return
        val g0 = pager.page(0)
        val cw = if (g0 != null && g0.width > 0) g0.cellW else Theme.dp(90); val ch = if (g0 != null && g0.height > 0) g0.cellH else Theme.dp(110)
        val providers = (try { awm.installedProviders } catch (e: Exception) { emptyList<AppWidgetProviderInfo>() }).map { info ->
            val app = repo.findByPackage(info.provider.packageName)
            val label = try { info.loadLabel(packageManager) } catch (e: Exception) { info.provider.shortClassName }
            Triple(info, "${app?.label ?: info.provider.packageName} · $label", app?.let { android.graphics.drawable.BitmapDrawable(resources, repo.icon(it, Theme.dpi(40))) } as android.graphics.drawable.Drawable?)
        }.sortedBy { it.second.lowercase() }
        val g = me.khanamir.lifeos.widgets.WidgetGallery(this, this, cols, rows, cw, ch,
            onPick = { kind, w, h -> closeGallery(); place(page, Item.widget(kind, 0, 0, w, h)); Snack.show(root, "Added. Long-press it to resize or move") },
            providers = providers, providerSpan = { spanFor(it) },
            onPickProvider = { info -> closeGallery(); bindWidget(info, page) },
            onClose = { closeGallery() })
        gallery = g
        root.addView(g, FrameLayout.LayoutParams(-1, -1))
    }

    private fun place(page0: Int, item: Item) {
        val page = page0.coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0))
        for (p in (listOf(page) + layout.pages.indices.filter { it != page })) {
            val sp = layout.findSpace(p, item.w, item.h, cols, rows) ?: continue
            item.x = sp.first; item.y = sp.second; layout.pages[p].add(item); commit(); pager.snapTo(p); return
        }
        layout.pages.add(mutableListOf(item.also { it.x = 0; it.y = 0 })); commit(); pager.snapTo(layout.pages.size - 1)
    }

    // Android widgets --------------------------------------------------------------------

    private fun spanFor(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val g = pager.page(0)
        val cw = if (g != null && g.width > 0) g.cellW else Theme.dp(76); val ch = if (g != null && g.height > 0) g.cellH else Theme.dp(110)
        var w = Math.ceil(info.minWidth / cw.toDouble()).toInt().coerceIn(1, cols); var h = Math.ceil(info.minHeight / ch.toDouble()).toInt().coerceIn(1, rows)
        if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0) { w = info.targetCellWidth.coerceIn(1, cols); h = info.targetCellHeight.coerceIn(1, rows) }
        return w to h
    }

    private fun bindWidget(info: AppWidgetProviderInfo, page: Int) {
        val id = widgetHost.allocateAppWidgetId(); pendingWidget = id to page
        val ok = try { awm.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) } catch (e: Exception) { false }
        if (ok) configureWidget(id) else @Suppress("DEPRECATION") startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile), REQ_BIND)
    }

    private fun configureWidget(id: Int) {
        if (awm.getAppWidgetInfo(id)?.configure != null) try { widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null); return } catch (_: Exception) {}
        addHosted(id)
    }

    private fun addHosted(id: Int) {
        val page = (pendingWidget?.second ?: pager.current).coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0)); pendingWidget = null
        val info = awm.getAppWidgetInfo(id) ?: return
        val (w, h) = spanFor(info)
        place(page, Item(LayoutStore.newId(), Item.TYPE_HOSTED, 0, 0, w, h, widgetId = id))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (me.khanamir.lifeos.widgets.Voice.deliver(requestCode, resultCode, data)) return
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)?.takeIf { it != -1 } ?: pendingWidget?.first ?: -1
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK && id != -1) configureWidget(id) else cancelWidget(id)
            REQ_CONFIG -> if (resultCode == RESULT_OK && id != -1) addHosted(id) else cancelWidget(id)
            REQ_RECONFIG -> commit()
        }
    }
    private fun cancelWidget(id: Int) { if (id != -1) try { widgetHost.deleteAppWidgetId(id) } catch (_: Exception) {}; pendingWidget = null }

    // Actions -----------------------------------------------------------------------------

    fun runAction(action: Int) = runAction(action, null)

    private fun runAction(action: Int, gesture: String?) {
        when (action) {
            Actions.DRAWER -> drawer.open()
            Actions.SEARCH -> drawer.open(search = true)
            Actions.NOTIFICATIONS -> notif.open()
            Actions.SHADE -> expandShade()
            Actions.QUICK_SETTINGS -> expandShade(quick = true)
            Actions.STANDBY -> startActivity(Intent(this, StandbyActivity::class.java))
            // Locking from a gesture needed device admin, which LIFE.OS no longer asks for: the screen goes dark instead.
            Actions.LOCK -> startActivity(Intent(this, StandbyActivity::class.java))
            Actions.OPEN_APP -> gesture?.let { repo.find(prefs.gestureApp(it)) }?.let { e -> repo.launch(e) } ?: drawer.open()
            Actions.TORCH -> Torch.toggle(this)
            Actions.CONFIG -> openConfig(null)
            Actions.VAULT -> authenticate("Open vault") { drawer.open(vaultMode = true) }
            Actions.EDIT -> homeMenu(pager.current.coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0)))
            Actions.FIRST_PAGE -> if (prefs.homeMode == 0) pager.snapTo(homeIndex())
            Actions.TOGGLE_STATUS -> { prefs.statusBar = if (prefs.statusBar == 0) 1 else 0; applyStatusBar(); buildHome() }
            Actions.FEED -> openFeed()
            Actions.LIBRARY -> openLibrary()
            Actions.MEDIA -> { closeOverlays(); media.open() }
            Actions.SNAKE -> me.khanamir.lifeos.standby.SnakeOnLock.button(this)
        }
    }

    private fun openLibrary() { closeOverlays(); library.open() }

    private fun openFeed() {
        if (!News.available(this)) { Snack.show(root, "The news feed is in the standard build; this is the offline build"); return }
        if (!prefs.feedOn) { Snack.show(root, "News feed is off in Config"); return }
        closeOverlays(); feed.open()
    }

    private fun openConfig(section: String?) {
        startActivity(Intent(this, SettingsActivity::class.java).apply { if (section != null) putExtra("section", section) })
    }

    /** System shade (or quick settings). Uses the long-standing StatusBarManager methods; falls back to our panel. */
    /** The live pill: back to a call or timer; for a ringing call or alarm, the panel with its big buttons on top. */
    private fun openLive(s: me.khanamir.lifeos.feed.Signal) {
        if (s.live == me.khanamir.lifeos.feed.Live.CALL_IN || s.live == me.khanamir.lifeos.feed.Live.ALARM) { notif.open(); return }
        if (!me.khanamir.lifeos.feed.SignalService.fire(this, s.intent ?: s.full)) repo.findByPackage(s.pkg)?.let { repo.launch(it) }
    }

    private fun expandShade(quick: Boolean = false) {
        try {
            @Suppress("WrongConstant") val sbs = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod(if (quick) "expandSettingsPanel" else "expandNotificationsPanel").invoke(sbs)
        } catch (e: Throwable) { notif.open() }
    }

    @Suppress("DEPRECATION")
    private fun authenticate(title: String, ok: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (km?.isDeviceSecure != true) { ok(); return }
        val fx = if (prefs.unlockFx != 0) me.khanamir.lifeos.ui.UnlockFx(this, prefs.unlockFx, title).also { it.show(root) } else null
        val b = BiometricPrompt.Builder(this).setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else b.setDeviceCredentialAllowed(true)
        b.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { if (fx != null) fx.finish(true) { ok() } else ok() }
            override fun onAuthenticationError(code: Int, msg: CharSequence?) { fx?.finish(false) {} }
        })
    }

    private fun onboarding() {
        prefs.onboarded = true; prefs.seenVersion = versionName()
        openGuide()
    }

    private var guide: me.khanamir.lifeos.ui.Guide? = null
    /** The setup guide (first run, or Settings → About → Setup guide). */
    private fun openGuide() {
        closeOverlays()
        val rm = getSystemService(RoleManager::class.java)
        guide = me.khanamir.lifeos.ui.Guide(this, root, object : me.khanamir.lifeos.ui.Guide.Hooks {
            override fun isHome() = rm?.isRoleHeld(RoleManager.ROLE_HOME) == true
            override fun askHome() { if (rm != null) try { @Suppress("DEPRECATION") startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE) } catch (e: Exception) { startSafely(Intent(Settings.ACTION_HOME_SETTINGS)) } }
            override fun setHomeMode(mode: Int) { prefs.homeMode = mode; if (mode != 0) seedFavorites(); buildHome() }
            override fun usageOn() = repo.hasUsageAccess()
            override fun done(lookChanged: Boolean) { guide = null; if (lookChanged) recreate() }
        }).also { it.show() }
    }

    private fun versionName() = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }

    /** After an update: a short list of what's new, once. */
    private fun whatsNew() {
        val v = versionName(); if (v.isBlank() || prefs.seenVersion == v || !resumed) return
        val first = prefs.seenVersion.isBlank(); prefs.seenVersion = v
        if (first) return
        val s = Sheet(root).title("What's new in $v", "Everything is in Settings; the setup guide shows the highlights")
        listOf(
            "Add websites and shortcuts to home" to "Chrome's Install app and Add to Home screen now work with LIFE.OS, and so do shortcuts from other apps, like chats and contacts",
            "Equalizer fix" to "The Studio look no longer crashes when the equalizer opens",
            "Sing along" to "Vocals only or Music only (karaoke) with lyrics, volume up to 200%, and a new Studio look for the equalizer",
            "Equalizer" to "Ten bands, preamp, bass, surround, loudness, reverb, balance, 18 presets, your own presets and a preset per output",
            "Recents by person" to "Group recents by day, by person or every call, and filter by SIM",
            "Calls by date" to "Search calls by date (23 dec, yesterday, monday), a Date and a To call back filter, and time between calls in each number's history",
            "Banking apps work again" to "Removed everything banking apps and Play Protect object to: reel counter, Life Text, notification reading, overlays, gesture lock and intruder photo",
            "Installs from a browser again" to "The reel counter moved to the Messages build, so the standard download isn't blocked by Play Protect",
            "Rainy café wallpaper" to "Rain is now a café street through a misted window: neon reflections, puddle ripples, dripping awning. Touch to wipe the glass",
            "Reel counter" to "Counts reels you scroll in Instagram, YouTube Shorts and more, with a floating brain that gets tired; turn it on from Planner → Reels today",
            "Planner that changes with your day" to "A living meadow, koi pond, night sky, reef or village that grows as you finish things, habit tiles, levels, sleep and energy",
            "Themes change everything" to "Soft, Glass and Paper styles reshape every panel, card, sheet and text field; pick one in Settings → Look → Interface style",
            "Peeking battery buddies" to "A cat, bunny, bear, frog, penguin, ghost, robot or fox peeks from behind your battery with its paws on top",
            "Messages read properly" to "Opening a conversation clears its badge, the inbox opens on Unread, and the newest code always shows",
            "Truecaller names" to "Unknown callers show the name Truecaller gave them, with a spam mark, on the call screen and in history",
            "Calls and Messages fixes" to "Held keypad tones (# works in phone menus), stronger lock-screen calls, newest OTP only, better grouping and mark-as-read",
            "Buddy everywhere and Wallet" to "Your battery buddy can sit in Android's status bar in every app, and the Planner has a Wallet card for spending against a budget",
            "Liquid heart and more" to "Liquid-fill favourites, shimmer loading, menus that grow from your finger, and a month calendar, life balance wheel and vision board in the Planner",
            "Battery buddy" to "A character beside your battery, switches that squash, gliding drawer tabs and hold-to-confirm for deletes",
            "Planner and new themes" to "A Planner page in Notifications (score, Top 3, habits, water, mood, tree, savings, reading, goals) and 7 themes: Ember, Cloud, Aurora, Garden, Blush, Sage, Midnight",
            "Smarter search box" to "15% of 200, 5'10 to cm, 5 kilometers to miles, timer 1.5h, alarm noon, and web searches open in your browser",
            "Call audio device" to "Settings → Phone → Start calls on: earpiece, speaker or a chosen Bluetooth device; plus a lock-screen calls check",
            "Wallpaper smoothness" to "Choose Smooth, Balanced or Battery saver frame rates for the live wallpaper; the app is 1.4 MB smaller",
            "D-pad handle" to "Drag the handle in the middle of the D-pad in any direction to steer; it glides back when you let go",
            "Handheld game player" to "Games play in a pocket-console shell with buttons that sink, a smoother D-pad or thumb stick, a turn key and rumble for crashes, shots and jumps",
            "Arcade games screen" to "Play opens on an animated arcade backdrop, with grid or list view, console filters and badges, and the close button in its place",
            "Tidier Config" to "Config opens on ten categories, most-used first, with a search box that finds any setting",
            "AI live wallpaper" to "An assistant orb that reacts to voices around the phone, with a face scan and recording timer when someone talks. Great on the lock screen. Nothing is recorded",
            "Play and Characters buttons" to "Games and characters open instantly from their own buttons in Notifications, next to Snake, instead of being pages after your home pages",
            "Battery: percent inside, and how long it lasts" to "The battery shows its percentage inside, filled to the charge. Notifications shows when it should run out, learned from how you use the phone, or when it'll be full",
            "Light controls" to "With the flashlight on, Notifications shows every light your phone has, each with its own switch and a brightness slider where the phone allows",
            "Live calls, alarms and timers" to "Answer or decline calls, snooze or stop alarms and control timers with big buttons at the top of Notifications. A pill on the home status bar takes you back",
            "Smoother and lighter" to "Less battery in the background, steadier animations while you swipe, a smaller download, and a security fix for phone calls",
            "Lock screen wallpaper" to "Give the lock screen its own live wallpaper; it changes to your home style as you unlock. Settings → Live wallpaper → Lock screen",
            "Caller photos" to "Their photo shows big over the call clip as a Poster, Card, Duotone or Halo, auto-fixed and cropped to the face. Phone → their name → Caller photo",
            "Clear call ended screen" to "The call look stops the moment a call ends; a red hang-up animation plays and the screen closes in about 2 seconds",
            "Style switcher on the music screen" to "Arrows on the right edge change the look on the fly; tap the number for the full list",
            "11 music visualizers" to "Swipe the music screen left or right to change the look, long-press for the list. Vortex and Kaleido zoom into their own picture forever. Auto-change picks a new one every 32 beats",
            "New live wallpapers" to "Mesh, Rain, Black hole, Daylight (follows your real time) and Fireflies. Settings → Live wallpaper",
            "Snake button: lock or not" to "Choose whether the Snake button locks the phone or just opens the snake",
            "Characters interact" to "With two or more on the page they chat in speech bubbles, play-fight, show off and race",
            "Soft tones" to "Ringtones, message sounds and gentle alarms made for LIFE.OS, plus soft keypad taps. Settings → Sounds",
            "Game Boy and Game Boy Color" to "Play .gb and .gbc games in Play with the same controller; includes Libbet and the Magic Floor",
            "Back to the game list" to "Multi-game carts: leave a game from the menu and pick another",
            "Bolt and Cubey" to "Two more characters for the Characters page",
            "New characters" to "A robot, a fox, a knight, a mage, a rogue, a barbarian and a skeleton. Put up to four on the Characters page together; they wander, sit, wave to each other, and you can throw them",
            "8-way D-pad and A+B combo" to "Diagonals as easy as straight lines; one button for jump and fire together (hold or rapid); multi-game carts (board 227) play",
            "Play page: NES games" to "Continue where you left off, add your own .nes games, sort and search; works offline",
            "New game controller" to "Bigger buttons laid out for portrait and landscape, Turbo A/B, quick Save, Load and Fast, button sizes",
            "New Control Center" to "Connections block, tall brightness and volume sliders, wide or small tiles, stacked notifications with inline reply and swipe to snooze",
            "Discover stays fresh" to "Ranked by freshness, New marks for stories since your last visit, pull down to refresh",
            "Tech news" to "TechCrunch, The Verge, Gadgets 360 and Ars Technica in Discover (Feed settings → Sources)",
            "Life Call" to "Your dialer, with spam and telemarketer controls",
        ).forEach { (t, d) -> s.item(t, d) {} }
        s.button("Setup guide") { Sheet.back(root); openGuide() }.button("Got it", primary = true) { Sheet.back(root) }.show()
    }

    private fun askHomeRole(rm: RoleManager) {
        Sheet(root).title("Set LIFE.OS as your home app?", "Then the home button brings you here. You can switch back any time in Android settings.")
            .button("Not now") { Sheet.back(root) }
            .button("Set as home", primary = true) {
                Sheet.back(root)
                try { @Suppress("DEPRECATION") startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE) }
                catch (e: Exception) { startSafely(Intent(Settings.ACTION_HOME_SETTINGS)) }
            }.show()
    }

    // Gesture root --------------------------------------------------------------------------

    /** Home gestures: vertical swipes, two-finger swipes, pinch, swipe right (list home), and drag routing. */
    inner class Root(ctx: Context) : FrameLayout(ctx) {
        var lastX = 0f; var lastY = 0f
        var claimed = false
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
        private var downX = 0f; private var downY = 0f
        private var mode = 0           // 0 none, 1 vertical, 2 two-finger, 3 pinch, 4 horizontal (list home)
        private var startSpan = 0f
        private var twoY = 0f

        private fun overlayOpen() = drawer.isOpen || notif.isOpen || feed.isOpen || library.isOpen || media.isOpen || folderView?.isOpen == true || resizing != null ||
            Sheet.open.any { it.host === this } || Popup.current != null

        private var wpTouchAt = 0L
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            lastX = e.rawX; lastY = e.rawY
            // Rain wallpaper: let the finger wipe the misted glass (a few times a second, only on the home screen).
            if ((e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) && prefs.wpMode == me.khanamir.lifeos.wallpaper.Scene.RAIN && !overlayOpen()) {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - wpTouchAt > 40) { wpTouchAt = now
                    try { android.app.WallpaperManager.getInstance(context).sendWallpaperCommand(windowToken, "lifeos.touch", e.rawX.toInt(), e.rawY.toInt(), 0, null) } catch (_: Exception) {} }
            }
            if (drag.isArmed) {
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> if (drag.move(e.rawX, e.rawY)) return true
                    MotionEvent.ACTION_UP -> { if (drag.dragging) { drag.up(e.rawX, e.rawY); return true } else drag.disarm() }
                    MotionEvent.ACTION_CANCEL -> drag.cancel()
                }
            }
            return super.dispatchTouchEvent(e)
        }

        private fun span(e: MotionEvent) = if (e.pointerCount < 2) 0f else hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (overlayOpen() || drag.dragging) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; mode = 0; claimed = false }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) { startSpan = span(e); twoY = (e.getY(0) + e.getY(1)) / 2 }
                MotionEvent.ACTION_MOVE -> {
                    if (e.pointerCount >= 2) {
                        val s = span(e); val y = (e.getY(0) + e.getY(1)) / 2
                        if (startSpan > 0 && abs(s - startSpan) > Theme.dp(60)) { mode = 3; return true }
                        if (abs(y - twoY) > Theme.dp(60)) { mode = 2; return true }
                    } else {
                        val dx = e.x - downX; val dy = e.y - downY
                        if (!claimed && abs(dy) > slop && abs(dy) > abs(dx) * 1.5f) { mode = 1; return true }
                        if (prefs.homeMode != 0 && dx > slop * 2 && abs(dx) > abs(dy) * 2) { mode = 4; return true }
                        if (prefs.homeMode != 0 && prefs.libraryOn && dx < -slop * 2 && abs(dx) > abs(dy) * 2) { mode = 5; return true }
                    }
                }
            }
            return false
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (overlayOpen()) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; mode = 0 }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) { startSpan = span(e); twoY = (e.getY(0) + e.getY(1)) / 2 }
                MotionEvent.ACTION_MOVE -> if (mode == 0 && e.pointerCount == 1 && abs(e.y - downY) > slop) mode = 1
                MotionEvent.ACTION_UP -> {
                    when (mode) {
                        1 -> { val dy = e.y - downY; if (dy < 0) runAction(prefs.gUp, "up") else runAction(prefs.gDown, "down") }
                        2 -> {}
                        4 -> if (prefs.feedOn && News.available(context)) openFeed()
                        5 -> openLibrary()
                    }
                    mode = 0
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (mode == 3) { val s = span(e); runAction(if (s < startSpan) prefs.gPinchIn else prefs.gPinchOut, "pinch") }
                    else if (mode == 2) { val y = (e.getY(0) + e.getY(1)) / 2; runAction(if (y < twoY) prefs.gTwoUp else prefs.gTwoDown, "two") }
                    mode = -1
                }
            }
            return true
        }
    }

    companion object {
        const val HOST_ID = 0x4C49
        const val ACTION_GUIDE = "me.khanamir.lifeos.GUIDE"
        const val REQ_BIND = 11; const val REQ_CONFIG = 12; const val REQ_ROLE = 13; const val REQ_RECONFIG = 14
        /** Bump to replace older default layouts (v1/v2 neon widgets) with the current one on update. */
        const val LAYOUT_VERSION = 3
    }
}

@Suppress("unused") private val keepFocus = Focus
@Suppress("unused") private val keepType = Type
