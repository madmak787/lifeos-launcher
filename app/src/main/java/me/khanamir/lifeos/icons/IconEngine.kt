package me.khanamir.lifeos.icons

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme

/** Reads ADW / Nova format icon packs (appfilter.xml). */
class IconPacks private constructor(private val ctx: Context) {
    data class Pack(val pkg: String, val label: String)
    private var loaded: String? = null
    private var res: Resources? = null
    private val map = HashMap<String, String>()

    fun installed(): List<Pack> {
        val pm = ctx.packageManager
        val seen = LinkedHashMap<String, Pack>()
        for (a in listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme")) {
            try { for (ri in pm.queryIntentActivities(Intent(a), 0)) { val p = ri.activityInfo.packageName; if (p !in seen) seen[p] = Pack(p, ri.loadLabel(pm).toString()) } } catch (_: Exception) {}
        }
        return seen.values.sortedBy { it.label.lowercase() }
    }

    @SuppressLint("DiscouragedApi")
    private fun ensure() {
        val want = Prefs.get(ctx).iconPack
        if (want == loaded) return
        map.clear(); res = null; loaded = want
        if (want.isEmpty()) return
        try {
            val r = ctx.packageManager.getResourcesForApplication(want); res = r
            val id = r.getIdentifier("appfilter", "xml", want)
            val xp = if (id != 0) r.getXml(id) else org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser().apply { setInput(r.assets.open("appfilter.xml"), "UTF-8") }
            var ev = xp.eventType
            while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (ev == org.xmlpull.v1.XmlPullParser.START_TAG && xp.name == "item") {
                    val comp = xp.getAttributeValue(null, "component"); val draw = xp.getAttributeValue(null, "drawable")
                    if (comp != null && draw != null && comp.startsWith("ComponentInfo{") && comp.endsWith("}")) map[comp.substring(14, comp.length - 1)] = draw
                }
                ev = xp.next()
            }
        } catch (e: Exception) { map.clear(); res = null }
    }

    @SuppressLint("DiscouragedApi")
    fun iconFor(cn: ComponentName): Drawable? {
        ensure()
        val r = res ?: return null
        val name = map["${cn.packageName}/${cn.className}"] ?: return null
        return try { val id = r.getIdentifier(name, "drawable", loaded); if (id == 0) null else r.getDrawable(id, null) } catch (e: Exception) { null }
    }

    fun reset() { loaded = null }

    companion object {
        @Volatile private var inst: IconPacks? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: IconPacks(ctx.applicationContext).also { inst = it } }
    }
}

/** Renders icons in the chosen shape, optionally as themed (monochrome) icons. */
object IconEngine {
    val SHAPES = arrayOf("System", "Circle", "Squircle", "Rounded square", "Square", "Teardrop")
    val LOOKS = arrayOf("Original", "Glass", "Duotone", "Line", "Ink", "Pastel")
    val LOOK_BLURBS = arrayOf("Each app's own colours", "Frosted glass over your wallpaper, white glyphs", "Your accent colour, white glyphs",
        "Just an outline and the glyph", "Black plates, white glyphs", "Soft pastel plates in each app's own colour")
    /** Shape number 99: a rounded square that follows the corner roundness setting. */
    const val FOLLOW = 99

    fun shapePath(shape: Int, s: Float): Path = Path().apply {
        when (shape) {
            1 -> addCircle(s / 2, s / 2, s / 2, Path.Direction.CW)
            2 -> { // superellipse-like squircle
                val k = 0.08f * s
                moveTo(s / 2, 0f)
                cubicTo(s - k, 0f, s, k, s, s / 2); cubicTo(s, s - k, s - k, s, s / 2, s)
                cubicTo(k, s, 0f, s - k, 0f, s / 2); cubicTo(0f, k, k, 0f, s / 2, 0f); close()
            }
            3 -> addRoundRect(RectF(0f, 0f, s, s), s * 0.26f, s * 0.26f, Path.Direction.CW)
            4 -> addRoundRect(RectF(0f, 0f, s, s), s * 0.06f, s * 0.06f, Path.Direction.CW)
            FOLLOW -> { val r = s * (0.06f + 0.44f * Theme.roundness); addRoundRect(RectF(0f, 0f, s, s), r, r, Path.Direction.CW) }
            5 -> { // teardrop: three round corners, one square (bottom-right)
                val r = s / 2
                addRoundRect(RectF(0f, 0f, s, s), floatArrayOf(r, r, r, r, s * 0.1f, s * 0.1f, r, r), Path.Direction.CW)
            }
            else -> addRoundRect(RectF(0f, 0f, s, s), s * 0.3f, s * 0.3f, Path.Direction.CW)
        }
    }

    fun render(ctx: Context, d: Drawable, size: Int): Bitmap {
        val pr = Prefs.get(ctx)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = size.toFloat()
        val shape = if (pr.iconFollowCorners) FOLLOW else pr.iconShape
        val p = Theme.p
        if (!pr.themedIcons && pr.iconLook in 1 until LOOKS.size) return styled(c, bmp, d, s, pr.iconLook, if (shape == 0) 2 else shape)
        if (pr.themedIcons) {
            val bg = if (p.dark) Theme.hslToColor(hue(p.accent), 0.18f, 0.18f) else Theme.hslToColor(hue(p.accent), 0.45f, 0.9f)
            val fg = if (p.dark) Theme.hslToColor(hue(p.accent), 0.6f, 0.8f) else Theme.hslToColor(hue(p.accent), 0.5f, 0.3f)
            val path = shapePath(if (shape == 0) 2 else shape, s)
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
            val mono = if (Build.VERSION.SDK_INT >= 33 && d is AdaptiveIconDrawable) d.monochrome else null
            c.save(); c.clipPath(path)
            if (mono != null) layer(c, mono, s, PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN))
            else {
                // No monochrome layer: draw the full icon desaturated and tinted towards the theme.
                val m = ColorMatrix().apply { setSaturation(0f) }
                val k = 1f / 255f
                val r = ((fg shr 16) and 255) * k; val g = ((fg shr 8) and 255) * k; val b = (fg and 255) * k
                m.postConcat(ColorMatrix(floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
                inner(c, d, s, 0.6f, ColorMatrixColorFilter(m))
            }
            c.restore()
            return bmp
        }
        if (d is AdaptiveIconDrawable) {
            if (shape == 0) { d.setBounds(0, 0, size, size); d.draw(c); return bmp }
            val path = shapePath(shape, s)
            c.save(); c.clipPath(path)
            d.background?.let { layer(c, it, s, null) }
            d.foreground?.let { layer(c, it, s, null) }
            c.restore()
        } else {
            // Legacy icon: if it already fills its square, mask it; otherwise wrap it on a neutral plate.
            if (shape == 0) { d.setBounds(0, 0, size, size); d.draw(c); return bmp }
            val path = shapePath(shape, s)
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (p.dark) 0xFFF4F4F2.toInt() else 0xFFFFFFFF.toInt() })
            c.save(); c.clipPath(path); inner(c, d, s, 0.72f, null); c.restore()
        }
        return bmp
    }

    private fun hue(c: Int): Float { val h = FloatArray(3); Theme.hsl(c, h); return h[0] }

    /** The icon's main colour: average of its more colourful pixels. */
    private fun dominant(d: Drawable): Int {
        return try {
            val b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888); val cc = Canvas(b)
            d.setBounds(0, 0, 16, 16); d.draw(cc)
            var r = 0L; var g = 0L; var bl = 0L; var n = 0L
            val hsl = FloatArray(3)
            for (y in 0 until 16) for (x in 0 until 16) {
                val px = b.getPixel(x, y); if ((px ushr 24) < 160) continue
                Theme.hsl(px, hsl); if (hsl[1] < 0.25f || hsl[2] < 0.12f || hsl[2] > 0.92f) continue
                r += (px shr 16) and 255; g += (px shr 8) and 255; bl += px and 255; n++
            }
            b.recycle()
            if (n == 0L) Theme.p.accent else (0xFF000000.toInt() or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt())
        } catch (e: Exception) { Theme.p.accent }
    }

    /** Glass, Duotone, Line, Ink and Pastel looks. The glyph is the app's monochrome icon when it has one. */
    private fun styled(c: Canvas, bmp: Bitmap, d: Drawable, s: Float, look: Int, shape: Int): Bitmap {
        val path = shapePath(shape, s)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val mono = if (Build.VERSION.SDK_INT >= 33 && d is AdaptiveIconDrawable) d.monochrome else null
        val acc = Theme.p.accent
        var fg = Color.WHITE
        when (look) {
            1 -> { // Glass
                paint.shader = LinearGradient(0f, 0f, 0f, s, 0x66FFFFFF, 0x1FFFFFFF, Shader.TileMode.CLAMP); c.drawPath(path, paint); paint.shader = null
                paint.style = Paint.Style.STROKE; paint.strokeWidth = s * 0.02f
                paint.shader = LinearGradient(0f, 0f, 0f, s, 0x99FFFFFF.toInt(), 0x14FFFFFF, Shader.TileMode.CLAMP); c.drawPath(path, paint); paint.shader = null; paint.style = Paint.Style.FILL
                fg = 0xF2FFFFFF.toInt()
            }
            2 -> { // Duotone
                paint.shader = LinearGradient(0f, 0f, s, s, Theme.hslToColor(hue(acc), 0.65f, 0.62f), Theme.hslToColor(hue(acc), 0.6f, 0.32f), Shader.TileMode.CLAMP); c.drawPath(path, paint); paint.shader = null
                fg = Color.WHITE
            }
            3 -> { // Line
                paint.style = Paint.Style.STROKE; paint.strokeWidth = s * 0.035f; paint.color = if (Theme.p.dark) 0xD9FFFFFF.toInt() else 0xD9202226.toInt()
                c.save(); c.scale(0.94f, 0.94f, s / 2, s / 2); c.drawPath(path, paint); c.restore(); paint.style = Paint.Style.FILL
                fg = if (Theme.p.dark) 0xF2FFFFFF.toInt() else 0xFF202226.toInt()
            }
            4 -> { // Ink
                paint.shader = LinearGradient(0f, 0f, 0f, s, 0xFF26272B.toInt(), 0xFF0E0F11.toInt(), Shader.TileMode.CLAMP); c.drawPath(path, paint); paint.shader = null
                fg = 0xFFF2F2F0.toInt()
            }
            else -> { // Pastel
                val h = hue(dominant(d))
                paint.color = Theme.hslToColor(h, 0.6f, 0.86f); c.drawPath(path, paint)
                fg = Theme.hslToColor(h, 0.65f, 0.3f)
            }
        }
        c.save(); c.clipPath(path)
        if (mono != null) layer(c, mono, s, PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN))
        else if (look == 1 || look == 5) inner(c, d, s, 0.62f, null)    // no glyph: the full-colour icon sits on the plate
        else {
            // No glyph: a silhouette of the icon in the glyph colour.
            val m = ColorMatrix().apply { setSaturation(0f) }
            val k = 1f / 255f
            val r = ((fg shr 16) and 255) * k; val g = ((fg shr 8) and 255) * k; val b = (fg and 255) * k
            m.postConcat(ColorMatrix(floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
            inner(c, d, s, 0.6f, ColorMatrixColorFilter(m))
        }
        c.restore()
        return bmp
    }

    private fun layer(c: Canvas, l: Drawable, s: Float, f: android.graphics.ColorFilter?) {
        val e = s * 0.25f
        l.setBounds((-e).toInt(), (-e).toInt(), (s + e).toInt(), (s + e).toInt())
        l.colorFilter = f; l.draw(c); l.colorFilter = null
    }

    private fun inner(c: Canvas, d: Drawable, s: Float, scale: Float, f: android.graphics.ColorFilter?) {
        val i = s * scale; val o = (s - i) / 2
        d.setBounds(o.toInt(), o.toInt(), (o + i).toInt(), (o + i).toInt())
        d.colorFilter = f; d.draw(c); d.colorFilter = null
    }
}
