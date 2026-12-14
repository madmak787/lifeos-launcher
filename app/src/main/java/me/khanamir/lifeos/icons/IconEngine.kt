package me.khanamir.lifeos.icons

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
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
        val shape = pr.iconShape
        val p = Theme.p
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
