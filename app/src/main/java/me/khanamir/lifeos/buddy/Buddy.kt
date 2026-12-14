package me.khanamir.lifeos.buddy

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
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
import android.widget.FrameLayout
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** The very last page: Radi lives here. */
class BuddyPage(ctx: Context) : FrameLayout(ctx) {
    private val view = BuddyView(ctx)
    init { addView(view, LayoutParams(-1, -1)) }
    /** True while this page is the one on screen; the animation and the tilt sensor run only then. */
    var visibleNow = false
        set(v) { if (field != v) { field = v; view.setActive(v) } }
}

/** A value that chases a target like a spring: gives the squash, sway and leaf bounce their life. */
private class Spring(var v: Float = 0f, val k: Float = 180f, val damp: Float = 14f) {
    var vel = 0f; var target = 0f
    fun step(dt: Float) { val a = (target - v) * k - vel * damp; vel += a * dt; v += vel * dt }
    fun kick(impulse: Float) { vel += impulse }
}

/** Everything a face can do, as numbers, so expressions blend smoothly into each other. */
private class Face(
    var eyeOpen: Float = 1f,      // 0 closed .. 1 open
    var happyEyes: Float = 0f,    // 0 round eyes .. 1 "^ ^" arcs
    var pupil: Float = 1f,        // eye size
    var brow: Float = 0f,         // -1 worried/sad .. 1 raised
    var browTilt: Float = 0f,     // -1 angry .. 1 sad
    var smile: Float = 0.5f,      // -1 frown .. 1 big smile
    var mouthOpen: Float = 0f,    // 0 closed .. 1 wide open
    var mouthRound: Float = 0f,   // 1 = "o"
    var wobble: Float = 0f,       // wavy, scared mouth
    var blush: Float = 0.15f,
    var dizzy: Float = 0f,        // spiral eyes
) {
    fun lerpTo(t: Face, a: Float) {
        eyeOpen += (t.eyeOpen - eyeOpen) * a; happyEyes += (t.happyEyes - happyEyes) * a; pupil += (t.pupil - pupil) * a
        brow += (t.brow - brow) * a; browTilt += (t.browTilt - browTilt) * a; smile += (t.smile - smile) * a
        mouthOpen += (t.mouthOpen - mouthOpen) * a; mouthRound += (t.mouthRound - mouthRound) * a; wobble += (t.wobble - wobble) * a
        blush += (t.blush - blush) * a; dizzy += (t.dizzy - dizzy) * a
    }
}

private enum class Mood(val line: String, val face: Face) {
    CALM("Just hanging out", Face()),
    HAPPY("Happy to see you", Face(smile = 0.9f, blush = 0.3f, brow = 0.3f)),
    GIGGLE("Hehe, that tickles", Face(happyEyes = 1f, smile = 1f, mouthOpen = 0.45f, blush = 0.45f, brow = 0.4f)),
    LAUGH("Can't stop laughing", Face(happyEyes = 1f, smile = 1f, mouthOpen = 1f, blush = 0.6f, brow = 0.6f)),
    SHY("Okay, that's enough", Face(eyeOpen = 0.75f, smile = 0.45f, blush = 1f, brow = -0.2f, browTilt = 0.6f, pupil = 0.85f)),
    SURPRISED("Oh!", Face(eyeOpen = 1.15f, pupil = 0.8f, brow = 1f, smile = 0f, mouthOpen = 0.55f, mouthRound = 1f, blush = 0.2f)),
    SCARED("Put me down, put me down", Face(eyeOpen = 1.1f, pupil = 0.7f, brow = -0.3f, browTilt = 1f, smile = -0.3f, mouthOpen = 0.35f, wobble = 1f, blush = 0.1f)),
    DIZZY("The world is spinning", Face(dizzy = 1f, smile = 0.1f, mouthOpen = 0.25f, wobble = 0.6f)),
    CONTENT("Mmm, more of that", Face(happyEyes = 1f, eyeOpen = 0.9f, smile = 0.8f, blush = 0.7f, brow = 0.2f)),
    SLEEPY("Zzz", Face(eyeOpen = 0f, smile = 0.2f, blush = 0.25f, brow = -0.1f)),
    GRUMPY("Five more minutes", Face(eyeOpen = 0.45f, smile = -0.4f, brow = -0.4f, browTilt = -0.8f, blush = 0.2f)),
    CURIOUS("What's over there?", Face(eyeOpen = 1.05f, pupil = 1.05f, brow = 0.7f, browTilt = 0.3f, smile = 0.3f, mouthRound = 0.4f, mouthOpen = 0.15f)),
    DANCE("This is my song", Face(happyEyes = 0.6f, smile = 1f, mouthOpen = 0.35f, blush = 0.4f, brow = 0.5f)),
}

/**
 * Radi. Drawn in its own unit space (1 unit = body height), then placed with translate/scale/rotate, so the
 * shading gradients are built once and follow the body. Depth comes from walking toward or away from you
 * (it grows and shrinks), the turn of the face, a soft ground shadow, and the scene's parallax as you tilt.
 */
class BuddyView(ctx: Context) : View(ctx), SensorEventListener {
    private val prefs = Prefs.get(ctx)
    private var active = false
    private val sm = ctx.getSystemService(SensorManager::class.java)

    // ---- World and body state ----
    private var U = 0f                          // body height in pixels at depth 1
    private var x = 0f; private var depth = 0.6f // depth 0 far .. 1 near
    private var lift = 0f; private var vLift = 0f // height above the ground, px (up positive)
    private var vx = 0f
    private var held = false; private var heldX = 0f; private var heldY = 0f; private var throwVX = 0f; private var throwVY = 0f
    private var airborne = false; private var fallFrom = 0f
    private val squash = Spring(0f, 260f, 12f)
    private val tilt = Spring(0f, 120f, 10f)
    private val yaw = Spring(0f, 60f, 11f)
    private val leafA = Spring(0f, 90f, 5f)        // leaves lag behind movement
    private val leafB = Spring(0f, 70f, 4f)
    private val armL = Spring(0f, 80f, 9f); private val armR = Spring(0f, 80f, 9f)
    private var spin = 0f; private var spinning = false
    private var walkTo: Float? = null; private var walkDepthTo = 0.6f
    private var stepPhase = 0f
    private var lookX = 0f; private var lookY = 0f; private var lookUntil = 0L

    // ---- Mood ----
    private var mood = Mood.CALM; private var moodUntil = 0L
    private val face = Face()
    private var blinkAt = 0L; private var blinkT = 1f
    private val taps = ArrayList<Long>()
    private var lastTap = 0L
    private var petting = false; private var downAt = 0L; private var downX = 0f; private var downY = 0f; private var moved = false
    private var idleSince = SystemClock.uptimeMillis()
    private var asleep = false
    private var musicAt = 0L; private var music = false
    private var dizzyUntil = 0L
    private var tiltX = 0f; private var tiltY = 0f; private var lastAccel = 0f; private var shakeAt = 0L

    // ---- Particles: hearts, notes, z's, stars, sparkles ----
    private class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, val kind: Int, val born: Long, val life: Long)
    private val bits = ArrayList<Bit>()
    private var bubble: String? = null; private var bubbleUntil = 0L

    // ---- Paints and shaders (in body units) ----
    private val pBody = Paint(Paint.ANTI_ALIAS_FLAG); private val pCream = Paint(Paint.ANTI_ALIAS_FLAG); private val pSpec = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pLeaf = Paint(Paint.ANTI_ALIAS_FLAG); private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val body = Path().apply {
        moveTo(0f, -0.52f)
        cubicTo(0.34f, -0.54f, 0.56f, -0.28f, 0.54f, 0f)
        cubicTo(0.52f, 0.28f, 0.24f, 0.5f, 0.05f, 0.62f)
        cubicTo(0.02f, 0.645f, -0.02f, 0.645f, -0.05f, 0.62f)
        cubicTo(-0.24f, 0.5f, -0.52f, 0.28f, -0.54f, 0f)
        cubicTo(-0.56f, -0.28f, -0.34f, -0.54f, 0f, -0.52f)
        close()
    }
    private val leaf = Path().apply { moveTo(0f, 0f); cubicTo(-0.16f, -0.18f, -0.14f, -0.7f, 0f, -1f); cubicTo(0.14f, -0.7f, 0.16f, -0.18f, 0f, 0f); close() }
    private val tmp = Path()

    init {
        isClickable = true
        pBody.shader = RadialGradient(-0.2f, -0.26f, 0.95f, intArrayOf(0xFFFFA3C4.toInt(), 0xFFEA3F78.toInt(), 0xFFA0204F.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        pCream.shader = LinearGradient(0f, 0.12f, 0f, 0.62f, intArrayOf(0x00F7EDE0, 0xF0F7EDE0.toInt()), null, Shader.TileMode.CLAMP)
        pSpec.shader = RadialGradient(-0.22f, -0.3f, 0.17f, intArrayOf(0xA8FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        pRim.shader = LinearGradient(-0.2f, 0f, 0.56f, 0f, intArrayOf(0x00FFD6E5, 0x00FFD6E5, 0xB0FFD6E5.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        pRim.strokeWidth = 0.022f
        pLeaf.shader = LinearGradient(0f, 0f, 0f, -1f, intArrayOf(0xFF2F8F4E.toInt(), 0xFF6FD08C.toInt()), null, Shader.TileMode.CLAMP)
        pText.typeface = Type.medium
        blinkAt = SystemClock.uptimeMillis() + 2500
    }

    fun setActive(on: Boolean) {
        if (active == on) return
        active = on
        if (on) {
            sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            val o = prefs.json("radi"); val away = System.currentTimeMillis() - o.optLong("seen")
            o.put("seen", System.currentTimeMillis()).put("visits", o.optInt("visits") + 1); prefs.setJson("radi", o)
            if (asleep) { /* stays asleep until touched */ } else if (away > 60_000) greet()
            last = 0L; postInvalidateOnAnimation()
        } else sm?.unregisterListener(this)
    }
    override fun onDetachedFromWindow() { sm?.unregisterListener(this); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        U = min(w, h) * 0.36f
        if (x == 0f) x = w / 2f
    }

    // ---- Geometry of the scene ----
    private fun groundTop() = height * 0.6f
    private fun groundY(d: Float) = groundTop() + (height * 0.9f - groundTop()) * d
    private fun scaleAt(d: Float) = 0.62f + 0.48f * d
    private fun centerY(): Float = groundY(depth) - U * scaleAt(depth) * 0.62f - lift
    private fun hit(px: Float, py: Float) = hypot(px - x, (py - centerY()) * 0.9f) < U * scaleAt(depth) * 0.6f
    private fun onLeaves(px: Float, py: Float) = abs(px - x) < U * scaleAt(depth) * 0.35f && py < centerY() - U * scaleAt(depth) * 0.45f && py > centerY() - U * scaleAt(depth) * 1.15f

    // ---- Moods ----
    private fun setMood(m: Mood, ms: Long) { mood = m; moodUntil = SystemClock.uptimeMillis() + ms }
    private fun say(t: String, ms: Long = 1600) { bubble = t; bubbleUntil = SystemClock.uptimeMillis() + ms }
    private fun greet() { setMood(Mood.HAPPY, 2600); armR.target = -2.2f; armR.kick(-12f); say(if (LocalTime.now().hour < 12) "morning" else "hi"); hop(0.5f) }
    private fun hop(power: Float) { if (!airborne && !held) { vLift = U * 4.2f * power; airborne = true; fallFrom = 0f; squash.kick(-3f * power) } }
    private fun spawn(kind: Int, n: Int) {
        val now = SystemClock.uptimeMillis(); val s = scaleAt(depth)
        repeat(n) {
            bits.add(Bit(x + (Math.random().toFloat() - 0.5f) * U * s * 0.6f, centerY() - U * s * 0.5f, (Math.random().toFloat() - 0.5f) * Theme.dp(60),
                -Theme.dp(50 + (Math.random() * 60).toFloat()), kind, now, 1300L + (Math.random() * 500).toLong()))
        }
    }

    // ---- Touch ----
    private var lastMoveT = 0L; private var lastMoveX = 0f; private var lastMoveY = 0f
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(hit(e.x, e.y))
                downAt = now; downX = e.x; downY = e.y; moved = false; idleSince = now
                lookX = e.x; lookY = e.y; lookUntil = now + 2500
                if (asleep) { asleep = false; setMood(Mood.GRUMPY, 2200); say("...huh"); squash.kick(2f); haptic(false); return true }
                if (hit(e.x, e.y)) postDelayed(petCheck, 480)
            }
            MotionEvent.ACTION_MOVE -> {
                lookX = e.x; lookY = e.y; lookUntil = now + 2500
                if (!moved && hypot(e.x - downX, e.y - downY) > Theme.dp(10)) {
                    moved = true; removeCallbacks(petCheck)
                    if (petting) { petting = false }
                    if (hit(downX, downY) && !held) { held = true; airborne = false; walkTo = null; setMood(Mood.SCARED, 60_000); haptic(true) }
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
                if (petting) { petting = false; setMood(Mood.HAPPY, 1800); return true }
                if (!moved && e.actionMasked == MotionEvent.ACTION_UP) tap(e.x, e.y, now)
            }
        }
        return true
    }
    private val petCheck = Runnable { if (!moved && !held) { petting = true; setMood(Mood.CONTENT, 60_000); haptic(false) } }

    private fun tap(px: Float, py: Float, now: Long) {
        if (onLeaves(px, py)) {
            leafA.kick(9f); leafB.kick(-8f); setMood(Mood.SURPRISED, 900); squash.kick(3f); haptic(false)
            postDelayed({ if (mood == Mood.SURPRISED) setMood(Mood.GIGGLE, 1200) }, 850); return
        }
        if (hit(px, py)) {
            if (now - lastTap < 320) { spinJump(); lastTap = 0L; return }
            lastTap = now
            taps.add(now); taps.removeAll { now - it > 2200 }
            squash.kick(4f + taps.size); tilt.kick(if (px < x) -60f else 60f); haptic(false)
            when {
                taps.size >= 7 -> { setMood(Mood.SHY, 3200); yaw.target = if (px < x) 0.9f else -0.9f; say("stop it", 1800); spawn(4, 3) }
                taps.size >= 4 -> { setMood(Mood.LAUGH, 1800); spawn(3, 4) }
                else -> { setMood(Mood.GIGGLE, 1300); spawn(3, 1) }
            }
            return
        }
        if (py > groundTop() - Theme.dp(30)) {
            walkTo = px.coerceIn(U * 0.4f, width - U * 0.4f)
            walkDepthTo = ((py - groundTop()) / (height * 0.9f - groundTop())).coerceIn(0f, 1f)
            setMood(Mood.CURIOUS, 1800)
        } else { lookX = px; lookY = py; lookUntil = now + 2000; setMood(Mood.CURIOUS, 1200) }
    }
    private fun spinJump() { spinning = true; spin = 0f; hop(1f); setMood(Mood.LAUGH, 1600); spawn(3, 5); haptic(true) }
    private fun release() {
        held = false; airborne = true
        // Work out the depth and height from where it was let go.
        fallFrom = lift
        vx = throwVX.coerceIn(-Theme.dp(2400), Theme.dp(2400)); vLift = (-throwVY).coerceIn(-Theme.dp(3000), Theme.dp(3000))
        setMood(Mood.SCARED, 2000)
    }
    private fun haptic(strong: Boolean) = performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)

    // ---- Tilt and shake ----
    override fun onSensorChanged(e: SensorEvent) {
        tiltX += (e.values[0] - tiltX) * 0.08f; tiltY += (e.values[1] - tiltY) * 0.08f
        val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
        val now = SystemClock.uptimeMillis()
        if (abs(m - lastAccel) > 14f && now - shakeAt > 1500 && !held) {
            shakeAt = now; dizzyUntil = now + 2600; setMood(Mood.DIZZY, 2600); spawn(5, 4); squash.kick(6f); asleep = false
        }
        lastAccel = m
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    // ---- The frame ----
    private var last = 0L
    override fun onDraw(c: Canvas) {
        if (U == 0f) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceIn(0f, 0.05f); last = now
        try { update(dt, now); scene(c, now); radi(c, now); particles(c, now, dt); hud(c, now) } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("radi", e) }
        if (active && isShown) { if (me.khanamir.lifeos.data.Power.calm(context)) postInvalidateDelayed(33) else postInvalidateOnAnimation() }
    }

    private fun update(dt: Float, now: Long) {
        // Music: dance while anything plays (checked every two seconds).
        if (now - musicAt > 2000) { musicAt = now; music = try { me.khanamir.lifeos.standby.PlayingNow.any(context) } catch (e: Exception) { false } }
        // Sleep late at night after a quiet spell.
        val h = LocalTime.now().hour
        if (!asleep && (h >= 23 || h < 6) && now - idleSince > 25_000 && !held && !music) { asleep = true; setMood(Mood.SLEEPY, Long.MAX_VALUE / 4) }
        if (now > moodUntil) mood = when { asleep -> Mood.SLEEPY; music -> Mood.DANCE; now < dizzyUntil -> Mood.DIZZY; else -> Mood.CALM }
        if (asleep && now % 1400 < 20) spawn(2, 1)

        val s = scaleAt(depth)
        if (held) {
            // Dangling under the finger: the body hangs a little below it and swings.
            val targetX = heldX; val targetCy = heldY + U * s * 0.25f
            x += (targetX - x) * min(1f, dt * 22f)
            lift = (groundY(depth) - U * s * 0.62f - targetCy).coerceAtLeast(0f)
            tilt.target = (throwVX / Theme.dp(80)).coerceIn(-25f, 25f)
            armL.target = 2.6f + sin(now / 70f) * 0.5f; armR.target = -2.6f + sin(now / 70f + 1) * 0.5f
            leafA.target = -throwVX / Theme.dp(40); leafB.target = -throwVX / Theme.dp(55)
        } else if (airborne) {
            vLift -= Theme.dp(2600) * dt; lift += vLift * dt; x += vx * dt
            fallFrom = max(fallFrom, lift)
            if (x < U * 0.4f) { x = U * 0.4f; vx = -vx * 0.5f; squash.kick(3f) } else if (x > width - U * 0.4f) { x = width - U * 0.4f; vx = -vx * 0.5f; squash.kick(3f) }
            if (spinning) { spin += dt * 720f; if (spin >= 360f) { spin = 0f; spinning = false } }
            leafA.target = vLift / Theme.dp(500); leafB.target = vLift / Theme.dp(650)
            if (lift <= 0f) {
                lift = 0f
                val impact = -vLift
                squash.kick(min(14f, impact / Theme.dp(120)))
                if (impact > Theme.dp(700) && abs(vLift) > 1f) { vLift = impact * 0.32f; vx *= 0.6f; haptic(true) }
                else {
                    airborne = false; vLift = 0f; vx = 0f; spinning = false; spin = 0f
                    if (fallFrom > U * 1.1f) { dizzyUntil = now + 2200; setMood(Mood.DIZZY, 2200); spawn(5, 5) }
                    else if (mood == Mood.SCARED) setMood(Mood.HAPPY, 1500)
                }
                leafA.kick(-6f); leafB.kick(-5f)
            }
            tilt.target = (vx / Theme.dp(60)).coerceIn(-20f, 20f)
        } else {
            val tx = walkTo
            if (tx != null && !petting) {
                val dir = sign(tx - x); val sp = U * 1.25f
                x += dir * min(abs(tx - x), sp * dt)
                depth += (walkDepthTo - depth) * min(1f, dt * 1.6f)
                stepPhase += dt * 9f
                yaw.target = dir * 0.85f; tilt.target = dir * 6f
                if (abs(tx - x) < 2f && abs(walkDepthTo - depth) < 0.02f) { walkTo = null; yaw.target = 0f; tilt.target = 0f }
            } else if (mood == Mood.DANCE) {
                val beat = now / 500f
                lift = abs(sin(beat * PI.toFloat())) * U * 0.12f
                tilt.target = sin(beat * PI.toFloat()) * 12f; yaw.target = sin(beat * PI.toFloat() / 2) * 0.6f
                armL.target = 2.2f + sin(beat * PI.toFloat()) * 0.8f; armR.target = -2.2f + sin(beat * PI.toFloat()) * 0.8f
                if (now % 900 < 20) spawn(1, 1)
            } else {
                lift *= 0.8f
                tilt.target = 0f
                if (now > lookUntil) yaw.target = 0f
                // Wander now and then when nobody's touching.
                if (!asleep && now - idleSince > 7000 && Math.random() < dt * 0.12) { walkTo = U * 0.5f + Math.random().toFloat() * (width - U); walkDepthTo = Math.random().toFloat(); idleSince = now }
            }
            if (mood != Mood.DANCE && !(mood == Mood.HAPPY && armR.target < -1f)) { armL.target = if (petting) -0.6f else 0.5f; armR.target = if (petting) 0.6f else -0.5f }
            if (mood == Mood.HAPPY && now > moodUntil - 1200) armR.target = -0.5f
            if (mood == Mood.HAPPY && armR.target < -1f) armR.target = -2.2f + sin(now / 110f) * 0.6f
            leafA.target = sin(now / 900f) * 0.12f; leafB.target = sin(now / 1100f + 1) * 0.12f
        }
        if (petting && now % 380 < 20) spawn(0, 1)
        if (mood == Mood.LAUGH) tilt.target += sin(now / 45f) * 6f
        // Look at the finger, or glance around.
        if (now < lookUntil && !held) yaw.target = ((lookX - x) / (U * 2.2f)).coerceIn(-0.8f, 0.8f)
        // Breathing squash.
        squash.target = if (asleep) sin(now / 900f) * 0.04f else sin(now / 1300f) * 0.02f
        listOf(squash, tilt, yaw, leafA, leafB, armL, armR).forEach { it.step(dt) }
        // Blink.
        if (now > blinkAt) { blinkT = 0f; blinkAt = now + 1800 + (Math.random() * 4200).toLong() }
        blinkT = min(1f, blinkT + dt * 9f)
        face.lerpTo(mood.face, min(1f, dt * 10f))
    }

    // ---- Scene: sky by time of day, two hill layers with tilt parallax, ground with depth ----
    private fun scene(c: Canvas, now: Long) {
        val h = LocalTime.now().hour + LocalTime.now().minute / 60f
        val night = h < 6 || h >= 19.5f; val dusk = h in 17f..19.5f || h in 5f..7f
        val top = when { night -> 0xFF0B1022.toInt(); dusk -> 0xFF3B2A55.toInt(); else -> 0xFF8EC9F0.toInt() }
        val bottom = when { night -> 0xFF1D2547.toInt(); dusk -> 0xFFF2A07B.toInt(); else -> 0xFFDDF0FA.toInt() }
        pFill.shader = LinearGradient(0f, 0f, 0f, groundTop(), top, bottom, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, width.toFloat(), groundTop() + 2, pFill); pFill.shader = null
        if (night) { pFill.color = 0xCCFFFFFF.toInt(); for (i in 0 until 40) { val sx = (i * 9973 % 1000) / 1000f * width; val sy = (i * 7919 % 1000) / 1000f * groundTop() * 0.8f; val tw = 0.5f + 0.5f * sin(now / 600f + i); c.drawCircle(sx, sy, Theme.dp(1f + (i % 3) * 0.5f) * tw, pFill) } }
        else { pFill.color = if (dusk) 0xFFFFC27A.toInt() else 0xFFFFE9A8.toInt(); c.drawCircle(width * 0.8f - tiltX * Theme.dp(2), groundTop() * 0.28f, Theme.dp(26), pFill) }
        // Far and near hills move against the tilt for depth.
        hill(c, groundTop() - Theme.dp(70), Theme.dp(60), if (night) 0xFF22305A.toInt() else 0xFF9CCB9A.toInt(), tiltX * Theme.dp(3), 0.0035f)
        hill(c, groundTop() - Theme.dp(30), Theme.dp(46), if (night) 0xFF1B2A44.toInt() else 0xFF6DB36E.toInt(), tiltX * Theme.dp(7), 0.006f)
        pFill.shader = LinearGradient(0f, groundTop(), 0f, height.toFloat(), if (night) 0xFF20402C.toInt() else 0xFF7CC576.toInt(), if (night) 0xFF0E2016.toInt() else 0xFF3F8D46.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, groundTop(), width.toFloat(), height.toFloat(), pFill); pFill.shader = null
        // Grass tufts, smaller further back.
        pLine.color = if (night) 0x5590C79A else 0x8830753A.toInt()
        for (i in 0 until 26) {
            val d = (i * 37 % 100) / 100f; val gx = (i * 613 % 1000) / 1000f * width + tiltX * Theme.dp(10) * d; val gy = groundY(d); val sz = Theme.dp(6) * scaleAt(d)
            pLine.strokeWidth = Theme.dp(1.5f) * scaleAt(d)
            val sway = sin(now / 800f + i) * sz * 0.3f
            c.drawLine(gx, gy, gx - sz * 0.5f + sway, gy - sz * 1.6f, pLine); c.drawLine(gx, gy, gx + sway, gy - sz * 2f, pLine); c.drawLine(gx, gy, gx + sz * 0.5f + sway, gy - sz * 1.5f, pLine)
        }
    }
    private fun hill(c: Canvas, base: Float, amp: Float, col: Int, shift: Float, freq: Float) {
        tmp.reset(); tmp.moveTo(0f, groundTop() + 2)
        var xx = 0f; while (xx <= width + 20) { tmp.lineTo(xx, base - amp * (0.5f + 0.5f * sin((xx + shift) * freq * 6.28f / 6.28f * 1f + 1.3f))); xx += 20f }
        tmp.lineTo(width.toFloat(), groundTop() + 2); tmp.close(); pFill.color = col; c.drawPath(tmp, pFill)
    }

    // ---- Radi ----
    private fun radi(c: Canvas, now: Long) {
        val s = scaleAt(depth) * U
        val gy = groundY(depth)
        // Ground shadow: smaller and fainter the higher it is.
        val up = (lift / (U * 1.5f)).coerceIn(0f, 1f)
        pFill.shader = RadialGradient(x, gy, s * 0.42f * (1 - up * 0.5f), intArrayOf(Color.argb((110 * (1 - up * 0.7f)).toInt(), 0, 0, 0), 0), null, Shader.TileMode.CLAMP)
        c.save(); c.scale(1f, 0.28f, x, gy); c.drawCircle(x, gy, s * 0.42f * (1 - up * 0.5f), pFill); c.restore(); pFill.shader = null

        val sq = squash.v.coerceIn(-0.35f, 0.35f) * 0.06f / 0.06f
        val sx = 1f + sq * 0.6f; val syy = 1f - sq * 0.6f
        val cy = gy - s * 0.62f * syy - lift
        c.save()
        c.translate(x, cy + s * 0.62f * syy)                           // pivot at the feet
        c.rotate(tilt.v.coerceIn(-40f, 40f) + spin + tiltX * -1.2f)
        c.scale(s * sx, s * syy)
        c.translate(0f, -0.62f)
        val yw = yaw.v.coerceIn(-1f, 1f)
        val turn = 1f - abs(yw) * 0.12f                               // a little narrower when turned: reads as a rounded 3D body

        // Feet (behind the body), stepping while walking or kicking while held.
        val stepA = if (walkTo != null) sin(stepPhase) * 0.06f else if (held) sin(now / 60f) * 0.08f else 0f
        foot(c, -0.17f * turn + yw * 0.05f, 0.6f - max(0f, stepA)); foot(c, 0.17f * turn + yw * 0.05f, 0.6f - max(0f, -stepA))
        // Root tail.
        pLine.color = 0xFFF1E2D0.toInt(); pLine.strokeWidth = 0.025f
        tmp.reset(); tmp.moveTo(0f, 0.62f); tmp.quadTo(0.02f + yw * 0.03f, 0.72f, 0.09f + sin(now / 700f) * 0.02f, 0.76f); c.drawPath(tmp, pLine)
        // Leaves: three, springing behind the movement.
        leafOf(c, -0.45f + leafA.v * 0.5f + yw * 0.1f, 0.48f, -0.06f)
        leafOf(c, 0.42f + leafB.v * 0.5f + yw * 0.1f, 0.46f, 0.06f)
        leafOf(c, (leafA.v + leafB.v) * 0.3f + yw * 0.12f, 0.58f, 0f)
        // Arms (behind body edges).
        arm(c, -0.5f * turn, 0.02f, armL.v)
        arm(c, 0.5f * turn, 0.02f, armR.v)
        // Body with shading: base colour, cream towards the root, specular highlight, rim light.
        c.save(); c.scale(turn, 1f)
        c.drawPath(body, pBody); c.drawPath(body, pCream)
        c.drawCircle(-0.22f, -0.3f, 0.17f, pSpec)
        c.drawPath(body, pRim)
        c.restore()
        faceOf(c, yw, now)
        c.restore()
    }
    private fun foot(c: Canvas, fx: Float, fy: Float) { pFill.color = 0xFFC92E63.toInt(); c.drawOval(RectF(fx - 0.09f, fy - 0.045f, fx + 0.09f, fy + 0.045f), pFill) }
    private fun arm(c: Canvas, ax: Float, ay: Float, a: Float) {
        c.save(); c.translate(ax, ay); c.rotate(Math.toDegrees(a.toDouble()).toFloat())
        pFill.color = 0xFFD8346C.toInt(); c.drawRoundRect(RectF(-0.045f, -0.02f, 0.045f, 0.2f), 0.045f, 0.045f, pFill)
        c.restore()
    }
    private fun leafOf(c: Canvas, ang: Float, len: Float, dx: Float) {
        c.save(); c.translate(dx, -0.49f); c.rotate(Math.toDegrees(ang.toDouble()).toFloat()); c.scale(len, len)
        c.drawPath(leaf, pLeaf)
        pLine.color = 0x6631683E; pLine.strokeWidth = 0.02f; c.drawLine(0f, 0f, 0f, -0.82f, pLine)
        c.restore()
    }

    private fun faceOf(c: Canvas, yw: Float, now: Long) {
        val f = face
        val fx = yw * 0.16f                       // the face slides with the turn
        val lookDx = if (now < lookUntil) ((lookX - x) / (U * 4f)).coerceIn(-0.03f, 0.03f) else sin(now / 2300f) * 0.012f
        val lookDy = if (now < lookUntil) ((lookY - centerY()) / (U * 4f)).coerceIn(-0.02f, 0.03f) else 0f
        val blink = if (blinkT < 1f) abs(blinkT * 2 - 1) else 1f
        val open = (f.eyeOpen * blink).coerceIn(0f, 1.2f)
        for (side in listOf(-1f, 1f)) {
            val near = 1f - (side * -yw).coerceAtLeast(0f) * 0.35f      // the far eye shrinks a little as it turns away
            val ex = fx + side * 0.17f * (1f - abs(yw) * 0.25f); val ey = -0.1f
            val rx = 0.072f * f.pupil * near; val ry = 0.092f * f.pupil * near
            when {
                f.dizzy > 0.5f -> { pLine.color = 0xFF2A1420.toInt(); pLine.strokeWidth = 0.016f; tmp.reset()
                    for (k in 0..40) { val t = k / 40f * 4 * PI.toFloat(); val r = 0.006f + t * 0.0055f; val px = ex + cos(t + now / 120f) * r; val py = ey + sin(t + now / 120f) * r; if (k == 0) tmp.moveTo(px, py) else tmp.lineTo(px, py) }
                    c.drawPath(tmp, pLine) }
                f.happyEyes > 0.5f -> { pLine.color = 0xFF2A1420.toInt(); pLine.strokeWidth = 0.024f; c.drawArc(RectF(ex - rx, ey - ry * 0.5f, ex + rx, ey + ry * 1.1f), 200f, 140f, false, pLine) }
                open < 0.12f -> { pLine.color = 0xFF2A1420.toInt(); pLine.strokeWidth = 0.02f; c.drawArc(RectF(ex - rx, ey - ry * 0.6f, ex + rx, ey + ry * 0.6f), 20f, 140f, false, pLine) }
                else -> {
                    pFill.color = 0xFF2A1420.toInt(); c.drawOval(RectF(ex - rx + lookDx, ey - ry * open + lookDy, ex + rx + lookDx, ey + ry * open + lookDy), pFill)
                    pFill.color = 0xFFFFFFFF.toInt()
                    c.drawCircle(ex - rx * 0.32f + lookDx, ey - ry * 0.35f * open + lookDy, rx * 0.36f * min(1f, open + 0.2f), pFill)
                    c.drawCircle(ex + rx * 0.3f + lookDx, ey + ry * 0.3f * open + lookDy, rx * 0.16f, pFill)
                }
            }
            // Brows.
            pLine.color = 0xFF8A1E45.toInt(); pLine.strokeWidth = 0.016f
            val by = ey - 0.13f - f.brow * 0.03f
            val tiltB = f.browTilt * 0.025f * side
            c.drawLine(ex - 0.045f, by + tiltB, ex + 0.045f, by - tiltB, pLine)
            // Blush.
            if (f.blush > 0.02f) { pFill.color = Color.argb((f.blush * 150).toInt().coerceIn(0, 255), 255, 120, 150); c.drawOval(RectF(ex + side * 0.07f - 0.06f, 0.0f, ex + side * 0.07f + 0.06f, 0.05f), pFill) }
        }
        // Mouth.
        val mx = fx; val my = 0.08f; val mw = 0.085f * (1f - abs(yw) * 0.3f)
        if (f.mouthOpen > 0.12f) {
            val h = 0.03f + f.mouthOpen * 0.08f
            val w = if (f.mouthRound > 0.5f) h * 0.75f else mw * (0.8f + f.smile * 0.25f)
            tmp.reset()
            if (f.mouthRound > 0.5f) tmp.addOval(RectF(mx - w, my - h * 0.5f, mx + w, my + h * 0.7f), Path.Direction.CW)
            else { tmp.moveTo(mx - w, my - 0.005f); tmp.quadTo(mx, my - 0.02f + (1 - f.smile) * 0.02f, mx + w, my - 0.005f); tmp.quadTo(mx + w * 0.7f, my + h, mx, my + h); tmp.quadTo(mx - w * 0.7f, my + h, mx - w, my - 0.005f); tmp.close() }
            pFill.color = 0xFF5A1028.toInt(); c.drawPath(tmp, pFill)
            pFill.color = 0xFFFF7A95.toInt(); c.drawOval(RectF(mx - w * 0.45f, my + h * 0.45f, mx + w * 0.45f, my + h * 0.95f), pFill)
        } else {
            pLine.color = 0xFF5A1028.toInt(); pLine.strokeWidth = 0.018f; tmp.reset()
            if (f.wobble > 0.4f) { tmp.moveTo(mx - mw, my); for (k in 1..8) tmp.lineTo(mx - mw + k * mw / 4, my + if (k % 2 == 0) 0f else 0.012f) }
            else { tmp.moveTo(mx - mw, my); tmp.quadTo(mx, my + f.smile * 0.06f, mx + mw, my) }
            c.drawPath(tmp, pLine)
        }
    }

    // ---- Particles: 0 heart, 1 note, 2 z, 3 sparkle, 4 blush heart, 5 star ----
    private fun particles(c: Canvas, now: Long, dt: Float) {
        val it = bits.iterator()
        while (it.hasNext()) {
            val b = it.next(); val age = (now - b.born).toFloat() / b.life
            if (age >= 1f) { it.remove(); continue }
            b.x += b.vx * dt; b.y += b.vy * dt; b.vx *= 0.98f
            val a = (255 * (1 - age)).toInt()
            val sz = Theme.dp(14) * (0.6f + age * 0.6f)
            when (b.kind) {
                0, 4 -> { pFill.color = Color.argb(a, 255, 92, 138); heart(c, b.x, b.y, sz * 0.7f) }
                1 -> { pText.color = Color.argb(a, 255, 255, 255); pText.textSize = sz * 1.4f; c.drawText("♪", b.x, b.y, pText) }
                2 -> { pText.color = Color.argb(a, 220, 230, 255); pText.textSize = sz * 1.2f; c.drawText("z", b.x + age * Theme.dp(20), b.y, pText) }
                3 -> { pLine.color = Color.argb(a, 255, 230, 140); pLine.strokeWidth = Theme.dp(2); c.drawLine(b.x - sz * 0.4f, b.y, b.x + sz * 0.4f, b.y, pLine); c.drawLine(b.x, b.y - sz * 0.4f, b.x, b.y + sz * 0.4f, pLine) }
                5 -> { pFill.color = Color.argb(a, 255, 214, 92); val r = sz * 0.45f
                    val ox = x + cos(now / 200f + b.born % 7) * U * 0.4f; val oy = centerY() - U * scaleAt(depth) * 0.62f + sin(now / 200f + b.born % 7) * U * 0.08f
                    star(c, ox, oy, r) }
            }
        }
    }
    private fun heart(c: Canvas, cx: Float, cy: Float, r: Float) {
        tmp.reset(); tmp.moveTo(cx, cy + r * 0.9f)
        tmp.cubicTo(cx - r * 1.6f, cy - r * 0.2f, cx - r * 0.6f, cy - r * 1.3f, cx, cy - r * 0.4f)
        tmp.cubicTo(cx + r * 0.6f, cy - r * 1.3f, cx + r * 1.6f, cy - r * 0.2f, cx, cy + r * 0.9f); c.drawPath(tmp, pFill)
    }
    private fun star(c: Canvas, cx: Float, cy: Float, r: Float) {
        tmp.reset(); for (k in 0 until 10) { val a = -PI / 2 + k * PI / 5; val rr = if (k % 2 == 0) r else r * 0.45f; val px = cx + (cos(a) * rr).toFloat(); val py = cy + (sin(a) * rr).toFloat(); if (k == 0) tmp.moveTo(px, py) else tmp.lineTo(px, py) }
        tmp.close(); c.drawPath(tmp, pFill)
    }

    // ---- Name, mood line, speech bubble, first-time hint ----
    private fun hud(c: Canvas, now: Long) {
        pText.color = 0xFFFFFFFF.toInt(); pText.textSize = Theme.dp(26); pText.typeface = Type.semibold
        pText.setShadowLayer(Theme.dp(6), 0f, 0f, 0x66000000)
        c.drawText("Radi", width / 2f, Theme.dp(88), pText)
        pText.textSize = Theme.dp(14); pText.typeface = Type.medium
        c.drawText(mood.line, width / 2f, Theme.dp(112), pText)
        val o = prefs.json("radi")
        if (o.optInt("visits") <= 3) { pText.textSize = Theme.dp(13); c.drawText("Tap, hold, drag, throw or double-tap", width / 2f, height - Theme.dp(28), pText) }
        pText.clearShadowLayer()
        bubble?.takeIf { now < bubbleUntil }?.let { t ->
            val bx = x + U * scaleAt(depth) * 0.55f; val by = centerY() - U * scaleAt(depth) * 0.75f
            pText.textSize = Theme.dp(15); val w = pText.measureText(t) + Theme.dp(20)
            pFill.color = 0xF2FFFFFF.toInt(); c.drawRoundRect(RectF(bx - w / 2, by - Theme.dp(18), bx + w / 2, by + Theme.dp(10)), Theme.dp(14), Theme.dp(14), pFill)
            pText.color = 0xFF2A1420.toInt(); c.drawText(t, bx, by, pText)
        }
    }
    @Suppress("unused") private fun ease(t: Float) = 1 - exp(-t)
}
