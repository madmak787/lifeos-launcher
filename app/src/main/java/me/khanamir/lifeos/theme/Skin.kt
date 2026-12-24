package me.khanamir.lifeos.theme

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/**
 * How surfaces, buttons and text fields are built, on top of the colours. Every panel, card, chip, sheet, search
 * bar and field in LIFE.OS asks [Skin] for its background, so changing the theme changes the whole interface:
 *  - FLAT: solid rounded shapes (Graphite, Paper, AMOLED, Signal).
 *  - SOFT: moulded, neumorphic shapes that rise out of the background with a light and a dark edge; fields are
 *    pressed in (Ember, Cloud).
 *  - GLASS: see-through panels with a fine light rim over the wallpaper; fields are clear with a rim (Aurora, Sage,
 *    Midnight).
 *  - PAPER: printed-page panels with a hairline border, serif headings, fields underlined (Garden, Blush).
 * Shadows are drawn inside each shape's bounds (no blur, no offscreen layers), so it costs about the same as flat.
 */
enum class Skin(val label: String, val blurb: String) {
    FLAT("Flat", "Solid rounded shapes"),
    SOFT("Soft", "Moulded shapes that rise from the background; fields pressed in"),
    GLASS("Glass", "See-through panels with a fine light rim"),
    PAPER("Paper", "Printed-page panels with hairline borders and serif headings");

    companion object {
        /** The style each theme comes with (index = Theme.PRESETS). */
        fun forPreset(preset: Int) = when (preset) { 5, 6 -> SOFT; 7, 10, 11 -> GLASS; 8, 9 -> PAPER; else -> FLAT }

        private val p get() = Theme.p
        private fun isSurface(c: Int) = c == p.bg || c == p.surface || c == p.surface2 || c == p.surface3

        /** Background for a panel, card, chip or button of [color]. */
        fun bg(color: Int, radiusDp: Float, stroke: Int = 0): Drawable {
            val r = Theme.r(radiusDp)
            return when (Theme.skin) {
                FLAT -> flat(color, r, stroke)
                SOFT -> if (isSurface(color) || color == p.accent) Soft(color, r, raised = true) else flat(color, r, stroke)
                GLASS -> if (isSurface(color)) flat(Theme.withAlpha(color, if (p.dark) 0.62f else 0.7f), r, if (stroke != 0) stroke else rim()) else flat(color, r, stroke)
                PAPER -> if (isSurface(color)) flat(color, r, if (stroke != 0) stroke else p.outlineStrong) else flat(color, r, stroke)
            }
        }

        /** Background for a text field. */
        fun field(radiusDp: Float = 14f): Drawable {
            val r = Theme.r(radiusDp)
            return when (Theme.skin) {
                FLAT -> flat(p.surface2, r, 0)
                SOFT -> Soft(p.surface, r, raised = false)
                GLASS -> flat(Theme.withAlpha(p.surface2, 0.45f), r, rim())
                PAPER -> Underline()
            }
        }

        /** Same look drawn straight onto a canvas, for hand-drawn screens (Planner cards and the like). */
        fun drawPanel(c: Canvas, rect: RectF, radiusDp: Float) {
            val d = bg(p.surface, radiusDp); d.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt()); d.draw(c)
        }

        private fun rim() = if (p.dark) 0x26FFFFFF else 0x1F000000
        private fun flat(color: Int, r: Float, stroke: Int) = GradientDrawable().apply { setColor(color); cornerRadius = r; if (stroke != 0) setStroke(Theme.dpi(1).coerceAtLeast(1), stroke) }
    }

    /** Neumorphic shape: raised (light edge top-left, shadow bottom-right) or pressed in (the reverse, inside). */
    private class Soft(private val color: Int, private val r0: Float, private val raised: Boolean) : Drawable() {
        private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        override fun draw(c: Canvas) {
            val b = bounds; val s = Theme.dp(if (raised) 3f else 2f)
            // A corner can't be rounder than half the shape, or the edges get pointed ends.
            val r = minOf(r0, (b.height() - 2 * s) / 2f, (b.width() - 2 * s) / 2f).coerceAtLeast(0f)
            val dark = if (Theme.p.dark) 0x66000000 else 0x33223040
            val light = if (Theme.p.dark) 0x14FFFFFF else 0xCCFFFFFF.toInt()
            if (raised) {
                box.set(b.left + s, b.top + s, b.right - s, b.bottom - s)
                // Soft falloff from a few widening, fading copies (no blur filter needed).
                for (k in 3 downTo 1) {
                    val e = s * k / 3f
                    pt.color = Theme.withAlpha(dark, (dark ushr 24) / 255f / (k + 0.6f) / 1.5f); c.drawRoundRect(box.left + e * 0.4f, box.top + e * 0.6f, box.right + e * 0.6f, box.bottom + e, r, r, pt)
                    pt.color = Theme.withAlpha(light, (light ushr 24) / 255f / (k + 0.6f)); c.drawRoundRect(box.left - e * 0.6f, box.top - e, box.right - e * 0.4f, box.bottom - e * 0.6f, r, r, pt)
                }
                pt.color = color; c.drawRoundRect(box, r, r, pt)
            } else {
                box.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                pt.color = mix(color, Theme.p.bg); c.drawRoundRect(box, r, r, pt)
                c.save(); val path = android.graphics.Path().apply { addRoundRect(box, r, r, android.graphics.Path.Direction.CW) }; c.clipPath(path)
                pt.style = Paint.Style.STROKE
                for (k in 1..3) { pt.strokeWidth = s * k
                    pt.color = Theme.withAlpha(dark, (dark ushr 24) / 255f / (k + 1)); c.drawRoundRect(box.left + s, box.top + s, box.right + s * 4, box.bottom + s * 4, r, r, pt)
                    pt.color = Theme.withAlpha(light, (light ushr 24) / 255f / (k + 1.5f)); c.drawRoundRect(box.left - s * 4, box.top - s * 4, box.right - s, box.bottom - s, r, r, pt) }
                pt.style = Paint.Style.FILL; c.restore()
            }
        }
        private fun mix(a: Int, b: Int): Int {
            fun ch(sh: Int): Int = ((((a shr sh) and 255) + ((b shr sh) and 255)) / 2) shl sh
            return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
        }
        override fun setAlpha(alpha: Int) { pt.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { pt.colorFilter = cf }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Paper fields: just a line underneath, accent while focused. */
    private class Underline : Drawable() {
        private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        private var focused = false
        override fun isStateful() = true
        override fun onStateChange(state: IntArray): Boolean { val f = state.contains(android.R.attr.state_focused); val ch = f != focused; focused = f; return ch }
        override fun draw(c: Canvas) {
            val b = bounds; pt.color = if (focused) Theme.p.accent else Theme.p.outlineStrong
            val h = Theme.dp(if (focused) 2f else 1.2f); c.drawRect(b.left + Theme.dp(4), b.bottom - h, b.right - Theme.dp(4), b.bottom.toFloat(), pt)
        }
        override fun setAlpha(alpha: Int) { pt.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { pt.colorFilter = cf }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
