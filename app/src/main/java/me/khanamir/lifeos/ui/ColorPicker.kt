package me.khanamir.lifeos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import me.khanamir.lifeos.theme.Theme

/**
 * Pick any colour: a preview, a hue rainbow and a light-to-deep bar. Drag either bar; [changed] gets the colour.
 */
class ColorPicker(ctx: Context, start: Int, private val changed: (Int) -> Unit) : View(ctx) {
    private val hsl = FloatArray(3).also { Theme.hsl(start, it) }
    private var hue = hsl[0] / 360f; private var light = hsl[2].coerceIn(0.3f, 0.8f)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bar = Theme.dp(18); private val gap = Theme.dp(26); private val pad = Theme.dp(20)
    private var active = 0
    val color get() = Theme.hslToColor(hue * 360f, 0.78f, light)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (Theme.dp(96) + bar * 2 + gap * 2 + pad).toInt())

    private fun row(i: Int) = Theme.dp(96) + pad / 2 + i * (bar + gap)
    override fun onDraw(c: Canvas) {
        val l = pad; val r = width - pad
        // Preview: a swatch and the colour on a button-like pill.
        p.shader = null; p.color = color; c.drawCircle(width / 2f - Theme.dp(60), Theme.dp(48), Theme.dp(30), p)
        c.drawRoundRect(RectF(width / 2f - Theme.dp(16), Theme.dp(30), width / 2f + Theme.dp(110), Theme.dp(66)), Theme.dp(18), Theme.dp(18), p)
        p.color = Theme.onColor(color); p.textSize = Theme.dp(14); p.textAlign = Paint.Align.CENTER
        c.drawText("Accent", width / 2f + Theme.dp(47), Theme.dp(53), p)
        // Hue bar.
        val hues = IntArray(13) { Theme.hslToColor(it / 12f * 359.9f, 0.78f, light) }
        var y = row(0)
        p.shader = LinearGradient(l, 0f, r, 0f, hues, null, Shader.TileMode.CLAMP); c.drawRoundRect(RectF(l, y, r, y + bar), bar / 2, bar / 2, p)
        knob(c, l + (r - l) * hue, y + bar / 2)
        // Light bar.
        y = row(1)
        p.shader = LinearGradient(l, 0f, r, 0f, intArrayOf(Theme.hslToColor(hue * 360f, 0.78f, 0.3f), Theme.hslToColor(hue * 360f, 0.78f, 0.55f), Theme.hslToColor(hue * 360f, 0.78f, 0.8f)), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(l, y, r, y + bar), bar / 2, bar / 2, p); p.shader = null
        knob(c, l + (r - l) * (light - 0.3f) / 0.5f, y + bar / 2)
    }
    private fun knob(c: Canvas, x: Float, y: Float) {
        p.shader = null; p.color = Color.WHITE; c.drawCircle(x, y, bar * 0.75f, p)
        p.color = color; c.drawCircle(x, y, bar * 0.55f, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { active = if (e.y < row(1) - gap / 2) 0 else 1; parent?.requestDisallowInterceptTouchEvent(true) }
        val f = ((e.x - pad) / (width - pad * 2)).coerceIn(0f, 1f)
        if (active == 0) hue = f.coerceAtMost(0.999f) else light = 0.3f + f * 0.5f
        invalidate(); if (e.actionMasked == MotionEvent.ACTION_UP) changed(color)
        return true
    }
}
