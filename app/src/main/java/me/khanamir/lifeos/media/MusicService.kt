package me.khanamir.lifeos.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import me.khanamir.lifeos.feed.Net
import org.json.JSONObject

/** Something LIFE.OS can play itself: a radio station, a free Jamendo song, or a song on the phone. */
class Track(val id: String, val title: String, val artist: String, val art: String?, val uri: String, val kind: String, val durationMs: Long = 0) {
    val live get() = kind == "radio"
    fun json(): JSONObject = JSONObject().put("id", id).put("t", title).put("a", artist).put("art", art ?: "").put("u", uri).put("k", kind).put("d", durationMs)
    companion object { fun from(o: JSONObject) = Track(o.getString("id"), o.getString("t"), o.optString("a"), o.optString("art").ifBlank { null }, o.getString("u"), o.getString("k"), o.optLong("d")) }
}

/** The LIFE.OS player: a queue, its state, and listeners. The service does the playing. */
object Player {
    var queue: List<Track> = emptyList(); private set
    var index = 0; private set
    val current get() = queue.getOrNull(index)
    var playing = false; internal set
    var preparing = false; internal set
    var error: String? = null; internal set
    private val listeners = mutableSetOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    internal fun publish() = main.post { listeners.toList().forEach { it() } }

    fun play(ctx: Context, list: List<Track>, i: Int) {
        if (list.isEmpty()) return
        queue = list; index = i.coerceIn(0, list.size - 1); error = null
        History.add(ctx, list[index])
        send(ctx, MusicService.PLAY)
    }
    fun toggle(ctx: Context) = send(ctx, MusicService.TOGGLE)
    fun next(ctx: Context) { if (queue.isEmpty()) return; index = (index + 1) % queue.size; current?.let { History.add(ctx, it) }; send(ctx, MusicService.PLAY) }
    fun prev(ctx: Context) { if (queue.isEmpty()) return; if ((MusicService.instance?.position() ?: 0) > 4000) { seek(0); return }; index = (index - 1 + queue.size) % queue.size; send(ctx, MusicService.PLAY) }
    fun seek(ms: Long) = MusicService.instance?.seek(ms)
    fun position() = MusicService.instance?.position() ?: 0L
    fun duration() = MusicService.instance?.duration() ?: (current?.durationMs ?: 0L)
    fun stop(ctx: Context) = send(ctx, MusicService.STOP)
    private fun send(ctx: Context, a: String) {
        val i = Intent(ctx, MusicService::class.java).setAction(a)
        if (a == MusicService.PLAY) ctx.startForegroundService(i) else if (MusicService.instance != null) ctx.startService(i)
    }
}

/**
 * Background playback with a media notification and lock-screen controls. Runs only while you're
 * playing something from LIFE.OS, and stops itself when you stop or close it from the notification.
 */
class MusicService : Service() {
    companion object {
        const val PLAY = "play"; const val TOGGLE = "toggle"; const val NEXT = "next"; const val PREV = "prev"; const val STOP = "stop"
        private const val CH = "lifeos_player"; private const val ID = 4711
        @Volatile var instance: MusicService? = null; private set
    }

    private var mp: MediaPlayer? = null
    /** Used instead of [mp] while "Vocals only" or "Music only" is on (it decodes the song so LIFE.OS can split it). */
    private var pcm: PcmPlayer? = null
    private lateinit var session: MediaSession
    private lateinit var am: AudioManager
    private var focus: AudioFocusRequest? = null
    private var art: Bitmap? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null
    fun token(): MediaSession.Token? = if (::session.isInitialized) session.sessionToken else null

    override fun onCreate() {
        super.onCreate(); instance = this
        am = getSystemService(AudioManager::class.java)!!
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CH, "Music player", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        session = MediaSession(this, "LIFE.OS").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause()
                override fun onSkipToNext() = Player.next(this@MusicService)
                override fun onSkipToPrevious() = Player.prev(this@MusicService)
                override fun onSeekTo(pos: Long) = seek(pos)
                override fun onStop() = stopAll()
            })
            isActive = true
        }
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            PLAY -> { foreground(); start() }
            TOGGLE -> if (Player.playing) pause() else resume()
            NEXT -> Player.next(this)
            PREV -> Player.prev(this)
            STOP -> stopAll()
        }
        return START_NOT_STICKY
    }

    private fun foreground() {
        val n = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, n)
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { f ->
        when (f) {
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { mp?.setVolume(0.3f, 0.3f); pcm?.setVolume(0.3f, 0.3f) }
            AudioManager.AUDIOFOCUS_GAIN -> { mp?.setVolume(1f, 1f); pcm?.setVolume(1f, 1f) }
        }
    }

    private fun attrs() = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    private fun start(startAt: Long = 0) {
        val t = Player.current ?: return
        mp?.release(); mp = null; pcm?.release(); pcm = null; art = null
        Player.preparing = true; Player.playing = false; Player.error = null; Player.publish()
        meta(t); state()
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs()).setOnAudioFocusChangeListener(focusListener).build()
        focus = f
        if (am.requestAudioFocus(f) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { Player.preparing = false; Player.publish(); return }
        val vocal = EqStore.vocal
        if (vocal != VocalSplit.OFF && !t.live) {
            val pp = PcmPlayer(this, Uri.parse(t.uri), EqEngine.own(this), attrs(),
                onReady = { if (pcm != null) { Player.preparing = false; Player.playing = pcm?.isPlaying == true; meta(t); state(); Player.publish() } },
                onDone = { if (pcm != null) Player.next(this) },
                onError = { e -> Player.preparing = false; Player.playing = false; Player.error = "Couldn't split ${t.title}: $e"; state(); Player.publish() })
            pcm = pp; pp.start(startAt, vocal)
            loadArt(t); return
        }
        val p = MediaPlayer()
        mp = p
        try {
            p.setAudioAttributes(attrs())
            // One session for the app's life, so the equalizer stays attached from song to song.
            EqEngine.own(this).takeIf { it > 0 }?.let { p.audioSessionId = it }
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(this, Uri.parse(t.uri))
            p.setOnPreparedListener { if (mp === it) { if (startAt > 0) it.seekTo(startAt.toInt()); it.start(); Player.preparing = false; Player.playing = true; meta(t); state(); Player.publish() } }
            p.setOnCompletionListener { if (mp === it && !t.live) Player.next(this) }
            p.setOnErrorListener { mp2, _, _ ->
                if (mp === mp2) { Player.preparing = false; Player.playing = false; Player.error = "Couldn't play ${t.title}"; state(); Player.publish() }
                true
            }
            p.prepareAsync()
        } catch (e: Exception) { Player.preparing = false; Player.error = "Couldn't play ${t.title}"; Player.publish() }
        loadArt(t)
    }

    private fun loadArt(t: Track) {
        t.art?.let { u ->
            if (u.startsWith("https://")) Net.image(this, u, 512) { b -> if (Player.current === t) { art = b; meta(t); updateNotification() } }
            else if (u.startsWith("content://")) Net.io.execute { val b = try { contentResolver.loadThumbnail(Uri.parse(u), android.util.Size(512, 512), null) } catch (e: Exception) { null }
                main.post { if (Player.current === t) { art = b; meta(t); updateNotification() } } }
        }
    }

    /**
     * "Vocals only" / "Music only" changed. With the splitting player running, it switches at once; otherwise the
     * song restarts from the same point on the splitting player (radio can't be split).
     */
    fun vocalChanged() {
        val v = EqStore.vocal
        pcm?.let { it.mode = v; return }
        val t = Player.current ?: return
        if (v == VocalSplit.OFF || t.live || mp == null) return
        val at = position(); val wasPlaying = Player.playing
        start(at)
        if (!wasPlaying) pcm?.pause()
    }

    private fun resume() {
        pcm?.let { pp -> focus?.let { am.requestAudioFocus(it) }; pp.play(); Player.playing = true; state(); updateNotification(); Player.publish(); return }
        val p = mp ?: run { if (Player.current != null) { foreground(); start() }; return }
        if (Player.current?.live == true && !Player.playing) { start(); return }   // radio: reconnect to the live point
        focus?.let { am.requestAudioFocus(it) }
        p.start(); Player.playing = true; state(); updateNotification(); Player.publish()
    }

    private fun pause() {
        mp?.takeIf { it.isPlaying }?.pause(); pcm?.pause()
        Player.playing = false; state(); updateNotification(); Player.publish()
    }

    fun seek(ms: Long) { try { pcm?.seek(ms) ?: mp?.seekTo(ms.toInt()); state() } catch (_: Exception) {} }
    fun position(): Long = try { pcm?.position() ?: mp?.currentPosition?.toLong() ?: 0L } catch (e: Exception) { 0L }
    fun duration(): Long = try { val d = pcm?.durationMs ?: mp?.duration?.toLong() ?: 0L; if (d > 0) d else Player.current?.durationMs ?: 0L } catch (e: Exception) { 0L }

    private fun stopAll() {
        mp?.release(); mp = null; pcm?.release(); pcm = null
        focus?.let { am.abandonAudioFocusRequest(it) }
        Player.playing = false; Player.preparing = false; Player.publish()
        session.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { mp?.release(); mp = null; pcm?.release(); pcm = null; session.release(); if (instance === this) instance = null; Player.playing = false; Player.publish(); super.onDestroy() }

    private fun meta(t: Track) {
        val b = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t.title).putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, if (t.live) -1 else duration())
        art?.let { b.putBitmap(MediaMetadata.METADATA_KEY_ART, it) }
        session.setMetadata(b.build())
    }

    private fun state() {
        val s = when { Player.preparing -> PlaybackState.STATE_BUFFERING; Player.playing -> PlaybackState.STATE_PLAYING; else -> PlaybackState.STATE_PAUSED }
        var acts = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
        if (Player.current?.live == false) acts = acts or PlaybackState.ACTION_SEEK_TO
        session.setPlaybackState(PlaybackState.Builder().setActions(acts).setState(s, position(), if (Player.playing) 1f else 0f).build())
    }

    private fun pi(a: String, code: Int) = PendingIntent.getService(this, code, Intent(this, MusicService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(): Notification {
        val t = Player.current
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 9, it, PendingIntent.FLAG_IMMUTABLE) }
        return Notification.Builder(this, CH)
            .setSmallIcon(resources.getIdentifier("ic_launcher_mono", "drawable", packageName).takeIf { it != 0 } ?: android.R.drawable.ic_media_play)
            .setContentTitle(t?.title ?: "LIFE.OS player").setContentText(t?.artist ?: "")
            .setLargeIcon(art).setContentIntent(open).setOngoing(Player.playing).setOnlyAlertOnce(true)
            .setDeleteIntent(pi(STOP, 5))
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_previous), "Previous", pi(PREV, 1)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, if (Player.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play), if (Player.playing) "Pause" else "Play", pi(TOGGLE, 2)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_next), "Next", pi(NEXT, 3)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Stop", pi(STOP, 4)).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun updateNotification() { try { getSystemService(NotificationManager::class.java)?.notify(ID, notification()) } catch (_: Exception) {} }
}
