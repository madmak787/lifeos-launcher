package me.khanamir.lifeos.media

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import me.khanamir.lifeos.standby.NowTrack
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The equalizer's looks. Each is a whole screen built from the same settings; add one here and in EqualizerActivity. */
object EqLooks {
    val NAMES = listOf("Classic", "Studio")
    const val CLASSIC = 0; const val STUDIO = 1
}

/** Colours of the Studio look: a soft dark console with glowing controls. */
object StudioInk {
    const val BG_TOP = 0xFF222327.toInt(); const val BG_BOTTOM = 0xFF141518.toInt()
    const val PANEL = 0xFF25262A.toInt(); const val WELL = 0xFF17181B.toInt(); const val EDGE = 0x14FFFFFF
    const val TEXT = 0xFFECECEC.toInt(); const val DIM = 0xFF8A8D94.toInt()
    const val ORANGE = 0xFFFF7A2F.toInt(); const val GREEN = 0xFF86E25E.toInt(); const val PURPLE = 0xFFB65CFF.toInt(); const val BLUE = 0xFF3E7BFF.toInt(); const val RED = 0xFFFF5A52.toInt()
}

/** On/off switch with a glowing LED, as in the Studio look. */
class LedSwitch(ctx: Context, var on: Boolean, private val flip: (Boolean) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { setLayerType(LAYER_TYPE_SOFTWARE, null); contentDescription = "Equalizer on or off"; setOnClickListener { on = !on; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate(); flip(on) } }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(Theme.dpi(58), Theme.dpi(34))
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        p.color = StudioInk.WELL; p.setShadowLayer(Theme.dp(3), 0f, Theme.dp(1), 0x66000000); c.drawRoundRect(0f, 0f, w, h, r, r, p); p.clearShadowLayer()
        val cx = if (on) w - r else r
        p.color = 0xFF2C2D31.toInt(); p.setShadowLayer(Theme.dp(4), 0f, Theme.dp(2), 0x88000000); c.drawCircle(cx, r, r - Theme.dp(4), p); p.clearShadowLayer()
        val led = if (on) StudioInk.GREEN else StudioInk.RED
        p.color = led; p.setShadowLayer(Theme.dp(6), 0f, 0f, led); c.drawCircle(cx, r, Theme.dp(4.5f), p); p.clearShadowLayer()
    }
}

/** A vertical fader (LOW / MID / HIGH / ALL) with a glowing fill from the bottom. */
class GlowFader(ctx: Context, private val label: String, private val color: Int, private val min: Float, private val max: Float,
                private val changed: (Float, Boolean) -> Unit) : View(ctx) {
    var value = 0f; set(v) { field = v.coerceIn(min, max); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Theme.text(StudioInk.DIM, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.08f }
    private var dragging = false
    init { setLayerType(LAYER_TYPE_SOFTWARE, null); contentDescription = label }
    private val top get() = Theme.dp(30); private val bottom get() = height - Theme.dp(14)
    private fun yOf(v: Float) = bottom - (bottom - top) * (v - min) / (max - min)
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val tw = Theme.dp(10)
        c.drawText(label.uppercase(), cx, Theme.dp(14), tp)
        p.color = StudioInk.WELL; c.drawRoundRect(cx - tw / 2, top, cx + tw / 2, bottom, tw / 2, tw / 2, p)
        val y = yOf(value)
        p.shader = LinearGradient(0f, y, 0f, bottom, color, (color and 0x00FFFFFF) or 0x99000000.toInt(), Shader.TileMode.CLAMP)
        p.setShadowLayer(Theme.dp(10), 0f, 0f, (color and 0x00FFFFFF) or 0x99000000.toInt())
        c.drawRoundRect(cx - tw / 2, y, cx + tw / 2, bottom, tw / 2, tw / 2, p)
        p.shader = null; p.clearShadowLayer()
        val kr = if (dragging) Theme.dp(13) else Theme.dp(11)
        p.color = 0xFF2E2F33.toInt(); p.setShadowLayer(Theme.dp(5), 0f, Theme.dp(2), 0xAA000000.toInt()); c.drawCircle(cx, y, kr, p); p.clearShadowLayer()
        p.color = color; p.setShadowLayer(Theme.dp(4), 0f, 0f, color); c.drawCircle(cx, y, Theme.dp(4), p); p.clearShadowLayer()
        if (dragging) c.drawText(String.format(java.util.Locale.US, "%+.1f", value), cx, y - kr - Theme.dp(6), Theme.text(StudioInk.TEXT, 12f, Type.medium).apply { textAlign = Paint.Align.CENTER })
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); dragging = true; move(e.y, false) }
            MotionEvent.ACTION_MOVE -> move(e.y, false)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; move(e.y, true) }
        }
        return true
    }
    private fun move(y: Float, done: Boolean) {
        val v = ((min + (bottom - y) / (bottom - top) * (max - min)) * 2).roundToInt() / 2f
        val nv = v.coerceIn(min, max)
        if ((nv == 0f) != (value == 0f) && !done) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        value = nv; changed(value, done)
    }
}

/**
 * A horizontal control with a big ringed knob showing its name, − and + at the ends (one step per tap), as in the
 * Studio look. [warnAbove]: past this value the ring turns red and [onWarn] fires once per drag.
 */
class RingKnob(ctx: Context, private val label: String, private val color: Int, private val min: Float, private val max: Float, private val step: Float,
               private val format: (Float) -> String, private val warnAbove: Float? = null, private val onWarn: (() -> Unit)? = null,
               private val changed: (Float, Boolean) -> Unit) : View(ctx) {
    var value = min; set(v) { field = v.coerceIn(min, max); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sign = Theme.text(StudioInk.DIM, 22f, Type.regular).apply { textAlign = Paint.Align.CENTER }
    private val name = Theme.text(StudioInk.DIM, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    private val valT = Theme.text(StudioInk.TEXT, 13f, Type.medium).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private var drag = false; private var warned = false
    init { setLayerType(LAYER_TYPE_SOFTWARE, null); contentDescription = label }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Theme.dpi(82))
    private val r get() = height / 2f - Theme.dp(8)
    private val left get() = Theme.dp(44); private val right get() = width - Theme.dp(44)
    private fun xOf(v: Float) = left + r + (right - left - 2 * r) * (v - min) / (max - min)
    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val cy = h / 2; val tr = Theme.dp(24)
        p.color = StudioInk.PANEL; p.setShadowLayer(Theme.dp(8), 0f, Theme.dp(4), 0x99000000.toInt()); c.drawRoundRect(0f, cy - tr, width.toFloat(), cy + tr, tr, tr, p); p.clearShadowLayer()
        p.color = StudioInk.WELL; c.drawRoundRect(Theme.dp(4), cy - tr + Theme.dp(4), xOf(value), cy + tr - Theme.dp(4), tr, tr, p)
        c.drawText("−", Theme.dp(22), cy + Theme.dp(8), sign); c.drawText("+", width - Theme.dp(22), cy + Theme.dp(8), sign)
        val x = xOf(value)
        val ring = if (warnAbove != null && value > warnAbove) StudioInk.RED else color
        p.color = 0xFF2A2B2F.toInt(); p.setShadowLayer(Theme.dp(10), 0f, Theme.dp(4), 0xCC000000.toInt()); c.drawCircle(x, cy, r, p); p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.strokeWidth = Theme.dp(4); p.color = ring; p.setShadowLayer(Theme.dp(8), 0f, 0f, ring)
        c.drawCircle(x, cy, r - Theme.dp(3), p); p.clearShadowLayer(); p.style = Paint.Style.FILL
        if (drag) c.drawText(format(value), x, cy + Theme.dp(5), valT) else { c.drawText(label, x, cy - Theme.dp(1), name); c.drawText(format(value), x, cy + Theme.dp(13), name) }
    }
    private var downX = 0f; private var moved = false
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); downX = e.x; moved = false; warned = false
                drag = abs(e.x - xOf(value)) < r * 1.3f; invalidate() }
            MotionEvent.ACTION_MOVE -> if (drag) { if (abs(e.x - downX) > Theme.dp(3)) moved = true; set(((min + (e.x - left - r) / (right - left - 2 * r) * (max - min)) / step).roundToInt() * step, false) }
            MotionEvent.ACTION_UP -> {
                if (!drag && !moved) { when { e.x < left -> set(value - step, true); e.x > right -> set(value + step, true) } }
                else set(value, true)
                drag = false; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { drag = false; set(value, true) }
        }
        return true
    }
    private fun set(v: Float, done: Boolean) {
        val nv = v.coerceIn(min, max)
        val w = warnAbove
        if (w != null && nv > w && value <= w && !warned) { warned = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onWarn?.invoke() }
        value = nv; changed(value, done)
    }
}

/**
 * Sing-along lyrics: the line being sung fills in as it goes, with the one before and after it. Uses LIFE.OS's
 * player position and the song's time-synced lyrics.
 */
class KaraokeView(ctx: Context, private val ink: Int, private val dim: Int, private val accent: Int) : View(ctx) {
    private val cur = Theme.text(ink, 22f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
    private val side = Theme.text(dim, 15f, Type.regular).apply { textAlign = Paint.Align.CENTER }
    private var lastFrame = 0L
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Theme.dpi(150))
    override fun onDraw(c: Canvas) {
        NowTrack.refresh(context)
        val lines = NowTrack.lines
        val w = width.toFloat(); val cy = height / 2f
        val msg = when {
            Player.current == null -> "Play a song in LIFE.OS music to sing along"
            !me.khanamir.lifeos.feed.News.available(context) -> "Lyrics need the standard download (it uses the internet)"
            lines.isEmpty() -> "Looking for lyrics… (none found for some songs)"
            else -> null
        }
        if (msg != null) { c.drawText(msg, w / 2, cy, side); postDelayed({ invalidate() }, 1000); return }
        val pos = Player.position()
        val i = lines.indexOfLast { it.ms <= pos }.coerceAtLeast(0)
        val l = lines[i]
        lines.getOrNull(i - 1)?.let { c.drawText(fit(it.text, side, w), w / 2, cy - Theme.dp(42), side) }
        lines.getOrNull(i + 1)?.let { c.drawText(fit(it.text, side, w), w / 2, cy + Theme.dp(52), side) }
        val text = fit(l.text, cur, w)
        // Fill the current line as it is sung: about as long as the words, never past the next line.
        val nextAt = lines.getOrNull(i + 1)?.ms ?: (l.ms + 6000)
        val dur = min((nextAt - l.ms) * 0.94f, max(900f, 350f + l.text.length * 95f)).coerceAtLeast(250f)
        val f = if (pos < l.ms) 0f else ((pos - l.ms) / dur).coerceIn(0f, 1f)
        val tw = cur.measureText(text); val x0 = w / 2 - tw / 2
        cur.color = dim; c.drawText(text, w / 2, cy + Theme.dp(8), cur)
        c.save(); c.clipRect(x0, 0f, x0 + tw * f, height.toFloat()); cur.color = accent; c.drawText(text, w / 2, cy + Theme.dp(8), cur); c.restore()
        cur.color = ink
        if (Player.playing && isShown) { val now = android.os.SystemClock.uptimeMillis(); postInvalidateDelayed(if (now - lastFrame < 30) 30 else 16); lastFrame = now }
        else postDelayed({ invalidate() }, 500)
    }
    private fun fit(t: String, p: Paint, w: Float): String {
        if (p.measureText(t) <= w - Theme.dp(24)) return t
        var s = t; while (s.length > 4 && p.measureText("$s…") > w - Theme.dp(24)) s = s.dropLast(1)
        return "$s…"
    }
}
