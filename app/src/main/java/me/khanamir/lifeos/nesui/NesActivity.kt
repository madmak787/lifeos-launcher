package me.khanamir.lifeos.nesui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import me.khanamir.lifeos.retro.Console
import me.khanamir.lifeos.nes.Pad
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The NES player. Runs the emulator on its own thread, paced by the sound output (60 frames a second),
 * with an on-screen controller, game controllers and keyboards, save states, battery saves and
 * "where you left off". Also handles adding game files ([ACTION_IMPORT]).
 */
class NesActivity : Activity() {
    companion object {
        const val ACTION_IMPORT = "me.khanamir.lifeos.nes.IMPORT"
        const val EXTRA_KEY = "rom"
        private const val REQ_PICK = 41
        /** Index of the flat see-through controls in the shell list. */
        const val MINIMAL = 4
        /** Degrees past a direction zone's edge before the D-pad or stick lets go of it. */
        const val HOLD = 9.0
        val SHELLS = listOf(
            Shell("Midnight", 0xFF2A2D44.toInt(), 0xFF15172A.toInt(), 0xFF0B0C14.toInt(), 0xFF7F84A8.toInt(), 0xFFE0457B.toInt(), 0xFFFFFFFF.toInt(), 0xFF101119.toInt(),
                0xFF34374F.toInt(), 0xFFC8CBE6.toInt(), 0xFF9AA0C8.toInt(), 0xFFE0457B.toInt(), 0xFF5B8CFF.toInt(), 0xFFFF4D5E.toInt()),
            Shell("Classic", 0xFFDAD7CF.toInt(), 0xFFBDB9B0.toInt(), 0xFF5A5D6E.toInt(), 0xFFC9CBD8.toInt(), 0xFF9C2D5A.toInt(), 0xFFF5E9EE.toInt(), 0xFF2A2A2F.toInt(),
                0xFF8E8C88.toInt(), 0xFFF4F2EE.toInt(), 0xFF2E3A8C.toInt(), 0xFF8B1E4B.toInt(), 0xFF2E3A8C.toInt(), 0xFFE5333F.toInt()),
            Shell("Atomic", 0xFF5D3F95.toInt(), 0xFF2F1F57.toInt(), 0xFF150F22.toInt(), 0xFFB9A6E8.toInt(), 0xFF3F3358.toInt(), 0xFFE6DCFF.toInt(), 0xFF241B38.toInt(),
                0xFF45375F.toInt(), 0xFFE6DCFF.toInt(), 0xFFD4C6FF.toInt(), 0xFF8FD3FF.toInt(), 0xFFFF8FC8.toInt(), 0xFF6CFF9A.toInt()),
            Shell("Crimson", 0xFFC0283A.toInt(), 0xFF7A1220.toInt(), 0xFF190C10.toInt(), 0xFFE7A9B0.toInt(), 0xFF1D1D23.toInt(), 0xFFF1F1F4.toInt(), 0xFF1D1D23.toInt(),
                0xFF2A2A31.toInt(), 0xFFF1F1F4.toInt(), 0xFFFFE1E4.toInt(), 0xFFFFC94D.toInt(), 0xFFFFFFFF.toInt(), 0xFF6CFF9A.toInt()),
            Shell("Minimal", 0, 0, 0, 0, 0x99FFFFFF.toInt(), 0xFF14152A.toInt(), 0, 0x26FFFFFF, 0xDDFFFFFF.toInt(), 0, 0, 0, 0),
        )
        fun play(ctx: Context, key: String) = ctx.startActivity(Intent(ctx, NesActivity::class.java).putExtra(EXTRA_KEY, key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun addFiles(ctx: Context) = ctx.startActivity(Intent(ctx, NesActivity::class.java).setAction(ACTION_IMPORT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private var nes: Console? = null
    /** Size of the console's picture (NES 256×240, Game Boy 160×144). */
    @Volatile private var scrW = 256; @Volatile private var scrH = 240
    private var rom: Rom? = null
    private lateinit var view: NesView
    private lateinit var root: FrameLayout
    private var menu: View? = null
    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var fast = false
    @Volatile private var sound = true
    @Volatile private var keyButtons = 0
    /** Quick Save (1) or Load (2) asked from the bar; done by the game thread between frames. */
    @Volatile private var quick = 0
    private var frameNo = 0L
    private var thread: Thread? = null
    private var track: AudioTrack? = null
    private val audio = ShortArray(4096); private var audioN = 0
    private val lock = Any()
    private val pixels = IntArray(256 * 240)
    /** Screen turn: 0 follows the phone, 1 held upright, 2 held sideways (works with auto-rotate off). */
    internal var orient = 0
    /** Game rumble: 0 off, 1 light, 2 strong. */
    private var rumbleLevel = 1
    private var vib: android.os.Vibrator? = null
    private var prims = false
    private val rumble = me.khanamir.lifeos.retro.Rumble { kind -> if (!paused && !fast && rumbleLevel > 0) view.post { buzz(kind) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        if (intent?.action == ACTION_IMPORT) { pick(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0; window.navigationBarColor = 0
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        view = NesView(this)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        immersive()
        sound = getSharedPreferences("nes", MODE_PRIVATE).getBoolean("sound", true)
        view.scale = getSharedPreferences("nes", MODE_PRIVATE).getFloat("ctlScale", 1f)
        view.comboTurbo = getSharedPreferences("nes", MODE_PRIVATE).getBoolean("comboTurbo", false)
        getSharedPreferences("nes", MODE_PRIVATE).let { sp ->
            view.shell = sp.getInt("shell", 0).coerceIn(0, SHELLS.size - 1); view.stick = sp.getBoolean("stick", false)
            rumbleLevel = sp.getInt("rumble", 1).coerceIn(0, 2); orient = sp.getInt("orient", 0).coerceIn(0, 2)
        }
        vib = if (Build.VERSION.SDK_INT >= 31) (getSystemService(VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
            else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as? android.os.Vibrator)
        prims = Build.VERSION.SDK_INT >= 31 && vib?.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_THUD, android.os.VibrationEffect.Composition.PRIMITIVE_CLICK, android.os.VibrationEffect.Composition.PRIMITIVE_TICK) == true
        applyOrient()
        open(intent?.getStringExtra(EXTRA_KEY))
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.action == ACTION_IMPORT) { pick(); return }
        val k = i.getStringExtra(EXTRA_KEY) ?: return
        if (k == rom?.key) return
        stop(); persist(); open(k); start()
    }

    private fun open(key: String?) {
        val r = key?.let { Roms.find(this, it) }
        if (r == null) { fail("That game isn't here any more"); return }
        rom = r
        try {
            val n = Console.open(r.fileName, Roms.bytes(this, r))
            if (n.hasShades) n.shadeSet = getSharedPreferences("nes", MODE_PRIVATE).getInt("gbShades", 0)
            if (n.hasBattery) Roms.sav(this, r).takeIf { it.exists() }?.readBytes()?.let { b -> n.loadBattery(b) }
            scrW = n.width; scrH = n.height
            synchronized(lock) { java.util.Arrays.fill(pixels, 0) }
            view.layout()
            val res = Roms.resume(this, r)
            if (res.exists()) try { n.loadState(res.readBytes()); Toast.makeText(this, "Back where you left off · Menu → Restart to start over", Toast.LENGTH_SHORT).show() } catch (e: Exception) { res.delete() }
            n.sink = { s -> if (audioN < audio.size) audio[audioN++] = (s * 26000f).toInt().coerceIn(-32768, 32767).toShort() }
            n.rumble = rumble
            nes = n
            view.title = r.title
            Roms.markPlayed(this, r)
        } catch (e: Exception) { fail(e.message ?: "This game file couldn't be opened") }
    }

    private fun fail(msg: String) {
        nes = null
        root.removeAllViews()
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(Theme.dpi(32), 0, Theme.dpi(32), 0)
            addView(TextView(context).apply { Theme.style(this, 0xFFFFFFFF.toInt(), 18f, Type.semibold); text = "Can't play this game"; gravity = Gravity.CENTER })
            addView(TextView(context).apply { Theme.style(this, 0xFFB8B8C8.toInt(), 15f); text = msg; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(10), 0, Theme.dpi(20)) })
            addView(TextView(context).apply { Theme.style(this, 0xFF1B1B2F.toInt(), 15f, Type.medium); text = "Back"; gravity = Gravity.CENTER; background = roundBg(0xFFFFFFFF.toInt(), 22f); setOnClickListener { finish() } }, LinearLayout.LayoutParams(Theme.dpi(160), Theme.dpi(44)))
        }, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- Emulation thread, paced by audio ----
    private fun start() {
        val n = nes ?: return
        if (running) return
        running = true
        if (track == null) track = try {
            val min = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(44100).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min, 735 * 2 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .apply { if (Build.VERSION.SDK_INT >= 26) setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY) }
                .build()
        } catch (e: Exception) { null }
        track?.setVolume(if (sound) 1f else 0f)
        track?.play()
        thread = Thread({
            var next = System.nanoTime()
            val out = ShortArray(2048)
            while (running) {
                if (paused) { try { Thread.sleep(16) } catch (_: InterruptedException) {}; next = System.nanoTime(); continue }
                // Turbo: pressed for 2 frames, released for 2 (15 presses a second)
                frameNo++
                n.buttons = view.buttons or keyButtons or (if ((frameNo / 2) % 2 == 0L) view.turbo else 0)
                when (quick) {
                    1 -> { quick = 0; val r = rom; val ok = r != null && try { Roms.state(this, r).writeBytes(n.saveState()); true } catch (e: Exception) { false }; runOnUiThread { Toast.makeText(this, if (ok) "Saved" else "Couldn't save", Toast.LENGTH_SHORT).show() } }
                    2 -> { quick = 0; val r = rom; val f = r?.let { Roms.state(this, it) }
                        val msg = if (f == null || !f.exists()) "Nothing saved yet · tap Save first" else try { n.loadState(f.readBytes()); "Loaded" } catch (e: Exception) { "That save is from an older version" }
                        runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() } }
                }
                audioN = 0
                val frames = if (fast) 3 else 1
                try { repeat(frames) { n.runFrame() } } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("nes", e); running = false; break }
                synchronized(lock) { System.arraycopy(n.screen, 0, pixels, 0, n.width * n.height) }
                view.postInvalidateOnAnimation()
                val t = track
                if (t != null) {
                    // Fast forward plays every third sample, so sound keeps up (higher pitch).
                    var k = 0; var i = 0; while (i < audioN && k < out.size) { out[k++] = audio[i]; i += frames }
                    // Waits while the sound buffer is full: this is the 60 fps clock. Small steps, so leaving is instant.
                    var off = 0
                    while (off < k && running && !paused) { val w = t.write(out, off, k - off, AudioTrack.WRITE_NON_BLOCKING); if (w < 0) break; off += w; if (off < k) try { Thread.sleep(2) } catch (_: InterruptedException) {} }
                } else {
                    next += 16_639_265L
                    val wait = next - System.nanoTime()
                    if (wait > 0) try { Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt()) } catch (_: InterruptedException) {} else next = System.nanoTime()
                }
            }
        }, "nes").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    private fun stop() {
        running = false
        thread?.let { try { it.join(500) } catch (_: InterruptedException) {} }
        thread = null
        track?.let { try { it.pause(); it.flush() } catch (_: Exception) {} }
    }

    /** Battery save and "where you left off". */
    private fun persist() {
        val n = nes ?: return; val r = rom ?: return
        try { if (n.hasBattery) Roms.sav(this, r).writeBytes(n.batteryData()) } catch (_: Exception) {}
        try { Roms.resume(this, r).writeBytes(n.saveState()) } catch (_: Exception) {}
        // Screenshot for the games shelf
        try {
            val b = Bitmap.createBitmap(n.width, n.height, Bitmap.Config.ARGB_8888); b.setPixels(n.screen, 0, n.width, 0, 0, n.width, n.height)
            java.io.FileOutputStream(Roms.thumb(this, r)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: Exception) {}
    }

    override fun onResume() { super.onResume(); if (intent?.action != ACTION_IMPORT) { immersive(); if (menu == null) paused = false; start() } }
    override fun onPause() { super.onPause(); stop(); persist() }
    override fun onDestroy() { super.onDestroy(); stop(); track?.release(); track = null }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); if (::view.isInitialized) { view.requestLayout(); view.invalidate() } }

    @Suppress("DEPRECATION")
    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    }

    @Deprecated("Back opens the menu")
    override fun onBackPressed() { if (nes == null) { finish(); return }; if (menu != null) closeMenu() else openMenu() }

    // ---- Menu ----
    private fun openMenu() {
        if (menu != null || nes == null) return
        paused = true
        val r = rom!!
        val dim = FrameLayout(this).apply { setBackgroundColor(0xB3000000.toInt()); isClickable = true; setOnClickListener { closeMenu() } }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundBg(0xFF1D1E33.toInt(), 24f); setPadding(Theme.dpi(18), Theme.dpi(18), Theme.dpi(18), Theme.dpi(12)); isClickable = true }
        card.addView(TextView(this).apply { Theme.style(this, 0xFFFFFFFF.toInt(), 18f, Type.semibold); text = r.title; maxLines = 1 })
        card.addView(TextView(this).apply { Theme.style(this, 0xFF9A9CB8.toInt(), 13f); text = "Paused"; setPadding(0, 0, 0, Theme.dpi(10)) })
        // Items go in a scrolling list; in landscape they sit in two columns so all of them fit on screen.
        val items = ArrayList<View>()
        fun item(t: String, act: () -> Unit) { items.add(TextView(this).apply {
            Theme.style(this, 0xFFFFFFFF.toInt(), 16f, Type.medium); text = t; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            background = roundBg(0xFF2A2C47.toInt(), 14f); setOnClickListener { act() }
        }) }
        item("Resume") { closeMenu() }
        item("Save state") { nes?.let { try { Roms.state(this, r).writeBytes(it.saveState()); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(this, "Couldn't save", Toast.LENGTH_SHORT).show() } }; closeMenu() }
        if (Roms.state(this, r).exists()) item("Load state") { nes?.let { try { it.loadState(Roms.state(this, r).readBytes()); Toast.makeText(this, "Loaded", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(this, "That save is from an older version", Toast.LENGTH_SHORT).show() } }; closeMenu() }
        item("Combo button: " + if (view.comboTurbo) "rapid A+B" else "hold A+B") {
            view.comboTurbo = !view.comboTurbo; getSharedPreferences("nes", MODE_PRIVATE).edit().putBoolean("comboTurbo", view.comboTurbo).apply(); view.invalidate(); closeMenu(); openMenu()
        }
        if (nes?.multiCart == true) item("Back to the game list") { Roms.resume(this, r).delete(); nes?.reset(); closeMenu() }
        item("Restart") { Roms.resume(this, r).delete(); nes?.reset(); closeMenu() }
        item("Help") { closeMenu(); paused = true; showHelp() }
        nes?.let { con -> if (con.hasShades) item("Colours: " + me.khanamir.lifeos.gb.Gb.SHADES[con.shadeSet].first) {
            con.shadeSet = con.shadeSet + 1; getSharedPreferences("nes", MODE_PRIVATE).edit().putInt("gbShades", con.shadeSet).apply(); closeMenu(); openMenu()
        } }
        item("Sound: " + if (sound) "on" else "off") { sound = !sound; getSharedPreferences("nes", MODE_PRIVATE).edit().putBoolean("sound", sound).apply(); track?.setVolume(if (sound) 1f else 0f); closeMenu(); openMenu() }
        item("Fast forward: " + if (fast) "on" else "off") { setFast(!fast); view.invalidate(); closeMenu() }
        item("Shell: " + SHELLS[view.shell].name) {
            view.shell = (view.shell + 1) % SHELLS.size; getSharedPreferences("nes", MODE_PRIVATE).edit().putInt("shell", view.shell).apply(); view.layout(); closeMenu(); openMenu()
        }
        item("Controls: " + if (view.stick) "thumb stick" else "D-pad") {
            view.stick = !view.stick; getSharedPreferences("nes", MODE_PRIVATE).edit().putBoolean("stick", view.stick).apply(); view.layout(); closeMenu(); openMenu()
        }
        item("Game rumble: " + arrayOf("off", "light", "strong")[rumbleLevel]) {
            rumbleLevel = (rumbleLevel + 1) % 3; getSharedPreferences("nes", MODE_PRIVATE).edit().putInt("rumble", rumbleLevel).apply()
            if (rumbleLevel > 0) buzz(me.khanamir.lifeos.retro.Rumble.HIT)
            closeMenu(); openMenu()
        }
        item("Screen turn: " + arrayOf("follows phone", "held upright", "held sideways")[orient]) { followPhone(); closeMenu(); openMenu() }
        val sizes = listOf(0.85f to "Small", 1f to "Medium", 1.15f to "Large")
        item("Button size: " + (sizes.firstOrNull { abs(it.first - view.scale) < 0.01f }?.second ?: "Medium")) {
            val i = sizes.indexOfFirst { abs(it.first - view.scale) < 0.01f }.let { if (it < 0) 1 else it }
            view.scale = sizes[(i + 1) % sizes.size].first; getSharedPreferences("nes", MODE_PRIVATE).edit().putFloat("ctlScale", view.scale).apply()
            view.layout(); closeMenu(); openMenu()
        }
        item("Quit") { closeMenu(); finish() }
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cols = if (land) 2 else 1
        val rowH = Theme.dpi(if (land) 40 else 46)
        items.chunked(cols).forEach { rowItems ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEachIndexed { i, v -> row.addView(v, LinearLayout.LayoutParams(0, rowH, 1f).apply { if (i > 0) leftMargin = Theme.dpi(6) }) }
            if (rowItems.size < cols) row.addView(View(this), LinearLayout.LayoutParams(0, rowH, 1f).apply { leftMargin = Theme.dpi(6) })
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(6) })
        }
        if (land) card.setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), Theme.dpi(6))
        card.addView(android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(list) }, LinearLayout.LayoutParams(-1, -2))
        dim.setPadding(0, Theme.dpi(12), 0, Theme.dpi(12))
        dim.addView(card, FrameLayout.LayoutParams(Theme.dpi(if (land) 560 else 300), -2, Gravity.CENTER))
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        menu = dim
    }
    private fun showHelp() {
        val host = FrameLayout(this)
        root.addView(host, FrameLayout.LayoutParams(-1, -1))
        NesPage.help(this, host)
        // When the sheet closes, take the host away and carry on.
        host.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() { if (host.childCount == 0) { host.viewTreeObserver.removeOnGlobalLayoutListener(this); root.removeView(host); paused = false; immersive() } }
        })
    }
    // ---- Screen turn, fast forward and rumble ----
    private fun applyOrient() {
        requestedOrientation = when (orient) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    /** The rotate key: turns the game the other way and holds it there, even with the phone's auto-rotate off. */
    internal fun rotate() {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        orient = if (land) 1 else 2
        val sp = getSharedPreferences("nes", MODE_PRIVATE)
        sp.edit().putInt("orient", orient).apply()
        applyOrient()
        if (!sp.getBoolean("rotHint", false)) { sp.edit().putBoolean("rotHint", true).apply(); Toast.makeText(this, "Turned. Long-press the turn key to follow your phone again", Toast.LENGTH_LONG).show() }
    }
    /** Long-press on the rotate key (or the menu): go back to following the phone's own rotation. */
    internal fun followPhone() {
        orient = 0; getSharedPreferences("nes", MODE_PRIVATE).edit().putInt("orient", 0).apply(); applyOrient()
        if (::view.isInitialized) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); view.invalidate() }
        Toast.makeText(this, "The game now turns with your phone", Toast.LENGTH_SHORT).show()
    }
    internal fun setFast(on: Boolean) { fast = on }

    /** One rumble effect: crash = deep double thud, hit = thud, shot = sharp click, jump = light tick. */
    private fun buzz(kind: Int) {
        val v = vib ?: return; val lv = rumbleLevel; if (lv == 0) return
        val k = if (lv == 2) 1f else 0.55f
        try {
            val eff = if (prims) {
                val c = android.os.VibrationEffect.startComposition()
                when (kind) {
                    me.khanamir.lifeos.retro.Rumble.CRASH -> { c.addPrimitive(android.os.VibrationEffect.Composition.PRIMITIVE_THUD, k); c.addPrimitive(android.os.VibrationEffect.Composition.PRIMITIVE_THUD, 0.6f * k, 45) }
                    me.khanamir.lifeos.retro.Rumble.HIT -> c.addPrimitive(android.os.VibrationEffect.Composition.PRIMITIVE_THUD, 0.75f * k)
                    me.khanamir.lifeos.retro.Rumble.SHOT -> c.addPrimitive(android.os.VibrationEffect.Composition.PRIMITIVE_CLICK, 0.8f * k)
                    else -> c.addPrimitive(android.os.VibrationEffect.Composition.PRIMITIVE_TICK, 0.9f * k)
                }
                c.compose()
            } else {
                fun amp(f: Float) = (255 * f * k).toInt().coerceIn(1, 255)
                when (kind) {
                    me.khanamir.lifeos.retro.Rumble.CRASH -> android.os.VibrationEffect.createWaveform(longArrayOf(0, 45, 35, 35), intArrayOf(0, amp(1f), 0, amp(0.6f)), -1)
                    me.khanamir.lifeos.retro.Rumble.HIT -> android.os.VibrationEffect.createOneShot(32, amp(0.85f))
                    me.khanamir.lifeos.retro.Rumble.SHOT -> android.os.VibrationEffect.createOneShot(16, amp(0.75f))
                    else -> android.os.VibrationEffect.createOneShot(10, amp(0.6f))
                }
            }
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(eff, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_MEDIA)) else v.vibrate(eff)
        } catch (_: Exception) {}
    }

    private fun closeMenu() { menu?.let { root.removeView(it) }; menu = null; paused = false; immersive() }

    // ---- Game controllers and keyboards ----
    private fun keyBit(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> Pad.UP; KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> Pad.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> Pad.LEFT; KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> Pad.RIGHT
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_L -> Pad.A
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_K -> Pad.B
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_ENTER -> Pad.START
        KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_SHIFT_RIGHT -> Pad.SELECT
        else -> 0
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_MODE || keyCode == KeyEvent.KEYCODE_ESCAPE) { if (menu != null) closeMenu() else openMenu(); return true }
        val b = keyBit(keyCode); if (b != 0 && nes != null && menu == null) { keyButtons = keyButtons or b; return true }
        return super.onKeyDown(keyCode, event)
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val b = keyBit(keyCode); if (b != 0) { keyButtons = keyButtons and b.inv(); return true }
        return super.onKeyUp(keyCode, event)
    }
    private var axisBits = 0
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK && e.action == MotionEvent.ACTION_MOVE) {
            val x = if (abs(e.getAxisValue(MotionEvent.AXIS_HAT_X)) > 0.5f) e.getAxisValue(MotionEvent.AXIS_HAT_X) else e.getAxisValue(MotionEvent.AXIS_X)
            val y = if (abs(e.getAxisValue(MotionEvent.AXIS_HAT_Y)) > 0.5f) e.getAxisValue(MotionEvent.AXIS_HAT_Y) else e.getAxisValue(MotionEvent.AXIS_Y)
            var bits = 0
            if (x < -0.5f) bits = bits or Pad.LEFT; if (x > 0.5f) bits = bits or Pad.RIGHT; if (y < -0.5f) bits = bits or Pad.UP; if (y > 0.5f) bits = bits or Pad.DOWN
            keyButtons = (keyButtons and axisBits.inv()) or bits; axisBits = bits
            return true
        }
        return super.onGenericMotionEvent(e)
    }

    // ---- Adding games ----
    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try { @Suppress("DEPRECATION") startActivityForResult(i, REQ_PICK) } catch (e: Exception) { Toast.makeText(this, "No file picker on this phone", Toast.LENGTH_LONG).show(); finish() }
    }
    @Deprecated("Uses the platform result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK) return
        val uris = ArrayList<android.net.Uri>()
        data?.clipData?.let { cd -> for (k in 0 until cd.itemCount) uris.add(cd.getItemAt(k).uri) } ?: data?.data?.let { uris.add(it) }
        if (resultCode == RESULT_OK && uris.isNotEmpty()) {
            val res = Roms.import(this, uris)
            val msg = buildString {
                if (res.added.isNotEmpty()) append("Added " + res.added.joinToString(", "))
                if (res.failed.isNotEmpty()) { if (isNotEmpty()) append(". "); append("Not an NES or Game Boy game: " + res.failed.joinToString(", ")) }
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    // ---- Screen and on-screen controller ----
    /**
     * Game picture plus controls, drawn as a handheld console: the picture sits behind a glass bezel in a
     * moulded shell, with a raised D-pad (or a thumb stick), domed A/B buttons that sink when pressed, rubber
     * Select/Start, function keys, a power light and a speaker grille. Portrait is an upright pocket console;
     * landscape is a wide one with grips. The "Minimal" shell keeps the earlier flat see-through controls.
     *
     * Touch areas are larger than the drawn buttons; a finger keeps its control while it moves, and can roll
     * between A and B. The D-pad and stick hold their direction a little past each zone edge, so a thumb
     * resting near a boundary doesn't flicker between directions.
     */
    inner class NesView(ctx: Context) : View(ctx) {
        @Volatile var buttons = 0
        /** A/B held on the turbo buttons: the thread presses and releases them rapidly. */
        @Volatile var turbo = 0
        var title = ""
        private var bmp = Bitmap.createBitmap(256, 240, Bitmap.Config.ARGB_8888)
        private val px = Paint().apply { isFilterBitmap = false }
        private val dst = RectF()
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Type.semibold }
        private val path = Path()
        private var dpX = 0f; private var dpY = 0f; private var dpR = 0f
        private var aX = 0f; private var aY = 0f; private var bX = 0f; private var bY = 0f; private var btnR = 0f
        private var taX = 0f; private var taY = 0f; private var tbX = 0f; private var tbY = 0f; private var tR = 0f
        private var abX = 0f; private var abY = 0f
        /** Combo button: hold A and B together, or (turbo) press both rapidly. */
        var comboTurbo = false
        /** Thumb stick instead of the D-pad: it appears where the thumb lands and follows it. */
        var stick = false
        /** Shell look, an index into [SHELLS]; [MINIMAL] is the flat see-through layout. */
        var shell = 0
        private val selR = RectF(); private val startR = RectF()
        private val bar = Array(4) { RectF() }          // Save, Load, Fast, Menu
        private val barLabel = arrayOf("Save", "Load", "Fast", "Menu")
        private val owner = HashMap<Int, Int>()          // pointer → 1 dpad, 2 A, 3 B, 4 select, 5 start, 7 turbo A, 8 turbo B, 9 A+B, 14 rotate
        private var land = false
        var scale = 1f
        private var comboHeld = false
        private val DIRS = intArrayOf(Pad.RIGHT, Pad.RIGHT or Pad.UP, Pad.UP, Pad.UP or Pad.LEFT, Pad.LEFT, Pad.LEFT or Pad.DOWN, Pad.DOWN, Pad.DOWN or Pad.RIGHT)
        /** Direction zone the D-pad or stick is in (0–7), or -1; kept for the hysteresis. */
        private var dirIdx = -1
        // Shell geometry
        private val bezel = RectF(); private var rotX = 0f; private var rotY = 0f; private var rotR = 0f
        private var ledX = 0f; private var ledY = 0f
        private var grilleX = 0f; private var grilleY = 0f
        private var brandY = 0f
        private var areaL = 0f; private var areaT = 0f; private var areaR = 0f; private var areaB = 0f   // where the stick may float
        private var bodyShader: android.graphics.Shader? = null
        // Button and knob light, built once per layout around (0, 0); drawn with the canvas moved to the button.
        private var domeBig: android.graphics.Shader? = null; private var domeSmall: android.graphics.Shader? = null
        private var handleShade: android.graphics.Shader? = null
        private var knobShade: android.graphics.Shader? = null; private var padShade: android.graphics.Shader? = null
        private var sheen: android.graphics.Shader? = null
        private var gripShade: android.graphics.Shader? = null
        // Stick: base centre (floats to the thumb) and knob offset, both eased home after release
        private var stX = 0f; private var stY = 0f; private var knX = 0f; private var knY = 0f; private var stickDown = false
        // Press animation: buttons sink at once and rise over ~70 ms; the D-pad tilts smoothly.
        private val press = FloatArray(7)           // A, B, TA, TB, combo, Select, Start
        private var tiltX = 0f; private var tiltY = 0f
        private var lastDraw = 0L
        private var rotLong = false
        private val rotHold = Runnable { if (owner.containsValue(14)) { rotLong = true; followPhone() } }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = layout(w, h)

        private val minimal get() = shell == MINIMAL
        private val pal get() = SHELLS[shell.coerceIn(0, SHELLS.size - 1)]

        fun layout(w: Int = width, h: Int = height) {
            if (w == 0 || h == 0) return
            land = w > h
            // NES pixels are a little wider than tall (8:7); Game Boy pixels are square.
            val aspect = if (scrW == 256) 256f * 8f / 7f / 240f else scrW.toFloat() / scrH
            val k = scale
            if (minimal) layoutMinimal(w, h, aspect, k) else if (land) layoutShellLand(w, h, aspect, k) else layoutShellPort(w, h, aspect, k)
            if (!stickDown) { stX = dpX; stY = dpY }
            if (!minimal) {
                val p = pal
                bodyShader = android.graphics.LinearGradient(0f, 0f, w * 0.25f, h.toFloat(), p.bodyTop, p.bodyBottom, android.graphics.Shader.TileMode.CLAMP)
                gripShade = android.graphics.LinearGradient(0f, h * 0.18f, 0f, h * 0.6f, 0x00000000, 0x30000000, android.graphics.Shader.TileMode.CLAMP)
                sheen = android.graphics.LinearGradient(0f, 0f, w * 0.6f, h * 0.35f, 0x22FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
                fun dome(r: Float) = android.graphics.RadialGradient(-r * 0.35f, -r * 0.45f, r * 1.5f, lighten(p.button, 0.28f), darken(p.button, 0.18f), android.graphics.Shader.TileMode.CLAMP)
                domeBig = dome(btnR); domeSmall = dome(tR)
                val kr = dpR * 0.48f
                knobShade = android.graphics.RadialGradient(-kr * 0.3f, -kr * 0.4f, kr * 1.4f, lighten(p.dpad, 0.30f), darken(p.dpad, 0.08f), android.graphics.Shader.TileMode.CLAMP)
                val hr = dpR * 0.36f * 0.78f
                handleShade = android.graphics.RadialGradient(-hr * 0.35f, -hr * 0.45f, hr * 1.5f, lighten(p.dpad, 0.38f), darken(p.dpad, 0.05f), android.graphics.Shader.TileMode.CLAMP)
                padShade = android.graphics.LinearGradient(0f, -dpR, 0f, dpR, lighten(p.dpad, 0.16f), darken(p.dpad, 0.10f), android.graphics.Shader.TileMode.CLAMP)
            }
            invalidate()
        }

        private fun layoutMinimal(w: Int, h: Int, aspect: Float, k: Float) {
            if (land) {
                val gh = h.toFloat(); var gw = gh * aspect
                var side = (w - gw) / 2
                if (side < Theme.dp(170)) { side = Theme.dp(170); gw = (w - 2 * side).coerceAtLeast(w * 0.5f) }
                val gh2 = minOf(gh, gw / aspect); dst.set((w - gw) / 2, (h - gh2) / 2, (w + gw) / 2, (h + gh2) / 2)
                // Bar: Save/Load at the top of the left column, Fast/Menu at the top of the right
                val bw = minOf(side * 0.42f, Theme.dp(84)); val bh = Theme.dp(38); val by = Theme.dp(18)
                bar[0].set(side / 2 - bw - Theme.dp(4), by, side / 2 - Theme.dp(4), by + bh); bar[1].set(side / 2 + Theme.dp(4), by, side / 2 + bw + Theme.dp(4), by + bh)
                bar[2].set(w - side / 2 - bw - Theme.dp(4), by, w - side / 2 - Theme.dp(4), by + bh); bar[3].set(w - side / 2 + Theme.dp(4), by, w - side / 2 + bw + Theme.dp(4), by + bh)
                dpR = minOf(side * 0.40f, h * 0.25f, Theme.dp(100)) * k; dpX = side / 2; dpY = h * 0.56f
                btnR = minOf(side * 0.16f, h * 0.10f, Theme.dp(46)) * k
                aX = w - side * 0.26f; aY = h * 0.50f; bX = w - side * 0.70f; bY = h * 0.60f
                tR = btnR * 0.64f; taX = aX; taY = aY - btnR * 1.85f; tbX = bX; tbY = bY - btnR * 1.85f
                abX = (aX + bX) / 2 + btnR * 0.35f; abY = bY + btnR * 1.75f
                val sw = minOf(side * 0.5f, Theme.dp(92)); val sh = Theme.dp(36); val sy = h - Theme.dp(20) - sh
                selR.set(side / 2 - sw / 2, sy, side / 2 + sw / 2, sy + sh); startR.set(w - side / 2 - sw / 2, sy, w - side / 2 + sw / 2, sy + sh)
                rotR = Theme.dp(15); rotX = side / 2; rotY = by + bh + Theme.dp(10) + rotR
                areaL = 0f; areaR = side; areaT = by + bh + Theme.dp(8); areaB = sy - Theme.dp(8)
            } else {
                val top = Theme.dp(30); val gw = w.toFloat(); val gh = gw / aspect
                dst.set(0f, top, gw, top + gh)
                val bh = Theme.dp(40); val by = dst.bottom + Theme.dp(12); val gap = Theme.dp(8)
                // The rotate button takes a small square at the end of the bar.
                rotR = bh / 2 - Theme.dp(2)
                val bw = (w - Theme.dp(32) - gap * 4 - rotR * 2) / 4f
                for (i in 0 until 4) { val x = Theme.dp(16) + i * (bw + gap); bar[i].set(x, by, x + bw, by + bh) }
                rotX = w - Theme.dp(16) - rotR; rotY = by + bh / 2
                val areaTop = by + bh + Theme.dp(8); val sh = Theme.dp(38)
                val areaBottom = h - Theme.dp(24) - sh - Theme.dp(14)
                val area = (areaBottom - areaTop).coerceAtLeast(Theme.dp(160))
                val cy = areaTop + area * 0.52f
                dpR = minOf(w * 0.18f, area * 0.38f, Theme.dp(92)) * k; dpX = Theme.dp(22) + dpR; dpY = cy
                btnR = minOf(w * 0.095f, area * 0.16f, Theme.dp(44)) * k
                aX = w - Theme.dp(22) - btnR; aY = cy - btnR * 0.35f; bX = aX - btnR * 2.2f; bY = cy + btnR * 0.55f
                tR = btnR * 0.64f; taX = aX; taY = aY - btnR * 1.9f; tbX = bX; tbY = bY - btnR * 1.9f
                abX = (aX + bX) / 2 + btnR * 0.35f; abY = bY + btnR * 1.7f
                val sw = Theme.dp(96); val sy = h - Theme.dp(24) - sh
                selR.set(w / 2f - sw - Theme.dp(8), sy, w / 2f - Theme.dp(8), sy + sh); startR.set(w / 2f + Theme.dp(8), sy, w / 2f + sw + Theme.dp(8), sy + sh)
                areaL = 0f; areaR = w * 0.5f; areaT = areaTop; areaB = areaBottom
            }
        }

        /** Upright pocket console: bezel and picture on top, brand line with the rotate key, function keys, controls. */
        private fun layoutShellPort(w: Int, h: Int, aspect: Float, k: Float) {
            val m = Theme.dp(14); val pad = Theme.dp(18); val cap = Theme.dp(24)
            val top = maxOf(Theme.dp(26), cutoutTop() + Theme.dp(6))
            var gw = w - 2 * m - 2 * pad; var gh = gw / aspect
            val maxH = h * 0.40f
            if (gh > maxH) { gh = maxH; gw = gh * aspect }
            val gx = (w - gw) / 2
            dst.set(gx, top + cap, gx + gw, top + cap + gh)
            bezel.set(m, top, w - m, dst.bottom + Theme.dp(20))
            // Power light at the left end of the caption strip.
            ledX = dst.left + Theme.dp(4); ledY = top + cap / 2
            // Brand line under the bezel; the rotate key sits at its right end.
            brandY = bezel.bottom + Theme.dp(30)
            rotR = Theme.dp(15); rotX = w - m - Theme.dp(6) - rotR; rotY = bezel.bottom + Theme.dp(24)
            // Function keys: four small rubber keys in a row.
            val fh = Theme.dp(28); val fy = bezel.bottom + Theme.dp(48); val gap = Theme.dp(10)
            val fw = minOf(Theme.dp(70), (w - 2 * m - 3 * gap) / 4f); val fx = (w - (4 * fw + 3 * gap)) / 2
            for (i in 0 until 4) { val x = fx + i * (fw + gap); bar[i].set(x, fy, x + fw, fy + fh) }
            // Select/Start: slim slanted rubber keys near the bottom, labels under them; speaker grille bottom right.
            val sw = Theme.dp(56); val sh = Theme.dp(17); val sy = h - Theme.dp(62)
            selR.set(w / 2f - sw - Theme.dp(10), sy, w / 2f - Theme.dp(10), sy + sh); startR.set(w / 2f + Theme.dp(10), sy, w / 2f + sw + Theme.dp(10), sy + sh)
            grilleX = w - Theme.dp(62); grilleY = h - Theme.dp(64)
            val areaTop = fy + fh + Theme.dp(12)
            val areaBottom = sy - Theme.dp(20)
            val area = (areaBottom - areaTop).coerceAtLeast(Theme.dp(160))
            val cy = areaTop + area * 0.50f
            dpR = minOf(w * 0.19f, area * 0.36f, Theme.dp(92)) * k; dpX = m + Theme.dp(14) + dpR; dpY = cy
            btnR = minOf(w * 0.094f, area * 0.15f, Theme.dp(44)) * k
            // A and B on a slant, like a classic pocket console: B lower left, A upper right.
            aX = w - m - Theme.dp(14) - btnR; aY = cy - btnR * 0.55f; bX = aX - btnR * 2.35f; bY = cy + btnR * 0.55f
            tR = btnR * 0.60f; taX = aX; taY = aY - btnR * 2.0f; tbX = bX; tbY = bY - btnR * 2.0f
            abX = (aX + bX) / 2 + btnR * 0.4f; abY = bY + btnR * 1.85f
            areaL = 0f; areaR = w * 0.5f; areaT = areaTop; areaB = areaBottom
        }

        /** Wide console with grips: picture in a bezel in the middle, controls on the grips. */
        private fun layoutShellLand(w: Int, h: Int, aspect: Float, k: Float) {
            val m = Theme.dp(8); val pad = Theme.dp(10)
            var gh = h - 2 * (m + pad); var gw = gh * aspect
            if ((w - gw) / 2 - pad < Theme.dp(170)) { gw = (w - 2 * (Theme.dp(170) + pad)).coerceAtLeast(w * 0.5f); gh = minOf(gh, gw / aspect); gw = gh * aspect }
            dst.set((w - gw) / 2, (h - gh) / 2, (w + gw) / 2, (h + gh) / 2)
            bezel.set(dst.left - pad, dst.top - pad, dst.right + pad, dst.bottom + pad)
            val side = bezel.left
            ledX = bezel.left + pad / 2; ledY = dst.top + Theme.dp(18)
            val bw = minOf(side * 0.36f, Theme.dp(64)); val bh = Theme.dp(26); val by = Theme.dp(16)
            bar[0].set(side / 2 - bw - Theme.dp(5), by, side / 2 - Theme.dp(5), by + bh); bar[1].set(side / 2 + Theme.dp(5), by, side / 2 + bw + Theme.dp(5), by + bh)
            bar[2].set(w - side / 2 - bw - Theme.dp(5), by, w - side / 2 - Theme.dp(5), by + bh); bar[3].set(w - side / 2 + Theme.dp(5), by, w - side / 2 + bw + Theme.dp(5), by + bh)
            dpR = minOf(side * 0.38f, h * 0.24f, Theme.dp(96)) * k; dpX = side / 2; dpY = h * 0.54f
            btnR = minOf(side * 0.15f, h * 0.095f, Theme.dp(42)) * k
            aX = w - side * 0.27f; aY = h * 0.48f; bX = w - side * 0.70f; bY = h * 0.60f
            tR = btnR * 0.60f; taX = aX; taY = aY - btnR * 1.95f; tbX = bX; tbY = bY - btnR * 1.95f
            abX = (aX + bX) / 2 + btnR * 0.35f; abY = bY + btnR * 1.8f
            val sw = minOf(side * 0.36f, Theme.dp(56)); val sh = Theme.dp(17); val sy = h - Theme.dp(40)
            selR.set(side / 2 - sw / 2, sy, side / 2 + sw / 2, sy + sh)
            rotR = Theme.dp(15); rotX = w - Theme.dp(12) - rotR; rotY = sy + sh / 2
            var sl = w - side / 2 - sw / 2
            if (sl + sw > rotX - rotR - Theme.dp(8)) sl = rotX - rotR - Theme.dp(8) - sw
            startR.set(sl, sy, sl + sw, sy + sh)
            grilleX = side * 0.5f; grilleY = -1000f      // no grille in landscape
            areaL = 0f; areaR = side; areaT = by + bh + Theme.dp(8); areaB = sy - Theme.dp(8)
        }

        @Suppress("DEPRECATION")
        private fun cutoutTop(): Float = if (Build.VERSION.SDK_INT >= 28) (rootWindowInsets?.displayCutout?.safeInsetTop ?: 0).toFloat() else 0f

        override fun onDraw(c: Canvas) {
            if (bmp.width != scrW || bmp.height != scrH) bmp = Bitmap.createBitmap(scrW, scrH, Bitmap.Config.ARGB_8888)
            synchronized(lock) { bmp.setPixels(pixels, 0, scrW, 0, 0, scrW, scrH) }
            val now = System.nanoTime(); val dt = if (lastDraw == 0L) 0.016f else ((now - lastDraw) / 1e9f).coerceIn(0f, 0.1f); lastDraw = now
            animate(dt)
            if (minimal) { c.drawBitmap(bmp, null, dst, px); drawMinimal(c); return }
            drawShell(c)
            c.drawBitmap(bmp, null, dst, px)
            drawGlass(c)
            drawControls(c)
            // Keep easing while something is still moving back (the game thread redraws anyway while it runs).
            if (moving()) postInvalidateOnAnimation()
        }

        private fun held(i: Int) = when (i) { 0 -> buttons and Pad.A != 0; 1 -> buttons and Pad.B != 0; 2 -> turbo and Pad.A != 0; 3 -> turbo and Pad.B != 0
            4 -> comboHeld; 5 -> buttons and Pad.SELECT != 0; else -> buttons and Pad.START != 0 }
        private fun animate(dt: Float) {
            for (i in press.indices) press[i] = if (held(i)) 1f else maxOf(0f, press[i] - dt / 0.07f)
            val tx = (if (buttons and Pad.RIGHT != 0) 1f else 0f) - (if (buttons and Pad.LEFT != 0) 1f else 0f)
            val ty = (if (buttons and Pad.DOWN != 0) 1f else 0f) - (if (buttons and Pad.UP != 0) 1f else 0f)
            val e = 1f - Math.exp(-dt * 38.0).toFloat()
            tiltX += (tx - tiltX) * e; tiltY += (ty - tiltY) * e
            if (!stickDown) {
                val s = 1f - Math.exp(-dt * 20.0).toFloat()
                knX -= knX * s; knY -= knY * s; stX += (dpX - stX) * s; stY += (dpY - stY) * s
            }
        }
        private fun moving() = press.any { it > 0f && it < 1f } || abs(tiltX) > 0.01f || abs(tiltY) > 0.01f || (!stickDown && (hypot(knX, knY) > 0.5f || hypot(stX - dpX, stY - dpY) > 0.5f))

        // ---- Shell drawing ----
        private fun drawShell(c: Canvas) {
            val p = pal; val w = width.toFloat(); val h = height.toFloat()
            ink.shader = bodyShader; c.drawRect(0f, 0f, w, h, ink); ink.shader = null
            ink.shader = sheen; c.drawRect(0f, 0f, w, h, ink); ink.shader = null
            if (land) {
                // Grips: the lower outer corners are shaped like handles.
                // Grips: the outer sides swell into handles that fade in from the top, with no hard edge.
                val side = bezel.left
                for (right in booleanArrayOf(false, true)) {
                    c.save(); if (right) c.scale(-1f, 1f, w / 2, h / 2)
                    path.reset(); path.moveTo(0f, h * 0.18f)
                    path.cubicTo(side * 0.75f, h * 0.24f, side * 0.98f, h * 0.55f, side * 0.86f, h)
                    path.lineTo(0f, h); path.close()
                    ink.shader = gripShade; c.drawPath(path, ink); ink.shader = null
                    c.restore()
                }
            } else {
                // Moulded ridge across the top, like the seam of a real shell.
                val ry = bezel.top - Theme.dp(10)
                if (ry > Theme.dp(4)) { line.strokeWidth = Theme.dp(1); line.color = 0x33000000; c.drawLine(Theme.dp(10), ry, w - Theme.dp(10), ry, line); line.color = 0x1FFFFFFF; c.drawLine(Theme.dp(10), ry + Theme.dp(1), w - Theme.dp(10), ry + Theme.dp(1), line) }
            }
            // Bezel: dark glass with a big rounded bottom-right corner; soft shadow under it.
            bezelPath(bezel, Theme.dp(12), Theme.dp(if (land) 26 else 42))
            c.save(); c.translate(0f, Theme.dp(2)); ink.color = 0x40000000; c.drawPath(path, ink); c.restore()
            ink.color = p.bezel; c.drawPath(path, ink)
            line.strokeWidth = Theme.dp(1); line.color = 0x18FFFFFF; c.drawPath(path, line)
            // Screen well around the picture
            ink.color = 0xFF050507.toInt(); c.drawRoundRect(dst.left - Theme.dp(3), dst.top - Theme.dp(3), dst.right + Theme.dp(3), dst.bottom + Theme.dp(3), Theme.dp(4), Theme.dp(4), ink)
            if (!land) {
                // Caption strip above the picture: two coloured stripes and the name.
                val cy = bezel.top + (dst.top - bezel.top) / 2
                txt.textSize = Theme.dp(9); txt.color = p.bezelText; txt.letterSpacing = 0.12f
                val label = "LIFE.OS  POCKET ARCADE"; val tw = txt.measureText(label)
                val f = txt.fontMetrics; c.drawText(label, dst.centerX(), cy - (f.ascent + f.descent) / 2, txt)
                line.strokeWidth = Theme.dp(1.6f)
                val sl = dst.left + Theme.dp(14)
                line.color = p.stripe1; c.drawLine(sl, cy - Theme.dp(2), dst.centerX() - tw / 2 - Theme.dp(8), cy - Theme.dp(2), line); c.drawLine(dst.centerX() + tw / 2 + Theme.dp(8), cy - Theme.dp(2), dst.right, cy - Theme.dp(2), line)
                line.color = p.stripe2; c.drawLine(sl, cy + Theme.dp(2), dst.centerX() - tw / 2 - Theme.dp(8), cy + Theme.dp(2), line); c.drawLine(dst.centerX() + tw / 2 + Theme.dp(8), cy + Theme.dp(2), dst.right, cy + Theme.dp(2), line)
                txt.letterSpacing = 0f
                // Brand under the bezel
                txt.textAlign = Paint.Align.LEFT; txt.textSize = Theme.dp(17); txt.color = p.label; txt.textSkewX = -0.22f
                c.drawText("LIFE.OS", bezel.left + Theme.dp(6), brandY, txt)
                val bw = txt.measureText("LIFE.OS")
                txt.textSize = Theme.dp(11); txt.textSkewX = -0.15f; txt.typeface = Type.medium
                c.drawText("pocket", bezel.left + Theme.dp(12) + bw, brandY, txt)
                txt.typeface = Type.semibold; txt.textSkewX = 0f; txt.textAlign = Paint.Align.CENTER
                drawGrille(c)
            }
            // Power light: lit while the game runs, dim while paused.
            val lit = !paused
            if (lit) { ink.color = (p.led and 0x00FFFFFF) or 0x40000000; c.drawCircle(ledX, ledY, Theme.dp(6), ink) }
            ink.color = if (lit) p.led else 0xFF3A1E22.toInt(); c.drawCircle(ledX, ledY, Theme.dp(2.6f), ink)
            // Wells: a shallow dish under the D-pad and a slanted one under A and B.
            ink.color = 0x1A000000
            c.drawCircle(dpX, dpY, dpR * 1.12f, ink)
            c.save(); c.rotate(-25f, (aX + bX) / 2, (aY + bY) / 2)
            val half = hypot(aX - bX, aY - bY) / 2 + btnR * 1.25f
            c.drawRoundRect((aX + bX) / 2 - half, (aY + bY) / 2 - btnR * 1.25f, (aX + bX) / 2 + half, (aY + bY) / 2 + btnR * 1.25f, btnR * 1.25f, btnR * 1.25f, ink)
            c.restore()
        }

        private fun bezelPath(r: RectF, rad: Float, big: Float) {
            path.reset()
            val radii = floatArrayOf(rad, rad, rad, rad, big, big, rad, rad)
            path.addRoundRect(r, radii, Path.Direction.CW)
        }

        private fun drawGlass(c: Canvas) {
            // A faint reflection across the glass, kept very light so the picture stays true.
            ink.color = 0x0CFFFFFF
            path.reset(); path.moveTo(dst.left, dst.top); path.lineTo(dst.left + dst.width() * 0.42f, dst.top); path.lineTo(dst.left, dst.top + dst.height() * 0.55f); path.close()
            c.drawPath(path, ink)
        }

        private fun drawGrille(c: Canvas) {
            if (grilleY < 0) return
            c.save(); c.rotate(-28f, grilleX, grilleY)
            line.strokeWidth = Theme.dp(4.5f)
            for (i in -2..3) {
                val x = grilleX + i * Theme.dp(10) - Theme.dp(5)
                line.color = 0x55000000; c.drawLine(x, grilleY - Theme.dp(20), x, grilleY + Theme.dp(20), line)
                line.color = 0x14FFFFFF; c.drawLine(x + Theme.dp(1.5f), grilleY - Theme.dp(19), x + Theme.dp(1.5f), grilleY + Theme.dp(21), line)
            }
            c.restore()
        }

        // ---- Controls ----
        private fun drawControls(c: Canvas) {
            val p = pal
            // Function keys
            for (i in 0 until 4) {
                val r = bar[i]; val lit = i == 2 && fast
                rubber(c, r, if (lit) p.button else p.rubber, 0f)
                txt.color = if (lit) p.buttonText else p.rubberText; txt.textSize = Theme.dp(11)
                val f = txt.fontMetrics; c.drawText(if (i == 2 && fast) "Fast ×3" else barLabel[i], r.centerX(), r.centerY() - (f.ascent + f.descent) / 2, txt)
            }
            // Rotate key: a small round key with a turn arrow.
            ink.color = 0x40000000; c.drawCircle(rotX, rotY + Theme.dp(1.5f), rotR, ink)
            ink.color = p.rubber; c.drawCircle(rotX, rotY, rotR, ink)
            rotateIcon(c, rotX, rotY, rotR * 0.52f, p.rubberText, orient != 0)
            if (stick) drawStick(c, p) else drawDpad(c, p)
            dome(c, tbX, tbY, tR, "TB", press[3], p.buttonText, tR * 0.58f)
            dome(c, taX, taY, tR, "TA", press[2], p.buttonText, tR * 0.58f)
            dome(c, bX, bY, btnR, "B", press[1], p.buttonText, btnR * 0.62f)
            dome(c, aX, aY, btnR, "A", press[0], p.buttonText, btnR * 0.62f)
            dome(c, abX, abY, tR, if (comboTurbo) "T·AB" else "A+B", press[4], p.buttonText, tR * (if (comboTurbo) 0.44f else 0.52f))
            // Select / Start: slanted rubber keys with the words moulded under them.
            slanted(c, selR, "SELECT", press[5], p); slanted(c, startR, "START", press[6], p)
        }

        private fun slanted(c: Canvas, r: RectF, l: String, down: Float, p: Shell) {
            c.save(); c.rotate(-25f, r.centerX(), r.centerY()); rubber(c, r, p.rubber, down); c.restore()
            txt.color = p.label; txt.textSize = Theme.dp(9.5f); txt.letterSpacing = 0.08f
            c.drawText(l, r.centerX(), r.bottom + Theme.dp(18), txt); txt.letterSpacing = 0f
        }

        /** A rubber key: a rounded slab with a shadow; [down] 0–1 sinks it. */
        private fun rubber(c: Canvas, r: RectF, col: Int, down: Float) {
            val rad = r.height() / 2; val drop = Theme.dp(2.2f) * (1 - down)
            ink.color = 0x4D000000; c.drawRoundRect(r.left, r.top + Theme.dp(2.2f), r.right, r.bottom + Theme.dp(2.2f), rad, rad, ink)
            c.save(); c.translate(0f, Theme.dp(2.2f) - drop)
            ink.color = col; c.drawRoundRect(r, rad, rad, ink)
            ink.color = 0x1FFFFFFF; c.drawRoundRect(r.left + rad * 0.5f, r.top + Theme.dp(1.5f), r.right - rad * 0.5f, r.top + Theme.dp(3f), Theme.dp(1), Theme.dp(1), ink)
            c.restore()
        }

        /** A domed round button: shadow, body, top light; [down] 0–1 pushes it in. */
        private fun dome(c: Canvas, x: Float, y: Float, r: Float, label: String, down: Float, fg: Int, size: Float) {
            val depth = r * 0.12f; val cy = y + depth * down
            ink.color = 0x59000000; c.drawCircle(x, y + depth, r * 1.02f, ink)
            c.save(); c.translate(x, cy)
            shade.shader = if (r == btnR) domeBig else domeSmall; c.drawCircle(0f, 0f, r, shade); shade.shader = null
            if (down > 0f) { ink.color = ((down * 0x2E).toInt() shl 24); c.drawCircle(0f, 0f, r, ink) }
            line.strokeWidth = Theme.dp(1); line.color = 0x26000000; c.drawCircle(0f, 0f, r - Theme.dp(0.5f), line)
            txt.color = fg; txt.textSize = size
            val f = txt.fontMetrics; c.drawText(label, 0f, -(f.ascent + f.descent) / 2, txt)
            c.restore()
        }

        private fun drawDpad(c: Canvas, p: Shell) {
            val arm = dpR * 0.36f; val rr = arm * 0.35f
            fun cross(cx: Float, cy: Float) {
                path.reset()
                path.addRoundRect(cx - dpR, cy - arm, cx + dpR, cy + arm, rr, rr, Path.Direction.CW)
                path.addRoundRect(cx - arm, cy - dpR, cx + arm, cy + dpR, rr, rr, Path.Direction.CW)
                path.fillType = Path.FillType.WINDING
            }
            // Shadow, then the cross tilted toward the pressed direction.
            cross(dpX, dpY + Theme.dp(3.5f)); ink.color = 0x66000000; c.drawPath(path, ink)
            val ox = tiltX * Theme.dp(1.8f); val oy = tiltY * Theme.dp(1.8f) + Theme.dp(1.2f) * (abs(tiltX) + abs(tiltY)).coerceAtMost(1f)
            cross(0f, 0f)
            c.save(); c.translate(dpX + ox, dpY + oy); shade.shader = padShade; c.drawPath(path, shade); shade.shader = null; c.restore()
            val cx = dpX + ox; val cy = dpY + oy
            // Pressed arms darken
            ink.color = 0x33000000
            if (buttons and Pad.UP != 0) c.drawRoundRect(cx - arm, cy - dpR, cx + arm, cy - arm, rr, rr, ink)
            if (buttons and Pad.DOWN != 0) c.drawRoundRect(cx - arm, cy + arm, cx + arm, cy + dpR, rr, rr, ink)
            if (buttons and Pad.LEFT != 0) c.drawRoundRect(cx - dpR, cy - arm, cx - arm, cy + arm, rr, rr, ink)
            if (buttons and Pad.RIGHT != 0) c.drawRoundRect(cx + arm, cy - arm, cx + dpR, cy + arm, rr, rr, ink)
            // Moulded arrows
            for (k in 0..3) {
                val bit = intArrayOf(Pad.RIGHT, Pad.UP, Pad.LEFT, Pad.DOWN)[k]
                ink.color = if (buttons and bit != 0) p.button else 0x40FFFFFF
                val a = k * Math.PI / 2; tri(c, (cx + Math.cos(a) * dpR * 0.78f).toFloat(), (cy - Math.sin(a) * dpR * 0.78f).toFloat(), arm * 0.26f, a)
            }
            line.strokeWidth = Theme.dp(1); line.color = 0x1AFFFFFF
            c.drawLine(cx - dpR + rr, cy - arm + Theme.dp(1), cx - arm, cy - arm + Theme.dp(1), line)
            c.drawLine(cx - arm + Theme.dp(1), cy - dpR + rr, cx - arm + Theme.dp(1), cy - arm, line)
            drawHandle(c, p, cx, cy, arm)
        }

        /**
         * The handle in the middle of the D-pad: a socket, a short stem that leans the way it is pulled, and a
         * domed grippy cap that glides back to the centre when let go.
         */
        private fun drawHandle(c: Canvas, p: Shell, cx: Float, cy: Float, arm: Float) {
            val kr = arm * 0.78f; val kx = cx + knX; val ky = cy + knY
            val pull = (hypot(knX, knY) / (dpR * 0.58f)).coerceIn(0f, 1f)
            // Socket
            ink.color = 0x4D000000; c.drawCircle(cx, cy, arm * 0.62f, ink)
            ink.color = 0x1AFFFFFF; c.drawCircle(cx, cy + Theme.dp(1), arm * 0.50f, ink)
            ink.color = 0x40000000; c.drawCircle(cx, cy, arm * 0.48f, ink)
            // Stem: thicker near the socket, drawn as a dark line from the centre to the cap
            if (pull > 0.02f) {
                line.strokeWidth = arm * 0.55f; line.color = darken(p.dpad, 0.45f)
                c.drawLine(cx, cy, kx, ky, line)
            }
            // Cap shadow falls further the more it leans
            ink.color = 0x66000000; c.drawCircle(kx + knX * 0.08f, ky + Theme.dp(3f) + knY * 0.08f, kr * 1.02f, ink)
            c.save(); c.translate(kx, ky)
            shade.shader = handleShade; c.drawCircle(0f, 0f, kr, shade); shade.shader = null
            // Grip: a concave top ring and fine ridges around the rim
            line.strokeWidth = Theme.dp(1.2f); line.color = 0x33000000; c.drawCircle(0f, 0f, kr * 0.62f, line)
            line.color = 0x1FFFFFFF; c.drawCircle(-Theme.dp(0.6f), -Theme.dp(0.8f), kr * 0.62f, line)
            line.strokeWidth = Theme.dp(1); line.color = 0x26000000
            for (i in 0 until 16) {
                val a = i * Math.PI / 8; val ca = Math.cos(a).toFloat(); val sa = Math.sin(a).toFloat()
                c.drawLine(ca * kr * 0.80f, sa * kr * 0.80f, ca * kr * 0.95f, sa * kr * 0.95f, line)
            }
            // A small accent dot lights while it is steering
            if (dirIdx >= 0) { ink.color = p.button; c.drawCircle(0f, 0f, kr * 0.16f, ink) }
            c.restore()
        }

        private fun drawStick(c: Canvas, p: Shell) {
            // Base: a recessed ring with direction marks; knob: a domed cap with a grippy rim.
            ink.color = 0x40000000; c.drawCircle(stX, stY + Theme.dp(2), dpR, ink)
            ink.color = darken(p.dpad, 0.25f); c.drawCircle(stX, stY, dpR, ink)
            line.strokeWidth = Theme.dp(1); line.color = 0x1FFFFFFF; c.drawCircle(stX, stY, dpR * 0.96f, line)
            for (k in 0 until 8) {
                val a = k * Math.PI / 4; val lit = dirIdx >= 0 && (dirIdx == k)
                ink.color = if (lit) p.button else 0x33FFFFFF
                c.drawCircle((stX + Math.cos(a) * dpR * 0.84f).toFloat(), (stY - Math.sin(a) * dpR * 0.84f).toFloat(), Theme.dp(if (k % 2 == 0) 2.6f else 1.8f), ink)
            }
            val kr = dpR * 0.48f; val kx = stX + knX; val ky = stY + knY
            ink.color = 0x59000000; c.drawCircle(kx, ky + Theme.dp(4), kr, ink)
            c.save(); c.translate(kx, ky); shade.shader = knobShade; c.drawCircle(0f, 0f, kr, shade); shade.shader = null; c.restore()
            line.strokeWidth = Theme.dp(2); line.color = 0x26000000; c.drawCircle(kx, ky, kr * 0.72f, line)
        }

        /** Turn-arrow icon; a dot shows the turn is held (not following the phone). */
        private fun rotateIcon(c: Canvas, x: Float, y: Float, r: Float, col: Int, held: Boolean) {
            line.strokeWidth = Theme.dp(1.8f); line.color = col
            val o = RectF(x - r, y - r, x + r, y + r)
            c.drawArc(o, -60f, 280f, false, line)
            val a = Math.toRadians(-60.0)
            val hx = (x + Math.cos(a) * r).toFloat(); val hy = (y + Math.sin(a) * r).toFloat()
            ink.color = col
            path.reset(); path.moveTo(hx + r * 0.45f, hy - r * 0.05f); path.lineTo(hx - r * 0.15f, hy - r * 0.5f); path.lineTo(hx - r * 0.12f, hy + r * 0.35f); path.close()
            c.drawPath(path, ink)
            if (held) { ink.color = pal.button; c.drawCircle(x, y, r * 0.28f, ink) }
        }

        private fun lighten(c: Int, f: Float): Int { val a = c ushr 24; val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            return (a shl 24) or ((r + (255 - r) * f).toInt() shl 16) or ((g + (255 - g) * f).toInt() shl 8) or (b + (255 - b) * f).toInt() }
        private fun darken(c: Int, f: Float): Int { val a = c ushr 24; val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            return (a shl 24) or ((r * (1 - f)).toInt() shl 16) or ((g * (1 - f)).toInt() shl 8) or (b * (1 - f)).toInt() }

        // ---- Minimal (flat see-through) controls, as before ----
        private fun drawMinimal(c: Canvas) {
            val idle = 0x33FFFFFF; val on = 0x99FFFFFF.toInt(); val label = 0xDDFFFFFF.toInt(); val dark = 0xFF14152A.toInt()
            for (i in 0 until 4) {
                val r = bar[i]; val lit = i == 2 && fast
                ink.color = if (lit) on else 0x26FFFFFF; c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink)
                txt.color = if (lit) dark else label; txt.textSize = Theme.dp(14)
                val f = txt.fontMetrics; c.drawText(if (i == 2) (if (fast) "Fast ×3" else "Fast") else barLabel[i], r.centerX(), r.centerY() - (f.ascent + f.descent) / 2, txt)
            }
            ink.color = 0x26FFFFFF; c.drawCircle(rotX, rotY, rotR, ink)
            rotateIcon(c, rotX, rotY, rotR * 0.52f, label, orient != 0)
            if (stick) { drawStickMinimal(c, idle, on); } else {
                val arm = dpR * 0.37f; val rr = arm * 0.45f
                ink.color = idle
                c.drawRoundRect(dpX - dpR, dpY - arm, dpX + dpR, dpY + arm, rr, rr, ink); c.drawRoundRect(dpX - arm, dpY - dpR, dpX + arm, dpY + dpR, rr, rr, ink)
                ink.color = on
                if (buttons and Pad.UP != 0) c.drawRoundRect(dpX - arm, dpY - dpR, dpX + arm, dpY - arm * 0.6f, rr, rr, ink)
                if (buttons and Pad.DOWN != 0) c.drawRoundRect(dpX - arm, dpY + arm * 0.6f, dpX + arm, dpY + dpR, rr, rr, ink)
                if (buttons and Pad.LEFT != 0) c.drawRoundRect(dpX - dpR, dpY - arm, dpX - arm * 0.6f, dpY + arm, rr, rr, ink)
                if (buttons and Pad.RIGHT != 0) c.drawRoundRect(dpX + arm * 0.6f, dpY - arm, dpX + dpR, dpY + arm, rr, rr, ink)
                // Diagonals: the corner between two pressed arms lights up; small marks show the diagonals are there.
                for (q in 0..3) {
                    val sx = if (q == 0 || q == 3) 1 else -1; val sy = if (q < 2) -1 else 1
                    val hb = if (sx > 0) Pad.RIGHT else Pad.LEFT; val vb = if (sy < 0) Pad.UP else Pad.DOWN
                    val both = buttons and hb != 0 && buttons and vb != 0
                    val cx = dpX + sx * arm * 1.55f; val cy = dpY + sy * arm * 1.55f
                    ink.color = if (both) on else 0x1FFFFFFF
                    c.drawCircle(cx, cy, arm * (if (both) 0.62f else 0.30f), ink)
                }
                for (k in 0..3) {
                    val bit = intArrayOf(Pad.RIGHT, Pad.UP, Pad.LEFT, Pad.DOWN)[k]
                    ink.color = if (buttons and bit != 0) dark else 0x99FFFFFF.toInt()
                    val a = k * Math.PI / 2; tri(c, (dpX + Math.cos(a) * dpR * 0.68f).toFloat(), (dpY - Math.sin(a) * dpR * 0.68f).toFloat(), arm * 0.40f, a)
                }
            }
            fun round(x: Float, y: Float, r: Float, l: String, pressed: Boolean, size: Float) {
                ink.color = if (pressed) on else idle; c.drawCircle(x, y, r, ink)
                txt.color = if (pressed) dark else label; txt.textSize = size
                val f = txt.fontMetrics; c.drawText(l, x, y - (f.ascent + f.descent) / 2, txt)
            }
            round(tbX, tbY, tR, "TB", turbo and Pad.B != 0, tR * 0.62f); round(taX, taY, tR, "TA", turbo and Pad.A != 0, tR * 0.62f)
            round(bX, bY, btnR, "B", buttons and Pad.B != 0, btnR * 0.72f); round(aX, aY, btnR, "A", buttons and Pad.A != 0, btnR * 0.72f)
            round(abX, abY, tR, if (comboTurbo) "T·AB" else "A+B", comboHeld, tR * (if (comboTurbo) 0.46f else 0.56f))
            fun pill(r: RectF, l: String, pressed: Boolean) {
                ink.color = if (pressed) on else idle; c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink)
                txt.color = if (pressed) dark else label; txt.textSize = Theme.dp(13)
                val f = txt.fontMetrics; c.drawText(l, r.centerX(), r.centerY() - (f.ascent + f.descent) / 2, txt)
            }
            pill(selR, "SELECT", buttons and Pad.SELECT != 0); pill(startR, "START", buttons and Pad.START != 0)
            if (moving()) postInvalidateOnAnimation()
        }
        private fun drawStickMinimal(c: Canvas, idle: Int, on: Int) {
            ink.color = 0x1FFFFFFF; c.drawCircle(stX, stY, dpR, ink)
            ink.color = if (dirIdx >= 0) on else idle; c.drawCircle(stX + knX, stY + knY, dpR * 0.46f, ink)
        }

        private fun tri(c: Canvas, x: Float, y: Float, s: Float, ang: Double) {
            path.reset()
            val ca = Math.cos(ang).toFloat(); val sa = -Math.sin(ang).toFloat()
            path.moveTo(x + ca * s, y + sa * s); path.lineTo(x - ca * s * 0.6f - sa * s, y - sa * s * 0.6f + ca * s); path.lineTo(x - ca * s * 0.6f + sa * s, y - sa * s * 0.6f - ca * s); path.close()
            c.drawPath(path, ink)
        }

        // ---- Touch ----
        private fun near(x: Float, y: Float, cx: Float, cy: Float, r: Float) = hypot(x - cx, y - cy) < r
        private fun target(x: Float, y: Float): Int {
            for (i in 0 until 4) { val r = RectF(bar[i]); r.inset(-Theme.dp(4), -Theme.dp(8)); if (r.contains(x, y)) return 10 + i }
            if (near(x, y, rotX, rotY, rotR + Theme.dp(8))) return 14
            val rr = RectF(selR); rr.inset(-Theme.dp(10), -Theme.dp(14)); if (rr.contains(x, y)) return 4
            rr.set(startR); rr.inset(-Theme.dp(10), -Theme.dp(14)); if (rr.contains(x, y)) return 5
            // Nearest action button, with generous reach
            val cands = listOf(Triple(2, hypot(x - aX, y - aY), btnR * 1.5f), Triple(3, hypot(x - bX, y - bY), btnR * 1.5f), Triple(7, hypot(x - taX, y - taY), tR * 1.5f),
                Triple(8, hypot(x - tbX, y - tbY), tR * 1.5f), Triple(9, hypot(x - abX, y - abY), tR * 1.5f))
            cands.filter { it.second < it.third }.minByOrNull { it.second / it.third }?.let { return it.first }
            // The D-pad takes anything on its side near it; the stick takes its whole side of the controls.
            if (near(x, y, dpX, dpY, dpR * 1.6f)) return 1
            if (stick && x >= areaL && x <= areaR && y >= areaT && y <= areaB) return 1
            return 0
        }
        /**
         * Eight equal 45° zones (straight and diagonal equally easy), with hysteresis: once in a zone, the thumb
         * stays in it until it is [HOLD] degrees past the edge, and leaves the dead centre a little later than it entered.
         */
        private fun dir8(dx: Float, dy: Float, dead: Float): Int {
            val d = hypot(dx, dy)
            if (d < (if (dirIdx >= 0) dead * 0.75f else dead)) { dirIdx = -1; return 0 }
            val a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).let { if (it < 0) it + 360 else it }
            if (dirIdx >= 0) {
                val diff = abs(((a - dirIdx * 45.0 + 540.0) % 360.0) - 180.0)
                if (diff <= 22.5 + HOLD) return DIRS[dirIdx]
            }
            dirIdx = ((a + 22.5) / 45.0).toInt() % 8
            return DIRS[dirIdx]
        }
        private fun dpad(x: Float, y: Float): Int {
            if (!stick) {
                // The handle in the middle of the D-pad follows the thumb (up to near the arm ends), so pushing
                // anywhere on the pad, or grabbing the handle and dragging it, steers the same way.
                val dx = x - dpX; val dy = y - dpY; val d = hypot(dx, dy); val lim = dpR * 0.58f
                stickDown = true
                if (d > lim) { knX = dx / d * lim; knY = dy / d * lim } else { knX = dx; knY = dy }
                return dir8(dx, dy, dpR * 0.14f)
            }
            // Stick: the knob follows the thumb up to the rim; the base follows if the thumb goes far past it.
            var dx = x - stX; var dy = y - stY; val d = hypot(dx, dy); val lim = dpR * 0.62f
            if (d > dpR * 1.35f) { val pull = (d - dpR * 1.35f) / d; stX += dx * pull; stY += dy * pull; dx = x - stX; dy = y - stY }
            val dd = hypot(dx, dy)
            if (dd > lim) { knX = dx / dd * lim; knY = dy / dd * lim } else { knX = dx; knY = dy }
            return dir8(dx, dy, dpR * 0.24f)
        }
        private fun recompute(e: MotionEvent) {
            var b = 0; var t = 0; var combo = false; var dpadOwned = false
            for (i in 0 until e.pointerCount) {
                if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && i == e.actionIndex) continue
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) continue
                var o = owner[e.getPointerId(i)] ?: continue
                val x = e.getX(i); val y = e.getY(i)
                if (o == 2 || o == 3) {
                    val da = hypot(x - aX, y - aY); val db = hypot(x - bX, y - bY)
                    if (da < btnR * 1.5f && db < btnR * 1.5f && abs(da - db) < btnR * 0.55f) { b = b or Pad.A or Pad.B; continue }
                    if (da < btnR * 1.8f || db < btnR * 1.8f) o = if (da < db) 2 else 3
                }
                when (o) { 1 -> { dpadOwned = true; b = b or dpad(x, y) }; 2 -> b = b or Pad.A; 3 -> b = b or Pad.B; 4 -> b = b or Pad.SELECT; 5 -> b = b or Pad.START; 7 -> t = t or Pad.A; 8 -> t = t or Pad.B
                    9 -> { combo = true; if (comboTurbo) t = t or Pad.A or Pad.B else b = b or Pad.A or Pad.B } }
            }
            if (!dpadOwned) { dirIdx = -1; stickDown = false }
            if (combo != comboHeld) { comboHeld = combo; invalidate() }
            val dirs = Pad.UP or Pad.DOWN or Pad.LEFT or Pad.RIGHT
            val newPress = (b and buttons.inv() and dirs.inv()) != 0 || (t and turbo.inv()) != 0
            // D-pad: a light tick when the direction changes to a new one, not on every wobble.
            val newDir = (b and dirs) != 0 && (b and dirs) != (buttons and dirs)
            if (newPress) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            else if (newDir) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (b != buttons || t != turbo) { buttons = b; turbo = t; invalidate() }
            if (stick) invalidate()
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val i = e.actionIndex; val x = e.getX(i); val y = e.getY(i); val tg = target(x, y)
                    when (tg) {
                        10 -> { performHapticFeedback(HapticFeedbackConstants.CONFIRM); quick = 1; return true }
                        11 -> { performHapticFeedback(HapticFeedbackConstants.CONFIRM); quick = 2; return true }
                        12 -> { setFast(!fast); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate(); return true }
                        13 -> { openMenu(); return true }
                        14 -> { owner[e.getPointerId(i)] = 14; rotLong = false; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); postDelayed(rotHold, 600); return true }
                    }
                    if (tg == 1 && stick && !owner.containsValue(1)) {
                        // The stick's base appears under the thumb (kept inside its area).
                        stickDown = true
                        val r = dpR
                        stX = x.coerceIn(areaL + r, maxOf(areaL + r, areaR - r)); stY = y.coerceIn(areaT + r * 0.6f, maxOf(areaT + r * 0.6f, areaB - r * 0.6f))
                        knX = x - stX; knY = y - stY
                    }
                    if (tg != 0) owner[e.getPointerId(i)] = tg
                }
                MotionEvent.ACTION_POINTER_UP -> { val id = e.getPointerId(e.actionIndex); if (owner[id] == 14) rotateUp(); recompute(e); owner.remove(id); return true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (owner[e.getPointerId(e.actionIndex)] == 14 && e.actionMasked == MotionEvent.ACTION_UP) rotateUp() else removeCallbacks(rotHold)
                    owner.clear(); buttons = 0; turbo = 0; comboHeld = false; dirIdx = -1; stickDown = false; invalidate(); return true
                }
            }
            recompute(e)
            return true
        }
        private fun rotateUp() { removeCallbacks(rotHold); if (!rotLong) rotate(); rotLong = false }
    }
}

/** Colours of one console shell. */
class Shell(
    val name: String, val bodyTop: Int, val bodyBottom: Int, val bezel: Int, val bezelText: Int,
    val button: Int, val buttonText: Int, val dpad: Int, val rubber: Int, val rubberText: Int,
    val label: Int, val stripe1: Int, val stripe2: Int, val led: Int,
)
