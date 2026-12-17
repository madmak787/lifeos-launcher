package me.khanamir.lifeos.call

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.media.ExifInterface
import android.media.FaceDetector
import android.net.Uri
import android.os.SystemClock
import android.provider.ContactsContract
import android.view.View
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Caller photos for the call screen. A photo you pick for a contact (kept privately on this phone), or else the
 * full-size photo from their contact card. Every photo is fixed up automatically: brightness and contrast
 * stretched, colour lifted a little, and cropped around the face (Android's own face finder), then shown in one of
 * the looks below so it sits well with the moving clip behind it.
 */
object CallPhotos {
    const val OFF = 0; const val POSTER = 1; const val CARD = 2; const val DUO = 3; const val HALO = 4
    val NAMES = listOf("Off", "Poster", "Card", "Duotone", "Halo")
    val ABOUT = listOf(
        "Only the small round photo by the name",
        "Big photo at the top that fades into the clip",
        "Photo card floating over the clip",
        "Photo in two tones taken from its own colours, blended into the clip",
        "Round photo with rings that pulse while it rings")
    /** Below this many pixels on the short side a photo would look soft when large, so it's shown as a Halo. */
    const val SMALL = 360
    private const val STYLES = "callPhotoStyles"
    internal val io = Executors.newSingleThreadExecutor()

    private fun dir(ctx: Context) = File(ctx.filesDir, "callphotos").apply { mkdirs() }
    fun file(ctx: Context, number: String?): File? = CallLooks.key(number).takeIf { it.isNotEmpty() }?.let { File(dir(ctx), "$it.jpg") }
    fun hasOwn(ctx: Context, number: String?) = file(ctx, number)?.exists() == true

    /** The look picked for this contact, or null for "as every call". */
    fun styleOf(ctx: Context, number: String?): Int? {
        val k = CallLooks.key(number); if (k.isEmpty()) return null
        val o = Prefs.get(ctx).json(STYLES); return if (o.has(k)) o.optInt(k).coerceIn(0, NAMES.size - 1) else null
    }
    fun setStyle(ctx: Context, number: String?, style: Int?) {
        val k = CallLooks.key(number); if (k.isEmpty()) return
        val p = Prefs.get(ctx); val o = p.json(STYLES); if (style == null) o.remove(k) else o.put(k, style); p.setJson(STYLES, o)
    }
    fun style(ctx: Context, number: String?) = styleOf(ctx, number) ?: Prefs.get(ctx).callPhotoStyle.coerceIn(0, NAMES.size - 1)

    /** Copies a picked picture in: turned upright, at most 1600 px on the long side. */
    fun save(ctx: Context, number: String?, uri: Uri): Boolean = try {
        val f = file(ctx, number) ?: throw IllegalArgumentException("no number")
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) throw IllegalArgumentException("not a picture")
        var sample = 1; while (max(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2
        var b = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: throw IllegalArgumentException("decode")
        val rot = try { cr.openInputStream(uri)?.use { when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f } } ?: 0f } catch (e: Exception) { 0f }
        val long = max(b.width, b.height)
        if (rot != 0f || long > 1600) {
            val s = min(1f, 1600f / long)
            val m = Matrix().apply { postScale(s, s); postRotate(rot) }
            val nb = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true); if (nb !== b) b.recycle(); b = nb
        }
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        b.recycle()
        tmp.renameTo(f)
    } catch (e: Exception) { Diag.caught("caller photo save", e); false }

    fun remove(ctx: Context, number: String?) { file(ctx, number)?.delete() }

    /** Their photo: yours if you picked one, else the contact card's full-size photo (when that's turned on). */
    fun source(ctx: Context, number: String?): Bitmap? {
        file(ctx, number)?.takeIf { it.exists() }?.let { f -> BitmapFactory.decodeFile(f.path)?.let { return it } }
        if (number.isNullOrBlank() || !Prefs.get(ctx).callPhotoContacts) return null
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val id = ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return null
            ContactsContract.Contacts.openContactPhotoInputStream(ctx.contentResolver, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), true)
                ?.use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) { null }
    }

    /** What the photo row says for a contact. */
    fun summary(ctx: Context, number: String?, hasContactPhoto: Boolean): String {
        val st = NAMES[style(ctx, number)]
        return when {
            hasOwn(ctx, number) -> "Your photo · $st"
            hasContactPhoto && Prefs.get(ctx).callPhotoContacts -> "Contact photo · $st"
            else -> "None yet: add one"
        }
    }

    // Auto fix ------------------------------------------------------------------------------------------

    /** Levels (darkest 1% to black, brightest 1% to white, at most ×1.7), a lift for dark photos, colour +12%. */
    fun autoFix(b: Bitmap): ColorMatrix {
        val s = Bitmap.createScaledBitmap(b, 64, 64, true)
        val hist = IntArray(256); var sum = 0L
        val px = IntArray(64 * 64); s.getPixels(px, 0, 64, 0, 0, 64, 64); if (s !== b) s.recycle()
        for (c in px) { val l = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000; hist[l]++; sum += l }
        val n = px.size; var acc = 0; var lo = 0; var hi = 255
        for (i in 0..255) { acc += hist[i]; if (acc >= n / 100) { lo = i; break } }
        acc = 0; for (i in 255 downTo 0) { acc += hist[i]; if (acc >= n / 100) { hi = i; break } }
        val range = (hi - lo).coerceAtLeast(40)
        val scale = (255f / range).coerceIn(1f, 1.7f)
        val mean = sum / n.toFloat()
        val lift = if (mean < 90) (90 - mean) * 0.5f else 0f
        val off = -lo * scale + lift
        val cm = ColorMatrix().apply { setSaturation(1.12f) }
        cm.postConcat(ColorMatrix(floatArrayOf(scale, 0f, 0f, 0f, off, 0f, scale, 0f, 0f, off, 0f, 0f, scale, 0f, off, 0f, 0f, 0f, 1f, 0f)))
        return cm
    }

    /** Where the face is (middle between the eyes, nudged down to the nose), or the upper middle if none found. */
    fun focus(b: Bitmap): PointF {
        try {
            val w = min(480, b.width) and 1.inv(); val h = (b.height * w / b.width.toFloat()).toInt()
            if (w >= 64 && h >= 64) {
                val small = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
                Canvas(small).drawBitmap(b, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                val faces = arrayOfNulls<FaceDetector.Face>(4)
                val found = FaceDetector(w, h, 4).findFaces(small, faces); small.recycle()
                val best = faces.take(found).filterNotNull().filter { it.confidence() >= 0.3f }.maxByOrNull { it.eyesDistance() }
                if (best != null) {
                    val p = PointF(); best.getMidPoint(p); val k = b.width / w.toFloat()
                    return PointF(p.x * k, (p.y + best.eyesDistance() * 0.35f) * k)
                }
            }
        } catch (e: Throwable) { Diag.caught("face find", e) }
        return PointF(b.width / 2f, b.height * 0.38f)
    }

    /** The main colour of the photo (hue 0..360 of its saturated pixels), for Duotone. */
    fun hue(b: Bitmap): Float {
        val s = Bitmap.createScaledBitmap(b, 32, 32, true); val px = IntArray(32 * 32); s.getPixels(px, 0, 32, 0, 0, 32, 32); if (s !== b) s.recycle()
        var x = 0.0; var y = 0.0; val hsv = FloatArray(3)
        for (c in px) { Color.colorToHSV(c, hsv); val wgt = (hsv[1] * hsv[2]).toDouble(); x += cos(hsv[0] / 180.0 * PI) * wgt; y += sin(hsv[0] / 180.0 * PI) * wgt }
        if (x * x + y * y < 1e-3) return 265f   // grey photo: violet, which suits the neon clips
        return ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360) % 360).toFloat()
    }

    /** [b] cropped to outW × outH around [f], with the face at [faceAt] of the height, through [cf]. */
    fun crop(b: Bitmap, f: PointF, outW: Int, outH: Int, faceAt: Float, cf: ColorMatrix): Bitmap {
        val scale = max(outW / b.width.toFloat(), outH / b.height.toFloat())
        val sw = outW / scale; val sh = outH / scale
        val l = (f.x - sw / 2).coerceIn(0f, b.width - sw); val t = (f.y - sh * faceAt).coerceIn(0f, b.height - sh)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, Rect(l.toInt(), t.toInt(), (l + sw).toInt(), (t + sh).toInt()), Rect(0, 0, outW, outH),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(cf) })
        return out
    }

    /** Fades the bottom (from [from] of the height down) and the side edges to clear, so it melts into the clip. */
    fun feather(b: Bitmap, from: Float) {
        val c = Canvas(b); val w = b.width.toFloat(); val h = b.height.toFloat()
        val p = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        p.shader = LinearGradient(0f, h * from, 0f, h, intArrayOf(Color.BLACK, 0x80000000.toInt(), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0, Color.BLACK, Color.BLACK, 0), floatArrayOf(0f, 0.1f, 0.9f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
    }

    /** Two-tone colour matrix: dark parts → a deep shade of [hue], light parts → a pale near-white of a nearby hue. */
    fun duo(hue: Float): ColorMatrix {
        val a = Color.HSVToColor(floatArrayOf(hue, 0.85f, 0.22f)); val bb = Color.HSVToColor(floatArrayOf((hue + 30) % 360, 0.35f, 1f))
        fun row(ca: Int, cb: Int): FloatArray { val k = (cb - ca) / 255f; return floatArrayOf(k * 0.299f, k * 0.587f, k * 0.114f, 0f, ca.toFloat()) }
        val r = row(Color.red(a), Color.red(bb)); val g = row(Color.green(a), Color.green(bb)); val bl = row(Color.blue(a), Color.blue(bb))
        return ColorMatrix(r + g + bl + floatArrayOf(0f, 0f, 0f, 1f, 0f))
    }
}

/**
 * The caller's photo on the call screen, in their look, drawn between the clip and the text. [bind] loads it in the
 * background; [onShown] says whether a big photo is up (so the small round one can step aside). [compact] is for a
 * call in progress: card and halo shrink up out of the way of the buttons. [ringing] makes the halo pulse.
 */
class CallerPhotoView(ctx: Context) : View(ctx) {
    var onShown: (Boolean) -> Unit = {}
    var ringing = true
    var compact = false; set(v) { if (field != v) { field = v; compactFrom = shrink; compactAt = SystemClock.uptimeMillis() } }
    private var number: String? = null; private var gen = 0
    private var src: Bitmap? = null; private var style = CallPhotos.OFF; private var forced: Int? = null
    private var art: Bitmap? = null; private var artFor = ""
    private var shownAt = 0L
    private var compactFrom = 0f; private var compactAt = 0L; private var shrink = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sweepP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var sweep: SweepGradient? = null; private val sm = Matrix(); private val m = Matrix()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; isClickable = false }

    /** Shows [n]'s photo; [lookOverride] previews a look without saving it. Null [n] clears it. */
    fun bind(n: String?, lookOverride: Int? = null) {
        if (n == number && lookOverride == forced && (src != null || n == null)) return
        number = n; forced = lookOverride; val my = ++gen
        src = null; art = null; artFor = ""; style = CallPhotos.OFF; onShown(false); invalidate()
        if (n.isNullOrBlank()) return
        val app = context.applicationContext
        CallPhotos.io.execute {
            val st = lookOverride ?: CallPhotos.style(app, n)
            val b = if (st == CallPhotos.OFF) null else try { CallPhotos.source(app, n) } catch (e: Throwable) { Diag.caught("caller photo", e); null }
            post {
                if (my != gen) return@post
                if (b == null) { onShown(false); return@post }
                // A small photo looks soft when big, so it's always shown as a halo.
                style = if (min(b.width, b.height) < CallPhotos.SMALL && st != CallPhotos.HALO) CallPhotos.HALO else st
                src = b; shownAt = SystemClock.uptimeMillis(); onShown(true); bake()
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); bake() }

    /** Builds the look's picture once for this screen size, off the main thread. */
    private fun bake() {
        val b = src ?: return; val w = width; val h = height
        if (w <= 0 || h <= 0) return
        val key = "$style:$w:$h:${System.identityHashCode(b)}"
        if (key == artFor) return
        artFor = key; val my = gen; val st = style; val d = resources.displayMetrics.density
        CallPhotos.io.execute {
            val out = try {
                val fix = CallPhotos.autoFix(b); val f = CallPhotos.focus(b); val u = min(w, h)
                when (st) {
                    CallPhotos.POSTER, CallPhotos.DUO -> {
                        val ow = min(w, 1080); val oh = (ow * (h * 0.7f) / w).toInt()
                        if (st == CallPhotos.DUO) fix.postConcat(CallPhotos.duo(CallPhotos.hue(b)))
                        CallPhotos.crop(b, f, ow, oh, 0.44f, fix).also { CallPhotos.feather(it, 0.55f) }
                    }
                    CallPhotos.CARD -> {
                        val cw = (u * 0.62f).toInt(); val ch = cw * 4 / 3; val pad = (24 * d).toInt()
                        val photo = CallPhotos.crop(b, f, cw, ch, 0.42f, fix)
                        val out = Bitmap.createBitmap(cw + pad * 2, ch + pad * 2, Bitmap.Config.ARGB_8888); val c = Canvas(out)
                        val r = 26 * d; val rect = RectF(pad.toFloat(), pad.toFloat(), (pad + cw).toFloat(), (pad + ch).toFloat())
                        // Soft shadow, then the photo with round corners, a thin light edge and a gentle sheen on top.
                        c.drawRoundRect(RectF(rect).apply { offset(0f, 8 * d) }, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt(); maskFilter = BlurMaskFilter(16 * d, BlurMaskFilter.Blur.NORMAL) })
                        c.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setTranslate(pad.toFloat(), pad.toFloat()) }) } })
                        c.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, rect.top, 0f, rect.top + ch * 0.45f, 0x26FFFFFF, 0, Shader.TileMode.CLAMP) })
                        c.drawRoundRect(RectF(rect).apply { inset(0.75f * d, 0.75f * d) }, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = 0x55FFFFFF })
                        photo.recycle(); out
                    }
                    else -> {   // HALO
                        val dia = min(u * 0.52f, max(min(b.width, b.height) * 2.5f, u * 0.3f)).toInt()
                        val photo = CallPhotos.crop(b, f, dia, dia, 0.48f, fix)
                        val out = Bitmap.createBitmap(dia, dia, Bitmap.Config.ARGB_8888); val c = Canvas(out)
                        c.drawCircle(dia / 2f, dia / 2f, dia / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) })
                        c.drawCircle(dia / 2f, dia / 2f, dia / 2f - d, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d; color = 0x88FFFFFF.toInt() })
                        photo.recycle(); out
                    }
                }
            } catch (e: Throwable) { Diag.caught("caller photo look", e); null }
            post { if (my == gen && out != null && artFor == key) { art = out; invalidate() } }
        }
    }

    private fun ease(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).let { it * it * it }

    override fun onDraw(c: Canvas) {
        val a = art ?: return
        val now = SystemClock.uptimeMillis(); val t = (now - shownAt) / 1000f
        val w = width.toFloat(); val h = height.toFloat(); val d = resources.displayMetrics.density
        val land = w > h
        val fade = ease(t / 0.6f)
        shrink = compactFrom + ((if (compact) 1f else 0f) - compactFrom) * ease((now - compactAt) / 450f)
        paint.alpha = (fade * 255).toInt(); paint.blendMode = null
        when (style) {
            CallPhotos.POSTER, CallPhotos.DUO -> {
                // Slow drift in (Ken Burns), anchored at the top.
                val kb = 1f + 0.045f * (0.5f - 0.5f * cos(t * 2 * PI.toFloat() / 16f))
                val s = w / a.width * kb
                m.reset(); m.postScale(s, s); m.postTranslate((w - a.width * s) / 2, -h * 0.01f * (kb - 1f) * 20f)
                if (style == CallPhotos.DUO) paint.blendMode = BlendMode.SCREEN   // dark parts let the clip through
                c.drawBitmap(a, m, paint)
            }
            CallPhotos.CARD -> {
                val sc = (0.92f + 0.08f * ease(t / 0.5f)) * (1f - 0.38f * shrink)
                val cx = if (land) w * 0.78f else w / 2; val cy = (if (land) h * 0.5f else h * (0.49f - 0.09f * shrink)) + sin(t * 0.9f) * 4 * d
                c.save(); c.translate(cx, cy); c.rotate(sin(t * 0.45f) * 1.2f); c.scale(sc, sc)
                c.drawBitmap(a, -a.width / 2f, -a.height / 2f, paint); c.restore()
            }
            else -> {   // HALO
                val sc = (0.9f + 0.1f * ease(t / 0.5f)) * (1f - 0.35f * shrink)
                val cx = if (land) w * 0.78f else w / 2; val cy = if (land) h * 0.48f else h * (0.44f - 0.08f * shrink)
                val r = a.width / 2f * sc
                // Rings spreading out, stronger while it rings.
                val k = if (ringing) 1f else 0.35f
                for (i in 0 until 3) {
                    val ph = ((t * 0.75f + i / 3f) % 1f)
                    ringP.strokeWidth = 2 * d * (1f - ph * 0.5f); ringP.color = Color.argb((fade * k * (1f - ph) * 150).toInt(), 255, 255, 255)
                    c.drawCircle(cx, cy, r * (1.04f + 0.4f * ph), ringP)
                }
                // A turning colour ring hugging the photo.
                val sg = sweep ?: SweepGradient(0f, 0f, intArrayOf(0xFF22F2FF.toInt(), 0xFFFF2BD6.toInt(), 0xFF7A5CFF.toInt(), 0xFF22F2FF.toInt()), null).also { sweep = it }
                sm.reset(); sm.postRotate(t * 70f); sm.postTranslate(cx, cy); sg.setLocalMatrix(sm)
                sweepP.shader = sg; sweepP.strokeWidth = 3 * d; sweepP.alpha = (fade * 230).toInt()
                c.drawCircle(cx, cy, r + 4 * d, sweepP)
                c.save(); c.translate(cx, cy); c.scale(sc, sc); c.drawBitmap(a, -a.width / 2f, -a.height / 2f, paint); c.restore()
            }
        }
        if (isShown) postInvalidateDelayed(33)
    }

    override fun onDetachedFromWindow() { gen++; super.onDetachedFromWindow() }
}
