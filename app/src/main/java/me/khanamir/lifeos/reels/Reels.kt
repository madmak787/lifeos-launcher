package me.khanamir.lifeos.reels

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.provider.Settings
import me.khanamir.lifeos.data.Prefs
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.sin

/** Reel counts per day and app (pref "reels": {iso: {pkg: n}}), on the phone only; the last 60 days. */
object ReelStore {
    val APPS = linkedMapOf("com.instagram.android" to "Instagram", "com.instagram.lite" to "Instagram", "com.google.android.youtube" to "YouTube",
        "com.facebook.katana" to "Facebook", "com.facebook.lite" to "Facebook", "com.snapchat.android" to "Snapchat", "in.mohalla.video" to "Moj",
        "com.eterno.shortvideos" to "Josh", "app.mitron" to "Mitron", "com.zhiliaoapp.musically" to "TikTok", "com.ss.android.ugc.trill" to "TikTok")

    fun add(ctx: Context, pkg: String, day: LocalDate = LocalDate.now()): Int {
        val p = Prefs.get(ctx); val o = p.json("reels"); val iso = day.toString()
        val d = o.optJSONObject(iso) ?: JSONObject()
        d.put(pkg, d.optInt(pkg) + 1); o.put(iso, d)
        o.keys().asSequence().toList().sorted().dropLast(60).forEach { o.remove(it) }
        p.setJson("reels", o)
        return total(d)
    }
    private fun total(d: JSONObject) = d.keys().asSequence().sumOf { d.optInt(it) }
    fun today(ctx: Context) = day(ctx, LocalDate.now())
    fun day(ctx: Context, d: LocalDate): Int = Prefs.get(ctx).json("reels").optJSONObject(d.toString())?.let { total(it) } ?: 0
    /** Last [n] days, oldest first. */
    fun days(ctx: Context, n: Int): List<Int> { val o = Prefs.get(ctx).json("reels"); val now = LocalDate.now()
        return (n - 1 downTo 0).map { k -> o.optJSONObject(now.minusDays(k.toLong()).toString())?.let { total(it) } ?: 0 } }
    /** Today's count by app name, biggest first. */
    fun byApp(ctx: Context): List<Pair<String, Int>> {
        val d = Prefs.get(ctx).json("reels").optJSONObject(LocalDate.now().toString()) ?: return emptyList()
        return d.keys().asSequence().groupBy { APPS[it] ?: it }.map { (n, ks) -> n to ks.sumOf { d.optInt(it) } }.sortedByDescending { it.second }
    }
    /** Is the counter in this build? Only the Messages build declares it (Play Protect blocks it in browser installs). */
    fun available(ctx: Context): Boolean = try {
        ctx.packageManager.getServiceInfo(android.content.ComponentName(ctx, "me.khanamir.lifeos.reels.ReelService"), 0); true
    } catch (_: Exception) { false }
    /** Is the counter switched on in Android's accessibility settings? */
    fun enabled(ctx: Context): Boolean {
        val on = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return on.split(':').any { it.startsWith(ctx.packageName + "/") && it.endsWith("ReelService") }
    }
    /** How tired the brain looks, 0 fresh … 1 worn out, against your daily limit. */
    fun tiredness(count: Int, limit: Int) = (count.toFloat() / (limit * 2).coerceAtLeast(1)).coerceIn(0f, 1f)
    fun mood(count: Int, limit: Int) = when { count < limit / 2 -> "Fresh"; count < limit -> "Getting foggy"; count < limit * 2 -> "Tired"; else -> "Fried" }
}

/**
 * The reel brain, drawn by LIFE.OS (an original character, no image file): a pink brain with a face that wilts as you
 * scroll. Fresh: bright eyes and a smile. Foggy: half-shut eyes. Tired: droopy lids, eye bags, flat mouth, paler.
 * Fried: heavy bags, a frown, a sweat drop, wobbling. [tired] 0..1, [t] seconds.
 */
object BrainArt {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, tired: Float, t: Float) {
        val wob = if (tired > 0.75f) sin(t * 9f) * r * 0.03f else sin(t * 2f) * r * 0.015f
        val x = cx + wob; val y = cy
        val pink = mix(0xFFF7A9C0.toInt(), 0xFFC9B3BD.toInt(), tired); val deep = mix(0xFFE57EA0.toInt(), 0xFFA48E98.toInt(), tired)
        // Brain body: lobes around a centre
        p.style = Paint.Style.FILL; p.color = pink
        val lobes = arrayOf(floatArrayOf(-0.45f, -0.2f, 0.55f), floatArrayOf(0.45f, -0.2f, 0.55f), floatArrayOf(-0.1f, -0.5f, 0.5f), floatArrayOf(0.25f, -0.45f, 0.45f), floatArrayOf(-0.5f, 0.25f, 0.45f), floatArrayOf(0.5f, 0.25f, 0.45f), floatArrayOf(0f, 0.2f, 0.65f))
        for (l in lobes) c.drawCircle(x + l[0] * r, y + l[1] * r, l[2] * r, p)
        // Folds
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.06f; p.strokeCap = Paint.Cap.ROUND; p.color = deep
        path.reset(); path.moveTo(x, y - r * 0.85f); path.quadTo(x - r * 0.1f, y - r * 0.4f, x + r * 0.05f, y - r * 0.15f); c.drawPath(path, p)
        path.reset(); path.moveTo(x - r * 0.75f, y - r * 0.35f); path.quadTo(x - r * 0.5f, y - r * 0.55f, x - r * 0.3f, y - r * 0.45f); c.drawPath(path, p)
        path.reset(); path.moveTo(x + r * 0.75f, y - r * 0.35f); path.quadTo(x + r * 0.5f, y - r * 0.55f, x + r * 0.3f, y - r * 0.45f); c.drawPath(path, p)
        // Eyes
        val ex = r * 0.3f; val ey = y + r * 0.05f; val er = r * 0.17f
        p.style = Paint.Style.FILL
        for (s in intArrayOf(-1, 1)) {
            val cxx = x + s * ex
            if (tired > 0.4f) { p.color = mix(deep, 0xFF7A5F70.toInt(), tired); c.drawOval(cxx - er * 1.1f, ey + er * 0.4f, cxx + er * 1.1f, ey + er * 1.3f, p) }   // eye bags
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(cxx, ey, er, p)
            p.color = 0xFF3B2A33.toInt(); c.drawCircle(cxx, ey + er * 0.15f, er * 0.55f, p)
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(cxx + er * 0.2f, ey - er * 0.1f, er * 0.18f, p)
            // Eyelid closes further the more tired (blink every few seconds when fresh)
            val blink = tired < 0.3f && (t % 4f) < 0.12f
            val lid = if (blink) 1f else (tired * 0.75f).coerceIn(0f, 0.7f)
            if (lid > 0f) { p.color = pink; c.drawRect(cxx - er * 1.05f, ey - er * 1.05f, cxx + er * 1.05f, ey - er + er * 2 * lid, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.04f; p.color = deep; c.drawLine(cxx - er, ey - er + er * 2 * lid, cxx + er, ey - er + er * 2 * lid, p); p.style = Paint.Style.FILL }
        }
        // Mouth: smile → flat → frown
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.06f; p.color = 0xFF3B2A33.toInt()
        val curve = (0.5f - tired) * r * 0.25f
        path.reset(); path.moveTo(x - r * 0.16f, y + r * 0.42f); path.quadTo(x, y + r * 0.42f + curve, x + r * 0.16f, y + r * 0.42f); c.drawPath(path, p)
        p.style = Paint.Style.FILL
        if (tired > 0.75f) { p.color = 0xFF8FD0FF.toInt(); val dy = (t * 0.8f % 1f) * r * 0.3f; c.drawCircle(x + r * 0.68f, y - r * 0.1f + dy, r * 0.08f, p) }
        if (tired < 0.25f) { p.color = 0x55FF7A90; c.drawCircle(x - r * 0.5f, y + r * 0.3f, r * 0.1f, p); c.drawCircle(x + r * 0.5f, y + r * 0.3f, r * 0.1f, p) }
    }
    private fun mix(a: Int, b: Int, f: Float): Int { val k = f.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * k).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0) }
}
