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

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder); setTouchEventsEnabled(false)
            prefs.sp.registerOnSharedPreferenceChangeListener(this)
            sm = getSystemService(SensorManager::class.java)
        }
        override fun onDestroy() { prefs.sp.unregisterOnSharedPreferenceChangeListener(this); stopAll(); super.onDestroy() }

        override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
            if (key != null && (key.startsWith("wp") || key.startsWith("accent") || key == "theme")) main.post { mode = -1; if (visible) start() }
        }

        override fun onVisibilityChanged(v: Boolean) { visible = v; if (v) start() else pause() }
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            w = width; h = height; scene?.size(w.toFloat(), h.toFloat()); cardBmp.clear(); if (visible) start()
        }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { visible = false; stopAll(); super.onSurfaceDestroyed(holder) }

        private fun start() {
            val m = prefs.wpMode.let { if (it in ORDER) it else 0 }
            if (m != mode) { setup(m) }
            if (m == VIDEO) { try { mp?.start() } catch (e: Exception) {}; return }
            if (prefs.wpMotion && !tiltOn) sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { tiltOn = sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) == true }
            if (m == Scene.PULSE) Spectrum.startOutput(this@LifeWallpaper)
            main.removeCallbacks(frame); main.post(frame)
        }

        private fun pause() {
            main.removeCallbacks(frame)
            if (tiltOn) { sm?.unregisterListener(this); tiltOn = false }
            if (mode == Scene.PULSE) Spectrum.stopOutput()
            try { mp?.pause() } catch (e: Exception) {}
        }

        private fun stopAll() { pause(); try { mp?.release() } catch (e: Exception) {}; mp = null }

        private fun setup(m: Int) {
            if (mode == Scene.PULSE && visible) Spectrum.stopOutput()
            try { mp?.release() } catch (e: Exception) {}; mp = null
            mode = m; scene = null; cardBmp.clear(); cardIdx = 0
            Theme.init(this@LifeWallpaper)
            inp.accent = Theme.p.accent
            when (m) {
                VIDEO -> video()
                CARDS -> {}
                else -> scene = Scene.make(m).also { it.size(w.toFloat(), h.toFloat()) }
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
            inp.t = (start - t0) / 1000f
            val ttx = (-(gx - bx) * 2.6f).coerceIn(-1f, 1f); val tty = ((gy - by) * 2.6f).coerceIn(-1f, 1f)
            inp.tx += (ttx - inp.tx) * 0.18f; inp.ty += (tty - inp.ty) * 0.18f
            if (mode == Scene.PULSE) {
                if (start > nextCheck) { inp.playing = PlayingNow.any(this@LifeWallpaper); nextCheck = start + 1000 }
                Spectrum.step(inp.playing, inp.t); Spectrum.bands.copyInto(inp.bands); inp.pulse = Spectrum.pulse
            }
            val holder = surfaceHolder
            var c: Canvas? = null
            try {
                c = holder.lockHardwareCanvas(); canvasUsed = true
                if (c != null) { pen.c = c; if (mode == CARDS) cards(c) else scene?.draw(pen, inp) }
            } catch (e: Exception) {
            } finally { try { if (c != null) holder.unlockCanvasAndPost(c) } catch (e: Exception) {} }
            main.postDelayed(frame, max(4L, 33L - (SystemClock.uptimeMillis() - start)))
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
