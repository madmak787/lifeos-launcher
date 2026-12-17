package me.khanamir.lifeos.nesui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.sin

/**
 * The games screen's backdrop: an arcade at sunset. A striped sun over a purple-to-orange sky, stars, a neon grid
 * floor running towards you, and little pixel sprites floating up (an alien, a coin, a heart, a slime, a potion, a
 * game pad, a star). All original pixel art. Runs at 30 frames a second only while on screen, and holds still when
 * the phone is calming animations to save battery.
 */
class ArcadeBackdrop(ctx: Context) : View(ctx) {
    // Pixel sprites: each row a string, '.' empty, letters are colours from the palette below.
    private val sprites = listOf(
        listOf("..a.....a..", "...a...a...", "..aaaaaaa..", ".aa.aaa.aa.", "aaaaaaaaaaa", "a.aaaaaaa.a", "a.a.....a.a", "...aa.aa..."),   // alien
        listOf("..yyyy..", ".yywwyy.", "yyw.yyyy", "yyw.yyyy", "yyw.yyyy", "yyyyyyyy", ".yyyyyy.", "..yyyy.."),                         // coin
        listOf(".rr.rr.", "rrwrrrr", "rrrrrrr", "rrrrrrr", ".rrrrr.", "..rrr..", "...r..."),                                             // heart
        listOf("...gggg...", "..gggggg..", ".gggggggg.", ".gwkggwkg.", "gggggggggg", "gggggggggg", "gg.gggg.gg"),                     // slime
        listOf("..kk..", "..cc..", ".cwcc.", "cwcccc", "cccccc", "cccccc", ".cccc."),                                                     // potion
        listOf(".ppppppppp.", "ppkpppppwpp", "pkkkpppwpwp", "ppkpppppwpp", "ppppkpkpppp", ".ppp...ppp."),                                // game pad
        listOf("..y..", ".yyy.", "yyyyy", ".yyy.", "y...y"),                                                                             // star
    )
    private val palette = mapOf('a' to 0xFF7CFFB2.toInt(), 'y' to 0xFFFFD23F.toInt(), 'w' to 0xFFFFFFFF.toInt(), 'r' to 0xFFFF4D6D.toInt(),
        'g' to 0xFF5EEAD4.toInt(), 'k' to 0xFF1B1030.toInt(), 'c' to 0xFFB38CFF.toInt(), 'p' to 0xFF9AA4FF.toInt())
    private val bmps = ArrayList<Bitmap>()

    private class Floater(var x: Float, var y: Float, val kind: Int, val scale: Float, val speed: Float, val phase: Float, val drift: Float)
    private val floaters = ArrayList<Floater>()
    private val rnd = java.util.Random(7)
    private val starX = FloatArray(70); private val starY = FloatArray(70); private val starP = FloatArray(70)

    private val sky = Paint(); private val glow = Paint(Paint.ANTI_ALIAS_FLAG); private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG); private val px = Paint().apply { isFilterBitmap = false }
    private val hill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var sun: Bitmap? = null
    private val src = Rect(); private val dst = RectF(); private val path = android.graphics.Path()
    private val t0 = SystemClock.uptimeMillis()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        sky.shader = LinearGradient(0f, 0f, 0f, h * 0.62f, intArrayOf(0xFF0B0620.toInt(), 0xFF2A0B4A.toInt(), 0xFF7A1E6C.toInt(), 0xFFF06A3C.toInt()), floatArrayOf(0f, 0.45f, 0.8f, 1f), Shader.TileMode.CLAMP)
        // Sun: warm gradient disc with transparent stripes across its lower half.
        val d = (minOf(w, h) * 0.55f).toInt().coerceAtLeast(8)
        sun?.recycle()
        sun = Bitmap.createBitmap(d, d, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            c.drawCircle(d / 2f, d / 2f, d / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, d.toFloat(), 0xFFFFE066.toInt(), 0xFFFF3D7F.toInt(), Shader.TileMode.CLAMP) })
            val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            for (k in 0 until 6) { val y = d * (0.55f + k * 0.075f); c.drawRect(0f, y, d.toFloat(), y + d * (0.012f + k * 0.006f), clear) }
        }
        bmps.forEach { it.recycle() }; bmps.clear()
        for (s in sprites) {
            val bw = s.maxOf { it.length }; val bh = s.size
            val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            s.forEachIndexed { y, row -> row.forEachIndexed { x, ch -> palette[ch]?.let { b.setPixel(x, y, it) } } }
            bmps.add(b)
        }
        floaters.clear()
        repeat(11) { k -> floaters.add(Floater(rnd.nextFloat() * w, rnd.nextFloat() * h, k % sprites.size, 3f + rnd.nextFloat() * 2.5f, 12f + rnd.nextFloat() * 20f, rnd.nextFloat() * 6.28f, 10f + rnd.nextFloat() * 18f)) }
        for (i in starX.indices) { starX[i] = rnd.nextFloat() * w; starY[i] = rnd.nextFloat() * h * 0.55f; starP[i] = rnd.nextFloat() * 6.28f }
    }

    private var last = 0L
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val now = SystemClock.uptimeMillis(); val t = (now - t0) / 1000f
        val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.1f); last = now
        val calm = try { me.khanamir.lifeos.data.Power.calm(context) } catch (e: Exception) { false }
        val horizon = h * 0.62f
        c.drawRect(0f, 0f, w, horizon, sky)
        // Stars, twinkling.
        for (i in starX.indices) {
            val a = (0.35f + 0.65f * (0.5f + 0.5f * sin(t * 1.3f + starP[i]))).coerceIn(0f, 1f)
            dot.color = ((a * 220).toInt() shl 24) or 0xFFFFFF
            c.drawCircle(starX[i], starY[i], 1.6f, dot)
        }
        // Sun sinking a little and rising back, very slowly.
        sun?.let { s -> val cx = w / 2; val cy = horizon - s.height * 0.28f + sin(t * 0.15f) * 6f
            glow.shader = RadialGradient(cx, cy, s.width * 0.9f, 0x66FF5E8A, 0, Shader.TileMode.CLAMP); c.drawCircle(cx, cy, s.width * 0.9f, glow); glow.shader = null
            c.drawBitmap(s, cx - s.width / 2f, cy - s.height / 2f, null) }
        // Hills on the horizon.
        hill.color = 0xFF1A0B33.toInt(); path.reset(); path.moveTo(0f, horizon)
        var x = 0f; var k = 0; while (x <= w) { path.lineTo(x, horizon - h * (0.03f + 0.025f * sin(k * 1.7f).let { it * it })); x += w / 9; k++ }
        path.lineTo(w, horizon); path.close(); c.drawPath(path, hill)
        // Floor: dark ground, then the neon grid coming towards you.
        dot.color = 0xFF12062A.toInt(); c.drawRect(0f, horizon, w, h, dot)
        line.color = 0xCCFF3DCB.toInt()
        val vx = w / 2
        for (q in -12..12) { val bx = vx + q * w * 0.16f; c.drawLine(vx + q * w * 0.012f, horizon, bx, h, line) }
        val move = if (calm) 0f else (t * 0.35f) % 1f
        for (q in 0 until 12) {
            val z = ((q + move) / 12f); val y = horizon + (h - horizon) * z * z
            line.alpha = (60 + 180 * z).toInt().coerceAtMost(255); c.drawLine(0f, y, w, y, line)
        }
        line.alpha = 255; c.drawLine(0f, horizon, w, horizon, line)
        // Floating pixel sprites.
        for (f in floaters) {
            if (!calm) { f.y -= f.speed * dt; if (f.y < -40f) { f.y = h + 20f; f.x = rnd.nextFloat() * w } }
            val b = bmps.getOrNull(f.kind) ?: continue
            val s = f.scale * resources.displayMetrics.density
            val fx = f.x + sin(t * 0.8f + f.phase) * f.drift; val fy = f.y + sin(t * 2.2f + f.phase) * 3f
            src.set(0, 0, b.width, b.height); dst.set(fx, fy, fx + b.width * s, fy + b.height * s)
            px.alpha = 200; c.drawBitmap(b, src, dst, px)
        }
        if (isShown && !calm) postInvalidateDelayed(33) else if (isShown) postInvalidateDelayed(1000)
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); sun?.recycle(); sun = null; bmps.forEach { it.recycle() }; bmps.clear() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (width > 0 && bmps.isEmpty()) onSizeChanged(width, height, 0, 0) }
}
