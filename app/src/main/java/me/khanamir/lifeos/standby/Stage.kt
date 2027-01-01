package me.khanamir.lifeos.standby

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaMetadata
import android.media.MediaRecorder
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import me.khanamir.lifeos.data.Power
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.Net
import me.khanamir.lifeos.feed.News
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.media.Lyrics
import me.khanamir.lifeos.media.Player
import me.khanamir.lifeos.theme.Theme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Listens to the room through the microphone when the phone itself isn't playing anything, so the
 * visualizer dances to a speaker, a party or a car stereo. Sound is turned into 48 levels on the spot;
 * nothing is recorded, saved or sent. Android shows its green microphone dot while this runs.
 */
object Mic {
    @Volatile var wanted = false
    @Volatile private var run = false
    private var th: Thread? = null
    /** Bumped on every start and stop, so a loop left over from a quick stop-then-start ends itself. */
    @Volatile private var gen = 0

    fun start(ctx: Context) {
        if (th != null || !Spectrum.granted(ctx) || !Prefs.get(ctx).snakeMic) return
        run = true
        val my = ++gen
        th = Thread({ loop(my) }, "lifeos-mic").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() }
    }
    fun stop() { run = false; gen++; th = null; wanted = false }

    @SuppressLint("MissingPermission")   // checked in start()
    private fun loop(my: Int) {
        val sr = 22050; val n = 1024
        var rec: AudioRecord? = null
        val buf = ShortArray(n); val re = FloatArray(n); val im = FloatArray(n)
        val win = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / (n - 1))).toFloat() }
        try {
            while (run && gen == my) {
                if (!wanted) { rec?.let { try { it.stop() } catch (_: Exception) {}; it.release() }; rec = null; Thread.sleep(300); continue }
                if (rec == null) {
                    val minB = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    val r = AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minB, n * 4))
                    if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); Thread.sleep(2000); continue }
                    r.startRecording(); rec = r
                }
                var got = 0
                while (got < n && run && gen == my) { val k = rec.read(buf, got, n - got); if (k <= 0) break; got += k }
                if (got < n) { Thread.sleep(50); continue }
                for (i in 0 until n) { re[i] = buf[i] / 32768f * win[i]; im[i] = 0f }
                fft(re, im)
                Spectrum.feedMic(re, im, buf)
            }
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("mic", e) }
        finally { rec?.let { try { it.stop() } catch (_: Exception) {}; it.release() } }
    }

    /** In-place radix-2 FFT. */
    fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k; val b = a + len / 2
                    val tr = re[b] * cr - im[b] * ci; val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/** The playing song, its position, and its time-synced lyrics (from lrclib.net, standard build only). */
object NowTrack {
    private var mc: MediaController? = null
    private var at = 0L
    var title = ""; private set
    var artist = ""; private set
    @Volatile var lines: List<Lyrics.Line> = emptyList(); private set
    private var key = ""

    fun refresh(ctx: Context) {
        val now = SystemClock.uptimeMillis(); if (now - at < 1200) return; at = now
        val sessions = try { ctx.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(SignalService.component(ctx)) } catch (e: Exception) { null }
        mc = sessions?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (mc != null) lastMc = mc else if (lastMc != null && sessions?.none { it.sessionToken == lastMc?.sessionToken } == true) lastMc = null
        if (mc == null && lastMc != null && !Player.playing) mc = lastMc   // paused: keep showing and controlling it
        val md = mc?.metadata
        val t: String; val a: String; val d: Long
        if (md != null) { t = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""; a = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""; d = md.getLong(MediaMetadata.METADATA_KEY_DURATION) }
        else if (Player.playing) { val c = Player.current; t = c?.title ?: ""; a = c?.artist ?: ""; d = Player.duration() }
        else { t = ""; a = ""; d = 0 }
        title = t; artist = a
        val k = "$t|$a"
        if (k == key) return
        key = k; lines = emptyList()
        // Lyrics load for the snake screen, and for singing along in the equalizer's Vocals only / Music only.
        if (t.isBlank() || (!Prefs.get(ctx).snakeLyrics && me.khanamir.lifeos.media.EqStore.vocal == 0) || !News.available(ctx)) return
        dur = d
        Net.async({ Lyrics.find(t, a, d, Prefs.get(ctx).lyricsAnyScript) }) { r ->
            if (key != k) return@async
            val l = r?.filter { it.text.isNotBlank() || it.ms >= 0 } ?: emptyList()
            approx = l.isNotEmpty() && l.all { it.ms < 0 }
            // Plain lyrics (no timestamps): spread over the song so they still move along with it.
            lines = if (approx && d > 30_000) l.mapIndexed { i, x -> Lyrics.Line((d * (0.07 + 0.86 * i / l.size)).toLong(), x.text) } else if (approx) emptyList() else l
        }
    }
    /** Reads the song and its lyrics again on the next refresh (after a setting that affects lyrics changed). */
    fun reload() { key = ""; at = 0L }
    @Volatile var approx = false; private set
    var dur = 0L; private set
    fun duration(): Long = mc?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: if (Player.current != null) Player.duration() else dur
    fun isPlaying(): Boolean = mc?.playbackState?.state == PlaybackState.STATE_PLAYING || (mc == null && Player.playing)

    /** Controls for whatever is playing: another app (through its media session) or the LIFE.OS player. */
    fun toggle(ctx: Context) { val c = mc ?: lastMc; if (c != null) { if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play() } else Player.toggle(ctx); at = 0L }
    fun next(ctx: Context) { (mc ?: lastMc)?.transportControls?.skipToNext() ?: Player.next(ctx); at = 0L }
    fun prev(ctx: Context) { (mc ?: lastMc)?.transportControls?.skipToPrevious() ?: Player.prev(ctx); at = 0L }
    fun seek(ms: Long) { (mc ?: lastMc)?.transportControls?.seekTo(ms) ?: Player.seek(ms) }
    private var lastMc: MediaController? = null

    fun position(): Long {
        val c = mc
        if (c == null) return if (Player.playing) Player.position() else -1
        val st = c.playbackState ?: return -1
        var pos = st.position
        if (st.state == PlaybackState.STATE_PLAYING && st.lastPositionUpdateTime > 0) pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        return pos
    }
}

/**
 * Club lighting behind the visualizer and lyrics in front of it. Both views call [back] before
 * drawing and [front] after, so the snake and the groove share one stage.
 */
class Stage(private val ctx: Context) {
    private val add = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val path = Path()
    private val hsv = FloatArray(3)
    private fun hue(h: Float, a: Int, v: Float = 1f): Int { hsv[0] = ((h % 360) + 360) % 360; hsv[1] = 0.85f; hsv[2] = v.coerceIn(0f, 1f); return Color.HSVToColor(a.coerceIn(0, 255), hsv) }
    private val prefs = Prefs.get(ctx)
    private var hueBase = (Math.random() * 360).toFloat()
    private var seenBeat = 0
    private var flash = 0f

    // Mirror-ball spots: fixed points on a sphere, rotating.
    private val spots = Array(36) { floatArrayOf((Math.random() * 2 * PI).toFloat(), (Math.random() * 2 - 1).toFloat(), (Math.random() * 360).toFloat()) }

    /** Full-screen flood: the visualizer draws over it faintly. */
    val flood get() = prefs.djMode == 1

    // ---- Flood: the whole screen is the light, one vivid colour per beat, fading in and out ----
    private var floodHue = (Math.random() * 360).toFloat()
    private var floodBeat = 0
    private var flashAt = 0L
    private val floodP = Paint()
    private fun floodDraw(c: Canvas, w: Int, h: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        if (Spectrum.beats != floodBeat) {
            floodBeat = Spectrum.beats
            // At most about three flashes a second: faster flashing can trigger seizures in some people.
            if (now - flashAt >= 333) { flashAt = now; floodHue = (floodHue + 70f + (Math.random() * 80).toFloat()) % 360f }
        }
        val since = (now - flashAt).toFloat()
        val env = if (since < 70f) since / 70f else kotlin.math.exp(-(since - 70f) / 380f)     // fade in, then fade out
        val glow = 0.1f + Spectrum.bass() * 0.35f + Spectrum.pulse * 0.1f
        var level = maxOf(env * 0.95f, glow).coerceIn(0f, 1f)
        if (Power.calm(ctx)) level *= 0.6f
        val mid = hue(floodHue, 255, level)
        val edge = hue(floodHue + 35f, 255, level * 0.7f)
        floodP.shader = RadialGradient(w / 2f, h * 0.45f, maxOf(w, h) * 0.8f, intArrayOf(mid, edge), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), floodP)
    }

    fun back(c: Canvas, w: Int, h: Int, t: Float, dt: Float) {
        if (w == 0 || prefs.djMode == 0) return
        if (prefs.djMode == 1) { floodDraw(c, w, h); return }
        val calm = Power.calm(ctx)
        val pulse = Spectrum.pulse; val bass = Spectrum.bass()
        if (Spectrum.beats != seenBeat) {
            seenBeat = Spectrum.beats; hueBase += 37f
            if (seenBeat % 8 == 0 && bass > 0.45f && !calm) flash = 1f
        }
        hueBase += dt * 14f
        // Beams from the ceiling, sweeping at different speeds.
        val beams = if (calm) 3 else 6
        val len = hypot(w.toFloat(), h.toFloat()) * 1.05f
        for (i in 0 until beams) {
            val sx = w * (i + 0.5f) / beams
            val sy = -Theme.dp(12)
            val sweep = sin(t * (0.35f + i * 0.13f) + i * 1.7f) * 0.62f + sin(t * 0.9f + i) * 0.12f * (1 + bass)
            val ang = (PI / 2).toFloat() + sweep
            val spread = 0.07f + bass * 0.05f + pulse * 0.03f
            val a1 = ang - spread; val a2 = ang + spread
            path.reset(); path.moveTo(sx, sy)
            path.lineTo(sx + cos(a1) * len, sy + sin(a1) * len); path.lineTo(sx + cos(a2) * len, sy + sin(a2) * len); path.close()
            val al = (26 + bass * 70 + pulse * 55).toInt()
            val col = hue(hueBase + i * (360f / beams), al)
            add.shader = RadialGradient(sx, sy, len, intArrayOf(col, (col and 0x00FFFFFF) or ((al / 3) shl 24), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(path, add)
            // Hot source lamp.
            add.shader = null; add.color = hue(hueBase + i * (360f / beams), (120 + pulse * 120).toInt()); c.drawCircle(sx, 0f, Theme.dp(5) + pulse * Theme.dp(4), add)
        }
        add.shader = null
        // Floor wash that breathes on the bass.
        val fw = w * (0.6f + bass * 0.4f)
        add.shader = RadialGradient(w / 2f, h * 1.02f, fw, intArrayOf(hue(hueBase + 180, (50 + bass * 90).toInt()), 0), null, Shader.TileMode.CLAMP)
        c.drawCircle(w / 2f, h * 1.02f, fw, add); add.shader = null
        // Mirror-ball reflections drifting across the room.
        if (!calm) {
            val rot = t * 0.5f
            for (s in spots) {
                val lon = s[0] + rot; val lat = s[1]
                val z = cos(lon) * sqrt(1 - lat * lat); if (z < 0) continue
                val x = w / 2f + sin(lon) * sqrt(1 - lat * lat) * w * 0.55f
                val y = h * 0.45f + lat * h * 0.48f
                val tw = 0.5f + 0.5f * sin(t * 5f + s[2])
                dot.color = hue(s[2] + hueBase * 0.3f, (z * tw * (90 + pulse * 120)).toInt(), 1f)
                c.drawCircle(x, y, Theme.dp(2f + z * 2.5f + pulse * 1.5f), dot)
            }
        }
        // A soft white flash every eighth strong beat. Kept faint on purpose.
        if (flash > 0.01f) { c.drawColor(Color.argb((flash * 34).toInt(), 255, 255, 255)); flash *= 0.8f }
    }

    // ---- Lyrics ----------------------------------------------------------------------------------
    /*
     * Karaoke window, two lines tall. The line being sung sits on top: it starts soft (washed-out colours) and fills
     * with full colour from the start of the line to the end as it's sung. The next line waits below, smaller and
     * softer. When the next line is due, everything glides up: the sung line drifts out of the top, the waiting line
     * rises into its place and grows, and the one after rises in from below. Nothing ever shows outside the window.
     */
    private val bold = Typeface.create(Typeface.SANS_SERIF, 900, false)
    private val lyr = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textAlign = Paint.Align.LEFT }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; color = Color.argb(170, 0, 0, 0) }
    private val mat = Matrix()
    private var rainbow: LinearGradient? = null; private var rainbowW = 0
    private var cur = -1; private var from = -1; private var changedAt = 0L
    private class Laid(val rows: List<String>, val size: Float, val rtl: Boolean)
    private val laid = HashMap<Int, Laid>()
    private var laidFor: Any? = null; private var laidW = 0
    private val NEXT_SCALE = 0.78f
    private val GLIDE = 460L

    /** One row if it fits (shrinking a little), else two rows split at the space nearest the middle. */
    private fun fit(text: String, w: Int, land: Boolean, slot: Float): Laid {
        val maxW = w * 0.88f
        val rtl = text.firstOrNull { Character.isLetter(it) }?.let { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } } == true
        var sz = Theme.dp(if (land) 28 else 34); val minS = Theme.dp(if (land) 19 else 23)
        lyr.textSize = sz
        while (lyr.measureText(text) > maxW && sz > minS) { sz -= Theme.dp(1); lyr.textSize = sz }
        if (lyr.measureText(text) <= maxW) return Laid(listOf(text), sz, rtl)
        val mid = text.length / 2
        val sp = (0 until text.length).filter { text[it] == ' ' }.minByOrNull { abs(it - mid) } ?: mid
        val a = text.substring(0, sp).trim(); val b = text.substring(sp).trim()
        sz = min(Theme.dp(if (land) 26 else 30), slot / 2.5f); lyr.textSize = sz
        while (max(lyr.measureText(a), lyr.measureText(b)) > maxW && sz > Theme.dp(14)) { sz -= Theme.dp(1); lyr.textSize = sz }
        return Laid(listOf(a, b), sz, rtl)
    }

    /** How far through line [i] the singer is (0..1). The fill takes about as long as the words, never past the next line. */
    private fun sung(lines: List<Lyrics.Line>, i: Int, pos: Long): Float {
        val l = lines.getOrNull(i) ?: return 0f
        val nextAt = lines.getOrNull(i + 1)?.ms ?: (l.ms + 6000)
        val gap = (nextAt - l.ms).coerceAtLeast(300)
        val words = l.text.length
        val dur = min(gap * 0.94f, max(900f, 350f + words * 95f)).coerceAtLeast(250f)
        return ((pos - l.ms) / dur).coerceIn(0f, 1f)
    }

    fun front(c: Canvas, w: Int, h: Int, t: Float) {
        if (!prefs.snakeLyrics || w == 0) return
        NowTrack.refresh(ctx)
        val lines = NowTrack.lines; if (lines.isEmpty()) { cur = -1; return }
        val pos = NowTrack.position(); if (pos < 0) return
        val land = w > h
        val slot = Theme.dp(if (land) 50 else 62)
        if (laidFor !== lines || laidW != w) { laid.clear(); laidFor = lines; laidW = w }
        fun lay(k: Int): Laid? = lines.getOrNull(k)?.let { l -> laid.getOrPut(k) { fit(l.text.ifBlank { "♪  ♪  ♪" }, w, land, slot) } }
        val i = lines.indexOfLast { it.ms <= pos + 150 }
        val now = SystemClock.uptimeMillis()
        if (i != cur) { from = cur; cur = i; changedAt = now }
        if (rainbowW != w) {
            rainbowW = w
            val cols = IntArray(8) { hue(it * 51f, 255) }; cols[7] = cols[0]
            rainbow = LinearGradient(0f, 0f, w * 0.9f, 0f, cols, null, Shader.TileMode.REPEAT)
        }
        mat.setTranslate(t * Theme.dp(60), 0f); rainbow!!.setLocalMatrix(mat)
        val top = h * (if (land) 0.66f else 0.69f)   // the sung line's centre, above the player bar
        val g = ease((now - changedAt) / GLIDE.toFloat())
        val pulse = 1 + Spectrum.pulse * 0.03f
        // The window: the sung line and the next one. Anything else is clipped away.
        c.save()
        c.clipRect(0f, top - slot * 0.72f, w.toFloat(), top + slot * 1.62f)
        val stepping = from >= -1 && cur == from + 1 && g < 1f
        if (stepping) {
            // Glide up by one line.
            if (from >= 0) lay(from)?.let { drawLine(c, it, w, top - slot * g, 1f, (1f - g) * (1f - g), 1f) }   // gone before it reaches the window's top edge
            lay(cur)?.let { drawLine(c, it, w, top + slot * (1 - g), lerp(NEXT_SCALE, pulse, g), 1f, sung(lines, cur, pos)) }
            lay(cur + 1)?.let { drawLine(c, it, w, top + slot * (2 - g), NEXT_SCALE, g, 0f, soft = true) }
        } else {
            // Settled, or a jump (seek, new song): the new pair fades in where it belongs.
            val a = if (g < 1f && from != cur) g else 1f
            if (cur >= 0) lay(cur)?.let { drawLine(c, it, w, top, pulse, a, sung(lines, cur, pos)) }
            lay(cur + 1)?.let { drawLine(c, it, w, top + slot, NEXT_SCALE, a, 0f, soft = true) }
        }
        c.restore()
    }

    private fun lerp(a: Float, b: Float, p: Float) = a + (b - a) * p
    private fun ease(p: Float) = 1 - (1 - p.coerceIn(0f, 1f)).pow(3)

    /**
     * One lyric line centred at [cy]: the whole line soft, then the sung part ([fill], left to right, or right to
     * left for Urdu and Arabic) in full colour on top. Rows are drawn whole, so Hindi letters and vowel signs join.
     */
    private fun drawLine(c: Canvas, l: Laid, w: Int, cy: Float, scale: Float, alpha: Float, fill: Float, soft: Boolean = false) {
        if (alpha <= 0.01f) return
        val size = l.size * scale
        lyr.textSize = size; edge.textSize = size; edge.strokeWidth = size * 0.14f
        lyr.shader = rainbow
        val lineH = size * 1.16f
        val widths = l.rows.map { lyr.measureText(it) }
        var budget = fill * widths.sum()
        val y0 = cy - lineH * (l.rows.size - 1) / 2f
        val fm = lyr.fontMetrics
        l.rows.forEachIndexed { r, row ->
            val rw = widths[r]
            val x = (w - rw) / 2f
            val base = y0 + r * lineH - (fm.ascent + fm.descent) / 2f
            // Soft layer: washed-out colours (the next line is softer still).
            val softA = if (soft) 0.42f else 0.5f
            edge.alpha = (255 * alpha * softA * 0.6f).toInt(); lyr.alpha = (255 * alpha * softA).toInt()
            c.drawText(row, x, base, edge); c.drawText(row, x, base, lyr)
            // Sung layer: full colour, revealed as the line is sung.
            val done = budget.coerceIn(0f, rw); budget -= rw
            if (done > 0f) {
                c.save()
                if (l.rtl) c.clipRect(x + rw - done, base + fm.ascent - size * 0.3f, x + rw + size, base + fm.descent + size * 0.3f)
                else c.clipRect(x - size, base + fm.ascent - size * 0.3f, x + done, base + fm.descent + size * 0.3f)
                edge.alpha = (255 * alpha * 0.75f).toInt(); lyr.alpha = (255 * alpha).toInt()
                c.drawText(row, x, base, edge); c.drawText(row, x, base, lyr)
                c.restore()
            }
        }
        lyr.shader = null
    }
}

/**
 * A little sun in the corner. Touch and slide up or down to set the brightness of this screen; it fades
 * to a faint dot when you leave it alone.
 */
class BrightnessDial(private val act: Activity) : View(act) {
    private val prefs = Prefs.get(act)
    private var value = prefs.standbyBrightness.coerceIn(1, 100) / 100f
    private var open = 0f; private var holding = false; private var lastTouch = 0L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init { isClickable = true; contentDescription = "Brightness"; alpha = 0.35f; wake() }

    fun wake() { lastTouch = SystemClock.uptimeMillis(); animate().alpha(1f).setDuration(180).start(); postDelayed(::sleepIfIdle, 4200) }
    private fun sleepIfIdle() { if (!holding && SystemClock.uptimeMillis() - lastTouch >= 4000) { animate().alpha(0.3f).setDuration(600).start(); open = 0f; invalidate() } }

    private fun apply() {
        act.window.attributes = act.window.attributes.apply { screenBrightness = value.coerceIn(0.01f, 1f) }
        prefs.standbyBrightness = (value * 100).toInt().coerceIn(1, 100)
    }

    private val knobR get() = Theme.dp(18)
    private val trackTop get() = Theme.dp(14)
    private val trackBot get() = height - knobR * 2 - Theme.dp(16)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { holding = true; open = 1f; wake(); parent?.requestDisallowInterceptTouchEvent(true); invalidate() }
            MotionEvent.ACTION_MOVE -> if (e.y < trackBot + Theme.dp(8)) {
                value = (1 - (e.y - trackTop) / (trackBot - trackTop)).coerceIn(0.01f, 1f); apply(); invalidate()
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { holding = false; lastTouch = SystemClock.uptimeMillis(); postDelayed(::sleepIfIdle, 4200) }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val ky = height - knobR - Theme.dp(6)
        if (open > 0f) {
            p.style = Paint.Style.FILL
            p.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(cx - Theme.dp(3), trackTop, cx + Theme.dp(3), trackBot, Theme.dp(3), Theme.dp(3), p)
            val fy = trackBot - (trackBot - trackTop) * value
            p.color = Color.argb(220, 255, 255, 255); c.drawRoundRect(cx - Theme.dp(3), fy, cx + Theme.dp(3), trackBot, Theme.dp(3), Theme.dp(3), p)
            c.drawCircle(cx, fy, Theme.dp(8), p)
        }
        // Sun glyph: disc plus eight rays, bigger rays when brighter.
        p.color = Color.argb(40, 255, 255, 255); p.style = Paint.Style.FILL; c.drawCircle(cx, ky, knobR, p)
        p.color = Color.WHITE; c.drawCircle(cx, ky, Theme.dp(4.5f), p)
        p.style = Paint.Style.STROKE; p.strokeWidth = Theme.dp(1.5f); p.strokeCap = Paint.Cap.ROUND
        val r1 = Theme.dp(7.5f); val r2 = r1 + Theme.dp(2f + value * 3f)
        for (k in 0 until 8) { val a = k * PI.toFloat() / 4; c.drawLine(cx + cos(a) * r1, ky + sin(a) * r1, cx + cos(a) * r2, ky + sin(a) * r2, p) }
    }
}

@Suppress("unused") private fun log10(x: Double) = ln(x) / ln(10.0)


/**
 * A slim player bar for the music screen: elapsed and total time, a seek line you can drag, and previous,
 * play/pause and next. Works for any app's music (YouTube included) through its media session. Fades back
 * after a few seconds; any tap on the screen brings it up.
 */
class MediaBar(ctx: Context) : View(ctx) {
    private val pT = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); textSize = Theme.dp(12); typeface = me.khanamir.lifeos.theme.Type.medium }
    private val pL = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val pF = Paint(Paint.ANTI_ALIAS_FLAG)
    private var dragging = false; private var dragFrac = 0f
    private val prevR = android.graphics.RectF(); private val playR = android.graphics.RectF(); private val nextR = android.graphics.RectF()
    private var lastTouch = 0L

    init { isClickable = true; alpha = 0.75f }
    fun wake() { lastTouch = android.os.SystemClock.uptimeMillis(); animate().alpha(1f).setDuration(160).start() }
    private fun fmt(ms: Long): String { if (ms <= 0) return "0:00"; val s = ms / 1000; return if (s >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60) }

    private fun lineY() = Theme.dp(14)
    private fun lineL() = Theme.dp(44); private fun lineR() = width - Theme.dp(44)

    override fun onDraw(c: Canvas) {
        NowTrack.refresh(context)
        val dur = NowTrack.duration(); val pos = NowTrack.position().coerceAtLeast(0)
        val frac = if (dragging) dragFrac else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
        val y = lineY()
        pT.textAlign = Paint.Align.RIGHT; c.drawText(fmt(if (dragging) (dragFrac * dur).toLong() else pos), lineL() - Theme.dp(8), y + Theme.dp(4), pT)
        pT.textAlign = Paint.Align.LEFT; c.drawText(if (dur > 0) fmt(dur) else "Live", lineR() + Theme.dp(8), y + Theme.dp(4), pT)
        pL.strokeWidth = Theme.dp(3); pL.color = 0x44FFFFFF; c.drawLine(lineL(), y, lineR(), y, pL)
        if (dur > 0) { pL.color = 0xEEFFFFFF.toInt(); c.drawLine(lineL(), y, lineL() + (lineR() - lineL()) * frac, y, pL)
            pF.color = Color.WHITE; c.drawCircle(lineL() + (lineR() - lineL()) * frac, y, Theme.dp(if (dragging) 8f else 5f), pF) }
        // Buttons.
        val by = Theme.dp(52); val gap = Theme.dp(64); val cx = width / 2f
        prevR.set(cx - gap - Theme.dp(22), by - Theme.dp(22), cx - gap + Theme.dp(22), by + Theme.dp(22))
        playR.set(cx - Theme.dp(26), by - Theme.dp(26), cx + Theme.dp(26), by + Theme.dp(26))
        nextR.set(cx + gap - Theme.dp(22), by - Theme.dp(22), cx + gap + Theme.dp(22), by + Theme.dp(22))
        pF.color = 0x33FFFFFF; c.drawCircle(playR.centerX(), playR.centerY(), Theme.dp(26), pF)
        me.khanamir.lifeos.theme.Glyphs.draw(c, if (NowTrack.isPlaying()) me.khanamir.lifeos.theme.Glyphs.PAUSE else me.khanamir.lifeos.theme.Glyphs.PLAY, playR.centerX(), playR.centerY(), Theme.dp(24), Color.WHITE)
        me.khanamir.lifeos.theme.Glyphs.draw(c, me.khanamir.lifeos.theme.Glyphs.PREV, prevR.centerX(), prevR.centerY(), Theme.dp(22), 0xDDFFFFFF.toInt())
        me.khanamir.lifeos.theme.Glyphs.draw(c, me.khanamir.lifeos.theme.Glyphs.NEXT, nextR.centerX(), nextR.centerY(), Theme.dp(22), 0xDDFFFFFF.toInt())
        if (!dragging && android.os.SystemClock.uptimeMillis() - lastTouch > 4000 && alpha > 0.76f) animate().alpha(0.55f).setDuration(600).start()
        if (isShown) postInvalidateDelayed(if (dragging) 16 else 250)
    }

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        wake()
        val onLine = e.y < Theme.dp(30) && e.x in lineL() - Theme.dp(12)..lineR() + Theme.dp(12)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> if (onLine && NowTrack.duration() > 0) { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); dragFrac = ((e.x - lineL()) / (lineR() - lineL())).coerceIn(0f, 1f); invalidate() }
            android.view.MotionEvent.ACTION_MOVE -> if (dragging) { dragFrac = ((e.x - lineL()) / (lineR() - lineL())).coerceIn(0f, 1f); invalidate() }
            android.view.MotionEvent.ACTION_UP -> {
                if (dragging) { NowTrack.seek((dragFrac * NowTrack.duration()).toLong()); dragging = false }
                else {
                    val tick = { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                    when { playR.contains(e.x, e.y) -> { NowTrack.toggle(context); tick() }; prevR.contains(e.x, e.y) -> { NowTrack.prev(context); tick() }; nextR.contains(e.x, e.y) -> { NowTrack.next(context); tick() } }
                }
                invalidate()
            }
            android.view.MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}
