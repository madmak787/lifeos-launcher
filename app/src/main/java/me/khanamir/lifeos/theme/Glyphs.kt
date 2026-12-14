package me.khanamir.lifeos.theme

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * One line-icon set, drawn in code: 24-unit grid, 1.5 dp stroke, text-role colour.
 * No emoji, no filled colour icons.
 */
object Glyphs {
    const val SEARCH = "search"; const val CLOSE = "close"; const val TORCH = "torch"
    const val WIFI = "wifi"; const val BLUETOOTH = "bluetooth"; const val VOLUME = "volume"
    const val GLOBE = "globe"; const val MOON = "moon"; const val BATTERY = "battery"
    const val DISPLAY = "display"; const val GEAR = "gear"; const val PLUS = "plus"
    const val LOCK = "lock"; const val CHECK = "check"; const val PROMPT = "prompt"
    const val PLAY = "play"; const val PAUSE = "pause"; const val NEXT = "next"; const val PREV = "prev"
    const val GRID = "grid"; const val TRASH = "trash"; const val CHEVRON = "chevron"; const val BELL = "bell"
    const val FOLDER = "folder"; const val UNLOCK = "unlock"; const val EDIT = "edit"; const val INFO = "info"
    const val LIST = "list"; const val CELL = "cell"; const val SUN = "sun"; const val ALARM = "alarm"; const val STAR = "star"
    const val WIDGETS = "widgets"; const val SWIPE = "swipe"; const val EYE_OFF = "eyeoff"; const val CALC = "calc"
    const val BOLT = "bolt"; const val CLOCK = "clock"
    const val HEART = "heart"; const val COMMENT = "comment"; const val BOOKMARK = "bookmark"; const val SHARE = "share"
    const val ARROW = "arrow"; const val BACK = "back"; const val TEXT = "text"; const val MORE = "more"; const val HOME = "home"; const val REFRESH = "refresh"; const val BRIEFCASE = "briefcase"; const val MIC = "mic"; const val RECORD = "record"

    fun draw(c: Canvas, name: String, cx: Float, cy: Float, sizePx: Float, color: Int, strokeDp: Float = 1.5f) {
        val s = sizePx / 24f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; this.color = color
            strokeWidth = Theme.dp(strokeDp); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        c.save()
        c.translate(cx - 12f * s, cy - 12f * s)
        c.scale(s, s)
        p.strokeWidth = Theme.dp(strokeDp) / s
        val path = Path()
        when (name) {
            SEARCH -> { c.drawCircle(10.5f, 10.5f, 6.5f, p); path.moveTo(15.5f, 15.5f); path.lineTo(20f, 20f) }
            CLOSE -> { path.moveTo(6f, 6f); path.lineTo(18f, 18f); path.moveTo(18f, 6f); path.lineTo(6f, 18f) }
            PLUS -> { path.moveTo(12f, 5f); path.lineTo(12f, 19f); path.moveTo(5f, 12f); path.lineTo(19f, 12f) }
            CHECK -> { path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19f, 7f) }
            PROMPT -> { path.moveTo(5f, 7f); path.lineTo(10f, 12f); path.lineTo(5f, 17f); path.moveTo(12f, 17f); path.lineTo(19f, 17f) }
            CHEVRON -> { path.moveTo(9f, 6f); path.lineTo(15f, 12f); path.lineTo(9f, 18f) }
            TORCH -> {
                path.moveTo(8f, 3f); path.lineTo(16f, 3f); path.lineTo(16f, 7f); path.lineTo(14f, 11f)
                path.lineTo(14f, 21f); path.lineTo(10f, 21f); path.lineTo(10f, 11f); path.lineTo(8f, 7f); path.close()
                path.moveTo(12f, 14f); path.lineTo(12f, 16f)
            }
            WIFI -> {
                c.drawArc(RectF(2f, 5f, 22f, 25f), 225f, 90f, false, p)
                c.drawArc(RectF(6f, 9f, 18f, 21f), 225f, 90f, false, p)
                c.drawCircle(12f, 18.5f, 0.6f, p)
            }
            BLUETOOTH -> {
                path.moveTo(7f, 7f); path.lineTo(17f, 16f); path.lineTo(12f, 21f); path.lineTo(12f, 3f)
                path.lineTo(17f, 8f); path.lineTo(7f, 17f)
            }
            VOLUME -> {
                path.moveTo(4f, 9f); path.lineTo(8f, 9f); path.lineTo(13f, 5f); path.lineTo(13f, 19f)
                path.lineTo(8f, 15f); path.lineTo(4f, 15f); path.close()
                c.drawArc(RectF(12f, 8f, 20f, 16f), -60f, 120f, false, p)
            }
            GLOBE -> {
                c.drawCircle(12f, 12f, 9f, p); c.drawOval(RectF(8f, 3f, 16f, 21f), p)
                path.moveTo(3f, 12f); path.lineTo(21f, 12f)
            }
            MOON -> { path.moveTo(20f, 14.5f); path.cubicTo(15f, 17f, 8f, 13f, 9.5f, 4f); path.cubicTo(3f, 6f, 2.5f, 17f, 10f, 20.5f); path.cubicTo(14f, 22f, 18.5f, 19f, 20f, 14.5f) }
            BATTERY -> {
                c.drawRoundRect(RectF(3f, 7f, 19f, 17f), 1.5f, 1.5f, p)
                path.moveTo(21.5f, 10.5f); path.lineTo(21.5f, 13.5f)
                path.moveTo(6f, 10f); path.lineTo(6f, 14f); path.moveTo(9f, 10f); path.lineTo(9f, 14f)
            }
            DISPLAY -> {
                c.drawRoundRect(RectF(3f, 4f, 21f, 16f), 1.5f, 1.5f, p)
                path.moveTo(9f, 20f); path.lineTo(15f, 20f); path.moveTo(12f, 16f); path.lineTo(12f, 20f)
            }
            GEAR -> {
                c.drawCircle(12f, 12f, 3f, p)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val x1 = 12f + (6.5f * Math.cos(a)).toFloat(); val y1 = 12f + (6.5f * Math.sin(a)).toFloat()
                    val x2 = 12f + (9f * Math.cos(a)).toFloat(); val y2 = 12f + (9f * Math.sin(a)).toFloat()
                    path.moveTo(x1, y1); path.lineTo(x2, y2)
                }
                c.drawCircle(12f, 12f, 6.5f, p)
            }
            LOCK -> {
                c.drawRoundRect(RectF(5f, 11f, 19f, 21f), 1.5f, 1.5f, p)
                path.moveTo(8f, 11f); path.lineTo(8f, 7.5f); path.cubicTo(8f, 2.5f, 16f, 2.5f, 16f, 7.5f); path.lineTo(16f, 11f)
            }
            PLAY -> { path.moveTo(8f, 5f); path.lineTo(19f, 12f); path.lineTo(8f, 19f); path.close() }
            PAUSE -> { path.moveTo(9f, 5f); path.lineTo(9f, 19f); path.moveTo(15f, 5f); path.lineTo(15f, 19f) }
            NEXT -> { path.moveTo(6f, 6f); path.lineTo(15f, 12f); path.lineTo(6f, 18f); path.close(); path.moveTo(18f, 6f); path.lineTo(18f, 18f) }
            PREV -> { path.moveTo(18f, 6f); path.lineTo(9f, 12f); path.lineTo(18f, 18f); path.close(); path.moveTo(6f, 6f); path.lineTo(6f, 18f) }
            GRID -> { for (r in listOf(RectF(4f, 4f, 10f, 10f), RectF(14f, 4f, 20f, 10f), RectF(4f, 14f, 10f, 20f), RectF(14f, 14f, 20f, 20f))) c.drawRect(r, p) }
            TRASH -> {
                path.moveTo(4f, 7f); path.lineTo(20f, 7f); path.moveTo(9f, 7f); path.lineTo(9f, 4f); path.lineTo(15f, 4f); path.lineTo(15f, 7f)
                path.moveTo(6f, 7f); path.lineTo(7f, 20f); path.lineTo(17f, 20f); path.lineTo(18f, 7f)
            }
            HEART -> { path.moveTo(12f, 20f); path.cubicTo(2f, 13f, 3f, 5f, 8f, 5f); path.cubicTo(10f, 5f, 11.5f, 6.5f, 12f, 8f); path.cubicTo(12.5f, 6.5f, 14f, 5f, 16f, 5f); path.cubicTo(21f, 5f, 22f, 13f, 12f, 20f) }
            COMMENT -> { path.moveTo(4f, 5f); path.lineTo(20f, 5f); path.lineTo(20f, 16f); path.lineTo(10f, 16f); path.lineTo(6f, 20f); path.lineTo(6f, 16f); path.lineTo(4f, 16f); path.close() }
            MIC -> { c.drawRoundRect(9f, 3.5f, 15f, 14.5f, 3f, 3f, p); path.moveTo(6f, 11f); path.quadTo(6f, 18f, 12f, 18f); path.quadTo(18f, 18f, 18f, 11f); path.moveTo(12f, 18f); path.lineTo(12f, 21f) }
            RECORD -> { c.drawCircle(12f, 12f, 7.5f, p); val f = Paint(p).apply { style = Paint.Style.FILL }; c.drawCircle(12f, 12f, 4f, f) }
            BRIEFCASE -> { c.drawRoundRect(3.5f, 7.5f, 20.5f, 19.5f, 2.5f, 2.5f, p); path.moveTo(9f, 7.5f); path.lineTo(9f, 5f); path.lineTo(15f, 5f); path.lineTo(15f, 7.5f); path.moveTo(3.5f, 12.5f); path.lineTo(20.5f, 12.5f) }
            BOOKMARK -> { path.moveTo(6f, 3.5f); path.lineTo(18f, 3.5f); path.lineTo(18f, 21f); path.lineTo(12f, 16.5f); path.lineTo(6f, 21f); path.close() }
            SHARE -> { c.drawCircle(6f, 12f, 2.5f, p); c.drawCircle(18f, 6f, 2.5f, p); c.drawCircle(18f, 18f, 2.5f, p); path.moveTo(8.3f, 10.8f); path.lineTo(15.7f, 7.2f); path.moveTo(8.3f, 13.2f); path.lineTo(15.7f, 16.8f) }
            ARROW -> { path.moveTo(7f, 17f); path.lineTo(17f, 7f); path.moveTo(9f, 7f); path.lineTo(17f, 7f); path.lineTo(17f, 15f) }
            BACK -> { path.moveTo(19f, 12f); path.lineTo(5f, 12f); path.moveTo(11f, 6f); path.lineTo(5f, 12f); path.lineTo(11f, 18f) }
            TEXT -> { path.moveTo(3f, 18f); path.lineTo(8f, 6f); path.lineTo(13f, 18f); path.moveTo(5f, 14f); path.lineTo(11f, 14f); path.moveTo(14f, 18f); path.lineTo(17.5f, 10f); path.lineTo(21f, 18f); path.moveTo(15.2f, 15.5f); path.lineTo(19.8f, 15.5f) }
            MORE -> { c.drawCircle(12f, 5.5f, 0.9f, p); c.drawCircle(12f, 12f, 0.9f, p); c.drawCircle(12f, 18.5f, 0.9f, p) }
            HOME -> { path.moveTo(4f, 11f); path.lineTo(12f, 4f); path.lineTo(20f, 11f); path.moveTo(6f, 9.5f); path.lineTo(6f, 20f); path.lineTo(18f, 20f); path.lineTo(18f, 9.5f) }
            REFRESH -> { c.drawArc(RectF(5f, 5f, 19f, 19f), -60f, 300f, false, p); path.moveTo(15.5f, 3.5f); path.lineTo(19f, 6f); path.lineTo(16f, 9f) }
            BOLT -> { path.moveTo(13f, 3f); path.lineTo(5f, 13.5f); path.lineTo(11f, 13.5f); path.lineTo(10f, 21f); path.lineTo(19f, 10f); path.lineTo(13f, 10f); path.close() }
            CLOCK -> { c.drawCircle(12f, 12f, 9f, p); path.moveTo(12f, 7f); path.lineTo(12f, 12f); path.lineTo(15.5f, 14f) }
            FOLDER -> { path.moveTo(3f, 6f); path.lineTo(9f, 6f); path.lineTo(11f, 8f); path.lineTo(21f, 8f); path.lineTo(21f, 19f); path.lineTo(3f, 19f); path.close() }
            UNLOCK -> {
                c.drawRoundRect(RectF(5f, 11f, 19f, 21f), 1.5f, 1.5f, p)
                path.moveTo(8f, 11f); path.lineTo(8f, 7.5f); path.cubicTo(8f, 3f, 15.5f, 2.5f, 16f, 6.5f)
            }
            EDIT -> { path.moveTo(4f, 20f); path.lineTo(8f, 19f); path.lineTo(19f, 8f); path.lineTo(16f, 5f); path.lineTo(5f, 16f); path.close(); path.moveTo(14f, 7f); path.lineTo(17f, 10f) }
            INFO -> { c.drawCircle(12f, 12f, 9f, p); path.moveTo(12f, 11f); path.lineTo(12f, 16.5f); c.drawCircle(12f, 7.8f, 0.4f, p) }
            LIST -> { for (y in listOf(6f, 12f, 18f)) { path.moveTo(8f, y); path.lineTo(20f, y); c.drawCircle(4.5f, y, 0.6f, p) } }
            CELL -> { for ((i, h) in listOf(5f, 9f, 13f, 17f).withIndex()) { val x = 5f + i * 4.5f; path.moveTo(x, 20f); path.lineTo(x, 20f - h) } }
            SUN -> { c.drawCircle(12f, 12f, 4f, p); for (i in 0 until 8) { val a = Math.toRadians(i * 45.0); path.moveTo(12f + (7 * Math.cos(a)).toFloat(), 12f + (7 * Math.sin(a)).toFloat()); path.lineTo(12f + (9 * Math.cos(a)).toFloat(), 12f + (9 * Math.sin(a)).toFloat()) } }
            ALARM -> { c.drawCircle(12f, 13f, 7.5f, p); path.moveTo(12f, 9.5f); path.lineTo(12f, 13f); path.lineTo(14.5f, 15f); path.moveTo(4f, 6f); path.lineTo(7f, 3.5f); path.moveTo(20f, 6f); path.lineTo(17f, 3.5f) }
            STAR -> { for (i in 0 until 10) { val r = if (i % 2 == 0) 9f else 4f; val a = Math.toRadians(-90.0 + i * 36); val x = 12f + (r * Math.cos(a)).toFloat(); val y = 12.5f + (r * Math.sin(a)).toFloat(); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close() }
            WIDGETS -> { c.drawRoundRect(RectF(4f, 4f, 11f, 11f), 1.5f, 1.5f, p); c.drawRoundRect(RectF(4f, 13f, 11f, 20f), 1.5f, 1.5f, p); c.drawRoundRect(RectF(13f, 13f, 20f, 20f), 1.5f, 1.5f, p); path.moveTo(16.5f, 3.5f); path.lineTo(20.5f, 7.5f); path.lineTo(16.5f, 11.5f); path.lineTo(12.5f, 7.5f); path.close() }
            SWIPE -> { path.moveTo(12f, 20f); path.lineTo(12f, 5f); path.moveTo(7f, 10f); path.lineTo(12f, 5f); path.lineTo(17f, 10f) }
            EYE_OFF -> { path.moveTo(2.5f, 12f); path.cubicTo(6f, 5.5f, 18f, 5.5f, 21.5f, 12f); path.cubicTo(18f, 18.5f, 6f, 18.5f, 2.5f, 12f); c.drawCircle(12f, 12f, 3f, p); path.moveTo(4f, 4f); path.lineTo(20f, 20f) }
            CALC -> { c.drawRoundRect(RectF(5f, 3f, 19f, 21f), 2f, 2f, p); c.drawRect(8f, 6f, 16f, 9f, p); for (x in listOf(9f, 12f, 15f)) for (y in listOf(13f, 17f)) c.drawCircle(x, y, 0.5f, p) }
            BELL -> {
                path.moveTo(6f, 17f); path.lineTo(6f, 11f); path.cubicTo(6f, 4f, 18f, 4f, 18f, 11f); path.lineTo(18f, 17f)
                path.moveTo(4f, 17f); path.lineTo(20f, 17f); path.moveTo(10f, 20f); path.lineTo(14f, 20f)
            }
        }
        c.drawPath(path, p)
        c.restore()
    }
}

/** A 40 dp square button drawing one glyph in a text-role colour. */
class GlyphButton(ctx: Context, var glyph: String, var tint: Int = Theme.p.text2) : View(ctx) {
    init { isClickable = true; isFocusable = true; contentDescription = glyph }
    override fun onMeasure(w: Int, h: Int) { val s = Theme.dpi(40); setMeasuredDimension(resolveSize(s, w), resolveSize(s, h)) }
    override fun onDraw(c: Canvas) {
        if (isPressed) c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, Theme.fill(Theme.p.surface3))
        Glyphs.draw(c, glyph, width / 2f, height / 2f, Theme.dp(20), tint)
    }
    override fun setPressed(p: Boolean) { super.setPressed(p); invalidate() }
}
