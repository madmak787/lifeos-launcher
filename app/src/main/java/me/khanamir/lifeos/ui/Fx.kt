package me.khanamir.lifeos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.PowerManager
import android.provider.Settings
import android.view.Choreographer
import me.khanamir.lifeos.data.Prefs

/**
 * Sci-fi effects: glow, chamfered HUD panels, a shared animation clock.
 * Animation runs only while the home screen is visible, and follows the motion setting
 * (Full / Reduced / Off), Android's "remove animations" and battery saver.
 */
object Fx {
    const val BLUE = 0xFF3AA8FF.toInt()
    const val GLASS = 0xC20A1315.toInt()     // panel fill: deep teal glass
    const val GLASS_HI = 0xD9101C1F.toInt()
    const val DEEP = 0xFF04080A.toInt()

    /** 0 full, 1 reduced, 2 off */
    var level = 0
        private set

    fun refresh(ctx: Context) {
        var l = Prefs.get(ctx).motion
        try {
            if (Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) l = 2
            if (ctx.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) l = maxOf(l, 1)
        } catch (_: Exception) {}
        level = l
    }

    val animate get() = level < 2
    /** Extra delay for widget entrance animations while the boot sequence plays. */
    var entranceDelay = 0L
    val rich get() = level == 0

    // Frame clock -------------------------------------------------------------
    private val listeners = LinkedHashSet<(Long) -> Unit>()
    private var running = false
    var visible = false
        set(v) { field = v; if (v) start() }
    /** Seconds since start, for all animations to share one timeline. */
    var t = 0f
        private set
    private var t0 = 0L
    private var lastFrame = 0L

    private val cb = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!visible || !animate || listeners.isEmpty()) { running = false; return }
            if (t0 == 0L) t0 = now
            // Full: ~45 fps, reduced: ~15 fps. Saves battery on a 120 Hz panel.
            val minGap = if (rich) 22_000_000L else 66_000_000L
            if (now - lastFrame >= minGap) {
                lastFrame = now
                t = (now - t0) / 1_000_000_000f
                listeners.toList().forEach { it(now) }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun subscribe(l: (Long) -> Unit) { listeners.add(l); start() }
    fun unsubscribe(l: (Long) -> Unit) { listeners.remove(l) }
    fun start() {
        if (running || !visible || !animate) return
        running = true
        Choreographer.getInstance().postFrameCallback(cb)
    }

    // Paints ------------------------------------------------------------------
    fun glowStroke(color: Int, widthDp: Float = 1.25f, glowDp: Float = 6f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; this.color = color; strokeWidth = Ui.dp(widthDp)
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        if (glowDp > 0) setShadowLayer(Ui.dp(glowDp), 0f, 0f, color)
    }

    fun glowFill(color: Int, glowDp: Float = 6f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; this.color = color
        if (glowDp > 0) setShadowLayer(Ui.dp(glowDp), 0f, 0f, color)
    }

    fun glowText(color: Int, sizeSp: Float, face: Typeface, glowDp: Float = 8f, tracking: Float = 0f) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color; textSize = Ui.sp(sizeSp); typeface = face; letterSpacing = tracking
            if (glowDp > 0) setShadowLayer(Ui.dp(glowDp), 0f, 0f, Ui.withAlpha(color, 0.85f))
        }

    /** Label style from the poster: uppercase, tracked, mono. */
    fun label(color: Int, sizeSp: Float = 11f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; textSize = Ui.sp(sizeSp); typeface = Fonts.monoMedium; letterSpacing = 0.12f
    }

    /** HUD panel outline: rectangle with two chamfered corners (top-left, bottom-right). */
    fun chamfer(r: RectF, cutDp: Float = 12f): Path {
        val c = Ui.dp(cutDp)
        return Path().apply {
            moveTo(r.left + c, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom - c)
            lineTo(r.right - c, r.bottom); lineTo(r.left, r.bottom); lineTo(r.left, r.top + c); close()
        }
    }

    /** Glass HUD panel with glowing edge and accent corner ticks. */
    fun hudPanel(c: Canvas, r: RectF, accent: Int, edgeAlpha: Float = 0.45f, fill: Int = GLASS, cutDp: Float = 12f) {
        val path = chamfer(r, cutDp)
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        // faint inner top light
        val top = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * 0.5f, Ui.withAlpha(accent, 0.07f), 0, Shader.TileMode.CLAMP)
        }
        c.drawPath(path, top)
        c.drawPath(path, glowStroke(Ui.withAlpha(accent, edgeAlpha), 1f, 4f))
        // bright corner ticks on the two square corners
        val a = Ui.dp(14); val p = glowStroke(accent, 2f, 6f)
        c.drawLine(r.right - a, r.top, r.right, r.top, p); c.drawLine(r.right, r.top, r.right, r.top + a, p)
        c.drawLine(r.left, r.bottom - a, r.left, r.bottom, p); c.drawLine(r.left, r.bottom, r.left + a, r.bottom, p)
    }

    /** A thin bright band that sweeps across a rect; phase 0..1. */
    fun sweep(c: Canvas, r: RectF, phase: Float, color: Int, vertical: Boolean = false) {
        if (phase < 0f || phase > 1f) return
        val w = if (vertical) r.height() * 0.18f else r.width() * 0.25f
        c.save(); c.clipRect(r)
        if (vertical) {
            val y = r.top - w + (r.height() + w * 2) * phase
            val p = Paint().apply { shader = LinearGradient(0f, y - w, 0f, y + w, intArrayOf(0, Ui.withAlpha(color, 0.10f), 0), null, Shader.TileMode.CLAMP) }
            c.drawRect(r.left, y - w, r.right, y + w, p)
        } else {
            val x = r.left - w + (r.width() + w * 2) * phase
            val p = Paint().apply { shader = LinearGradient(x - w, 0f, x + w, 0f, intArrayOf(0, Ui.withAlpha(color, 0.12f), 0), null, Shader.TileMode.CLAMP) }
            c.drawRect(x - w, r.top, x + w, r.bottom, p)
        }
        c.restore()
    }

    fun fract(x: Float) = x - Math.floor(x.toDouble()).toFloat()
}
