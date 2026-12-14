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

/** The launcher's notification panel: quick tiles, media, notifications grouped by app, swipe to dismiss. */
class NotificationPanel(ctx: Context, private val startSafely: (Intent) -> Unit, private val runAction: (Int) -> Unit) : FrameLayout(ctx) {
    var isOpen = false; private set
    private val p = Theme.p
    private val repo = AppRepository.get(ctx)
    private val list = LinearLayout(ctx)
    private val tiles = LinearLayout(ctx)
    private val media = MediaCard(ctx)
    private val access = LinearLayout(ctx)
    private val countView = TextView(ctx)
    private val listener: () -> Unit = { if (isOpen) rebuild() }
    private val torchL: (Boolean) -> Unit = { if (isOpen) buildTiles() }

    init {
        setBackgroundColor(Theme.withAlpha(p.bg, 0.97f))
        isClickable = true; visibility = GONE
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(ctx).apply { Theme.style(this, p.text1, 28f, Type.semibold); text = "Notifications" })
        Theme.style(countView, p.text3, 15f); countView.setPadding(Theme.dpi(10), Theme.dpi(6), 0, 0)
        head.addView(countView, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(GlyphButton(ctx, Glyphs.BELL).apply { contentDescription = "System shade"; setOnClickListener { close(); runAction(4) } })
        head.addView(GlyphButton(ctx, Glyphs.CLOSE).apply { contentDescription = "Close"; setOnClickListener { close() } })
        col.addView(head, LinearLayout.LayoutParams(-1, Theme.dpi(64)))
        tiles.orientation = LinearLayout.VERTICAL
        col.addView(tiles, LinearLayout.LayoutParams(-1, -2))
        col.addView(media, LinearLayout.LayoutParams(-1, Theme.dpi(88)).apply { topMargin = Theme.dpi(12) })

        access.orientation = LinearLayout.VERTICAL
        access.background = roundBg(p.surface, 24f)
        access.setPadding(Theme.dpi(20), Theme.dpi(18), Theme.dpi(20), Theme.dpi(18))
        access.addView(TextView(ctx).apply { Theme.style(this, p.text1, 16f, Type.medium); text = "Turn on notification access" })
        access.addView(TextView(ctx).apply {
            Theme.style(this, p.text2, 14f); setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(8), 0, Theme.dpi(14))
            text = "To show notifications here, counts on icons, previews in the list home and media controls. They stay in memory on this phone; LIFE.OS has no internet permission."
        })
        access.addView(TextView(ctx).apply {
            Theme.style(this, p.onAccent, 15f, Type.medium); text = "Open settings"; gravity = Gravity.CENTER
            background = roundBg(p.accent, 22f); setPadding(Theme.dpi(20), 0, Theme.dpi(20), 0)
            setOnClickListener { openAccess() }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(44)))
        col.addView(access, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(16) })

        list.orientation = LinearLayout.VERTICAL
        val sc = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(list) }
        col.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = Theme.dpi(8) })
        val clear = TextView(ctx).apply {
            Theme.style(this, p.text1, 15f, Type.medium); text = "Clear all"; gravity = Gravity.CENTER
            background = roundBg(p.surface2, 22f); setOnClickListener { SignalService.dismissAll() }
        }
        col.addView(clear, LinearLayout.LayoutParams(Theme.dpi(140), Theme.dpi(44)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = Theme.dpi(8); bottomMargin = Theme.dpi(12) })
        addView(col, LayoutParams(-1, -1))
    }

    private fun openAccess() {
        val i = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, SignalService.component(context).flattenToString())
        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        startSafely(i)
    }

    fun open() {
        isOpen = true
        SignalService.addListener(listener); Torch.listen(torchL); Torch.init(context)
        buildTiles(); rebuild(); media.attach()
        visibility = VISIBLE; alpha = 0f; translationY = -Theme.dp(32)
        animate().alpha(1f).translationY(0f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        SignalService.removeListener(listener); Torch.unlisten(torchL); media.detach()
        animate().alpha(0f).translationY(-Theme.dp(24)).setDuration(Theme.FAST).setInterpolator(Theme.EASE).withEndAction { visibility = GONE }.start()
    }

    private fun buildTiles() {
        tiles.removeAllViews()
        val defs = listOf(
            Triple(Glyphs.TORCH, "Torch") { Torch.toggle(context) },
            Triple(Glyphs.WIFI, "Internet") { startSafely(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) },
            Triple(Glyphs.BLUETOOTH, "Bluetooth") { startSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
            Triple(Glyphs.VOLUME, "Volume") { startSafely(Intent(Settings.Panel.ACTION_VOLUME)) },
            Triple(Glyphs.MOON, "Do not disturb") { startSafely(Intent("android.settings.ZEN_MODE_SETTINGS")) },
            Triple(Glyphs.DISPLAY, "Display") { startSafely(Intent(Settings.ACTION_DISPLAY_SETTINGS)) },
            Triple(Glyphs.CLOCK, "Standby") { close(); runAction(6) },
            Triple(Glyphs.GEAR, "Settings") { startSafely(Intent(Settings.ACTION_SETTINGS)) }
        )
        defs.chunked(4).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { (g, label, act) ->
                val on = g == Glyphs.TORCH && Torch.isOn
                val t = Tile(context, g, label, on); t.setOnClickListener { act() }
                if (g == Glyphs.TORCH && !Torch.available) t.alpha = 0.4f
                row.addView(t, LinearLayout.LayoutParams(0, Theme.dpi(84), 1f))
            }
            tiles.addView(row)
        }
    }

    private fun rebuild() {
        val enabled = SignalService.isEnabled(context)
        access.visibility = if (enabled) GONE else VISIBLE
        val sigs = SignalService.signals
        countView.text = if (enabled && sigs.isNotEmpty()) "${sigs.size}" else ""
        list.removeAllViews()
        if (enabled && sigs.isEmpty()) list.addView(TextView(context).apply {
            Theme.style(this, p.text3, 15f); text = "No notifications"; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(40), 0, 0)
        })
        val groups = sigs.groupBy { it.pkg }.entries.sortedByDescending { e -> e.value.maxOf { it.time } }
        for ((pkg, items) in groups) {
            val e = repo.findByPackage(pkg)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(16), 0, Theme.dpi(8)) }
            if (e != null) head.addView(android.widget.ImageView(context).apply { setImageBitmap(repo.icon(e, Theme.dpi(20))) }, LinearLayout.LayoutParams(Theme.dpi(20), Theme.dpi(20)).apply { rightMargin = Theme.dpi(8) })
            head.addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = e?.label ?: pkg })
            list.addView(head)
            items.take(8).forEach { s -> list.addView(SignalRow(context, s, { open(s) }, { SignalService.dismiss(s) }), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(6) }) }
        }
    }

    private fun open(s: Signal) {
        val pi = s.intent
        try {
            if (pi != null) {
                if (Build.VERSION.SDK_INT >= 34) {
                    val o = ActivityOptions.makeBasic()
                    @Suppress("DEPRECATION") o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    pi.send(context, 0, null, null, null, null, o.toBundle())
                } else pi.send()
                if (s.autoCancel) SignalService.dismiss(s)
            } else repo.findByPackage(s.pkg)?.let { repo.launch(it) }
        } catch (e: Exception) { repo.findByPackage(s.pkg)?.let { repo.launch(it) } }
        close()
    }

    private class Tile(ctx: Context, val glyph: String, val label: String, val on: Boolean) : View(ctx) {
        private val p = Theme.p
        private val lp = Theme.text(p.text2, 12f).apply { textAlign = Paint.Align.CENTER }
        init { isClickable = true; contentDescription = label }
        override fun onDraw(c: Canvas) {
            val s = Theme.dp(52); val r = RectF((width - s) / 2f, Theme.dp(4), (width + s) / 2f, Theme.dp(4) + s)
            c.drawRoundRect(r, Theme.r(18f), Theme.r(18f), Theme.fill(if (on) p.accent else if (isPressed) p.surface3 else p.surface2))
            Glyphs.draw(c, glyph, r.centerX(), r.centerY(), Theme.dp(22), if (on) p.onAccent else p.text1)
            var t = label; while (lp.measureText(t) > width - Theme.dp(4) && t.length > 3) t = t.dropLast(2) + "…"
            c.drawText(t, width / 2f, r.bottom + Theme.dp(18), lp)
        }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }

    /** Notification row. Swipe sideways to dismiss, tap to open. */
    private class SignalRow(ctx: Context, val s: Signal, val onOpen: () -> Unit, val onDismiss: () -> Unit) : View(ctx) {
        private val p = Theme.p
        private val tp = Theme.text(p.text1, 15f, Type.medium)
        private val bp = Theme.text(p.text2, 14f)
        private val tm = Theme.text(p.text3, 12f, tabular = true).apply { textAlign = Paint.Align.RIGHT }
        private var downX = 0f; private var dx = 0f; private var swiping = false
        private var vt: VelocityTracker? = null
        init { isClickable = true }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Theme.dpi(if (s.text.isNotBlank()) 76 else 56))
        override fun onDraw(c: Canvas) {
            c.save(); c.translate(dx, 0f)
            val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
            c.drawRoundRect(r, Theme.r(20f), Theme.r(20f), Theme.fill(if (isPressed && !swiping) p.surface2 else p.surface))
            val time = DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
            val right = width - Theme.dp(16)
            c.drawText(time, right, Theme.dp(28), tm)
            fun fit(t: String, pt: Paint, w: Float): String { var x = t.replace('\n', ' '); while (pt.measureText(x) > w && x.length > 2) x = x.dropLast(2) + "…"; return x }
            c.drawText(fit(s.title, tp, right - Theme.dp(16) - tm.measureText(time) - Theme.dp(12)), Theme.dp(16), Theme.dp(28), tp)
            if (s.text.isNotBlank()) c.drawText(fit(s.text, bp, right - Theme.dp(16)), Theme.dp(16), Theme.dp(54), bp)
            c.restore()
            alpha = 1f - (abs(dx) / width.coerceAtLeast(1)).coerceAtMost(0.8f)
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (vt == null) vt = VelocityTracker.obtain(); vt?.addMovement(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; dx = 0f; swiping = false; isPressed = true; invalidate() }
                MotionEvent.ACTION_MOVE -> {
                    if (!swiping && abs(e.x - downX) > Theme.dp(12) && s.clearable) { swiping = true; isPressed = false; parent.requestDisallowInterceptTouchEvent(true) }
                    if (swiping) { dx = e.x - downX; invalidate() }
                }
                MotionEvent.ACTION_UP -> {
                    vt?.computeCurrentVelocity(1000); val v = vt?.xVelocity ?: 0f
                    if (swiping) {
                        if (abs(dx) > width * 0.35f || abs(v) > Theme.dp(1200)) {
                            animate().translationX(if (dx > 0) width.toFloat() else -width.toFloat()).alpha(0f).setDuration(Theme.FAST).withEndAction { onDismiss() }.start()
                        } else { dx = 0f; invalidate() }
                    } else if (isPressed) { isPressed = false; onOpen() }
                    vt?.recycle(); vt = null
                }
                MotionEvent.ACTION_CANCEL -> { dx = 0f; isPressed = false; swiping = false; invalidate(); vt?.recycle(); vt = null }
            }
            return true
        }
    }
}
