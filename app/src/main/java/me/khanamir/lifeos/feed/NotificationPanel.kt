package me.khanamir.lifeos.feed

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.abs

/**
 * Lights through CameraManager: needs no permission. Every light the phone exposes is found, including ones on
 * cameras the phone keeps out of the usual list (some makers put a second light there). Each can be switched on
 * by itself, and on Android 13+ dimmed where the phone supports brightness levels. The colour of a vivo Aura ring
 * light isn't part of Android: only vivo's camera app can change it.
 */
object Torch {
    class Light(val id: String, val facing: Int?, val maxLevel: Int, val defaultLevel: Int, val hidden: Boolean) {
        var on = false
        var level = 0
        val dimmable get() = maxLevel > 1
    }
    @Volatile var lights: List<Light> = emptyList(); private set
    private val listeners = mutableSetOf<(Boolean) -> Unit>()
    private var registered = false
    private val main = Handler(Looper.getMainLooper())

    fun init(ctx: Context) {
        if (registered) return
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return
        val app = ctx.applicationContext
        val listed = try { cm.cameraIdList.toList() } catch (e: Exception) { emptyList() }
        lights = listed.mapNotNull { light(cm, it, false) }.sortedBy { if (it.facing == CameraCharacteristics.LENS_FACING_BACK) 0 else 1 }
        lights.forEach { it.level = saved(app, it) }
        try {
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cid: String, enabled: Boolean) { find(cid)?.let { it.on = enabled; tell() } }
                override fun onTorchStrengthLevelChanged(cid: String, level: Int) { find(cid)?.let { it.level = level; tell() } }
            }, main); registered = true
        } catch (_: Exception) {}
        // Look for lights on hidden cameras, once, off the main thread (each look is quick; missing ids just fail).
        Thread({
            // A hidden id that is just one lens of a listed camera shares that camera's flash: not a second light.
            val lenses = listed.flatMap { id -> try { cm.getCameraCharacteristics(id).physicalCameraIds } catch (e: Throwable) { emptySet() } }.toSet()
            val more = (0..31).map { it.toString() }.filter { it !in listed && it !in lenses }.mapNotNull { light(cm, it, true) }
            if (more.isNotEmpty()) main.post { more.forEach { it.level = saved(app, it) }; lights = lights + more; tell() }
        }, "lifeos-lights").apply { isDaemon = true }.start()
    }
    private fun light(cm: CameraManager, id: String, hidden: Boolean): Light? = try {
        val c = cm.getCameraCharacteristics(id)
        if (c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) != true) null else {
            val max = if (Build.VERSION.SDK_INT >= 33) c.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1 else 1
            val def = if (Build.VERSION.SDK_INT >= 33) c.get(CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) ?: max else 1
            Light(id, c.get(CameraCharacteristics.LENS_FACING), max, def.coerceIn(1, max.coerceAtLeast(1)), hidden)
        }
    } catch (e: Throwable) { null }
    private fun find(id: String) = lights.firstOrNull { it.id == id }
    private fun tell() { val o = isOn; listeners.toList().forEach { it(o) } }
    private fun saved(ctx: Context, l: Light) = Prefs.get(ctx).sp.getInt("torchLevel_" + l.id, l.defaultLevel).coerceIn(1, l.maxLevel.coerceAtLeast(1))

    /** A name for each light: the flashlight, the front light, then any others. */
    fun name(l: Light): String {
        val backs = lights.filter { it.facing == CameraCharacteristics.LENS_FACING_BACK }
        return when {
            l === lights.firstOrNull() -> "Flashlight"
            l.facing == CameraCharacteristics.LENS_FACING_FRONT -> "Front light"
            l.facing == CameraCharacteristics.LENS_FACING_BACK && backs.size > 1 -> "Back light ${backs.indexOf(l) + 1}"
            else -> "Light ${lights.indexOf(l) + 1}"
        }
    }

    val available get() = lights.isNotEmpty()
    val isOn get() = lights.any { it.on }
    /** The quick toggle: turns everything off if any light is on, otherwise the main flashlight. */
    fun toggle(ctx: Context) { init(ctx); if (isOn) lights.filter { it.on }.forEach { set(ctx, it, false) } else lights.firstOrNull()?.let { set(ctx, it, true) } }
    fun set(ctx: Context, l: Light, on: Boolean) {
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return
        try {
            if (on && l.dimmable && Build.VERSION.SDK_INT >= 33) cm.turnOnTorchWithStrengthLevel(l.id, l.level.coerceIn(1, l.maxLevel))
            else cm.setTorchMode(l.id, on)
            if (l.hidden) { l.on = on; tell() }   // hidden cameras may not report their light's state, so note it here
        } catch (e: Exception) { if (on) try { cm.setTorchMode(l.id, true); if (l.hidden) { l.on = true; tell() } } catch (_: Exception) {} }
    }
    /** Brightness 1..maxLevel; remembered for next time. Turns the light on if it's off. */
    fun setLevel(ctx: Context, l: Light, level: Int) {
        l.level = level.coerceIn(1, l.maxLevel.coerceAtLeast(1))
        Prefs.get(ctx).sp.edit().putInt("torchLevel_" + l.id, l.level).apply()
        if (Build.VERSION.SDK_INT >= 33 && l.dimmable) try { ctx.getSystemService(CameraManager::class.java)?.turnOnTorchWithStrengthLevel(l.id, l.level) } catch (_: Exception) {}
    }
    fun listen(l: (Boolean) -> Unit) { listeners.add(l) }
    fun unlisten(l: (Boolean) -> Unit) { listeners.remove(l) }

    /**
     * What the phone says about its lights, for the "Light details" sheet: each light, its brightness range, and
     * any maker-specific camera settings whose names mention a flash, ring or colour light (on vivo these would
     * be how the Aura light is reached, if it's reachable at all).
     */
    fun details(ctx: Context): String {
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return "No camera service"
        val sb = StringBuilder("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n")
        val rx = Regex("aura|ring|flash|torch|light|led|colou?r.?temp|cct|fill", RegexOption.IGNORE_CASE)
        val listed = try { cm.cameraIdList.toList() } catch (e: Exception) { emptyList() }
        for (id in (listed + (0..31).map { it.toString() }).distinct()) {
            val c = try { cm.getCameraCharacteristics(id) } catch (e: Throwable) { continue }
            val facing = when (c.get(CameraCharacteristics.LENS_FACING)) { CameraCharacteristics.LENS_FACING_BACK -> "back"; CameraCharacteristics.LENS_FACING_FRONT -> "front"; else -> "other" }
            val flash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val max = if (Build.VERSION.SDK_INT >= 33) c.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1 else 1
            sb.append("\nCamera $id ($facing${if (id !in listed) ", hidden" else ""}): " + if (flash) "light, brightness levels $max" else "no light")
            val keys = (c.keys.map { it.name } + c.availableCaptureRequestKeys.map { "request: " + it.name }).filter { rx.containsMatchIn(it) && !it.startsWith("android.") && !it.startsWith("request: android.") }
            keys.take(30).forEach { sb.append("\n  · ").append(it) }
        }
        return sb.toString()
    }
}

/** Media card for the active session. Needs notification access. */
private fun blend(a: Int, b: Int, t: Float): Int {
    fun ch(s: Int) = (((a shr s) and 255) * (1 - t) + ((b shr s) and 255) * t).toInt() shl s
    return (a.toLong() and 0xFF000000L).toInt() or ch(16) or ch(8) or ch(0)
}

class MediaCard(ctx: Context, private val onWallpaper: Boolean = false) : View(ctx) {
    private var controller: MediaController? = null
    private val msm = ctx.getSystemService(MediaSessionManager::class.java)
    private val p = Theme.p
    private val tp = Theme.text(p.text1, 15f, Type.semibold)
    private val ap = Theme.text(p.text2, 13f)
    private val btns = listOf(RectF(), RectF(), RectF())
    private val cb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = invalidate()
        override fun onMetadataChanged(metadata: MediaMetadata?) = invalidate()
    }
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }
    var onVisibility: ((Boolean) -> Unit)? = null

    init { isClickable = true; visibility = GONE }

    fun attach() {
        if (!SignalService.isEnabled(context)) { setShown(false); return }
        try {
            val comp = SignalService.component(context)
            msm?.addOnActiveSessionsChangedListener(sessions, comp)
            pick(msm?.getActiveSessions(comp))
        } catch (e: Exception) { setShown(false) }
    }
    fun detach() { try { msm?.removeOnActiveSessionsChangedListener(sessions) } catch (_: Exception) {}; controller?.unregisterCallback(cb); controller = null }

    private fun setShown(v: Boolean) { visibility = if (v) VISIBLE else GONE; onVisibility?.invoke(v) }

    private fun pick(list: List<MediaController>?) {
        controller?.unregisterCallback(cb)
        controller = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        controller?.registerCallback(cb, Handler(Looper.getMainLooper()))
        setShown(controller?.metadata != null); invalidate()
    }

    override fun onDraw(c: Canvas) {
        val mc = controller ?: return
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val md = mc.metadata
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        // Card takes a little of the artwork's colour, as Android's media player does.
        if (art !== tintFor) { tintFor = art; tint = try { art?.let { Bitmap.createScaledBitmap(it, 1, 1, true).getPixel(0, 0) } } catch (e: Exception) { null } }
        val base = if (onWallpaper) Theme.withAlpha(p.surface, 0.85f) else p.surface2
        c.drawRoundRect(r, Theme.r(24f), Theme.r(24f), Theme.fill(tint?.let { if (onWallpaper) base else blend(base, it, 0.28f) } ?: base))
        var x = Theme.dp(16)
        val artS = height - Theme.dp(24)
        if (art != null) {
            c.save()
            val ar = RectF(x, Theme.dp(12), x + artS, Theme.dp(12) + artS)
            val path = android.graphics.Path().apply { addRoundRect(ar, Theme.r(12f), Theme.r(12f), android.graphics.Path.Direction.CW) }
            c.clipPath(path); c.drawBitmap(art, null, ar, Paint(Paint.FILTER_BITMAP_FLAG)); c.restore()
            x += artS + Theme.dp(14)
        }
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Playing"
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: AppRepository.get(context).findByPackage(mc.packageName)?.label ?: ""
        val playing = mc.playbackState?.state == PlaybackState.STATE_PLAYING
        val bw = Theme.dp(40)
        for (i in 0..2) { val bx = width - Theme.dp(8) - (3 - i) * bw; btns[i].set(bx, height / 2f - bw / 2, bx + bw, height / 2f + bw / 2) }
        Glyphs.draw(c, Glyphs.PREV, btns[0].centerX(), btns[0].centerY(), Theme.dp(18), p.text2)
        c.drawCircle(btns[1].centerX(), btns[1].centerY(), Theme.dp(20), Theme.fill(p.accent))
        Glyphs.draw(c, if (playing) Glyphs.PAUSE else Glyphs.PLAY, btns[1].centerX(), btns[1].centerY(), Theme.dp(18), p.onAccent)
        Glyphs.draw(c, Glyphs.NEXT, btns[2].centerX(), btns[2].centerY(), Theme.dp(18), p.text2)
        val maxW = btns[0].left - x - Theme.dp(8)
        fun fit(t: String, pt: Paint): String { var s = t; while (pt.measureText(s) > maxW && s.length > 2) s = s.dropLast(2) + "…"; return s }
        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val hasBar = dur > 0 && height >= Theme.dp(96)
        val ty = if (hasBar) height / 2f - Theme.dp(8) else height / 2f
        c.drawText(fit(title, tp), x, ty - Theme.dp(3), tp)
        c.drawText(fit(artist, ap), x, ty + Theme.dp(17), ap)
        if (hasBar) {
            val st = mc.playbackState
            var pos = st?.position ?: 0L
            if (playing && st != null) pos += ((android.os.SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
            val fr = (pos.toFloat() / dur).coerceIn(0f, 1f)
            val y = ty + Theme.dp(32); val x2 = btns[0].left - Theme.dp(8)
            c.drawRoundRect(x, y - Theme.dp(1.5f), x2, y + Theme.dp(1.5f), Theme.dp(2), Theme.dp(2), Theme.fill(Theme.withAlpha(p.text1, 0.18f)))
            c.drawRoundRect(x, y - Theme.dp(1.5f), x + (x2 - x) * fr, y + Theme.dp(1.5f), Theme.dp(2), Theme.dp(2), Theme.fill(p.text1))
            if (playing) postInvalidateDelayed(1000)
        }
    }
    private var tintFor: Bitmap? = null
    private var tint: Int? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val t = controller?.transportControls ?: return true
            val playing = controller?.playbackState?.state == PlaybackState.STATE_PLAYING
            when {
                btns[0].contains(e.x, e.y) -> t.skipToPrevious()
                btns[1].contains(e.x, e.y) -> if (playing) t.pause() else t.play()
                btns[2].contains(e.x, e.y) -> t.skipToNext()
                else -> controller?.sessionActivity?.let { try { it.send() } catch (_: Exception) {} }
            }
        }
        return true
    }
}

