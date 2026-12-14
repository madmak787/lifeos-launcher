package me.khanamir.lifeos.feed

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import me.khanamir.lifeos.theme.Theme
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Plain HTTPS fetches for the reader: article pages' images and text.
 * No cookies (no CookieHandler is installed), no identifiers, user agent "LIFE.OS-Launcher".
 */
object Net {
    private val main = Handler(Looper.getMainLooper())
    val io = Executors.newFixedThreadPool(3)

    fun get(url: String, accept: String = "application/json", follow: Boolean = false, maxBytes: Int = 4_000_000): ByteArray {
        val u = URL(url)
        require(u.protocol == "https") { "https only" }
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000; c.instanceFollowRedirects = follow
        c.setRequestProperty("User-Agent", "LIFE.OS-Launcher"); c.setRequestProperty("Accept", accept)
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            c.inputStream.use { ins ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384); var total = 0
                while (true) { val n = ins.read(buf); if (n < 0) break; total += n; if (total > maxBytes) throw IllegalStateException("too large"); out.write(buf, 0, n) }
                return out.toByteArray()
            }
        } finally { c.disconnect() }
    }

    fun <T> async(work: () -> T, done: (T?) -> Unit) { io.execute { val r = try { work() } catch (e: Exception) { null }; main.post { done(r) } } }

    // Images ---------------------------------------------------------------------------
    private val mem = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val inflight = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    /** Drop decoded news and cover images; they reload from the disk cache when needed. */
    fun trimImages(keepHalf: Boolean = false) { if (keepHalf) mem.trimToSize(mem.maxSize() / 2) else mem.evictAll() }

    private fun key(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun image(ctx: Context, url: String, width: Int, cb: (Bitmap?) -> Unit) {
        val k = "$url@${width / 200}"
        mem.get(k)?.let { cb(it); return }
        inflight[k]?.let { it.add(cb); return }
        inflight[k] = mutableListOf(cb)
        val dir = File(ctx.cacheDir, "img").apply { mkdirs() }
        io.execute {
            val bmp = try {
                val f = File(dir, key(url))
                val bytes = if (f.exists()) f.readBytes() else get(url, "image/*", follow = true, maxBytes = 6_000_000).also { f.writeBytes(it); trim(dir) }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1; while (o.outWidth / (s * 2) >= width) s *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
            } catch (e: Exception) { null }
            main.post { bmp?.let { mem.put(k, it) }; inflight.remove(k)?.forEach { it(bmp) } }
        }
    }

    /** Keep the image cache under ~60 MB. */
    private fun trim(dir: File) {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total < 60_000_000) return
        files.sortedBy { it.lastModified() }.forEach { if (total > 45_000_000) { total -= it.length(); it.delete() } }
    }
}

/** Image view: centre-crop, rounded corners, fades in when loaded. Optional bottom scrim for text over photos. */
class NetImage(ctx: Context, private val radiusDp: Float = 20f, private val scrim: Boolean = false) : View(ctx) {
    private var bmp: Bitmap? = null
    private var url: String? = null
    var fallback: ((Canvas, RectF) -> Unit)? = null
    var corners = floatArrayOf(1f, 1f, 1f, 1f)  // tl tr br bl on/off
    /** When set, height follows the image's aspect ratio. */
    var adaptive = false
    private var fade = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun load(u: String?) {
        if (u == url) return
        url = u; bmp = null; invalidate()
        if (u.isNullOrBlank()) return
        val w = (if (width > 0) width else resources.displayMetrics.widthPixels).coerceAtMost(1400)
        Net.image(context, u, w) { b -> if (url == u && b != null) { bmp = b; fade = 0f; if (adaptive) requestLayout(); invalidate() } }
    }

    override fun onMeasure(w: Int, h: Int) {
        val b = bmp
        if (adaptive && b != null) { val W = MeasureSpec.getSize(w); setMeasuredDimension(W, (W.toFloat() * b.height / b.width).toInt().coerceAtMost(W * 2)) }
        else super.onMeasure(w, h)
    }

    override fun onDraw(c: Canvas) {
        val r = Theme.r(radiusDp)
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val radii = FloatArray(8) { i -> r * corners[i / 2] }
        val clip = Path().apply { addRoundRect(rect, radii, Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        c.drawRect(rect, Theme.fill(Theme.p.surface2))
        val b = bmp
        if (b == null) fallback?.invoke(c, rect)
        else {
            val s = maxOf(width / b.width.toFloat(), height / b.height.toFloat())
            val sw = width / s; val sh = height / s
            val src = Rect(((b.width - sw) / 2).toInt(), ((b.height - sh) / 2).toInt(), ((b.width + sw) / 2).toInt(), ((b.height + sh) / 2).toInt())
            paint.alpha = (fade * 255).toInt()
            c.drawBitmap(b, src, rect, paint)
            if (fade < 1f) { fade = (fade + 0.12f).coerceAtMost(1f); postInvalidateOnAnimation() }
        }
        if (scrim) {
            // Legibility scrim under text placed on photos.
            val sp = Paint().apply { shader = android.graphics.LinearGradient(0f, height * 0.35f, 0f, height.toFloat(), 0, 0xE6000000.toInt(), android.graphics.Shader.TileMode.CLAMP) }
            c.drawRect(rect, sp)
        }
        c.restore()
    }
}
