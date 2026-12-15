package me.khanamir.lifeos.buddy

import android.content.Context
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable

/**
 * Pompom's rendered clips (res/raw/pompom_*.webp): transparent animated WebP made from the character's own
 * 3D animations. Every clip shares one frame: 480 × 560, feet on the line at y = 540, the same body size.
 * Loops repeat; one-shots play once. Decoded on demand, a few kept at a time.
 */
class PompomClips(private val ctx: Context) {
    companion object {
        const val W = 480f; const val H = 560f; const val BASE = 540f
        /** Standing height of the character in clip pixels (feet to ear tips). */
        const val STAND_H = 380f
        /** The held still is the top of a jump: its feet are this far up the frame. */
        const val HELD_BOTTOM = 453f
        val LOOPS = setOf("stand", "sit", "walk", "run", "sleep")
        /** How long each one-shot plays (ms), from the clips themselves. */
        val LENGTH = mapOf("dance" to 7250L, "jump" to 3250L, "giggle" to 4580L, "wave" to 5000L, "curious" to 6500L, "roll" to 4000L)
    }

    private val cache = LinkedHashMap<String, Drawable>(8, 0.75f, true)
    private var playing: String? = null
    var ok = true; private set

    private fun load(name: String): Drawable? {
        cache[name]?.let { return it }
        val id = ctx.resources.getIdentifier("pompom_$name", "raw", ctx.packageName)
        if (id == 0) { ok = false; return null }
        return try {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ctx.resources, id))
            if (d is AnimatedImageDrawable) d.repeatCount = if (name in LOOPS) AnimatedImageDrawable.REPEAT_INFINITE else 0
            cache[name] = d
            // Keep memory small: drop the least recently used beyond five.
            while (cache.size > 5) { val k = cache.keys.first(); if (k == playing) break; (cache.remove(k) as? AnimatedImageDrawable)?.stop() }
            d
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("pompom clip $name", e); ok = false; null }
    }

    fun preload(vararg names: String) { names.forEach { load(it) } }

    /** Draws clip [name] with its feet at (x, feetY), [px] screen pixels per clip pixel; restarts it when it changes. */
    fun draw(c: Canvas, name: String, x: Float, feetY: Float, px: Float, mirror: Boolean, restart: Boolean) {
        val d = load(name) ?: return
        if (name != playing || restart) {
            (cache[playing ?: ""] as? AnimatedImageDrawable)?.stop()
            playing = name
            (d as? AnimatedImageDrawable)?.let { it.stop(); it.start() }
        }
        val base = if (name == "held") HELD_BOTTOM else BASE
        val w = W * px; val h = H * px
        val l = x - w / 2; val t = feetY - base * px
        d.setBounds(l.toInt(), t.toInt(), (l + w).toInt(), (t + h).toInt())
        if (mirror) { c.save(); c.scale(-1f, 1f, x, feetY); d.draw(c); c.restore() } else d.draw(c)
    }

    fun stop() { (cache[playing ?: ""] as? AnimatedImageDrawable)?.stop(); playing = null }
}
