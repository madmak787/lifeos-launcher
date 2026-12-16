package me.khanamir.lifeos.sound

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.SoundPool
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import me.khanamir.lifeos.data.Diag

/**
 * LIFE.OS's own soft tones (composed for LIFE.OS: kalimba, marimba, glass, vibraphone and warm keys, see
 * README → Tones). A tone can be added to the phone's sound lists and made its ringtone, notification or
 * alarm sound, so every app uses it; the dialer's keypad plays the soft key taps.
 */
object Tones {
    enum class Kind(val label: String, val type: Int, val dir: String, val column: String) {
        RING("Ringtone", RingtoneManager.TYPE_RINGTONE, Environment.DIRECTORY_RINGTONES, MediaStore.Audio.Media.IS_RINGTONE),
        NOTE("Notification sound", RingtoneManager.TYPE_NOTIFICATION, Environment.DIRECTORY_NOTIFICATIONS, MediaStore.Audio.Media.IS_NOTIFICATION),
        ALARM("Alarm sound", RingtoneManager.TYPE_ALARM, Environment.DIRECTORY_ALARMS, MediaStore.Audio.Media.IS_ALARM),
    }

    class Tone(val id: String, val name: String, val kind: Kind, val about: String)

    val ALL = listOf(
        Tone("ring_daybreak", "Daybreak", Kind.RING, "Kalimba melody over a soft pad"),
        Tone("ring_glasshouse", "Glasshouse", Kind.RING, "Slow glass-bell arpeggios"),
        Tone("ring_lantern", "Lantern", Kind.RING, "Vibraphone lullaby with a warm low note"),
        Tone("ring_paperboats", "Paper Boats", Kind.RING, "Light, bouncing marimba"),
        Tone("ring_moss", "Moss", Kind.RING, "Mellow lo-fi keys"),
        Tone("note_droplet", "Droplet", Kind.NOTE, "A water drop and a tiny bell"),
        Tone("note_pebble", "Pebble", Kind.NOTE, "Two soft wooden taps"),
        Tone("note_bloom", "Bloom", Kind.NOTE, "Three rising kalimba notes"),
        Tone("note_feather", "Feather", Kind.NOTE, "Two airy glass notes"),
        Tone("note_petal", "Petal", Kind.NOTE, "Falling marimba pair"),
        Tone("note_glint", "Glint", Kind.NOTE, "One clear glass ping"),
        Tone("note_knock", "Knock", Kind.NOTE, "A gentle double knock"),
        Tone("note_firefly", "Firefly", Kind.NOTE, "Shimmering vibraphone chord"),
        Tone("note_sprout", "Sprout", Kind.NOTE, "Bright little kalimba hop"),
        Tone("note_cocoa", "Cocoa", Kind.NOTE, "Warm keys, two notes"),
        Tone("alarm_sunrise", "Sunrise", Kind.ALARM, "Kalimba that starts almost silent and swells over 30 seconds"),
        Tone("alarm_tide", "Tide", Kind.ALARM, "Marimba waves that grow slowly"),
        Tone("alarm_meadow", "Meadow", Kind.ALARM, "Glass bells and a pad, rising gently"),
    )

    fun of(kind: Kind) = ALL.filter { it.kind == kind }
    fun raw(ctx: Context, id: String) = ctx.resources.getIdentifier("tone_$id", "raw", ctx.packageName)

    // ---- Preview ----
    private var player: MediaPlayer? = null
    fun preview(ctx: Context, t: Tone) {
        stopPreview()
        player = try {
            MediaPlayer.create(ctx, raw(ctx, t.id), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(), 0)
                ?.apply { setOnCompletionListener { it.release(); if (player === it) player = null }; start() }
        } catch (e: Exception) { Diag.caught("tone preview", e); null }
    }
    fun stopPreview() { player?.let { try { it.stop(); it.release() } catch (_: Exception) {} }; player = null }

    // ---- The phone's sound lists ----
    /** Copies the tone into the phone's Ringtones / Notifications / Alarms folder (once) and returns its address. */
    fun install(ctx: Context, t: Tone): Uri? {
        val name = "LIFE.OS ${t.name}.ogg"
        val coll = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val cr = ctx.contentResolver
        try {
            cr.query(coll, arrayOf(MediaStore.Audio.Media._ID), "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.RELATIVE_PATH}=?",
                arrayOf(name, t.kind.dir + "/"), null)?.use { c -> if (c.moveToFirst()) return Uri.withAppendedPath(coll, c.getLong(0).toString()) }
            val v = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name); put(MediaStore.Audio.Media.TITLE, "LIFE.OS ${t.name}")
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/ogg"); put(MediaStore.Audio.Media.RELATIVE_PATH, t.kind.dir + "/")
                put(t.kind.column, 1); put(MediaStore.Audio.Media.IS_MUSIC, 0); put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = cr.insert(coll, v) ?: return null
            cr.openOutputStream(uri)?.use { out -> ctx.resources.openRawResource(raw(ctx, t.id)).use { it.copyTo(out) } }
            cr.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) { Diag.caught("tone install", e); return null }
    }

    /** True if LIFE.OS may change the phone's default sounds (Android's "Modify system settings" switch). */
    fun canSetDefault(ctx: Context) = Settings.System.canWrite(ctx)
    fun askToSetDefaults(ctx: Context) = try {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { Diag.caught("write settings", e) }

    /** Adds the tone and makes it the phone's default for its kind. False if the permission is missing or it failed. */
    fun setDefault(ctx: Context, t: Tone): Boolean {
        if (!canSetDefault(ctx)) return false
        val uri = install(ctx, t) ?: return false
        return try { RingtoneManager.setActualDefaultRingtoneUri(ctx, t.kind.type, uri); true } catch (e: Exception) { Diag.caught("set default tone", e); false }
    }

    /** The tone currently set as the phone's default for [kind], if it's one of ours. */
    fun current(ctx: Context, kind: Kind): Tone? = try {
        val u = RingtoneManager.getActualDefaultRingtoneUri(ctx, kind.type) ?: return null
        val title = ctx.contentResolver.query(u, arrayOf(MediaStore.Audio.Media.TITLE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        of(kind).firstOrNull { "LIFE.OS ${it.name}" == title }
    } catch (e: Exception) { null }

    // ---- Keypad ----
    /** Soft key taps for the dialer, one pitch a step apart so numbers have a little tune. */
    class Keypad(ctx: Context) {
        private val pool = SoundPool.Builder().setMaxStreams(3)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        private val ids = HashMap<Char, Int>()
        init {
            for ((k, n) in listOf('1' to "1", '2' to "2", '3' to "3", '4' to "4", '5' to "5", '6' to "6", '7' to "7", '8' to "8", '9' to "9", '0' to "0", '*' to "star", '#' to "hash")) {
                val r = raw(ctx, "key_$n"); if (r != 0) ids[k] = pool.load(ctx, r, 1)
            }
        }
        fun play(k: Char) { ids[k]?.let { pool.play(it, 0.8f, 0.8f, 1, 0, 1f) } }
        fun release() = pool.release()
    }
}
