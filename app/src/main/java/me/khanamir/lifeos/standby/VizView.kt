package me.khanamir.lifeos.standby

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.media.Player
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.min

/** Draws a [Viz] screen on an Android canvas. */
class CanvasG : G {
    var c: Canvas? = null
    override var w = 0f; override var h = 0f
    private val fillN = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillA = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val strokeN = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val strokeA = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; blendMode = BlendMode.PLUS }
    private val dotP = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.PLUS }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Type.medium }
    private val gradP = Paint(); private val grads = HashMap<Long, Shader>(); private val gm = Matrix()
    private val path = Path(); private val r = RectF()
    private val m = Matrix(); private val fbP = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Previous frame, for feedback screens (null when drawing straight to the screen). */
    var prev: Bitmap? = null

    override fun clear(c0: Int) { c?.drawColor(c0 or 0xFF000000.toInt(), PorterDuff.Mode.SRC) }
    override fun rect(l: Float, t: Float, r0: Float, b: Float, c0: Int, add: Boolean) { val p = if (add) fillA else fillN; p.color = c0; c?.drawRect(l, t, r0, b, p) }
    override fun vgrad(l: Float, t: Float, r0: Float, b: Float, c0: Int, c1: Int, add: Boolean) {
        if (b - t < 0.5f) return
        // One unit-height gradient per colour pair, kept and stretched into place with a matrix: the bars of a
        // spectrum repeat the same colours every frame, so nothing new is made while it plays.
        val key = (c0.toLong() shl 32) or (c1.toLong() and 0xFFFFFFFFL)
        val sh = grads.getOrPut(key) { if (grads.size > 400) grads.clear(); android.graphics.LinearGradient(0f, 0f, 0f, 1f, c0, c1, Shader.TileMode.CLAMP) }
        gm.setScale(1f, b - t); gm.postTranslate(0f, t); sh.setLocalMatrix(gm)
        gradP.shader = sh; gradP.blendMode = if (add) BlendMode.PLUS else null
        c?.drawRect(l, t, r0, b, gradP); gradP.shader = null
    }
    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, c0: Int, add: Boolean) { val p = if (add) strokeA else strokeN; p.color = c0; p.strokeWidth = width; c?.drawLine(x0, y0, x1, y1, p) }
    override fun circle(cx: Float, cy: Float, r0: Float, c0: Int, add: Boolean) { val p = if (add) fillA else fillN; p.color = c0; c?.drawCircle(cx, cy, r0, p) }
    override fun ring(cx: Float, cy: Float, r0: Float, width: Float, c0: Int, add: Boolean) { val p = if (add) strokeA else strokeN; p.color = c0; p.strokeWidth = width; c?.drawCircle(cx, cy, r0, p) }
    override fun glow(cx: Float, cy: Float, r0: Float, c0: Int) {
        if (r0 < 0.5f) return
        // A white soft dot tinted by a cached colour filter: no new objects per frame.
        dotP.colorFilter = tint(c0); dotP.alpha = (c0 ushr 24)
        r.set(cx - r0, cy - r0, cx + r0, cy + r0); c?.drawBitmap(DOT, null, r, dotP)
    }
    override fun path(x: FloatArray, y: FloatArray, n: Int, width: Float, c0: Int, closed: Boolean, add: Boolean) {
        if (n < 2) return
        path.reset(); path.moveTo(x[0], y[0]); for (i in 1 until n) path.lineTo(x[i], y[i]); if (closed) path.close()
        val p = if (add) strokeA else strokeN; p.color = c0; p.strokeWidth = width; c?.drawPath(path, p)
    }
    override fun fill(x: FloatArray, y: FloatArray, n: Int, c0: Int, add: Boolean) {
        if (n < 3) return
        path.reset(); path.moveTo(x[0], y[0]); for (i in 1 until n) path.lineTo(x[i], y[i]); path.close()
        val p = if (add) fillA else fillN; p.color = c0; c?.drawPath(path, p)
    }
    override fun text(s: String, x: Float, y: Float, size: Float, c0: Int, center: Boolean) {
        textP.textSize = size; textP.color = c0; textP.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT; c?.drawText(s, x, y, textP)
    }
    override fun feedback(zoom: Float, deg: Float, keep: Float) {
        val cv = c ?: return
        cv.drawColor(Color.BLACK, PorterDuff.Mode.SRC)
        val p = prev ?: return
        m.reset(); m.postTranslate(-w / 2, -h / 2); m.postScale(zoom, zoom); m.postRotate(deg); m.postTranslate(w / 2, h / 2)
        fbP.alpha = (keep * 255).toInt(); cv.drawBitmap(p, m, fbP)
    }

    private val tints = HashMap<Int, PorterDuffColorFilter>()
    private fun tint(c0: Int): PorterDuffColorFilter {
        val key = (c0 and 0xF8F8F8)   // 5 bits a channel is plenty for a soft glow
        return tints.getOrPut(key) { if (tints.size > 4000) tints.clear(); PorterDuffColorFilter(key or 0xFF000000.toInt(), PorterDuff.Mode.MULTIPLY) }
    }

    companion object {
        /** White soft dot, 64 px: bright middle fading to clear. */
        val DOT: Bitmap by lazy {
            val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(32f, 32f, 32f, intArrayOf(0xFFFFFFFF.toInt(), 0x66FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP) }
            Canvas(b).drawCircle(32f, 32f, 32f, p); b
        }
    }
}

/**
 * A music visualizer screen ([Viz]): feeds it the music each frame, keeps DJ lights, lyrics, the clock and the
 * song title working, and runs feedback screens in a small buffer that is stretched to fill the screen.
 */
class VizView(ctx: Context, val style: Int, private val demo: Boolean = false) : View(ctx) {
    private val viz = Viz.make(style) ?: NeonRings()
    private val prefs = Prefs.get(ctx)
    private val stage = Stage(ctx)
    private val g = CanvasG()
    private val a = Audio()
    private val t0 = SystemClock.uptimeMillis(); private var last = t0; private var stT = 0f
    private var title: String? = null; private var titleAt = 0L; private var media = false
    private var seenBeat = 0
    private val beatTimes = LongArray(8); private var beatN = 0
    private var buf: Bitmap? = null; private var prevBuf: Bitmap? = null; private var bufC: Canvas? = null; private var prevC: Canvas? = null
    private val dst = RectF(); private val blit = Paint(Paint.FILTER_BITMAP_FLAG)
    private val clockP = Theme.text(0x99FFFFFF.toInt(), 44f, Type.medium, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val small = Theme.text(0x80FFFFFF.toInt(), 14f).apply { textAlign = Paint.Align.CENTER }

    init { setBackgroundColor(Color.BLACK) }
    private val listening = Listening(this); private val fit = Fit()
    override fun onAttachedToWindow() { super.onAttachedToWindow(); titleAt = 0; listening.update() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); titleAt = 0; listening.update() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); listening.update(); buf?.recycle(); prevBuf?.recycle(); buf = null; prevBuf = null; bufC = null; prevC = null }

    override fun onDraw(c: Canvas) {
        try {
            val tt = SystemClock.uptimeMillis() / 1000f; val d = (tt - stT).coerceIn(0f, 0.05f); stT = tt
            if (stage.flood) { stage.back(c, width, height, tt, d); c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), 110); frame(c); c.restore() }
            else { frame(c); stage.back(c, width, height, tt, d) }   // beams and spots add light over the picture
            stage.front(c, width, height, tt)
            if (prefs.snakeClock && viz.overlay) {
                val land = width > height
                c.drawText(ClockText.now(context), width / 2f, height * (if (land) 0.12f else 0.08f), clockP)
                title?.let { c.drawText(fit.of(it, small, width * 0.85f), width / 2f, height * 0.965f, small) }
            }
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("viz", e) }
        if (me.khanamir.lifeos.data.Power.calm(context)) postInvalidateDelayed(50) else postInvalidateOnAnimation()
    }

    private fun frame(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val dt = ((now - last) / 1000f).coerceIn(0.001f, 0.05f); last = now
        val t = (now - t0) / 1000f
        if (now - titleAt > 500) {
            val sn = PlayingNow.snapshot(context)
            if (sn.ready) { title = sn.title; media = demo || title != null || Player.playing; Mic.wanted = title == null && !Player.playing } else media = demo || Player.playing
            titleAt = now
        }
        val playing = media || Spectrum.micLive
        Spectrum.step(playing, t)
        a.t = t; a.dt = dt; a.title = title
        val k = min(1f, dt * 18f)
        for (i in 0 until 48) a.bands[i] += (Spectrum.bands[i] - a.bands[i]) * k
        for (i in 0 until 128) a.wave[i] += (Spectrum.wave[i] - a.wave[i]) * 0.6f
        a.pulse = Spectrum.pulse
        a.beat = Spectrum.beats != seenBeat
        if (a.beat) {
            seenBeat = Spectrum.beats
            beatTimes[beatN % beatTimes.size] = now; beatN++
            if (beatN >= 4) {   // tempo from the last few beats
                val n = min(beatN, beatTimes.size); val newest = beatTimes[(beatN - 1) % beatTimes.size]; val oldest = beatTimes[(beatN - n) % beatTimes.size]
                val per = (newest - oldest) / (n - 1f)
                if (per > 250) a.bpm = (60000f / per).toInt().let { var b = it; while (b < 70) b *= 2; while (b > 190) b /= 2; b }
            }
        }
        a.beats = Spectrum.beats
        a.bass = a.avg(0, 6); a.mid = a.avg(12, 28); a.high = a.avg(30, 48); a.energy = a.avg(0, 48)
        if (viz.feedback) {
            // Feedback in a buffer about 40% of the screen: smooth on a phone, and a little softness suits it.
            val bw = (width * 0.4f).toInt().coerceAtLeast(64); val bh = (height * 0.4f).toInt().coerceAtLeast(64)
            if (buf == null || buf!!.width != bw || buf!!.height != bh) {
                buf?.recycle(); prevBuf?.recycle()
                buf = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888); prevBuf = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                bufC = Canvas(buf!!); prevC = Canvas(prevBuf!!)
            }
            g.c = bufC; g.w = bw.toFloat(); g.h = bh.toFloat(); g.prev = prevBuf
            viz.draw(g, a)
            dst.set(0f, 0f, width.toFloat(), height.toFloat()); c.drawBitmap(buf!!, null, dst, blit)
            // Swap: this frame becomes the one the next frame zooms.
            val tmp = prevBuf; prevBuf = buf; buf = tmp; val tc = prevC; prevC = bufC; bufC = tc
        } else {
            g.c = c; g.w = width.toFloat(); g.h = height.toFloat(); g.prev = null
            viz.draw(g, a)
        }
    }

    companion object {
        /** The music screen for a style: 0 Groove, 1 Snake, 2 and up the [Viz] screens. */
        fun make(ctx: Context, style: Int, demo: Boolean = false): View = when {
            style == 1 -> MusicSnakeView(ctx, demo)
            style >= Viz.FIRST && style < Viz.NAMES.size -> VizView(ctx, style, demo)
            else -> GrooveView(ctx, demo)
        }
    }
}

/**
 * The style switcher on the right edge of the music screen: up chevron for the previous look, the look's number in
 * the middle (tap for the full list), down chevron for the next one. Dims itself when left alone.
 */
class StyleRail(ctx: Context, private val count: Int, private val onStep: (Int) -> Unit, private val onList: () -> Unit) : View(ctx) {
    var style = 0; set(v) { field = v; contentDescription = "Visualizer ${v + 1} of $count: ${Viz.NAMES.getOrElse(v) { "" }}. Tap top for previous, bottom for next, middle for the list"; invalidate() }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(1f); color = 0x33FFFFFF }
    private val chev = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(2.2f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xEEFFFFFF.toInt() }
    private val num = Theme.text(0xFFFFFFFF.toInt(), 17f, Type.medium, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val of = Theme.text(0x99FFFFFF.toInt(), 11f, Type.regular, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val press = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val r = RectF(); private val p = Path()
    private var zone = -1
    private val sleep = Runnable { animate().alpha(0.45f).setDuration(600).start() }

    init { isClickable = true; isFocusable = true; alpha = 0.45f; style = 0 }

    fun wake() { removeCallbacks(sleep); animate().alpha(1f).setDuration(180).start(); postDelayed(sleep, 3500) }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val rad = w / 2
        r.set(1f, 1f, w - 1, h - 1); c.drawRoundRect(r, rad, rad, bg); c.drawRoundRect(r, rad, rad, edge)
        val third = h / 3
        if (zone >= 0) { r.set(3f, 3f + zone * third, w - 3, (zone + 1) * third - 3); c.drawRoundRect(r, rad - 3, rad - 3, press) }
        val cx = w / 2; val s = w * 0.17f
        p.reset(); p.moveTo(cx - s, third / 2 + s * 0.45f); p.lineTo(cx, third / 2 - s * 0.45f); p.lineTo(cx + s, third / 2 + s * 0.45f); c.drawPath(p, chev)
        val by = h - third / 2
        p.reset(); p.moveTo(cx - s, by - s * 0.45f); p.lineTo(cx, by + s * 0.45f); p.lineTo(cx + s, by - s * 0.45f); c.drawPath(p, chev)
        c.drawText("${style + 1}", cx, h / 2 + Theme.dp(2f), num)
        c.drawText("/$count", cx, h / 2 + Theme.dp(16f), of)
    }

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        val z = (e.y / (height / 3f)).toInt().coerceIn(0, 2)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { zone = z; wake(); invalidate() }
            android.view.MotionEvent.ACTION_MOVE -> if (z != zone) { zone = -1; invalidate() }
            android.view.MotionEvent.ACTION_UP -> {
                if (zone == z) {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    when (z) { 0 -> onStep(-1); 2 -> onStep(1); else -> onList() }
                }
                zone = -1; invalidate()
            }
            android.view.MotionEvent.ACTION_CANCEL -> { zone = -1; invalidate() }
        }
        return true
    }
}
