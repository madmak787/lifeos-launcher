package me.khanamir.lifeos.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Ui
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Live background drawn behind the home screen: deep teal haze, a perspective grid floor
 * moving toward you, drifting particles, a slow scanline and edge rulers.
 * Draws one still frame when motion is off.
 */
class HoloBackground(ctx: Context) : View(ctx) {
    var parallax = 0f
        set(v) { field = v; if (!Fx.animate) invalidate() }
    var wallpaperDim = -1   // >=0: wallpaper mode, draw scrim with this alpha percent

    private val prefs = Prefs.get(ctx)
    private val accent = Ui.accent
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Ui.dp(1); color = accent }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Ui.dp(1); color = Ui.withAlpha(accent, 0.25f) }
    private var base: Paint? = null
    private var haze: Paint? = null
    private var floorFade: Paint? = null

    private class P(val x: Float, val y: Float, val speed: Float, val size: Float, val phase: Float, val blue: Boolean)
    private val particles = List(70) {
        val r = Random(it * 7919)
        P(r.nextFloat(), r.nextFloat(), 0.004f + r.nextFloat() * 0.018f, 0.6f + r.nextFloat() * 1.6f, r.nextFloat() * 6.28f, r.nextFloat() < 0.3f)
    }

    private val frame: (Long) -> Unit = { invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Fx.subscribe(frame) }
    override fun onDetachedFromWindow() { Fx.unsubscribe(frame); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        base = Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF071113.toInt(), 0xFF040809.toInt(), 0xFF020405.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP) }
        haze = Paint().apply { shader = RadialGradient(w / 2f, h * 0.36f, w * 0.95f, intArrayOf(Ui.withAlpha(accent, 0.13f), Ui.withAlpha(Fx.BLUE, 0.04f), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) }
        val hz = h * 0.64f
        floorFade = Paint().apply { shader = LinearGradient(0f, hz, 0f, h.toFloat(), intArrayOf(Ui.withAlpha(Fx.DEEP, 0.9f), 0), null, Shader.TileMode.CLAMP) }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val t = if (Fx.animate) Fx.t else 0f
        if (wallpaperDim >= 0) c.drawColor(Ui.withAlpha(0xFF020506.toInt(), wallpaperDim / 100f))
        else base?.let { c.drawRect(0f, 0f, w, h, it) }
        haze?.let { c.drawRect(0f, 0f, w, h, it) }
        val mode = prefs.background

        if (mode == 0) drawFloor(c, w, h, t)
        if (mode != 2) drawParticles(c, w, h, t, if (mode == 1) 1.0f else 0.7f)

        // Slow scanline every 7 s
        if (Fx.animate && mode != 2) Fx.sweep(c, RectF(0f, 0f, w, h), Fx.fract(t / 7f) * 1.4f - 0.2f, accent, vertical = true)

        // Edge rulers: short ticks every 24 dp, longer every 5th
        val step = Ui.dp(24)
        var y = Ui.dp(96); var i = 0
        val off = if (Fx.animate) (t * Ui.dp(6)) % (step * 5) else 0f
        while (y < h - Ui.dp(96)) {
            val len = if (i % 5 == 0) Ui.dp(10) else Ui.dp(4)
            val yy = y + off % step
            c.drawLine(Ui.dp(6), yy, Ui.dp(6) + len, yy, tick)
            c.drawLine(w - Ui.dp(6), yy, w - Ui.dp(6) - len, yy, tick)
            y += step; i++
        }
    }

    private fun drawFloor(c: Canvas, w: Float, h: Float, t: Float) {
        val hz = h * 0.64f
        val vx = w / 2f - parallax * 0.08f
        // Converging lines
        for (i in -14..14) {
            val bottomX = vx + i * w * 0.16f - parallax * 0.25f
            line.alpha = (28 - kotlin.math.abs(i) * 1.4f).toInt().coerceIn(6, 40)
            c.drawLine(vx + i * w * 0.01f, hz, bottomX, h, line)
        }
        // Horizontal lines rushing toward the viewer
        val n = 16
        for (k in 0 until n) {
            val u = Fx.fract(k / n.toFloat() + t * 0.06f)
            val yy = hz + (h - hz) * u.pow(2.4f)
            line.alpha = (u * 70).toInt().coerceIn(4, 70)
            c.drawLine(0f, yy, w, yy, line)
        }
        floorFade?.let { c.drawRect(0f, hz, w, h, it) }
        // Horizon glow line
        line.alpha = 60
        c.drawLine(0f, hz, w, hz, line)
    }

    private fun drawParticles(c: Canvas, w: Float, h: Float, t: Float, strength: Float) {
        for (p in particles) {
            val y = Fx.fract(p.y - t * p.speed) * h
            val x = p.x * w - parallax * 0.05f * p.size
            val a = (0.25f + 0.75f * (0.5f + 0.5f * sin(t * 1.7f + p.phase))) * strength
            dot.color = if (p.blue) Fx.BLUE else accent
            dot.alpha = (a * 150).toInt().coerceIn(0, 255)
            c.drawCircle(x, y, Ui.dp(p.size), dot)
        }
    }
}
