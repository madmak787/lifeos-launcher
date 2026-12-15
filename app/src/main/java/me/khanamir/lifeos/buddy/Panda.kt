package me.khanamir.lifeos.buddy

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import java.time.LocalTime
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** Pompom's face, as numbers that blend from one expression into the next. */
private class PFace(
    var open: Float = 1f, var happy: Float = 0f, var lid: Float = 0f, var pupil: Float = 1f, var tear: Float = 0f,
    var browIn: Float = 0f, var browUp: Float = 0f,
    var smile: Float = 0.5f, var mouth: Float = 0f, var round: Float = 0f, var smirk: Float = 0f, var wobble: Float = 0f,
    var blush: Float = 0.35f, var dizzy: Float = 0f,
) {
    fun lerpTo(t: PFace, a: Float) {
        open += (t.open - open) * a; happy += (t.happy - happy) * a; lid += (t.lid - lid) * a; pupil += (t.pupil - pupil) * a; tear += (t.tear - tear) * a
        browIn += (t.browIn - browIn) * a; browUp += (t.browUp - browUp) * a
        smile += (t.smile - smile) * a; mouth += (t.mouth - mouth) * a; round += (t.round - round) * a; smirk += (t.smirk - smirk) * a; wobble += (t.wobble - wobble) * a
        blush += (t.blush - blush) * a; dizzy += (t.dizzy - dizzy) * a
    }
}

/** The ten expressions from the reference sheet, plus Dizzy and Scared for rough landings. */
private enum class PMood(val line: String, val face: PFace, val mark: String? = null) {
    CALM("Sitting pretty", PFace()),
    HAPPY("Happy to see you", PFace(smile = 0.9f, mouth = 0.35f, blush = 0.55f, browUp = 0.3f)),
    EXCITED("So excited", PFace(happy = 1f, smile = 1f, mouth = 0.8f, blush = 0.85f, browUp = 0.5f), "✦"),
    CURIOUS("What's that?", PFace(pupil = 1.06f, browUp = 0.7f, smile = 0.25f, mouth = 0.2f, round = 0.6f), "?"),
    SURPRISED("Whoa", PFace(open = 1.15f, pupil = 0.85f, browUp = 1f, smile = 0f, mouth = 0.6f, round = 1f, blush = 0.3f), "!!"),
    THINKING("Hmm, let me think", PFace(browIn = -0.3f, browUp = 0.4f, smile = 0.1f), "…"),
    SLEEPY("So sleepy", PFace(open = 0.12f, mouth = 0.55f, round = 0.8f, blush = 0.35f), "z"),
    MISCHIEVOUS("Up to something", PFace(lid = 0.5f, browIn = 0.9f, smile = 0.4f, smirk = 1f, blush = 0.3f)),
    DELIGHTED("Best day ever", PFace(happy = 1f, smile = 1f, mouth = 0.4f, blush = 1f, browUp = 0.4f), "♥"),
    SAD("Missed you", PFace(open = 0.9f, pupil = 1.12f, tear = 1f, browIn = -1f, smile = -0.6f, blush = 0.2f)),
    FOCUSED("Concentrating", PFace(lid = 0.25f, browIn = 0.7f, pupil = 0.95f, smile = 0f)),
    DIZZY("Everything's spinning", PFace(dizzy = 1f, mouth = 0.3f, wobble = 0.6f, blush = 0.25f)),
    SCARED("Put me down", PFace(open = 1.1f, pupil = 0.75f, browIn = -0.8f, mouth = 0.3f, wobble = 1f, blush = 0.15f)),
    ASLEEP("Zzz", PFace(open = 0f, smile = 0.25f, blush = 0.4f)),
}

/** Body poses; each sets targets that springs blend between. */
private enum class Pose { SIT, STAND, LIE, BACK, CURL }

/** Props from the mood shots. */
private enum class Prop { NONE, BOOK, TEA, HEART, CAMERA }

/**
 * Pompom, after the reference sheet: chibi plush panda, head about 45% of the height, fluffy black ears, tilted
 * teardrop eye patches, brown glossy eyes with a white ring and two highlights, small nose, pink cheeks, black
 * arms, legs and shoulder band, white belly, brown paw pads. Drawn in unit space (1 = standing height, origin
 * at the feet) with plush shading and a fuzzy fur edge on every part, then placed with depth.
 */
class PandaView(ctx: Context) : View(ctx), SensorEventListener {
    private val prefs = Prefs.get(ctx)
    private var active = false
    private val sm = ctx.getSystemService(SensorManager::class.java)
    private val garden = Garden()
    /** Pompom's rendered 3D clips. When they're there, they replace the drawn panda entirely. */
    private val clips = PompomClips(ctx)
    private var oneShot: String? = null; private var oneShotUntil = 0L; private var tumbleUntil = 0L
    private var clipNow = ""; private var clipAt = 0L; private var restartClip = false
    private fun play(name: String) { if (!clips.ok) return; val now = SystemClock.uptimeMillis(); oneShot = name; oneShotUntil = now + (PompomClips.LENGTH[name] ?: 3000L); restartClip = true }

    // ---- Placement and physics ----
    private var U = 0f
    private var x = 0f; private var depth = 0.55f
    private var lift = 0f; private var vLift = 0f; private var vx = 0f
    private var held = false; private var heldX = 0f; private var heldY = 0f; private var throwVX = 0f; private var throwVY = 0f
    private var airborne = false; private var fallFrom = 0f
    private var rolling = 0f; private var rollAngle = 0f

    // ---- Pose blend (all springs) ----
    private var pose = Pose.SIT
    private val sit = Spring(1f, 60f, 12f); private val lie = Spring(0f, 50f, 12f); private val back = Spring(0f, 50f, 11f); private val curl = Spring(0f, 70f, 12f)
    private val squash = Spring(0f, 260f, 12f); private val lean = Spring(0f, 110f, 11f); private val headTilt = Spring(0f, 90f, 10f)
    private val yaw = Spring(0f, 60f, 11f)
    private val armL = Spring(0.35f, 70f, 9f); private val armR = Spring(-0.35f, 70f, 9f)
    private val earL = Spring(0f, 160f, 6f); private val earR = Spring(0f, 160f, 6f)
    private var walkTo: Float? = null; private var walkDepthTo = 0.55f; private var running = false; private var stepPhase = 0f

    // ---- Mood, props, timers ----
    private var mood = PMood.CALM; private var moodUntil = 0L
    private val face = PFace()
    private var prop = Prop.NONE; private var propUntil = 0L
    private var blinkAt = 0L; private var blinkT = 1f
    private val taps = ArrayList<Long>(); private var lastTap = 0L
    private var petting = false; private var downAt = 0L; private var downX = 0f; private var downY = 0f; private var moved = false
    private var idleSince = SystemClock.uptimeMillis(); private var nextIdleAct = SystemClock.uptimeMillis() + 9000
    private var asleep = false; private var music = false; private var musicAt = 0L
    private var dizzyUntil = 0L; private var backUntil = 0L; private var flashAt = 0L
    private var lookX = 0f; private var lookY = 0f; private var lookUntil = 0L
    private var tiltX = 0f; private var lastAccel = 0f; private var shakeAt = 0L
    private var bubble: String? = null; private var bubbleUntil = 0L
    private var waveUntil = 0L
    private var sunglasses = false; private var scarf = false

    private class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, val kind: Int, val born: Long, val life: Long)
    private val bits = ArrayList<Bit>()

    // ---- Paints ----
    private val pF = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pL = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pT = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val DARK = 0xFF1A1A1A.toInt(); private val LIGHT = 0xFFF8F6F3.toInt(); private val SHADOW = 0xFF8E8E93.toInt()
    private val CHEEK = 0xFFFFCCD4.toInt(); private val PAD = 0xFF6B4E3D.toInt()
    /** Fixed fur jitter per part, so the fluff doesn't shimmer frame to frame. */
    private val fur = Array(16) { FloatArray(64) }.also { a -> val r = Random(42); a.forEach { row -> for (i in row.indices) row[i] = r.nextFloat() } }

    init { isClickable = true; blinkAt = SystemClock.uptimeMillis() + 2500 }

    fun setActive(on: Boolean) {
        if (active == on) return
        active = on
        if (on) {
            sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            val o = prefs.json("pompom"); val away = System.currentTimeMillis() - o.optLong("seen"); val first = !o.has("seen")
            o.put("seen", System.currentTimeMillis()).put("visits", o.optInt("visits") + 1); prefs.setJson("pompom", o)
            readWeather()
            clips.preload("sit", "stand", "held")
            if (!asleep && !first) when {
                away > 2 * 86_400_000L -> { setMood(PMood.SAD, 1800); postDelayed({ greet() }, 1900) }
                away > 3 * 3_600_000L && LocalTime.now().hour in 8..20 -> photo()
                away > 60_000 -> greet()
            } else if (first) greet()
            last = 0L; postInvalidateOnAnimation()
        } else { sm?.unregisterListener(this); clips.stop() }
    }
    override fun onDetachedFromWindow() { sm?.unregisterListener(this); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); U = min(w, h) * 0.56f; if (x == 0f) x = w / 2f }

    /** Weather from the Weather widget's city, if set: scarf and tea on cold mornings, sunglasses on hot sunny days. */
    private fun readWeather() {
        val w = try { me.khanamir.lifeos.widgets.Utility.weather(context) } catch (e: Exception) { null }
        val h = LocalTime.now().hour
        scarf = w != null && w.temp < 16 && h in 5..11
        sunglasses = w != null && w.temp >= 28 && w.code <= 1 && w.isDay && h in 11..17
    }

    // ---- Scene geometry ----
    private fun groundTop() = height * 0.6f
    private fun groundY(d: Float) = groundTop() + (height * 0.92f - groundTop()) * d
    private fun scaleAt(d: Float) = 0.6f + 0.5f * d
    private fun bodyCY(): Float = groundY(depth) - U * scaleAt(depth) * (0.45f - 0.08f * sit.v - 0.2f * lie.v) - lift
    private fun hit(px: Float, py: Float) = hypot((px - x) * 0.9f, py - bodyCY()) < U * scaleAt(depth) * 0.48f
    private fun onEar(px: Float, py: Float): Int {
        val s = U * scaleAt(depth); val ey = groundY(depth) - lift - s * (0.89f - 0.08f * sit.v - 0.62f * lie.v)
        return when { hypot(px - (x - 0.25f * s), py - ey) < s * 0.11f -> -1; hypot(px - (x + 0.25f * s), py - ey) < s * 0.11f -> 1; else -> 0 }
    }

    // ---- Behaviour helpers ----
    private fun setMood(m: PMood, ms: Long) { mood = m; moodUntil = SystemClock.uptimeMillis() + ms }
    private fun say(t: String, ms: Long = 1600) { bubble = t; bubbleUntil = SystemClock.uptimeMillis() + ms }
    private fun hold(p: Prop, ms: Long) { prop = p; propUntil = SystemClock.uptimeMillis() + ms }
    private fun greet() { play("wave"); setMood(PMood.HAPPY, 2600); waveUntil = SystemClock.uptimeMillis() + 2000; say(if (LocalTime.now().hour < 12) "good morning" else "hi"); earL.kick(6f); earR.kick(-6f) }
    private fun photo() { pose = Pose.SIT; hold(Prop.CAMERA, 2600); setMood(PMood.EXCITED, 2600); say("say cheese", 1400); postDelayed({ flashAt = SystemClock.uptimeMillis(); haptic(false) }, 1500) }
    private fun hop(p: Float) { if (clips.ok && !airborne && !held) { play("jump"); squash.kick(-2f * p); return }; if (!airborne && !held) { vLift = U * 3.6f * p; airborne = true; fallFrom = 0f; squash.kick(-3f * p) } }
    private fun haptic(strong: Boolean) = performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
    private fun spawn(kind: Int, n: Int) {
        val now = SystemClock.uptimeMillis(); val s = U * scaleAt(depth)
        repeat(n) { bits.add(Bit(x + (Math.random().toFloat() - 0.5f) * s * 0.5f, bodyCY() - s * 0.35f, (Math.random().toFloat() - 0.5f) * Theme.dp(60), -Theme.dp(50 + (Math.random() * 60).toFloat()), kind, now, 1300L + (Math.random() * 500).toLong())) }
    }

    // ---- Touch: tap, ears, hold to pet, drag and throw, quick sideways swipe rolls, double-tap jumps ----
    private var lastMoveT = 0L; private var lastMoveX = 0f; private var lastMoveY = 0f
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(hit(e.x, e.y))
                downAt = now; downX = e.x; downY = e.y; moved = false; idleSince = now; nextIdleAct = now + 12000
                lookX = e.x; lookY = e.y; lookUntil = now + 2500
                if (asleep) { asleep = false; pose = Pose.SIT; setMood(PMood.SLEEPY, 2000); say("five more minutes"); squash.kick(2f); haptic(false); return true }
                if (pose == Pose.LIE) pose = Pose.SIT
                if (hit(e.x, e.y)) postDelayed(petCheck, 480)
                lastMoveT = now; lastMoveX = e.x; lastMoveY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                lookX = e.x; lookY = e.y; lookUntil = now + 2500
                val dx = e.x - downX; val dy = e.y - downY
                if (!moved && hypot(dx, dy) > Theme.dp(12)) {
                    moved = true; removeCallbacks(petCheck); petting = false
                    if (hit(downX, downY) && !held) {
                        if (now - downAt < 180 && abs(dx) > abs(dy) * 1.3f) roll(sign(dx))
                        else { held = true; airborne = false; walkTo = null; rolling = 0f; pose = Pose.STAND; setMood(PMood.SCARED, 60_000); haptic(true) }
                    }
                }
                if (held) {
                    val dt = max(1L, now - lastMoveT) / 1000f
                    throwVX = throwVX * 0.6f + (e.x - lastMoveX) / dt * 0.4f; throwVY = throwVY * 0.6f + (e.y - lastMoveY) / dt * 0.4f
                    heldX = e.x; heldY = e.y
                }
                lastMoveT = now; lastMoveX = e.x; lastMoveY = e.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(petCheck)
                if (held) { release(); return true }
                if (petting) { petting = false; prop = Prop.NONE; setMood(PMood.HAPPY, 1800); return true }
                if (!moved && e.actionMasked == MotionEvent.ACTION_UP) tap(e.x, e.y, now)
            }
        }
        return true
    }
    private val petCheck = Runnable { if (!moved && !held) { petting = true; pose = Pose.SIT; hold(Prop.HEART, 60_000); setMood(PMood.DELIGHTED, 60_000); haptic(false) } }

    private fun tap(px: Float, py: Float, now: Long) {
        val ear = onEar(px, py)
        if (ear != 0) { play("curious"); (if (ear < 0) earL else earR).kick(18f); setMood(PMood.SURPRISED, 900); haptic(false); postDelayed({ if (mood == PMood.SURPRISED) setMood(PMood.HAPPY, 1200) }, 900); return }
        if (hit(px, py)) {
            if (now - lastTap < 320) { lastTap = 0L; pose = Pose.STAND; hop(1f); setMood(PMood.EXCITED, 1500); spawn(3, 4); haptic(true); return }
            lastTap = now
            taps.add(now); taps.removeAll { now - it > 2400 }
            squash.kick(4f + taps.size); lean.kick(if (px < x) -60f else 60f); haptic(false)
            when {
                taps.size >= 8 -> { setMood(PMood.MISCHIEVOUS, 2600); say("my turn", 1500); taps.clear() }
                taps.size >= 5 -> { if (clips.ok) play("giggle") else { pose = Pose.BACK; backUntil = now + 2200 }; setMood(PMood.EXCITED, 2200); spawn(3, 5); say("hahaha", 1500) }
                taps.size >= 3 -> { play("giggle"); setMood(PMood.EXCITED, 1500); spawn(3, 2) }
                else -> { setMood(PMood.HAPPY, 1300) }
            }
            return
        }
        if (py > groundTop() - Theme.dp(30)) {
            walkTo = px.coerceIn(U * 0.35f, width - U * 0.35f)
            walkDepthTo = ((py - groundTop()) / (height * 0.92f - groundTop())).coerceIn(0f, 1f)
            running = abs(walkTo!! - x) > width * 0.4f
            pose = Pose.STAND; prop = Prop.NONE
            setMood(if (running) PMood.EXCITED else PMood.CURIOUS, 1600)
        } else { lookX = px; lookY = py; lookUntil = now + 2200; setMood(PMood.CURIOUS, 1400) }
    }
    private fun roll(dir: Float) { rolling = dir; vx = dir * U * 2.6f; pose = Pose.CURL; prop = Prop.NONE; setMood(PMood.EXCITED, 2000); haptic(true) }
    private fun release() {
        held = false; airborne = true; fallFrom = lift
        vx = throwVX.coerceIn(-Theme.dp(2400), Theme.dp(2400)); vLift = (-throwVY).coerceIn(-Theme.dp(3000), Theme.dp(3000))
    }

    override fun onSensorChanged(e: SensorEvent) {
        tiltX += (e.values[0] - tiltX) * 0.08f
        val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]); val now = SystemClock.uptimeMillis()
        if (abs(m - lastAccel) > 14f && now - shakeAt > 1500 && !held) { shakeAt = now; dizzyUntil = now + 2600; setMood(PMood.DIZZY, 2600); spawn(5, 4); squash.kick(6f); asleep = false; pose = Pose.SIT }
        lastAccel = m
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    // ---- Frame ----
    private var last = 0L
    override fun onDraw(c: Canvas) {
        if (U == 0f) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceIn(0f, 0.05f); last = now
        try {
            update(dt, now)
            garden.draw(c, width, height, groundTop(), { groundY(it) }, { scaleAt(it) }, tiltX, now)
            panda(c, now); particles(c, now, dt); hud(c, now)
            if (now - flashAt < 260) { pF.color = Color.argb((140 * (1 - (now - flashAt) / 260f)).toInt(), 255, 255, 255); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), pF) }
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("pompom", e) }
        if (active && isShown) { if (me.khanamir.lifeos.data.Power.calm(context)) postInvalidateDelayed(33) else postInvalidateOnAnimation() }
    }

    private fun update(dt: Float, now: Long) {
        if (now - musicAt > 2000) { musicAt = now; music = try { me.khanamir.lifeos.standby.PlayingNow.any(context) } catch (e: Exception) { false } }
        val hour = LocalTime.now().hour
        if (!asleep && (hour >= 23 || hour < 6) && now - idleSince > 25_000 && !held && !music && walkTo == null) { asleep = true; pose = Pose.LIE; prop = Prop.NONE; setMood(PMood.ASLEEP, Long.MAX_VALUE / 4) }
        if (now > moodUntil) mood = when { asleep -> PMood.ASLEEP; now < dizzyUntil -> PMood.DIZZY; music -> PMood.HAPPY; prop == Prop.BOOK -> PMood.FOCUSED; else -> PMood.CALM }
        if (now > propUntil && !petting) prop = Prop.NONE
        if (pose == Pose.BACK && now > backUntil) pose = Pose.SIT

        // Idle life while sitting: look around, think, read, sip tea, lie down for a rest.
        if (!held && !airborne && walkTo == null && rolling == 0f && !asleep && !petting && now > nextIdleAct && pose == Pose.SIT && !music) {
            nextIdleAct = now + 9000 + (Math.random() * 9000).toLong()
            when ((Math.random() * (if (scarf) 6 else 5)).toInt()) {
                0 -> { play("curious"); lookX = if (Math.random() < 0.5) 0f else width.toFloat(); lookY = groundTop() * 0.5f; lookUntil = now + 2500; setMood(PMood.CURIOUS, 2500) }
                1 -> { play("curious"); setMood(PMood.THINKING, 3200); say("hmm", 1200) }
                2 -> { hold(Prop.BOOK, 7000); setMood(PMood.FOCUSED, 7000) }
                3 -> if (now - idleSince > 40_000) { pose = Pose.LIE; setMood(PMood.CALM, 8000) } else { play("wave"); waveUntil = now + 1600; setMood(PMood.HAPPY, 1600) }
                4 -> { walkTo = U * 0.4f + Math.random().toFloat() * (width - U * 0.8f); walkDepthTo = Math.random().toFloat(); running = false; pose = Pose.STAND }
                else -> { hold(Prop.TEA, 6000); setMood(PMood.CALM, 6000) }
            }
        }
        if (pose == Pose.LIE && !asleep && now > moodUntil && now - idleSince < 40_000) pose = Pose.SIT

        val s = U * scaleAt(depth)
        when {
            held -> {
                x += (heldX - x) * min(1f, dt * 22f)
                lift = (groundY(depth) - s * 0.45f - (heldY + s * 0.2f)).coerceAtLeast(0f)
                lean.target = (throwVX / Theme.dp(80)).coerceIn(-25f, 25f)
                armL.target = 2.4f + sin(now / 70f) * 0.4f; armR.target = -2.4f + sin(now / 70f + 1) * 0.4f
            }
            airborne -> {
                vLift -= Theme.dp(2600) * dt; lift += vLift * dt; x += vx * dt; fallFrom = max(fallFrom, lift)
                if (x < s * 0.35f) { x = s * 0.35f; vx = -vx * 0.5f } else if (x > width - s * 0.35f) { x = width - s * 0.35f; vx = -vx * 0.5f }
                armL.target = 2.6f; armR.target = -2.6f; lean.target = (vx / Theme.dp(60)).coerceIn(-20f, 20f)
                if (lift <= 0f) {
                    lift = 0f; val impact = -vLift; squash.kick(min(14f, impact / Theme.dp(120)))
                    if (impact > Theme.dp(700)) { vLift = impact * 0.3f; vx *= 0.6f; haptic(true) }
                    else {
                        airborne = false; vLift = 0f; vx = 0f
                        if (fallFrom > U * 0.9f) { pose = Pose.BACK; backUntil = now + 1600; dizzyUntil = now + 2400; setMood(PMood.DIZZY, 2400); spawn(5, 5); if (clips.ok) { tumbleUntil = now + 4000; restartClip = true } }
                        else { pose = Pose.SIT; if (mood == PMood.SCARED) setMood(PMood.HAPPY, 1400) }
                    }
                    earL.kick(-8f); earR.kick(8f)
                }
            }
            rolling != 0f -> {
                x += vx * dt; vx *= (1 - dt * 0.6f)
                rollAngle += vx * dt / (s * 0.3f) * 57.3f
                if (x < s * 0.35f || x > width - s * 0.35f) { x = x.coerceIn(s * 0.35f, width - s * 0.35f); vx = -vx * 0.6f; squash.kick(5f); haptic(false) }
                if (abs(vx) < s * 0.25f) { rolling = 0f; rollAngle = 0f; pose = Pose.SIT; dizzyUntil = now + 1800; setMood(PMood.DIZZY, 1800); spawn(5, 3) }
            }
            walkTo != null -> {
                val tx = walkTo!!; val dir = sign(tx - x); val sp = s * (if (running) 2.4f else 1.05f)
                x += dir * min(abs(tx - x), sp * dt); depth += (walkDepthTo - depth) * min(1f, dt * 1.6f)
                stepPhase += dt * (if (running) 15f else 8.5f)
                yaw.target = dir * 0.8f; lean.target = dir * (if (running) 9f else 4f) + sin(stepPhase) * 3f
                val sw = sin(stepPhase) * (if (running) 1.1f else 0.45f)
                armL.target = 0.35f + sw; armR.target = -0.35f + sw
                if (abs(tx - x) < 2f && abs(walkDepthTo - depth) < 0.02f) { walkTo = null; running = false; yaw.target = 0f; lean.target = 0f; pose = Pose.SIT }
            }
            else -> {
                lift *= 0.8f
                lean.target = 0f
                if (music) { lean.target = sin(now / 300f) * 8f; headTilt.target = sin(now / 300f) * 10f; if (now % 900 < 20) spawn(1, 1) }
                else headTilt.target = if (mood == PMood.CURIOUS) 12f else if (mood == PMood.THINKING) -8f else 0f
                // Arms: holding a prop, paws to cheeks when excited, paw to chin when thinking, waving, or resting.
                when {
                    prop != Prop.NONE -> { armL.target = -0.55f; armR.target = 0.55f }
                    mood == PMood.EXCITED && pose == Pose.SIT -> { armL.target = -2.55f; armR.target = 2.55f }
                    mood == PMood.THINKING -> { armL.target = 0.3f; armR.target = 2.7f }
                    now < waveUntil -> { armL.target = 0.3f; armR.target = -2.4f + sin(now / 110f) * 0.5f }
                    pose == Pose.BACK -> { armL.target = 2.2f + sin(now / 90f) * 0.5f; armR.target = -2.2f + sin(now / 90f + 1) * 0.5f }
                    else -> { armL.target = 0.35f; armR.target = -0.35f }
                }
                if (now > lookUntil) yaw.target = 0f
            }
        }
        if (petting && now % 380 < 20) spawn(0, 1)
        if (asleep && now % 1500 < 20) spawn(2, 1)
        if (now < lookUntil && !held && walkTo == null) yaw.target = ((lookX - x) / (U * 2f)).coerceIn(-0.7f, 0.7f)
        // Pose targets.
        sit.target = if (pose == Pose.SIT || pose == Pose.BACK) 1f else 0f
        lie.target = if (pose == Pose.LIE) 1f else 0f
        back.target = if (pose == Pose.BACK) 1f else 0f
        curl.target = if (pose == Pose.CURL) 1f else 0f
        squash.target = if (asleep) sin(now / 900f) * 0.04f else sin(now / 1300f) * 0.02f
        earL.target = 0f; earR.target = 0f
        listOf(sit, lie, back, curl, squash, lean, headTilt, yaw, armL, armR, earL, earR).forEach { it.step(dt) }
        if (Math.random() < dt * 0.15) (if (Math.random() < 0.5) earL else earR).kick(5f)       // ear twitch
        if (now > blinkAt) { blinkT = 0f; blinkAt = now + 1800 + (Math.random() * 4200).toLong() }
        blinkT = min(1f, blinkT + dt * 9f)
        face.lerpTo(mood.face, min(1f, dt * 10f))
    }

    // ======================================================================================================
    // Drawing
    // ======================================================================================================
    /** Which clip fits what Pompom is doing right now. */
    private fun clipFor(now: Long): String = when {
        held || airborne -> "held"
        rolling != 0f || now < tumbleUntil -> "roll"
        oneShot != null && now < oneShotUntil -> oneShot!!
        walkTo != null -> if (running) "run" else "walk"
        asleep || pose == Pose.LIE -> "sleep"
        petting -> "giggle"
        music -> "dance"
        pose == Pose.STAND -> "stand"
        else -> "sit"
    }

    /** Draws the rendered clip with its feet on the ground (or in the hand), squash and lean on top. */
    private fun clip(c: Canvas, now: Long, s: Float, gy: Float, sx: Float, sy: Float) {
        val name = clipFor(now)
        if (oneShot != null && now >= oneShotUntil) oneShot = null
        // Clips that play once but are wanted for longer (dancing to music, giggling while petted) start over.
        var restart = restartClip || name != clipNow
        if (!restart && name !in PompomClips.LOOPS && name != "held" && now - clipAt > (PompomClips.LENGTH[name] ?: 4000L)) restart = true
        if (restart) { clipAt = now; restartClip = false }
        clipNow = name
        val px = 0.95f * s / PompomClips.STAND_H
        val feet = gy - lift
        val mirror = (name == "walk" || name == "run") && walkTo != null && walkTo!! < x
        c.save()
        c.scale(sx, sy, x, feet)
        if (name == "held") c.rotate((lean.v + sin(now / 140f) * 4f).coerceIn(-30f, 30f), x, feet - PompomClips.STAND_H * px * 0.6f)
        clips.draw(c, name, x, feet, px, mirror, restart)
        c.restore()
    }
    /** A plush ball of fur: shaded fill (light from top-left) plus a ring of soft tufts so the edge looks fluffy. */
    private fun fuzzy(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, base: Int, part: Int, light: Boolean) {
        val hi = if (light) 0xFFFFFFFF.toInt() else 0xFF4A4A4A.toInt()
        val edge = if (light) 0xFFDCD6CF.toInt() else 0xFF0E0E0E.toInt()
        // Tufts first, behind the fill: only their outer halves peek out, which reads as soft fluff, not beads.
        val j = fur[part % fur.size]; val n = 40
        for (i in 0 until n) {
            val a = i * 2 * PI.toFloat() / n + j[i] * 0.15f
            val r = 0.008f + j[i + 20] * 0.009f
            val ex = cx + cos(a) * (rx - r * 0.1f); val ey = cy + sin(a) * (ry - r * 0.1f)
            val lit = sin(a) < -0.2f && cos(a) < 0.3f
            pF.color = if (light) blend(if (lit) base else edge, base, 0.6f) else blend(if (lit) 0xFF2A2A2A.toInt() else edge, base, 0.5f)
            c.drawCircle(ex, ey, r, pF)
        }
        pF.shader = RadialGradient(cx - rx * 0.3f, cy - ry * 0.35f, max(rx, ry) * 1.25f, intArrayOf(hi, base, edge), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), pF); pF.shader = null
    }
    private fun blend(a: Int, b: Int, t: Float) = Color.rgb((Color.red(a) * (1 - t) + Color.red(b) * t).toInt(), (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(), (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt())
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun panda(c: Canvas, now: Long) {
        val s = U * scaleAt(depth); val gy = groundY(depth)
        // Ground shadow.
        val up = (lift / (U * 1.2f)).coerceIn(0f, 1f); val shR = s * (0.34f + lie.v * 0.1f) * (1 - up * 0.5f)
        pF.shader = RadialGradient(x, gy, shR, intArrayOf(Color.argb((110 * (1 - up * 0.7f)).toInt(), 0, 0, 0), 0), null, Shader.TileMode.CLAMP)
        c.save(); c.scale(1f, 0.26f, x, gy); c.drawCircle(x, gy, shR, pF); c.restore(); pF.shader = null

        val sq = squash.v.coerceIn(-0.35f, 0.35f); val sx = 1f + sq * 0.5f; val sy = 1f - sq * 0.5f
        if (clips.ok) { clip(c, now, s, gy, sx, sy); if (clips.ok) return }
        val st = sit.v.coerceIn(0f, 1f); val ly = lie.v.coerceIn(0f, 1f); val bk = back.v.coerceIn(0f, 1f); val cu = curl.v.coerceIn(0f, 1f)
        c.save()
        c.translate(x, gy - lift)
        c.scale(s * sx, s * sy)
        // Whole-body rotation: leaning, falling onto its back, rolling.
        c.rotate(lean.v.coerceIn(-40f, 40f) - bk * 72f + (if (rolling != 0f) rollAngle else 0f) - tiltX * 1.2f, 0f, -0.3f)
        val yw = yaw.v.coerceIn(-1f, 1f); val turn = 1f - abs(yw) * 0.1f

        // Key positions blended by pose (unit space, feet at y = 0).
        val bodyY = mix(mix(-0.27f, -0.22f, st), -0.13f, ly).let { mix(it, -0.3f, cu) }
        val bodyRX = mix(0.27f, 0.36f, ly) * turn; val bodyRY = mix(mix(0.24f, 0.22f, st), 0.12f, ly).let { mix(it, 0.27f, cu) }
        val headY = mix(mix(-0.66f, -0.58f, st), -0.25f, ly).let { mix(it, -0.36f, cu) }
        val headRX = 0.33f; val headRY = 0.29f
        val hx = yw * 0.05f
        val alphaLimbs = 1f - cu

        // Legs and feet. Standing: under the body, stepping. Sitting: stretched toward you with paw pads.
        val step = if (walkTo != null) sin(stepPhase) * (if (running) 0.07f else 0.045f) else if (held) sin(now / 60f) * 0.06f else if (bk > 0.5f) sin(now / 80f) * 0.05f else 0f
        if (alphaLimbs > 0.05f && ly < 0.9f) {
            for (side in listOf(-1f, 1f)) {
                val lift2 = if (side < 0) max(0f, step) else max(0f, -step)
                if (st < 0.5f) {
                    fuzzy(c, side * 0.12f * turn, -0.09f - lift2, 0.085f, 0.09f, DARK, 1 + side.toInt(), false)
                    fuzzy(c, side * 0.12f * turn + yw * 0.03f, -0.035f - lift2, 0.085f, 0.045f, DARK, 3, false)
                }
            }
        }
        // Ears (behind the head).
        val earY = headY - headRY * 0.78f
        for ((side, spr) in listOf(-1f to earL, 1f to earR)) {
            c.save(); c.rotate(spr.v.coerceIn(-30f, 30f), hx + side * 0.25f * turn, earY)
            fuzzy(c, hx + side * 0.25f * turn + yw * 0.04f, earY, 0.105f, 0.1f, DARK, 4 + side.toInt(), false)
            c.restore()
        }
        // Body: white with the black shoulder band.
        fuzzy(c, 0f, bodyY, bodyRX, bodyRY, LIGHT, 6, true)
        if (ly < 0.95f) {
            c.save(); path.reset(); path.addOval(RectF(-bodyRX, bodyY - bodyRY, bodyRX, bodyY + bodyRY), Path.Direction.CW); c.clipPath(path)
            pF.shader = RadialGradient(-0.08f, bodyY - bodyRY, bodyRX * 1.2f, intArrayOf(0xFF3A3A3A.toInt(), DARK), null, Shader.TileMode.CLAMP)
            c.drawOval(RectF(-bodyRX * 1.15f, bodyY - bodyRY * 1.3f, bodyRX * 1.15f, bodyY - bodyRY * 0.05f), pF); pF.shader = null
            c.restore()
        }
        // Sitting feet in front, soles toward you with brown pads and toe beans.
        if (st > 0.5f && ly < 0.5f && alphaLimbs > 0.05f) {
            for (side in listOf(-1f, 1f)) {
                val fx = side * 0.17f * turn + yw * 0.04f; val fy = -0.075f - (if (bk > 0.5f) (if (side < 0) max(0f, step) else max(0f, -step)) * 2 else 0f)
                fuzzy(c, fx, fy, 0.105f, 0.09f, DARK, 7 + side.toInt(), false)
                pF.color = PAD; c.drawOval(RectF(fx - 0.045f, fy - 0.01f, fx + 0.045f, fy + 0.05f), pF)
                for (k in -1..1) c.drawCircle(fx + k * 0.032f, fy - 0.04f + abs(k) * 0.008f, 0.016f, pF)
            }
        }
        // Arms from the shoulders (behind the head unless reaching toward the face).
        fun armOf(side: Float, spr: Spring) {
            val ax = side * mix(0.2f, 0.25f, ly) * turn; val ay = mix(bodyY - bodyRY * 0.55f, bodyY - 0.02f, ly)
            c.save(); c.translate(ax, ay)
            val ang = if (ly > 0.5f) side * -1.3f else spr.v
            c.rotate(Math.toDegrees(ang.toDouble()).toFloat())
            fuzzy(c, 0f, 0.1f, 0.06f, 0.115f, DARK, 9 + side.toInt(), false)
            c.restore()
        }
        fun towardFace(side: Float, spr: Spring) = if (side < 0) spr.v < -1.5f else spr.v > 1.5f
        if (alphaLimbs > 0.05f) { if (!towardFace(-1f, armL)) armOf(-1f, armL); if (!towardFace(1f, armR)) armOf(1f, armR) }
        // Scarf between head and body.
        if (scarf && cu < 0.5f) { pF.color = 0xFFE9B53A.toInt(); c.drawRoundRect(RectF(-0.22f, headY + headRY * 0.78f, 0.22f, headY + headRY * 0.78f + 0.07f), 0.035f, 0.035f, pF)
            c.drawRoundRect(RectF(0.06f, headY + headRY * 0.85f, 0.14f, headY + headRY * 0.85f + 0.16f), 0.03f, 0.03f, pF) }
        // Head and face.
        c.save(); c.rotate(headTilt.v.coerceIn(-20f, 20f), 0f, headY + headRY)
        fuzzy(c, hx, headY, headRX * turn, headRY, LIGHT, 11, true)
        faceOf(c, hx + yw * 0.1f, headY, yw, now)
        if (music) headphones(c, hx, headY, headRX * turn, headRY)
        if (sunglasses && !asleep && mood != PMood.SAD) shades(c, hx + yw * 0.1f, headY)
        c.restore()
        if (alphaLimbs > 0.05f) { if (towardFace(-1f, armL)) armOf(-1f, armL); if (towardFace(1f, armR)) armOf(1f, armR) }
        // Props in the paws.
        if (cu < 0.5f) when (prop) {
            Prop.BOOK -> book(c, 0f, bodyY + 0.02f)
            Prop.TEA -> tea(c, 0.02f, bodyY, now)
            Prop.HEART -> { pF.color = 0xFFE5394B.toInt(); heart(c, 0f, bodyY + 0.02f, 0.08f) }
            Prop.CAMERA -> camera(c, 0f, headY + 0.02f)
            Prop.NONE -> {}
        }
        // Blanket while asleep.
        if (asleep) {
            pF.color = 0xFFF4B6C2.toInt(); c.drawRoundRect(RectF(-0.42f, bodyY - 0.08f, 0.42f, 0.02f), 0.08f, 0.08f, pF)
            pL.color = 0x55C4788A; pL.strokeWidth = 0.012f; for (k in -2..2) c.drawLine(k * 0.13f, bodyY - 0.05f, k * 0.13f + 0.03f, 0f, pL)
        }
        c.restore()
    }

    private fun faceOf(c: Canvas, fx: Float, hy: Float, yw: Float, now: Long) {
        val f = face
        val blink = if (blinkT < 1f) abs(blinkT * 2 - 1) else 1f
        val open = (f.open * blink).coerceIn(0f, 1.2f)
        val lookDx = if (now < lookUntil) ((lookX - x) / (U * 5f)).coerceIn(-0.018f, 0.018f) else sin(now / 2600f) * 0.008f
        val lookDy = if (mood == PMood.THINKING) -0.012f else if (now < lookUntil) ((lookY - bodyCY()) / (U * 6f)).coerceIn(-0.012f, 0.015f) else 0f
        for (side in listOf(-1f, 1f)) {
            val far = (side * -yw).coerceAtLeast(0f) * 0.3f
            val ex = fx + side * 0.13f * (1 - abs(yw) * 0.2f); val ey = hy + 0.015f
            // Eye patch: a teardrop tilted down and outward.
            c.save(); c.translate(ex, ey); c.rotate(side * 28f); c.scale(1f - far, 1f)
            pF.color = DARK; c.drawOval(RectF(-0.092f, -0.07f, 0.092f, 0.072f), pF)
            c.restore()
            val rx = 0.052f * f.pupil * (1 - far); val ry = 0.056f * f.pupil
            when {
                f.dizzy > 0.5f -> { pL.color = 0xFFF8F6F3.toInt(); pL.strokeWidth = 0.011f; path.reset()
                    for (k in 0..36) { val t = k / 36f * 4 * PI.toFloat(); val r = 0.004f + t * 0.0035f; val px = ex + cos(t + now / 120f) * r; val py = ey + sin(t + now / 120f) * r; if (k == 0) path.moveTo(px, py) else path.lineTo(px, py) }
                    c.drawPath(path, pL) }
                f.happy > 0.5f -> { pL.color = 0xFFF8F6F3.toInt(); pL.strokeWidth = 0.016f; c.drawArc(RectF(ex - rx, ey - ry * 0.5f, ex + rx, ey + ry * 1.0f), 200f, 140f, false, pL) }
                open < 0.15f -> { pL.color = 0xFFF8F6F3.toInt(); pL.strokeWidth = 0.013f; c.drawArc(RectF(ex - rx, ey - ry * 0.7f, ex + rx, ey + ry * 0.5f), 20f, 140f, false, pL) }
                else -> {
                    val oy = ry * open
                    pF.color = 0xFFF8F6F3.toInt(); c.drawOval(RectF(ex - rx + lookDx, ey - oy + lookDy, ex + rx + lookDx, ey + oy + lookDy), pF)
                    pF.shader = RadialGradient(ex + lookDx, ey + lookDy - oy * 0.3f, rx, intArrayOf(0xFF9A6A45.toInt(), 0xFF5B3520.toInt()), null, Shader.TileMode.CLAMP)
                    c.drawOval(RectF(ex - rx * 0.82f + lookDx, ey - oy * 0.86f + lookDy, ex + rx * 0.82f + lookDx, ey + oy * 0.86f + lookDy), pF); pF.shader = null
                    pF.color = 0xFF1A0F0A.toInt(); c.drawOval(RectF(ex - rx * 0.42f + lookDx, ey - oy * 0.45f + lookDy, ex + rx * 0.42f + lookDx, ey + oy * 0.45f + lookDy), pF)
                    pF.color = Color.WHITE
                    c.drawCircle(ex - rx * 0.32f + lookDx, ey - oy * 0.38f + lookDy, rx * 0.32f, pF)
                    c.drawCircle(ex + rx * 0.3f + lookDx, ey + oy * 0.3f + lookDy, rx * 0.14f, pF)
                    // Half-closed lid (mischievous, focused): the patch colour covers the top of the eye.
                    if (f.lid > 0.05f) { pF.color = DARK; c.drawRect(ex - rx * 1.2f, ey - oy * 1.1f, ex + rx * 1.2f, ey - oy + oy * 2 * f.lid * 0.7f, pF) }
                    if (f.tear > 0.3f) { pF.color = Color.argb((f.tear * 200).toInt(), 140, 200, 255); c.drawOval(RectF(ex - 0.012f, ey + oy * 0.7f, ex + 0.012f, ey + oy * 0.7f + 0.03f + sin(now / 400f) * 0.004f), pF) }
                }
            }
            // Brows: small dark marks on the white fur above the patches.
            pL.color = 0xFF4A4A4A.toInt(); pL.strokeWidth = 0.012f
            val by = ey - 0.1f - f.browUp * 0.018f; val tilt = f.browIn * 0.016f * side
            c.drawLine(ex - 0.032f * side * -1, by - tilt, ex + 0.032f * side * -1, by + tilt, pL)
            // Cheeks.
            pF.color = Color.argb((f.blush * 200).toInt().coerceIn(0, 255), Color.red(CHEEK), Color.green(CHEEK), Color.blue(CHEEK))
            c.drawOval(RectF(ex + side * 0.07f - 0.045f, hy + 0.07f, ex + side * 0.07f + 0.045f, hy + 0.1f), pF)
        }
        // Nose.
        val ny = hy + 0.07f
        path.reset(); path.moveTo(fx - 0.028f, ny - 0.012f); path.quadTo(fx, ny - 0.024f, fx + 0.028f, ny - 0.012f); path.quadTo(fx + 0.02f, ny + 0.016f, fx, ny + 0.02f); path.quadTo(fx - 0.02f, ny + 0.016f, fx - 0.028f, ny - 0.012f); path.close()
        pF.color = DARK; c.drawPath(path, pF); pF.color = 0x66FFFFFF; c.drawCircle(fx - 0.008f, ny - 0.01f, 0.006f, pF)
        // Mouth.
        val my = ny + 0.035f; val mw = 0.045f * (1 - abs(yw) * 0.3f)
        pL.color = 0xFF3A2A2A.toInt(); pL.strokeWidth = 0.009f
        c.drawLine(fx, ny + 0.02f, fx, my - 0.004f, pL)
        if (f.mouth > 0.12f) {
            val h = 0.02f + f.mouth * 0.05f
            val w = if (f.round > 0.5f) h * 0.7f else mw * (0.7f + f.smile * 0.3f)
            path.reset()
            if (f.round > 0.5f) path.addOval(RectF(fx - w, my, fx + w, my + h * 1.2f), Path.Direction.CW)
            else { path.moveTo(fx - w, my); path.quadTo(fx, my + 0.004f, fx + w, my); path.quadTo(fx + w * 0.8f, my + h, fx, my + h); path.quadTo(fx - w * 0.8f, my + h, fx - w, my); path.close() }
            pF.color = 0xFF5A1E28.toInt(); c.drawPath(path, pF)
            pF.color = 0xFFFF8FA3.toInt(); c.drawOval(RectF(fx - w * 0.5f, my + h * 0.5f, fx + w * 0.5f, my + h * (if (f.round > 0.5f) 1.1f else 0.95f)), pF)
        } else {
            path.reset()
            when {
                f.wobble > 0.4f -> { path.moveTo(fx - mw, my); for (k in 1..6) path.lineTo(fx - mw + k * mw / 3, my + if (k % 2 == 0) 0f else 0.008f) }
                f.smirk > 0.5f -> { path.moveTo(fx - mw, my + 0.004f); path.quadTo(fx, my + 0.01f, fx + mw * 1.1f, my - 0.014f) }
                else -> { val cv = f.smile * 0.03f; path.moveTo(fx - mw, my - cv * 0.2f); path.quadTo(fx - mw * 0.5f, my + cv, fx, my); path.quadTo(fx + mw * 0.5f, my + cv, fx + mw, my - cv * 0.2f) }
            }
            c.drawPath(path, pL)
        }
    }

    private fun headphones(c: Canvas, hx: Float, hy: Float, rx: Float, ry: Float) {
        pL.color = 0xFF3A3D44.toInt(); pL.strokeWidth = 0.035f
        c.drawArc(RectF(hx - rx * 1.02f, hy - ry * 1.12f, hx + rx * 1.02f, hy + ry * 0.6f), 195f, 150f, false, pL)
        pF.color = 0xFF2A2C31.toInt()
        for (side in listOf(-1f, 1f)) c.drawRoundRect(RectF(hx + side * rx - 0.05f, hy - 0.06f, hx + side * rx + 0.05f, hy + 0.08f), 0.04f, 0.04f, pF)
    }
    private fun shades(c: Canvas, fx: Float, hy: Float) {
        pF.color = 0xEE111111.toInt()
        for (side in listOf(-1f, 1f)) c.drawRoundRect(RectF(fx + side * 0.13f - 0.075f, hy - 0.035f, fx + side * 0.13f + 0.075f, hy + 0.06f), 0.03f, 0.03f, pF)
        pL.color = 0xEE111111.toInt(); pL.strokeWidth = 0.012f; c.drawLine(fx - 0.055f, hy - 0.01f, fx + 0.055f, hy - 0.01f, pL)
        pF.color = 0x44FFFFFF; c.drawRect(fx - 0.19f, hy - 0.025f, fx - 0.15f, hy - 0.005f, pF)
    }
    private fun book(c: Canvas, cx: Float, cy: Float) {
        pF.color = 0xFF6B4423.toInt(); c.drawRoundRect(RectF(cx - 0.13f, cy - 0.06f, cx + 0.13f, cy + 0.08f), 0.015f, 0.015f, pF)
        pF.color = 0xFFF5EFE3.toInt(); c.drawRect(cx - 0.12f, cy - 0.05f, cx - 0.005f, cy + 0.07f, pF); c.drawRect(cx + 0.005f, cy - 0.05f, cx + 0.12f, cy + 0.07f, pF)
        pL.color = 0x55806040; pL.strokeWidth = 0.006f; for (k in 0..3) { val ly = cy - 0.03f + k * 0.022f; c.drawLine(cx - 0.1f, ly, cx - 0.02f, ly, pL); c.drawLine(cx + 0.02f, ly, cx + 0.1f, ly, pL) }
    }
    private fun tea(c: Canvas, cx: Float, cy: Float, now: Long) {
        pF.color = 0xFFF2EBE0.toInt(); c.drawRoundRect(RectF(cx - 0.05f, cy - 0.05f, cx + 0.05f, cy + 0.05f), 0.02f, 0.02f, pF)
        pL.color = 0xFFF2EBE0.toInt(); pL.strokeWidth = 0.015f; c.drawArc(RectF(cx + 0.03f, cy - 0.025f, cx + 0.08f, cy + 0.025f), -90f, 180f, false, pL)
        pF.color = 0xFF8A5A3A.toInt(); c.drawOval(RectF(cx - 0.042f, cy - 0.055f, cx + 0.042f, cy - 0.035f), pF)
        pL.color = 0x88FFFFFF.toInt(); pL.strokeWidth = 0.008f
        for (k in 0..1) { val o = sin(now / 300f + k) * 0.01f; path.reset(); path.moveTo(cx - 0.015f + k * 0.03f, cy - 0.07f); path.quadTo(cx - 0.03f + k * 0.03f + o, cy - 0.11f, cx - 0.01f + k * 0.03f, cy - 0.15f); c.drawPath(path, pL) }
    }
    private fun camera(c: Canvas, cx: Float, cy: Float) {
        pF.color = 0xFF2B2B2E.toInt(); c.drawRoundRect(RectF(cx - 0.13f, cy - 0.07f, cx + 0.13f, cy + 0.08f), 0.025f, 0.025f, pF)
        pF.color = 0xFF54575E.toInt(); c.drawCircle(cx, cy + 0.005f, 0.055f, pF)
        pF.color = 0xFF121316.toInt(); c.drawCircle(cx, cy + 0.005f, 0.035f, pF)
        pF.color = 0x88FFFFFF.toInt(); c.drawCircle(cx - 0.012f, cy - 0.008f, 0.01f, pF)
        pF.color = 0xFFD9D9D9.toInt(); c.drawRect(cx + 0.07f, cy - 0.095f, cx + 0.11f, cy - 0.07f, pF)
    }
    private fun heart(c: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset(); path.moveTo(cx, cy + r * 0.9f)
        path.cubicTo(cx - r * 1.6f, cy - r * 0.2f, cx - r * 0.6f, cy - r * 1.3f, cx, cy - r * 0.4f)
        path.cubicTo(cx + r * 0.6f, cy - r * 1.3f, cx + r * 1.6f, cy - r * 0.2f, cx, cy + r * 0.9f); c.drawPath(path, pF)
    }

    // Particles: 0 heart, 1 note, 2 z, 3 sparkle, 5 dizzy star.
    private fun particles(c: Canvas, now: Long, dt: Float) {
        val it = bits.iterator()
        while (it.hasNext()) {
            val b = it.next(); val age = (now - b.born).toFloat() / b.life
            if (age >= 1f) { it.remove(); continue }
            b.x += b.vx * dt; b.y += b.vy * dt
            val a = (255 * (1 - age)).toInt(); val sz = Theme.dp(14) * (0.6f + age * 0.6f)
            when (b.kind) {
                0 -> { pF.color = Color.argb(a, 255, 92, 120); heart(c, b.x, b.y, sz * 0.7f) }
                1 -> { pT.color = Color.argb(a, 60, 60, 70); pT.textSize = sz * 1.4f; c.drawText("♪", b.x, b.y, pT) }
                2 -> { pT.color = Color.argb(a, 230, 236, 255); pT.textSize = sz * 1.2f; c.drawText("z", b.x + age * Theme.dp(20), b.y, pT) }
                3 -> { pL.color = Color.argb(a, 255, 200, 70); pL.strokeWidth = Theme.dp(2); c.drawLine(b.x - sz * 0.4f, b.y, b.x + sz * 0.4f, b.y, pL); c.drawLine(b.x, b.y - sz * 0.4f, b.x, b.y + sz * 0.4f, pL) }
                5 -> { pF.color = Color.argb(a, 255, 214, 92); val ox = x + cos(now / 200f + b.born % 7) * U * scaleAt(depth) * 0.3f; val oy = bodyCY() - U * scaleAt(depth) * 0.5f + sin(now / 200f + b.born % 7) * U * 0.05f
                    path.reset(); for (k in 0 until 10) { val an = -PI / 2 + k * PI / 5; val rr = if (k % 2 == 0) sz * 0.45f else sz * 0.2f; val px = ox + (cos(an) * rr).toFloat(); val py = oy + (sin(an) * rr).toFloat(); if (k == 0) path.moveTo(px, py) else path.lineTo(px, py) }
                    path.close(); c.drawPath(path, pF) }
            }
        }
    }

    private fun hud(c: Canvas, now: Long) {
        pT.setShadowLayer(Theme.dp(6), 0f, 0f, 0x66000000)
        pT.color = Color.WHITE; pT.textSize = Theme.dp(26); pT.typeface = Type.semibold; c.drawText("Pompom", width / 2f, Theme.dp(88), pT)
        pT.textSize = Theme.dp(14); pT.typeface = Type.medium; c.drawText(mood.line, width / 2f, Theme.dp(112), pT)
        if (prefs.json("pompom").optInt("visits") <= 3) { pT.textSize = Theme.dp(13); c.drawText("Tap, hold, drag, throw, swipe or double-tap", width / 2f, height - Theme.dp(28), pT) }
        pT.clearShadowLayer()
        val s = U * scaleAt(depth)
        mood.mark?.let { m -> if (now < moodUntil && m != "z") { pT.color = 0xFF3A3A40.toInt(); pT.textSize = Theme.dp(22); pT.typeface = Type.semibold; c.drawText(m, x + s * 0.34f, bodyCY() - s * 0.62f, pT) } }
        bubble?.takeIf { now < bubbleUntil }?.let { t ->
            val bx = x + s * 0.45f; val by = bodyCY() - s * 0.78f
            pT.textSize = Theme.dp(15); pT.typeface = Type.medium; val w = pT.measureText(t) + Theme.dp(20)
            pF.color = 0xF2FFFFFF.toInt(); c.drawRoundRect(RectF(bx - w / 2, by - Theme.dp(18), bx + w / 2, by + Theme.dp(10)), Theme.dp(14), Theme.dp(14), pF)
            pT.color = 0xFF2A2A2E.toInt(); c.drawText(t, bx, by, pT)
        }
    }
    @Suppress("unused") private val unusedShadow = SHADOW
}
