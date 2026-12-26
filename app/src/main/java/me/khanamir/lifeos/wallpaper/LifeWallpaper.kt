package me.khanamir.lifeos.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import me.khanamir.lifeos.call.AndroidPen
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.data.Power
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.standby.PlayingNow
import me.khanamir.lifeos.standby.Spectrum
import me.khanamir.lifeos.theme.Theme
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * LIFE.OS live wallpaper for the home and lock screens. Modes: the four drawn scenes, Flip cards (your photos;
 * flick the phone left or right to turn to the next one) and Video (a muted looping clip).
 * Runs only while the wallpaper is on screen, at 30 frames a second; tilt comes from the gravity sensor.
 */
class LifeWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = E()

    companion object {
        const val CARDS = 4; const val VIDEO = 5
        /** Every style by its saved number, in the order the picker shows them. */
        val ORDER = Scene.ORDER + listOf(CARDS, VIDEO)
        /** The style for the lock screen: its own if set (never Video, which can't share the surface), else home's. */
        fun lockMode(home: Int, lock: Int) = if (lock in ORDER && lock != VIDEO && home != VIDEO) lock else home
        fun name(m: Int) = when (m) { CARDS -> "Flip cards"; VIDEO -> "Video"; else -> Scene.name(m) }
        fun cards(ctx: Context): List<String> = try { val a = JSONArray(Prefs.get(ctx).wpCards); (0 until a.length()).map { a.getString(it) } } catch (e: Exception) { emptyList() }
        fun setCards(ctx: Context, l: List<String>) { Prefs.get(ctx).wpCards = JSONArray(l).toString() }
    }

    inner class E : Engine(), SensorEventListener, SharedPreferences.OnSharedPreferenceChangeListener {
        private val main = Handler(Looper.getMainLooper())
        private val prefs = Prefs.get(this@LifeWallpaper)
        private var visible = false; private var w = 0; private var h = 0
        private var mode = -1; private var scene: Scene? = null
        private val inp = Input(); private val pen = AndroidPen()
        private val t0 = SystemClock.uptimeMillis()
        private var canvasUsed = false
        // Tilt: fast and slow-following gravity, so tilt is measured from how you're holding the phone.
        private var gx = 0f; private var gy = 0f; private var bx = 0f; private var by = 0f; private var tiltOn = false
        private var sm: SensorManager? = null
        private var mp: MediaPlayer? = null
        private var nextCheck = 0L
        private val frame = Runnable { draw() }
        // Lock and home screen: each style keeps its own scene, so switching doesn't restart it.
        private val scenes = HashMap<Int, Scene>()
        private var km: android.app.KeyguardManager? = null; private var nextLockCheck = 0L; private var onLock = false
        private var fadeBmp: Bitmap? = null; private var fadeAt = 0L; private var pulseOn = false
        private val fadePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val screenRx = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) { main.post { if (visible) start() } }
        }
        private var rxOn = false

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder); setTouchEventsEnabled(false)
            prefs.sp.registerOnSharedPreferenceChangeListener(this)
            sm = getSystemService(SensorManager::class.java)
            km = getSystemService(android.app.KeyguardManager::class.java)
            try {
                registerReceiver(screenRx, android.content.IntentFilter().apply { addAction(android.content.Intent.ACTION_USER_PRESENT); addAction(android.content.Intent.ACTION_SCREEN_ON); addAction(android.content.Intent.ACTION_SCREEN_OFF) })
                rxOn = true
            } catch (e: Exception) {}
        }
        override fun onDestroy() {
            prefs.sp.unregisterOnSharedPreferenceChangeListener(this); stopAll()
            if (rxOn) try { unregisterReceiver(screenRx) } catch (e: Exception) {}; rxOn = false
            fadeBmp?.recycle(); fadeBmp = null
            super.onDestroy()
        }
        override fun onWallpaperFlagsChanged(which: Int) { main.post { if (visible) start() } }

        /** The home screen tells us where a finger is ("lifeos.touch"), or a tap: the Rain scene wipes its misted glass there. */
        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: android.os.Bundle?, resultRequested: Boolean): android.os.Bundle? {
            if (action == "lifeos.touch" || action == android.app.WallpaperManager.COMMAND_TAP) {
                val dm = resources.displayMetrics
                inp.touchX = x / dm.widthPixels.toFloat(); inp.touchY = y / dm.heightPixels.toFloat(); inp.touchAt = inp.t
            }
            return null
        }

        /** Is this showing on the lock screen? Android 14+ says so when the wallpaper is on one screen only;
         *  set on both, it's the lock screen while the phone is locked. */
        private fun lockShown(): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val f = try { wallpaperFlags } catch (e: Throwable) { -1 }
                if (f == android.app.WallpaperManager.FLAG_LOCK) return true
                if (f == android.app.WallpaperManager.FLAG_SYSTEM) return false
            }
            return km?.isKeyguardLocked == true
        }
        private fun target(): Int {
            val home = prefs.wpMode.let { if (it in ORDER) it else 0 }
            onLock = !isPreview && lockShown()
            return if (onLock) lockMode(home, prefs.wpLockMode) else home
        }
        // AI scene: the microphone runs only while it's on screen.
        private var voiceOn = false
        private fun voice(on: Boolean) {
            if (on == voiceOn) return
            voiceOn = on; if (on) VoiceMeter.start(this@LifeWallpaper) else VoiceMeter.stop()
        }
        private fun pulse(on: Boolean) {
            if (on == pulseOn) return
            pulseOn = on; if (on) Spectrum.startOutput(this@LifeWallpaper) else Spectrum.stopOutput()
        }

        override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
            if (key != null && (key.startsWith("wp") || key.startsWith("accent") || key == "theme")) main.post { mode = -1; scenes.clear(); if (visible) start() }
        }

        private var nextPowerCheck = 0L
        private var frameMs = 33L
        override fun onVisibilityChanged(v: Boolean) { visible = v; if (v) start() else pause() }
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            w = width; h = height; scenes.values.forEach { it.size(w.toFloat(), h.toFloat()) }; cardBmp.clear(); if (visible) start()
        }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { visible = false; stopAll(); super.onSurfaceDestroyed(holder) }

        private fun start() {
            nextPowerCheck = 0
            val m = target()
            if (m != mode) {
                // Unlocking (or locking) with a different style: the last frame of the old one fades out over the new.
                if (mode != -1 && mode != VIDEO && m != VIDEO && w > 0) snapshot()
                setup(m)
            }
            pulse(m == Scene.PULSE)
            voice(m == Scene.AI)
            if (m == VIDEO) { try { mp?.start() } catch (e: Exception) {}; return }
            if (prefs.wpMotion && !tiltOn) sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { tiltOn = sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) == true }
            main.removeCallbacks(frame); main.post(frame)
        }

        private fun pause() {
            main.removeCallbacks(frame)
            if (tiltOn) { sm?.unregisterListener(this); tiltOn = false }
            pulse(false); voice(false)
            try { mp?.pause() } catch (e: Exception) {}
        }

        private fun stopAll() { pause(); try { mp?.release() } catch (e: Exception) {}; mp = null }

        private fun setup(m: Int) {
            try { mp?.release() } catch (e: Exception) {}; mp = null
            if (m == CARDS && mode != CARDS) { cardBmp.clear(); cardIdx = 0 }
            mode = m; scene = null
            Theme.init(this@LifeWallpaper)
            inp.accent = Theme.p.accent
            when (m) {
                VIDEO -> video()
                CARDS -> {}
                else -> scene = scenes.getOrPut(m) { Scene.make(m).also { it.size(w.toFloat(), h.toFloat()) } }
            }
        }

        /** A video can only use the surface if nothing has drawn on it yet; otherwise it shows after re-applying. */
        private fun video() {
            if (canvasUsed) return
            try {
                val u = prefs.wpVideo
                mp = MediaPlayer().apply {
                    setDataSource(this@LifeWallpaper, CallLooks.uriOf(this@LifeWallpaper, u)); setSurface(surfaceHolder.surface)
                    isLooping = true; setVolume(0f, 0f)
                    setOnPreparedListener { it.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING); if (visible) it.start() }
                    setOnErrorListener { _, _, _ -> true }
                    prepareAsync()
                }
            } catch (e: Exception) {}
        }

        override fun onSensorChanged(e: SensorEvent) {
            val x = e.values[0] / 9.81f; val y = e.values[1] / 9.81f
            gx += (x - gx) * 0.2f; gy += (y - gy) * 0.2f
            bx += (gx - bx) * 0.006f; by += (gy - by) * 0.006f
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}

        private fun draw() {
            if (!visible || w == 0 || mode == VIDEO) return
            val start = SystemClock.uptimeMillis()
            // Catch unlocking even if the broadcast comes late (face or fingerprint unlock can be very quick).
            if (start > nextLockCheck) { nextLockCheck = start + 500; if (target() != mode) { this.start(); return } }
            inp.t = (start - t0) / 1000f
            val ttx = (-(gx - bx) * 2.6f).coerceIn(-1f, 1f); val tty = ((gy - by) * 2.6f).coerceIn(-1f, 1f)
            inp.tx += (ttx - inp.tx) * 0.18f; inp.ty += (tty - inp.ty) * 0.18f
            if (mode == Scene.PULSE) {
                if (start > nextCheck) { inp.playing = PlayingNow.any(this@LifeWallpaper); nextCheck = start + 1000 }
                Spectrum.step(inp.playing, inp.t); Spectrum.bands.copyInto(inp.bands); inp.pulse = Spectrum.pulse
            }
            if (mode == Scene.AI) {
                val d = VoiceMeter.det
                inp.micLive = voiceOn && VoiceMeter.allowed && !VoiceMeter.blocked && d.heard
                inp.voice = d.level; inp.speaking = d.speaking; d.ordered(inp.voiceHist)
            }
            val holder = surfaceHolder
            var c: Canvas? = null
            try {
                c = holder.lockHardwareCanvas(); canvasUsed = true
                if (c != null) {
                    pen.c = c; if (mode == CARDS) cards(c) else scene?.draw(pen, inp)
                    fadeBmp?.let { b ->
                        val k = 1f - (start - fadeAt) / 380f
                        if (k <= 0f) { b.recycle(); fadeBmp = null }
                        else { fadePaint.alpha = (k * 255).toInt(); c.drawBitmap(b, null, android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()), fadePaint) }
                    }
                }
            } catch (e: Exception) {
            } finally { try { if (c != null) holder.unlockCanvasAndPost(c) } catch (e: Exception) {} }
            // Frame interval from the Smoothness setting; on low battery or Battery saver, the lowest rate.
            if (start > nextPowerCheck) { nextPowerCheck = start + 5000; frameMs = 1000L / (if (Power.calm(this@LifeWallpaper)) 12 else prefs.wpFps.coerceIn(12, 30)) }
            main.postDelayed(frame, max(4L, frameMs - (SystemClock.uptimeMillis() - start)))
        }

        /** The current style's frame, at half size, to fade out over the next style. */
        private fun snapshot() {
            try {
                fadeBmp?.recycle(); fadeBmp = null
                val b = Bitmap.createBitmap((w / 2).coerceAtLeast(1), (h / 2).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                val c = Canvas(b); c.scale(0.5f, 0.5f)
                pen.c = c; if (mode == CARDS) cards(c) else scene?.draw(pen, inp)
                fadeBmp = b; fadeAt = SystemClock.uptimeMillis()
            } catch (e: Throwable) { fadeBmp = null }
        }

        // Flip cards -----------------------------------------------------------------------------------------
        private val cardBmp = HashMap<Int, Bitmap?>()
        private var cardIdx = 0; private var flipFrom = -1; private var flipAt = 0f; private var armed = true
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); textAlign = Paint.Align.CENTER }

        private fun bmp(i: Int): Bitmap? = cardBmp.getOrPut(i) {
            val u = cards(this@LifeWallpaper).getOrNull(i) ?: return@getOrPut null
            try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(Uri.parse(u))?.use { BitmapFactory.decodeStream(it, null, o) }
                var s = 1; while (o.outWidth / (s * 2) >= w * 1.15f && o.outHeight / (s * 2) >= h * 1.15f) s *= 2
                contentResolver.openInputStream(Uri.parse(u))?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
            } catch (e: Exception) { null }
        }

        private fun cards(c: Canvas) {
            val list = cards(this@LifeWallpaper)
            c.drawColor(Color.BLACK)
            if (list.isEmpty()) {
                hint.textSize = w * 0.04f
                c.drawText("Add photos in LIFE.OS settings → Live wallpaper", w / 2f, h / 2f, hint); return
            }
            if (cardIdx >= list.size) cardIdx = 0
            // A firm flick left or right turns the card; level the phone again to arm the next one.
            if (list.size > 1) {
                if (armed && abs(inp.tx) > 0.55f && flipFrom < 0) {
                    flipFrom = cardIdx; cardIdx = (cardIdx + (if (inp.tx > 0) 1 else list.size - 1)) % list.size; flipAt = inp.t; armed = false
                }
                if (!armed && abs(inp.tx) < 0.2f) armed = true
            }
            val p = if (flipFrom >= 0) ((inp.t - flipAt) / 0.7f).coerceIn(0f, 1f) else 1f
            if (p >= 1f) flipFrom = -1
            // Card flip: the old photo turns away (narrowing), then the new one turns in.
            if (flipFrom >= 0 && p < 0.5f) photo(c, bmp(flipFrom), cos(p * Math.PI.toFloat()), 1f - p * 0.6f)
            else photo(c, bmp(cardIdx), if (flipFrom >= 0) -cos(p * Math.PI.toFloat()) else 1f, if (flipFrom >= 0) 0.7f + p * 0.3f else 1f)
        }

        private val m = Matrix()
        private fun photo(c: Canvas, b: Bitmap?, squeeze: Float, light: Float) {
            if (b == null) return
            val s = max(w / b.width.toFloat(), h / b.height.toFloat()) * 1.1f   // a little extra for parallax
            m.reset(); m.setScale(s, s); m.postTranslate((w - b.width * s) / 2 + inp.tx * w * 0.04f, (h - b.height * s) / 2 + inp.ty * h * 0.03f)
            m.postScale(abs(squeeze).coerceAtLeast(0.02f), 1f - (1 - abs(squeeze)) * 0.08f, w / 2f, h / 2f)
            paint.alpha = (255 * light.coerceIn(0f, 1f)).toInt()
            c.drawBitmap(b, m, paint)
        }
    }
}
