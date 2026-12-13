package me.khanamir.lifeos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.animation.PathInterpolator
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs

/**
 * Design tokens. Built with unslop rules (unslop by @heydamir):
 * one graphite neutral ramp, three text roles, one accent, hairlines, 4 dp grid,
 * no gradients, no glows, no looping motion.
 */
object Ui {
    var density = 3f
        private set
    var scaled = 3f
        private set

    // Graphite ramp
    const val BG = 0xFF0E0F10.toInt()
    const val S1 = 0xFF15171A.toInt()
    const val S2 = 0xFF1C1F22.toInt()
    const val S3 = 0xFF262A2E.toInt()

    // Text roles
    const val T1 = 0xFFE8EBED.toInt()
    const val T2 = 0xFFA1A8AE.toInt()
    const val T3 = 0xFF687076.toInt()

    // Hairlines: primary text at 8 % and 16 %
    const val HAIR = 0x14E8EBED
    const val HAIR_STRONG = 0x29E8EBED

    const val DANGER = 0xFFD9695C.toInt()

    val ACCENTS = intArrayOf(
        0xFF3DDCB4.toInt(), // signal mint (poster colour)
        0xFFE6A94A.toInt(), // amber
        0xFF8DB4F5.toInt(), // ice
        0xFFEF6B5B.toInt(), // signal red
        0xFFE8E4DA.toInt()  // paper
    )
    val ACCENT_NAMES = arrayOf("Signal mint", "Amber", "Ice", "Signal red", "Paper")

    var accent: Int = ACCENTS[0]
        private set

    /** Single easing curve for the whole app: cubic-bezier(0.22, 1, 0.36, 1). */
    val EASE = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    const val FAST = 160L
    const val ENTER = 240L

    fun init(ctx: Context) {
        val dm = ctx.resources.displayMetrics
        density = dm.density
        scaled = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, dm)
        val p = Prefs.get(ctx)
        accent = ACCENTS[p.accent.coerceIn(0, ACCENTS.size - 1)]
        Fonts.init(ctx, p.fontChoice)
    }

    fun dp(v: Number): Float = v.toFloat() * density
    fun dpi(v: Number): Int = Math.round(v.toFloat() * density)
    fun sp(v: Number): Float = v.toFloat() * scaled

    fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha * 255).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    /** Dark ink for text on top of the accent (contrast >= 4.5:1 on all accents). */
    const val ON_ACCENT = 0xFF0E0F10.toInt()

    fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }

    fun stroke(color: Int, widthDp: Float = 1f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        strokeWidth = dp(widthDp)
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
    }

    fun text(color: Int, sizeSp: Float, face: Typeface = Fonts.ui, tabular: Boolean = false) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            textSize = sp(sizeSp)
            typeface = face
            if (tabular) fontFeatureSettings = "'tnum' 1"
        }

    fun style(tv: TextView, color: Int, sizeSp: Float, face: Typeface = Fonts.ui) {
        tv.setTextColor(color)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        tv.typeface = face
        tv.includeFontPadding = false
        tv.letterSpacing = 0f
    }

    /** Draws a filled rounded rect panel with a hairline border. */
    fun panel(c: Canvas, r: RectF, radius: Float, bg: Int = S1, border: Int = HAIR) {
        val f = fill(bg)
        c.drawRoundRect(r, radius, radius, f)
        val s = stroke(border, 1f)
        val inset = s.strokeWidth / 2f
        c.drawRoundRect(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset, radius, radius, s)
    }

    /**
     * Signature detail: corner brackets, taken from the [ LIFE.OS ] wordmark.
     * Used for focus, selection and widget corners, nowhere else.
     */
    fun brackets(c: Canvas, r: RectF, color: Int, armDp: Float = 8f, widthDp: Float = 1.5f) {
        val p = stroke(color, widthDp)
        val a = dp(armDp)
        val h = p.strokeWidth / 2f
        val l = r.left + h; val t = r.top + h; val rr = r.right - h; val b = r.bottom - h
        val path = Path()
        path.moveTo(l, t + a); path.lineTo(l, t); path.lineTo(l + a, t)
        path.moveTo(rr - a, t); path.lineTo(rr, t); path.lineTo(rr, t + a)
        path.moveTo(rr, b - a); path.lineTo(rr, b); path.lineTo(rr - a, b)
        path.moveTo(l + a, b); path.lineTo(l, b); path.lineTo(l, b - a)
        c.drawPath(path, p)
    }
}

object Fonts {
    lateinit var ui: Typeface
    lateinit var uiMedium: Typeface
    lateinit var mono: Typeface
    lateinit var monoMedium: Typeface
    /** Orbitron: display face for the wordmark, clock and big figures. */
    lateinit var display: Typeface
    lateinit var displayBold: Typeface
    private var loadedChoice = -1

    /** choice: 0 Space Grotesk, 1 JetBrains Mono everywhere, 2 system font */
    fun init(ctx: Context, choice: Int) {
        if (loadedChoice == choice && this::ui.isInitialized) return
        val am = ctx.assets
        fun load(name: String, fallback: Typeface) = try {
            Typeface.createFromAsset(am, "fonts/$name")
        } catch (e: Exception) { fallback }
        fun variable(w: Int) = try {
            Typeface.Builder(am, "fonts/Orbitron.ttf").setFontVariationSettings("'wght' $w").build()
        } catch (e: Exception) { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        display = variable(500)
        displayBold = variable(700)
        mono = load("JetBrainsMono-Regular.ttf", Typeface.MONOSPACE)
        monoMedium = load("JetBrainsMono-Medium.ttf", Typeface.create(Typeface.MONOSPACE, Typeface.BOLD))
        when (choice) {
            1 -> { ui = mono; uiMedium = monoMedium }
            2 -> { ui = Typeface.create("sans-serif", Typeface.NORMAL); uiMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            else -> {
                ui = load("SpaceGrotesk-Regular.ttf", Typeface.SANS_SERIF)
                uiMedium = load("SpaceGrotesk-Medium.ttf", Typeface.DEFAULT_BOLD)
            }
        }
        loadedChoice = choice
    }

    val NAMES = arrayOf("Space Grotesk", "JetBrains Mono", "System font")
}
