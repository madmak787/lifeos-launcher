package me.khanamir.lifeos.data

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
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Ui
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** Reads ADW / Nova format icon packs (appfilter.xml). */
class IconPackManager private constructor(private val ctx: Context) {
    data class Pack(val pkg: String, val label: String)

    private var loadedPkg: String? = null
    private var res: Resources? = null
    private val map = HashMap<String, String>() // "pkg/cls" -> drawable name

    fun installedPacks(): List<Pack> {
        val pm = ctx.packageManager
        val seen = LinkedHashMap<String, Pack>()
        for (action in listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme")) {
            try {
                for (ri in pm.queryIntentActivities(Intent(action), 0)) {
                    val p = ri.activityInfo.packageName
                    if (p !in seen) seen[p] = Pack(p, ri.loadLabel(pm).toString())
                }
            } catch (_: Exception) {}
        }
        return seen.values.sortedBy { it.label.lowercase() }
    }

    @SuppressLint("DiscouragedApi")
    private fun ensure() {
        val want = Prefs.get(ctx).iconPack
        if (want == loadedPkg) return
        map.clear(); res = null; loadedPkg = want
        if (want.isEmpty()) return
        try {
            val r = ctx.packageManager.getResourcesForApplication(want)
            res = r
            val id = r.getIdentifier("appfilter", "xml", want)
            val parser: XmlPullParser = if (id != 0) r.getXml(id) else {
                XmlPullParserFactory.newInstance().newPullParser().apply { setInput(r.assets.open("appfilter.xml"), "UTF-8") }
            }
            var ev = parser.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val draw = parser.getAttributeValue(null, "drawable")
                    if (comp != null && draw != null && comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                        map[comp.substring(14, comp.length - 1)] = draw
                    }
                }
                ev = parser.next()
            }
        } catch (e: Exception) { map.clear(); res = null }
    }

    @SuppressLint("DiscouragedApi")
    fun iconFor(cn: ComponentName): Drawable? {
        ensure()
        val r = res ?: return null
        val name = map["${cn.packageName}/${cn.className}"] ?: return null
        return try {
            val id = r.getIdentifier(name, "drawable", loadedPkg)
            if (id == 0) null else r.getDrawable(id, null)
        } catch (e: Exception) { null }
    }

    fun reset() { loadedPkg = null }

    companion object {
        @Volatile private var inst: IconPackManager? = null
        fun get(ctx: Context): IconPackManager = inst ?: synchronized(this) { inst ?: IconPackManager(ctx.applicationContext).also { inst = it } }
    }
}

/**
 * Renders app icons in the launcher's own shapes so the phone stops looking like stock Android or iOS.
 * Styles: 0 original (re-masked to a soft square), 1 mono, 2 framed, 3 glyph.
 */
object IconRenderer {
    const val ORIGINAL = 0; const val MONO = 1; const val FRAMED = 2; const val GLYPH = 3
    val NAMES = arrayOf("Original", "Mono", "Framed", "Glyph")

    fun render(ctx: Context, d: Drawable, style: Int, size: Int, label: String): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = size.toFloat()
        val radius = s * 0.2f
        val box = RectF(0f, 0f, s, s)
        when (style) {
            MONO -> {
                Ui.panel(c, inset(box, 0.5f), radius, Ui.S2, Ui.HAIR_STRONG)
                val mono = if (Build.VERSION.SDK_INT >= 33 && d is AdaptiveIconDrawable) d.monochrome else null
                if (mono != null) {
                    drawLayer(c, mono, s, 0f, PorterDuffColorFilter(Ui.T1, PorterDuff.Mode.SRC_IN))
                } else {
                    val m = ColorMatrix().apply { setSaturation(0f) }
                    val contrast = ColorMatrix(floatArrayOf(1.1f, 0f, 0f, 0f, -12f, 0f, 1.1f, 0f, 0f, -12f, 0f, 0f, 1.1f, 0f, -12f, 0f, 0f, 0f, 1f, 0f))
                    m.postConcat(contrast)
                    drawInner(c, d, s, 0.68f, ColorMatrixColorFilter(m))
                }
            }
            FRAMED -> {
                Ui.panel(c, inset(box, 0.5f), radius * 0.6f, Ui.S1, Ui.HAIR_STRONG)
                Ui.brackets(c, inset(box, 0.5f), Ui.T3, armDp = 6f, widthDp = 1.25f)
                drawInner(c, d, s, 0.62f, null, roundness = 0.22f)
            }
            GLYPH -> {
                Ui.panel(c, inset(box, 0.5f), radius * 0.6f, Ui.S1, Ui.HAIR_STRONG)
                val code = glyphCode(label)
                val p = Ui.text(Ui.T1, 0f, Fonts.uiMedium).apply { textSize = s * 0.34f; textAlign = Paint.Align.CENTER }
                val fm = p.fontMetrics
                c.drawText(code, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p)
                val mp = Ui.text(Ui.T3, 0f, Fonts.mono).apply { textSize = s * 0.13f }
                c.drawText(label.take(1).uppercase(), s * 0.12f, s * 0.22f, mp)
            }
            else -> drawInner(c, d, s, 1f, null, roundness = 0.2f)
        }
        return bmp
    }

    private fun inset(r: RectF, px: Float) = RectF(r.left + px, r.top + px, r.right - px, r.bottom - px)

    /** Draws an icon scaled into the centre; adaptive icons are re-masked to a soft square. */
    private fun drawInner(c: Canvas, d: Drawable, s: Float, scale: Float, filter: android.graphics.ColorFilter?, roundness: Float = 0.2f) {
        val inner = s * scale
        val off = (s - inner) / 2f
        c.save()
        c.translate(off, off)
        if (d is AdaptiveIconDrawable) {
            val clip = Path().apply { addRoundRect(RectF(0f, 0f, inner, inner), inner * roundness, inner * roundness, Path.Direction.CW) }
            c.clipPath(clip)
            d.background?.let { drawLayer(c, it, inner, 0f, filter) }
            d.foreground?.let { drawLayer(c, it, inner, 0f, filter) }
        } else {
            d.setBounds(0, 0, inner.toInt(), inner.toInt())
            d.colorFilter = filter
            d.draw(c)
            d.colorFilter = null
        }
        c.restore()
    }

    /** Adaptive layers are 108 units with the visible 72 in the middle. */
    private fun drawLayer(c: Canvas, layer: Drawable, size: Float, off: Float, filter: android.graphics.ColorFilter?) {
        val ext = size * 0.25f
        layer.setBounds((off - ext).toInt(), (off - ext).toInt(), (off + size + ext).toInt(), (off + size + ext).toInt())
        layer.colorFilter = filter
        layer.draw(c)
        layer.colorFilter = null
    }

    /** "WhatsApp" -> "Wa", "Google Maps" -> "Gm", like an element symbol. */
    fun glyphCode(label: String): String {
        val words = label.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return "?"
        if (words.size >= 2) return (words[0].take(1).uppercase() + words[1].take(1).lowercase())
        val w = words[0]
        val second = w.drop(1).firstOrNull { it.isLetterOrDigit() }
        return w.take(1).uppercase() + (second?.lowercase() ?: "")
    }
}
