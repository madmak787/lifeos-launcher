package me.khanamir.lifeos.standby

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.audiofx.Visualizer
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.view.View
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.media.Player
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Music levels for the snake. With "Real music bars" on, Android's audio Visualizer reads the sound the phone
 * is playing (it sits behind the microphone permission, but nothing is recorded or stored). Otherwise the bars
 * follow a made-up rhythm while something plays.
 */
object Spectrum {
    const val N = 48
    val bands = FloatArray(N)
    /** Last sound wave, -1..1 (real only). */
    val wave = FloatArray(128)
    /** 1 on a beat, then decays; use it for the punch. */
    @Volatile var pulse = 0f; private set
    /** Counts beats, so visuals can change colour or pose on each one. */
    @Volatile var beats = 0; private set
    private var avgE = 0.1f; private var lastBeat = -10f; private var fakeNext = 0f
    private val target = FloatArray(N)
    @Volatile var real = false; private set
    private var vis: Visualizer? = null
    private var lastData = 0L

    fun granted(ctx: Context) = ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun start(ctx: Context) {
        if (vis != null || !Prefs.get(ctx).snakeRealBars || !granted(ctx)) return
        try {
            val v = Visualizer(0)
            v.captureSize = min(1024, Visualizer.getCaptureSizeRange()[1])
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer?, w: ByteArray?, r: Int) {
                    if (w == null || w.isEmpty()) return
                    for (i in wave.indices) wave[i] = ((w[i * w.size / wave.size].toInt() and 0xFF) - 128) / 128f
                }
                override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, r: Int) { if (fft != null) take(fft) }
            }, Visualizer.getMaxCaptureRate(), true, true)
            v.enabled = true
            vis = v; real = true
        } catch (e: Exception) { real = false; vis = null }
    }
    fun stop() { try { vis?.enabled = false; vis?.release() } catch (_: Exception) {}; vis = null; real = false }

    /** FFT bytes into 48 log-spaced bands, 0..1. */
    private fun take(fft: ByteArray) {
        val n = fft.size / 2
        var any = false
        for (b in 0 until N) {
            val lo = max(1, (Math.pow(n.toDouble(), b.toDouble() / N)).toInt())
            val hi = max(lo + 1, (Math.pow(n.toDouble(), (b + 1).toDouble() / N)).toInt()).coerceAtMost(n)
            var m = 0.0
            for (k in lo until hi) { val re = fft[2 * k].toDouble(); val im = fft[2 * k + 1].toDouble(); m = max(m, hypot(re, im)) }
            val db = if (m > 0) (20 * ln(m) / ln(10.0)) else 0.0
            target[b] = ((db - 8) / 34).toFloat().coerceIn(0f, 1f)
            if (target[b] > 0.02f) any = true
        }
        if (any) lastData = SystemClock.uptimeMillis()
    }

    /** Called every frame: eases bands toward their targets, or invents a beat when there's no real data. */
    fun step(playing: Boolean, t: Float) {
        val fresh = real && SystemClock.uptimeMillis() - lastData < 1500
        stepBands(playing, t, fresh)
        // Beat: bass energy jumps above its recent average. Without real sound, a steady 120 BPM.
        val dtp = 1f / 60f
        pulse *= 0.86f
        if (fresh) {
            val e = (bands[0] + bands[1] + bands[2] + bands[3] + bands[4]) / 5f
            if (e > avgE * 1.28f + 0.05f && t - lastBeat > 0.27f) { pulse = 1f; beats++; lastBeat = t }
            avgE = avgE * 0.94f + e * 0.06f
        } else if (playing && t >= fakeNext) { pulse = 1f; beats++; fakeNext = t + 0.5f }
        if (!fresh) for (i in wave.indices) wave[i] = if (playing) (sin(i * 0.25f + t * 9f) * 0.35f + sin(i * 0.11f - t * 5f) * 0.25f) * (0.3f + bass()) else 0f
        @Suppress("UNUSED_VARIABLE") val u = dtp
    }
    val synced get() = real && SystemClock.uptimeMillis() - lastData < 1500

    private fun stepBands(playing: Boolean, t: Float, fresh: Boolean) {
        if (!fresh) for (b in 0 until N) {
            target[b] = if (!playing) 0f else {
                val beat = Math.pow(abs(sin(t * PI * 2.0)), 6.0).toFloat()
                val low = (1f - b / N.toFloat())
                (0.25f + 0.55f * beat * low + 0.25f * abs(sin(t * 3.1f + b * 0.7f)) * (0.4f + 0.6f * abs(sin(t * 0.9f + b))))
                    .coerceIn(0f, 1f)
            }
        }
        for (b in 0 until N) bands[b] = if (target[b] > bands[b]) bands[b] + (target[b] - bands[b]) * 0.55f else bands[b] * 0.88f + target[b] * 0.12f
    }
    fun bass() = (bands[0] + bands[1] + bands[2] + bands[3]) / 4f
}

/** Is anything playing, in any app (needs notification access for other apps) or in LIFE.OS's own player? */
object PlayingNow {
    fun title(ctx: Context): String? = try {
        val msm = ctx.getSystemService(MediaSessionManager::class.java)
        val mc = msm?.getActiveSessions(SignalService.component(ctx))?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        mc?.metadata?.let { md -> listOfNotNull(md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE), md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }).joinToString(" · ") }
            ?: if (Player.playing) Player.current?.let { "${it.title} · ${it.artist}" } else null
    } catch (e: Exception) { if (Player.playing) Player.current?.title else null }
    fun any(ctx: Context) = Player.playing || title(ctx) != null
}

/**
 * A neon snake that wanders the whole screen, curls into loops, and grows music bars along both sides of its body.
 * Drawn on pure black so most pixels stay off on an AMOLED screen; it never stays in one place, so no burn-in.
 */
class MusicSnakeView(ctx: Context, private val demo: Boolean = false) : View(ctx) {
    private val prefs = Prefs.get(ctx)
    private val seg = Theme.dp(5)
    private val count = 130
    private val xs = FloatArray(count); private val ys = FloatArray(count)
    private var head = 0
    private var filled = 0
    private var hx = 0f; private var hy = 0f; private var ang = 0f
    private var curl = 0f; private var curlLeft = 0f
    private var t0 = SystemClock.uptimeMillis(); private var last = t0
    private var title: String? = null; private var titleAt = 0L; private var playing = false
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val spike = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE; strokeWidth = Theme.dp(1.4f) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hsv = FloatArray(3)
    private val clockP = Theme.text(0x99FFFFFF.toInt(), 44f, Type.medium, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val small = Theme.text(0x80FFFFFF.toInt(), 14f).apply { textAlign = Paint.Align.CENTER }

    init { setBackgroundColor(Color.BLACK); setLayerType(LAYER_TYPE_HARDWARE, null) }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Spectrum.start(context) }
    override fun onDetachedFromWindow() { Spectrum.stop(); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        hx = w / 2f; hy = h / 2f; ang = (Math.random() * 2 * PI).toFloat()
        for (i in 0 until count) { xs[i] = hx; ys[i] = hy }; filled = 1
    }

    private fun color(h: Float, s: Float, v: Float, a: Int): Int { hsv[0] = ((h % 360) + 360) % 360; hsv[1] = s; hsv[2] = v; return Color.HSVToColor(a, hsv) }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - last) / 1000f).coerceIn(0f, 0.05f); last = now
        val t = (now - t0) / 1000f
        if (now - titleAt > 2000) { title = PlayingNow.title(context); playing = demo || title != null || Player.playing; titleAt = now }
        Spectrum.step(playing, t)
        val energy = Spectrum.bass()
        move(dt, t, energy)

        // Clock and song, quiet, at the top and bottom.
        if (prefs.snakeClock) {
            c.drawText(LocalTime.now().format(DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm")), width / 2f, height * 0.12f, clockP)
            title?.let { var s = it; while (small.measureText(s) > width * 0.85f && s.length > 4) s = s.dropLast(2); c.drawText(if (s != it) "$s…" else s, width / 2f, height * 0.93f, small) }
        }

        val n = filled
        val baseW = Theme.dp(9) * (1f + energy * 0.25f + Spectrum.pulse * 0.45f)
        val hueT = t * 45f
        // Body, tail first so the head is on top.
        for (k in n - 1 downTo 1) {
            val i = (head - k + count) % count; val j = (head - k + 1 + count) % count
            val f = 1f - k / n.toFloat()                       // 0 tail .. 1 head
            val w = baseW * (0.25f + 0.75f * Math.sqrt(f.toDouble()).toFloat())
            val hue = hueT + k * 4.2f
            glow.strokeWidth = w * 2.4f; glow.color = color(hue, 1f, 1f, 38)
            c.drawLine(xs[i], ys[i], xs[j], ys[j], glow)
            core.strokeWidth = w; core.color = color(hue, 0.9f, 1f, 255)
            c.drawLine(xs[i], ys[i], xs[j], ys[j], core)
            // Music bars on both sides of the body.
            if (k % 2 == 0 && k > 3) {
                val dx = xs[j] - xs[i]; val dy = ys[j] - ys[i]; val len = hypot(dx, dy).coerceAtLeast(0.01f)
                val nx = -dy / len; val ny = dx / len
                val band = Spectrum.bands[((k * 2 * Spectrum.N) / n).let { if (it >= Spectrum.N) 2 * Spectrum.N - 1 - it else it }.coerceIn(0, Spectrum.N - 1)]
                val sl = w * 0.6f + band * Theme.dp(30) * (0.35f + 0.65f * f)
                spike.color = color(hue + 20, 0.75f, 1f, (120 + 135 * band).toInt())
                c.drawLine(xs[j] + nx * w * 0.5f, ys[j] + ny * w * 0.5f, xs[j] + nx * sl, ys[j] + ny * sl, spike)
                c.drawLine(xs[j] - nx * w * 0.5f, ys[j] - ny * w * 0.5f, xs[j] - nx * sl, ys[j] - ny * sl, spike)
            }
        }
        // Head with two eyes.
        val hr = baseW * 0.95f
        fill.color = color(hueT, 0.85f, 1f, 60); c.drawCircle(hx, hy, hr * 2f, fill)
        fill.color = color(hueT, 0.8f, 1f, 255); c.drawCircle(hx, hy, hr, fill)
        val ex = cos(ang + PI / 2).toFloat() * hr * 0.45f; val ey = sin(ang + PI / 2).toFloat() * hr * 0.45f
        val fx = cos(ang).toFloat() * hr * 0.35f; val fy = sin(ang).toFloat() * hr * 0.35f
        fill.color = Color.WHITE
        c.drawCircle(hx + fx + ex, hy + fy + ey, hr * 0.22f, fill); c.drawCircle(hx + fx - ex, hy + fy - ey, hr * 0.22f, fill)
        postInvalidateOnAnimation()
    }

    /** Wander with smooth noise, curl into loops now and then, and turn away from the edges. */
    private fun move(dt: Float, t: Float, energy: Float) {
        if (width == 0) return
        val speed = Theme.dp(70) + energy * Theme.dp(110) + Spectrum.pulse * Theme.dp(260)
        if (curlLeft > 0) curlLeft -= dt else if (Math.random() < dt * 0.12) { curl = if (Math.random() < 0.5) 2.6f else -2.6f; curlLeft = 1.6f + (Math.random() * 1.2).toFloat() }
        var turn = (sin(t * 0.7f) * 0.9f + sin(t * 1.9f + 1.3f) * 0.6f)
        if (curlLeft > 0) turn += curl
        val m = min(width, height) * 0.16f
        if (hx < m || hx > width - m || hy < m || hy > height - m) {
            val want = atan2(height / 2f - hy, width / 2f - hx)
            var d = want - ang; while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat()
            turn = d * 2.8f; curlLeft = 0f
        }
        ang += turn * dt
        hx += cos(ang) * speed * dt; hy += sin(ang) * speed * dt
        hx = hx.coerceIn(0f, width.toFloat()); hy = hy.coerceIn(0f, height.toFloat())
        val lx = xs[head]; val ly = ys[head]
        if (hypot(hx - lx, hy - ly) >= seg) { head = (head + 1) % count; xs[head] = hx; ys[head] = hy; if (filled < count) filled++ }
    }
}

/**
 * Groove: built so you nod along. A centre circle punches on every kick, sends out a ring and nudges the whole
 * scene down and back (a nod); 72 mirrored bars spread out with the music; the sound wave flows below in three
 * soft ribbons; colours step on each beat; sparks on strong beats. All on black, so most pixels stay off.
 */
class GrooveView(ctx: Context, private val demo: Boolean = false) : View(ctx) {
    private val prefs = Prefs.get(ctx)
    private var last = SystemClock.uptimeMillis(); private val t0 = last
    private var title: String? = null; private var titleAt = 0L; private var playing = false
    private var hue = 190f; private var hueTarget = 190f; private var seenBeats = 0
    private var nod = 0f; private var core = 1f
    private val rings = ArrayList<FloatArray>()   // radius, alpha, hue
    private val sparks = ArrayList<FloatArray>()  // x, y, vx, vy, life, hue
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val path = android.graphics.Path()
    private val hsv = FloatArray(3)
    private val smooth = FloatArray(Spectrum.N)
    private val clockP = Theme.text(0x99FFFFFF.toInt(), 44f, Type.medium, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val small = Theme.text(0x80FFFFFF.toInt(), 14f).apply { textAlign = Paint.Align.CENTER }
    init { setBackgroundColor(Color.BLACK); setLayerType(LAYER_TYPE_HARDWARE, null) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Spectrum.start(context) }
    override fun onDetachedFromWindow() { Spectrum.stop(); super.onDetachedFromWindow() }
    private fun col(h: Float, s: Float, v: Float, a: Int): Int { hsv[0] = ((h % 360) + 360) % 360; hsv[1] = s; hsv[2] = v; return Color.HSVToColor(a.coerceIn(0, 255), hsv) }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val dt = ((now - last) / 1000f).coerceIn(0f, 0.05f); last = now
        val t = (now - t0) / 1000f
        if (now - titleAt > 2000) { title = PlayingNow.title(context); playing = demo || title != null || Player.playing; titleAt = now }
        Spectrum.step(playing, t)
        val pulse = Spectrum.pulse
        if (Spectrum.beats != seenBeats) {     // on each beat: new colour, a ring, the nod, sparks on strong ones
            seenBeats = Spectrum.beats; hueTarget += 28f
            rings.add(floatArrayOf(0f, 1f, hue)); nod = 1f
            if (Spectrum.bass() > 0.55f) repeat(14) { val a = (Math.random() * 2 * PI).toFloat(); val v = Theme.dp(160 + (Math.random() * 260).toFloat())
                sparks.add(floatArrayOf(width / 2f, height * 0.45f, cos(a) * v, sin(a) * v, 0.9f, hue + (Math.random() * 60).toFloat())) }
        }
        hue += (hueTarget - hue) * min(1f, dt * 4f)
        nod += (0f - nod) * min(1f, dt * 7f)
        core += ((1f + pulse * 0.22f) - core) * min(1f, dt * 18f)
        for (i in 0 until Spectrum.N) smooth[i] += (Spectrum.bands[i] - smooth[i]) * min(1f, dt * 20f)

        val cx = width / 2f; val cy = height * 0.45f + nod * Theme.dp(10)      // the nod
        val base = min(width, height) * 0.16f * core

        // Rings travel out from the core on each beat.
        rings.forEach { it[0] += dt * Theme.dp(420); it[1] -= dt * 1.1f }
        rings.removeAll { it[1] <= 0f }
        rings.forEach { line.strokeWidth = Theme.dp(2.5f); line.color = col(it[2], 0.7f, 1f, (it[1] * 160).toInt()); c.drawCircle(cx, cy, base + it[0], line) }

        // 72 bars around the core, mirrored so it stays balanced; low notes at the bottom, highs at the top.
        val n = 72; val maxLen = min(width, height) * 0.24f
        for (i in 0 until n) {
            val half = i % (n / 2); val mirror = if (i < n / 2) half else n / 2 - 1 - half
            val band = smooth[(mirror * (Spectrum.N - 1)) / (n / 2 - 1)]
            val a = (i.toFloat() / n) * 2 * PI.toFloat() + PI.toFloat() / 2
            val len = Theme.dp(4) + band * maxLen * (0.6f + 0.4f * pulse)
            val ca = cos(a); val sa = sin(a)
            bar.strokeWidth = (2 * PI.toFloat() * base / n) * 0.55f
            bar.color = col(hue + mirror * 3.2f, 0.75f, 1f, 235)
            c.drawLine(cx + ca * (base + Theme.dp(6)), cy + sa * (base + Theme.dp(6)), cx + ca * (base + Theme.dp(6) + len), cy + sa * (base + Theme.dp(6) + len), bar)
        }
        // The core: a soft halo and a solid disc that punches on the beat.
        fill.color = col(hue, 0.8f, 1f, (40 + pulse * 70).toInt()); c.drawCircle(cx, cy, base * 1.35f, fill)
        fill.color = col(hue, 0.65f, 1f, 255); c.drawCircle(cx, cy, base, fill)
        fill.color = Color.BLACK; c.drawCircle(cx, cy, base * (0.42f + Spectrum.bass() * 0.12f), fill)

        // The sound wave, three ribbons flowing across the lower part.
        val wy = height * 0.8f + nod * Theme.dp(6)
        for (k in 0 until 3) {
            path.reset(); val amp = Theme.dp(34) * (1f - k * 0.25f) * (0.6f + Spectrum.bass())
            val w = Spectrum.wave; val step = width / (w.size - 1f)
            for (i in w.indices) { val x = i * step; val y = wy + (w[(i + k * 9) % w.size]) * amp + sin(i * 0.08f + t * 2f + k) * Theme.dp(4)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            line.strokeWidth = Theme.dp(2.2f - k * 0.5f); line.color = col(hue + 40 + k * 30, 0.6f, 1f, 200 - k * 55)
            c.drawPath(path, line)
        }

        // Sparks.
        sparks.forEach { it[0] += it[2] * dt; it[1] += it[3] * dt; it[3] += Theme.dp(500) * dt; it[4] -= dt }
        sparks.removeAll { it[4] <= 0 }
        sparks.forEach { fill.color = col(it[5], 0.6f, 1f, (it[4] * 280).toInt()); c.drawCircle(it[0], it[1], Theme.dp(2.6f), fill) }

        if (prefs.snakeClock) {
            c.drawText(LocalTime.now().format(DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm")), cx, height * 0.1f, clockP)
            title?.let { var s = it; while (small.measureText(s) > width * 0.85f && s.length > 4) s = s.dropLast(2); c.drawText(if (s != it) "$s…" else s, cx, height * 0.95f, small) }
        }
        postInvalidateOnAnimation()
    }
}

/**
 * Turns the screen back on to the snake when you lock the phone while music plays. Android doesn't let apps draw
 * on a screen that's off, so this uses a full-screen notification, the same way alarm and call screens appear.
 */
object SnakeOnLock {
    private const val CH = "lifeos_snake"; private const val ID = 4712

    fun canFullScreen(ctx: Context) = Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java)!!.canUseFullScreenIntent()

    fun onScreenOff(ctx: Context, force: Boolean = false) {
        val p = Prefs.get(ctx)
        if (!force && (!p.snakeOnLock || !PlayingNow.any(ctx))) return
        if (!canFullScreen(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH, "Music snake", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); setShowBadge(false) })
        val i = Intent(ctx, StandbyActivity::class.java).putExtra(StandbyActivity.SNAKE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val pi = PendingIntent.getActivity(ctx, 31, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(ctx.resources.getIdentifier("ic_launcher_mono", "drawable", ctx.packageName).takeIf { it != 0 } ?: android.R.drawable.ic_media_play)
            .setContentTitle("Music snake").setContentText("Showing while music plays")
            .setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(pi, true).setAutoCancel(true).setTimeoutAfter(5000)
            .build()
        try { nm.notify(ID, n) } catch (_: Exception) {}
    }
    /**
     * The Snake button: locks the phone (if screen lock is allowed for LIFE.OS) and brings the snake up over
     * the lock screen, dim. Without lock permission it just opens the snake; tap it to leave.
     */
    fun now(ctx: Context) {
        val app = ctx.applicationContext
        if (me.khanamir.lifeos.lock.Locker.isActive(app) && canFullScreen(app)) {
            me.khanamir.lifeos.lock.Locker.lock(app)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ onScreenOff(app, force = true) }, 700)
        } else ctx.startActivity(Intent(ctx, StandbyActivity::class.java).putExtra(StandbyActivity.SNAKE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun clear(ctx: Context) { try { ctx.getSystemService(NotificationManager::class.java)?.cancel(ID) } catch (_: Exception) {} }
}
