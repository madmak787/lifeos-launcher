package me.khanamir.lifeos.feed

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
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
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.abs

/** Torch through CameraManager: needs no permission. */
object Torch {
    private var on = false
    private var id: String? = null
    private val listeners = mutableSetOf<(Boolean) -> Unit>()
    private var registered = false
    fun init(ctx: Context) {
        if (registered) return
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return
        id = try { cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } } catch (e: Exception) { null }
        try {
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cid: String, enabled: Boolean) { if (cid == id) { on = enabled; listeners.toList().forEach { it(enabled) } } }
            }, Handler(Looper.getMainLooper())); registered = true
        } catch (_: Exception) {}
    }
    val available get() = id != null
    val isOn get() = on
    fun toggle(ctx: Context) { init(ctx); val i = id ?: return; try { ctx.getSystemService(CameraManager::class.java)?.setTorchMode(i, !on) } catch (_: Exception) {} }
    fun listen(l: (Boolean) -> Unit) { listeners.add(l) }
    fun unlisten(l: (Boolean) -> Unit) { listeners.remove(l) }
}

/** Media card for the active session. Needs notification access. */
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
        c.drawRoundRect(r, Theme.r(24f), Theme.r(24f), Theme.fill(if (onWallpaper) Theme.withAlpha(p.surface, 0.85f) else p.surface2))
        val md = mc.metadata
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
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
        c.drawText(fit(title, tp), x, height / 2f - Theme.dp(3), tp)
        c.drawText(fit(artist, ap), x, height / 2f + Theme.dp(17), ap)
    }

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

