package me.khanamir.lifeos.pals

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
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
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.theme.Theme
import java.time.LocalTime
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The characters you picked, together on a transparent page over your wallpaper. Each one plays its own
 * animated clips; the view draws their shadows, sorts them so the one in front is drawn last, and hands
 * touches to whoever is under your finger. Several can be on screen; they greet each other when they meet.
 */
class PalsView(ctx: Context) : View(ctx), SensorEventListener {
    private val sm = ctx.getSystemService(SensorManager::class.java)
    private val rnd = Random()
    private val t0 = SystemClock.uptimeMillis()
    private fun now() = (SystemClock.uptimeMillis() - t0) / 1000f
    private var last = -1f
    private var active = false
    private var nextCheck = 0f
    private var music = false; private var night = false
    val pals = ArrayList<Pal>()
    /** Decoded clips per character: only the clip it is playing and its idle stay decoded. */
    private val clips = HashMap<String, HashMap<String, Drawable?>>()
    private val started = HashMap<Pal, Pair<String, Float>>()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val greeted = HashMap<String, Float>()

    init { isClickable = true }

    /** Puts these characters on the page, keeping the ones already there where they are. */
    fun setCast(ids: List<String>) {
        val defs = ids.mapNotNull { PalDefs.byId(it) }
        pals.removeAll { p -> defs.none { it.id == p.def.id } }
        clips.keys.retainAll(defs.map { it.id }.toSet())
        for (d in defs) if (pals.none { it.def.id == d.id }) {
            val x = if (width > 0) width * (0.2f + rnd.nextFloat() * 0.6f) else 0f
            pals.add(Pal(d, x, rnd).also { it.idle(now(), rnd.nextFloat() * 2f) })
        }
        layoutPals(); invalidate()
    }

    private fun layoutPals() {
        if (width == 0) return
        val n = pals.size.coerceAtLeast(1)
        // The bigger the cast, the smaller each one, so they all fit and still read on a phone.
        val base = minOf(height * (when (n) { 1 -> 0.30f; 2 -> 0.26f; 3 -> 0.23f; else -> 0.21f }), width * (when (n) { 1 -> 0.62f; 2 -> 0.50f; 3 -> 0.44f; else -> 0.38f }))
        pals.forEachIndexed { i, p ->
            p.stand = base * p.def.size
            p.floor = height * 0.88f; p.width = width.toFloat()
            if (p.x <= 0f || p.x > width) p.x = width * (i + 1f) / (n + 1f)
        }
    }

    private fun drawable(p: Pal, name: String): Drawable? = clips.getOrPut(p.def.id) { HashMap() }.getOrPut(name) {
        val id = resources.getIdentifier("pal_${p.def.id}_$name", "raw", context.packageName)
        if (id == 0) null else try {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, id)).also {
                if (it is AnimatedImageDrawable) it.repeatCount = if (p.def.loop(name)) AnimatedImageDrawable.REPEAT_INFINITE else 0
            }
        } catch (e: Exception) { Diag.caught("pal ${p.def.id} $name", e); null }
    }

    fun setActive(on: Boolean) {
        if (active == on) return
        active = on
        if (on) {
            sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            last = -1f; postInvalidateOnAnimation()
        } else {
            sm?.unregisterListener(this)
            stopAll()
        }
    }
    private fun stopAll() { clips.values.forEach { m -> m.values.forEach { (it as? AnimatedImageDrawable)?.stop() } }; started.clear() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); layoutPals() }
    override fun onDetachedFromWindow() { sm?.unregisterListener(this); stopAll(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (width == 0 || pals.isEmpty()) return
        val t = now(); val dt = (if (last < 0) 0.016f else t - last).coerceAtMost(0.05f); last = t
        try {
            if (t > nextCheck) {
                nextCheck = t + 2f
                music = try { me.khanamir.lifeos.standby.PlayingNow.any(context) } catch (e: Exception) { false }
                val hr = LocalTime.now().hour; night = hr >= 23 || hr < 6
            }
            meet(t)
            for (p in pals) {
                p.step(t, dt, pals, music, night)
                for (e in p.events) performHapticFeedback(if (e == "move") HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.CONFIRM)
                p.events.clear()
            }
            for (p in pals) shadow(c, p)
            // The one nearest the front (lowest on screen, then the one you're holding) is drawn last.
            for (p in pals.sortedWith(compareBy<Pal> { if (it.s == Pal.S.HELD) 1 else 0 }.thenBy { it.floor })) drawPal(c, p, t)
            for (p in pals) if (p.offTop()) marker(c, p.x)
        } catch (e: Exception) { Diag.caught("pals", e) }
        if (active && isShown) postInvalidateOnAnimation()
    }

    /** Two idle characters close to each other say hello, at most once every half minute per pair. */
    private fun meet(t: Float) {
        if (pals.size < 2) return
        for (i in pals.indices) for (j in i + 1 until pals.size) {
            val a = pals[i]; val b = pals[j]
            if (a.s != Pal.S.IDLE || b.s != Pal.S.IDLE) continue
            if (abs(a.x - b.x) > (a.stand + b.stand) * 0.75f) continue
            val key = a.def.id + b.def.id
            if (t - (greeted[key] ?: -99f) < 30f) continue
            greeted[key] = t; a.greet = b; b.greet = a
        }
    }

    private fun shadow(c: Canvas, p: Pal) {
        // A faint pool of light with a soft dark contact shadow in it, so the shadow reads on any wallpaper.
        // It shrinks and fades as the character rises.
        val up = (p.lift / (p.stand * 2f)).coerceIn(0f, 1f)
        val rx = p.stand * 0.30f * (if (p.def.side(p.clip)) 1.35f else 1f) * (1f - up * 0.5f) * p.def.size.coerceAtLeast(0.8f)
        val k = 1f - up * 0.8f
        val cx = p.x; val cy = p.floor + rx * 0.03f
        glowPaint.shader = RadialGradient(cx, cy, rx * 1.8f, intArrayOf(Color.argb((70 * k).toInt(), 255, 255, 255), Color.argb((28 * k).toInt(), 255, 255, 255), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.save(); c.scale(1f, 0.27f, cx, cy); c.drawCircle(cx, cy, rx * 1.8f, glowPaint); c.restore()
        shadowPaint.shader = RadialGradient(cx, cy, rx, intArrayOf(Color.argb((200 * k).toInt(), 0, 0, 0), Color.argb((100 * k).toInt(), 0, 0, 0), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.save(); c.scale(1f, 0.22f, cx, cy); c.drawCircle(cx, cy, rx, shadowPaint); c.restore()
    }

    private fun drawPal(c: Canvas, p: Pal, t: Float) {
        val d = drawable(p, p.clip) ?: drawable(p, "idle") ?: return
        val st = started[p]
        if (st == null || st.first != p.clip || st.second != p.clipAt) {
            st?.let { old -> if (old.first != p.clip) (clips[p.def.id]?.get(old.first) as? AnimatedImageDrawable)?.stop() }
            started[p] = p.clip to p.clipAt
            (d as? AnimatedImageDrawable)?.let { it.stop(); it.start() }
            // Keep only what's needed decoded: the clip now, idle, and the walk.
            clips[p.def.id]?.let { m -> m.keys.filter { it != p.clip && it != "idle" && it != "walk" }.forEach { k -> (m[k] as? AnimatedImageDrawable)?.stop(); m.remove(k) } }
        }
        val s = p.px
        val w = p.def.w * s; val h = p.def.h * s
        val left = p.x - w / 2; val top = p.feet - p.def.base * s
        d.setBounds(left.toInt(), top.toInt(), (left + w).toInt(), (top + h).toInt())
        c.save()
        if (p.rot != 0f) c.rotate(p.rot, p.x, p.feet - p.stand * 0.5f)
        val mirror = p.def.side(p.clip) && p.facing < 0
        val sq = p.squash
        c.scale((if (mirror) -1f else 1f) * (2f - sq), sq, p.x, p.feet)
        d.draw(c)
        c.restore()
    }

    private fun marker(c: Canvas, mx: Float) {
        val my = Theme.dp(34); val r = Theme.dp(16)
        markPaint.style = Paint.Style.FILL; markPaint.color = Color.argb(200, 255, 255, 255); c.drawCircle(mx, my, r, markPaint)
        markPaint.style = Paint.Style.STROKE; markPaint.strokeWidth = Theme.dp(2.5f); markPaint.strokeCap = Paint.Cap.ROUND; markPaint.color = Color.argb(230, 20, 20, 24)
        c.drawLine(mx - r * 0.4f, my - r * 0.15f, mx, my + r * 0.3f, markPaint); c.drawLine(mx, my + r * 0.3f, mx + r * 0.4f, my - r * 0.15f, markPaint)
    }

    // ---- Touch: a quick sideways swipe turns the page; hold or move up/down to pick a character up. ----
    private var held: Pal? = null; private var claimed = false
    private var dX = 0f; private var dY = 0f; private var dT = 0f; private var lastTap = 0f; private var lastTapPal: Pal? = null
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = now()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                claimed = false; dX = e.x; dY = e.y; dT = t
                val edge = Theme.dp(28)
                val nearEdge = e.rawX < edge || e.rawX > resources.displayMetrics.widthPixels - edge
                // Of the characters under the finger, the one whose middle is closest.
                held = if (nearEdge) null else pals.filter { it.hit(e.x, e.y) }.minByOrNull { abs(it.x - e.x) }
            }
            MotionEvent.ACTION_MOVE -> {
                val p = held
                if (p != null && !claimed) {
                    val ax = abs(e.x - dX); val ay = abs(e.y - dY)
                    if (t - dT > 0.18f || (ay > slop && ay > ax)) { claimed = true; parent?.requestDisallowInterceptTouchEvent(true); p.grab(dX, dY, t) }
                    else if (ax > slop) return true
                }
                if (claimed) held?.drag(e.x, e.y, t)
            }
            MotionEvent.ACTION_UP -> {
                val p = held
                val still = abs(e.x - dX) <= slop && abs(e.y - dY) <= slop
                when {
                    p != null && claimed -> p.release(t)
                    p != null && still -> { if (lastTapPal === p && t - lastTap < 0.35f) p.pet(t) else p.tap(t); lastTap = t; lastTapPal = p }
                    p == null && still && pals.isNotEmpty() -> {
                        // A tap on the floor calls the nearest free character over.
                        pals.filter { !it.busy }.minByOrNull { abs(it.x - e.x) }?.let { it.walkTo(t, e.x, run = abs(it.x - e.x) > width * 0.4f && it.def.has("run")) }
                    }
                }
                held = null; claimed = false
            }
            MotionEvent.ACTION_CANCEL -> { held?.let { if (claimed) it.release(t) }; held = null; claimed = false }
        }
        return true
    }

    private var lastAccel = 9.8f; private var shakeAt = 0f
    override fun onSensorChanged(e: SensorEvent) {
        val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]); val t = now()
        // Shake the phone: everyone jumps.
        if (abs(m - lastAccel) > 14f && t - shakeAt > 1.5f) { shakeAt = t; pals.filter { !it.busy }.forEach { it.hop(t) } }
        lastAccel = m
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
