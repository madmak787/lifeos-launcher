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
        Def("voicenote", "Voice note", Glyphs.MIC, true), Def("snake", "Music snake", Glyphs.SWIPE, true), Def("focus", "Focus", Glyphs.BOLT, true), Def("lock", "Lock screen", Glyphs.LOCK, true), Def("standby", "Standby", Glyphs.CLOCK, true),
        Def("camera", "Camera", Glyphs.EYE_OFF, true), Def("alarm", "Alarms", Glyphs.ALARM, true), Def("timer", "Timer", Glyphs.CLOCK, true),
        Def("calc", "Calculator", Glyphs.CALC, true), Def("vault", "Vault", Glyphs.UNLOCK, true), Def("settings", "Settings", Glyphs.GEAR, true)
    )
    fun def(k: String) = ALL.firstOrNull { it.key == k }
}

class NotificationPanel(ctx: Context, private val startSafely: (Intent) -> Unit, private val runAction: (Int) -> Unit) : FrameLayout(ctx) {
    var isOpen = false; private set
    private val p = Theme.p
    private val prefs = Prefs.get(ctx)
    private val repo = AppRepository.get(ctx)
    private val scroll = ScrollView(ctx)
    private val col = LinearLayout(ctx)
    private val clock = TextView(ctx)
    private val date = TextView(ctx)
    private val bigRow = LinearLayout(ctx)
    private val tiles = LinearLayout(ctx)
    private val sliders = LinearLayout(ctx)
    private val media = MediaCard(ctx)
    private val access = LinearLayout(ctx)
    private val list = LinearLayout(ctx)
    private val hint = TextView(ctx)
    private val director = CritterDirector(ctx)
    private val crittersBack = CritterLayer(ctx, director, front = false)
    private val crittersFront = CritterLayer(ctx, director, front = true).also { it.other = crittersBack }
    private val expanded = HashSet<String>()
    private var silentOpen = false
    private val listener: () -> Unit = { if (isOpen) rebuild() }
    private val torchL: (Boolean) -> Unit = { if (isOpen) buildTiles() }
    private val tick = object : Runnable { override fun run() { updateClock(); if (isOpen) postDelayed(this, 20_000) } }

    init {
        setBackgroundColor(p.bg); isClickable = true; visibility = GONE
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, 0, 0, Theme.dpi(32))

        // Header: time, date and battery, then round buttons
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(8), 0, Theme.dpi(16)) }
        Theme.style(clock, p.text1, 48f, Type.medium); clock.fontFeatureSettings = "tnum"
        head.addView(clock)
        Theme.style(date, p.text2, 15f, Type.medium); date.setPadding(Theme.dpi(14), 0, 0, 0); date.setLineSpacing(Theme.dp(2), 1f)
        head.addView(date, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(circle(Glyphs.EDIT, "Edit tiles") { editTiles() })
        head.addView(circle(Glyphs.BELL, "Android's shade") { close(); runAction(Actions.SHADE) })
        head.addView(circle(Glyphs.GEAR, "Control Center settings") { close(); runAction(Actions.CONFIG) })
        col.addView(head)

        bigRow.orientation = LinearLayout.HORIZONTAL
        col.addView(bigRow, LinearLayout.LayoutParams(-1, Theme.dpi(76)))
        tiles.orientation = LinearLayout.VERTICAL
        col.addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(12) })
        sliders.orientation = LinearLayout.VERTICAL
        col.addView(sliders, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(8) })
        col.addView(media, LinearLayout.LayoutParams(-1, Theme.dpi(88)).apply { topMargin = Theme.dpi(12) })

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
        director.anchors = {
            buildList {
                for (i in 0 until bigRow.childCount) add(bigRow.getChildAt(i))
                add(media)
                for (r in 0 until tiles.childCount) (tiles.getChildAt(r) as? LinearLayout)?.let { row -> for (i in 0 until row.childCount) if (row.getChildAt(i).javaClass.simpleName == "Tile") add(row.getChildAt(i)) }
            }
        }
        addView(crittersBack, LayoutParams(-1, -1))
        addView(scroll, LayoutParams(-1, -1))
        addView(crittersFront, LayoutParams(-1, -1))      // never takes touches; taps go to the content
        scroll.setOnScrollChangeListener { _, _, y, _, oy -> if (abs(y - oy) > 2) director.startle() }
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
        refreshAll(); media.attach(); scroll.scrollTo(0, 0)
        visibility = VISIBLE; alpha = 0f; scroll.translationY = -Theme.dp(40)
        animate().alpha(1f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
        scroll.animate().translationY(0f).setDuration(Theme.ENTER + 40).setInterpolator(Theme.EASE).start()
        removeCallbacks(tick); post(tick)
        val cast = prefs.ccCritters && !me.khanamir.lifeos.data.Power.calm(context) && !me.khanamir.lifeos.widgets.Focus.active(prefs)
        crittersBack.running = cast; crittersFront.running = cast
    }

    /** Called when returning from a settings panel, so states are fresh. */
    fun refreshAll() { updateClock(); buildBig(); buildTiles(); buildSliders(); rebuild() }

    fun close() {
        if (!isOpen) return
        isOpen = false; removeCallbacks(tick); crittersBack.running = false; crittersFront.running = false
        SignalService.removeListener(listener); Torch.unlisten(torchL); media.detach()
        animate().alpha(0f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).withEndAction { visibility = GONE }.start()
        scroll.animate().translationY(-Theme.dp(32)).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
    }

    private fun updateClock() {
        clock.text = SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", Locale.getDefault()).format(Date())
        val bm = context.getSystemService(BatteryManager::class.java)
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = bm?.isCharging == true
        date.text = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date()) + if (pct >= 0) "\n$pct%" + (if (charging) " · charging" else "") else ""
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
            "snake" -> { close(); me.khanamir.lifeos.standby.SnakeOnLock.now(context) }
            "standby" -> { close(); runAction(Actions.STANDBY) }
            "camera" -> go(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "alarm" -> go(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            "timer" -> go(Intent(AlarmClock.ACTION_SHOW_TIMERS))
            "calc" -> go(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))
            "vault" -> { close(); runAction(Actions.VAULT) }
            "settings" -> go(Intent(Settings.ACTION_SETTINGS))
        }
        postDelayed({ if (isOpen) { buildTiles(); buildBig() } }, 250)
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

    // Big status cards ----------------------------------------------------------------

    private fun buildBig() {
        bigRow.removeAllViews()
        val wifi = onWifi(); val cell = onCell()
        bigRow.addView(BigCard(context, Glyphs.WIFI, "Internet", when { wifi -> "Wi-Fi"; cell -> "Mobile data"; else -> "Offline" }, wifi || cell).apply {
            setOnClickListener { panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) }; setOnLongClickListener { go(Intent(Settings.ACTION_WIFI_SETTINGS)); true }
        }, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = Theme.dpi(10) })
        val bt = btOn()
        bigRow.addView(BigCard(context, Glyphs.BLUETOOTH, "Bluetooth", if (bt) "On" else "Off", bt).apply {
            setOnClickListener { panel(Settings.ACTION_BLUETOOTH_SETTINGS) }
        }, LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun buildTiles() {
        tiles.removeAllViews()
        val keys = prefs.ccTiles.split(",").mapNotNull { Tiles.def(it.trim()) }
        val per = if (me.khanamir.lifeos.home.Metrics.landscape(context)) 8 else 5
        keys.chunked(per).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { d ->
                val (on, sub) = state(d.key)
                val t = Tile(context, d.glyph, if (d.key == "ringer") sub ?: d.label else d.label, on)
                if (d.key == "torch" && !Torch.available) t.alpha = 0.4f
                t.setOnClickListener { t.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); t.animate().scaleX(0.9f).scaleY(0.9f).setDuration(70).withEndAction { t.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start() }.start(); act(d.key) }
                t.setOnLongClickListener { detail(d.key); true }
                row.addView(t, LinearLayout.LayoutParams(0, Theme.dpi(92), 1f))
            }
            repeat(per - chunk.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            tiles.addView(row)
        }
    }

    private fun editTiles() {
        val s = Sheet(this).title("Tiles", "Tick the ones you want. They appear in the order you tick them, five per row")
        Tiles.ALL.forEach { d ->
            s.toggle(d.label + if (d.direct) "" else " · opens Android's panel", { d.key in prefs.ccTiles.split(",") }, {
                val cur = prefs.ccTiles.split(",").filter { it.isNotBlank() }.toMutableList()
                if (d.key in cur) cur.remove(d.key) else cur.add(d.key)
                prefs.ccTiles = cur.joinToString(",")
            })
        }
        s.button("Reset") { prefs.ccTiles = "wifi,data,bluetooth,torch,dnd,rotate,location,airplane,hotspot,ringer"; Sheet.back(this); buildTiles() }
        s.onDismiss { buildTiles() }.button("Done", primary = true) { Sheet.back(this) }.show()
    }

    // Sliders ------------------------------------------------------------------------

    private fun buildSliders() {
        sliders.removeAllViews()
        if (prefs.ccSliders) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val cur = sys(Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
            row.addView(Slider(context, Glyphs.SUN, "Brightness", Math.sqrt(cur.toDouble()).toFloat()) { f, _ ->
                if (!canWrite()) { askWrite(); return@Slider false }
                try {
                    if (sys(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1) Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (f * f * 254 + 1).toInt())
                } catch (_: Exception) {}
                true
            }, LinearLayout.LayoutParams(0, Theme.dpi(56), 1f))
            val auto = sys(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1
            row.addView(object : View(context) {
                init { isClickable = true; contentDescription = "Auto brightness"; setOnClickListener { act("autobright"); postDelayed({ buildSliders() }, 200) } }
                override fun onDraw(c: Canvas) {
                    c.drawCircle(width / 2f, height / 2f, Theme.dp(26), Theme.fill(if (auto) p.accent else p.surface))
                    val t = Theme.text(if (auto) p.onAccent else p.text1, 18f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
                    val fm = t.fontMetrics; c.drawText("A", width / 2f, height / 2f - (fm.ascent + fm.descent) / 2, t)
                }
            }, LinearLayout.LayoutParams(Theme.dpi(64), Theme.dpi(56)))
            sliders.addView(row, LinearLayout.LayoutParams(-1, Theme.dpi(56)).apply { bottomMargin = Theme.dpi(10) })
        }
        if (prefs.ccVolumes) {
            val a = audio()
            fun vol(stream: Int, glyph: String, label: String) = Slider(context, glyph, label, a.getStreamVolume(stream).toFloat() / a.getStreamMaxVolume(stream).coerceAtLeast(1)) { f, _ ->
                val max = a.getStreamMaxVolume(stream)
                var v = Math.round(f * max)
                if (stream == AudioManager.STREAM_RING && v == 0 && !nm().isNotificationPolicyAccessGranted) v = 1
                try { a.setStreamVolume(stream, v, 0) } catch (_: Exception) {}
                true
            }
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(vol(AudioManager.STREAM_MUSIC, Glyphs.VOLUME, "Media"), LinearLayout.LayoutParams(0, Theme.dpi(56), 1f).apply { rightMargin = Theme.dpi(8) })
            row.addView(vol(AudioManager.STREAM_RING, Glyphs.BELL, "Ring"), LinearLayout.LayoutParams(0, Theme.dpi(56), 1f).apply { rightMargin = Theme.dpi(8) })
            row.addView(vol(AudioManager.STREAM_ALARM, Glyphs.ALARM, "Alarm"), LinearLayout.LayoutParams(0, Theme.dpi(56), 1f))
            sliders.addView(row, LinearLayout.LayoutParams(-1, Theme.dpi(56)))
        }
    }

    // Notifications ------------------------------------------------------------------

    private fun rebuild() {
        val enabled = SignalService.isEnabled(context)
        access.visibility = if (enabled) GONE else VISIBLE
        list.removeAllViews()
        if (!enabled) return
        val focus = Focus.active(prefs)
        val held = if (focus) SignalService.signals.filter { me.khanamir.lifeos.data.Mindful.distractingPkg(context, it.pkg) } else emptyList()
        val sigs = SignalService.signals - held.toSet()
        val convo = sigs.filter { it.conversation && !it.silent }
        val normal = sigs.filter { !it.conversation && !it.silent }
        val silent = sigs.filter { it.silent }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(24), 0, Theme.dpi(4)) }
        head.addView(TextView(context).apply { Theme.style(this, p.text1, 24f, Type.semibold); text = "Notifications" })
        head.addView(TextView(context).apply { Theme.style(this, p.text3, 15f); text = if (sigs.isNotEmpty()) "  ${sigs.size}" else "" }, LinearLayout.LayoutParams(0, -2, 1f))
        if (sigs.any { it.clearable }) head.addView(pill("Clear all", false) { SignalService.dismissAll() }, LinearLayout.LayoutParams(-2, Theme.dpi(38)))
        list.addView(head)
        if (sigs.isEmpty()) { list.addView(TextView(context).apply { Theme.style(this, p.text3, 15f); text = "You're all caught up"; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(32), 0, Theme.dpi(32)) }); return }
        if (held.isNotEmpty()) list.addView(TextView(context).apply {
            Theme.style(this, p.text3, 14f); setPadding(Theme.dpi(8), Theme.dpi(12), 0, 0)
            text = "Held until focus ends · ${held.size} from " + held.map { appName(it.pkg) }.distinct().take(3).joinToString(", ") })
        section("Conversations", convo, true)
        section("Notifications", normal, true)
        if (silent.isNotEmpty()) {
            val h = sectionHead("Silent · ${silent.size}", if (silentOpen) Glyphs.CHEVRON else Glyphs.CHEVRON) { silentOpen = !silentOpen; rebuild() }
            list.addView(h)
            if (silentOpen) groups(silent) else list.addView(TextView(context).apply {
                Theme.style(this, p.text3, 14f); text = silent.map { appName(it.pkg) }.distinct().take(4).joinToString(", ") + if (silent.map { it.pkg }.distinct().size > 4) "…" else ""
                setPadding(Theme.dpi(8), 0, 0, Theme.dpi(8)); setOnClickListener { silentOpen = true; rebuild() }
            })
        }
    }

    private fun section(title: String, l: List<Signal>, show: Boolean) {
        if (l.isEmpty() || !show) return
        list.addView(sectionHead(title, null, null))
        groups(l)
    }

    private fun sectionHead(t: String, glyph: String?, tap: (() -> Unit)?) = TextView(context).apply {
        Theme.style(this, p.text2, 14f, Type.medium); text = t; setPadding(Theme.dpi(8), Theme.dpi(16), 0, Theme.dpi(8))
        tap?.let { f -> setOnClickListener { f() } }
        @Suppress("UNUSED_VARIABLE") val g = glyph
    }

    private fun groups(l: List<Signal>) {
        val byApp = if (prefs.ccGroupApps) l.groupBy { it.pkg }.entries.sortedByDescending { e -> e.value.maxOf { it.time } }.map { it.key to it.value }
                    else l.map { it.pkg to listOf(it) }
        for ((pkg, items) in byApp) {
            val open = pkg in expanded || items.size == 1
            val shown = if (open) items.take(12) else items.take(1)
            val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 26f); setPadding(0, Theme.dpi(6), 0, Theme.dpi(6)) }
            shown.forEachIndexed { i, s ->
                box.addView(SwipeRow(context, s.clearable, { SignalService.dismiss(s) }, NotifView(s, showApp = i == 0, count = if (!open) items.size else 0)), LinearLayout.LayoutParams(-1, -2))
                if (i < shown.size - 1) box.addView(View(context).apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)).apply { leftMargin = Theme.dpi(72); rightMargin = Theme.dpi(16) })
            }
            if (items.size > 1) box.addView(TextView(context).apply {
                Theme.style(this, p.text2, 13f, Type.medium); gravity = Gravity.CENTER
                text = if (open) "Show less" else "${items.size - 1} more from ${appName(pkg)}"
                setOnClickListener { if (pkg in expanded) expanded.remove(pkg) else expanded.add(pkg); rebuild() }
            }, LinearLayout.LayoutParams(-1, Theme.dpi(36)))
            list.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
        }
    }

    private fun appName(pkg: String) = repo.findByPackage(pkg)?.label ?: try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }

    /** One notification: avatar or app icon, title, time, text, and its own buttons including quick reply. */
    private fun NotifView(s: Signal, showApp: Boolean, count: Int): View {
        val ctx = context
        val v = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), Theme.dpi(12)) }
        val icon = ImageView(ctx)
        val e = repo.findByPackage(s.pkg)
        val large = try { s.largeIcon?.loadDrawable(ctx) } catch (ex: Exception) { null }
        if (large != null) { icon.setImageDrawable(large); icon.clipToOutline = true; icon.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, o: android.graphics.Outline) { o.setOval(0, 0, view.width, view.height) } } }
        else if (e != null) icon.setImageBitmap(repo.icon(e, Theme.dpi(40)))
        icon.scaleType = ImageView.ScaleType.CENTER_CROP
        v.addView(icon, LinearLayout.LayoutParams(Theme.dpi(40), Theme.dpi(40)).apply { rightMargin = Theme.dpi(14); topMargin = Theme.dpi(2) })
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (showApp) top.addView(TextView(ctx).apply { Theme.style(this, p.text3, 12f, Type.medium); text = appName(s.pkg) + if (count > 1) " · $count" else "" }, LinearLayout.LayoutParams(0, -2, 1f))
        else top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(TextView(ctx).apply { Theme.style(this, p.text3, 12f); text = DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE) })
        body.addView(top)
        if (s.title.isNotBlank()) body.addView(TextView(ctx).apply { Theme.style(this, p.text1, 15f, Type.semibold); text = s.title; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Theme.dpi(2), 0, 0) })
        val txt = TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = s.text; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(Theme.dp(2), 1f) }
        if (s.text.isNotBlank()) body.addView(txt)
        if (s.actions.isNotEmpty()) {
            val acts = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Theme.dpi(10), 0, 0) }
            s.actions.forEach { a ->
                acts.addView(TextView(ctx).apply {
                    Theme.style(this, p.accent, 14f, Type.medium); text = a.title; gravity = Gravity.CENTER; maxLines = 1
                    setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(p.accentSoft, 16f)
                    setOnClickListener { if (a.reply != null) reply(s, a) else { try { a.intent.send() } catch (_: Exception) {}; if (s.autoCancel) SignalService.dismiss(s) } }
                }, LinearLayout.LayoutParams(-2, Theme.dpi(34)).apply { rightMargin = Theme.dpi(8) })
            }
            body.addView(android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(acts) })
        }
        v.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
        v.isClickable = true
        v.setOnClickListener { if (txt.maxLines == 2 && txt.layout?.let { it.getEllipsisCount(it.lineCount - 1) > 0 } == true) txt.maxLines = 12 else openSignal(s) }
        v.setOnLongClickListener { menu(s, v); true }
        return v
    }

    private fun reply(s: Signal, a: SignalAction) {
        Sheet(this).title("Reply", s.title).input(a.reply?.label?.toString() ?: "Message", multiline = true) { t ->
            if (t.isNotBlank()) Snack.show(this, if (SignalService.reply(context, a, t)) "Sent" else "Couldn't send. Open the app to reply")
        }.show()
    }

    private fun menu(s: Signal, anchor: View) {
        val pop = Popup(this)
        pop.row("Open", Glyphs.ARROW) { openSignal(s) }
        if (s.clearable) pop.row("Snooze 1 hour", Glyphs.CLOCK) { SignalService.snooze(s, 3_600_000L); Snack.show(this, "Snoozed for an hour") }
        pop.row("Clear all from ${appName(s.pkg)}", Glyphs.TRASH) { SignalService.dismissMany(SignalService.signals.filter { it.pkg == s.pkg }) }
        pop.row("Notification settings", Glyphs.GEAR) { go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, s.pkg)) }
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun openSignal(s: Signal) {
        val pi = s.intent
        try {
            if (pi != null) {
                if (Build.VERSION.SDK_INT >= 34) {
                    val o = ActivityOptions.makeBasic()
                    @Suppress("DEPRECATION") o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    pi.send(context, 0, null, null, null, null, o.toBundle())
                } else pi.send()
                if (s.autoCancel) SignalService.dismiss(s)
            } else repo.findByPackage(s.pkg)?.let { repo.launch(it) }
        } catch (e: Exception) { repo.findByPackage(s.pkg)?.let { repo.launch(it) } }
        close()
    }

    // Small views ----------------------------------------------------------------------

    private fun circle(g: String, desc: String, act: () -> Unit) = object : View(context) {
        init { isClickable = true; contentDescription = desc; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) { c.drawCircle(width / 2f, height / 2f, Theme.dp(22), Theme.fill(if (isPressed) p.surface2 else p.surface)); Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(20), p.text1) }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }.also { it.layoutParams = LinearLayout.LayoutParams(Theme.dpi(52), Theme.dpi(52)) }

    private fun pill(t: String, primary: Boolean, act: () -> Unit) = TextView(context).apply {
        Theme.style(this, if (primary) p.onAccent else p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0); background = roundBg(if (primary) p.accent else p.surface, 20f); setOnClickListener { act() }
    }

    private class BigCard(ctx: Context, val glyph: String, val title: String, val sub: String, val on: Boolean) : View(ctx) {
        private val p = Theme.p
        init { isClickable = true; contentDescription = "$title, $sub" }
        override fun onDraw(c: Canvas) {
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), Theme.r(26f), Theme.r(26f), Theme.fill(if (isPressed) p.surface2 else p.surface))
            val cx = Theme.dp(38); val cy = height / 2f
            c.drawCircle(cx, cy, Theme.dp(24), Theme.fill(if (on) p.accent else p.surface2))
            Glyphs.draw(c, glyph, cx, cy, Theme.dp(22), if (on) p.onAccent else p.text1)
            c.drawText(title, Theme.dp(74), cy - Theme.dp(3), Theme.text(p.text1, 15f, Type.semibold))
            c.drawText(sub, Theme.dp(74), cy + Theme.dp(17), Theme.text(p.text2, 13f))
        }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }

    private class Tile(ctx: Context, val glyph: String, val label: String, val on: Boolean) : View(ctx) {
        private val p = Theme.p
        private val lp = Theme.text(p.text2, 12f).apply { textAlign = Paint.Align.CENTER }
        init { isClickable = true; isLongClickable = true; contentDescription = label + if (on) ", on" else "" }
        override fun onDraw(c: Canvas) {
            val s = Theme.dp(56); val r = RectF((width - s) / 2f, Theme.dp(4), (width + s) / 2f, Theme.dp(4) + s)
            c.drawRoundRect(r, Theme.r(20f), Theme.r(20f), Theme.fill(if (on) p.accent else if (isPressed) p.surface2 else p.surface))
            Glyphs.draw(c, glyph, r.centerX(), r.centerY(), Theme.dp(22), if (on) p.onAccent else p.text1)
            var t = label; while (lp.measureText(t) > width - Theme.dp(4) && t.length > 3) t = t.dropLast(2) + "…"
            c.drawText(t, width / 2f, r.bottom + Theme.dp(18), lp)
        }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }

    /** Pill slider: drag anywhere on it. change returns false to snap back (e.g. permission needed). */
    private class Slider(ctx: Context, val glyph: String, val label: String, start: Float, val change: (Float, Boolean) -> Boolean) : View(ctx) {
        private val p = Theme.p
        private var f = start.coerceIn(0f, 1f)
        init { isClickable = true; contentDescription = label }
        override fun onDraw(c: Canvas) {
            val r = height / 2f
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, Theme.fill(p.surface))
            val w = (height + (width - height) * f)
            c.drawRoundRect(0f, 0f, w, height.toFloat(), r, r, Theme.fill(p.accentSoft))
            Glyphs.draw(c, glyph, height / 2f, height / 2f, Theme.dp(20), p.text1)
            if (width > Theme.dp(160)) {
                val t = Theme.text(p.text2, 13f, tabular = true).apply { textAlign = Paint.Align.RIGHT }
                c.drawText("${(f * 100).toInt()}%", width - Theme.dp(18), height / 2f + Theme.dp(5), t)
            }
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> parent.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    val nf = ((e.x - height / 2f) / (width - height).coerceAtLeast(1)).coerceIn(0f, 1f)
                    if (change(nf, e.actionMasked == MotionEvent.ACTION_UP)) { f = nf; invalidate() }
                    if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
            }
            return true
        }
    }

    /** Swipe left or right to dismiss. */
    private class SwipeRow(ctx: Context, val clearable: Boolean, val onDismiss: () -> Unit, child: View) : FrameLayout(ctx) {
        private var downX = 0f; private var downY = 0f; private var swiping = false
        private var vt: VelocityTracker? = null
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        init { addView(child, LayoutParams(-1, -2)) }
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiping = false }
                MotionEvent.ACTION_MOVE -> if (clearable && abs(e.x - downX) > slop * 2 && abs(e.x - downX) > abs(e.y - downY) * 1.5f) { swiping = true; parent.requestDisallowInterceptTouchEvent(true); return true }
            }
            return false
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (vt == null) vt = VelocityTracker.obtain(); vt?.addMovement(e)
            val c = getChildAt(0)
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { c.translationX = e.x - downX; c.alpha = 1f - (abs(c.translationX) / width).coerceAtMost(0.8f) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.computeCurrentVelocity(1000); val v = vt?.xVelocity ?: 0f
                    if (abs(c.translationX) > width * 0.35f || abs(v) > Theme.dp(1200)) c.animate().translationX(if (c.translationX + v * 0.1f > 0) width.toFloat() else -width.toFloat()).alpha(0f).setDuration(Theme.FAST).withEndAction { onDismiss() }.start()
                    else c.animate().translationX(0f).alpha(1f).setDuration(Theme.FAST).start()
                    vt?.recycle(); vt = null
                }
            }
            return true
        }
    }
}
