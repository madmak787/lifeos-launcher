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
        item("Fast forward: " + if (fast) "on" else "off") { fast = !fast; view.invalidate(); closeMenu() }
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
     * Game picture plus controls. Portrait: picture on top, then a bar (Save, Load, Fast, Menu), then D-pad on the
     * left and A/B with Turbo above them on the right, Select/Start centred below. Landscape: picture full height
     * in the middle, controls in the side columns. Touch areas are larger than the drawn buttons; a finger keeps
     * its control while it moves, and can roll between A and B.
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
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Type.semibold }
        private val path = Path()
        private var dpX = 0f; private var dpY = 0f; private var dpR = 0f
        private var aX = 0f; private var aY = 0f; private var bX = 0f; private var bY = 0f; private var btnR = 0f
        private var taX = 0f; private var taY = 0f; private var tbX = 0f; private var tbY = 0f; private var tR = 0f
        private var abX = 0f; private var abY = 0f
        /** Combo button: hold A and B together, or (turbo) press both rapidly. */
        var comboTurbo = false
        private val selR = RectF(); private val startR = RectF()
        private val bar = Array(4) { RectF() }          // Save, Load, Fast, Menu
        private val barLabel = arrayOf("Save", "Load", "Fast", "Menu")
        private val owner = HashMap<Int, Int>()          // pointer → 1 dpad, 2 A, 3 B, 4 select, 5 start, 7 turbo A, 8 turbo B, 9 A+B
        private var land = false
        var scale = 1f
        private var comboHeld = false
        private val DIRS = intArrayOf(Pad.RIGHT, Pad.RIGHT or Pad.UP, Pad.UP, Pad.UP or Pad.LEFT, Pad.LEFT, Pad.LEFT or Pad.DOWN, Pad.DOWN, Pad.DOWN or Pad.RIGHT)

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = layout(w, h)

        fun layout(w: Int = width, h: Int = height) {
            if (w == 0 || h == 0) return
            land = w > h
            // NES pixels are a little wider than tall (8:7); Game Boy pixels are square.
            val aspect = if (scrW == 256) 256f * 8f / 7f / 240f else scrW.toFloat() / scrH
            val k = scale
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
            } else {
                val top = Theme.dp(30); val gw = w.toFloat(); val gh = gw / aspect
                dst.set(0f, top, gw, top + gh)
                val bh = Theme.dp(40); val by = dst.bottom + Theme.dp(12); val gap = Theme.dp(8); val bw = (w - Theme.dp(32) - gap * 3) / 4f
                for (i in 0 until 4) { val x = Theme.dp(16) + i * (bw + gap); bar[i].set(x, by, x + bw, by + bh) }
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
            }
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            if (bmp.width != scrW || bmp.height != scrH) bmp = Bitmap.createBitmap(scrW, scrH, Bitmap.Config.ARGB_8888)
            synchronized(lock) { bmp.setPixels(pixels, 0, scrW, 0, 0, scrW, scrH) }
            c.drawBitmap(bmp, null, dst, px)
            val idle = 0x33FFFFFF; val on = 0x99FFFFFF.toInt(); val label = 0xDDFFFFFF.toInt(); val dark = 0xFF14152A.toInt()
            // Bar
            for (i in 0 until 4) {
                val r = bar[i]; val lit = i == 2 && fast
                ink.color = if (lit) on else 0x26FFFFFF; c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink)
                txt.color = if (lit) dark else label; txt.textSize = Theme.dp(14)
                val f = txt.fontMetrics; c.drawText(if (i == 2) (if (fast) "Fast ×3" else "Fast") else barLabel[i], r.centerX(), r.centerY() - (f.ascent + f.descent) / 2, txt)
            }
            // D-pad: a rounded cross with arrows; pressed arms light up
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
        }
        private fun tri(c: Canvas, x: Float, y: Float, s: Float, ang: Double) {
            path.reset()
            val ca = Math.cos(ang).toFloat(); val sa = -Math.sin(ang).toFloat()
            path.moveTo(x + ca * s, y + sa * s); path.lineTo(x - ca * s * 0.6f - sa * s, y - sa * s * 0.6f + ca * s); path.lineTo(x - ca * s * 0.6f + sa * s, y - sa * s * 0.6f - ca * s); path.close()
            c.drawPath(path, ink)
        }

        private fun near(x: Float, y: Float, cx: Float, cy: Float, r: Float) = hypot(x - cx, y - cy) < r
        private fun target(x: Float, y: Float): Int {
            for (i in 0 until 4) { val r = RectF(bar[i]); r.inset(-Theme.dp(4), -Theme.dp(8)); if (r.contains(x, y)) return 10 + i }
            val rr = RectF(selR); rr.inset(-Theme.dp(10), -Theme.dp(12)); if (rr.contains(x, y)) return 4
            rr.set(startR); rr.inset(-Theme.dp(10), -Theme.dp(12)); if (rr.contains(x, y)) return 5
            // Nearest action button, with generous reach
            val cands = listOf(Triple(2, hypot(x - aX, y - aY), btnR * 1.5f), Triple(3, hypot(x - bX, y - bY), btnR * 1.5f), Triple(7, hypot(x - taX, y - taY), tR * 1.5f),
                Triple(8, hypot(x - tbX, y - tbY), tR * 1.5f), Triple(9, hypot(x - abX, y - abY), tR * 1.5f))
            cands.filter { it.second < it.third }.minByOrNull { it.second / it.third }?.let { return it.first }
            // The D-pad takes anything on its side near it
            if (near(x, y, dpX, dpY, dpR * 1.6f)) return 1
            return 0
        }
        private fun dpad(x: Float, y: Float): Int {
            val dx = x - dpX; val dy = y - dpY
            if (hypot(dx, dy) < dpR * 0.14f) return 0
            // Eight equal 45° zones: straight and diagonal directions are equally easy to hit.
            val a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).let { if (it < 0) it + 360 else it }
            return DIRS[((a + 22.5) / 45.0).toInt() % 8]
        }
        private fun recompute(e: MotionEvent) {
            var b = 0; var t = 0; var combo = false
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
                when (o) { 1 -> b = b or dpad(x, y); 2 -> b = b or Pad.A; 3 -> b = b or Pad.B; 4 -> b = b or Pad.SELECT; 5 -> b = b or Pad.START; 7 -> t = t or Pad.A; 8 -> t = t or Pad.B
                    9 -> { combo = true; if (comboTurbo) t = t or Pad.A or Pad.B else b = b or Pad.A or Pad.B } }
            }
            if (combo != comboHeld) { comboHeld = combo; invalidate() }
            if ((b and buttons.inv()) != 0 || (t and turbo.inv()) != 0) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (b != buttons || t != turbo) { buttons = b; turbo = t; invalidate() }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val i = e.actionIndex; val tg = target(e.getX(i), e.getY(i))
                    when (tg) {
                        10 -> { performHapticFeedback(HapticFeedbackConstants.CONFIRM); quick = 1; return true }
                        11 -> { performHapticFeedback(HapticFeedbackConstants.CONFIRM); quick = 2; return true }
                        12 -> { fast = !fast; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate(); return true }
                        13 -> { openMenu(); return true }
                    }
                    if (tg != 0) owner[e.getPointerId(i)] = tg
                }
                MotionEvent.ACTION_POINTER_UP -> { recompute(e); owner.remove(e.getPointerId(e.actionIndex)); return true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { owner.clear(); buttons = 0; turbo = 0; comboHeld = false; invalidate(); return true }
            }
            recompute(e)
            return true
        }
    }
}
