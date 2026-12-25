package me.khanamir.lifeos.planner

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The living view at the top of the Planner, drawn by hand (original art, no image files). It changes with your day:
 * every thing you finish today makes something appear (a flower in the meadow, a lily on the pond, a star joining
 * the constellation, a coral on the reef, a window lighting up in the village), and the meadow's sky follows the
 * clock from dawn to night. [t] seconds, [blooms] things done today, [hour] 0..24 with fraction.
 */
object SceneArt {
    val NAMES = listOf("Meadow", "Koi pond", "Night sky", "Coral reef", "Winter village")
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun draw(c: Canvas, w: Float, h: Float, view: Int, t: Float, blooms: Int, hour: Float) {
        when (view) { 1 -> pond(c, w, h, t, blooms); 2 -> night(c, w, h, t, blooms); 3 -> reef(c, w, h, t, blooms); 4 -> village(c, w, h, t, blooms); else -> meadow(c, w, h, t, blooms, hour) }
    }

    /** Deterministic pseudo-random 0..1 for item [i] (so things keep their places between frames). */
    private fun rnd(i: Int, salt: Int = 0): Float { var x = (i * 374761393 + salt * 668265263) xor 0x5bd1e995; x = (x xor (x ushr 13)) * 1274126177; return ((x ushr 8) and 0xFFFF) / 65535f }

    private fun grad(c: Canvas, w: Float, h: Float, top: Int, bottom: Int, y0: Float = 0f, y1: Float = h) {
        p.shader = LinearGradient(0f, y0, 0f, y1, top, bottom, Shader.TileMode.CLAMP); c.drawRect(0f, y0, w, y1, p); p.shader = null
    }
    private fun mix(a: Int, b: Int, f: Float): Int {
        val k = f.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * k).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
    private fun hills(c: Canvas, w: Float, h: Float, base: Float, amp: Float, freq: Float, phase: Float, col: Int) {
        path.reset(); path.moveTo(0f, h); path.lineTo(0f, base)
        var x = 0f; while (x <= w) { path.lineTo(x, base - amp * (0.5f + 0.5f * sin(x / w * freq * PI.toFloat() * 2 + phase))); x += w / 40 }
        path.lineTo(w, h); path.close(); p.color = col; c.drawPath(path, p)
    }

    // ---- Meadow: sky follows the clock; flowers grow in as you finish things ----
    private fun meadow(c: Canvas, w: Float, h: Float, t: Float, n: Int, hour: Float) {
        // Sky colours through the day
        val keys = listOf(0f to (0xFF0E1530.toInt() to 0xFF27315A.toInt()), 6f to (0xFFF6C9A0.toInt() to 0xFFFBE7CF.toInt()), 9f to (0xFF9FD3F2.toInt() to 0xFFE3F3FB.toInt()),
            16f to (0xFFA7D7F0.toInt() to 0xFFF1EEDC.toInt()), 18.5f to (0xFFF0A08C.toInt() to 0xFFF9D3B0.toInt()), 20.5f to (0xFF2A2F5E.toInt() to 0xFF5B4A78.toInt()), 24f to (0xFF0E1530.toInt() to 0xFF27315A.toInt()))
        var i = 0; while (i < keys.size - 2 && hour >= keys[i + 1].first) i++
        val f = (hour - keys[i].first) / (keys[i + 1].first - keys[i].first)
        val top = mix(keys[i].second.first, keys[i + 1].second.first, f); val bot = mix(keys[i].second.second, keys[i + 1].second.second, f)
        grad(c, w, h, top, bot, 0f, h * 0.62f)
        val night = hour < 5.5f || hour > 20f
        // Sun or moon on an arc across the sky
        val dayT = ((hour - 6f) / 14f).coerceIn(0f, 1f); val nightT = (((hour + 24 - 20f) % 24f) / 10f).coerceIn(0f, 1f)
        val a = PI * (if (night) nightT else dayT)
        val sx = w * 0.1f + w * 0.8f * (1 - cos(a).toFloat()) / 2; val sy = h * 0.5f - h * 0.38f * sin(a).toFloat()
        if (night) {
            for (k in 0 until 40) { p.color = (((0.4f + 0.6f * abs(sin(t * (0.8f + rnd(k, 3)) + k))) * 255).toInt() shl 24) or 0xFFFFFF; c.drawCircle(rnd(k) * w, rnd(k, 1) * h * 0.5f, 1.2f + rnd(k, 2) * 1.4f, p) }
            p.color = 0xFFF3F1E4.toInt(); c.drawCircle(sx, sy, h * 0.06f, p); p.color = mix(top, bot, 0.3f); c.drawCircle(sx + h * 0.025f, sy - h * 0.015f, h * 0.052f, p)
        } else {
            p.shader = RadialGradient(sx, sy, h * 0.22f, 0x66FFF3C4, 0x00FFF3C4, Shader.TileMode.CLAMP); c.drawCircle(sx, sy, h * 0.22f, p); p.shader = null
            p.color = 0xFFFFE9A8.toInt(); c.drawCircle(sx, sy, h * 0.065f, p)
            // Clouds drifting
            for (k in 0..2) { val cx = ((rnd(k, 5) * w + t * (6 + k * 3)) % (w + 120)) - 60; val cy = h * (0.12f + 0.08f * k)
                p.color = 0xCCFFFFFF.toInt(); c.drawCircle(cx, cy, 14f, p); c.drawCircle(cx + 16, cy - 6, 18f, p); c.drawCircle(cx + 34, cy, 13f, p); c.drawRect(cx, cy, cx + 34, cy + 10, p) }
        }
        val shade = if (night) 0.55f else 0f
        hills(c, w, h, h * 0.52f, h * 0.10f, 1.2f, 0.6f, mix(0xFF8DB98A.toInt(), 0xFF1D2B3A.toInt(), shade))
        // Lake with a little boat bobbing
        p.color = mix(0xFF8CC7E0.toInt(), 0xFF22344F.toInt(), shade); c.drawOval(w * 0.12f, h * 0.55f, w * 0.78f, h * 0.66f, p)
        val bx = w * (0.4f + 0.06f * sin(t * 0.3f)); val by = h * 0.6f + sin(t * 1.4f) * 1.5f
        p.color = 0xFFB5683E.toInt(); path.reset(); path.moveTo(bx - 12, by); path.lineTo(bx + 12, by); path.lineTo(bx + 8, by + 5); path.lineTo(bx - 8, by + 5); path.close(); c.drawPath(path, p)
        p.color = 0xFFF8F4EA.toInt(); path.reset(); path.moveTo(bx, by - 14); path.lineTo(bx, by - 1); path.lineTo(bx + 9, by - 1); path.close(); c.drawPath(path, p)
        // House on the hill, windows lit at night
        val hx = w * 0.78f; val hy = h * 0.5f
        p.color = 0xFFF4EEE2.toInt(); c.drawRect(hx, hy - 16, hx + 22, hy, p)
        p.color = 0xFFC2453C.toInt(); path.reset(); path.moveTo(hx - 4, hy - 15); path.lineTo(hx + 11, hy - 27); path.lineTo(hx + 26, hy - 15); path.close(); c.drawPath(path, p)
        p.color = if (night) 0xFFFFD36B.toInt() else 0xFF6C8AA8.toInt(); c.drawRect(hx + 4, hy - 11, hx + 9, hy - 6, p); c.drawRect(hx + 13, hy - 11, hx + 18, hy - 6, p)
        // Pines along the ridge
        for (k in 0 until 9) { val tx = rnd(k, 7) * w; val ty = h * 0.5f + rnd(k, 8) * h * 0.06f; val th = 18 + rnd(k, 9) * 16
            p.color = mix(0xFF3F7A52.toInt(), 0xFF101A22.toInt(), shade); path.reset(); path.moveTo(tx, ty - th); path.lineTo(tx + th * 0.35f, ty); path.lineTo(tx - th * 0.35f, ty); path.close(); c.drawPath(path, p) }
        hills(c, w, h, h * 0.74f, h * 0.06f, 0.8f, 2.2f, mix(0xFF9CCB7E.toInt(), 0xFF22362B.toInt(), shade))
        // Flowers: one per thing done, each grows in and sways
        val cols = intArrayOf(0xFFF06A8B.toInt(), 0xFFFFC94D.toInt(), 0xFF9C7CF2.toInt(), 0xFFFF8A5B.toInt(), 0xFF6FC3F2.toInt())
        for (k in 0 until min(n, 16)) {
            val fx = w * (0.06f + 0.88f * rnd(k, 11)); val fy = h * (0.8f + 0.12f * rnd(k, 12)); val sh = 14 + rnd(k, 13) * 12
            val sway = sin(t * 1.6f + k) * 2.5f
            p.color = 0xFF4E8F45.toInt(); p.strokeWidth = 2f; p.style = Paint.Style.STROKE; c.drawLine(fx, fy, fx + sway, fy - sh, p); p.style = Paint.Style.FILL
            val col = cols[k % cols.size]; val r = 4.5f
            for (q in 0 until 5) { val aa = q * 2 * PI / 5 + t * 0.2; p.color = col; c.drawCircle(fx + sway + (cos(aa) * r).toFloat(), fy - sh + (sin(aa) * r).toFloat(), r * 0.8f, p) }
            p.color = 0xFFFFF1B8.toInt(); c.drawCircle(fx + sway, fy - sh, r * 0.55f, p)
        }
        // Butterflies once the meadow is blooming
        if (n >= 3 && !night) for (k in 0..1) { val bxx = w * (0.3f + 0.4f * sin(t * 0.25f + k * 2)); val byy = h * (0.68f + 0.06f * sin(t * 0.9f + k)); val flap = abs(sin(t * 12 + k)) * 5 + 1
            p.color = if (k == 0) 0xFFFF9FC0.toInt() else 0xFFFFE08A.toInt(); c.drawOval(bxx - flap - 1, byy - 3, bxx, byy + 3, p); c.drawOval(bxx, byy - 3, bxx + flap + 1, byy + 3, p) }
    }

    // ---- Koi pond: lily pads (with lotus flowers) appear as you finish things ----
    private fun pond(c: Canvas, w: Float, h: Float, t: Float, n: Int) {
        grad(c, w, h, 0xFF2E6F86.toInt(), 0xFF173E58.toInt())
        // Caustic shimmer
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f
        for (k in 0 until 9) { p.color = 0x22FFFFFF; path.reset(); val yy = h * (k + 0.5f) / 9
            var x = 0f; path.moveTo(0f, yy); while (x <= w) { path.lineTo(x, yy + sin(x / 30 + t * 0.9f + k) * 4); x += 8 }; c.drawPath(path, p) }
        p.style = Paint.Style.FILL
        // Koi swimming in loops
        for (k in 0..3) {
            val sp = 0.25f + 0.08f * k; val a = t * sp + k * 1.7f
            val fx = w * (0.5f + 0.36f * cos(a) * (if (k % 2 == 0) 1 else -1)); val fy = h * (0.5f + 0.3f * sin(a * 1.3f))
            val dir = Math.atan2((0.3 * 1.3 * cos(a * 1.3f)).toDouble(), (-0.36 * sin(a) * (if (k % 2 == 0) 1 else -1)).toDouble())
            c.save(); c.translate(fx, fy); c.rotate(Math.toDegrees(dir).toFloat())
            val wig = sin(t * 6 + k) * 3
            p.color = if (k % 2 == 0) 0xFFF2783C.toInt() else 0xFFF7F3EC.toInt()
            c.drawOval(-14f, -5f, 12f, 5f, p)
            path.reset(); path.moveTo(-12f, 0f); path.lineTo(-22f, -6f + wig); path.lineTo(-22f, 6f + wig); path.close(); c.drawPath(path, p)
            if (k % 2 == 1) { p.color = 0xFFF2783C.toInt(); c.drawCircle(2f, -1f, 3f, p) }
            c.restore()
        }
        // Lily pads with flowers
        for (k in 0 until min(n, 14)) {
            val lx = w * (0.08f + 0.84f * rnd(k, 21)); val ly = h * (0.12f + 0.76f * rnd(k, 22)); val r = 13 + rnd(k, 23) * 8
            val bob = sin(t * 0.8f + k) * 1.2f
            p.color = 0xFF5FAF5A.toInt(); c.drawCircle(lx, ly + bob, r, p)
            p.color = 0xFF2E6F86.toInt(); path.reset(); path.moveTo(lx, ly + bob); path.lineTo(lx + r * 1.1f, ly + bob - r * 0.35f); path.lineTo(lx + r * 1.1f, ly + bob + r * 0.15f); path.close(); c.drawPath(path, p)
            p.color = 0xFF84C77A.toInt(); c.drawCircle(lx - r * 0.25f, ly + bob - r * 0.25f, r * 0.35f, p)
            if (k % 2 == 0) { for (q in 0 until 6) { val aa = q * PI / 3; p.color = 0xFFF9C6D6.toInt(); c.drawOval(lx - 3 + (cos(aa) * 5).toFloat() - 3, ly + bob - 3 + (sin(aa) * 5).toFloat() - 3, lx + 3 + (cos(aa) * 5).toFloat() - 3, ly + bob + 3 + (sin(aa) * 5).toFloat() - 3, p) }
                p.color = 0xFFFFE07A.toInt(); c.drawCircle(lx - 3, ly + bob - 3, 3f, p) }
        }
        // A ripple ring every few seconds
        val rp = (t % 4f) / 4f; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = (((1 - rp) * 120).toInt() shl 24) or 0xFFFFFF
        c.drawCircle(w * rnd((t / 4).toInt(), 31), h * rnd((t / 4).toInt(), 32), 6 + rp * 30, p); p.style = Paint.Style.FILL
    }

    // ---- Night sky: each thing done joins a constellation ----
    private fun night(c: Canvas, w: Float, h: Float, t: Float, n: Int) {
        grad(c, w, h, 0xFF0B1030.toInt(), 0xFF2B2160.toInt())
        p.shader = RadialGradient(w * 0.7f, h * 0.3f, w * 0.6f, 0x337A6BFF, 0x007A6BFF, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p); p.shader = null
        for (k in 0 until 70) { p.color = (((0.3f + 0.7f * abs(sin(t * (0.5f + rnd(k, 3)) + k))) * 255).toInt() shl 24) or 0xFFFFFF; c.drawCircle(rnd(k) * w, rnd(k, 1) * h * 0.8f, 0.8f + rnd(k, 2) * 1.2f, p) }
        // Constellation: bright stars linked in order
        val pts = (0 until min(n, 12)).map { k -> Pair(w * (0.1f + 0.8f * rnd(k, 41)), h * (0.1f + 0.5f * rnd(k, 42))) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f; p.color = 0x88B8C4FF.toInt()
        for (k in 1 until pts.size) c.drawLine(pts[k - 1].first, pts[k - 1].second, pts[k].first, pts[k].second, p)
        p.style = Paint.Style.FILL
        pts.forEachIndexed { k, (x, y) -> val g = 0.7f + 0.3f * sin(t * 2 + k)
            p.shader = RadialGradient(x, y, 10f, ((g * 140).toInt() shl 24) or 0xDDE4FF, 0x00DDE4FF, Shader.TileMode.CLAMP); c.drawCircle(x, y, 10f, p); p.shader = null
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(x, y, 2.4f, p) }
        // Moon and a shooting star now and then
        p.color = 0xFFF1EEDF.toInt(); c.drawCircle(w * 0.82f, h * 0.18f, h * 0.07f, p); p.color = 0xFF151A40.toInt(); c.drawCircle(w * 0.82f + h * 0.03f, h * 0.17f, h * 0.06f, p)
        val st = t % 7f; if (st < 0.8f) { val sx = w * (0.2f + st * 0.6f); val sy = h * (0.1f + st * 0.25f); p.strokeWidth = 2f; p.style = Paint.Style.STROKE; p.color = 0xCCFFFFFF.toInt(); c.drawLine(sx, sy, sx - 30, sy - 12, p); p.style = Paint.Style.FILL }
        hills(c, w, h, h * 0.85f, h * 0.08f, 1.0f, 1.0f, 0xFF120E2A.toInt())
    }

    // ---- Coral reef: corals grow as you finish things; fish and bubbles drift ----
    private fun reef(c: Canvas, w: Float, h: Float, t: Float, n: Int) {
        grad(c, w, h, 0xFF2FA3C9.toInt(), 0xFF0E4A7A.toInt())
        // Light rays
        for (k in 0..3) { val x = w * (0.15f + 0.25f * k) + sin(t * 0.3f + k) * 10
            path.reset(); path.moveTo(x - 10, 0f); path.lineTo(x + 10, 0f); path.lineTo(x + 50, h); path.lineTo(x - 20, h); path.close(); p.color = 0x14FFFFFF; c.drawPath(path, p) }
        p.color = 0xFFE8D3A0.toInt(); hills(c, w, h, h * 0.86f, h * 0.05f, 1.4f, 0.4f, 0xFFE3CE98.toInt())
        val cols = intArrayOf(0xFFFF7A8A.toInt(), 0xFFFFB04D.toInt(), 0xFFB57CF2.toInt(), 0xFF5ED1B0.toInt(), 0xFFFF5FA2.toInt())
        for (k in 0 until min(n, 14)) {
            val cx = w * (0.05f + 0.9f * rnd(k, 51)); val base = h * 0.86f; val ch = 18 + rnd(k, 52) * 26; val col = cols[k % cols.size]
            p.color = col; p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.strokeCap = Paint.Cap.ROUND
            val sw = sin(t + k) * 2
            c.drawLine(cx, base, cx + sw, base - ch, p); c.drawLine(cx, base - ch * 0.4f, cx - 8 + sw, base - ch * 0.75f, p); c.drawLine(cx, base - ch * 0.55f, cx + 9 + sw, base - ch * 0.9f, p)
            p.style = Paint.Style.FILL
        }
        // Fish crossing
        for (k in 0..4) { val sp = 18f + k * 6; val fx = ((t * sp + rnd(k, 61) * w) % (w + 60)) - 30; val fy = h * (0.2f + 0.5f * rnd(k, 62)) + sin(t * 2 + k) * 4
            p.color = if (k % 2 == 0) 0xFFFFD34D.toInt() else 0xFF7FE0FF.toInt(); c.drawOval(fx - 8, fy - 4, fx + 8, fy + 4, p)
            path.reset(); path.moveTo(fx - 7, fy); path.lineTo(fx - 14, fy - 5); path.lineTo(fx - 14, fy + 5); path.close(); c.drawPath(path, p) }
        // Bubbles
        for (k in 0 until 10) { val by = h - ((t * (20 + rnd(k, 71) * 20) + rnd(k, 72) * h) % h); val bx = rnd(k, 73) * w + sin(t + k) * 4
            p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = 0x88FFFFFF.toInt(); c.drawCircle(bx, by, 2f + rnd(k, 74) * 3, p); p.style = Paint.Style.FILL }
    }

    // ---- Winter village: a window lights up for each thing done; snow falls ----
    private fun village(c: Canvas, w: Float, h: Float, t: Float, n: Int) {
        grad(c, w, h, 0xFF2B3A6B.toInt(), 0xFF8B7FB8.toInt(), 0f, h * 0.7f)
        p.color = 0xFFEEF2FA.toInt(); hills(c, w, h, h * 0.72f, h * 0.06f, 0.9f, 0.3f, 0xFFE9EEF8.toInt())
        val houses = 6; var lit = 0
        for (k in 0 until houses) {
            val hx = w * (0.04f + k * 0.16f); val hw = w * 0.12f; val hh = h * (0.16f + 0.06f * rnd(k, 81)); val hb = h * 0.76f
            p.color = intArrayOf(0xFFC8553D.toInt(), 0xFF4F6D7A.toInt(), 0xFFE0A458.toInt(), 0xFF6B4E71.toInt())[k % 4]; c.drawRect(hx, hb - hh, hx + hw, hb, p)
            p.color = 0xFFFFFFFF.toInt(); path.reset(); path.moveTo(hx - 4, hb - hh); path.lineTo(hx + hw / 2, hb - hh - hw * 0.5f); path.lineTo(hx + hw + 4, hb - hh); path.close(); c.drawPath(path, p)
            for (q in 0..1) { val on = lit < n; lit++
                val wx = hx + hw * (0.18f + 0.44f * q); val wy = hb - hh * 0.6f
                if (on) { p.shader = RadialGradient(wx + hw * 0.1f, wy + 5, 16f, 0x66FFD36B, 0x00FFD36B, Shader.TileMode.CLAMP); c.drawCircle(wx + hw * 0.1f, wy + 5, 16f, p); p.shader = null }
                p.color = if (on) 0xFFFFD36B.toInt() else 0xFF2A2F45.toInt(); c.drawRect(wx, wy, wx + hw * 0.2f, wy + hw * 0.22f, p) }
        }
        // Tree with string lights
        val tx = w * 0.9f; val tb = h * 0.8f
        p.color = 0xFF2F6B4F.toInt(); path.reset(); path.moveTo(tx, tb - 70); path.lineTo(tx + 24, tb); path.lineTo(tx - 24, tb); path.close(); c.drawPath(path, p)
        for (k in 0 until 9) { p.color = intArrayOf(0xFFFF5A5A.toInt(), 0xFFFFD34D.toInt(), 0xFF7FD0FF.toInt())[(k + (t * 2).toInt()) % 3]
            val yy = tb - 8 - k * 7f; val half = (tb - yy) / 70f * 24; c.drawCircle(tx + half * (if (k % 2 == 0) -0.6f else 0.6f), yy, 2f, p) }
        p.color = 0xFFFFE07A.toInt(); c.drawCircle(tx, tb - 72, 4f, p)
        // Snow
        for (k in 0 until 60) { val sy = (t * (14 + rnd(k, 91) * 18) + rnd(k, 92) * h) % h; val sx = rnd(k, 93) * w + sin(t * 0.8f + k) * 6
            p.color = 0xDDFFFFFF.toInt(); c.drawCircle(sx, sy, 1f + rnd(k, 94) * 1.8f, p) }
    }
}
