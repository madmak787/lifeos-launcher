package me.khanamir.lifeos.widgets

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.text.format.DateUtils
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Speech to text through Android's own recognizer (Google's, on most phones). LIFE.OS needs no permission for it. */
object Voice {
    const val REQ = 88
    private var pending: ((String) -> Unit)? = null
    fun activity(ctx: Context): Activity? { var c: Context? = ctx; while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }
    fun available(ctx: Context) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(ctx.packageManager) != null
    fun listen(ctx: Context, prompt: String = "Speak", done: (String) -> Unit) {
        val a = activity(ctx) ?: return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        pending = done
        try { a.startActivityForResult(i, REQ) } catch (e: Exception) { pending = null; (a.window.decorView as? android.view.ViewGroup)?.let { Snack.show(it, "Voice typing isn't available on this phone") } }
    }
    /** Call from onActivityResult. */
    fun deliver(code: Int, result: Int, data: Intent?): Boolean {
        if (code != REQ) return false
        val t = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        val cb = pending; pending = null
        if (result == Activity.RESULT_OK && !t.isNullOrBlank()) cb?.invoke(t.replaceFirstChar { it.uppercase() })
        return true
    }
}

/** One notebook shared by every Notes widget: text notes, dictated notes and voice memos. On the phone only. */
object Notebook {
    class Note(val id: Long, var text: String, val audio: String?, val ms: Long, val ts: Long)
    private fun read(p: Prefs): MutableList<Note> { val a = p.json("notebook").optJSONArray("n") ?: JSONArray()
        return MutableList(a.length()) { val o = a.getJSONObject(it); Note(o.getLong("id"), o.optString("t"), o.optString("a").ifBlank { null }, o.optLong("ms"), o.optLong("ts")) } }
    private fun write(p: Prefs, l: List<Note>) = p.setJson("notebook", JSONObject().put("n", JSONArray(l.map { JSONObject().put("id", it.id).put("t", it.text).put("a", it.audio ?: "").put("ms", it.ms).put("ts", it.ts) })))
    fun all(ctx: Context) = read(Prefs.get(ctx))
    fun add(ctx: Context, text: String, audio: String? = null, ms: Long = 0) { val p = Prefs.get(ctx); val now = System.currentTimeMillis(); write(p, listOf(Note(now, text, audio, ms, now)) + read(p)) }
    fun update(ctx: Context, id: Long, text: String) { val p = Prefs.get(ctx); val l = read(p); l.firstOrNull { it.id == id }?.text = text; write(p, l) }
    fun delete(ctx: Context, id: Long) { val p = Prefs.get(ctx); val l = read(p); l.firstOrNull { it.id == id }?.audio?.let { File(it).delete() }; write(p, l.filter { it.id != id }) }
    /** Old single-note widgets carry their text into the notebook once. */
    fun migrate(ctx: Context, key: String) {
        val p = Prefs.get(ctx); val t = p.json(key).optString("t")
        if (t.isNotBlank()) { add(ctx, t); p.setJson(key, JSONObject()) }
    }
}

/** Voice memos, recorded to the phone (AAC). Needs the microphone permission, asked the first time. */
object Recorder {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    var startedAt = 0L; private set
    val recording get() = rec != null
    private var player: MediaPlayer? = null
    var playingId = -1L; private set

    fun granted(ctx: Context) = ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    fun start(ctx: Context): Boolean {
        if (!granted(ctx)) { Voice.activity(ctx)?.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 43); return false }
        val f = File(File(ctx.filesDir, "voice").apply { mkdirs() }, "memo_${System.currentTimeMillis()}.m4a")
        return try {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioEncodingBitRate(96_000); r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath); r.prepare(); r.start()
            rec = r; file = f; startedAt = SystemClock.elapsedRealtime(); true
        } catch (e: Exception) { rec = null; f.delete(); false }
    }
    fun stop(ctx: Context) {
        val r = rec ?: return; val f = file
        val ms = SystemClock.elapsedRealtime() - startedAt
        try { r.stop() } catch (_: Exception) { f?.delete() }
        r.release(); rec = null; file = null
        if (f != null && f.exists() && ms > 600) Notebook.add(ctx, "", f.absolutePath, ms) else f?.delete()
    }
    fun toggle(id: Long, path: String, onChange: () -> Unit) {
        if (playingId == id) { player?.release(); player = null; playingId = -1; onChange(); return }
        player?.release()
        try { val mp = MediaPlayer(); mp.setDataSource(path); mp.setOnCompletionListener { it.release(); player = null; playingId = -1; onChange() }; mp.prepare(); mp.start(); player = mp; playingId = id }
        catch (e: Exception) { player = null; playingId = -1 }
        onChange()
    }
}

/** Notes widget: quick add by typing, by voice-to-text, or as a voice memo; latest notes listed; tap to edit or play. */
class NoteWidget(ctx: Context, cb: HomeCallbacks, item: Item) : WidgetView(ctx, cb, item) {
    private val btn = Array(3) { RectF() }
    private val rows = ArrayList<Pair<RectF, Notebook.Note>>()
    private val tick = Runnable { invalidate() }
    init { Notebook.migrate(ctx, "note_${item.id}") }

    override fun drawContent(c: Canvas, r: RectF) {
        c.drawText("Notes", r.left, r.top + Theme.dp(14), text(p.text2, 14f, Type.medium))
        // Three buttons: type, dictate, record
        val bs = Theme.dp(32); var x = r.right - bs
        val glyphs = listOf(Glyphs.PLUS, Glyphs.MIC, Glyphs.RECORD)
        for (i in 2 downTo 0) {
            btn[i].set(x, r.top - Theme.dp(4), x + bs, r.top - Theme.dp(4) + bs)
            val rec = i == 2 && Recorder.recording
            c.drawCircle(btn[i].centerX(), btn[i].centerY(), bs / 2, Theme.fill(if (rec) 0xFFE5484D.toInt() else p.surface2))
            Glyphs.draw(c, glyphs[i], btn[i].centerX(), btn[i].centerY(), Theme.dp(17), if (rec) 0xFFFFFFFF.toInt() else p.text1)
            x -= bs + Theme.dp(8)
        }
        rows.clear()
        var y = r.top + Theme.dp(40)
        if (Recorder.recording) {
            val s = (SystemClock.elapsedRealtime() - Recorder.startedAt) / 1000
            val pt = text(0xFFE5484D.toInt(), 17f, Type.medium, tab = true)
            c.drawText(String.format("Recording %d:%02d · tap to stop", s / 60, s % 60), r.left, base(pt, y + Theme.dp(10)), pt)
            removeCallbacks(tick); postDelayed(tick, 500); return
        }
        val notes = Notebook.all(context)
        if (notes.isEmpty()) { val pt = text(p.text3, 15f); c.drawText(fit("Type, speak, or record a voice memo", pt, r.width()), r.left, base(pt, y + Theme.dp(10)), pt); return }
        val rh = Theme.dp(34)
        for (n in notes) {
            if (y + rh > r.bottom + Theme.dp(6)) break
            val row = RectF(r.left, y, r.right, y + rh); rows.add(row to n)
            val cy = row.centerY()
            val time = text(p.text3, 12f, tab = true).apply { textAlign = Paint.Align.RIGHT }
            val ago = DateUtils.getRelativeTimeSpanString(n.ts, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
            c.drawText(ago, r.right, base(time, cy), time)
            val tw = r.width() - time.measureText(ago) - Theme.dp(12)
            if (n.audio != null) {
                val playing = Recorder.playingId == n.id
                c.drawCircle(r.left + Theme.dp(12), cy, Theme.dp(12), Theme.fill(if (playing) p.accent else p.surface2))
                Glyphs.draw(c, if (playing) Glyphs.PAUSE else Glyphs.PLAY, r.left + Theme.dp(12), cy, Theme.dp(13), if (playing) p.onAccent else p.text1)
                val pt = text(p.text1, 15f)
                c.drawText(fit("Voice memo · ${n.ms / 60000}:${String.format("%02d", (n.ms / 1000) % 60)}" + if (n.text.isNotBlank()) " · ${n.text}" else "", pt, tw - Theme.dp(32)), r.left + Theme.dp(32), base(pt, cy), pt)
            } else {
                val pt = text(p.text1, 15f)
                c.drawText(fit(n.text.replace('\n', ' '), pt, tw), r.left, base(pt, cy), pt)
            }
            y += rh
        }
    }

    override fun onTap(x: Float, y: Float) {
        if (Recorder.recording) { Recorder.stop(context); cb.haptic(); invalidate(); return }
        when {
            btn[0].contains(x, y) -> Sheet(cb.overlay).title("New note").input("Write something", multiline = true) { if (it.isNotBlank()) { Notebook.add(context, it.trim()); invalidate() } }.show()
            btn[1].contains(x, y) -> Voice.listen(context, "Speak your note") { t -> Notebook.add(context, t); invalidate() }
            btn[2].contains(x, y) -> { if (Recorder.start(context)) { cb.haptic(); invalidate() } }
            else -> rows.firstOrNull { it.first.contains(x, y) }?.second?.let { n ->
                if (n.audio != null && x < content.left + Theme.dp(40)) { Recorder.toggle(n.id, n.audio) { invalidate() }; return }
                val s = Sheet(cb.overlay).title(if (n.audio != null) "Voice memo" else "Note")
                if (n.audio != null) s.item(if (Recorder.playingId == n.id) "Stop" else "Play", glyph = Glyphs.PLAY) { Recorder.toggle(n.id, n.audio) { invalidate() } }
                s.input(if (n.audio != null) "Add a caption" else "Note", n.text, multiline = n.audio == null) { v -> Notebook.update(context, n.id, v.trim()); invalidate() }
                s.button("Delete") { Sheet.back(cb.overlay); Notebook.delete(context, n.id); invalidate() }
                s.show()
            }
        }
    }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
}
