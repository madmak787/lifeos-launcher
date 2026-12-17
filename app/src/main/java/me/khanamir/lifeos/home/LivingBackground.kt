package me.khanamir.lifeos.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import me.khanamir.lifeos.data.Power
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.standby.PlayingNow
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * A living background for the home screen: five soft colour fields drifting slowly. Colours follow the time of
 * day (dawn peach, day blue, golden-hour amber, night indigo) and the fields breathe faster while music plays.
 * Mode 1 lays a faint glow over your wallpaper; mode 2 replaces it. Runs at 30 fps only while the home screen
 * is showing, and holds still on low battery.
 */
class LivingBackground(ctx: Context) : View(ctx) {
    private val prefs = Prefs.get(ctx)
    private val t0 = SystemClock.uptimeMillis()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    // The colours change with the time of day, so the five glows are made once a minute and moved with a matrix,
    // not made again 30 times a second.
    private var palMinute = -1L; private var pal = IntArray(5); private var glowFor = -1L
    private val glows = arrayOfNulls<Shader>(5); private val gm = android.graphics.Matrix()
    private var music = false; private var musicAt = 0L
    var running = false
        set(v) { if (field != v) { field = v; if (v) invalidate() } }

    private val dawn = intArrayOf(0xFFFFB199.toInt(), 0xFFFF7EB3.toInt(), 0xFFB39DFF.toInt(), 0xFFFFD6A5.toInt(), 0xFF7FB2FF.toInt())
    private val day = intArrayOf(0xFF4FACFE.toInt(), 0xFF00F2FE.toInt(), 0xFF43E97B.toInt(), 0xFF5568FE.toInt(), 0xFF38F9D7.toInt())
    private val golden = intArrayOf(0xFFFFA62B.toInt(), 0xFFFF5E62.toInt(), 0xFFE94B9F.toInt(), 0xFFFFD166.toInt(), 0xFF8E54E9.toInt())
    private val night = intArrayOf(0xFF3A1C71.toInt(), 0xFF1E3C72.toInt(), 0xFF6A3093.toInt(), 0xFF0F9B8E.toInt(), 0xFF2A5298.toInt())

    private fun blend(a: Int, b: Int, f: Float): Int {
        fun ch(v: Int, s: Int) = (v shr s) and 0xFF
        return Color.rgb((ch(a, 16) + (ch(b, 16) - ch(a, 16)) * f).toInt(), (ch(a, 8) + (ch(b, 8) - ch(a, 8)) * f).toInt(), (ch(a, 0) + (ch(b, 0) - ch(a, 0)) * f).toInt())
    }
    /** Palette for the current time, crossfading between the four moods. */
    private fun palette(): IntArray {
        val h = LocalTime.now().let { it.hour + it.minute / 60f }
        val (a, b, f) = when {
            h < 5f -> Triple(night, night, 0f)
            h < 7f -> Triple(night, dawn, (h - 5f) / 2f)
            h < 9f -> Triple(dawn, day, (h - 7f) / 2f)
            h < 16f -> Triple(day, day, 0f)
            h < 18f -> Triple(day, golden, (h - 16f) / 2f)
            h < 20f -> Triple(golden, night, (h - 18f) / 2f)
            else -> Triple(night, night, 0f)
        }
        return IntArray(5) { blend(a[it], b[it], f) }
    }

    override fun onDraw(c: Canvas) {
        val mode = prefs.livingBg
        if (mode == 0 || width == 0) return
        val now = SystemClock.uptimeMillis(); val t = (now - t0) / 1000f
        // What's playing comes from a cached answer fetched off the main thread (no system call while drawing).
        if (now - musicAt > 1000) { music = try { me.khanamir.lifeos.media.Player.playing || PlayingNow.snapshot(context, 3000).title != null } catch (e: Exception) { false }; musicAt = now }
        val minute = System.currentTimeMillis() / 60_000
        if (minute != palMinute) { palMinute = minute; pal = palette() }
        if (mode == 2) c.drawColor(blend(pal[1], 0xFF05060A.toInt(), 0.82f))
        val m = min(width, height).toFloat()
        val breath = if (music) 1f + 0.07f * sin(t * PI.toFloat() * 2f * 1.9f) else 1f + 0.03f * sin(t * 0.6f)
        val alpha = if (mode == 2) 0.55f else 0.26f
        for (i in 0 until 5) {
            val sp = 0.025f + i * 0.007f
            val cx = width * (0.5f + 0.42f * sin(t * sp * 2 * PI.toFloat() + i * 1.7f))
            val cy = height * (0.5f + 0.44f * cos(t * sp * 1.6f * PI.toFloat() + i * 2.3f))
            val r = m * (0.55f + 0.12f * i / 4f) * breath
            val col = pal[i]
            val a = (alpha * 255).toInt()
            val key = palMinute * 4 + mode
            if (glowFor != key) { for (k in 0 until 5) glows[k] = null; glowFor = key }
            val g = glows[i] ?: RadialGradient(0f, 0f, 1000f, intArrayOf((col and 0x00FFFFFF) or (a shl 24), (col and 0x00FFFFFF) or ((a / 3) shl 24), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP).also { glows[i] = it }
            gm.setScale(r / 1000f, r / 1000f); gm.postTranslate(cx, cy); g.setLocalMatrix(gm)
            paint.shader = g
            c.drawCircle(cx, cy, r, paint)
        }
        paint.shader = null
        if (running) { if (Power.calm(context)) postInvalidateDelayed(10_000) else postInvalidateDelayed(33) }
    }
}
