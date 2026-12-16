package me.khanamir.lifeos.buddy

import android.content.Context
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import me.khanamir.lifeos.data.Prefs
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pompom on a transparent page: just him and a soft shadow, over your wallpaper.
 * All behaviour lives in [PompomBrain] (the same code the offline audit runs); this view only plays the
 * clips it picks, draws the shadow, and passes on touches, shakes, music and the time of day.
 */
class PompomView(ctx: Context) : View(ctx), SensorEventListener {
    private val prefs = Prefs.get(ctx)
    private val brain = PompomBrain()
    private val sm = ctx.getSystemService(SensorManager::class.java)
    private var active = false
    private val t0 = SystemClock.uptimeMillis()
    private fun now() = (SystemClock.uptimeMillis() - t0) / 1000f
    private var last = -1f
    private var touching = false
    private var nextCheck = 0f
    private val drawables = HashMap<String, Drawable?>()
    private val started = HashMap<String, Float>()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init { isClickable = true }

    private fun drawable(name: String): Drawable? = drawables.getOrPut(name) {
        val id = resources.getIdentifier("pompom_$name", "raw", context.packageName)
        if (id == 0) null else try {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, id)).also {
                if (it is AnimatedImageDrawable) it.repeatCount = if (PompomBrain.CLIPS[name]?.loop == true) AnimatedImageDrawable.REPEAT_INFINITE else 0
            }
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("pompom $name", e); null }
    }

    fun setActive(on: Boolean) {
        if (active == on) return
        active = on
        if (on) {
            sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            val o = prefs.json("pompom"); val away = (System.currentTimeMillis() - o.optLong("seen", System.currentTimeMillis())) / 1000f
            o.put("seen", System.currentTimeMillis()); prefs.setJson("pompom", o)
            drawable("sit"); drawable("stand")
            brain.enter(now(), away)
            last = -1f; postInvalidateOnAnimation()
        } else {
            sm?.unregisterListener(this)
            drawables.values.forEach { (it as? AnimatedImageDrawable)?.stop() }; started.clear()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); brain.size(w.toFloat(), h.toFloat()) }
    override fun onDetachedFromWindow() { sm?.unregisterListener(this); drawables.values.forEach { (it as? AnimatedImageDrawable)?.stop() }; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (width == 0) return
        val t = now(); val dt = if (last < 0) 0.016f else t - last; last = t
        try {
            if (t > nextCheck) {
                nextCheck = t + 2f
                brain.music = try { me.khanamir.lifeos.standby.PlayingNow.any(context) } catch (e: Exception) { false }
                val hr = LocalTime.now().hour; brain.night = hr >= 23 || hr < 6
            }
            if (touching) brain.press(t)
            brain.step(t, dt)
            for (e in brain.events) when (e) {
                "pick", "roll", "land" -> performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                else -> performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            brain.events.clear()
            // Shadow that reads on any wallpaper: a faint pool of light on the "floor", then a soft dark contact
            // shadow in it. On a dark wallpaper the light pool is what makes the shadow visible.
            val sh = brain.shadow(t)
            val rx = sh[2]
            if (rx > 1f && sh[3] > 0.01f) {
                val k = (sh[3] / 0.42f).coerceIn(0f, 1f)
                val cy = sh[1] + rx * 0.03f
                glowPaint.shader = RadialGradient(sh[0], cy, rx * 1.8f, intArrayOf(Color.argb((84 * k).toInt(), 255, 255, 255), Color.argb((34 * k).toInt(), 255, 255, 255), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                c.save(); c.scale(1f, 0.27f, sh[0], cy); c.drawCircle(sh[0], cy, rx * 1.8f, glowPaint); c.restore()
                shadowPaint.shader = RadialGradient(sh[0], cy, rx * 0.9f, intArrayOf(Color.argb((215 * k).toInt(), 0, 0, 0), Color.argb((110 * k).toInt(), 0, 0, 0), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                c.save(); c.scale(1f, 0.22f, sh[0], cy); c.drawCircle(sh[0], cy, rx * 0.9f, shadowPaint); c.restore()
            }
            // Clips, back to front.
            val shown = HashSet<String>()
            for (l in brain.layers(t)) {
                val d = drawable(l.name) ?: continue
                shown.add(l.name)
                if (started[l.name] != l.startedAt) { started[l.name] = l.startedAt; (d as? AnimatedImageDrawable)?.let { it.stop(); it.start() } }
                val w = PompomBrain.FW * l.px; val h = PompomBrain.FH * l.px
                val left = l.x - (PompomBrain.FW / 2) * l.px; val top = l.feet - l.base * l.px
                d.setBounds(left.toInt(), top.toInt(), (left + w).toInt(), (top + h).toInt())
                d.alpha = (255 * l.alpha).toInt().coerceIn(0, 255)
                c.save()
                if (l.rot != 0f) c.rotate(l.rot, l.pivotX, l.pivotY)
                c.scale(l.sx * (if (l.mirror) -1f else 1f), l.sy, l.x, l.feet)
                d.draw(c)
                c.restore()
            }
            // Thrown out of the top: a little marker shows where he'll come back down.
            if (brain.offTop()) {
                val mx = sh[0]; val my = me.khanamir.lifeos.theme.Theme.dp(34); val r = me.khanamir.lifeos.theme.Theme.dp(16)
                markPaint.style = Paint.Style.FILL; markPaint.color = Color.argb(200, 255, 255, 255); c.drawCircle(mx, my, r, markPaint)
                markPaint.style = Paint.Style.STROKE; markPaint.strokeWidth = me.khanamir.lifeos.theme.Theme.dp(2.5f); markPaint.strokeCap = Paint.Cap.ROUND; markPaint.color = Color.argb(230, 20, 20, 24)
                c.drawLine(mx - r * 0.4f, my - r * 0.15f, mx, my + r * 0.3f, markPaint); c.drawLine(mx, my + r * 0.3f, mx + r * 0.4f, my - r * 0.15f, markPaint)
            }
            // Clips no longer on screen stop decoding.
            for ((n, d) in drawables) if (n !in shown) { (d as? AnimatedImageDrawable)?.let { if (it.isRunning) it.stop() }; started.remove(n) }
            // Keep at most six decoded (each holds a couple of frames); sitting and standing stay ready.
            if (drawables.size > 6) drawables.keys.filter { it !in shown && it != "sit" && it != "stand" }.take(drawables.size - 6).forEach { drawables.remove(it) }
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("pompom", e) }
        if (active && isShown) postInvalidateOnAnimation()
    }

    private var claimed = false; private var onHim = false
    private var dX = 0f; private var dY = 0f; private var dT = 0f
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = now()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true; claimed = false; dX = e.x; dY = e.y; dT = t
                // Touches from the screen's edges always turn the page.
                val edge = me.khanamir.lifeos.theme.Theme.dp(28)
                val nearEdge = e.rawX < edge || e.rawX > resources.displayMetrics.widthPixels - edge
                onHim = if (nearEdge) { brain.down(-9999f, -9999f, t); false } else brain.down(e.x, e.y, t)   // a tap on the floor still walks him there
            }
            MotionEvent.ACTION_MOVE -> {
                // A quick sideways swipe turns the page; holding him a moment, or moving up or down, picks him up.
                if (onHim && !claimed) {
                    val ax = abs(e.x - dX); val ay = abs(e.y - dY)
                    if (t - dT > 0.18f || (ay > slop && ay > ax)) { claimed = true; parent?.requestDisallowInterceptTouchEvent(true) }
                    else if (ax > slop) return true   // let the pages take it (they cancel this touch)
                }
                if (claimed) brain.move(e.x, e.y, t)
            }
            MotionEvent.ACTION_UP -> { touching = false; if (claimed || abs(e.x - dX) <= slop && abs(e.y - dY) <= slop) brain.up(e.x, e.y, t) else brain.cancel(t) }
            MotionEvent.ACTION_CANCEL -> { touching = false; brain.cancel(t) }
        }
        return true
    }

    private var lastAccel = 9.8f; private var shakeAt = 0f
    override fun onSensorChanged(e: SensorEvent) {
        val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]); val t = now()
        if (abs(m - lastAccel) > 14f && t - shakeAt > 1.5f) { shakeAt = t; brain.shake(t) }
        lastAccel = m
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
