package me.khanamir.lifeos.theme

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.Window
import android.view.WindowInsetsController
import android.view.animation.PathInterpolator
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs

/** A full colour scheme: one tinted neutral ramp, three text roles, one accent. */
data class Palette(
    val dark: Boolean,
    val bg: Int, val surface: Int, val surface2: Int, val surface3: Int,
    val outline: Int, val outlineStrong: Int,
    val text1: Int, val text2: Int, val text3: Int,
    val accent: Int, val onAccent: Int, val accentSoft: Int,
    val danger: Int
)

/**
 * Theme engine. Presets (Graphite, Paper, AMOLED, Signal), optional colours from the wallpaper
 * (Material You on Android 12+, wallpaper colours otherwise), accent override, fonts, corner radius.
 * Rules from unslop: tinted neutrals, three text roles, one accent, 4 dp grid, 400/500 weights,
 * one easing curve, no gradients or glows.
 */
object Theme {
    lateinit var p: Palette
        private set
    var density = 3f; private set
    var scaled = 3f; private set
    var radiusScale = 1f; private set
    /** How surfaces and fields are built (flat, soft, glass, paper): from the theme unless chosen in Settings. */
    var skin = Skin.FLAT; private set

    val PRESETS = arrayOf("Follow system", "Graphite", "Paper", "AMOLED", "Signal", "Ember", "Cloud", "Aurora", "Garden", "Blush", "Sage", "Midnight")
    /** One line on each theme, for the theme picker. */
    val PRESET_BLURBS = arrayOf("Graphite at night, Paper by day", "Neutral dark grey", "Bright light grey", "True black", "Teal-dark with mint",
        "Soft charcoal with an orange glow, like moulded rubber controls", "Pale blue-grey with coral, soft and airy",
        "Deep night blue with warm amber, like northern lights", "Warm cream with leaf green, cosy and calm",
        "Blush paper with rose, like a magazine", "Grey-green with fresh sage", "Navy with periwinkle, a night dashboard")
    /** Each newer theme comes with its own accent, used unless you pick another. */
    private val PRESET_ACCENT = mapOf(5 to 0xFFF2643C.toInt(), 6 to 0xFFE0503A.toInt(), 7 to 0xFFF5A04A.toInt(), 8 to 0xFF4E8A4A.toInt(),
        9 to 0xFFC4506A.toInt(), 10 to 0xFFA9D18E.toInt(), 11 to 0xFF8C9BFF.toInt())
    val ACCENTS = intArrayOf(0, 0xFF3DDCB4.toInt(), 0xFF7AA7FF.toInt(), 0xFFF2B24C.toInt(), 0xFFF07B6B.toInt(),
        0xFFAE96F7.toInt(), 0xFFB7D96B.toInt(), 0xFFE9E7E2.toInt())
    val ACCENT_NAMES = arrayOf("From wallpaper", "Mint", "Blue", "Amber", "Coral", "Violet", "Lime", "Chalk", "Your colour")
    /** Accent index for a colour you pick yourself (Prefs.accentCustom). */
    val CUSTOM get() = ACCENTS.size
    /** 0..1 roundness, for things that follow the corner setting (like icon shapes). */
    val roundness get() = ((radiusScale - 0.1f) / 1.8f).coerceIn(0f, 1f)

    /**
     * Dark status (and optionally navigation) bar icons for light themes. Safe before setContentView: on Android 16
     * the bar controller is only there once the window view exists, so touch decorView first, and never let it crash.
     */
    fun lightBars(w: Window, nav: Boolean) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            w.decorView
            val m = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or (if (nav) WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0)
            w.insetsController?.setSystemBarsAppearance(m, m)
        } catch (_: Exception) {}
    }

    val EASE = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    const val FAST = 160L
    const val ENTER = 260L

    fun dp(v: Number) = v.toFloat() * density
    fun dpi(v: Number) = Math.round(v.toFloat() * density)
    fun sp(v: Number) = v.toFloat() * scaled
    fun r(base: Float) = dp(base) * radiusScale

    fun init(ctx: Context) {
        val dm = ctx.resources.displayMetrics
        density = dm.density
        scaled = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, dm)
        val pr = Prefs.get(ctx)
        radiusScale = if (pr.cornersFine in 0..100) 0.1f + pr.cornersFine / 100f * 1.8f else floatArrayOf(0.15f, 0.6f, 1f, 1.35f, 1.8f)[pr.corners.coerceIn(0, 4)]
        val systemDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val preset = when (pr.theme) { 0 -> if (systemDark) 1 else 2; else -> pr.theme }
        skin = if (pr.uiStyle in 1..Skin.values().size) Skin.values()[pr.uiStyle - 1] else Skin.forPreset(preset)
        Type.init(ctx, pr.font, serifHeads = skin == Skin.PAPER)
        val seed = if (pr.wallpaperColors) seedColor(ctx) else null
        val accent = when {
            pr.accent == CUSTOM -> pr.accentCustom or 0xFF000000.toInt()
            pr.accent in 1 until ACCENTS.size -> ACCENTS[pr.accent]
            preset == 4 -> ACCENTS[1]
            preset in PRESET_ACCENT -> PRESET_ACCENT.getValue(preset)
            seed != null -> accentFrom(seed, preset != 2)
            else -> ACCENTS[1]
        }
        p = build(preset, accent, if (pr.wallpaperColors && preset in 1..2) seed else null)
    }

    /** Material You accent on Android 12+, else the wallpaper's primary colour. */
    private fun seedColor(ctx: Context): Int? {
        if (Build.VERSION.SDK_INT >= 31) {
            try { return ctx.getColor(android.R.color.system_accent1_500) } catch (_: Exception) {}
        }
        return try {
            WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
        } catch (e: Exception) { null }
    }

    private fun accentFrom(seed: Int, dark: Boolean): Int {
        val hsl = FloatArray(3); hsl(seed, hsl)
        return hslToColor(hsl[0], hsl[1].coerceIn(0.45f, 0.75f), if (dark) 0.68f else 0.42f)
    }

    private fun build(preset: Int, accent: Int, tint: Int?): Palette {
        val hue = tint?.let { val h = FloatArray(3); hsl(it, h); h[0] } ?: 220f
        val sat = if (tint != null) 0.10f else 0.04f
        fun n(l: Float) = hslToColor(hue, sat, l)
        val danger = 0xFFE5675A.toInt()
        return when (preset) {
            2 -> { // Paper
                val a = darken(accent)
                Palette(false, n(0.955f), 0xFFFFFFFF.toInt(), n(0.925f), n(0.885f),
                    0x1A000000, 0x2E000000, n(0.11f), n(0.36f), n(0.55f), a, onColor(a), withAlpha(a, 0.14f), 0xFFC4473A.toInt())
            }
            3 -> Palette(true, 0xFF000000.toInt(), n(0.055f), n(0.09f), n(0.13f),
                0x1AFFFFFF, 0x2EFFFFFF, 0xFFEDEEF0.toInt(), 0xFFA3A6AC.toInt(), 0xFF6C6F76.toInt(), accent, onColor(accent), withAlpha(accent, 0.16f), danger)
            4 -> { // Signal: LIFE.OS teal-tinted dark
                val h = 172f
                fun t(l: Float) = hslToColor(h, 0.16f, l)
                val a = accent
                Palette(true, t(0.055f), t(0.085f), t(0.115f), t(0.15f),
                    0x1AFFFFFF, 0x2EFFFFFF, 0xFFE6EFEC.toInt(), 0xFF9BABA7.toInt(), 0xFF64736F.toInt(), a, onColor(a), withAlpha(a, 0.16f), danger)
            }
            5 -> dark(0xFF1E1F23, 0xFF26272C, 0xFF2D2E34, 0xFF35363D, 0xFFECECEE, 0xFFA3A4AA, 0xFF6D6E75, accent, danger)
            6 -> light(0xFFE6EAF0, 0xFFF1F4F8, 0xFFDDE2EA, 0xFFD2D8E2, 0xFF1C2230, 0xFF545C6C, 0xFF7E8696, accent)
            7 -> dark(0xFF0C1424, 0xFF14203A, 0xFF1B2947, 0xFF233356, 0xFFEAF0FA, 0xFFA2B0C8, 0xFF6C7A94, accent, danger)
            8 -> light(0xFFF6F1E7, 0xFFFFFCF6, 0xFFEFE8DA, 0xFFE5DCCB, 0xFF2A2A22, 0xFF5B5A4E, 0xFF858374, accent)
            9 -> light(0xFFF7EDEA, 0xFFFFF8F6, 0xFFF1E2DE, 0xFFE8D3CE, 0xFF2B1E1E, 0xFF665250, 0xFF927D7A, accent)
            10 -> dark(0xFF1B2120, 0xFF232B29, 0xFF2B3432, 0xFF343E3B, 0xFFE8EEEA, 0xFFA3AFAA, 0xFF6E7A75, accent, danger)
            11 -> dark(0xFF0E1022, 0xFF161936, 0xFF1D2144, 0xFF262A54, 0xFFECEEFB, 0xFFA3A7C8, 0xFF6E7294, accent, danger)
            else -> Palette(true, n(0.07f), n(0.105f), n(0.135f), n(0.17f),
                0x1AFFFFFF, 0x2EFFFFFF, 0xFFECEDEF.toInt(), 0xFFA6A8AD.toInt(), 0xFF6E7177.toInt(), accent, onColor(accent), withAlpha(accent, 0.16f), danger)
        }
    }

    private fun dark(bg: Long, s1: Long, s2: Long, s3: Long, t1: Long, t2: Long, t3: Long, a: Int, danger: Int) =
        Palette(true, bg.toInt(), s1.toInt(), s2.toInt(), s3.toInt(), 0x1AFFFFFF, 0x2EFFFFFF, t1.toInt(), t2.toInt(), t3.toInt(), a, onColor(a), withAlpha(a, 0.16f), danger)
    private fun light(bg: Long, s1: Long, s2: Long, s3: Long, t1: Long, t2: Long, t3: Long, a0: Int): Palette {
        // On light backgrounds a pale accent is too faint for text and icons; deepen it until it reads.
        var a = a0; var k = 0
        while (luminance(a) > 0.30 && k < 6) { val h = FloatArray(3); hsl(a, h); a = hslToColor(h[0], h[1], h[2] * 0.85f); k++ }
        return Palette(false, bg.toInt(), s1.toInt(), s2.toInt(), s3.toInt(), 0x1A000000, 0x2E000000, t1.toInt(), t2.toInt(), t3.toInt(), a, onColor(a), withAlpha(a, 0.14f), 0xFFC4473A.toInt())
    }

    // Colour helpers --------------------------------------------------------------
    fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    fun luminance(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
    }
    fun onColor(c: Int) = if (luminance(c) > 0.35) 0xFF111214.toInt() else 0xFFFFFFFF.toInt()
    private fun darken(c: Int): Int { val h = FloatArray(3); hsl(c, h); return hslToColor(h[0], h[1], (h[2] * 0.72f).coerceAtMost(0.45f)) }
    fun hsl(c: Int, out: FloatArray) {
        val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val b = Color.blue(c) / 255f
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val l = (mx + mn) / 2f
        var h = 0f; var s = 0f
        if (mx != mn) {
            val d = mx - mn
            s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
            h = when (mx) { r -> ((g - b) / d + (if (g < b) 6 else 0)); g -> ((b - r) / d + 2); else -> ((r - g) / d + 4) } * 60f
        }
        out[0] = h; out[1] = s; out[2] = l
    }
    fun hslToColor(h: Float, s: Float, l: Float): Int {
        val c = (1 - Math.abs(2 * l - 1)) * s
        val x = c * (1 - Math.abs((h / 60f) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when ((h / 60).toInt() % 6) { 0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x); 3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x) }
        return Color.rgb(((r + m) * 255).toInt().coerceIn(0, 255), ((g + m) * 255).toInt().coerceIn(0, 255), ((b + m) * 255).toInt().coerceIn(0, 255))
    }

    // Paint helpers ----------------------------------------------------------------
    /** A fill paint for drawing right away. On the main thread it's one reused paint per colour (reset each call),
     *  so drawing code that asks for it on every frame makes nothing new; keep it only for the call it's used in.
     *  For a paint to keep and change, use [newFill]. */
    fun fill(c: Int): Paint {
        if (android.os.Looper.myLooper() !== android.os.Looper.getMainLooper()) return newFill(c)
        val p = fills.getOrPut(c) { if (fills.size > 256) fills.clear(); Paint(Paint.ANTI_ALIAS_FLAG) }
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.FILL; p.color = c
        return p
    }
    private val fills = HashMap<Int, Paint>()
    fun newFill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; style = Paint.Style.FILL }
    fun stroke(c: Int, wDp: Float = 1f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c; style = Paint.Style.STROKE; strokeWidth = dp(wDp); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    fun text(c: Int, sizeSp: Float, face: Typeface = Type.regular, tabular: Boolean = false) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = c; textSize = sp(sizeSp); typeface = face; if (tabular) fontFeatureSettings = "'tnum' 1"
        }
    fun style(tv: TextView, c: Int, sizeSp: Float, face: Typeface = Type.regular) {
        tv.setTextColor(c); tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); tv.typeface = face; tv.includeFontPadding = false
    }
}

/** Inter (variable) for the interface, JetBrains Mono for figures where chosen. */
object Type {
    lateinit var regular: Typeface; lateinit var medium: Typeface; lateinit var semibold: Typeface
    lateinit var display: Typeface; lateinit var mono: Typeface
    private var loaded = -1
    val NAMES = arrayOf("Inter", "System font", "JetBrains Mono")

    fun init(ctx: Context, choice: Int, serifHeads: Boolean = false) {
        val key = choice * 2 + if (serifHeads) 1 else 0
        if (key == loaded) return
        val am = ctx.assets
        fun inter(w: Int, opsz: Int) = try {
            Typeface.Builder(am, "fonts/Inter.ttf").setFontVariationSettings("'wght' $w, 'opsz' $opsz").build()
        } catch (e: Exception) { Typeface.create("sans-serif", if (w >= 600) Typeface.BOLD else Typeface.NORMAL) }
        mono = try { Typeface.createFromAsset(am, "fonts/JetBrainsMono-Regular.ttf") } catch (e: Exception) { Typeface.MONOSPACE }
        when (choice) {
            1 -> { regular = Typeface.create("sans-serif", Typeface.NORMAL); medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                semibold = medium; display = Typeface.create("sans-serif-light", Typeface.NORMAL) }
            2 -> { regular = mono; medium = try { Typeface.createFromAsset(am, "fonts/JetBrainsMono-Medium.ttf") } catch (e: Exception) { mono }
                semibold = medium; display = mono }
            else -> { regular = inter(400, 14); medium = inter(500, 14); semibold = inter(600, 18); display = inter(300, 32) }
        }
        // Paper style: headings and big numbers in a serif, like a printed planner.
        if (serifHeads) { semibold = Typeface.create("serif", Typeface.BOLD); display = Typeface.create("serif", Typeface.NORMAL) }
        loaded = key
    }
}
