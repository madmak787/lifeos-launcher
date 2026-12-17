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
import android.graphics.RectF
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

    // ---- Microphone (room music) ----
    @Volatile private var micAt = 0L
    @Volatile var lastBeatMs = 0L; private set
    private var micPeak = -20.0
    /** True while the microphone is hearing sound loud enough to dance to. */
    val micLive get() = Mic.wanted && SystemClock.uptimeMillis() - micAt < 1500

    /** Called from the microphone thread with one FFT frame (re/im) and its raw samples. */
    internal fun feedMic(re: FloatArray, im: FloatArray, raw: ShortArray) {
        val n = re.size / 2
        var sum = 0.0; for (s in raw) sum += s.toDouble() * s
        val rmsDb = 10 * ln(sum / raw.size / (32768.0 * 32768.0) + 1e-12) / ln(10.0)
        var frameMax = -120.0
        val db = DoubleArray(N)
        for (b in 0 until N) {
            val lo = max(1, (Math.pow(n.toDouble(), b.toDouble() / N)).toInt())
            val hi = max(lo + 1, (Math.pow(n.toDouble(), (b + 1).toDouble() / N)).toInt()).coerceAtMost(n)
            var m = 0.0
            for (k in lo until hi) m = max(m, hypot(re[k].toDouble(), im[k].toDouble()))
            db[b] = 20 * ln(m + 1e-9) / ln(10.0); frameMax = max(frameMax, db[b])
        }
        micPeak = max(micPeak - 0.04, frameMax)   // automatic gain: quiet rooms and loud parties both fill the bars
        val loud = rmsDb > -50
        for (b in 0 until N) target[b] = if (loud) ((db[b] - (micPeak - 34)) / 34).toFloat().coerceIn(0f, 1f) else 0f
        for (i in wave.indices) wave[i] = raw[i * raw.size / wave.size] / 32768f * 4f
        if (loud) micAt = SystemClock.uptimeMillis()
    }

    /** The phone's own sound only (no microphone): for the Pulse wallpaper. */
    fun startOutput(ctx: Context) = startVis(ctx)
    fun start(ctx: Context) {
        Mic.start(ctx)
        startVis(ctx)
    }
    private var users = 0
    private fun startVis(ctx: Context) {
        users++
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
    fun stop() { Mic.stop(); release() }
    fun stopOutput() = release()
    /** The visualizer is shared (music screen and Pulse wallpaper); it's released when the last one stops. */
    private fun release() { users = (users - 1).coerceAtLeast(0); if (users > 0) return; try { vis?.enabled = false; vis?.release() } catch (_: Exception) {}; vis = null; real = false }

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
        val fresh = (real && SystemClock.uptimeMillis() - lastData < 1500) || micLive
        stepBands(playing, t, fresh)
        // Beat: bass energy jumps above its recent average. Without real sound, a steady 120 BPM.
        val dtp = 1f / 60f
        pulse *= 0.86f
        if (fresh) {
            val e = (bands[0] + bands[1] + bands[2] + bands[3] + bands[4]) / 5f
            if (e > avgE * 1.28f + 0.05f && t - lastBeat > 0.27f) { pulse = 1f; beats++; lastBeat = t; lastBeatMs = SystemClock.uptimeMillis() }
            avgE = avgE * 0.94f + e * 0.06f
        } else if (playing && t >= fakeNext) { pulse = 1f; beats++; fakeNext = t + 0.5f }
        if (!fresh) for (i in wave.indices) wave[i] = if (playing) (sin(i * 0.25f + t * 9f) * 0.35f + sin(i * 0.11f - t * 5f) * 0.25f) * (0.3f + bass()) else 0f
        @Suppress("UNUSED_VARIABLE") val u = dtp
    }
    val synced get() = (real && SystemClock.uptimeMillis() - lastData < 1500) || micLive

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
    /**
     * Music (or a podcast) is playing, not a video: apps tag their sound as music, speech or movie, and a video
     * player tags it movie. LIFE.OS's own player always counts. If the phone reports no sound details, a playing
     * media session counts.
     */
    fun music(ctx: Context): Boolean {
        if (Player.playing) return true
        if (title(ctx) == null) return false
        val cfgs = try { ctx.getSystemService(android.media.AudioManager::class.java)?.activePlaybackConfigurations.orEmpty() } catch (e: Exception) { emptyList() }
        val media = cfgs.filter { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_MEDIA }
        if (media.isEmpty()) return cfgs.isEmpty()
        return media.any { it.audioAttributes.contentType != android.media.AudioAttributes.CONTENT_TYPE_MOVIE }
    }
    /** What's playing, fetched off the main thread and cached, so drawing code can ask every frame without a
     *  cross-process call. [Snap.ready] stays false until the first answer is in. The artwork is fetched again only
     *  when the song changes (or it had none yet), not every time. */
    class Snap(val ready: Boolean, val title: String?, val art: android.graphics.Bitmap?)
    @Volatile private var snap = Snap(false, null, null)
    @Volatile private var snapAt = 0L
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "lifeos-nowplaying").apply { isDaemon = true } }
    fun snapshot(ctx: Context, maxAge: Long = 1500, withArt: Boolean = false): Snap {
        if (SystemClock.uptimeMillis() - snapAt > maxAge && busy.compareAndSet(false, true)) {
            val app = ctx.applicationContext; val old = snap
            io.execute {
                try {
                    val t = title(app)
                    val a = if (t == null || !withArt) null else if (t == old.title && old.art != null) old.art else art(app)
                    snap = Snap(true, t, a)
                } catch (e: Throwable) { snap = Snap(true, null, null) }
                finally { snapAt = SystemClock.uptimeMillis(); busy.set(false) }
            }
        }
        return snap
    }
    /** Artwork of what's playing, if the app shares it. */
    fun art(ctx: Context): android.graphics.Bitmap? = try {
        val msm = ctx.getSystemService(MediaSessionManager::class.java)
        val md = msm?.getActiveSessions(SignalService.component(ctx))?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }?.metadata
        md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART) ?: md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    } catch (e: Exception) { null }
}

/** The clock as "HH:mm" or "h:mm", worked out once a minute instead of on every frame. Main thread only. */
object ClockText {
    private var minute = -1L; private var text = ""
    private val f24 = DateTimeFormatter.ofPattern("HH:mm"); private val f12 = DateTimeFormatter.ofPattern("h:mm")
    fun now(ctx: Context): String {
        val m = System.currentTimeMillis() / 60_000
        if (m != minute) { minute = m; text = LocalTime.now().format(if (android.text.format.DateFormat.is24HourFormat(ctx)) f24 else f12) }
        return text
    }
}

/** A line shortened with "…" to fit a width, remembered until the text or width changes. */
class Fit {
    private var src: String? = null; private var w = -1f; private var out = ""
    fun of(s: String, p: Paint, max: Float): String {
        if (s == src && max == w) return out
        src = s; w = max
        if (p.measureText(s) <= max) { out = s; return out }
        val n = p.breakText(s, true, (max - p.measureText("…")).coerceAtLeast(0f), null)
        out = s.take(n.coerceAtLeast(1)) + "…"; return out
    }
}

/**
 * Starts the music listener (sound visualizer, and the microphone when allowed) only while [v] is on screen:
 * a music screen left in the background no longer keeps listening or using the battery.
 */
class Listening(private val v: View) {
    private var on = false
    fun update() {
        val want = v.isAttachedToWindow && v.windowVisibility == View.VISIBLE
        if (want == on) return
        on = want
        if (want) { Spectrum.start(v.context); v.invalidate() } else Spectrum.stop()
    }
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
    private var title: String? = null; private var titleAt = 0L; private var playing = false; private var media = false; private val stage = Stage(ctx); private var stT = 0f
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val spike = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE; strokeWidth = Theme.dp(1.4f) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hsv = FloatArray(3)
    private val clockP = Theme.text(0x99FFFFFF.toInt(), 44f, Type.medium, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val small = Theme.text(0x80FFFFFF.toInt(), 14f).apply { textAlign = Paint.Align.CENTER }

    init { setBackgroundColor(Color.BLACK); setLayerType(LAYER_TYPE_HARDWARE, null) }

    private val listening = Listening(this); private val fit = Fit()
    override fun onAttachedToWindow() { super.onAttachedToWindow(); titleAt = 0; listening.update() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); titleAt = 0; listening.update() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); listening.update() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        hx = w / 2f; hy = h / 2f; ang = (Math.random() * 2 * PI).toFloat()
        for (i in 0 until count) { xs[i] = hx; ys[i] = hy }; filled = 1
    }

    private fun color(h: Float, s: Float, v: Float, a: Int): Int { hsv[0] = ((h % 360) + 360) % 360; hsv[1] = s; hsv[2] = v; return Color.HSVToColor(a, hsv) }

    override fun onDraw(c: Canvas) { try { val tt = SystemClock.uptimeMillis() / 1000f; val d = (tt - stT).coerceIn(0f, 0.05f); stT = tt; stage.back(c, width, height, tt, d); if (stage.flood) { c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), 100); frame(c); c.restore() } else frame(c); stage.front(c, width, height, tt) } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("snake", e) }
        if (me.khanamir.lifeos.data.Power.calm(context)) postInvalidateDelayed(50) else postInvalidateOnAnimation() }

    private fun frame(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - last) / 1000f).coerceIn(0f, 0.05f); last = now
        val t = (now - t0) / 1000f
        if (now - titleAt > 500) {
            val sn = PlayingNow.snapshot(context)
            if (sn.ready) { title = sn.title; media = demo || title != null || Player.playing; Mic.wanted = title == null && !Player.playing } else media = demo || Player.playing
            titleAt = now
        }
        playing = media || Spectrum.micLive
        Spectrum.step(playing, t)
        val energy = Spectrum.bass()
        move(dt, t, energy)

        // Clock and song, quiet, at the top and bottom.
        if (prefs.snakeClock) {
            c.drawText(ClockText.now(context), width / 2f, height * 0.12f, clockP)
            title?.let { c.drawText(fit.of(it, small, width * 0.85f), width / 2f, height * 0.93f, small) }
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
 * Groove: built so you nod along, with a lot of detail.
 * - Centre: the song's album art turning like a vinyl record (or a glowing disc), punching on every kick
 * - A colour-wheel ring of 96 mirrored bars, a thin orbit with dots circling it, beat rings going out
 * - Six silk ribbons below, each following its own slice of the music (bass to highs), glowing where they overlap
 * - A soft halo that breathes with the beat, dust drifting up with the highs, sparks on strong beats
 * - The whole scene dips and springs back on every beat (the nod); palettes change every 16 beats
 */
class GrooveView(ctx: Context, private val demo: Boolean = false) : View(ctx) {
    private val prefs = Prefs.get(ctx)
    private var last = SystemClock.uptimeMillis(); private val t0 = last
    private var title: String? = null; private var titleAt = 0L; private var playing = false; private var media = false; private val stage = Stage(ctx); private var stT = 0f
    private var art: android.graphics.Bitmap? = null
    private var seen = 0; private var nod = 0f; private var core = 1f; private var spinA = 0f
    private var palette = 0; private var mix = 1f
    private val rings = ArrayList<FloatArray>(); private val sparks = ArrayList<FloatArray>(); private val dust = ArrayList<FloatArray>()
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = android.graphics.BlendMode.PLUS }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; blendMode = android.graphics.BlendMode.PLUS }
    private val ribbon = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = android.graphics.BlendMode.PLUS }
    private val path = android.graphics.Path()
    private val smooth = FloatArray(Spectrum.N)
    private val clockP = Theme.text(0x99FFFFFF.toInt(), 44f, Type.medium, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val small = Theme.text(0x80FFFFFF.toInt(), 14f).apply { textAlign = Paint.Align.CENTER }
    private val matrix = android.graphics.Matrix()

    companion object {
        /** Curated palettes: each is five colours that sit well together on black. */
        val PALETTES = arrayOf(
            intArrayOf(0xFF7F5AF0.toInt(), 0xFF2CB1FF.toInt(), 0xFF00F5A0.toInt(), 0xFFFFD166.toInt(), 0xFFFF5DA2.toInt()),
            intArrayOf(0xFFFF6B6B.toInt(), 0xFFFFA94D.toInt(), 0xFFFFE66D.toInt(), 0xFF4ECDC4.toInt(), 0xFF5568FE.toInt()),
            intArrayOf(0xFF00D2FF.toInt(), 0xFF3A7BD5.toInt(), 0xFF8E2DE2.toInt(), 0xFFF000FF.toInt(), 0xFF00FFA3.toInt()),
            intArrayOf(0xFFFF9A8B.toInt(), 0xFFFF6A88.toInt(), 0xFFB721FF.toInt(), 0xFF21D4FD.toInt(), 0xFFFDEB71.toInt()),
            intArrayOf(0xFF43E97B.toInt(), 0xFF38F9D7.toInt(), 0xFF4FACFE.toInt(), 0xFFF093FB.toInt(), 0xFFF5576C.toInt()),
        )
    }
    init { setBackgroundColor(Color.BLACK); setLayerType(LAYER_TYPE_HARDWARE, null) }
    private val listening = Listening(this); private val fit = Fit()
    override fun onAttachedToWindow() { super.onAttachedToWindow(); titleAt = 0; listening.update() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); titleAt = 0; listening.update() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); listening.update() }

    // Gradients made once and reused: rebuilt only when the colours (palette cross-fade) or the width change, and
    // moved with a matrix, instead of about 16 new ones on every frame.
    private val pcs = IntArray(6); private var gradKey = 0; private var gradW = -1
    private val ribbonG = arrayOfNulls<android.graphics.Shader>(6); private val lineG = arrayOfNulls<android.graphics.Shader>(6)
    private var sweepG: android.graphics.Shader? = null; private var discG: android.graphics.Shader? = null
    private val haloG = arrayOfNulls<android.graphics.Shader>(16)
    private val gm = android.graphics.Matrix(); private val clip = android.graphics.Path(); private val artR = RectF()
    private val groups = FloatArray(6)
    private val env = FloatArray(65) { i -> Math.pow(sin(i / 64.0 * PI), 1.6).toFloat() }
    private fun grads() {
        var key = width; for (k in 0 until 6) { pcs[k] = pc(k); key = key * 31 + pcs[k] }
        if (key == gradKey && width == gradW) return
        gradKey = key; gradW = width; val w = width.toFloat()
        for (k in 0 until 6) {
            ribbonG[k] = android.graphics.LinearGradient(0f, 0f, w, 0f, intArrayOf(alpha(pc(k), 0), alpha(pc(k), 70), alpha(pc(k + 1), 90), alpha(pc(k + 2), 0)), null, android.graphics.Shader.TileMode.CLAMP)
            lineG[k] = android.graphics.LinearGradient(0f, 0f, w, 0f, intArrayOf(alpha(pc(k), 0), alpha(pc(k), 230), alpha(pc(k + 1), 230), alpha(pc(k + 2), 0)), null, android.graphics.Shader.TileMode.CLAMP)
        }
        sweepG = android.graphics.SweepGradient(0f, 0f, intArrayOf(pc(0), pc(1), pc(2), pc(3), pc(4), pc(0)), null)
        discG = android.graphics.RadialGradient(0f, 0f, 1000f, intArrayOf(pc(1), pc(0), alpha(pc(4), 255)), null, android.graphics.Shader.TileMode.CLAMP)
        haloG.fill(null)
    }
    /** Halo for a beat strength step (16 steps of 60..150 alpha), unit size at the origin. */
    private fun halo(pulse: Float): android.graphics.Shader {
        val q = (pulse.coerceIn(0f, 1f) * 15).toInt()
        return haloG[q] ?: android.graphics.RadialGradient(0f, 0f, 1000f, intArrayOf(alpha(pc(0), 60 + q * 6), alpha(pc(2), 25), 0), floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP).also { haloG[q] = it }
    }

    private fun pc(i: Int): Int {   // palette colour, cross-fading after a palette change
        val a = PALETTES[palette][((i % 5) + 5) % 5]; val b = PALETTES[(palette + PALETTES.size - 1) % PALETTES.size][((i % 5) + 5) % 5]
        return blend(b, a, mix)
    }
    private fun alpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    private fun blend(x: Int, y: Int, f: Float): Int {
        fun ch(v: Int, sh: Int) = (v shr sh) and 0xFF
        val r = (ch(x, 16) + (ch(y, 16) - ch(x, 16)) * f).toInt(); val g = (ch(x, 8) + (ch(y, 8) - ch(x, 8)) * f).toInt(); val b = (ch(x, 0) + (ch(y, 0) - ch(x, 0)) * f).toInt()
        return Color.rgb(r, g, b)
    }

    override fun onDraw(c: Canvas) { try { val tt = SystemClock.uptimeMillis() / 1000f; val d = (tt - stT).coerceIn(0f, 0.05f); stT = tt; stage.back(c, width, height, tt, d); if (stage.flood) { c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), 100); frame(c); c.restore() } else frame(c); stage.front(c, width, height, tt) } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("groove", e) }
        if (me.khanamir.lifeos.data.Power.calm(context)) postInvalidateDelayed(50) else postInvalidateOnAnimation() }

    private fun frame(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val dt = ((now - last) / 1000f).coerceIn(0f, 0.05f); last = now
        val t = (now - t0) / 1000f
        if (now - titleAt > 500) {
            val sn = PlayingNow.snapshot(context, withArt = true)
            if (sn.ready) { title = sn.title; art = sn.art; media = demo || title != null || Player.playing; Mic.wanted = title == null && !Player.playing } else media = demo || Player.playing
            titleAt = now
        }
        playing = media || Spectrum.micLive
        Spectrum.step(playing, t)
        val pulse = Spectrum.pulse; val bass = Spectrum.bass()
        if (Spectrum.beats != seen) {
            seen = Spectrum.beats; nod = 1f; rings.add(floatArrayOf(0f, 1f, (seen % 5).toFloat()))
            if (seen % 16 == 0) { palette = (palette + 1) % PALETTES.size; mix = 0f }
            if (bass > 0.5f) repeat(18) { val a = (Math.random() * 2 * PI).toFloat(); val v = Theme.dp(180 + (Math.random() * 300).toFloat())
                sparks.add(floatArrayOf(width / 2f, height * 0.42f, cos(a) * v, sin(a) * v, 1f, (Math.random() * 5).toFloat())) }
        }
        mix = min(1f, mix + dt * 0.8f)
        nod += (0f - nod) * min(1f, dt * 7f)
        core += ((1f + pulse * 0.16f) - core) * min(1f, dt * 18f)
        spinA += dt * (12f + bass * 40f)
        for (i in 0 until Spectrum.N) smooth[i] += (Spectrum.bands[i] - smooth[i]) * min(1f, dt * 18f)
        fun group(a: Int, b: Int): Float { var s = 0f; for (i in a until b) s += smooth[i]; return s / (b - a) }

        val land = width > height
        val cx = width / 2f; val cy = height * (if (land) 0.44f else 0.42f) + nod * Theme.dp(10)
        val base = min(width, height) * (if (land) 0.17f else 0.19f) * core

        // Halo that breathes with the beat.
        grads()
        val halo = halo(pulse); gm.setScale(base * 3.2f / 1000f, base * 3.2f / 1000f); gm.postTranslate(cx, cy); halo.setLocalMatrix(gm)
        fill.shader = halo; c.drawCircle(cx, cy, base * 3.2f, fill); fill.shader = null

        // Dust drifting up with the highs.
        val highs = group(30, 48)
        if (dust.size < 70 && Math.random() < 0.6 + highs) dust.add(floatArrayOf((Math.random() * width).toFloat(), height + 10f, (Math.random() * 0.6 + 0.4).toFloat(), (Math.random() * 5).toFloat()))
        dust.forEach { it[1] -= dt * Theme.dp(30 + 140 * highs) * it[2]; it[0] += sin(t + it[3]) * dt * Theme.dp(8) }
        dust.removeAll { it[1] < -10 }
        dust.forEach { glow.color = alpha(pc(it[3].toInt()), (90 * it[2]).toInt()); c.drawCircle(it[0], it[1], Theme.dp(1.4f) * it[2] * (1 + highs), glow) }

        // Beat rings.
        rings.forEach { it[0] += dt * Theme.dp(460); it[1] -= dt * 1.0f }
        rings.removeAll { it[1] <= 0f }
        rings.forEach { line.strokeWidth = Theme.dp(2f); line.color = alpha(pc(it[2].toInt()), (it[1] * 150).toInt()); c.drawCircle(cx, cy, base * 1.12f + it[0], line) }

        // Colour-wheel ring of 96 mirrored bars.
        val n = 96; val maxLen = min(width, height) * (if (land) 0.2f else 0.24f); val r0 = base * 1.12f
        val sweep = sweepG!!
        matrix.setRotate(spinA * 0.5f); matrix.postTranslate(cx, cy); sweep.setLocalMatrix(matrix)
        bar.shader = sweep; bar.strokeWidth = (2 * PI.toFloat() * r0 / n) * 0.5f
        for (i in 0 until n) {
            val half = i % (n / 2); val m = if (i < n / 2) half else n / 2 - 1 - half
            val band = smooth[(m * (Spectrum.N - 1)) / (n / 2 - 1)]
            val a = (i.toFloat() / n) * 2 * PI.toFloat() + PI.toFloat() / 2
            val len = Theme.dp(3) + band * maxLen * (0.65f + 0.35f * pulse)
            val ca = cos(a); val sa = sin(a)
            c.drawLine(cx + ca * r0, cy + sa * r0, cx + ca * (r0 + len), cy + sa * (r0 + len), bar)
            if (band > 0.55f) { glow.color = alpha(pc(m / 10), 180); c.drawCircle(cx + ca * (r0 + len + Theme.dp(5)), cy + sa * (r0 + len + Theme.dp(5)), Theme.dp(1.6f), glow) }
        }
        bar.shader = null

        // Thin orbit with three dots circling, speed follows the bass.
        line.strokeWidth = Theme.dp(1.2f); line.color = alpha(pc(1), 120); c.drawCircle(cx, cy, base * 1.04f, line)
        for (k in 0 until 3) { val a = (spinA * (1.5f + k * 0.4f) + k * 120f) * PI.toFloat() / 180f
            glow.color = alpha(pc(k + 2), 230); c.drawCircle(cx + cos(a) * base * 1.04f, cy + sin(a) * base * 1.04f, Theme.dp(2.6f), glow) }

        // Centre: album art turning like a record, or a glowing disc.
        val disc = base * 0.96f
        c.save(); clip.rewind(); clip.addCircle(cx, cy, disc, android.graphics.Path.Direction.CW); c.clipPath(clip)
        val bm = art
        if (bm != null) { c.save(); c.rotate(spinA, cx, cy); artR.set(cx - disc, cy - disc, cx + disc, cy + disc); c.drawBitmap(bm, null, artR, fill); c.restore()
            fill.color = 0x55000000; c.drawCircle(cx, cy, disc, fill)
            line.blendMode = null; line.color = 0x22FFFFFF; line.strokeWidth = Theme.dp(1f); for (k in 1..4) c.drawCircle(cx, cy, disc * (0.35f + k * 0.15f), line); line.blendMode = android.graphics.BlendMode.PLUS }
        else { val dg = discG!!; gm.setScale(disc * 1.6f / 1000f, disc * 1.6f / 1000f); gm.postTranslate(cx - disc * 0.3f, cy - disc * 0.3f); dg.setLocalMatrix(gm); fill.shader = dg; c.drawCircle(cx, cy, disc, fill); fill.shader = null }
        c.restore()
        fill.color = Color.BLACK; c.drawCircle(cx, cy, disc * (0.14f + bass * 0.05f), fill)
        line.strokeWidth = Theme.dp(1.5f); line.color = alpha(Color.WHITE, (60 + pulse * 120).toInt()); c.drawCircle(cx, cy, disc, line)

        // Six silk ribbons: bass is the big slow wave, highs the fine fast ones; tapered at both ends.
        val wy = height * (if (land) 0.84f else 0.8f) + nod * Theme.dp(6)
        groups[0] = group(0, 4); groups[1] = group(4, 9); groups[2] = group(9, 16); groups[3] = group(16, 24); groups[4] = group(24, 34); groups[5] = group(34, 48)
        val steps = 64
        for (k in 0 until 6) {
            val level = groups[k]; val amp = Theme.dp(10) + level * Theme.dp(if (land) 46f else 64f) * (1f + pulse * 0.35f)
            val freq = 1.4f + k * 0.55f; val speed = 0.9f + k * 0.35f; val ph = k * 1.3f
            path.reset()
            for (i in 0..steps) { val u = i / steps.toFloat(); val env = env[i]
                val y = wy - env * amp * sin(u * freq * 2 * PI.toFloat() + t * speed + ph); if (i == 0) path.moveTo(0f, y) else path.lineTo(u * width, y) }
            for (i in steps downTo 0) { val u = i / steps.toFloat(); val env = env[i]
                val y = wy + env * amp * 0.35f * sin(u * freq * 2 * PI.toFloat() + t * speed + ph + 0.8f); path.lineTo(u * width, y) }
            path.close()
            ribbon.shader = ribbonG[k]
            c.drawPath(path, ribbon)
            path.reset()
            for (i in 0..steps) { val u = i / steps.toFloat(); val env = env[i]
                val y = wy - env * amp * sin(u * freq * 2 * PI.toFloat() + t * speed + ph); if (i == 0) path.moveTo(0f, y) else path.lineTo(u * width, y) }
            line.shader = lineG[k]
            line.strokeWidth = Theme.dp(1.6f + (5 - k) * 0.25f); c.drawPath(path, line); line.shader = null
        }
        ribbon.shader = null

        // Sparks.
        sparks.forEach { it[0] += it[2] * dt; it[1] += it[3] * dt; it[3] += Theme.dp(500) * dt; it[4] -= dt * 1.1f }
        sparks.removeAll { it[4] <= 0 }
        sparks.forEach { glow.color = alpha(pc(it[5].toInt()), (it[4] * 255).toInt()); c.drawCircle(it[0], it[1], Theme.dp(2.4f), glow) }

        if (prefs.snakeClock) {
            c.drawText(ClockText.now(context), cx, height * (if (land) 0.12f else 0.1f), clockP)
            title?.let { c.drawText(fit.of(it, small, width * 0.85f), cx, height * 0.96f, small) }
        }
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
        val i = Intent(ctx, StandbyActivity::class.java).putExtra(StandbyActivity.SNAKE, true).putExtra(StandbyActivity.WHY, "lock").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val pi = PendingIntent.getActivity(ctx, 31, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(ctx.resources.getIdentifier("ic_launcher_mono", "drawable", ctx.packageName).takeIf { it != 0 } ?: android.R.drawable.ic_media_play)
            .setContentTitle("Music snake").setContentText("Showing while music plays")
            .setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(pi, true).setAutoCancel(true).setTimeoutAfter(5000)
            .build()
        try { nm.notify(ID, n) } catch (_: Exception) {}
    }
    /**
     * Lock + snake, one tap: locks the phone and brings the snake up over the lock screen. It needs two one-time
     * permissions (lock the screen, and full-screen notifications on Android 14+); when one is missing it says so
     * and opens the right settings page, instead of quietly just opening the snake.
     * Returns false if it had to ask for a permission (start [setup] from a tile with [TileService.startActivityAndCollapse]).
     */
    /** The Snake button: does what you picked in Settings → Music snake → Snake button (open, or lock too). */
    fun button(ctx: Context): Boolean = if (Prefs.get(ctx).snakeButton == "lock") now(ctx) else { open(ctx); true }

    /** Just opens the snake: screen stays on, nothing gets locked, so no PIN afterwards. Locking the phone closes it. */
    fun open(ctx: Context) {
        try { ctx.startActivity(Intent(ctx, StandbyActivity::class.java).putExtra(StandbyActivity.SNAKE, true).putExtra(StandbyActivity.WHY, "open").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    fun now(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val setup = setup(app)
        if (setup != null) {
            android.widget.Toast.makeText(app, setup.second, android.widget.Toast.LENGTH_LONG).show()
            try { ctx.startActivity(setup.first.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
                ctx.startActivity(Intent(ctx, StandbyActivity::class.java).putExtra(StandbyActivity.SNAKE, true).putExtra(StandbyActivity.WHY, "open").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return false
        }
        me.khanamir.lifeos.lock.Locker.lock(app)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ onScreenOff(app, force = true) }, 700)
        return true
    }

    /** The permission still missing for Lock + snake, as the settings page to open and a line explaining it; null when ready. */
    fun setup(ctx: Context): Pair<Intent, String>? {
        if (!me.khanamir.lifeos.lock.Locker.isActive(ctx))
            return (me.khanamir.lifeos.lock.Locker.lock(ctx) ?: return null) to "Lock + snake: allow LIFE.OS to lock the screen (once)"
        if (!canFullScreen(ctx) && Build.VERSION.SDK_INT >= 34)
            return Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:" + ctx.packageName)) to
                "Lock + snake: allow full-screen notifications for LIFE.OS (once), so the snake can show on the lock screen"
        return null
    }

    fun clear(ctx: Context) { try { ctx.getSystemService(NotificationManager::class.java)?.cancel(ID) } catch (_: Exception) {} }
}
