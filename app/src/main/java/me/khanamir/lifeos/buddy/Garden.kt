package me.khanamir.lifeos.buddy

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import me.khanamir.lifeos.theme.Theme
import java.time.LocalTime
import kotlin.math.sin

/** The garden both characters live in: sky by time of day, two hill layers that shift with tilt, grass with depth. */
class Garden {
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tmp = Path()
    private var width = 0; private var groundTopV = 0f

    // ---- Scene: sky by time of day, two hill layers with tilt parallax, ground with depth ----
    fun draw(c: Canvas, width: Int, height: Int, groundTop: Float, groundY: (Float) -> Float, scaleAt: (Float) -> Float, tiltX: Float, now: Long) {
        this.width = width; groundTopV = groundTop
        val h = LocalTime.now().hour + LocalTime.now().minute / 60f
        val night = h < 6 || h >= 19.5f; val dusk = h in 17f..19.5f || h in 5f..7f
        val top = when { night -> 0xFF0B1022.toInt(); dusk -> 0xFF3B2A55.toInt(); else -> 0xFF8EC9F0.toInt() }
        val bottom = when { night -> 0xFF1D2547.toInt(); dusk -> 0xFFF2A07B.toInt(); else -> 0xFFDDF0FA.toInt() }
        pFill.shader = LinearGradient(0f, 0f, 0f, groundTop, top, bottom, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, width.toFloat(), groundTop + 2, pFill); pFill.shader = null
        if (night) { pFill.color = 0xCCFFFFFF.toInt(); for (i in 0 until 40) { val sx = (i * 9973 % 1000) / 1000f * width; val sy = (i * 7919 % 1000) / 1000f * groundTop * 0.8f; val tw = 0.5f + 0.5f * sin(now / 600f + i); c.drawCircle(sx, sy, Theme.dp(1f + (i % 3) * 0.5f) * tw, pFill) } }
        else { pFill.color = if (dusk) 0xFFFFC27A.toInt() else 0xFFFFE9A8.toInt(); c.drawCircle(width * 0.8f - tiltX * Theme.dp(2), groundTop * 0.28f, Theme.dp(26), pFill) }
        // Far and near hills move against the tilt for depth.
        hill(c, groundTop - Theme.dp(70), Theme.dp(60), if (night) 0xFF22305A.toInt() else 0xFF9CCB9A.toInt(), tiltX * Theme.dp(3), 0.0035f)
        hill(c, groundTop - Theme.dp(30), Theme.dp(46), if (night) 0xFF1B2A44.toInt() else 0xFF6DB36E.toInt(), tiltX * Theme.dp(7), 0.006f)
        pFill.shader = LinearGradient(0f, groundTop, 0f, height.toFloat(), if (night) 0xFF20402C.toInt() else 0xFF7CC576.toInt(), if (night) 0xFF0E2016.toInt() else 0xFF3F8D46.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, groundTop, width.toFloat(), height.toFloat(), pFill); pFill.shader = null
        // Grass tufts, smaller further back.
        pLine.color = if (night) 0x5590C79A else 0x8830753A.toInt()
        for (i in 0 until 26) {
            val d = (i * 37 % 100) / 100f; val gx = (i * 613 % 1000) / 1000f * width + tiltX * Theme.dp(10) * d; val gy = groundY(d); val sz = Theme.dp(6) * scaleAt(d)
            pLine.strokeWidth = Theme.dp(1.5f) * scaleAt(d)
            val sway = sin(now / 800f + i) * sz * 0.3f
            c.drawLine(gx, gy, gx - sz * 0.5f + sway, gy - sz * 1.6f, pLine); c.drawLine(gx, gy, gx + sway, gy - sz * 2f, pLine); c.drawLine(gx, gy, gx + sz * 0.5f + sway, gy - sz * 1.5f, pLine)
        }
    }
    private fun hill(c: Canvas, base: Float, amp: Float, col: Int, shift: Float, freq: Float) {
        tmp.reset(); tmp.moveTo(0f, groundTopV + 2)
        var xx = 0f; while (xx <= width + 20) { tmp.lineTo(xx, base - amp * (0.5f + 0.5f * sin((xx + shift) * freq * 6.28f / 6.28f * 1f + 1.3f))); xx += 20f }
        tmp.lineTo(width.toFloat(), groundTopV + 2); tmp.close(); pFill.color = col; c.drawPath(tmp, pFill)
    }

}
