package me.khanamir.lifeos.feed

import android.app.ActivityOptions
import android.app.NotificationManager
import android.app.UiModeManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Actions
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Popup
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg
import me.khanamir.lifeos.widgets.Focus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Quick tiles. Android 10+ doesn't let apps switch Wi-Fi, Bluetooth, mobile data, airplane mode,
 * hotspot or location themselves, so those tiles show the live state and open Android's own panel.
 * Torch, Do not disturb, auto-rotate, auto-brightness, ring mode and focus switch right here.
 */
object Tiles {
    class Def(val key: String, val label: String, val glyph: String, val direct: Boolean)
    val ALL = listOf(
        Def("wifi", "Wi-Fi", Glyphs.WIFI, false), Def("data", "Mobile data", Glyphs.CELL, false), Def("bluetooth", "Bluetooth", Glyphs.BLUETOOTH, false),
        Def("torch", "Torch", Glyphs.TORCH, true), Def("dnd", "Do not disturb", Glyphs.MOON, true), Def("rotate", "Auto-rotate", Glyphs.REFRESH, true),
        Def("location", "Location", Glyphs.GLOBE, false), Def("airplane", "Airplane", Glyphs.ARROW, false), Def("hotspot", "Hotspot", Glyphs.SHARE, false),
        Def("ringer", "Sound", Glyphs.BELL, true), Def("autobright", "Auto bright", Glyphs.SUN, true), Def("nfc", "NFC", Glyphs.CELL, false),
        Def("battery", "Battery saver", Glyphs.BATTERY, false), Def("dark", "Dark theme", Glyphs.DISPLAY, false), Def("cast", "Cast", Glyphs.DISPLAY, false),
        Def("voicenote", "Voice note", Glyphs.MIC, true), Def("snake", "Music snake", Glyphs.SWIPE, true), Def("play", "Play", Glyphs.PLAY, true), Def("pals", "Characters", Glyphs.HEART, true), Def("planner", "Planner", Glyphs.CHECK, true), Def("focus", "Focus", Glyphs.BOLT, true), Def("lock", "Lock screen", Glyphs.LOCK, true), Def("standby", "Standby", Glyphs.CLOCK, true),
        Def("camera", "Camera", Glyphs.EYE_OFF, true), Def("alarm", "Alarms", Glyphs.ALARM, true), Def("timer", "Timer", Glyphs.CLOCK, true),
        Def("calc", "Calculator", Glyphs.CALC, true), Def("vault", "Vault", Glyphs.UNLOCK, true), Def("settings", "Settings", Glyphs.GEAR, true)
    )
    fun def(k: String) = ALL.firstOrNull { it.key == k }
    /** Tiles that are simply on or off: wide ones show "On"/"Off" under their name. */
    val TOGGLES = setOf("wifi", "data", "bluetooth", "torch", "dnd", "rotate", "autobright", "location", "airplane", "nfc", "battery", "dark", "focus")
    const val DEFAULT = "torch,ringer,dnd,rotate,location,hotspot,snake,alarm"
    const val DEFAULT_WIDE = "ringer,dnd,focus"
    /** Name that fits under a small tile's icon. */
    fun short(d: Def) = when (d.key) {
        "data" -> "Data"; "dnd" -> "DND"; "rotate" -> "Rotate"; "autobright" -> "Auto"; "battery" -> "Saver"; "dark" -> "Dark"
        "voicenote" -> "Voice"; "snake" -> "Snake"; "pals" -> "Pals"; "lock" -> "Lock"; "calc" -> "Calc"; "settings" -> "Settings"; "ringer" -> "Sound"; else -> d.label
    }
}

/**
 * Control Center: the panel pulled down from home. Layout, after Android 16, iOS, HyperOS and Nothing OS:
 * header (time, date, battery) → connectivity block with tall brightness and volume sliders → tile grid
 * (wide or small tiles) → ring and alarm volume → media → notifications (ongoing, conversations, the rest,
 * silent), each app as a stack that opens, with swipe to clear or reveal snooze and settings, and inline reply.
 */
class NotificationPanel(ctx: Context, private val startSafely: (Intent) -> Unit, private val runAction: (Int) -> Unit) : FrameLayout(ctx) {
    var isOpen = false; private set
    private val p = Theme.p
    private val prefs = Prefs.get(ctx)
    private val repo = AppRepository.get(ctx)
    private val scroll = ScrollView(ctx)
    private val col = LinearLayout(ctx)
    private val clock = TextView(ctx)
    private val date = TextView(ctx)
    private val battery = BatteryChip(ctx)
    private val eta = TextView(ctx).apply { Theme.style(this, Theme.p.text3, 12.5f, Type.medium); fontFeatureSettings = "tnum"; maxLines = 1; visibility = View.GONE; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val controlRow = LinearLayout(ctx)
    private val conn = ConnModule(ctx)
    private var bright: VSlider? = null
    private var vol: VSlider? = null
    private val tiles = TileGrid(ctx)
    private val tileViews = LinkedHashMap<String, CcTile>()
    private val minor = LinearLayout(ctx)
    private var ring: HSlider? = null
    private var alarm: HSlider? = null
    private val media = MediaCard(ctx)
    private val access = LinearLayout(ctx)
    private val list = LinearLayout(ctx)
    private val hint = TextView(ctx)
    private val director = CritterDirector(ctx)
    private val crittersBack = CritterLayer(ctx, director, front = false)
    private val crittersFront = CritterLayer(ctx, director, front = true).also { it.other = crittersBack }
    private val expanded = HashSet<String>()
    private var silentOpen = false
    /** A reply is being typed: list rebuilds wait so the text field isn't thrown away. */
    private var replying = false
    private var pendingRebuild = false
    private var built = ""
    // Notification changes are gathered and applied together, at most about twice a second: a download updating its
    // progress many times a second would otherwise rebuild the whole list nonstop while the panel is open.
    private var lastRebuild = 0L
    private val rebuildSoon = Runnable { if (isOpen) { if (replying) pendingRebuild = true else rebuild() } }
    private val listener: () -> Unit = {
        if (isOpen) { removeCallbacks(rebuildSoon); postDelayed(rebuildSoon, (450 - (android.os.SystemClock.uptimeMillis() - lastRebuild)).coerceIn(16, 450)) }
    }
    // Light card: rebuilt only when a light turns on or off (or a new one is found), never while you drag brightness.
    private var lightKey = ""
    private fun lightsKey() = Torch.lights.joinToString(",") { it.id + (if (it.on) "1" else "0") }
    private val torchL: (Boolean) -> Unit = { if (isOpen) { updateStates(true); if (lightsKey() != lightKey) listener() } }
    private val tick = object : Runnable { override fun run() { updateClock(); updateStates(true); if (isOpen) postDelayed(this, 15_000) } }
    private val volumeRx = object : android.content.BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (isOpen) refreshVolumes() } }

    init {
        setBackgroundColor(p.bg); isClickable = true; visibility = GONE
        // v2.35: Wi-Fi, data, Bluetooth and airplane live in the connectivity block, so they leave the tile list once.
        if (!prefs.ccV2) {
            prefs.ccTiles = prefs.ccTiles.split(",").map { it.trim() }.filter { it.isNotBlank() && it !in CONN_KEYS }.joinToString(",")
            prefs.ccV2 = true
        }
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, 0, 0, Theme.dpi(32))

        // Header: time, then date over battery, then round buttons
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(8), 0, Theme.dpi(18)) }
        Theme.style(clock, p.text1, 44f, Type.medium); clock.fontFeatureSettings = "tnum"
        head.addView(clock)
        val dc = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(14), 0, 0, 0) }
        Theme.style(date, p.text1, 15f, Type.medium)
        dc.addView(date)
        battery.setOnClickListener { go(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
        dc.addView(battery, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dpi(4) })
        // When the battery should run out (or be full), learned from how this phone is used.
        eta.setOnClickListener { go(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
        dc.addView(eta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dpi(2) })
        head.addView(dc, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(circle(Glyphs.EDIT, "Edit tiles") { editTiles() })
        head.addView(circle(Glyphs.BELL, "Android's shade") { close(); runAction(Actions.SHADE) })
        head.addView(circle(Glyphs.GEAR, "Control Center settings") { close(); runAction(Actions.CONFIG) })
        col.addView(head)

        controlRow.orientation = LinearLayout.HORIZONTAL
        col.addView(controlRow, LinearLayout.LayoutParams(-1, Theme.dpi(176)))
        conn.onTap = { act(it) }
        conn.onLong = { detail(it) }
        col.addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(12) })
        minor.orientation = LinearLayout.HORIZONTAL
        col.addView(minor, LinearLayout.LayoutParams(-1, Theme.dpi(48)).apply { topMargin = Theme.dpi(12) })
        col.addView(media, LinearLayout.LayoutParams(-1, Theme.dpi(100)).apply { topMargin = Theme.dpi(12) })

        access.orientation = LinearLayout.VERTICAL; access.background = roundBg(p.surface, 24f)
        access.setPadding(Theme.dpi(20), Theme.dpi(18), Theme.dpi(20), Theme.dpi(18))
        access.addView(TextView(ctx).apply { Theme.style(this, p.text1, 16f, Type.medium); text = "Turn on notification access" })
        access.addView(TextView(ctx).apply {
            Theme.style(this, p.text2, 14f); setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(8), 0, Theme.dpi(14))
            text = "To show notifications here with replies and buttons, counts on icons and media controls. They stay in memory on this phone and are never saved or sent."
        })
        access.addView(pill("Open settings", true) { openAccess() }, LinearLayout.LayoutParams(-2, Theme.dpi(44)))
        col.addView(access, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(16) })

        list.orientation = LinearLayout.VERTICAL
        col.addView(list, LinearLayout.LayoutParams(-1, -2))
        scroll.isVerticalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(col)
        // Characters live under the content, so cards hide them and they peek out from behind.
        director.anchors = { buildList { add(conn); bright?.let { add(it) }; vol?.let { add(it) }; add(media); addAll(tileViews.values) } }
        addView(crittersBack, LayoutParams(-1, -1))
        addView(scroll, LayoutParams(-1, -1))
        addView(crittersFront, LayoutParams(-1, -1))      // never takes touches; taps go to the content
        scroll.setOnScrollChangeListener { _, _, y, _, oy -> if (abs(y - oy) > 2) { director.startle(); SwipeReveal.openRow?.close() } }
        Theme.style(hint, p.text2, 13f, Type.medium); hint.text = "Release for Android's notifications"; hint.gravity = Gravity.CENTER; hint.alpha = 0f
        addView(hint, LayoutParams(-1, Theme.dpi(28), Gravity.TOP))
    }

    // Gestures: swipe up closes; pulling down at the top opens Android's own shade.
    private var downX = 0f; private var downY = 0f; private var gesture = 0
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
    /** Tapping a character makes it jump; the tap still reaches whatever is underneath. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && crittersFront.running) director.touch(e.x - crittersFront.left, e.y - crittersFront.top)
        return super.dispatchTouchEvent(e)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; gesture = 0 }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - downY; val dx = e.x - downX
                if (abs(dy) > slop && abs(dy) > abs(dx) * 1.6f) {
                    if (dy < 0 && !scroll.canScrollVertically(1)) { gesture = -1; return true }
                    if (dy > 0 && !scroll.canScrollVertically(-1) && prefs.ccPullShade) { gesture = 1; return true }
                }
            }
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (gesture == -1) scroll.translationY = (e.y - downY).coerceAtMost(0f) * 0.6f else if (gesture == 1) { scroll.translationY = (e.y - downY).coerceAtLeast(0f) * 0.3f; hint.alpha = ((e.y - downY) / Theme.dp(64)).coerceIn(0f, 1f) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dy = e.y - downY
                if (gesture == -1 && dy < -Theme.dp(80)) close()
                else if (gesture == 1 && dy > Theme.dp(64)) { close(); runAction(Actions.SHADE) }
                scroll.animate().translationY(0f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start(); gesture = 0; hint.alpha = 0f
            }
        }
        return true
    }

    private fun openAccess() {
        val i = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, SignalService.component(context).flattenToString())
        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        startSafely(i)
    }

    fun open() {
        isOpen = true
        SignalService.addListener(listener); Torch.listen(torchL); Torch.init(context)
        built = ""; refreshAll(); media.attach(); scroll.scrollTo(0, 0)
        try { context.registerReceiver(volumeRx, android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"), if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0) } catch (_: Exception) {}
        visibility = VISIBLE; alpha = 0f; scroll.translationY = -Theme.dp(40)
        backdrop(true)
        animate().alpha(1f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
        scroll.animate().translationY(0f).setDuration(Theme.ENTER + 40).setInterpolator(Theme.EASE).start()
        removeCallbacks(tick); postDelayed(tick, 15_000)
        val cast = prefs.ccCritters && !me.khanamir.lifeos.data.Power.calm(context) && !me.khanamir.lifeos.widgets.Focus.active(prefs)
        crittersBack.running = cast; crittersFront.running = cast
    }

    /** Called on open and when returning from a settings panel. Rebuilds only what changed shape; otherwise states animate. */
    fun refreshAll() {
        updateClock()
        val sig = listOf(prefs.ccTiles, prefs.ccWide, prefs.ccSliders, prefs.ccVolumes, me.khanamir.lifeos.home.Metrics.landscape(context)).joinToString("|")
        if (sig != built) { built = sig; buildControls(); buildTiles(); buildMinor() }
        updateStates(sig == built && isShown)
        if (replying) pendingRebuild = true else rebuild()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false; removeCallbacks(tick); crittersBack.running = false; crittersFront.running = false
        SignalService.removeListener(listener); Torch.unlisten(torchL); media.detach()
        try { context.unregisterReceiver(volumeRx) } catch (_: Exception) {}
        SwipeReveal.openRow = null
        if (replying) { hideIme(); replying = false; pendingRebuild = false }
        animate().alpha(0f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).withEndAction { visibility = GONE; backdrop(false) }.start()
        scroll.animate().translationY(-Theme.dp(32)).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
    }

    /** Android 12+: blur what's behind (home) and let it show through, as Android 16 does; otherwise stay opaque. */
    private fun backdrop(on: Boolean) {
        val blur = on && Build.VERSION.SDK_INT >= 31 && !me.khanamir.lifeos.data.Power.calm(context)
        setBackgroundColor(if (blur) Theme.withAlpha(p.bg, 0.84f) else p.bg)
        if (Build.VERSION.SDK_INT < 31) return
        val parent = parent as? android.view.ViewGroup ?: return
        val idx = parent.indexOfChild(this)
        for (i in 0 until idx) {
            val v = parent.getChildAt(i)
            try { v.setRenderEffect(if (blur && v.visibility == VISIBLE) android.graphics.RenderEffect.createBlurEffect(Theme.dp(26), Theme.dp(26), android.graphics.Shader.TileMode.CLAMP) else null) } catch (_: Exception) {}
        }
    }

    private fun updateClock() {
        clock.text = SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", Locale.getDefault()).format(Date())
        date.text = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date())
        val bm = context.getSystemService(BatteryManager::class.java)
        val est = try { me.khanamir.lifeos.data.BatteryLog.estimate(context) } catch (e: Exception) { null }
        battery.set(bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1, bm?.isCharging == true, est?.let { me.khanamir.lifeos.data.BatteryLog.spoken(context, it) } ?: "")
        val e = est?.let { me.khanamir.lifeos.data.BatteryLog.text(context, it) }
        eta.text = e ?: ""; eta.visibility = if (e == null) View.GONE else View.VISIBLE
    }

    // Live states ---------------------------------------------------------------------

    private fun net(): NetworkCapabilities? = try { val cm = context.getSystemService(ConnectivityManager::class.java)!!; cm.getNetworkCapabilities(cm.activeNetwork) } catch (e: Exception) { null }
    private fun onWifi() = net()?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    private fun onCell() = net()?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
    private fun btOn() = try { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true } catch (e: Exception) { false }
    private fun canWrite() = Settings.System.canWrite(context)
    private fun nm() = context.getSystemService(NotificationManager::class.java)!!
    private fun audio() = context.getSystemService(AudioManager::class.java)!!
    private fun dndOn() = nm().currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
    private fun sys(k: String, d: Int = 0) = try { Settings.System.getInt(context.contentResolver, k) } catch (e: Exception) { d }

    private fun state(k: String): Pair<Boolean, String?> = when (k) {
        "wifi" -> onWifi() to (if (onWifi()) "Connected" else "Off or not connected")
        "data" -> onCell() to (if (onCell()) "In use" else null)
        "bluetooth" -> btOn() to (if (btOn()) "On" else "Off")
        "torch" -> Torch.isOn to null
        "dnd" -> dndOn() to null
        "rotate" -> (sys(Settings.System.ACCELEROMETER_ROTATION) == 1) to null
        "autobright" -> (sys(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1) to null
        "location" -> (try { context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true } catch (e: Exception) { false }) to null
        "airplane" -> (Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) to null
        "ringer" -> when (audio().ringerMode) { AudioManager.RINGER_MODE_NORMAL -> false to "Ring"; AudioManager.RINGER_MODE_VIBRATE -> true to "Vibrate"; else -> true to "Silent" }
        "nfc" -> (try { NfcAdapter.getDefaultAdapter(context)?.isEnabled == true } catch (e: Exception) { false }) to null
        "dark" -> (context.getSystemService(UiModeManager::class.java)?.nightMode == UiModeManager.MODE_NIGHT_YES || (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES) to null
        "focus" -> (Focus.remaining(prefs) != null) to Focus.remaining(prefs)
        "battery" -> (context.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true) to null
        else -> false to null
    }

    private fun act(k: String) {
        when (k) {
            "wifi" -> panel(Settings.Panel.ACTION_WIFI)
            "data" -> panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            "bluetooth" -> panel(Settings.ACTION_BLUETOOTH_SETTINGS)
            "torch" -> Torch.toggle(context)
            "dnd" -> if (nm().isNotificationPolicyAccessGranted) nm().setInterruptionFilter(if (dndOn()) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                     else ask("Allow Do not disturb", "Lets LIFE.OS switch Do not disturb and silent mode from this tile. Android → Do Not Disturb access → LIFE.OS", Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            "rotate" -> writeSys(Settings.System.ACCELEROMETER_ROTATION, if (sys(Settings.System.ACCELEROMETER_ROTATION) == 1) 0 else 1)
            "autobright" -> writeSys(Settings.System.SCREEN_BRIGHTNESS_MODE, if (sys(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1) 0 else 1)
            "ringer" -> {
                val a = audio(); val next = when (a.ringerMode) { AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE; AudioManager.RINGER_MODE_VIBRATE -> if (nm().isNotificationPolicyAccessGranted) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL; else -> AudioManager.RINGER_MODE_NORMAL }
                try { a.ringerMode = next } catch (e: Exception) { Snack.show(this, "Android needs Do not disturb access for silent mode") }
            }
            "location" -> panel(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "airplane" -> panel(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "hotspot" -> { val i = Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"); if (i.resolveActivity(context.packageManager) != null) panel(i) else panel(Settings.ACTION_WIRELESS_SETTINGS) }
            "nfc" -> panel(Settings.Panel.ACTION_NFC)
            "battery" -> panel(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            "dark" -> panel(Settings.ACTION_DISPLAY_SETTINGS)
            "cast" -> panel(Settings.ACTION_CAST_SETTINGS)
            "focus" -> if (Focus.remaining(prefs) != null) Focus.stop(prefs) else { Focus.start(prefs, Focus.minutes(prefs)); Snack.show(this, "Focus for ${Focus.minutes(prefs)} minutes") }
            "lock" -> { close(); runAction(Actions.LOCK) }
            "voicenote" -> me.khanamir.lifeos.widgets.Voice.listen(context, "Speak your note") { t -> me.khanamir.lifeos.widgets.Notebook.add(context, t); Snack.show(this, "Saved to Notes") }
            "snake" -> { close(); me.khanamir.lifeos.standby.SnakeOnLock.button(context) }
            "play" -> { close(); me.khanamir.lifeos.extras.ExtraScreen.open(context, me.khanamir.lifeos.extras.PlayActivity::class.java) }
            "pals" -> { close(); me.khanamir.lifeos.extras.ExtraScreen.open(context, me.khanamir.lifeos.extras.PalsActivity::class.java) }
            "planner" -> { close(); me.khanamir.lifeos.extras.ExtraScreen.open(context, me.khanamir.lifeos.extras.PlannerActivity::class.java) }
            "standby" -> { close(); runAction(Actions.STANDBY) }
            "camera" -> go(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "alarm" -> go(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            "timer" -> go(Intent(AlarmClock.ACTION_SHOW_TIMERS))
            "calc" -> go(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))
            "vault" -> { close(); runAction(Actions.VAULT) }
            "settings" -> go(Intent(Settings.ACTION_SETTINGS))
        }
        // Android applies some changes a moment later; check twice so the tile catches up.
        postDelayed({ if (isOpen) updateStates(true) }, 250); postDelayed({ if (isOpen) updateStates(true) }, 1000)
    }

    /** Long-press opens the full settings page behind a tile. */
    private fun detail(k: String) {
        val i = when (k) {
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS); "data" -> Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS); "dnd" -> Intent("android.settings.ZEN_MODE_SETTINGS")
            "rotate", "autobright", "dark" -> Intent(Settings.ACTION_DISPLAY_SETTINGS); "ringer" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS); "nfc" -> Intent(Settings.ACTION_NFC_SETTINGS)
            "battery" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY); else -> null
        }
        if (i != null) go(i) else editTiles()
    }

    private fun panel(action: String) = panel(Intent(action))
    private fun panel(i: Intent) { startSafely(i) }
    private fun go(i: Intent) { close(); startSafely(i) }
    private fun writeSys(k: String, v: Int) {
        if (!canWrite()) { askWrite(); return }
        try { Settings.System.putInt(context.contentResolver, k, v) } catch (e: Exception) { Snack.show(this, "Android didn't allow that change") }
    }
    private fun askWrite() = ask("Allow system settings", "Lets LIFE.OS change brightness, auto-brightness and auto-rotate from here. Android → Modify system settings → LIFE.OS",
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
    private fun ask(t: String, why: String, i: Intent) {
        Sheet(this).title(t, why).button("Not now") { Sheet.back(this) }.button("Open settings", primary = true) { Sheet.back(this); startSafely(i) }.show()
    }

    // Connectivity block and sliders --------------------------------------------------

    private fun buildControls() {
        controlRow.removeAllViews(); bright = null; vol = null
        val sl = prefs.ccSliders; val vo = prefs.ccVolumes
        conn.row = !(sl || vo)
        (controlRow.layoutParams as? LinearLayout.LayoutParams)?.height = Theme.dpi(if (conn.row) 104 else 176); controlRow.requestLayout()
        controlRow.addView(conn, LinearLayout.LayoutParams(0, -1, if (conn.row) 1f else 2f))
        if (sl) {
            val cur = sys(Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
            val b = VSlider(context, Glyphs.SUN, "Brightness", Math.sqrt(cur.toDouble()).toFloat()) { f, _ ->
                if (!canWrite()) { askWrite(); return@VSlider false }
                try {
                    if (sys(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1) { Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0); bright?.badge = null }
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (f * f * 254 + 1).toInt())
                } catch (_: Exception) {}
                true
            }
            b.onIcon = { act("autobright") }
            bright = b
            controlRow.addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = Theme.dpi(10) })
        }
        if (vo) {
            val a = audio()
            val v = VSlider(context, Glyphs.VOLUME, "Media volume", streamF(AudioManager.STREAM_MUSIC)) { f, final ->
                val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                try { a.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(f * max), 0) } catch (_: Exception) {}
                if (final) post { refreshVolumes() }
                true
            }
            v.onIcon = { try { a.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0) } catch (_: Exception) {}; refreshVolumes() }
            vol = v
            controlRow.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = Theme.dpi(10) })
        }
    }

    private fun streamF(s: Int): Float { val a = audio(); return a.getStreamVolume(s).toFloat() / a.getStreamMaxVolume(s).coerceAtLeast(1) }

    private fun buildMinor() {
        minor.removeAllViews(); ring = null; alarm = null
        minor.visibility = if (prefs.ccVolumes) VISIBLE else GONE
        if (!prefs.ccVolumes) return
        val a = audio()
        fun mk(stream: Int, glyph: String, label: String) = HSlider(context, glyph, label, streamF(stream)) { f, final ->
            var v = Math.round(f * a.getStreamMaxVolume(stream))
            if (stream == AudioManager.STREAM_RING && v == 0 && !nm().isNotificationPolicyAccessGranted) v = 1
            try { a.setStreamVolume(stream, v, 0) } catch (_: Exception) {}
            if (final) post { refreshVolumes(); updateStates(true) }
            true
        }
        ring = mk(AudioManager.STREAM_RING, Glyphs.BELL, "Ring").also { minor.addView(it, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = Theme.dpi(10) }) }
        alarm = mk(AudioManager.STREAM_ALARM, Glyphs.ALARM, "Alarm").also { minor.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
    }

    private fun refreshVolumes() {
        val a = audio()
        vol?.let { if (!it.touching) { it.setValue(streamF(AudioManager.STREAM_MUSIC)); it.crossed = (try { a.isStreamMute(AudioManager.STREAM_MUSIC) } catch (e: Exception) { false }) || a.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 } }
        ring?.let { if (!it.touching) it.setValue(streamF(AudioManager.STREAM_RING)) }
        alarm?.let { if (!it.touching) it.setValue(streamF(AudioManager.STREAM_ALARM)) }
    }

    // Tiles ----------------------------------------------------------------------------

    private fun buildTiles() {
        tiles.removeAllViews(); tileViews.clear()
        val defs = prefs.ccTiles.split(",").mapNotNull { Tiles.def(it.trim()) }.distinctBy { it.key }
        val wideSet = prefs.ccWide.split(",").map { it.trim() }.toSet()
        val cols = if (me.khanamir.lifeos.home.Metrics.landscape(context)) 8 else 4
        tiles.cols = cols
        tiles.visibility = if (defs.isEmpty()) GONE else VISIBLE
        val wide = defs.map { it.key in wideSet }
        CcLayout.pack(wide, cols).forEachIndexed { r, row ->
            var c = 0
            row.forEach { i ->
                val d = defs[i]; val span = if (wide[i]) 2 else 1
                val t = CcTile(context, d.key, d.glyph, if (d.key == "ringer") "Sound" else d.label, Tiles.short(d), wide[i])
                t.setOnClickListener { t.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); act(d.key) }
                t.setOnLongClickListener { detail(d.key); true }
                tiles.add(t, TileGrid.Cell(r, c, span)); tileViews[d.key] = t; c += span
            }
        }
    }

    /** Pulls live states into the connectivity block, tiles and sliders; animates what changed. */
    private fun updateStates(animate: Boolean) {
        conn.items.forEach { conn.set(it.key, state(it.key).first, animate) }
        tileViews.forEach { (k, t) ->
            val (on, sub) = state(k)
            if (k == "ringer") t.short = sub ?: "Sound"
            t.set(on, sub ?: if (k in Tiles.TOGGLES) (if (on) "On" else "Off") else null, animate)
            if (k == "torch") t.dim = !Torch.available
        }
        bright?.let { b ->
            b.badge = if (sys(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1) "Auto" else null
            if (!b.touching) b.setValue(Math.sqrt((sys(Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).toDouble()).toFloat())
        }
        refreshVolumes()
    }

    private fun editTiles() {
        val s = Sheet(this).title("Tiles", "Tick the ones you want, in the order you tick them. Wi-Fi, data, Bluetooth and airplane mode are in the block above; add them here too if you like")
        Tiles.ALL.forEach { d ->
            s.toggle(d.label + if (d.direct) "" else " · opens Android's panel", { d.key in prefs.ccTiles.split(",") }, {
                val cur = prefs.ccTiles.split(",").filter { it.isNotBlank() }.toMutableList()
                if (d.key in cur) cur.remove(d.key) else cur.add(d.key)
                prefs.ccTiles = cur.joinToString(",")
            })
        }
        s.button("Sizes") { Sheet.back(this); post { editSizes() } }
        s.button("Reset") { prefs.ccTiles = Tiles.DEFAULT; prefs.ccWide = Tiles.DEFAULT_WIDE; Sheet.back(this); refreshAll() }
        s.onDismiss { refreshAll() }.button("Done", primary = true) { Sheet.back(this) }.show()
    }

    private fun editSizes() {
        val s = Sheet(this).title("Tile sizes", "Wide tiles show their name and state and take two of the four spaces in a row")
        prefs.ccTiles.split(",").mapNotNull { Tiles.def(it.trim()) }.forEach { d ->
            s.toggle("Wide · " + d.label, { d.key in prefs.ccWide.split(",") }, {
                val cur = prefs.ccWide.split(",").filter { it.isNotBlank() }.toMutableList()
                if (d.key in cur) cur.remove(d.key) else cur.add(d.key)
                prefs.ccWide = cur.joinToString(",")
            })
        }
        s.onDismiss { refreshAll() }.button("Done", primary = true) { Sheet.back(this) }.show()
    }

    // Notifications ------------------------------------------------------------------

    private fun rebuild() {
        pendingRebuild = false; lastRebuild = android.os.SystemClock.uptimeMillis(); removeCallbacks(rebuildSoon)
        val enabled = SignalService.isEnabled(context)
        access.visibility = if (enabled) GONE else VISIBLE
        list.removeAllViews(); SwipeReveal.openRow = null
        if (!enabled) return
        val focus = Focus.active(prefs)
        // Calls, ringing alarms and timers are never held back by Focus and always sit at the top.
        val held = if (focus) SignalService.signals.filter { it.live == Live.NONE && me.khanamir.lifeos.data.Mindful.distractingPkg(context, it.pkg) } else emptyList()
        val all = SignalService.signals - held.toSet()
        val live = all.filter { it.live != Live.NONE }.sortedBy { listOf(Live.CALL_IN, Live.ALARM, Live.CALL_ON, Live.TIMER).indexOf(it.live) }
        val sigs = all - live.toSet()
        val ongoing = sigs.filter { it.ongoing && !it.silent }
        val convo = sigs.filter { it.conversation && !it.silent && !it.ongoing }
        val normal = sigs.filter { !it.conversation && !it.silent && !it.ongoing }
        val silent = sigs.filter { it.silent }

        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(26), 0, Theme.dpi(6)) }
        head.addView(TextView(context).apply { Theme.style(this, p.text1, 22f, Type.semibold); text = "Notifications" })
        if (all.isNotEmpty()) head.addView(TextView(context).apply {
            Theme.style(this, p.accent, 13f, Type.semibold); text = "${all.size}"; gravity = Gravity.CENTER; minWidth = Theme.dpi(26)
            setPadding(Theme.dpi(8), 0, Theme.dpi(8), 0); background = roundBg(p.accentSoft, 13f)
        }, LinearLayout.LayoutParams(-2, Theme.dpi(26)).apply { leftMargin = Theme.dpi(10) })
        head.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        if (sigs.any { it.clearable }) head.addView(pill("Clear all", false) { clearAll() }, LinearLayout.LayoutParams(-2, Theme.dpi(38)))
        list.addView(head)

        live.forEach { list.addView(liveCard(it), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(4); bottomMargin = Theme.dpi(10) }) }
        lightKey = lightsKey()
        if (Torch.isOn) list.addView(lightCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(4); bottomMargin = Theme.dpi(10) })
        if (sigs.isEmpty() && held.isEmpty()) { if (live.isEmpty() && !Torch.isOn) list.addView(CaughtUp(context), LinearLayout.LayoutParams(-1, Theme.dpi(150))); return }
        if (held.isNotEmpty()) list.addView(TextView(context).apply {
            Theme.style(this, p.text3, 14f); setPadding(Theme.dpi(8), Theme.dpi(12), 0, 0)
            text = "Held until focus ends · ${held.size} from " + held.map { appName(it.pkg) }.distinct().take(3).joinToString(", ") })
        val several = listOf(ongoing, convo, normal).count { it.isNotEmpty() } > 1
        section("Ongoing", ongoing)
        section("Conversations", convo)
        section(if (several) "Other notifications" else null, normal)
        if (silent.isNotEmpty()) {
            val h = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(8), Theme.dpi(18), Theme.dpi(8), Theme.dpi(8)); isClickable = true
                setOnClickListener { silentOpen = !silentOpen; rebuild() } }
            h.addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = "Silent · ${silent.size}" }, LinearLayout.LayoutParams(0, -2, 1f))
            h.addView(chevron(silentOpen), LinearLayout.LayoutParams(Theme.dpi(20), Theme.dpi(20)))
            list.addView(h)
            if (silentOpen) groups(silent) else list.addView(TextView(context).apply {
                Theme.style(this, p.text3, 14f); text = silent.map { appName(it.pkg) }.distinct().take(4).joinToString(", ") + if (silent.map { it.pkg }.distinct().size > 4) "…" else ""
                setPadding(Theme.dpi(8), 0, 0, Theme.dpi(8)); setOnClickListener { silentOpen = true; rebuild() }
            })
        }
    }

    /** Clear all, with each card sliding away in turn before the list empties. */
    private fun clearAll() {
        val cards = (0 until list.childCount).map { list.getChildAt(it) }.filter { it.tag == "card:clear" }
        if (cards.isEmpty()) { SignalService.dismissAll(); return }
        cards.forEachIndexed { i, v -> v.animate().translationX(v.width.toFloat()).alpha(0f).setStartDelay(i * 40L).setDuration(220).setInterpolator(Theme.EASE).start() }
        postDelayed({ SignalService.dismissAll() }, cards.size * 40L + 240)
    }

    private fun section(title: String?, l: List<Signal>) {
        if (l.isEmpty()) return
        if (title != null) list.addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = title; setPadding(Theme.dpi(8), Theme.dpi(18), 0, Theme.dpi(8)) })
        else list.addView(View(context), LinearLayout.LayoutParams(-1, Theme.dpi(8)))
        groups(l)
    }

    private fun groups(l: List<Signal>) {
        val byApp = if (prefs.ccGroupApps) l.groupBy { it.pkg }.entries.sortedByDescending { e -> e.value.maxOf { it.time } }.map { it.key to it.value }
                    else l.map { it.pkg to listOf(it) }
        for ((pkg, items) in byApp) list.addView(groupCard(pkg, items), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
    }

    /** One app's notifications. Closed, it shows the newest with the rest stacked beneath (iOS-style); open, all of them. */
    private fun groupCard(pkg: String, items: List<Signal>): View {
        val open = pkg in expanded || items.size == 1
        val wrap = FrameLayout(context)
        wrap.tag = if (items.all { it.clearable }) "card:clear" else "card"
        val layers = if (open) 0 else minOf(items.size - 1, 2)
        for (k in layers downTo 1) wrap.addView(View(context).apply { background = roundBg(p.surface, 22f); alpha = if (k == 2) 0.45f else 0.72f },
            FrameLayout.LayoutParams(-1, Theme.dpi(40), Gravity.BOTTOM).apply { leftMargin = Theme.dpi(12 * k); rightMargin = Theme.dpi(12 * k); bottomMargin = Theme.dpi(7 * (layers - k)) })
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 26f); setPadding(0, Theme.dpi(4), 0, Theme.dpi(4)); clipToOutline = true
            layoutTransition = android.animation.LayoutTransition().apply { enableTransitionType(android.animation.LayoutTransition.CHANGING) } }
        val shown = if (open) items.take(12) else items.take(1)
        shown.forEachIndexed { i, s ->
            box.addView(SwipeReveal(context, s.clearable, notifView(s, showApp = i == 0, count = if (!open) items.size else 0),
                onDismiss = { SignalService.dismiss(s) }, onSnooze = { v -> snoozeMenu(s, v) }, onSettings = { appSettings(s.pkg) }), LinearLayout.LayoutParams(-1, -2))
            if (i < shown.size - 1) box.addView(View(context).apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)).apply { leftMargin = Theme.dpi(74); rightMargin = Theme.dpi(16) })
        }
        if (items.size > 1) {
            val f = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; isClickable = true
                setOnClickListener { if (pkg in expanded) expanded.remove(pkg) else expanded.add(pkg); rebuild() } }
            f.addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = if (open) "Show less" else "${items.size - 1} more from ${appName(pkg)}" })
            f.addView(chevron(open), LinearLayout.LayoutParams(Theme.dpi(18), Theme.dpi(18)).apply { leftMargin = Theme.dpi(6) })
            box.addView(f, LinearLayout.LayoutParams(-1, Theme.dpi(38)))
        }
        wrap.addView(box, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(7 * layers) })
        return wrap
    }

    private fun appName(pkg: String) = repo.findByPackage(pkg)?.label ?: try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }

    private fun ago(t: Long): String { val d = System.currentTimeMillis() - t
        return if (d < 60_000L) "now" else DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString() }

    /** One notification: avatar (with the app's icon as a badge when the app sends a picture), app and time, title, text, buttons and inline reply. */
    private fun notifView(s: Signal, showApp: Boolean, count: Int): View {
        val ctx = context
        val v = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), Theme.dpi(12)); background = roundBg(p.surface, 0f) }
        val e = repo.findByPackage(s.pkg)
        val large = try { s.largeIcon?.loadDrawable(ctx) } catch (ex: Exception) { null }
        val av = FrameLayout(ctx)
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        if (large != null) { icon.setImageDrawable(large); icon.clipToOutline = true; icon.outlineProvider = oval }
        else if (e != null) icon.setImageBitmap(repo.icon(e, Theme.dpi(44)))
        av.addView(icon, FrameLayout.LayoutParams(-1, -1))
        if (large != null && e != null) av.addView(ImageView(ctx).apply {
            setImageBitmap(repo.icon(e, Theme.dpi(16))); setPadding(Theme.dpi(2), Theme.dpi(2), Theme.dpi(2), Theme.dpi(2))
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(p.surface) }
        }, FrameLayout.LayoutParams(Theme.dpi(20), Theme.dpi(20), Gravity.BOTTOM or Gravity.END).apply { rightMargin = -Theme.dpi(3); bottomMargin = -Theme.dpi(3) })
        v.addView(av, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)).apply { rightMargin = Theme.dpi(14); topMargin = Theme.dpi(2) })

        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(ctx).apply { Theme.style(this, p.text3, 12f, Type.medium); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            text = (if (showApp) appName(s.pkg) + (if (count > 1) " · $count" else "") + " · " else "") + ago(s.time) }, LinearLayout.LayoutParams(0, -2, 1f))
        val more = chevron(false).apply { visibility = GONE }
        top.addView(more, LinearLayout.LayoutParams(Theme.dpi(18), Theme.dpi(18)))
        body.addView(top)
        if (s.title.isNotBlank()) body.addView(TextView(ctx).apply { Theme.style(this, p.text1, 15f, Type.semibold); text = s.title; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Theme.dpi(2), 0, 0) })
        val txt = TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = s.text; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(Theme.dp(2), 1f) }
        if (s.text.isNotBlank()) body.addView(txt)
        if (s.progressMax > 0 || s.indeterminate) body.addView(progressBar(s), LinearLayout.LayoutParams(-1, Theme.dpi(6)).apply { topMargin = Theme.dpi(8) })
        txt.post { if (txt.layout?.let { it.lineCount > 0 && it.getEllipsisCount(it.lineCount - 1) > 0 } == true) more.visibility = VISIBLE }

        // Inline reply, as in Android's own shade: type and send without leaving.
        val replyRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = GONE; setPadding(0, Theme.dpi(10), 0, 0) }
        val sent = TextView(ctx).apply { Theme.style(this, p.accent, 13f, Type.medium); visibility = GONE; setPadding(0, Theme.dpi(8), 0, 0) }
        if (s.actions.isNotEmpty()) {
            val acts = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Theme.dpi(10), 0, 0) }
            s.actions.forEach { a ->
                val isReply = a.reply != null
                acts.addView(TextView(ctx).apply {
                    Theme.style(this, if (isReply) p.onAccent else p.accent, 14f, Type.medium); text = a.title; gravity = Gravity.CENTER; maxLines = 1
                    setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(if (isReply) p.accent else p.accentSoft, 17f)
                    setOnClickListener {
                        if (isReply) showReply(s, a, replyRow, sent)
                        else { SignalService.fire(context, a.intent); if (s.autoCancel) SignalService.dismiss(s) }
                    }
                }, LinearLayout.LayoutParams(-2, Theme.dpi(34)).apply { rightMargin = Theme.dpi(8) })
            }
            body.addView(android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(acts) })
        }
        body.addView(replyRow, LinearLayout.LayoutParams(-1, -2)); body.addView(sent)
        v.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
        v.isClickable = true
        v.setOnClickListener {
            if (txt.maxLines == 2 && txt.layout?.let { it.lineCount > 0 && it.getEllipsisCount(it.lineCount - 1) > 0 } == true) { txt.maxLines = 14; more.rotation = 180f }
            else openSignal(s)
        }
        v.setOnLongClickListener { menu(s, v); true }
        return v
    }

    /**
     * While a light is on: every light the phone has, each with its own switch, and a brightness slider where the
     * phone allows dimming (Android 13+). "Light details" shows what the phone reports about its lights.
     */
    private fun lightCard(): View {
        val ctx = context
        val warm = 0xFFFFD166.toInt()
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(18), Theme.dpi(14), Theme.dpi(18), Theme.dpi(12))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Theme.dp(26f); setColor(p.surface); setStroke(Theme.dpi(2), Theme.withAlpha(warm, 0.6f)) }
        }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(ctx).apply { Theme.style(this, p.text1, 17f, Type.semibold); text = "Light" }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(pill("All off", false) { Torch.lights.filter { it.on }.forEach { Torch.set(context, it, false) } }, LinearLayout.LayoutParams(-2, Theme.dpi(34)))
        card.addView(head)
        for (l in Torch.lights) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Theme.dpi(12), 0, 0) }
            row.addView(TextView(ctx).apply {
                Theme.style(this, p.text1, 15f, Type.medium); maxLines = 1
                text = Torch.name(l) + if (l.on && l.dimmable) "  ·  ${l.level * 100 / l.maxLevel}%" else ""
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(ctx).apply {
                Theme.style(this, if (l.on) 0xFF000000.toInt() else p.text1, 14f, Type.semibold); text = if (l.on) "On" else "Off"; gravity = Gravity.CENTER
                background = roundBg(if (l.on) warm else p.surface2, 17f); isClickable = true; contentDescription = "${Torch.name(l)} ${if (l.on) "on" else "off"}"
                setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); Torch.set(context, l, !l.on) }
            }, LinearLayout.LayoutParams(Theme.dpi(64), Theme.dpi(34)))
            card.addView(row)
            if (l.on && l.dimmable) {
                val label = row.getChildAt(0) as TextView
                card.addView(android.widget.SeekBar(ctx).apply {
                    max = l.maxLevel - 1; progress = (l.level - 1).coerceIn(0, max)
                    progressTintList = android.content.res.ColorStateList.valueOf(warm); thumbTintList = progressTintList
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(p.surface2)
                    contentDescription = "${Torch.name(l)} brightness"
                    setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(b: android.widget.SeekBar, v: Int, user: Boolean) {
                            if (!user) return
                            Torch.setLevel(context, l, v + 1); label.text = Torch.name(l) + "  ·  ${(v + 1) * 100 / l.maxLevel}%"
                        }
                        override fun onStartTrackingTouch(b: android.widget.SeekBar) {}
                        override fun onStopTrackingTouch(b: android.widget.SeekBar) {}
                    })
                }, LinearLayout.LayoutParams(-1, Theme.dpi(36)).apply { topMargin = Theme.dpi(4) })
            } else if (l.on) card.addView(TextView(ctx).apply {
                Theme.style(this, p.text3, 13f); setPadding(0, Theme.dpi(4), 0, 0)
                text = if (Build.VERSION.SDK_INT < 33) "Brightness control needs Android 13 or later" else "This phone doesn't offer brightness levels for this light"
            })
        }
        card.addView(TextView(ctx).apply {
            Theme.style(this, p.accent, 13f, Type.medium); text = "Light details"; setPadding(0, Theme.dpi(12), 0, Theme.dpi(2)); isClickable = true
            setOnClickListener { lightDetails() }
        })
        return card
    }

    /** What the phone reports about its lights, with Copy, so it can be shared to add more light controls later. */
    private fun lightDetails() {
        val sh = me.khanamir.lifeos.ui.Sheet(this).title("Light details", "What this phone tells apps about its lights, including the maker's own camera settings for flash, ring and colour lights. The Aura light and its colour work through vivo's own camera settings, not Android's light switch: copy this and share it so LIFE.OS can try to drive them")
        val info = sh.noteView("Finding…")
        sh.button("Copy") {
            val t = info.text.toString()
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Light details", t))
            Snack.show(this, "Copied")
        }
        sh.button("Done", primary = true) { sh.dismiss() }
        sh.show()
        me.khanamir.lifeos.call.CallPhotos.io.execute {
            val t = try { Torch.details(context) } catch (e: Throwable) { "Couldn't read: ${e.message}" }
            post { info.text = t }
        }
    }

    /** Download, upload or install progress, as the app reports it. */
    private fun progressBar(s: Signal): View = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        isIndeterminate = s.indeterminate || s.progressMax <= 0
        if (!isIndeterminate) { max = s.progressMax; progress = s.progress.coerceIn(0, s.progressMax) }
        progressTintList = android.content.res.ColorStateList.valueOf(p.accent); indeterminateTintList = progressTintList
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(p.surface2)
        contentDescription = if (isIndeterminate) "In progress" else "${s.progress * 100 / s.progressMax.coerceAtLeast(1)}%"
    }

    /**
     * A live item, pinned at the top with big buttons: incoming call (Decline, Answer), call in progress (time,
     * Hang up), ringing alarm (Snooze, Stop and the app's other buttons), timer or stopwatch (running time and its
     * buttons). Tapping the card opens the app's own screen for it.
     */
    private fun liveCard(s: Signal): View {
        val ctx = context
        val col = when (s.live) { Live.CALL_IN, Live.CALL_ON -> 0xFF2FBF71.toInt(); Live.ALARM -> 0xFFFFB020.toInt(); else -> p.accent }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(18), Theme.dpi(16), Theme.dpi(18), Theme.dpi(16))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Theme.dp(26f); setColor(p.surface); setStroke(Theme.dpi(2), Theme.withAlpha(col, 0.7f)) }
            isClickable = true
        }
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val e = repo.findByPackage(s.pkg)
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = oval }
        val large = try { s.largeIcon?.loadDrawable(ctx) } catch (ex: Exception) { null }
        if (large != null) icon.setImageDrawable(large) else if (e != null) icon.setImageBitmap(repo.icon(e, Theme.dpi(52)))
        top.addView(icon, LinearLayout.LayoutParams(Theme.dpi(52), Theme.dpi(52)).apply { rightMargin = Theme.dpi(14) })
        val col2 = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val kind = when (s.live) { Live.CALL_IN -> "Incoming call"; Live.CALL_ON -> "Call"; Live.ALARM -> "Alarm"; Live.TIMER -> "Timer"; else -> "" }
        col2.addView(TextView(ctx).apply { Theme.style(this, col, 12f, Type.semibold); text = "${appName(s.pkg)} · $kind"; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        col2.addView(TextView(ctx).apply { Theme.style(this, p.text1, 19f, Type.semibold); text = s.title.ifBlank { kind }; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (s.chrono > 0) col2.addView(android.widget.Chronometer(ctx).apply {
            Theme.style(this, p.text2, 15f, Type.medium); fontFeatureSettings = "tnum"
            base = android.os.SystemClock.elapsedRealtime() - (System.currentTimeMillis() - s.chrono)
            isCountDown = s.countDown; start()
        }) else if (s.text.isNotBlank()) col2.addView(TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = s.text; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        top.addView(col2, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(top)
        if (s.progressMax > 0 || s.indeterminate) card.addView(progressBar(s), LinearLayout.LayoutParams(-1, Theme.dpi(6)).apply { topMargin = Theme.dpi(10) })

        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(16), 0, 0) }
        fun round(glyph: String, label: String, bg: Int, rot: Float = 0f, go: () -> Unit) {
            val cell = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val b = object : View(ctx) {
                init { isClickable = true; contentDescription = label }
                override fun onDraw(c: Canvas) {
                    c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, Theme.fill(bg))
                    c.save(); c.rotate(rot, width / 2f, height / 2f); me.khanamir.lifeos.phone.PhoneGlyphs.draw(c, glyph, width / 2f, height / 2f, Theme.dp(28), 0xFFFFFFFF.toInt()); c.restore()
                }
            }
            b.setOnClickListener { b.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); go() }
            cell.addView(b, LinearLayout.LayoutParams(Theme.dpi(64), Theme.dpi(64)))
            cell.addView(TextView(ctx).apply { Theme.style(this, p.text2, 13f, Type.medium); text = label; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(6), 0, 0) })
            row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
        fun pill(a: SignalAction, strong: Boolean) {
            row.addView(TextView(ctx).apply {
                Theme.style(this, if (strong) 0xFF000000.toInt() else p.text1, 15f, Type.semibold); text = a.title; gravity = Gravity.CENTER; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0)
                background = roundBg(if (strong) col else p.surface2, 24f); isClickable = true
                setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); SignalService.fire(context, a.intent); if (s.autoCancel) SignalService.dismiss(s) }
            }, LinearLayout.LayoutParams(0, Theme.dpi(50), 1f).apply { leftMargin = Theme.dpi(4); rightMargin = Theme.dpi(4) })
        }
        val used = setOfNotNull(s.answer, s.decline, s.hangUp)
        val rest = s.actions.filter { it.intent !in used && it.reply == null }
        when (s.live) {
            Live.CALL_IN -> {
                if (s.decline != null) round(me.khanamir.lifeos.phone.PhoneGlyphs.END, "Decline", 0xFFE5484D.toInt()) { SignalService.fire(context, s.decline) }
                if (s.answer != null) round(me.khanamir.lifeos.phone.PhoneGlyphs.CALL, "Answer", 0xFF2FBF71.toInt()) { SignalService.fire(context, s.answer); close() }
                if (s.answer == null && s.decline == null) rest.forEach { pill(it, false) }
            }
            Live.CALL_ON -> {
                rest.take(2).forEach { pill(it, false) }
                if (s.hangUp != null) round(me.khanamir.lifeos.phone.PhoneGlyphs.END, "Hang up", 0xFFE5484D.toInt()) { SignalService.fire(context, s.hangUp) }
            }
            else -> {
                // Alarm and timer: the app's own buttons, big. Stop / Dismiss stands out; Snooze sits beside it.
                val stop = Regex("stop|dismiss|turn off|cancel", RegexOption.IGNORE_CASE)
                rest.sortedBy { if (stop.containsMatchIn(it.title)) 1 else 0 }.forEach { pill(it, stop.containsMatchIn(it.title)) }
            }
        }
        if (row.childCount > 0) card.addView(row)
        card.setOnClickListener {
            val pi = if (s.live == Live.CALL_IN || s.live == Live.ALARM) s.full ?: s.intent else s.intent ?: s.full
            if (SignalService.fire(context, pi)) close() else repo.findByPackage(s.pkg)?.let { repo.launch(it); close() }
        }
        card.contentDescription = "$kind from ${appName(s.pkg)}: ${s.title}"
        return card
    }

    private fun showReply(s: Signal, a: SignalAction, row: LinearLayout, sent: TextView) {
        if (row.childCount == 0) {
            val edit = android.widget.EditText(context).apply {
                Theme.style(this, p.text1, 15f); setHintTextColor(p.text3); hint = a.reply?.label?.toString()?.takeIf { it.isNotBlank() } ?: "Reply"
                background = me.khanamir.lifeos.theme.Skin.field(22f); setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); maxLines = 4
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            }
            val send = object : View(context) {
                init { isClickable = true; contentDescription = "Send" }
                override fun onDraw(c: Canvas) {
                    c.drawCircle(width / 2f, height / 2f, Theme.dp(21), Theme.fill(p.accent))
                    c.save(); c.rotate(45f, width / 2f, height / 2f); Glyphs.draw(c, Glyphs.ARROW, width / 2f, height / 2f, Theme.dp(18), p.onAccent); c.restore()
                }
            }
            fun go() {
                val t = edit.text.toString().trim(); if (t.isEmpty()) return
                val ok = SignalService.reply(context, a, t)
                hideIme(); replying = false
                if (ok) { edit.setText(""); row.visibility = GONE; sent.text = "Sent: $t"; sent.visibility = VISIBLE }
                else Snack.show(this, "Couldn't send. Open the app to reply")
                if (pendingRebuild) postDelayed({ if (isOpen && !replying) rebuild() }, 900)
            }
            send.setOnClickListener { go() }
            edit.setOnEditorActionListener { _, id, _ -> if (id == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { go(); true } else false }
            edit.setOnFocusChangeListener { _, f -> if (!f && replying && edit.text.isBlank()) { replying = false; if (pendingRebuild) rebuild() } }
            row.addView(edit, LinearLayout.LayoutParams(0, Theme.dpi(44), 1f))
            row.addView(send, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)).apply { leftMargin = Theme.dpi(8) })
        }
        row.visibility = VISIBLE; sent.visibility = GONE; replying = true
        val edit = row.getChildAt(0)
        edit.requestFocus()
        edit.post { context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(edit, 0) }
    }

    private fun hideIme() { context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0) }

    private fun snoozeMenu(s: Signal, anchor: View) {
        val pop = Popup(this)
        fun z(label: String, ms: Long) = pop.row(label, Glyphs.CLOCK) { SignalService.snooze(s, ms); Snack.show(this, "Snoozed · $label") }
        z("15 minutes", 15 * 60_000L); z("1 hour", 3_600_000L); z("2 hours", 7_200_000L)
        val cal = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, 1); set(java.util.Calendar.HOUR_OF_DAY, 8); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0) }
        z("Tomorrow, 8 am", cal.timeInMillis - System.currentTimeMillis())
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun appSettings(pkg: String) = go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))

    private fun menu(s: Signal, anchor: View) {
        val pop = Popup(this)
        pop.row("Open", Glyphs.ARROW) { openSignal(s) }
        if (s.clearable) pop.row("Snooze…", Glyphs.CLOCK) { snoozeMenu(s, anchor) }
        pop.row("Clear all from ${appName(s.pkg)}", Glyphs.TRASH) { SignalService.dismissMany(SignalService.signals.filter { it.pkg == s.pkg }) }
        pop.row("Notification settings", Glyphs.GEAR) { appSettings(s.pkg) }
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun openSignal(s: Signal) {
        val pi = s.intent
        try {
            if (pi != null) {
                if (!SignalService.fire(context, pi)) throw IllegalStateException("send")
                if (s.autoCancel) SignalService.dismiss(s)
            } else repo.findByPackage(s.pkg)?.let { repo.launch(it) }
        } catch (e: Exception) { repo.findByPackage(s.pkg)?.let { repo.launch(it) } }
        close()
    }

    // Small views ----------------------------------------------------------------------

    private val oval = object : android.view.ViewOutlineProvider() { override fun getOutline(view: View, o: android.graphics.Outline) { o.setOval(0, 0, view.width, view.height) } }

    private fun chevron(up: Boolean) = object : View(context) {
        override fun onDraw(c: Canvas) { Glyphs.draw(c, Glyphs.CHEVRON, width / 2f, height / 2f, width * 0.8f, p.text2) }
    }.also { it.rotation = if (up) 180f else 0f }

    private fun circle(g: String, desc: String, act: () -> Unit) = object : View(context) {
        init { isClickable = true; contentDescription = desc; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) { c.drawCircle(width / 2f, height / 2f, Theme.dp(22), Theme.fill(if (isPressed) p.surface2 else p.surface)); Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(20), p.text1) }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }.also { it.layoutParams = LinearLayout.LayoutParams(Theme.dpi(52), Theme.dpi(52)) }

    private fun pill(t: String, primary: Boolean, act: () -> Unit) = TextView(context).apply {
        Theme.style(this, if (primary) p.onAccent else p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0); background = roundBg(if (primary) p.accent else p.surface, 20f); setOnClickListener { act() }
    }

    companion object { val CONN_KEYS = setOf("wifi", "data", "bluetooth", "airplane") }
}
