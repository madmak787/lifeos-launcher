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
    companion object {
        internal val io = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "lifeos-pals").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        /** Clips that are the same picture as another: one file in the app, used for both. */
        val ALIAS = mapOf("robot_hit" to "robot_no")
    }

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
    private val stage = Stage(rnd).apply {
        clock = { java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a")) }
        hour = { java.time.LocalTime.now().hour }
    }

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
        prefetch(defs)
    }

    /** The clips every character uses all the time, opened in the background so the first walk or jump doesn't
     *  stall a frame. The rest still open the first time they're needed, as before. */
    private val pre = java.util.concurrent.ConcurrentHashMap<String, Drawable>()
    private fun prefetch(defs: List<PalDef>) {
        val want = defs.flatMap { d -> listOf("idle", "walk", "run", "air").filter { d.has(it) && clips[d.id]?.containsKey(it) != true }.map { d to it } }
        if (want.isEmpty()) return
        PalsView.io.execute {
            for ((d, name) in want) {
                val key = d.id + "/" + name
                if (pre.containsKey(key)) continue
                val id = resId(d.id, name)
                if (id == 0) continue
                try { pre[key] = ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, id)).also { if (it is AnimatedImageDrawable) it.repeatCount = if (d.loop(name)) AnimatedImageDrawable.REPEAT_INFINITE else 0 } }
                catch (e: Exception) { }
            }
        }
    }
    private fun resId(pal: String, clip: String): Int {
        val n = "${pal}_$clip"
        return resources.getIdentifier("pal_" + (ALIAS[n] ?: n), "raw", context.packageName)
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
        pre.remove(p.def.id + "/" + name)?.let { return@getOrPut it }
        val id = resId(p.def.id, name)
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
            stage.cancel(); pals.forEach { it.bubble = null }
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
            stage.step(t, pals, music, night)
            for (p in pals) {
                p.step(t, dt, pals, music, night)
                for (e in p.events) performHapticFeedback(if (e == "move") HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.CONFIRM)
                p.events.clear()
            }
            for (p in pals) shadow(c, p)
            // The one nearest the front (lowest on screen, then the one you're holding) is drawn last.
            for (p in pals.sortedWith(compareBy<Pal> { if (it.s == Pal.S.HELD) 1 else 0 }.thenBy { it.floor })) drawPal(c, p, t)
            for (p in pals) if (p.offTop()) marker(c, p.x)
            drawEffects(c, t)
            for (p in pals) drawBubble(c, p, t)
        } catch (e: Exception) { Diag.caught("pals", e) }
        if (active && isShown) postInvalidateOnAnimation()
    }

    // ---- Speech bubbles and effects ----
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 0, 0, 0) }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = me.khanamir.lifeos.theme.Type.medium }
    private val fxText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val tail = android.graphics.Path()

    /** Ease with a little overshoot, for bubbles popping in. */
    private fun pop(k: Float): Float { val c = 1.7f; val x = k - 1f; return 1f + (c + 1f) * x * x * x + c * x * x }

    private fun drawBubble(c: Canvas, p: Pal, t: Float) {
        val b = p.bubble ?: return
        val age = t - b.at; val left = b.until - t
        if (left <= 0f) return
        val inK = (age / 0.28f).coerceIn(0f, 1f); val sc = pop(inK).coerceAtLeast(0f)
        val fade = (left / 0.3f).coerceIn(0f, 1f)
        // Talking: words appear as they're said; thoughts and shouts show at once.
        val shown = when (b.kind) { 0 -> b.text.take(((age - 0.12f) * 30f).toInt().coerceIn(1, b.text.length)); 3 -> ""; else -> b.text }
        val ts = Theme.dp(if (b.kind == 1) 15f else 14f)
        bubbleText.textSize = ts; bubbleText.typeface = if (b.kind == 1) me.khanamir.lifeos.theme.Type.semibold else me.khanamir.lifeos.theme.Type.medium
        // Wrap into lines no wider than about 60% of the screen.
        val padX = Theme.dp(12); val lineH = ts * 1.3f
        val maxTextW = width * 0.6f - padX * 2
        val lines = if (b.kind == 3) listOf("•••") else wrap(b.text, maxTextW)
        val full = lines.maxOf { bubbleText.measureText(it) }
        val h = lineH * lines.size + Theme.dp(14)
        val w = (full + padX * 2).coerceAtLeast(Theme.dp(44))
        // Above the head, leaning towards the way it faces; kept on screen.
        val headY = p.feet - p.stand * (if (p.def.side(p.clip)) 0.95f else 1.02f)
        val mouthX = p.x + p.facing * p.stand * 0.12f
        // Centred over its own head, leaning away from whoever it faces, so it's clear who's talking.
        var cx = p.x - p.facing * w * 0.15f
        cx = cx.coerceIn(w / 2 + Theme.dp(8), width - w / 2 - Theme.dp(8))
        val bottom = (headY - Theme.dp(14) - (if (b.kind == 2) Theme.dp(10) else 0f) - Theme.dp(3) * kotlin.math.sin(age * 2.2f)).coerceAtLeast(h + Theme.dp(40))   // a gentle float
        val top = bottom - h
        c.save()
        c.scale(sc, sc, mouthX, headY)
        val alpha = (255 * fade).toInt()
        bubbleFill.color = when (b.kind) { 1 -> Color.rgb(255, 236, 170); 2 -> Color.rgb(236, 240, 255); else -> Color.WHITE }; bubbleFill.alpha = alpha
        bubbleShadow.alpha = (60 * fade).toInt()
        val r = h / 2
        c.drawRoundRect(cx - w / 2, top + Theme.dp(2), cx + w / 2, bottom + Theme.dp(2), r, r, bubbleShadow)
        c.drawRoundRect(cx - w / 2, top, cx + w / 2, bottom, r, r, bubbleFill)
        if (b.kind == 2) {   // thought: little circles down to the head
            c.drawCircle(mouthX + p.facing * Theme.dp(10), bottom + Theme.dp(8), Theme.dp(5), bubbleFill)
            c.drawCircle(mouthX + p.facing * Theme.dp(3), bottom + Theme.dp(17), Theme.dp(3), bubbleFill)
        } else {             // tail pointing at the mouth
            val tx = mouthX.coerceIn(cx - w / 2 + r * 0.6f, cx + w / 2 - r * 0.6f)
            tail.reset(); tail.moveTo(tx - Theme.dp(7), bottom - 1); tail.lineTo(tx + Theme.dp(7), bottom - 1); tail.lineTo(mouthX, bottom + Theme.dp(11)); tail.close()
            c.drawPath(tail, bubbleFill)
        }
        bubbleText.color = Color.argb(alpha, 28, 28, 36)
        if (b.kind == 3) {   // typing dots bouncing in turn
            for (i in 0 until 3) {
                val dy = Theme.dp(3) * kotlin.math.sin(age * 9f - i * 0.9f).coerceAtLeast(0f)
                c.drawCircle(cx + (i - 1) * Theme.dp(9), (top + bottom) / 2 - dy, Theme.dp(3), bubbleText)
            }
        } else {
            // Words appear in order across the lines as they're "said".
            var left = shown.length
            val fm = bubbleText.fontMetrics
            lines.forEachIndexed { i, ln ->
                if (left <= 0) return@forEachIndexed
                val part = ln.take(left); left -= ln.length + 1
                val y = top + Theme.dp(7) + lineH * i + lineH / 2 - (fm.ascent + fm.descent) / 2
                val x0 = cx - bubbleText.measureText(ln) / 2
                c.drawText(part, x0 + bubbleText.measureText(part) / 2, y, bubbleText)
            }
        }
        c.restore()
    }

    private fun wrap(text: String, maxW: Float): List<String> {
        val out = ArrayList<String>(); var cur = ""
        for (word in text.split(' ')) {
            val next = if (cur.isEmpty()) word else "$cur $word"
            if (bubbleText.measureText(next) <= maxW || cur.isEmpty()) cur = next else { out.add(cur); cur = word }
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    private fun drawEffects(c: Canvas, t: Float) {
        for (e in stage.effects) {
            val k = ((t - e.at) / (e.until - e.at)).coerceIn(0f, 1f)
            fxText.textSize = Theme.dp(26f) * (0.7f + 0.5f * pop((k * 3f).coerceAtMost(1f)))
            fxText.alpha = (255 * (1f - k * k)).toInt()
            fxText.color = Color.argb(fxText.alpha, 255, 255, 255)
            c.drawText(e.text, e.x, e.y - Theme.dp(30) * k, fxText)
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
        // Side clips face right and front clips face a little left, so each is mirrored to look the way it faces.
        val mirror = if (p.def.side(p.clip)) p.facing < 0 else p.facing > 0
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
