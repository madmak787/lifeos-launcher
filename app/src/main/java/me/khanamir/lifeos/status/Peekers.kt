package me.khanamir.lifeos.status

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.sin

/**
 * Peeking battery buddies: small original characters drawn by hand (no image files, nothing downloaded) that hide
 * behind the battery and peek over its top edge, with their paws resting on the front of it.
 *
 * Drawing is split in two so the battery can sit between: [behind] (body and head, drawn before the battery) and
 * [front] (paws, drawn after). They bob slowly, blink now and then, beam while charging and sink down looking worried
 * when the battery is low. [t] is seconds; [mood] 0 normal, 1 charging, 2 low.
 */
object Peekers {
    class Kind(val id: String, val name: String, val body: Int, val belly: Int, val ink: Int)
    val KINDS = listOf(
        Kind("cat", "Cat", 0xFFF2A65A.toInt(), 0xFFFFE3C4.toInt(), 0xFF3A2A1E.toInt()),
        Kind("bunny", "Bunny", 0xFFF4F1EC.toInt(), 0xFFF8C8D4.toInt(), 0xFF3A3340.toInt()),
        Kind("bear", "Bear", 0xFF9A6B4A.toInt(), 0xFFE2C29F.toInt(), 0xFF2B1D14.toInt()),
        Kind("frog", "Frog", 0xFF7CC96B.toInt(), 0xFFD9F2B4.toInt(), 0xFF1F3A1A.toInt()),
        Kind("penguin", "Penguin", 0xFF2E3442.toInt(), 0xFFF5F5F2.toInt(), 0xFF101318.toInt()),
        Kind("ghost", "Ghost", 0xFFF1F3FA.toInt(), 0xFFDCE2F5.toInt(), 0xFF2A2F45.toInt()),
        Kind("robot", "Robot", 0xFF9FB4C8.toInt(), 0xFFDCE6F0.toInt(), 0xFF1E2A36.toInt()),
        Kind("fox", "Fox", 0xFFE9743A.toInt(), 0xFFFFF0E2.toInt(), 0xFF2E1A10.toInt()),
    )
    fun kind(id: String) = KINDS.firstOrNull { it.id == id }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val o = RectF()

    /** How far the head rises above the battery (0 hidden … 1 full peek). */
    private fun rise(t: Float, mood: Int) = when (mood) {
        2 -> 0.45f + 0.05f * sin(t * 1.2f)
        1 -> 0.95f + 0.08f * sin(t * 6f)
        else -> 0.8f + 0.12f * sin(t * 1.6f)
    }

    /** Head geometry relative to the battery: (centre x, centre y, radius). */
    private fun head(b: RectF, t: Float, mood: Int): Triple<Float, Float, Float> {
        val r = b.height() * 0.62f
        val cx = b.centerX() + b.width() * 0.12f
        val cy = b.top - r * (rise(t, mood) - 0.72f) * 1.6f
        return Triple(cx, cy, r)
    }

    fun behind(c: Canvas, k: Kind, b: RectF, t: Float, mood: Int) {
        val (cx, cy, r) = head(b, t, mood)
        p.style = Paint.Style.FILL
        // Ears / top features first, so the head covers their bases.
        when (k.id) {
            "cat", "fox" -> { tri(c, cx - r * 0.75f, cy - r * 0.35f, cx - r * 0.55f, cy - r * 1.25f, cx - r * 0.1f, cy - r * 0.8f, k.body)
                tri(c, cx + r * 0.75f, cy - r * 0.35f, cx + r * 0.55f, cy - r * 1.25f, cx + r * 0.1f, cy - r * 0.8f, k.body)
                tri(c, cx - r * 0.6f, cy - r * 0.55f, cx - r * 0.52f, cy - r * 1.0f, cx - r * 0.28f, cy - r * 0.78f, k.belly)
                tri(c, cx + r * 0.6f, cy - r * 0.55f, cx + r * 0.52f, cy - r * 1.0f, cx + r * 0.28f, cy - r * 0.78f, k.belly) }
            "bunny" -> { val tw = sin(t * 3f) * r * 0.08f
                oval(c, cx - r * 0.42f + tw, cy - r * 1.15f, r * 0.22f, r * 0.55f, k.body); oval(c, cx + r * 0.42f - tw, cy - r * 1.15f, r * 0.22f, r * 0.55f, k.body)
                oval(c, cx - r * 0.42f + tw, cy - r * 1.12f, r * 0.1f, r * 0.38f, k.belly); oval(c, cx + r * 0.42f - tw, cy - r * 1.12f, r * 0.1f, r * 0.38f, k.belly) }
            "bear" -> { circle(c, cx - r * 0.72f, cy - r * 0.72f, r * 0.32f, k.body); circle(c, cx + r * 0.72f, cy - r * 0.72f, r * 0.32f, k.body)
                circle(c, cx - r * 0.72f, cy - r * 0.72f, r * 0.16f, k.belly); circle(c, cx + r * 0.72f, cy - r * 0.72f, r * 0.16f, k.belly) }
            "frog" -> { circle(c, cx - r * 0.5f, cy - r * 0.72f, r * 0.38f, k.body); circle(c, cx + r * 0.5f, cy - r * 0.72f, r * 0.38f, k.body) }
            "robot" -> { p.color = k.ink; p.strokeWidth = r * 0.1f; p.style = Paint.Style.STROKE; c.drawLine(cx, cy - r, cx, cy - r * 1.45f, p); p.style = Paint.Style.FILL
                circle(c, cx, cy - r * 1.5f, r * 0.14f, if ((t * 2).toInt() % 2 == 0) 0xFFFF5A5A.toInt() else 0xFF7CF0A0.toInt()) }
        }
        // Head (robot: a rounded box; ghost: a dome with a wavy hem that disappears behind the battery)
        when (k.id) {
            "robot" -> { p.color = k.body; o.set(cx - r, cy - r * 0.95f, cx + r, cy + r * 1.1f); c.drawRoundRect(o, r * 0.35f, r * 0.35f, p) }
            "ghost" -> { p.color = k.body; path.reset(); path.addCircle(cx, cy, r, Path.Direction.CW); path.addRect(cx - r, cy, cx + r, cy + r * 1.6f, Path.Direction.CW); c.drawPath(path, p) }
            else -> { circle(c, cx, cy + r * 0.5f, r * 0.95f, k.body); circle(c, cx, cy, r, k.body) }
        }
        // Face: muzzle / belly patch, eyes (blink every few seconds; ^^ while charging; worried when low), cheeks
        when (k.id) { "cat", "bear", "fox", "bunny" -> oval(c, cx, cy + r * 0.38f, r * 0.45f, r * 0.3f, k.belly); "penguin" -> oval(c, cx, cy + r * 0.25f, r * 0.7f, r * 0.62f, k.belly) }
        val blink = (t % 4.2f) < 0.13f
        val ex = if (k.id == "frog") r * 0.5f else r * 0.38f; val ey = if (k.id == "frog") cy - r * 0.72f else cy - r * 0.05f; val er = if (k.id == "frog") r * 0.2f else r * 0.15f
        p.color = k.ink
        when {
            mood == 1 -> { p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.1f; p.strokeCap = Paint.Cap.ROUND
                for (s in intArrayOf(-1, 1)) { o.set(cx + s * ex - er, ey - er * 0.6f, cx + s * ex + er, ey + er * 1.2f); c.drawArc(o, 200f, 140f, false, p) }
                p.style = Paint.Style.FILL }
            blink -> { p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.09f; p.strokeCap = Paint.Cap.ROUND
                c.drawLine(cx - ex - er, ey, cx - ex + er, ey, p); c.drawLine(cx + ex - er, ey, cx + ex + er, ey, p); p.style = Paint.Style.FILL }
            else -> { circle(c, cx - ex, ey, er, k.ink); circle(c, cx + ex, ey, er, k.ink)
                circle(c, cx - ex + er * 0.35f, ey - er * 0.35f, er * 0.35f, 0xFFFFFFFF.toInt()); circle(c, cx + ex + er * 0.35f, ey - er * 0.35f, er * 0.35f, 0xFFFFFFFF.toInt())
                if (mood == 2) { p.color = k.ink; p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.07f
                    c.drawLine(cx - ex - er, ey - er * 2.1f, cx - ex + er, ey - er * 1.6f, p); c.drawLine(cx + ex + er, ey - er * 2.1f, cx + ex - er, ey - er * 1.6f, p); p.style = Paint.Style.FILL
                    // a sweat drop
                    circle(c, cx + r * 0.85f, cy - r * 0.35f, r * 0.11f, 0xFF7FC8FF.toInt()) } }
        }
        when (k.id) { "penguin" -> tri(c, cx - r * 0.16f, cy + r * 0.2f, cx + r * 0.16f, cy + r * 0.2f, cx, cy + r * 0.42f, 0xFFF5A623.toInt())
            "frog", "ghost", "robot" -> {}
            else -> circle(c, cx, cy + r * 0.28f, r * 0.08f, k.ink) }
        if (k.id != "robot") { circle(c, cx - r * 0.62f, cy + r * 0.3f, r * 0.13f, 0x55FF7A90); circle(c, cx + r * 0.62f, cy + r * 0.3f, r * 0.13f, 0x55FF7A90) }
        if (k.id == "robot") { p.color = 0x553FD0FF; o.set(cx - r * 0.7f, cy - r * 0.35f, cx + r * 0.7f, cy + r * 0.25f); c.drawRoundRect(o, r * 0.2f, r * 0.2f, p) }
    }

    /** Paws curled over the top edge of the battery, in front of it. */
    fun front(c: Canvas, k: Kind, b: RectF, t: Float, mood: Int) {
        if (mood == 2 && rise(t, mood) < 0.5f) return
        val (cx, _, r) = head(b, t, mood)
        val pr = r * 0.32f; val py = b.top + pr * 0.15f
        val wave = if (mood == 1) sin(t * 8f) * pr * 0.6f else 0f
        val col = when (k.id) { "penguin" -> k.body; "ghost" -> k.body; else -> k.body }
        for ((i, s) in intArrayOf(-1, 1).withIndex()) {
            val x = cx + s * r * 0.55f; val y = py - (if (i == 1) wave else 0f)
            p.color = 0x33000000; c.drawOval(x - pr, y - pr * 0.55f + pr * 0.25f, x + pr, y + pr * 0.55f + pr * 0.25f, p)
            p.color = col; c.drawOval(x - pr, y - pr * 0.6f, x + pr, y + pr * 0.6f, p)
            if (k.id != "ghost" && k.id != "robot") { p.color = k.ink; p.style = Paint.Style.STROKE; p.strokeWidth = pr * 0.14f
                c.drawLine(x - pr * 0.3f, y - pr * 0.1f, x - pr * 0.3f, y + pr * 0.4f, p); c.drawLine(x + pr * 0.3f, y - pr * 0.1f, x + pr * 0.3f, y + pr * 0.4f, p); p.style = Paint.Style.FILL }
        }
    }

    private fun circle(c: Canvas, x: Float, y: Float, r: Float, col: Int) { p.color = col; p.style = Paint.Style.FILL; c.drawCircle(x, y, r, p) }
    private fun oval(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, col: Int) { p.color = col; p.style = Paint.Style.FILL; c.drawOval(x - rx, y - ry, x + rx, y + ry, p) }
    private fun tri(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, col: Int) {
        p.color = col; p.style = Paint.Style.FILL; path.reset(); path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close(); c.drawPath(path, p)
    }
}
