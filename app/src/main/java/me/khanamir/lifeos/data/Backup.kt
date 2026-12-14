package me.khanamir.lifeos.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Settings export and import through the Storage Access Framework.
 * You pick the file; the app needs no storage permission and never sees other files.
 * Version 2 also carries the job tracker, player history and favourites, and the launch log used for
 * suggestions. Voice-memo audio isn't included (it can be large); the note text is.
 */
object Backup {
    private const val MARK = "lifeos-config"
    /** Small data files kept outside preferences that are worth restoring. */
    private val FILES = listOf("jobs_tracked.json", "player_favs.json", "player_history.json", "launch_log.json")

    fun export(ctx: Context, uri: Uri): Boolean = try {
        write(ctx, uri, build(ctx)); true
    } catch (e: Exception) { Diag.caught("backup export", e); false }

    private fun write(ctx: Context, uri: Uri, bytes: ByteArray) {
        // "wt" truncates; some providers (Google Drive) only accept "w", which replaces the whole file there.
        val os = try { ctx.contentResolver.openOutputStream(uri, "wt") } catch (e: Exception) { null } ?: ctx.contentResolver.openOutputStream(uri, "w")!!
        os.use { it.write(bytes) }
    }

    private fun build(ctx: Context): ByteArray {
        val all = Prefs.get(ctx).sp.all
        val out = JSONObject()
        for ((k, v) in all) {
            val o = JSONObject()
            when (v) {
                is Int -> o.put("t", "i").put("v", v)
                is Long -> o.put("t", "l").put("v", v)
                is Boolean -> o.put("t", "b").put("v", v)
                is Float -> o.put("t", "f").put("v", v.toDouble())
                is String -> o.put("t", "s").put("v", v)
                is Set<*> -> o.put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            out.put(k, o)
        }
        val files = JSONObject()
        FILES.forEach { n -> val f = java.io.File(ctx.filesDir, n); if (f.exists() && f.length() < 2_000_000) try { files.put(n, f.readText()) } catch (_: Exception) {} }
        val doc = JSONObject().put("format", MARK).put("version", 2).put("made", System.currentTimeMillis()).put("prefs", out).put("files", files)
        return doc.toString(2).toByteArray()
    }

    fun import(ctx: Context, uri: Uri): Boolean = try {
        val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val doc = JSONObject(text)
        require(doc.optString("format") == MARK)
        val p = doc.getJSONObject("prefs")
        val keepAuto = Prefs.get(ctx).sp.getString("autoBackupUri", "")   // the backup target belongs to this phone
        val ed = Prefs.get(ctx).sp.edit().clear()
        for (k in p.keys()) {
            val o = p.getJSONObject(k)
            when (o.getString("t")) {
                "i" -> ed.putInt(k, o.getInt("v"))
                "l" -> ed.putLong(k, o.getLong("v"))
                "b" -> ed.putBoolean(k, o.getBoolean("v"))
                "f" -> ed.putFloat(k, o.getDouble("v").toFloat())
                "s" -> ed.putString(k, if (k == "layout") stripHosted(o.getString("v")) else o.getString("v"))
                "set" -> { val a = o.getJSONArray("v"); ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
            }
        }
        ed.putString("autoBackupUri", keepAuto)
        ed.putInt("rev", Prefs.get(ctx).sp.getInt("rev", 0) + 1)
        ed.apply()
        doc.optJSONObject("files")?.let { f -> for (n in f.keys()) if (n in FILES) try { java.io.File(ctx.filesDir, n).writeText(f.getString(n)) } catch (_: Exception) {} }
        true
    } catch (e: Exception) { false }

    // ---- Automatic weekly backup ----------------------------------------------------------------------
    /** Remember the file the user picked (with a lasting permission) and schedule the weekly job. */
    fun setAuto(ctx: Context, uri: Uri) {
        try { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (e: Exception) { Diag.caught("backup permission", e) }
        Prefs.get(ctx).autoBackupUri = uri.toString()
        runAuto(ctx); scheduleAuto(ctx)
    }
    fun stopAuto(ctx: Context) {
        val p = Prefs.get(ctx)
        p.autoBackupUri.takeIf { it.isNotBlank() }?.let { try { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(it), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {} }
        p.autoBackupUri = ""; scheduleAuto(ctx)
    }
    /** Writes the backup to the chosen file now. Records the time and whether it worked. */
    fun runAuto(ctx: Context): Boolean {
        val p = Prefs.get(ctx); val u = p.autoBackupUri.ifBlank { return false }
        val ok = try { write(ctx, Uri.parse(u), build(ctx)); true } catch (e: Exception) { Diag.caught("auto backup", e); false }
        p.setJson("autoBackup", JSONObject().put("at", System.currentTimeMillis()).put("ok", ok))
        return ok
    }
    fun lastAuto(ctx: Context): Pair<Long, Boolean>? = Prefs.get(ctx).json("autoBackup").takeIf { it.has("at") }?.let { it.optLong("at") to it.optBoolean("ok") }

    const val JOB_BACKUP = 7104
    fun scheduleAuto(ctx: Context) {
        val js = ctx.getSystemService(android.app.job.JobScheduler::class.java) ?: return
        try {
            if (Prefs.get(ctx).autoBackupUri.isNotBlank()) {
                if (js.getPendingJob(JOB_BACKUP) == null)
                    js.schedule(android.app.job.JobInfo.Builder(JOB_BACKUP, android.content.ComponentName(ctx, me.khanamir.lifeos.widgets.UtilityJob::class.java))
                        .setPeriodic(7L * 86_400_000L, 12L * 3_600_000L).setRequiresBatteryNotLow(true).build())
            } else js.cancel(JOB_BACKUP)
        } catch (e: Exception) { Diag.caught("backup schedule", e) }
    }

    /** Android widget ids only mean something on the phone that created them. */
    private fun stripHosted(layoutJson: String): String = try {
        val l = Layout.fromJson(layoutJson)
        l.pages.forEach { p -> p.removeAll { it.type == Item.TYPE_HOSTED } }
        l.toJson()
    } catch (e: Exception) { layoutJson }
}
