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
import me.khanamir.lifeos.nes.Nes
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

    private var nes: Nes? = null
    private var rom: Rom? = null
    private lateinit var view: NesView
    private lateinit var root: FrameLayout
    private var menu: View? = null
    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var fast = false
    @Volatile private var sound = true
    @Volatile private var keyButtons = 0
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
            val n = Nes(Roms.bytes(this, r))
            if (n.hasBattery) Roms.sav(this, r).takeIf { it.exists() }?.readBytes()?.let { b -> System.arraycopy(b, 0, n.sram(), 0, minOf(b.size, n.sram().size)) }
            val res = Roms.resume(this, r)
            if (res.exists()) try { n.loadState(res.readBytes()); Toast.makeText(this, "Back where you left off · Menu → Restart to start over", Toast.LENGTH_SHORT).show() } catch (e: Exception) { res.delete() }
            n.apu.sink = { s -> if (audioN < audio.size) audio[audioN++] = (s * 26000f).toInt().coerceIn(-32768, 32767).toShort() }
            nes = n
            view.title = r.title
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
                n.pad1.buttons = view.buttons or keyButtons
                audioN = 0
                val frames = if (fast) 3 else 1
                try { repeat(frames) { n.runFrame() } } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("nes", e); running = false; break }
                synchronized(lock) { System.arraycopy(n.ppu.screen, 0, pixels, 0, pixels.size) }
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
        try { if (n.hasBattery) Roms.sav(this, r).writeBytes(n.sram()) } catch (_: Exception) {}
        try { Roms.resume(this, r).writeBytes(n.saveState()) } catch (_: Exception) {}
    }

    override fun onResume() { super.onResume(); if (intent?.action != ACTION_IMPORT) { immersive(); if (menu == null) paused = false; start() } }
    override fun onPause() { super.onPause(); stop(); persist() }
    override fun onDestroy() { super.onDestroy(); stop(); track?.release(); track = null }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); view.requestLayout(); view.invalidate() }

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
        fun item(t: String, act: () -> Unit) = card.addView(TextView(this).apply {
            Theme.style(this, 0xFFFFFFFF.toInt(), 16f, Type.medium); text = t; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0)
            background = roundBg(0xFF2A2C47.toInt(), 14f); setOnClickListener { act() }
        }, LinearLayout.LayoutParams(-1, Theme.dpi(46)).apply { bottomMargin = Theme.dpi(6) })
        item("Resume") { closeMenu() }
        item("Save state") { nes?.let { try { Roms.state(this, r).writeBytes(it.saveState()); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(this, "Couldn't save", Toast.LENGTH_SHORT).show() } }; closeMenu() }
        if (Roms.state(this, r).exists()) item("Load state") { nes?.let { try { it.loadState(Roms.state(this, r).readBytes()); Toast.makeText(this, "Loaded", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(this, "That save is from an older version", Toast.LENGTH_SHORT).show() } }; closeMenu() }
        item("Restart") { Roms.resume(this, r).delete(); nes?.reset(); closeMenu() }
        item("Sound: " + if (sound) "on" else "off") { sound = !sound; getSharedPreferences("nes", MODE_PRIVATE).edit().putBoolean("sound", sound).apply(); track?.setVolume(if (sound) 1f else 0f); closeMenu(); openMenu() }
        item("Fast forward: " + if (fast) "on" else "off") { fast = !fast; closeMenu() }
        item("Quit") { closeMenu(); finish() }
        dim.addView(card, FrameLayout.LayoutParams(Theme.dpi(300), -2, Gravity.CENTER))
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        menu = dim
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
                if (res.failed.isNotEmpty()) { if (isNotEmpty()) append(". "); append("Not an NES game: " + res.failed.joinToString(", ")) }
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    // ---- Screen and on-screen controller ----
    inner class NesView(ctx: Context) : View(ctx) {
        @Volatile var buttons = 0
        var title = ""
        private val bmp = Bitmap.createBitmap(256, 240, Bitmap.Config.ARGB_8888)
        private val px = Paint().apply { isFilterBitmap = false }
        private val dst = RectF()
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Type.semibold }
        private val path = Path()
        // Controls (centres and radii in pixels)
        private var dpX = 0f; private var dpY = 0f; private var dpR = 0f
        private var aX = 0f; private var aY = 0f; private var bX = 0f; private var bY = 0f; private var btnR = 0f
        private val selR = RectF(); private val startR = RectF(); private val menuR = RectF()
        private val owner = HashMap<Int, Int>()    // pointer → control (1 dpad, 2 A, 3 B, 4 select, 5 start, 6 menu)
        private var dpBits = 0

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val land = w > h
            val aspect = 256f * 8f / 7f / 240f     // NES pixels are a little wider than tall
            if (land) {
                val gh = h.toFloat(); val gw = gh * aspect
                dst.set((w - gw) / 2, 0f, (w + gw) / 2, gh)
                val side = ((w - gw) / 2).coerceAtLeast(Theme.dp(150))
                dpR = minOf(side * 0.36f, Theme.dp(74)); dpX = side / 2; dpY = h * 0.62f
                btnR = minOf(side * 0.17f, Theme.dp(38)); aX = w - side * 0.28f; aY = h * 0.56f; bX = w - side * 0.68f; bY = h * 0.70f
                val sw = Theme.dp(64); val sh = Theme.dp(28)
                selR.set(dpX - sw / 2, h - Theme.dp(14) - sh, dpX + sw / 2, h - Theme.dp(14)); startR.set(w - side / 2 - sw / 2, h - Theme.dp(14) - sh, w - side / 2 + sw / 2, h - Theme.dp(14))
                menuR.set(w - Theme.dp(64), Theme.dp(14), w - Theme.dp(14), Theme.dp(46))
            } else {
                val top = Theme.dp(36); val gw = w.toFloat(); val gh = gw / aspect
                dst.set(0f, top, gw, top + gh)
                val area = h - dst.bottom
                dpR = minOf(w * 0.2f, area * 0.28f, Theme.dp(84)); dpX = Theme.dp(26) + dpR; dpY = dst.bottom + area * 0.42f
                btnR = minOf(w * 0.1f, Theme.dp(42)); aX = w - Theme.dp(26) - btnR; aY = dpY - btnR * 0.6f; bX = aX - btnR * 2.4f; bY = dpY + btnR * 0.6f
                val sw = Theme.dp(72); val sh = Theme.dp(30); val sy = dst.bottom + area * 0.82f
                selR.set(w / 2f - sw - Theme.dp(8), sy, w / 2f - Theme.dp(8), sy + sh); startR.set(w / 2f + Theme.dp(8), sy, w / 2f + sw + Theme.dp(8), sy + sh)
                menuR.set(w - Theme.dp(78), dst.bottom + Theme.dp(10), w - Theme.dp(16), dst.bottom + Theme.dp(40))
            }
        }

        override fun onDraw(c: Canvas) {
            synchronized(lock) { bmp.setPixels(pixels, 0, 256, 0, 0, 256, 240) }
            c.drawBitmap(bmp, null, dst, px)
            val land = width > height
            if (!land) { txt.color = 0xFF8C8FA8.toInt(); txt.textSize = Theme.dp(13); txt.textAlign = Paint.Align.LEFT; c.drawText(title, Theme.dp(16), Theme.dp(24), txt); txt.textAlign = Paint.Align.CENTER }
            val idle = if (land) 0x40FFFFFF else 0x30FFFFFF; val on = 0x90FFFFFF.toInt()
            // D-pad: a rounded cross; pressed arms light up
            val arm = dpR * 0.36f
            ink.color = idle
            c.drawRoundRect(dpX - dpR, dpY - arm, dpX + dpR, dpY + arm, arm * 0.5f, arm * 0.5f, ink)
            c.drawRoundRect(dpX - arm, dpY - dpR, dpX + arm, dpY + dpR, arm * 0.5f, arm * 0.5f, ink)
            ink.color = on
            if (buttons and Pad.UP != 0) c.drawRoundRect(dpX - arm, dpY - dpR, dpX + arm, dpY - arm, arm * 0.5f, arm * 0.5f, ink)
            if (buttons and Pad.DOWN != 0) c.drawRoundRect(dpX - arm, dpY + arm, dpX + arm, dpY + dpR, arm * 0.5f, arm * 0.5f, ink)
            if (buttons and Pad.LEFT != 0) c.drawRoundRect(dpX - dpR, dpY - arm, dpX - arm, dpY + arm, arm * 0.5f, arm * 0.5f, ink)
            if (buttons and Pad.RIGHT != 0) c.drawRoundRect(dpX + arm, dpY - arm, dpX + dpR, dpY + arm, arm * 0.5f, arm * 0.5f, ink)
            ink.color = 0x60000000; for (k in 0..3) { val a = k * Math.PI / 2; tri(c, (dpX + Math.cos(a) * dpR * 0.68f).toFloat(), (dpY - Math.sin(a) * dpR * 0.68f).toFloat(), arm * 0.42f, a) }
            fun round(x: Float, y: Float, label: String, pressed: Boolean) {
                ink.color = if (pressed) on else idle; c.drawCircle(x, y, btnR, ink)
                txt.color = if (pressed) 0xFF1B1B2F.toInt() else 0xCCFFFFFF.toInt(); txt.textSize = btnR * 0.7f
                val f = txt.fontMetrics; c.drawText(label, x, y - (f.ascent + f.descent) / 2, txt)
            }
            round(bX, bY, "B", buttons and Pad.B != 0); round(aX, aY, "A", buttons and Pad.A != 0)
            fun pill(r: RectF, label: String, pressed: Boolean) {
                ink.color = if (pressed) on else idle; c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink)
                txt.color = if (pressed) 0xFF1B1B2F.toInt() else 0xCCFFFFFF.toInt(); txt.textSize = r.height() * 0.42f
                val f = txt.fontMetrics; c.drawText(label, r.centerX(), r.centerY() - (f.ascent + f.descent) / 2, txt)
            }
            pill(selR, "SELECT", buttons and Pad.SELECT != 0); pill(startR, "START", buttons and Pad.START != 0); pill(menuR, "MENU", false)
        }
        private fun tri(c: Canvas, x: Float, y: Float, s: Float, ang: Double) {
            path.reset()
            val ca = Math.cos(ang).toFloat(); val sa = -Math.sin(ang).toFloat()
            path.moveTo(x + ca * s, y + sa * s); path.lineTo(x - ca * s * 0.6f - sa * s, y - sa * s * 0.6f + ca * s); path.lineTo(x - ca * s * 0.6f + sa * s, y - sa * s * 0.6f - ca * s); path.close()
            c.drawPath(path, ink)
        }

        private fun target(x: Float, y: Float): Int {
            if (hypot(x - dpX, y - dpY) < dpR * 1.35f) return 1
            val da = hypot(x - aX, y - aY); val db = hypot(x - bX, y - bY)
            if (minOf(da, db) < btnR * 1.45f) return if (da < db) 2 else 3
            if (selR.contains(x, y) || hypot(x - selR.centerX(), y - selR.centerY()) < Theme.dp(34)) return 4
            if (startR.contains(x, y) || hypot(x - startR.centerX(), y - startR.centerY()) < Theme.dp(34)) return 5
            if (menuR.contains(x, y)) return 6
            return 0
        }
        private fun dpad(x: Float, y: Float): Int {
            val dx = x - dpX; val dy = y - dpY
            if (hypot(dx, dy) < dpR * 0.18f) return 0
            val a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).let { if (it < 0) it + 360 else it }
            var b = 0
            if (a < 67.5 || a > 292.5) b = b or Pad.RIGHT
            if (a in 22.5..157.5) b = b or Pad.UP
            if (a in 112.5..247.5) b = b or Pad.LEFT
            if (a in 202.5..337.5) b = b or Pad.DOWN
            return b
        }
        private fun recompute(e: MotionEvent) {
            var b = 0; dpBits = 0
            for (i in 0 until e.pointerCount) {
                val id = e.getPointerId(i)
                if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && i == e.actionIndex) continue
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) continue
                var t = owner[id] ?: continue
                // A finger can roll between A and B (both when between them, like pressing both).
                if (t == 2 || t == 3) {
                    val x = e.getX(i); val y = e.getY(i)
                    val da = hypot(x - aX, y - aY); val db = hypot(x - bX, y - bY)
                    if (da < btnR * 1.45f && db < btnR * 1.45f && abs(da - db) < btnR * 0.5f) { b = b or Pad.A or Pad.B; continue }
                    if (da < btnR * 1.6f || db < btnR * 1.6f) t = if (da < db) 2 else 3
                }
                when (t) { 1 -> { val d = dpad(e.getX(i), e.getY(i)); dpBits = d; b = b or d }; 2 -> b = b or Pad.A; 3 -> b = b or Pad.B; 4 -> b = b or Pad.SELECT; 5 -> b = b or Pad.START }
            }
            if (b and buttons.inv() != 0) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (b != buttons) { buttons = b; invalidate() }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val i = e.actionIndex; val t = target(e.getX(i), e.getY(i))
                    if (t == 6) { openMenu(); return true }
                    if (t != 0) owner[e.getPointerId(i)] = t
                }
                MotionEvent.ACTION_POINTER_UP -> { recompute(e); owner.remove(e.getPointerId(e.actionIndex)); return true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { owner.clear(); buttons = 0; invalidate(); return true }
            }
            recompute(e)
            return true
        }
    }
}
