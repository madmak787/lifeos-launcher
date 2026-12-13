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
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.GlyphButton
import me.khanamir.lifeos.ui.Glyphs
import me.khanamir.lifeos.ui.Ui
import me.khanamir.lifeos.ui.panelBackground

/**
 * Signal feed: the launcher's own notification centre, quick tiles and media card.
 * Android does not allow replacing the system shade; this panel is opened from the home screen.
 */
class FeedView(ctx: Context, private val startSafely: (Intent) -> Unit, private val expandShade: () -> Unit) : FrameLayout(ctx) {
    private val reveal = me.khanamir.lifeos.home.ScanReveal(this)
    override fun dispatchDraw(c: android.graphics.Canvas) {
        val sc = reveal.before(c)
        super.dispatchDraw(c)
        reveal.after(c, sc)
    }

    var isOpen = false
        private set
    private val repo = AppRepository.get(ctx)
    private val countView = TextView(ctx)
    private val list = ListView(ctx)
    private val tiles = LinearLayout(ctx)
    private val media = MediaCard(ctx)
    private val accessCard = LinearLayout(ctx)
    private var rows: List<Any> = emptyList() // String header (package) or Signal
    private val listener: () -> Unit = { if (isOpen) rebuild() }
    private var torchOn = false
    private var torchId: String? = null
    private val cam = ctx.getSystemService(CameraManager::class.java)!!
    private val torchCb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) { if (id == torchId) { torchOn = enabled; buildTiles() } }
    }

    init {
        setBackgroundColor(0xF2030709.toInt())
        isClickable = true
        visibility = GONE
        setPadding(Ui.dpi(24), Ui.dpi(16), Ui.dpi(24), 0)
        torchId = try {
            cam.cameraIdList.firstOrNull { cam.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        } catch (e: Exception) { null }

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = TextView(ctx); Ui.style(t, Ui.T1, 22f, Fonts.ui); t.text = "Signals"
        Ui.style(countView, Ui.T3, 13f, Fonts.mono); countView.setPadding(Ui.dpi(10), Ui.dpi(4), 0, 0)
        val clear = TextView(ctx).apply {
            Ui.style(this, Ui.T2, 14f); text = "Clear all"; setPadding(Ui.dpi(12), Ui.dpi(12), Ui.dpi(12), Ui.dpi(12))
            setOnClickListener { SignalService.dismissAll() }
        }
        val shade = GlyphButton(ctx, Glyphs.BELL).apply { contentDescription = "System shade"; setOnClickListener { close(); expandShade() } }
        val close = GlyphButton(ctx, Glyphs.CLOSE).apply { setOnClickListener { close() } }
        head.addView(t); head.addView(countView, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(clear); head.addView(shade); head.addView(close)
        col.addView(head, LinearLayout.LayoutParams(-1, Ui.dpi(56)))

        tiles.orientation = LinearLayout.VERTICAL
        col.addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dpi(8) })
        col.addView(media, LinearLayout.LayoutParams(-1, Ui.dpi(88)).apply { topMargin = Ui.dpi(16) })

        accessCard.orientation = LinearLayout.VERTICAL
        accessCard.background = panelBackground()
        accessCard.setPadding(Ui.dpi(16), Ui.dpi(16), Ui.dpi(16), Ui.dpi(16))
        val at = TextView(ctx); Ui.style(at, Ui.T1, 15f); at.text = "Notification access is off"
        val ad = TextView(ctx); Ui.style(ad, Ui.T2, 13f); ad.setLineSpacing(Ui.dp(3), 1f)
        ad.text = "Turn it on to list notifications here, show counts on icons and control media. They stay in memory on this phone; LIFE.OS has no internet permission."
        ad.setPadding(0, Ui.dpi(8), 0, Ui.dpi(12))
        val ab = TextView(ctx).apply {
            Ui.style(this, Ui.BG, 14f, Fonts.uiMedium); text = "Open notification access"; gravity = Gravity.CENTER
            background = panelBackground(Ui.T1, 10f, Ui.T1); setPadding(Ui.dpi(16), 0, Ui.dpi(16), 0)
            setOnClickListener { openAccessSettings() }
        }
        accessCard.addView(at); accessCard.addView(ad); accessCard.addView(ab, LinearLayout.LayoutParams(-2, Ui.dpi(44)))
        col.addView(accessCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dpi(16) })

        list.divider = null
        list.selector = android.graphics.drawable.ColorDrawable(0)
        list.isVerticalScrollBarEnabled = false
        list.overScrollMode = OVER_SCROLL_NEVER
        col.addView(list, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = Ui.dpi(8) })
        addView(col, LayoutParams(-1, -1))
    }

    private fun openAccessSettings() {
        val i = if (Build.VERSION.SDK_INT >= 30)
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, SignalService.component(context).flattenToString())
        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        try { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { startSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    fun open() {
        isOpen = true
        SignalService.addListener(listener)
        try { cam.registerTorchCallback(torchCb, Handler(Looper.getMainLooper())) } catch (_: Exception) {}
        buildTiles(); rebuild(); media.attach()
        visibility = VISIBLE
        alpha = 1f; translationY = 0f
        reveal.start()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        SignalService.removeListener(listener)
        try { cam.unregisterTorchCallback(torchCb) } catch (_: Exception) {}
        media.detach()
        animate().alpha(0f).translationY(-Ui.dp(16)).setDuration(Ui.FAST).setInterpolator(Ui.EASE).withEndAction { visibility = GONE }.start()
    }

    private fun buildTiles() {
        tiles.removeAllViews()
        val defs = listOf(
            Triple(Glyphs.TORCH, "Torch") { toggleTorch() },
            Triple(Glyphs.GLOBE, "Internet") { panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) },
            Triple(Glyphs.VOLUME, "Volume") { panel(Settings.Panel.ACTION_VOLUME) },
            Triple(Glyphs.WIFI, "Wi-Fi") { panel(Settings.Panel.ACTION_WIFI) },
            Triple(Glyphs.BLUETOOTH, "Bluetooth") { startSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
            Triple(Glyphs.MOON, "Do not disturb") { startSafely(Intent("android.settings.ZEN_MODE_SETTINGS")) },
            Triple(Glyphs.BATTERY, "Battery") { startSafely(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) },
            Triple(Glyphs.DISPLAY, "Display") { startSafely(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
        )
        defs.chunked(4).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { (g, label, act) ->
                val tile = Tile(context, g, label, g == Glyphs.TORCH && torchOn)
                tile.setOnClickListener { act() }
                if (g == Glyphs.TORCH && torchId == null) tile.alpha = 0.4f
                row.addView(tile, LinearLayout.LayoutParams(0, Ui.dpi(72), 1f))
            }
            tiles.addView(row)
        }
    }

    private fun panel(action: String) = startSafely(Intent(action))

    private fun toggleTorch() {
        val id = torchId ?: return
        try { cam.setTorchMode(id, !torchOn) } catch (_: Exception) {}
    }

    private fun rebuild() {
        val enabled = SignalService.isEnabled(context)
        accessCard.visibility = if (enabled) GONE else VISIBLE
        val sigs = SignalService.signals
        countView.text = if (enabled) "${sigs.size}" else ""
        val grouped = sigs.groupBy { it.pkg }.entries.sortedByDescending { e -> e.value.maxOf { it.time } }
        val out = ArrayList<Any>()
        for ((pkg, list) in grouped) { out.add(pkg); out.addAll(list.take(6)) }
        rows = out
        if (list.adapter == null) list.adapter = adapter else adapter.notifyDataSetChanged()
    }

    private fun openSignal(s: Signal) {
        val pi = s.intent
        if (pi != null) {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    val o = ActivityOptions.makeBasic()
                    @Suppress("DEPRECATION")
                    o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    pi.send(context, 0, null, null, null, null, o.toBundle())
                } else pi.send()
                if (s.autoCancel) SignalService.dismiss(s)
            } catch (e: Exception) { launchPkg(s.pkg) }
        } else launchPkg(s.pkg)
        close()
    }

    private fun launchPkg(pkg: String) { repo.findByPackage(pkg)?.let { repo.launch(it) } }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(p: Int) = rows[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(p: Int) = if (rows[p] is String) 0 else 1
        override fun getView(p: Int, convert: View?, parent: ViewGroup): View {
            val r = rows[p]
            if (r is String) {
                val tv = convert as? TextView ?: TextView(context).apply { Ui.style(this, Ui.T3, 12f, Fonts.mono); setPadding(0, Ui.dpi(16), 0, Ui.dpi(6)) }
                tv.text = repo.findByPackage(r)?.label ?: r
                return tv
            }
            val s = r as Signal
            val v = convert as? SignalRow ?: SignalRow(context)
            v.bind(s, { openSignal(s) }, { SignalService.dismiss(s) })
            return v
        }
    }

    private class Tile(ctx: Context, val glyph: String, val label: String, val on: Boolean) : View(ctx) {
        private val lp = Ui.text(Ui.T2, 11f).apply { textAlign = Paint.Align.CENTER }
        init { isClickable = true; contentDescription = label }
        override fun onDraw(c: Canvas) {
            val box = Ui.dp(44)
            val r = RectF((width - box) / 2f, Ui.dp(2), (width + box) / 2f, Ui.dp(2) + box)
            Ui.panel(c, r, Ui.dp(10), if (on) Ui.S3 else Ui.S1, Ui.HAIR_STRONG)
            if (on) Ui.brackets(c, r, Ui.accent, 6f)
            Glyphs.draw(c, glyph, r.centerX(), r.centerY(), Ui.dp(20), if (on) Ui.accent else Ui.T1)
            var t = label; while (lp.measureText(t) > width - Ui.dp(4) && t.length > 3) t = t.dropLast(2) + "…"
            c.drawText(t, width / 2f, r.bottom + Ui.dp(16), lp)
        }
        override fun setPressed(p: Boolean) { super.setPressed(p); animate().scaleX(if (p) 0.95f else 1f).scaleY(if (p) 0.95f else 1f).setDuration(Ui.FAST).setInterpolator(Ui.EASE).start() }
    }

    /** One notification: title, text, relative time, dismiss. */
    private class SignalRow(ctx: Context) : View(ctx) {
        private var s: Signal? = null
        private var onOpen: () -> Unit = {}
        private var onDismiss: () -> Unit = {}
        private val tp = Ui.text(Ui.T1, 15f, Fonts.uiMedium)
        private val bp = Ui.text(Ui.T2, 13f)
        private val timeP = Ui.text(Ui.T3, 11f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.RIGHT }
        private var downX = 0f
        init { isClickable = true; layoutParams = android.widget.AbsListView.LayoutParams(-1, Ui.dpi(72)) }
        fun bind(sig: Signal, open: () -> Unit, dismiss: () -> Unit) { s = sig; onOpen = open; onDismiss = dismiss; invalidate() }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) downX = e.x
            if (e.actionMasked == MotionEvent.ACTION_UP && isPressed) {
                if (s?.clearable == true && downX > width - Ui.dp(48)) onDismiss() else onOpen()
                isPressed = false; invalidate(); return true
            }
            val r = super.onTouchEvent(e); invalidate(); return r
        }
        override fun performClick(): Boolean { super.performClick(); return true }
        override fun onDraw(c: Canvas) {
            val sig = s ?: return
            val r = RectF(0f, Ui.dp(2), width.toFloat(), height - Ui.dp(2))
            Ui.panel(c, r, Ui.dp(12), if (isPressed) Ui.S2 else Ui.S1, Ui.HAIR)
            val right = width - Ui.dp(if (sig.clearable) 48 else 16)
            fun fit(t: String, p: Paint, w: Float): String { var x = t.replace('\n', ' '); while (p.measureText(x) > w && x.length > 2) x = x.dropLast(2) + "…"; return x }
            val time = DateUtils.getRelativeTimeSpanString(sig.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
            c.drawText(time, right, Ui.dp(28), timeP)
            c.drawText(fit(sig.title, tp, right - Ui.dp(16) - timeP.measureText(time) - Ui.dp(8)), Ui.dp(16), Ui.dp(28), tp)
            c.drawText(fit(sig.text, bp, right - Ui.dp(16)), Ui.dp(16), Ui.dp(50), bp)
            if (sig.clearable) Glyphs.draw(c, Glyphs.CLOSE, width - Ui.dp(24), height / 2f, Ui.dp(16), Ui.T3)
        }
    }

    /** Media card for the active session. Needs notification access. */
    private inner class MediaCard(ctx: Context) : View(ctx) {
        private var controller: MediaController? = null
        private val msm = ctx.getSystemService(MediaSessionManager::class.java)!!
        private val tp = Ui.text(Ui.T1, 15f, Fonts.uiMedium)
        private val ap = Ui.text(Ui.T2, 13f)
        private val btns = listOf(RectF(), RectF(), RectF())
        private val cb = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = invalidate()
            override fun onMetadataChanged(metadata: MediaMetadata?) = invalidate()
        }
        private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }

        init { isClickable = true; visibility = GONE }

        fun attach() {
            if (!SignalService.isEnabled(context)) { visibility = GONE; return }
            try {
                val comp = SignalService.component(context)
                msm.addOnActiveSessionsChangedListener(sessions, comp)
                pick(msm.getActiveSessions(comp))
            } catch (e: Exception) { visibility = GONE }
        }
        fun detach() {
            try { msm.removeOnActiveSessionsChangedListener(sessions) } catch (_: Exception) {}
            controller?.unregisterCallback(cb); controller = null
        }
        private fun pick(list: List<MediaController>?) {
            controller?.unregisterCallback(cb)
            controller = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
            controller?.registerCallback(cb, Handler(Looper.getMainLooper()))
            visibility = if (controller?.metadata != null) VISIBLE else GONE
            invalidate()
        }
        override fun onDraw(c: Canvas) {
            val mc = controller ?: return
            val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
            Ui.panel(c, r, Ui.dp(14), Ui.S1, Ui.HAIR)
            val md = mc.metadata
            val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Playing"
            val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: repo.findByPackage(mc.packageName)?.label ?: ""
            val playing = mc.playbackState?.state == PlaybackState.STATE_PLAYING
            val bw = Ui.dp(40)
            for (i in 0..2) { val x = width - Ui.dp(12) - (3 - i) * bw; btns[i].set(x, height / 2f - bw / 2, x + bw, height / 2f + bw / 2) }
            Glyphs.draw(c, Glyphs.PREV, btns[0].centerX(), btns[0].centerY(), Ui.dp(18), Ui.T2)
            Glyphs.draw(c, if (playing) Glyphs.PAUSE else Glyphs.PLAY, btns[1].centerX(), btns[1].centerY(), Ui.dp(22), Ui.accent)
            Glyphs.draw(c, Glyphs.NEXT, btns[2].centerX(), btns[2].centerY(), Ui.dp(18), Ui.T2)
            val maxW = btns[0].left - Ui.dp(28)
            fun fit(t: String, p: Paint): String { var x = t; while (p.measureText(x) > maxW && x.length > 2) x = x.dropLast(2) + "…"; return x }
            c.drawText(fit(title, tp), Ui.dp(16), height / 2f - Ui.dp(4), tp)
            c.drawText(fit(artist, ap), Ui.dp(16), height / 2f + Ui.dp(16), ap)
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
}
