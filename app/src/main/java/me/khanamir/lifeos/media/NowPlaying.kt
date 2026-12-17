package me.khanamir.lifeos.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.feed.Net
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg

/**
 * What's playing in any app (Brave, YouTube, Spotify, YT Music, or LIFE.OS's own player), with its controls,
 * progress and synced lyrics. Reads Android's media sessions, so it needs notification access for other apps.
 * filter limits it to some apps (the YouTube half shows only browsers and YouTube).
 */
class NowPlaying(ctx: Context, private val filter: ((String) -> Boolean)? = null, private val compact: Boolean = false) : LinearLayout(ctx) {
    private val p = Theme.p
    private val msm = ctx.getSystemService(MediaSessionManager::class.java)
    private var sessions: List<MediaController> = emptyList()
    private var mc: MediaController? = null
    private var chosen: String? = null
    private val main = Handler(Looper.getMainLooper())
    private val switcher = LinearLayout(ctx)
    private val art = ImageView(ctx)
    private val title = TextView(ctx)
    private val sub = TextView(ctx)
    private val bar = Progress(ctx)
    private val play = btn(Glyphs.PLAY) { mc?.let { c -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play() } }
    private val lyricsView = TextView(ctx)
    private var lyrics: List<Lyrics.Line>? = null
    private var lyricsOn = false
    private var lyricsKey = ""
    var onEmpty: ((Boolean) -> Unit)? = null
    /** Off: stays hidden even when something plays (only one player card shows on a screen). */
    var allowed = true
        set(v) { field = v; refresh() }

    private val cb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = bind()
        override fun onMetadataChanged(metadata: MediaMetadata?) = bind()
        override fun onSessionDestroyed() = refresh()
    }
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { refresh() }
    private val own: () -> Unit = { refresh() }
    private val tick = object : Runnable { override fun run() { updateProgress(); if (isAttachedToWindow) main.postDelayed(this, 500) } }

    init {
        orientation = VERTICAL; background = roundBg(p.surface, 24f)
        setPadding(Theme.dpi(14), Theme.dpi(12), Theme.dpi(14), Theme.dpi(10))
        switcher.orientation = HORIZONTAL
        addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(switcher) }, LayoutParams(-1, -2))
        val row = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        art.scaleType = ImageView.ScaleType.CENTER_CROP; art.clipToOutline = true; art.background = roundBg(p.surface2, 12f)
        val s = if (compact) 48 else 60
        row.addView(art, LayoutParams(Theme.dpi(s), Theme.dpi(s)).apply { rightMargin = Theme.dpi(12) })
        val names = LinearLayout(ctx).apply { orientation = VERTICAL }
        Theme.style(title, p.text1, 15f, Type.semibold); title.maxLines = 1; title.ellipsize = android.text.TextUtils.TruncateAt.END
        Theme.style(sub, p.text2, 13f); sub.maxLines = 1; sub.ellipsize = android.text.TextUtils.TruncateAt.END
        names.addView(title); names.addView(sub)
        row.addView(names, LayoutParams(0, -2, 1f))
        row.addView(btn(Glyphs.PREV) { mc?.transportControls?.skipToPrevious() })
        row.addView(play)
        row.addView(btn(Glyphs.NEXT) { mc?.transportControls?.skipToNext() })
        addView(row, LayoutParams(-1, -2).apply { topMargin = Theme.dpi(6) })
        addView(bar, LayoutParams(-1, Theme.dpi(24))); me.khanamir.lifeos.ui.SwipeBack.exclude(bar)
        if (!compact) {
            val extra = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            extra.addView(chip(if (me.khanamir.lifeos.data.Prefs.get(context).snakeButton == "lock") "Lock + snake" else "Snake") { me.khanamir.lifeos.standby.SnakeOnLock.button(context) })
            extra.addView(chip("Lyrics") { lyricsOn = !lyricsOn; loadLyrics(); bind() })
            extra.addView(chip("Open app") { mc?.packageName?.let { pk -> context.packageManager.getLaunchIntentForPackage(pk)?.let { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } } })
            addView(extra, LayoutParams(-1, -2))
            Theme.style(lyricsView, p.text1, 17f, Type.medium); lyricsView.gravity = Gravity.CENTER; lyricsView.setLineSpacing(Theme.dp(4), 1f)
            lyricsView.setPadding(0, Theme.dpi(10), 0, Theme.dpi(4)); lyricsView.visibility = GONE
            addView(lyricsView, LayoutParams(-1, -2))
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Player.listen(own); refresh(); main.post(tick)
        try { msm?.addOnActiveSessionsChangedListener(changed, SignalService.component(context)) } catch (_: Exception) {} }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Player.unlisten(own); main.removeCallbacks(tick); mc?.unregisterCallback(cb)
        try { msm?.removeOnActiveSessionsChangedListener(changed) } catch (_: Exception) {} }

    fun refresh() {
        val list = ArrayList<MediaController>()
        try { if (SignalService.isEnabled(context)) list.addAll(msm?.getActiveSessions(SignalService.component(context)) ?: emptyList()) } catch (_: Exception) {}
        MusicService.instance?.let { svc -> if (list.none { it.packageName == context.packageName }) svc.token()?.let { list.add(MediaController(context, it)) } }
        sessions = list.filter { it.metadata != null && (filter == null || filter.invoke(it.packageName)) }.distinctBy { it.packageName }
        val pick = sessions.firstOrNull { it.packageName == chosen } ?: sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull()
        if (pick?.sessionToken != mc?.sessionToken) { mc?.unregisterCallback(cb); mc = pick; mc?.registerCallback(cb, main) }
        visibility = if (mc == null || !allowed) GONE else VISIBLE
        onEmpty?.invoke(mc == null)
        switcher.removeAllViews()
        if (sessions.size > 1) sessions.forEach { s -> switcher.addView(chip(appName(s.packageName), s.packageName == mc?.packageName) { chosen = s.packageName; refresh() }) }
        else mc?.let { switcher.addView(TextView(context).apply { Theme.style(this, p.text3, 12f, Type.medium); text = "Playing in ${appName(it.packageName)}" }) }
        bind()
    }

    private fun appName(pk: String) = if (pk == context.packageName) "LIFE.OS" else try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pk, 0)).toString() } catch (e: Exception) { pk }

    private fun bind() {
        val c = mc ?: return
        val md = c.metadata
        title.text = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.description?.title ?: ""
        sub.text = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.description?.subtitle ?: ""
        val bmp: Bitmap? = md?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (bmp != null) art.setImageBitmap(bmp) else {
            val u = md?.getString(MediaMetadata.METADATA_KEY_ART_URI) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            if (u != null && u.startsWith("https://")) Net.image(context, u, Theme.dpi(64)) { art.setImageBitmap(it) }
            else try { art.setImageDrawable(context.packageManager.getApplicationIcon(c.packageName)) } catch (_: Exception) { art.setImageDrawable(null) }
        }
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING || c.playbackState?.state == PlaybackState.STATE_BUFFERING
        play.tag = if (playing) Glyphs.PAUSE else Glyphs.PLAY; play.invalidate()
        if (lyricsOn) loadLyrics()
        updateProgress()
    }

    private fun position(): Long {
        val st = mc?.playbackState ?: return 0
        var pos = st.position
        if (st.state == PlaybackState.STATE_PLAYING && st.lastPositionUpdateTime > 0) pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        return pos.coerceAtLeast(0)
    }
    private fun duration() = mc?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

    private fun updateProgress() {
        val d = duration(); val pos = position()
        bar.set(pos, d, (mc?.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L)
        if (lyricsOn) {
            val l = lyrics
            lyricsView.visibility = VISIBLE
            lyricsView.text = when {
                l == null -> if (lyricsKey.isEmpty()) "" else "Looking for lyrics…"
                l.isEmpty() -> "No lyrics found for this song"
                l.first().ms < 0 -> l.take(8).joinToString("\n") { it.text }
                else -> { val i = l.indexOfLast { it.ms <= pos + 300 }.coerceAtLeast(0); listOfNotNull(l.getOrNull(i)?.text, l.getOrNull(i + 1)?.text?.let { " $it" }).joinToString("\n") }
            }
        } else lyricsView.visibility = GONE
    }

    private fun loadLyrics() {
        val md = mc?.metadata ?: return
        val t = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val a = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val key = "$t|$a"; if (key == lyricsKey) return
        lyricsKey = key; lyrics = null
        Net.async({ Lyrics.find(t, a, duration(), me.khanamir.lifeos.data.Prefs.get(context).lyricsAnyScript) ?: emptyList() }) { r -> if (lyricsKey == key) { lyrics = r ?: emptyList(); updateProgress() } }
    }

    private fun btn(g: String, act: () -> Unit): View = object : View(context) {
        init { isClickable = true; tag = g; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) {
            val main = tag == Glyphs.PLAY || tag == Glyphs.PAUSE
            if (main) c.drawCircle(width / 2f, height / 2f, Theme.dp(20), Theme.fill(p.text1))
            Glyphs.draw(c, tag as String, width / 2f, height / 2f, Theme.dp(if (main) 18 else 22), if (main) p.bg else p.text1)
        }
    }.also { it.layoutParams = LayoutParams(Theme.dpi(44), Theme.dpi(48)) }

    private fun chip(t: String, on: Boolean = false, act: () -> Unit) = TextView(context).apply {
        Theme.style(this, if (on) p.onAccent else p.text1, 13f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0); background = roundBg(if (on) p.accent else p.surface2, 14f); setOnClickListener { act() }
        layoutParams = LayoutParams(-2, Theme.dpi(30)).apply { rightMargin = Theme.dpi(6); topMargin = Theme.dpi(4) }
    }

    private inner class Progress(ctx: Context) : View(ctx) {
        private var pos = 0L; private var dur = 0L; private var seekable = false
        fun set(p0: Long, d: Long, s: Boolean) { pos = p0; dur = d; seekable = s; invalidate() }
        override fun onDraw(c: Canvas) {
            val y = height / 2f; val r = Theme.dp(2)
            c.drawRoundRect(0f, y - r, width.toFloat(), y + r, r, r, Theme.fill(p.surface2))
            if (dur > 0) {
                val x = width * (pos.toFloat() / dur).coerceIn(0f, 1f)
                c.drawRoundRect(0f, y - r, x, y + r, r, r, Theme.fill(p.text1))
                if (seekable) c.drawCircle(x, y, Theme.dp(6), Theme.fill(p.text1))
                val t = Theme.text(p.text3, 11f, tabular = true)
                fun f(ms: Long) = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)
                c.drawText(f(pos), 0f, height.toFloat(), t)
                t.textAlign = android.graphics.Paint.Align.RIGHT; c.drawText(f(dur), width.toFloat(), height.toFloat(), t)
            } else {
                val t = Theme.text(p.text3, 11f).apply { textAlign = android.graphics.Paint.Align.RIGHT }
                c.drawText("Live", width.toFloat(), height.toFloat(), t)
            }
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!seekable || dur <= 0) return false
            parent.requestDisallowInterceptTouchEvent(true)
            pos = (dur * (e.x / width).coerceIn(0f, 1f)).toLong(); invalidate()
            if (e.actionMasked == MotionEvent.ACTION_UP) mc?.transportControls?.seekTo(pos)
            return true
        }
    }
}
