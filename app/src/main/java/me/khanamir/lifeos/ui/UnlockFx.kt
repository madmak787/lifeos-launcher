package me.khanamir.lifeos.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Scan animation shown behind Android's own biometric prompt (the prompt itself is drawn by Android and
 * can't be restyled by any app). Style 1: fingerprint scan. Style 2: face mesh scan.
 * Ends with ACCESS GRANTED or ACCESS DENIED.
 */
class UnlockFx(ctx: Context, private val style: Int, private val title: String) : android.view.View(ctx) {
    private val green = 0xFF3DF2A0.toInt()
    private val red = 0xFFFF5A5A.toInt()
    private var t = 0f
    private var state = 0          // 0 scanning, 1 granted, 2 denied
    private var stateT = 0f
    private val rnd = Random(7)
    private val log = ArrayList<String>()
    private val loop = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { t += 0.016f; if (state != 0) stateT += 0.016f; tickLog(); invalidate() }
    }
    private val mono = Theme.text(green, 12f, Type.mono)
    private val head = Theme.text(green, 22f, Type.mono).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.15f }
    private val lines = listOf("init secure channel", "handshake: biometric hal", "sample 01 · ridge map", "sample 02 · minutiae", "liveness check", "match score →", "keystore attest", "session token")

    init { setBackgroundColor(0xF2000000.toInt()); isClickable = true }

    private var lastLog = 0f
    private fun tickLog() {
        if (state == 0 && t - lastLog > 0.22f) {
            lastLog = t
            val hex = (0 until 4).joinToString(" ") { String.format("%04X", rnd.nextInt(0xFFFF)) }
            log.add("> ${lines[log.size % lines.size]}  $hex")
            if (log.size > 9) log.removeAt(0)
        }
    }

    fun show(host: ViewGroup) { host.addView(this, ViewGroup.LayoutParams(-1, -1)); alpha = 0f; animate().alpha(1f).setDuration(180).start(); loop.start() }

    fun finish(granted: Boolean, then: () -> Unit) {
        state = if (granted) 1 else 2; stateT = 0f
        log.add(if (granted) "> ACCESS GRANTED" else "> ACCESS DENIED")
        postDelayed({
            animate().alpha(0f).setDuration(220).withEndAction { loop.cancel(); (parent as? ViewGroup)?.removeView(this); then() }.start()
        }, if (granted) 650 else 900)
    }

    override fun onDetachedFromWindow() { loop.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val col = when (state) { 1 -> green; 2 -> red; else -> green }
        val cx = width / 2f; val cy = height * 0.36f; val r = minOf(width, height) * 0.22f
        // rotating dashed outer ring
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(2); color = Theme.withAlpha(col, 0.7f)
            pathEffect = DashPathEffect(floatArrayOf(Theme.dp(14), Theme.dp(8)), -t * Theme.dp(60)) }
        c.drawCircle(cx, cy, r * 1.32f, ring)
        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(3); color = col; strokeCap = Paint.Cap.ROUND }
        val sweep = if (state == 1) 360f * (stateT / 0.4f).coerceAtMost(1f) else 70f
        c.drawArc(RectF(cx - r * 1.18f, cy - r * 1.18f, cx + r * 1.18f, cy + r * 1.18f), t * 220f, sweep, false, arc)
        if (style == 2) drawFace(c, cx, cy, r, col) else drawPrint(c, cx, cy, r, col)
        // scan line
        if (state == 0) {
            val y = cy - r + (2 * r) * ((sin(t * 3f) + 1f) / 2f)
            c.drawLine(cx - r * 1.05f, y, cx + r * 1.05f, y, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; strokeWidth = Theme.dp(2); setShadowLayer(Theme.dp(10), 0f, 0f, col) })
        }
        head.color = col
        val msg = when (state) { 1 -> "ACCESS GRANTED"; 2 -> "ACCESS DENIED"; else -> "AUTHENTICATING" + ".".repeat(((t * 3).toInt() % 4)) }
        c.drawText(msg, cx, cy + r * 1.75f, head)
        c.drawText(title.uppercase(), cx, cy - r * 1.6f, Theme.text(Theme.withAlpha(col, 0.8f), 13f, Type.mono).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.2f })
        mono.color = Theme.withAlpha(col, 0.75f)
        log.forEachIndexed { i, l -> c.drawText(l, Theme.dp(24), cy + r * 2.1f + i * Theme.dp(18), mono) }
    }

    private fun drawPrint(c: Canvas, cx: Float, cy: Float, r: Float, col: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(2.2f); strokeCap = Paint.Cap.ROUND }
        val fill = if (state == 1) 1f else ((t % 2.4f) / 2.4f)
        for (i in 0 until 9) {
            val rr = r * (0.18f + i * 0.095f)
            val lit = state == 1 || i / 9f < fill
            p.color = if (lit) col else Theme.withAlpha(col, 0.22f)
            val start = 200f + i * 7f; val sweep = 140f + (i % 3) * 25f
            c.drawArc(RectF(cx - rr, cy - rr * 1.15f, cx + rr, cy + rr * 1.15f), start, sweep, false, p)
            c.drawArc(RectF(cx - rr, cy - rr * 1.15f, cx + rr, cy + rr * 1.15f), start + sweep + 30f, 60f + (i % 2) * 30f, false, p)
        }
    }

    private fun drawFace(c: Canvas, cx: Float, cy: Float, r: Float, col: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(1.2f); color = Theme.withAlpha(col, 0.55f) }
        val face = RectF(cx - r * 0.72f, cy - r, cx + r * 0.72f, cy + r)
        c.drawOval(face, Paint(p).apply { strokeWidth = Theme.dp(2); color = col })
        // mesh: latitude/longitude lines across the oval, turning slowly
        for (i in 1..5) { val k = i / 6f; val y = face.top + face.height() * k; val w = face.width() / 2 * sin(Math.PI * k).toFloat(); c.drawLine(cx - w, y, cx + w, y, p) }
        for (j in -3..3) {
            val ph = j / 3.5f + sin(t * 0.8f) * 0.08f
            c.drawArc(RectF(cx - face.width() / 2 * cos(ph * 1.2f), face.top, cx + face.width() / 2 * cos(ph * 1.2f), face.bottom), 90f, if (j < 0) 180f else -180f, false, p)
        }
        // landmark points: eyes, nose, mouth
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; setShadowLayer(Theme.dp(6), 0f, 0f, col) }
        val pts = listOf(-0.3f to -0.25f, 0.3f to -0.25f, 0f to 0.05f, -0.22f to 0.4f, 0.22f to 0.4f, 0f to 0.45f, -0.5f to -0.05f, 0.5f to -0.05f)
        pts.forEachIndexed { i, (dx, dy) ->
            val a = if (state == 1 || ((t * 4).toInt() % pts.size) >= i) 1f else 0.3f
            dot.alpha = (a * 255).toInt(); c.drawCircle(cx + dx * r, cy + dy * r, Theme.dp(3), dot)
        }
    }
}
